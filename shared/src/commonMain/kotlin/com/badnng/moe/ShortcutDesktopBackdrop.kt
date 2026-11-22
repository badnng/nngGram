package com.badnng.moe

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Supplies a transient, already blurred sample in owner-window pixels. */
class ShortcutDesktopCapture(
    val ownerSize: () -> IntSize,
    val capture: (IntRect) -> ImageBitmap?,
)

val LocalShortcutDesktopCapture = compositionLocalOf<ShortcutDesktopCapture?> { null }

internal fun shortcutExteriorRegions(body: IntRect, owner: IntSize): List<IntRect> {
    val top = maxOf(body.top, 0)
    val bottom = minOf(body.bottom, owner.height)
    return listOf(
        IntRect(body.left, body.top, body.right, minOf(body.bottom, 0)),
        IntRect(body.left, maxOf(body.top, owner.height), body.right, body.bottom),
        IntRect(body.left, top, minOf(body.right, 0), bottom),
        IntRect(maxOf(body.left, owner.width), top, body.right, bottom),
    ).filter { it.width > 0 && it.height > 0 }
}

internal class ShortcutDesktopBackdrop(private val capture: ShortcutDesktopCapture) {
    private var tiles: List<Pair<IntRect, ImageBitmap>>? = null

    fun prepare(body: IntRect) {
        if (tiles != null) return
        val owner = capture.ownerSize()
        if (owner.width <= 0 || owner.height <= 0 || body.width <= 0 || body.height <= 0) return
        // Keep this sample for the popup's lifetime so resizing cannot sample the popup itself.
        tiles = shortcutExteriorRegions(body, owner).mapNotNull { region ->
            capture.capture(region)?.let { region to it }
        }
    }

    fun draw(scope: DrawScope, coordinates: LayoutCoordinates, ownerPath: Path, fallback: Color) = with(scope) {
        val owner = capture.ownerSize()
        if (owner.width <= 0 || owner.height <= 0) return@with
        val ownerStart = coordinates.windowToLocal(Offset.Zero)
        val ownerEnd = coordinates.windowToLocal(Offset(owner.width.toFloat(), owner.height.toFloat()))
        if (!ownerStart.isSpecified || !ownerEnd.isSpecified) return@with
        if (ownerStart.x <= 0f && ownerStart.y <= 0f && ownerEnd.x >= size.width && ownerEnd.y >= size.height) return@with
        ownerPath.rewind()
        ownerPath.addRect(Rect(ownerStart, ownerEnd))
        clipPath(ownerPath, ClipOp.Difference) {
            drawRect(fallback)
            tiles?.forEach { (region, image) ->
                val start = coordinates.windowToLocal(Offset(region.left.toFloat(), region.top.toFloat()))
                val end = coordinates.windowToLocal(Offset(region.right.toFloat(), region.bottom.toFloat()))
                if (start.isSpecified && end.isSpecified) {
                    val x = start.x.roundToInt()
                    val y = start.y.roundToInt()
                    val width = (end.x.roundToInt() - x).coerceAtLeast(1)
                    val height = (end.y.roundToInt() - y).coerceAtLeast(1)
                    drawImage(image, dstOffset = IntOffset(x, y), dstSize = IntSize(width, height),
                        filterQuality = FilterQuality.Low)
                }
            }
        }
    }
}
