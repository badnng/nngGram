package com.badnng.moe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class ChatListDividerRenderTest {
    @Test
    fun restingSplitPaintsNoLineWhileHoverStillShowsTheResizeGuide() {
        var surface = 0
        ComposePixelScene(40, 100) {
            val controller = remember { ThemeController(ColorSchemeMode.Light) }
            MiuixTheme(controller = controller) {
                val color = MiuixTheme.colorScheme.surface.toArgb()
                SideEffect { surface = color }
                Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                    Box(Modifier.offset(10.dp)) {
                        ChatListDivider({ 340.dp }, { 360.dp }, onDelta = {}, onSetWidth = {})
                    }
                }
            }
        }.use { scene ->
            scene.moveTo(35f, 50f)
            val resting = scene.settledFrame()
            for (x in 10 until 18) assertEquals(surface, resting[x, 50], "Resting split painted a line at x=$x.")
            scene.moveTo(13f, 50f)
            val hovered = scene.settledFrame()
            assertTrue((10 until 18).any { hovered[it, 50] != surface }, "Hover must still reveal the resize guide.")
        }
    }

    @Test
    fun realLayoutResizesInBothDirectionsAndKeyboardAndSemanticsCanCollapseOrRestore() {
        var observedWidth = 0
        var compositions = 0
        val state = ChatListResizeState()
        val default = 340.dp
        val maximum = 360.dp
        ComposePixelScene(600, 200) {
            val controller = remember { ThemeController(ColorSchemeMode.Light) }
            SideEffect { compositions++ }
            MiuixTheme(controller = controller) {
                WorkspaceColumns(
                    modifier = Modifier.fillMaxSize(),
                    railWidth = 0.dp,
                    listWidth = { state.width(default, maximum) },
                    list = { Box(Modifier.onSizeChanged { observedWidth = it.width }) },
                    divider = {
                        ChatListDivider(
                            width = { state.width(default, maximum) },
                            maximum = { maximum },
                            onDelta = { state.resizeBy(it, default, maximum) },
                            onSetWidth = { state.resizeTo(it, maximum) },
                        )
                    },
                    conversation = { Box(Modifier.fillMaxSize()) },
                    information = { Box {} },
                )
            }
        }.use { scene ->
            scene.settledFrame()
            assertEquals(340, observedWidth)
            val initialCompositions = compositions
            scene.pressAt(344f, 100f)
            scene.settledFrame()
            scene.dragTo(408f, 100f)
            scene.settledFrame()
            assertEquals(360, observedWidth)
            scene.dragTo(250f, 100f)
            scene.settledFrame()
            assertEquals(320, observedWidth)
            scene.releaseAt(250f, 100f)
            assertEquals(initialCompositions, compositions)

            scene.keyStroke(KeyEvent.VK_TAB)
            scene.settledFrame()
            assertTrue(scene.semanticsBounds { it.getOrNull(SemanticsProperties.Focused) == true }.isNotEmpty())
            scene.keyStroke(KeyEvent.VK_HOME)
            scene.settledFrame()
            assertEquals(72, observedWidth)
            scene.keyStroke(KeyEvent.VK_RIGHT)
            scene.settledFrame()
            assertEquals(320, observedWidth)
            scene.keyStroke(KeyEvent.VK_END)
            scene.settledFrame()
            assertEquals(360, observedWidth)

            var accepted = false
            scene.semanticsBounds { configuration ->
                configuration.getOrNull(SemanticsActions.SetProgress)?.action?.let { accepted = it(348f) }
                false
            }
            scene.settledFrame()
            assertTrue(accepted)
            assertEquals(348, observedWidth)
        }
    }
}
