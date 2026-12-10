package org.repod.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.repod.app.MainActivity
import org.repod.app.devicepolicy.RePodDevicePolicy

/** Android stops the old process during a self-update; this reopens RePod, which re-enters its kiosk. */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!Updater.consumeRequest(context) || !RePodDevicePolicy(context).isOwner) return
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
