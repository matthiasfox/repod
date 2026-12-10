package org.repod.app.devicepolicy

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import org.repod.app.compat.service

/** Read-only diagnostics for the current managed-session state. */
data class DeviceStatus(val isDeviceOwner: Boolean, val isLockTaskActive: Boolean, val hasDeviceCredential: Boolean = true) {
    /** Kiosk-only product: without Device Owner and a device credential RePod shows only setup guidance. */
    val needsSetup get() = !isDeviceOwner || !hasDeviceCredential

    companion object {
        fun read(context: Context): DeviceStatus {
            return DeviceStatus(
                isDeviceOwner = context.service<DevicePolicyManager>().isDeviceOwnerApp(context.packageName),
                isLockTaskActive = context.service<ActivityManager>().lockTaskModeState == ActivityManager.LOCK_TASK_MODE_LOCKED,
                hasDeviceCredential = context.service<KeyguardManager>().isDeviceSecure,
            )
        }
    }
}
