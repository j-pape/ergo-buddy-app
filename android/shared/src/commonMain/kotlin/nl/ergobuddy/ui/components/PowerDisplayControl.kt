package nl.ergobuddy.ui.components

import androidx.compose.runtime.compositionLocalOf
import nl.ergobuddy.core.present.PowerDisplay

/**
 * How power targets are read on this device (watts or split) and the way to change it; the same remembered setting for every screen. Without a provider
 * (tests, previews) it is watts and changing does nothing.
 */
class PowerDisplayControl(val display: PowerDisplay = PowerDisplay.DEFAULT, val set: (PowerDisplay) -> Unit = {}) {
    fun toggle() = set(display.other())
}

val LocalPowerDisplay = compositionLocalOf { PowerDisplayControl() }
