package com.badnng.moe

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.input.TextFieldValue
import com.badnng.moe.chat.*
import java.awt.event.KeyEvent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.*
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class ConversationMessageSelectionRenderTest {
    @Test fun menuEntersSelectionAndOnlyAllItemPermissionsReachTheToolbar() {
        val chat = ChatItem(10, "Selection test chat")
        val token = ChatToken(1, 1, chat.id)
        val snapshot = ChatSnapshot(enabled = true, token = token, selected = chat, historyEnd = true,
            messages = persistentListOf(ChatMessage(1, chat.id, text = "First synthetic message"),
                ChatMessage(2, chat.id, text = "Second synthetic message")))
        val bounds = ConcurrentHashMap<Long, Rect>()
        val requested = CopyOnWriteArrayList<List<Long>>()
        val initialDraft = TextFieldValue("Draft remains in composer")
        var draft by mutableStateOf(initialDraft)
        val features = ChatFeatureActions(loadMessageBatchCapabilities = { owner, ids, complete ->
            assertEquals(token, owner)
            requested.add(ids)
            complete(ChatResult(MessageBatchCapabilities(canForward = true, canDeleteForSelf = ids.size == 1)))
        })
        ComposePixelScene(580, 680) {
            val theme = remember { ThemeController(ColorSchemeMode.Light) }
            CompositionLocalProvider(LocalConversationPreviewMessageBounds provides { id, rectangle ->
                if (rectangle != null) bounds[id] = rectangle else bounds.remove(id)
            }) {
                MiuixTheme(controller = theme) {
                    ConversationPane(snapshot, chat, draft, { draft = it }, null,
                        {}, {}, {}, {}, features, true, {}, {}, {}, {}, false)
                }
            }
        }.use { scene ->
            scene.settledFrame(20)
            val source = assertNotNull(bounds[1L])
            scene.secondaryClickAt(source.center.x, source.center.y)
            scene.settledFrame(20)
            scene.click(scene.buttonBounds("选择"))
            scene.await { scene.action("删除所选消息").isNotEmpty() }
            assertTrue(scene.text("已选 1 条").isNotEmpty())
            assertTrue(scene.action("删除所选消息").isNotEmpty())
            scene.click(assertNotNull(bounds[2L]))
            scene.await { requested.lastOrNull() == listOf(1L, 2L) && scene.action("转发所选消息").isNotEmpty() }
            assertTrue(scene.text("已选 2 条").isNotEmpty())
            assertTrue(scene.action("删除所选消息").isEmpty())
            assertTrue(scene.action("转发所选消息").isNotEmpty())
            assertEquals(listOf(1L, 2L), requested.last())
            scene.keyStroke(KeyEvent.VK_ESCAPE)
            scene.settledFrame(20)
            assertTrue(scene.text("已选 2 条").isEmpty())
            assertTrue(scene.text(chat.title).isNotEmpty())
            assertEquals(initialDraft, draft)
        }
    }

    private fun ComposePixelScene.click(rect: Rect) {
        pressAt(rect.center.x, rect.center.y)
        releaseAt(rect.center.x, rect.center.y)
    }

    private fun ComposePixelScene.await(condition: () -> Boolean) {
        repeat(50) {
            settledFrame(2)
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue(condition(), "The selection toolbar did not settle")
    }

    private fun ComposePixelScene.action(label: String): List<Rect> = semanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

    private fun ComposePixelScene.text(label: String): List<Rect> = semanticsBounds {
        it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
    }
}
