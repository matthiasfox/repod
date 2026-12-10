package org.repod.app.devicepolicy

import android.view.KeyEvent

/**
 * Hardware keys inside rePod. Volume keys do nothing (user decision 10 December): the volume is set only with the
 * player's slider, up to the administrator's maximum. System-owned power/wake handling remains available.
 * No input is recorded.
 */
object HardwareKeyPolicy {
    fun handle(event: KeyEvent): Boolean = when (event.keyCode) {
        KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_SLEEP -> false
        else -> true
    }
}
