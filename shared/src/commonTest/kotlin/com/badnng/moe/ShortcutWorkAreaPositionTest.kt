package com.badnng.moe

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import kotlin.test.Test
import kotlin.test.assertEquals

class ShortcutWorkAreaPositionTest {
    private val belowStart = object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
            layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
            IntOffset(anchorBounds.left, anchorBounds.bottom)
    }
    private val anchor = IntRect(20, 5, 70, 25)
    private val ownerSize = IntSize(180, 100)
    private val menuSize = IntSize(120, 80)

    @Test
    fun retainsTheAnchorAndShadowOutsideTheOwner() {
        val area = IntRect(-500, -80, 540, 390)
        val position = ShortcutWorkAreaPosition(ChatShortcutPopupPosition(belowStart, 16), workArea = {
            assertEquals(anchor.center, it)
            area
        })

        assertEquals(IntOffset(4, 9), position.calculatePosition(anchor, ownerSize, LayoutDirection.Ltr, menuSize))

        val anchorAtOwnerEdge = IntRect(-10, 60, 40, 90)
        val outside = ShortcutWorkAreaPosition(ChatShortcutPopupPosition(belowStart, 16), workArea = { area })
        assertEquals(IntOffset(-26, 74),
            outside.calculatePosition(anchorAtOwnerEdge, ownerSize, LayoutDirection.Ltr, menuSize))
    }

    @Test
    fun clampsToTheSelectedMonitorAndFallsBackToTheOwner() {
        val nearEdge = IntRect(158, 60, 178, 90)
        val body = ChatShortcutPopupPosition(belowStart, 16)
        val monitor = ShortcutWorkAreaPosition(body, workArea = { IntRect(-20, -50, 205, 140) })
        val fallback = ShortcutWorkAreaPosition(body, workArea = { null })

        assertEquals(IntOffset(85, 60), monitor.calculatePosition(nearEdge, ownerSize, LayoutDirection.Ltr, menuSize))
        assertEquals(IntOffset(60, 20), fallback.calculatePosition(nearEdge, ownerSize, LayoutDirection.Ltr, menuSize))
    }
}
