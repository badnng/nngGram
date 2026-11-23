package com.badnng.moe

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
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

class SettingsPowerUiTest {
    @Test
    fun stickerAnimationSwitchesSaveIndependentlyAndDiscardUnappliedChanges() {
        val initial = SettingsPreferences(stickerLoop = false)
        var preferences by mutableStateOf(initial)
        val commits = mutableListOf<SettingsPreferences>()
        var accept = false
        val state = SettingsWorkspaceState().apply {
            destination = SettingsDestination.POWER
            detailOpen = true
        }

        ComposePixelScene(390, 680, queueTaoFrameEffects = true) {
            val theme = remember { ThemeController(ColorSchemeMode.Dark) }
            MiuixTheme(controller = theme) {
                SettingsWorkspace(
                    runtime = RuntimeSnapshot(configPath = "synthetic/settings.properties"),
                    actions = SettingsActions(),
                    features = ChatFeatureActions(),
                    preferences = preferences,
                    onPreferences = {
                        commits += it
                        if (accept) preferences = it
                    },
                    folderPreferences = ChatFolderPreferences(),
                    onFolderPreferences = {},
                    onClose = {},
                    onOpenConfig = {},
                    state = state,
                )
            }
        }.use { scene ->
            fun click(label: String) {
                val bounds = assertNotNull(scene.action(label).singleOrNull(), label)
                scene.click(bounds)
                scene.settledFrame()
            }

            val picker = "贴纸面板动画"
            val chat = "聊天贴纸动画"
            scene.settledFrame()
            scene.assertSwitch(picker, true)
            scene.assertSwitch(chat, true)

            click(picker)
            scene.assertSwitch(picker, false)
            scene.assertSwitch(chat, true)
            assertEquals(initial, preferences)
            assertTrue(commits.isEmpty())
            click("取消")
            scene.assertSwitch(picker, true)

            click(chat)
            click("保存")
            val saved = initial.copy(playChatStickerAnimations = false)
            assertEquals(listOf(saved), commits)
            assertEquals(initial, preferences)
            scene.assertSwitch(chat, false)
            accept = true
            click("保存")
            assertEquals(listOf(saved, saved), commits)
            assertEquals(saved, preferences)
            scene.assertSwitch(picker, true)
            scene.assertSwitch(chat, false)

            click(picker)
            scene.keyStroke(KeyEvent.VK_ESCAPE)
            scene.settledFrame()
            click(SettingsDestination.POWER.title)
            scene.assertSwitch(picker, true)
            scene.assertSwitch(chat, false)
            assertEquals(saved, preferences)
            assertEquals(listOf(saved, saved), commits)
        }
    }

    private fun ComposePixelScene.action(label: String) = semanticsBounds { config ->
        config.getOrNull(SemanticsActions.OnClick) != null &&
            config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
    }.filter { it.width > 0f && it.height > 0f }

    private fun ComposePixelScene.assertSwitch(label: String, checked: Boolean) {
        val state = if (checked) ToggleableState.On else ToggleableState.Off
        assertTrue(semanticsBounds { config ->
            config.getOrNull(SemanticsProperties.ToggleableState) == state &&
                config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
        }.any { it.width > 0f && it.height > 0f }, label)
    }

    private fun ComposePixelScene.click(bounds: Rect) {
        moveTo(bounds.center.x, bounds.center.y)
        pressAt(bounds.center.x, bounds.center.y)
        releaseAt(bounds.center.x, bounds.center.y)
    }
}
