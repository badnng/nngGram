package com.badnng.moe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathIterator
import androidx.compose.ui.graphics.PathSegment
import androidx.compose.ui.layout.LayoutCoordinates
import com.sun.jna.Library
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import dev.nucleusframework.window.tao.popup.TaoWindowsPopupPanel

@Composable
internal fun rememberWindowsLiveShortcutBackdrop(): ShortcutLiveBackdrop {
    val panel = TaoWindowsPopupPanel.Local.current
    return remember(panel) { WindowsLiveShortcutBackdrop(panel) }
}

private class WindowsLiveShortcutBackdrop(private val panel: () -> TaoWindowsPopupPanel?) : ShortcutLiveBackdrop {
    private var handle: Pointer? = null
    private var failed = false
    private val points = FloatArray(8)
    private val commands = FloatArray(512)
    private val previousCommands = FloatArray(commands.size)
    private var previousCount = 0
    private var previousOpacity = -1f

    override fun isAvailable(): Boolean {
        if (failed) return false
        if (handle != null) return true
        val popup = panel() ?: return false
        handle = runCatching {
            bridge?.create?.invokePointer(arrayOf(Pointer(popup.ownerHwnd), Pointer(popup.popupState)))
        }.getOrNull()
        failed = handle == null
        return !failed
    }

    override fun reveal(path: Path, coordinates: LayoutCoordinates, clipTop: Float, opacity: Float): Boolean {
        if (!isAvailable()) return false
        val origin = panel()?.originInWindow ?: return false
        val iterator = path.iterator(PathIterator.ConicEvaluation.AsQuadratics, tolerance = 0.25f)
        var count = 0
        while (iterator.hasNext()) {
            val type = iterator.next(points)
            val (command, start, end) = when (type) {
                PathSegment.Type.Move -> Triple(0f, 0, 2)
                PathSegment.Type.Line -> Triple(1f, 2, 4)
                PathSegment.Type.Quadratic -> Triple(2f, 2, 6)
                PathSegment.Type.Cubic -> Triple(3f, 2, 8)
                PathSegment.Type.Close -> Triple(4f, 0, 0)
                PathSegment.Type.Done -> break
                PathSegment.Type.Conic -> return fail()
            }
            if (count + end - start + 1 > commands.size) return fail()
            commands[count++] = command
            for (point in start until end step 2) {
                val position = coordinates.localToWindow(Offset(points[point], points[point + 1] + clipTop))
                if (!position.x.isFinite() || !position.y.isFinite()) return fail()
                commands[count++] = position.x - origin.x
                commands[count++] = position.y - origin.y
            }
        }
        if (count == 0) return fail()

        val alpha = opacity.coerceIn(0f, 1f)
        if (previousCount == count && previousOpacity == alpha &&
            (0 until count).all { previousCommands[it] == commands[it] }) return true
        if (runCatching { bridge?.update?.invokeInt(arrayOf(handle, commands, count, alpha)) }.getOrNull() != 1) {
            return fail()
        }
        commands.copyInto(previousCommands, endIndex = count)
        previousCount = count
        previousOpacity = alpha
        return true
    }

    private fun fail(): Boolean {
        failed = true
        close()
        return false
    }

    override fun hide() {
        val existing = handle ?: return
        if (previousOpacity == 0f) return
        if (runCatching { bridge?.update?.invokeInt(arrayOf(existing, null, 0, 0f)) }.getOrNull() != 1) {
            fail()
        } else {
            previousOpacity = 0f
        }
    }

    override fun close() {
        val existing = handle ?: return
        handle = null
        runCatching { bridge?.close?.invokeVoid(arrayOf(existing)) }
    }

    private class Bridge(library: NativeLibrary) {
        val create = library.getFunction("nngShortcutBackdropCreate")
        val update = library.getFunction("nngShortcutBackdropUpdate")
        val close = library.getFunction("nngShortcutBackdropClose")
    }

    private companion object {
        val bridge by lazy {
            runCatching {
                Bridge(NativeLibrary.getInstance("/nnggram/windows/nnggram-shortcut-backdrop.dll",
                    mapOf(Library.OPTION_CLASSLOADER to WindowsLiveShortcutBackdrop::class.java.classLoader)))
            }.getOrNull()
        }
    }
}
