package com.badnng.moe

import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.badnng.moe.settings.SettingsActions
import com.badnng.moe.status.RuntimeSnapshot
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class SettingsSearchWorkspaceTest {
    @Test
    fun searchUsesStableRowKeysForExistingSettings() {
        val targets = listOf(
            Triple("键盘快捷键", SettingsDestination.HELP, "shortcuts:heading"),
            Triple("按 Enter 键发送消息", SettingsDestination.CHAT, "messages:enter"),
            Triple("数据与存储", SettingsDestination.ADVANCED, "advanced:storage:heading"),
            Triple("贴纸面板动画", SettingsDestination.POWER, "sticker-power:picker"),
        )

        for ((title, destination, rowKey) in targets) {
            val result = settingsSearchResults("  $title  ").single { it.title == title }
            assertEquals(destination, result.destination)
            assertEquals(rowKey, result.rowKey)
        }
        assertTrue(settingsSearchResults("使用系统拼写检查器").none { "拼写" in it.title })
    }

    @Test
    fun narrowSettingsOpensTheActualSearchTargetAndEscapeRestoresTheQuery() {
        val state = SettingsWorkspaceState()
        val preferences = SettingsPreferences()
        var workspaceClosures = 0
        ComposePixelScene(390, 680, queueTaoFrameEffects = true) {
            val theme = remember { ThemeController(ColorSchemeMode.Light) }
            MiuixTheme(controller = theme) {
                SettingsWorkspace(
                    runtime = RuntimeSnapshot(configPath = "synthetic/settings.properties"),
                    actions = SettingsActions(),
                    features = ChatFeatureActions(),
                    preferences = preferences,
                    onPreferences = {},
                    folderPreferences = ChatFolderPreferences(),
                    onFolderPreferences = {},
                    onClose = { workspaceClosures++ },
                    onOpenConfig = {},
                    state = state,
                )
            }
        }.use { scene ->
            scene.settledFrame()
            scene.click(assertNotNull(scene.semanticsBounds {
                "搜索设置" in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty() &&
                    it.getOrNull(SemanticsActions.OnClick) != null
            }.singleOrNull()))
            scene.settledFrame()

            val query = "enter"
            scene.click(assertNotNull(scene.editors("").singleOrNull()))
            for (character in query) {
                scene.keyStroke(KeyEvent.getExtendedKeyCodeForChar(character.code), character)
                scene.settledFrame(frameCount = 1, stepMillis = 16)
            }
            scene.settledFrame()
            assertNotNull(scene.editors(query).singleOrNull(), "The actual search field accepts keyboard input.")

            val title = "按 Enter 键发送消息"
            assertTrue(scene.semanticsBounds {
                it.getOrNull(SemanticsProperties.Text).orEmpty().any { text ->
                    SettingsDestination.CHAT.title in text.text
                }
            }.isNotEmpty(), "Results show context from their settings page.")
            scene.click(assertNotNull(scene.resultButtons(title).singleOrNull()))
            scene.settledFrame()

            assertEquals(SettingsDestination.CHAT, state.destination)
            assertTrue(state.detailOpen)
            assertTrue(scene.editors(query).isEmpty(), "The outgoing search field leaves the active page.")
            assertTrue(state.listScroll.getValue(SettingsDestination.CHAT).layoutInfo.visibleItemsInfo.any {
                it.key == "messages:enter"
            }, "The search result locates the actual send-mode row within the settings page.")

            scene.keyStroke(KeyEvent.VK_ESCAPE)
            scene.settledFrame()
            assertNotNull(scene.editors(query).singleOrNull(), "Escape restores the exact search query.")
            assertNotNull(scene.resultButtons(title).singleOrNull(), "Escape restores the matching results.")

            scene.keyStroke(KeyEvent.VK_ESCAPE)
            scene.settledFrame()
            scene.click(assertNotNull(scene.resultButtons(SettingsDestination.CHAT.title).singleOrNull()))
            scene.settledFrame()
            assertTrue(state.listScroll.getValue(SettingsDestination.CHAT).layoutInfo.visibleItemsInfo.any {
                it.key == "theme:heading"
            }, "An ordinary category entry restores the page's position before the search jump.")
            assertEquals(0, workspaceClosures)
        }
    }

    private fun ComposePixelScene.editors(value: String) = unmergedSemanticsBounds {
        it.getOrNull(SemanticsProperties.EditableText)?.text == value
    }.filter { it.width > 0f && it.height > 0f }

    private fun ComposePixelScene.resultButtons(title: String) = semanticsBounds {
        it.getOrNull(SemanticsActions.OnClick) != null &&
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == title }
    }.filter { it.width > 0f && it.height > 0f }

    private fun ComposePixelScene.click(bounds: Rect) {
        val position = bounds.center
        moveTo(position.x, position.y)
        pressAt(position.x, position.y)
        releaseAt(position.x, position.y)
    }
}
