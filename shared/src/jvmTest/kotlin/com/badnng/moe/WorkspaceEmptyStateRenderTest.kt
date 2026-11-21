package com.badnng.moe

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.status.ConnectionPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class WorkspaceEmptyStateRenderTest {
    @Test
    fun unselectedConversationKeepsOneResizableDividerWithoutAnExtraBorder() {
        ComposePixelScene(1160, 796) {
            val theme = remember { ThemeController(ColorSchemeMode.Light) }
            MiuixTheme(controller = theme) {
                EmptyWorkspace()
            }
        }.use { scene ->
            val frame = scene.settledFrame()
            assertTrue(scene.semanticsBounds { config ->
                config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                    it.text == "选择一个聊天，开始阅读和发送消息"
                }
            }.isEmpty())
            val dividers = scene.semanticsBounds { config ->
                "调整聊天列表宽度" in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }
            assertEquals(1, dividers.size)
            val divider = assertNotNull(dividers.singleOrNull())
            val left = divider.left.toInt()
            // The old list border painted a second full-height line immediately before
            // the independently draggable divider. Empty list geometry excludes scrollbars.
            for (y in listOf(400, 600, 740)) {
                assertEquals(frame[left - 5, y], frame[left - 1, y],
                    "The chat-list edge must not paint a second separator at y=$y.")
            }
        }
    }

    @Test
    fun wideSurfacesExtendUnderTheCaptionWithoutTakingItsInput() {
        val captionHeight = 32
        val wallpaper = ComposePixelScene(1160, 796) {
            MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.Light) }) {
                ConversationWallpaper(Modifier.fillMaxSize(), darkTheme = false,
                    artwork = ConversationWallpaperArtwork.WORKSPACE)
            }
        }.use { it.settledFrame() }
        var cardFill = 0
        var captionClicks = 0
        ComposePixelScene(1160, 796) {
            MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.Light) }) {
                val surface = MiuixTheme.colorScheme.surfaceContainer.toArgb()
                SideEffect { cardFill = surface }
                Box(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalDesktopCaptionHeightPx provides captionHeight) {
                        EmptyWorkspace()
                    }
                    Box(Modifier.fillMaxWidth().height(captionHeight.dp).clickable { captionClicks++ })
                }
            }
        }.use { scene ->
            val frame = scene.settledFrame()
            val captionY = 16
            assertEquals(cardFill, frame[250, captionY], "The rounded list surface must start above the controls.")
            assertNotEquals(wallpaper[44, captionY], frame[44, captionY], "The glass rail must also extend to the top margin.")
            for (gutter in listOf(84, 432)) assertEquals(wallpaper[gutter, captionY], frame[gutter, captionY])
            assertEquals(wallpaper[250, 4], frame[250, 4], "The panel must keep its 8 dp top margin.")

            for (label in listOf("全部", "开始聊天", "搜索当前聊天列表", "调整聊天列表宽度", "Close tips")) {
                val control = assertNotNull(scene.description(label), label)
                assertTrue(control.top >= captionHeight, "$label intersects the window caption.")
            }
            for (x in listOf(44f, 250f)) {
                scene.pressAt(x, captionY.toFloat())
                scene.releaseAt(x, captionY.toFloat())
            }
            assertEquals(2, captionClicks)

            val close = assertNotNull(scene.description("Close tips"))
            scene.pressAt(close.center.x, close.center.y)
            scene.releaseAt(close.center.x, close.center.y)
            scene.settledFrame()
            assertNotNull(scene.description("Show tips"), "The right-hand dismissal remains reachable.")
        }
    }

    private fun ComposePixelScene.description(label: String) = semanticsBounds { config ->
        label in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.firstOrNull()

    @Composable
    private fun EmptyWorkspace() {
        val drafts = remember { mutableStateMapOf<Long, TextFieldValue>() }
        ChatWorkspace(ChatSnapshot(enabled = true, listEnd = true), ConnectionPhase.READY, drafts,
            onSettings = {}, onSelectChat = { _, _ -> }, onLoadChats = {}, onLoadOlder = {},
            onSendText = { _, _, _ -> }, onRetryMessage = { _, _ -> }, onMarkRead = {},
            windowFocused = true, features = ChatFeatureActions(), darkTheme = false,
            onDarkTheme = {}, persistUiPreferences = false)
    }
}
