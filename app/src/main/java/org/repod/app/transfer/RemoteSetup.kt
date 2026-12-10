package org.repod.app.transfer

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.repod.app.R
import org.repod.app.compat.service

/**
 * "Options over Wi-Fi" (user decision 10 December): started only from the authenticated options, then it keeps
 * running in the background while rePod is used normally, also with the screen off. It ends after
 * [IDLE_MS] without a request from the browser (status polls do not count), with "End" in the browser or on
 * the device, or when the process ends. One process-wide server, so the phone and the browser see the same session.
 */
object RemoteSetup {
    const val IDLE_MS = 15 * 60_000L
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var instance: TransferServer? = null
    private var appContext: Context? = null

    fun server(context: Context): TransferServer = instance ?: synchronized(this) {
        instance ?: TransferServer(context.applicationContext).also {
            it.onEnd = ::stopSoon
            instance = it; appContext = context.applicationContext
        }
    }

    val isRunning get() = instance?.state?.value?.running == true

    /** Milliseconds until the idle limit ends the session (0 when not running). */
    fun remainingMs(): Long {
        val server = instance ?: return 0
        if (!server.state.value.running) return 0
        return (server.lastActivity + IDLE_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0)
    }

    /** Call only from the authenticated options. False without a usable Wi-Fi address. */
    fun start(context: Context): Boolean {
        val server = server(context)
        if (server.state.value.running) return true
        if (!server.start()) return false
        // The foreground service keeps network and CPU available with the screen off; without it the
        // session still works while rePod is in front.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, RemoteSetupService::class.java)) }
        main.removeCallbacks(idleCheck)
        main.postDelayed(idleCheck, CHECK_MS)
        return true
    }

    fun stop() {
        main.removeCallbacks(idleCheck)
        instance?.stop()
        appContext?.let { context -> runCatching { context.stopService(Intent(context, RemoteSetupService::class.java)) } }
    }

    /** "End" in the browser: answer the request first, then close the server. */
    fun stopSoon() { main.postDelayed(::stop, 300) }

    private val idleCheck = object : Runnable {
        override fun run() {
            if (!isRunning) { stop(); return }
            if (remainingMs() <= 0) stop() else main.postDelayed(this, CHECK_MS)
        }
    }
    private const val CHECK_MS = 5_000L
}

/**
 * Holds a partial wake lock and a Wi-Fi lock while [RemoteSetup] runs, so the computer can still reach rePod when
 * the screen is off. Never longer than the session: [RemoteSetup.stop] stops it, and it ends itself if the
 * session is gone. Its notification is hidden in the kiosk anyway; it exists because Android requires one.
 */
class RemoteSetupService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout") // bounded by the session's idle limit, released in onDestroy
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type) }
        if (!RemoteSetup.isRunning) { stopSelf(); return START_NOT_STICKY }
        if (wakeLock == null) wakeLock = service<PowerManager>().newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rePod:options-over-wifi")
            .apply { setReferenceCounted(false); acquire(RemoteSetup.IDLE_MS + 60_000) }
        @Suppress("DEPRECATION") // HIGH_PERF still keeps Wi-Fi awake where supported; newer versions keep it connected anyway
        if (wifiLock == null) wifiLock = applicationContext.service<WifiManager>().createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "rePod:options-over-wifi")
            .apply { setReferenceCounted(false); runCatching { acquire() } }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null; wifiLock = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        if (Build.VERSION.SDK_INT >= 26) service<NotificationManager>().createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.transfer_title), NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_repod)
            .setContentTitle(getString(R.string.transfer_title)).setOngoing(true).setSilent(true).build()
    }

    private companion object {
        const val CHANNEL = "options-over-wifi"
        const val NOTIFICATION_ID = 7
    }
}
