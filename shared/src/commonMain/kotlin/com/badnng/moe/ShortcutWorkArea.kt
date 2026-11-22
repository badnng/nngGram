package com.badnng.moe

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider

/** Queries the anchor's monitor in the owner scene's physical pixel coordinates. */
val LocalShortcutWorkArea = compositionLocalOf<(IntOffset) -> IntRect?> { { null } }

/** Run an existing position provider in monitor-local coordinates, then return to the owner scene. */
internal class ShortcutWorkAreaPosition(
    private val delegate: PopupPositionProvider,
    private val workArea: (IntOffset) -> IntRect?,
    private val anchor: (IntRect) -> IntOffset = { it.center },
    private val onArea: (IntRect?) -> Unit = {},
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val area = workArea(anchor(anchorBounds))
        onArea(area)
        if (area == null) return delegate.calculatePosition(anchorBounds, windowSize, layoutDirection, popupContentSize)
        val origin = area.topLeft
        return origin + delegate.calculatePosition(
            anchorBounds.translate(-origin), area.size, layoutDirection, popupContentSize,
        )
    }
}
