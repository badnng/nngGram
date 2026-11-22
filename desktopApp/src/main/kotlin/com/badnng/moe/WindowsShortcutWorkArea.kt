package com.badnng.moe

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

/** Gets the taskbar-adjusted monitor bounds in Tao's client pixel coordinates. */
internal object WindowsShortcutWorkArea {
    private const val MONITOR_DEFAULT_TO_NEAREST = 2
    private const val MONITOR_INFO_SIZE = 40
    private const val MONITOR_INFO_WORK_RECT = 20L

    private val user32 = NativeLibrary.getInstance("user32")
    private val clientToScreen = user32.getFunction("ClientToScreen", Function.ALT_CONVENTION)
    private val monitorFromRect = user32.getFunction("MonitorFromRect", Function.ALT_CONVENTION)
    private val getMonitorInfo = user32.getFunction("GetMonitorInfoW", Function.ALT_CONVENTION)

    fun find(window: Long, anchor: IntOffset): IntRect? {
        val origin = Memory(8).use { point ->
            point.clear()
            if (clientToScreen.invokeInt(arrayOf(Pointer(window), point)) == 0) return null
            IntOffset(point.getInt(0), point.getInt(4))
        }
        val screenAnchor = origin + anchor
        val monitor = Memory(16).use { anchorRect ->
            // Use a 1-by-1 RECT so no by-value POINT marshalling is needed.
            anchorRect.setInt(0, screenAnchor.x)
            anchorRect.setInt(4, screenAnchor.y)
            anchorRect.setInt(8, screenAnchor.x + 1)
            anchorRect.setInt(12, screenAnchor.y + 1)
            monitorFromRect.invokePointer(arrayOf(anchorRect, MONITOR_DEFAULT_TO_NEAREST))
        } ?: return null
        return Memory(MONITOR_INFO_SIZE.toLong()).use { info ->
            info.setInt(0, MONITOR_INFO_SIZE)
            if (getMonitorInfo.invokeInt(arrayOf(monitor, info)) == 0) return null
            val rect = IntRect(
                left = info.getInt(MONITOR_INFO_WORK_RECT),
                top = info.getInt(MONITOR_INFO_WORK_RECT + 4),
                right = info.getInt(MONITOR_INFO_WORK_RECT + 8),
                bottom = info.getInt(MONITOR_INFO_WORK_RECT + 12),
            )
            rect.takeIf { it.width > 0 && it.height > 0 }?.translate(-origin)
        }
    }
}
