package com.badnng.moe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.LayoutCoordinates

/** A native background under the actual animated menu body, in that popup's own window. */
interface ShortcutLiveBackdrop {
    fun isAvailable(): Boolean
    fun reveal(path: Path, coordinates: LayoutCoordinates, clipTop: Float, opacity: Float): Boolean
    fun hide()
    fun close()
}

val LocalShortcutLiveBackdrop = compositionLocalOf<(@Composable () -> ShortcutLiveBackdrop?)?> { null }
