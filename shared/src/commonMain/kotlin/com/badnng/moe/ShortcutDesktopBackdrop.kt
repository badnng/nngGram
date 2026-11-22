package com.badnng.moe

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope

/** Captures exterior pixels in owner-window coordinates before paint. */
class ShortcutDesktopCapture(
    val ownerSize: () -> IntSize,
    val capture: (IntRect) -> ShortcutDesktopSample?,
) {
    internal fun extendsOutside(body: IntRect): Boolean {
        val owner = ownerSize()
        return owner.width > 0 && owner.height > 0 &&
            (body.left < 0 || body.top < 0 || body.right > owner.width || body.bottom > owner.height)
    }
}

fun interface ShortcutDesktopSample {
    fun prepare(): ImageBitmap?
}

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

internal class ShortcutDesktopBackdrop(
    private val capture: ShortcutDesktopCapture,
    private val scope: CoroutineScope,
) {
    private val tiles = mutableStateOf(emptyList<Pair<IntRect, ImageBitmap>>())
    private var captured = false
    private var preparation: Job? = null

    fun prepare(body: IntRect) {
        if (captured) return
        val owner = capture.ownerSize()
        if (owner.width <= 0 || owner.height <= 0 || body.width <= 0 || body.height <= 0) return
        captured = true
        // Copy every exterior band before paint so this popup can never sample its own pixels.
        val samples = shortcutExteriorRegions(body, owner).mapNotNull { region ->
            capture.capture(region)?.let { region to it }
        }
        if (samples.isEmpty()) return
        preparation = scope.launch {
            val prepared = withContext(Dispatchers.Default) {
                samples.mapNotNull { (region, sample) ->
                    ensureActive()
                    try {
                        sample.prepare()?.let { region to it }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            ensureActive()
            tiles.value = prepared
        }
    }

    fun close() {
        captured = true
        preparation?.cancel()
        tiles.value = emptyList()
    }

    fun mixWith(workspace: Backdrop, fallback: Color): Backdrop = object : Backdrop by workspace {
        override fun DrawScope.drawBackdrop(
            density: Density,
            coordinates: LayoutCoordinates?,
            layerBlock: (GraphicsLayerScope.() -> Unit)?,
            downscaleFactor: Float,
        ) {
            val owner = capture.ownerSize()
            val start = coordinates?.windowToLocal(Offset.Zero)?.div(downscaleFactor)
            val end = coordinates?.windowToLocal(Offset(owner.width.toFloat(), owner.height.toFloat()))
                ?.div(downscaleFactor)
            val padding = ((density as? BackdropEffectScope)?.padding ?: 0f) / downscaleFactor
            if (coordinates == null || start == null || end == null || !start.isSpecified || !end.isSpecified ||
                owner.width <= 0 || owner.height <= 0 || end.x <= start.x || end.y <= start.y ||
                (start.x <= -padding && start.y <= -padding && end.x >= size.width - padding &&
                    end.y >= size.height - padding)) {
                with(workspace) { drawBackdrop(density, coordinates, layerBlock, downscaleFactor) }
                return
            }

            // Miuix already translates to the padded recording origin. Assemble a single
            // opaque input so the blur averages across the owner edge in either direction.
            drawRect(fallback, topLeft = Offset(-padding, -padding), size = size)
            clipRect(start.x, start.y, end.x, end.y, ClipOp.Difference) {
                tiles.value.forEach { (region, image) ->
                    val a = coordinates.windowToLocal(Offset(region.left.toFloat(), region.top.toFloat())) / downscaleFactor
                    val b = coordinates.windowToLocal(Offset(region.right.toFloat(), region.bottom.toFloat())) / downscaleFactor
                    if (a.isSpecified && b.isSpecified) {
                        withTransform({
                            translate(a.x, a.y)
                            scale((b.x - a.x) / image.width, (b.y - a.y) / image.height, Offset.Zero)
                        }) {
                            drawImage(image, dstSize = IntSize(image.width, image.height), filterQuality = FilterQuality.Low)
                        }
                    }
                }
            }
            clipRect(start.x, start.y, end.x, end.y) {
                with(workspace) { drawBackdrop(density, coordinates, layerBlock, downscaleFactor) }
            }
        }
    }
}
