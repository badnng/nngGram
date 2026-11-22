package com.badnng.moe

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/** A small, in-memory snapshot taken before the shortcut's native window is drawn. */
internal object WindowsShortcutBackdrop {
    private const val MAX_SOURCE_EDGE = 2048
    private const val DOWNSAMPLE = 4
    private const val BLUR_RADIUS = 5
    private const val BYTES_PER_PIXEL = 4
    private const val BITMAP_INFO_HEADER_SIZE = 40
    private const val SRCCOPY = 0x00cc0020
    private const val COLORONCOLOR = 3
    private const val HALFTONE = 4

    private val user32 = NativeLibrary.getInstance("user32")
    private val gdi32 = NativeLibrary.getInstance("gdi32")
    private val clientToScreen = user32.function("ClientToScreen")
    private val getDc = user32.function("GetDC")
    private val releaseDc = user32.function("ReleaseDC")
    private val createCompatibleDc = gdi32.function("CreateCompatibleDC")
    private val deleteDc = gdi32.function("DeleteDC")
    private val createDibSection = gdi32.function("CreateDIBSection")
    private val selectObject = gdi32.function("SelectObject")
    private val deleteObject = gdi32.function("DeleteObject")
    private val setStretchMode = gdi32.function("SetStretchBltMode")
    private val setBrushOrigin = gdi32.function("SetBrushOrgEx")
    private val stretchBlt = gdi32.function("StretchBlt")
    private val flush = gdi32.function("GdiFlush")

    fun capture(window: Long, region: IntRect): ShortcutDesktopSample? {
        if (window == 0L || region.width !in 1..MAX_SOURCE_EDGE || region.height !in 1..MAX_SOURCE_EDGE) return null
        val position = Memory(8).use { point ->
            point.setInt(0, region.left)
            point.setInt(4, region.top)
            if (clientToScreen.invokeInt(arrayOf(Pointer(window), point)) == 0) return null
            IntOffset(point.getInt(0), point.getInt(4))
        }
        val width = (region.width + DOWNSAMPLE - 1) / DOWNSAMPLE
        val height = (region.height + DOWNSAMPLE - 1) / DOWNSAMPLE
        val pixels = captureDesktop(position, region.width, region.height, width, height) ?: return null
        return ShortcutDesktopSample { prepare(pixels, width, height) }
    }

    private fun prepare(pixels: ByteArray, width: Int, height: Int): ImageBitmap? {
        blur(pixels, width, height)

        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB)
        val bitmap = Bitmap()
        if (!bitmap.installPixels(info, pixels, width * BYTES_PER_PIXEL)) {
            bitmap.close()
            return null
        }
        return bitmap.setImmutable().asComposeImageBitmap()
    }

    private fun captureDesktop(position: IntOffset, sourceWidth: Int, sourceHeight: Int, width: Int, height: Int): ByteArray? {
        val screen = getDc.invokePointer(arrayOf(null)) ?: return null
        try {
            val target = createCompatibleDc.invokePointer(arrayOf(screen)) ?: return null
            try {
                Memory(BITMAP_INFO_HEADER_SIZE.toLong()).use { header ->
                    Memory(Native.POINTER_SIZE.toLong()).use { bits ->
                        header.clear()
                        bits.clear()
                        header.setInt(0, BITMAP_INFO_HEADER_SIZE)
                        header.setInt(4, width)
                        header.setInt(8, -height) // Top-down BI_RGB DIB.
                        header.setShort(12, 1) // Planes.
                        header.setShort(14, 32) // BGRA bytes, with the alpha byte undefined by GDI.
                        val dib = createDibSection.invokePointer(arrayOf(screen, header, 0, bits, null, 0)) ?: return null
                        try {
                            val previous = selectObject.invokePointer(arrayOf(target, dib)) ?: return null
                            if (Pointer.nativeValue(previous) == -1L) return null
                            try {
                                val arguments = arrayOf(target, 0, 0, width, height, screen, position.x, position.y,
                                    sourceWidth, sourceHeight, SRCCOPY)
                                val halftone = setStretchMode.invokeInt(arrayOf(target, HALFTONE)) != 0 &&
                                    setBrushOrigin.invokeInt(arrayOf(target, 0, 0, null)) != 0
                                val copied = (halftone && stretchBlt.invokeInt(arguments) != 0) ||
                                    (setStretchMode.invokeInt(arrayOf(target, COLORONCOLOR)) != 0 &&
                                        stretchBlt.invokeInt(arguments) != 0)
                                if (!copied || flush.invokeInt(emptyArray()) == 0) return null
                                return bits.getPointer(0)?.getByteArray(0, width * height * BYTES_PER_PIXEL)
                            } finally {
                                selectObject.invokePointer(arrayOf(target, previous))
                            }
                        } finally {
                            deleteObject.invokeInt(arrayOf(dib))
                        }
                    }
                }
            } finally {
                deleteDc.invokeInt(arrayOf(target))
            }
        } finally {
            releaseDc.invokeInt(arrayOf(null, screen))
        }
    }

    private fun blur(pixels: ByteArray, width: Int, height: Int) {
        val horizontal = ByteArray(pixels.size)
        blurLines(pixels, horizontal, width, height, BYTES_PER_PIXEL, width * BYTES_PER_PIXEL)
        blurLines(horizontal, pixels, height, width, width * BYTES_PER_PIXEL, BYTES_PER_PIXEL)
        for (index in 3 until pixels.size step BYTES_PER_PIXEL) pixels[index] = 0xff.toByte()
    }

    private fun blurLines(source: ByteArray, target: ByteArray, length: Int, lines: Int, step: Int, stride: Int) {
        val kernel = BLUR_RADIUS * 2 + 1
        for (line in 0 until lines) for (channel in 0..2) {
            val offset = line * stride + channel
            fun pixel(index: Int): Int = source[offset + index.coerceIn(0, length - 1) * step].toInt() and 0xff
            var sum = 0
            for (index in -BLUR_RADIUS..BLUR_RADIUS) sum += pixel(index)
            for (index in 0 until length) {
                target[offset + index * step] = ((sum + kernel / 2) / kernel).toByte()
                sum += pixel(index + BLUR_RADIUS + 1) - pixel(index - BLUR_RADIUS)
            }
        }
    }

    private fun NativeLibrary.function(name: String): Function = getFunction(name, Function.ALT_CONVENTION)
}
