package org.repod.app.devicepolicy

import android.annotation.SuppressLint
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle

/**
 * Answers Android's QR/managed provisioning questions (mandatory on Android 12+).
 * rePod supports only a fully managed device: it never offers a work profile. It asks Android to skip
 * its optional work-oriented education screens; Android's mandatory management notice always remains.
 * Reachable only by the system (BIND_DEVICE_ADMIN) during setup; no policies, credentials or data are read here.
 */
// Android sends these provisioning intents only on versions that define the inlined constants.
@SuppressLint("InlinedApi")
class ProvisioningActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.action) {
            DevicePolicyManager.ACTION_GET_PROVISIONING_MODE -> {
                val allowed = intent.getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES)
                val fullyManaged = DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
                if (allowed == null || fullyManaged in allowed) {
                    setResult(RESULT_OK, Intent().putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, fullyManaged)
                        .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_EDUCATION_SCREENS, true))
                } else setResult(RESULT_CANCELED)
            }
            // Policies are applied when the kiosk session starts; nothing has to be accepted here.
            DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE -> { RePodDevicePolicy(this).applyBranding(); setResult(RESULT_OK) }
            else -> setResult(RESULT_CANCELED)
        }
        finish()
    }
}
