package com.badnng.moe

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import com.badnng.moe.chat.BotStartState
import com.badnng.moe.chat.ChatItem
import com.badnng.moe.chat.ChatMessage
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.ChatToken
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class BotStartRenderTest {
    @Test
    fun aConfirmedEmptyBotHasOneBottomStartActionAndTheDraftReturnsAfterAcceptance() {
        val token = ChatToken(1, 1, 7)
        val chat = ChatItem(7, "测试机器人", privateUserId = 7)
        val initial = ChatSnapshot(enabled = true, token = token, selected = chat, botStart = BotStartState.CHECKING)
        var state by mutableStateOf(initial)
        val retainedDraft = TextFieldValue("之前的草稿", TextRange(1, 3))
        var draft by mutableStateOf(retainedDraft)
        var interactive by mutableStateOf(true)
        val starts = mutableListOf<ChatToken>()
        val features = ChatFeatureActions(startBot = {
            starts += it
            state = state.copy(sendPending = true)
        })
        ComposePixelScene(480, 710) {
            CompositionLocalProvider(LocalDensity provides Density(1.25f)) {
                MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.Dark) }) {
                    ConversationPane(state, chat, draft, { draft = it }, null, {}, {}, {}, {}, features,
                        false, {}, {}, {}, {}, false, modifier = Modifier.fillMaxSize(), pageInteractive = interactive)
                }
            }
        }.use { scene ->
            scene.settledFrame()
            assertTrue(scene.semanticsBounds {
                it.getOrNull(SemanticsProperties.Text).orEmpty().any { label -> label.text == "开始" }
            }.isEmpty())

            state = initial.copy(historyEnd = true, botStart = BotStartState.READY)
            scene.settledFrame()
            val action = scene.buttonBounds("开始")
            assertTrue(action.width > 400 && action.top > 600, "The Start button should fill the usable bottom row.")
            assertTrue(scene.fields().isEmpty())
            val clickStart = {
                scene.pressAt(action.center.x, action.center.y)
                scene.releaseAt(action.center.x, action.center.y)
            }
            interactive = false
            scene.settledFrame()
            clickStart()
            assertTrue(starts.isEmpty())
            interactive = true
            scene.settledFrame()
            clickStart()
            scene.settledFrame()
            clickStart()
            assertEquals(listOf(token), starts)

            state = state.copy(botStart = BotStartState.HIDDEN, sendPending = false,
                messages = persistentListOf(ChatMessage(10, 7, outgoing = true, text = "/start")))
            scene.settledFrame()
            assertEquals(1, scene.fields().size)
            assertEquals(retainedDraft, draft)
        }
    }

    private fun ComposePixelScene.fields() = unmergedSemanticsBounds { it.getOrNull(SemanticsProperties.EditableText) != null }
}
