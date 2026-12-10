package org.repod.app.settings

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt
import kotlin.math.pow
import kotlin.math.min
import org.repod.app.compat.service

/** Fine RePod gain within Android media steps, with a shared RePod output ceiling and bounded native carrier. */
class VolumeControl private constructor(private val context: Context) {
    companion object {
        @Volatile private var instance: VolumeControl? = null
        fun get(context: Context): VolumeControl = instance ?: synchronized(this) {
            instance ?: VolumeControl(context.applicationContext).also { instance = it }
        }
        private fun preferences(context: Context) = context.applicationContext.getSharedPreferences("repod_volume", Context.MODE_PRIVATE)
        /** The administrator's ceiling as stored; readable from any thread (Wi-Fi options, backup). */
        fun storedMaximum(context: Context) = preferences(context).getInt("maximum", 100).coerceIn(0, 100)
        /** Sets the ceiling from any thread: stored at once, the live state follows on the main thread. */
        fun setMaximumFromAnyThread(context: Context, percent: Int) {
            check(preferences(context).edit().putInt("maximum", percent.coerceIn(0, 100)).commit())
            Handler(Looper.getMainLooper()).post { get(context).setMaximumPercent(percent) }
        }
    }
    data class State(val level: Int = 0, val limit: Int = 1, val maximum: Int = 1, val maximumPercent: Int = 100,
        val precisePercent: Float = level * 100f / maximum, val playerGain: Float = 1f) {
        val percent get() = precisePercent.roundToInt()
        val effectiveMaximumPercent get() = maximumPercent.toFloat()
        /** What the player shows: 100 % is the administrator's ceiling, not Android's maximum. */
        val displayPercent get() = if (maximumPercent <= 0) 0 else (precisePercent * 100f / maximumPercent).roundToInt().coerceIn(0, 100)
    }
    private val audio: AudioManager = context.service()
    private val preferences = context.getSharedPreferences("repod_volume", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private var desiredPercent = preferences.getFloat("finePercent", -1f)
    private var lastNative = preferences.getInt("lastNative", -1)
    private var lastMaximum = preferences.getInt("lastMaximum", -1)
    private var changing = false
    private var gainOwner: Any? = null
    private var gainConsumer: ((Float) -> Unit)? = null
    private var appliedGain = Float.NaN
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var curveKey = ""
    private var curves = emptyList<FloatArray>()
    private var visible = false
    private var playing = false
    var sessionActive = false
        private set
    private var observing = false
    private val changed = object : BroadcastReceiver() { override fun onReceive(context: Context?, intent: Intent?) { refresh() } }
    private val settingsChanged = object : ContentObserver(handler) { override fun onChange(selfChange: Boolean) { refresh() } }
    private val devicesChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { refresh() }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { refresh() }
    }
    // Route/volume broadcasts differ between vendors. Keep a bounded fallback only during a RePod session.
    private val reconcile = object : Runnable {
        override fun run() { if (observing) { if (!shouldEnforce()) updateObservation() else { refresh(); handler.postDelayed(this, 500) } } }
    }

    init { refresh() }

    fun hostVisible(value: Boolean) {
        visible = value
        if (value) sessionActive = true else if (!contained()) sessionActive = false
        updateObservation()
    }
    fun playbackActive(value: Boolean) { playing = value; updateObservation() }
    fun endSession() { visible = false; sessionActive = false; updateObservation() }

    private fun contained() = sessionActive && context.service<ActivityManager>().lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    private fun shouldEnforce() = visible || playing || contained()
    private fun updateObservation() {
        val needed = shouldEnforce()
        if (needed && !observing) {
            observing = true
            val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(changed, filter, Context.RECEIVER_NOT_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag") context.registerReceiver(changed, filter)
            context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, settingsChanged)
            audio.registerAudioDeviceCallback(devicesChanged, handler)
            handler.post(reconcile)
        } else if (!needed && observing) {
            observing = false
            handler.removeCallbacks(reconcile)
            context.unregisterReceiver(changed)
            context.contentResolver.unregisterContentObserver(settingsChanged)
            audio.unregisterAudioDeviceCallback(devicesChanged)
        }
        refresh()
    }

    fun setMaximumPercent(percent: Int) {
        preferences.edit().putInt("maximum", percent.coerceIn(0, 100)).apply()
        refresh()
    }
    fun bindGain(owner: Any, consumer: (Float) -> Unit) {
        gainOwner = owner; gainConsumer = consumer
        refresh()
        consumer(mutableState.value.playerGain)
    }
    fun unbindGain(owner: Any) { if (gainOwner === owner) { gainOwner = null; gainConsumer = null } }

    /**
     * One press of a volume key: the next normal Android step up or down from the current setting (the same steps
     * Android uses when it handles the keys itself, e.g. with the screen off), never above the maximum.
     */
    fun step(direction: Int) {
        val state = mutableState.value
        val stepPercent = 100f / state.maximum
        val position = state.precisePercent / stepPercent
        val target = if (direction > 0) kotlin.math.floor(position + 0.01f) + 1 else kotlin.math.ceil(position - 0.01f) - 1
        setPercent(target.coerceAtLeast(0f) * stepPercent)
    }

    /** Kept for native-level callers; app controls use setPercent for sub-step precision. */
    fun setLevel(level: Int) = setPercent(level * 100f / mutableState.value.maximum)

    fun setPercent(percent: Float) {
        if (!percent.isFinite() || changing) return
        refresh()
        changing = true
        try {
            val state = mutableState.value
            desiredPercent = percent.coerceIn(0f, state.effectiveMaximumPercent)
            val nextNative = FineVolume.nativeLevel(desiredPercent, state.maximum, state.limit)
            // Attenuate before raising the native carrier. No temporary full-gain jump at step boundaries.
            applyGain(min(gain(desiredPercent, state.maximum, state.level), gain(desiredPercent, state.maximum, nextNative)))
            if (nextNative != state.level) audio.setStreamVolume(AudioManager.STREAM_MUSIC, nextNative, 0)
            lastNative = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            refreshState()
        } finally { changing = false }
    }

    fun refresh() {
        if (changing) return
        changing = true
        try { refreshState() } finally { changing = false }
    }

    private fun refreshState() {
        val maximum = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val ceiling = preferences.getInt("maximum", 100).coerceIn(0, 100)
        val limit = FineVolume.nativeLevel(ceiling.toFloat(), maximum, maximum)
        var native = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val nativePercent = native * 100f / maximum
        if (!desiredPercent.isFinite() || desiredPercent < 0 || lastMaximum < 1) desiredPercent = nativePercent
        else if (lastMaximum != maximum) desiredPercent = min(desiredPercent, nativePercent)
        // A change rePod did not make (Android handling the volume keys with the screen off or for Spotify, a new
        // output device) becomes the new setting; the maximum below still caps it.
        else if (native != lastNative) desiredPercent = nativePercent
        // An external reduction (including Android's own safe-volume restriction) must never be undone.
        desiredPercent = desiredPercent.coerceIn(0f, min(nativePercent, ceiling.toFloat()))
        if (shouldEnforce() && native > limit) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, limit, 0)
            native = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            desiredPercent = min(desiredPercent, native * 100f / maximum)
        }
        updateCurves(maximum)
        val playerGain = gain(desiredPercent, maximum, native)
        mutableState.value = State(native, limit, maximum, ceiling, desiredPercent, playerGain)
        applyGain(playerGain)
        lastNative = native; lastMaximum = maximum
        if (preferences.getFloat("finePercent", -1f) != desiredPercent ||
            preferences.getInt("lastNative", -1) != native || preferences.getInt("lastMaximum", -1) != maximum) {
            preferences.edit().putFloat("finePercent", desiredPercent).putInt("lastNative", native)
                .putInt("lastMaximum", maximum).apply()
        }
    }

    private fun applyGain(value: Float) {
        if (value == appliedGain) return
        appliedGain = value
        gainConsumer?.invoke(value)
    }
    private fun gain(percent: Float, maximum: Int, carrier: Int): Float =
        curves.minOfOrNull { FineVolume.gain(percent, maximum, carrier, it) } ?: 0f

    @Suppress("DEPRECATION")
    private fun updateCurves(maximum: Int) {
        if (Build.VERSION.SDK_INT < 28) {
            // Android 7–8 do not report per-step dB values: approximate AOSP's default media curve.
            val key = "legacy:$maximum"
            if (curveKey == key) return
            curves = listOf(FloatArray(maximum + 1) { index -> FineVolume.defaultAmplitude(index, maximum) })
            curveKey = key
            return
        }
        val routed = if (Build.VERSION.SDK_INT >= 33) runCatching {
            audio.getAudioDevicesForAttributes(attributes).map { it.type }.distinct().sorted()
        }.getOrDefault(emptyList()) else emptyList()
        val types = routed.ifEmpty {
            val connected = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
            listOf(when {
                audio.isBluetoothA2dpOn -> AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                AudioDeviceInfo.TYPE_USB_HEADSET in connected -> AudioDeviceInfo.TYPE_USB_HEADSET
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES in connected -> AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                AudioDeviceInfo.TYPE_WIRED_HEADSET in connected -> AudioDeviceInfo.TYPE_WIRED_HEADSET
                else -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            })
        }
        val key = "$maximum:$types"
        if (curveKey == key) return
        curves = types.map { type -> FloatArray(maximum + 1) { index ->
            if (index == 0) 0f else runCatching {
                val db = audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, index, type)
                if (db == Float.NEGATIVE_INFINITY) 0f else 10.0.pow(db / 20.0).toFloat().also { check(it.isFinite()) }
            }.getOrElse { index.toFloat() / maximum }
        } }
        curveKey = key
    }
}
