package org.repod.app.devicepolicy

import android.view.KeyEvent

/** No input is recorded. System-owned power/wake handling remains available. */
object HardwareKeyPolicy {
    fun handle(event: KeyEvent, adjustVolume: (Int) -> Unit): Boolean = when (event.keyCode) {
        KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_SLEEP -> false
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !event.isCanceled) {
                adjustVolume(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)
            }
            true
        }
        else -> true
    }
}
