package com.badnng.moe

import kotlinx.collections.immutable.toPersistentList

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.input.TextFieldValue
import com.badnng.moe.chat.AccountProfile
import com.badnng.moe.chat.ChatItem
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.ChatToken
import com.badnng.moe.status.ConnectionPhase
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class WorkspaceSearchTransitionRenderTest {
    @Test
    fun actualSearchAndBackProduceIntermediatePaintAndRetainTheClosingField() {
        for (width in listOf(380, 1160)) verifySearch(width)
    }

    private fun verifySearch(width: Int) {
        val snapshot = ChatSnapshot(enabled = true, token = ChatToken(1, 0, null),
            account = AccountProfile(43, "合成搜索账号"),
            items = (1..5).map { ChatItem(it.toLong(), "搜索过渡合成会话$it", order = 10L - it) }.toPersistentList(), listEnd = true)
        ComposePixelScene(width, 650) {
            val controller = remember { ThemeController(ColorSchemeMode.Light) }
            val drafts = remember { mutableStateMapOf<Long, TextFieldValue>() }
            MiuixTheme(controller = controller) {
                ChatWorkspace(snapshot, ConnectionPhase.READY, drafts, onSettings = {}, onSelectChat = { _, _ -> },
                    onLoadChats = {}, onLoadOlder = {}, onSendText = { _, _, _ -> }, onRetryMessage = { _, _ -> },
                    onMarkRead = {}, windowFocused = true, features = ChatFeatureActions(), darkTheme = false,
                    onDarkTheme = {}, persistUiPreferences = false)
            }
        }.use { scene ->
            val list = scene.settledFrame()
            val listAccount = assertNotNull(scene.description("打开账号菜单").singleOrNull())
            scene.click(assertNotNull(scene.description("搜索当前聊天列表").firstOrNull()))
            val entering = scene.settledFrame(1)
            val search = scene.settledFrame()
            assertTrue(changed(list, entering) > 50 && changed(entering, search) > 50,
                "Opening must paint a real intermediate frame before settling.")

            val account = assertNotNull(scene.description("打开账号菜单").singleOrNull(),
                "Search must expose one real account trigger with or without the left rail.")
            if (width == 1160) {
                assertEquals(listAccount, account,
                    "The left rail's account trigger must stay put while the middle pane opens search.")
            } else {
                val back = assertNotNull(scene.description("关闭搜索").singleOrNull())
                val editor = assertNotNull(scene.description("搜索消息").singleOrNull())
                assertTrue(back.right < account.left && account.right < editor.left,
                    "The narrow account trigger must stay in the left group beside the usable back action.")
            }
            scene.click(account)
            scene.settledFrame()
            assertTrue(scene.description("搜索消息").isEmpty(), "The open menu must hide the background search editor from access.")
            val closeAccount = assertNotNull(scene.description("关闭账号菜单").singleOrNull { it.width < 64f },
                "The avatar itself must remain a usable menu dismiss target.")
            scene.click(closeAccount)
            scene.settledFrame()
            assertTrue(scene.description("搜索消息").isNotEmpty(), "Closing the account menu must restore the existing search.")

            if (width == 1160) scene.keyStroke(KeyEvent.VK_ESCAPE)
            else scene.click(assertNotNull(scene.description("关闭搜索").singleOrNull()))
            val exiting = scene.settledFrame(1)
            val restored = scene.settledFrame()
            assertTrue(changed(search, exiting) > 50 && changed(exiting, restored) > 50,
                "The back action must retain its outgoing field while it slides away.")
            assertTrue(scene.description("关闭搜索").isEmpty())
            assertTrue(scene.description("搜索当前聊天列表").isNotEmpty())
            assertEquals(listAccount, assertNotNull(scene.description("打开账号菜单").singleOrNull()))
        }
    }

    private fun ComposePixelScene.description(label: String) = semanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }
    private fun ComposePixelScene.click(rect: Rect) {
        moveTo(rect.center.x, rect.center.y); pressAt(rect.center.x, rect.center.y); releaseAt(rect.center.x, rect.center.y)
    }
    private fun changed(a: ComposePixelFrame, b: ComposePixelFrame): Int {
        var count = 0
        for (y in 0 until a.height) for (x in 0 until a.width) if (a[x, y] != b[x, y]) count++
        return count
    }
}
