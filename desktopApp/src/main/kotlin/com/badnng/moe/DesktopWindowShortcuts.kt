package com.badnng.moe

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.WindowState

internal fun handleWindowsMinimizeShortcut(event: KeyEvent, state: WindowState): Boolean {
    if (event.key != Key.M || !event.isCtrlPressed || event.isAltPressed || event.isShiftPressed || event.isMetaPressed) {
        return false
    }
    return when (event.type) {
        KeyEventType.KeyDown -> {
            state.isMinimized = true
            true
        }
        KeyEventType.KeyUp -> true
        else -> false
    }
}
