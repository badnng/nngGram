package com.badnng.moe

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class ChatDialogControlsTest {
    @Test fun editFooterKeepsResetFirstAndRoutesTheThreeActionsSeparately() {
        var modified by mutableStateOf(false)
        var canReset by mutableStateOf(false)
        val actions = mutableListOf<String>()
        ComposePixelScene(416, 96) {
            MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.Light) }) {
                Box(Modifier.fillMaxSize()) {
                    ChatDialogButtons(
                        confirmLabel = "确认",
                        onCancel = { actions += "cancel" },
                        onConfirm = { actions += "confirm" },
                        canConfirm = modified,
                        onReset = { actions += "reset"; modified = false },
                        modified = modified,
                        canReset = canReset,
                    )
                }
            }
        }.use { scene ->
            scene.settledFrame()
            assertTrue(scene.labelX("未修改") < scene.labelX("取消"))
            assertTrue(scene.labelX("取消") < scene.labelX("确认"))
            scene.clickLabel("未修改")
            scene.clickLabel("确认")
            assertTrue(actions.isEmpty())
            SwingUtilities.invokeAndWait { modified = true }
            scene.settledFrame()
            scene.clickLabel("还原")
            assertTrue(actions.isEmpty())
            scene.clickLabel("确认")
            SwingUtilities.invokeAndWait { canReset = true }
            scene.settledFrame()
            scene.clickLabel("还原")
            scene.settledFrame()
            assertTrue(scene.labelX("未修改") < scene.labelX("取消"))
            scene.clickLabel("取消")
            assertEquals(listOf("confirm", "reset", "cancel"), actions)
        }
    }

    private fun ComposePixelScene.labelBounds(label: String) = semanticsBounds {
        it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
    }.single()

    private fun ComposePixelScene.labelX(label: String) = labelBounds(label).center.x

    private fun ComposePixelScene.clickLabel(label: String) {
        val center = labelBounds(label).center
        moveTo(center.x, center.y)
        pressAt(center.x, center.y)
        releaseAt(center.x, center.y)
        settledFrame()
    }
}
