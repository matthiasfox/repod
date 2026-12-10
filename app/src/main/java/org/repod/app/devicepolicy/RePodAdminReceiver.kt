package org.repod.app.devicepolicy

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** Registration alone grants no ownership or policy privileges. */
class RePodAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) { RePodDevicePolicy(context).applyBranding() }
}
