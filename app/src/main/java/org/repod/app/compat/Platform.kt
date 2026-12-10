package org.repod.app.compat

import android.app.Activity
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import androidx.core.content.ContextCompat

/**
 * Small, explicit platform bridges so one APK runs from Android 7 (API 24), the first version with
 * QR provisioning, to current releases. Every branch keeps the newer platform behavior unchanged.
 */
inline fun <reified T : Any> Context.service(): T = checkNotNull(ContextCompat.getSystemService(this, T::class.java))

@Suppress("DEPRECATION")
fun Activity.showWhenLocked(enabled: Boolean) {
    if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(enabled)
    else if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
    else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
}

/** Android's boot counter identifies the current boot. */
fun Context.currentBootKey(): String? =
    Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }?.toString()
