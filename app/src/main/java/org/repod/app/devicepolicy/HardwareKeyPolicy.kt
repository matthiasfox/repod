package org.repod.app.devicepolicy

import android.view.KeyEvent

/**
 * Hardware keys inside rePod. Each press of a volume key moves one normal Android volume step, never above the
 * administrator's maximum (user decision 10 December); holding a key does not repeat. System-owned power/wake
 * handling remains available. No input is recorded.
 */
object HardwareKeyPolicy {
    fun handle(event: KeyEvent, step: (Int) -> Unit): Boolean = when (event.keyCode) {
        KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_SLEEP -> false
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !event.isCanceled) {
                step(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)
            }
            true
        }
        else -> true
    }
}
