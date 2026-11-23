package com.badnng.moe

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.window.WindowState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class DesktopWindowShortcutsTest {
    @Test
    fun controlMMinimizesTheWindowOnKeyDown() {
        val state = WindowState()
        assertTrue(handleWindowsMinimizeShortcut(KeyEvent(Key.M, KeyEventType.KeyUp, isCtrlPressed = true), state))
        assertFalse(state.isMinimized)
        assertTrue(handleWindowsMinimizeShortcut(KeyEvent(Key.M, KeyEventType.KeyDown, isCtrlPressed = true), state))
        assertTrue(state.isMinimized)
    }

    @Test
    fun ordinaryTextAndOtherModifiedKeysAreLeftToTheFocusedControl() {
        val state = WindowState()
        val events = listOf(
            KeyEvent(Key.M, KeyEventType.KeyDown),
            KeyEvent(Key.N, KeyEventType.KeyDown, isCtrlPressed = true),
            KeyEvent(Key.M, KeyEventType.KeyDown, isCtrlPressed = true, isAltPressed = true),
            KeyEvent(Key.M, KeyEventType.KeyDown, isCtrlPressed = true, isShiftPressed = true),
            KeyEvent(Key.M, KeyEventType.KeyDown, isCtrlPressed = true, isMetaPressed = true),
        )
        for (event in events) assertFalse(handleWindowsMinimizeShortcut(event, state))
        assertFalse(state.isMinimized)
    }
}
