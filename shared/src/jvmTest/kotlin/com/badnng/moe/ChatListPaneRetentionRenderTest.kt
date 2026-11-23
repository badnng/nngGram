package com.badnng.moe

import kotlinx.collections.immutable.toPersistentList

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import com.badnng.moe.chat.ChatFolderInfo
import com.badnng.moe.chat.ChatItem
import com.badnng.moe.chat.ChatListRef
import com.badnng.moe.chat.ChatMessage
import com.badnng.moe.chat.ChatSearchQuery
import com.badnng.moe.chat.ChatSearchState
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.ChatToken
import com.badnng.moe.status.ConnectionPhase
import java.awt.event.KeyEvent
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Exercise the real card, search results and compact back navigation with a synthetic native actor boundary. */
class ChatListPaneRetentionRenderTest {
    @Test
    fun returningFromACompactConversationOrWorkspaceSearchRetainsListAndLabelPositions() {
        for ((density, mode, selectChat) in listOf(
            Triple(1f, ColorSchemeMode.Light, true),
            Triple(1.25f, ColorSchemeMode.Dark, false),
        )) {
            val fixture = Fixture(density, mode)
            fixture.scene().use { scene ->
                scene.settledFrame()
                assertTrue(scene.tabSelected("全部"))
                assertTrue(scene.visibleTitles().any { it.startsWith("Read") })
                assertTrue(scene.visibleTitles().any { it.startsWith("Unread") })
                assertTrue(scene.hasTwoLinePreview(density), "The test must start on the real double-line list card.")
                scene.scrollList(density)
                val vertical = scene.verticalPosition()
                assertTrue(vertical >= 3f)

                // A selected tab can deliberately be scrolled away. Remounting must
                // not run a fresh bringIntoView effect and override that position.
                scene.scrollFolderLabels()
                val horizontal = scene.horizontalPosition()
                assertTrue(horizontal > 0f, "The real folder label row must overflow and scroll.")
                val visibleRows = scene.visibleTitles()
                assertTrue(visibleRows.isNotEmpty())

                if (selectChat) {
                    scene.click(assertNotNull(scene.visibleRowBounds().firstOrNull {
                        it.top >= 155f * density && it.bottom <= 390f * density
                    }))
                    scene.settledFrame()
                    assertTrue(scene.descriptions("搜索当前聊天列表").isEmpty(),
                        "The compact list must leave composition during the conversation.")
                    scene.click(scene.description("返回聊天列表"))
                } else {
                    scene.click(assertNotNull(scene.text("打开聊天")))
                    scene.settledFrame()
                    assertTrue(scene.visibleTitles().isEmpty(), "The real search must replace the list before entering a query.")
                    scene.typeQuery(fixture, "Alpha")
                    assertTrue(scene.visibleTitles().isNotEmpty())
                    assertFalse(scene.visibleTitles().any { it.startsWith("Read") })
                    scene.scrollList(density)
                    val resultPosition = scene.verticalPosition()
                    val resultRows = scene.visibleTitles()
                    assertTrue(resultPosition >= 3f)
                    fixture.mounted.value = false
                    scene.settledFrame()
                    assertTrue(scene.visibleTitles().isEmpty())
                    fixture.mounted.value = true
                    scene.settledFrame()
                    assertTrue(scene.editableQuery("Alpha"), "The open search editor must survive workspace disposal.")
                    assertEquals(resultPosition, scene.verticalPosition(), 0.001f)
                    assertEquals(resultRows, scene.visibleTitles())
                    scene.keyStroke(KeyEvent.VK_ESCAPE)
                    scene.settledFrame()
                    assertTrue(scene.editableQuery(""), "Escape clears the retained search keyword first.")
                    assertTrue(scene.descriptions("搜索当前聊天列表").isEmpty(), "Clearing the query must keep search open.")
                    scene.keyStroke(KeyEvent.VK_ESCAPE)
                }
                scene.settledFrame()

                assertEquals(vertical, scene.verticalPosition(), 0.001f,
                    "Returning from conversation/search must retain the actual LazyColumn position.")
                assertEquals(horizontal, scene.horizontalPosition(), 1f,
                    "Returning must retain the user's horizontal label position.")
                assertTrue(scene.tabSelected("全部"), "The selected folder must survive pane disposal.")
                assertEquals(visibleRows, scene.visibleTitles(), "Returning must show the same ordinary chat rows.")
            }
        }
    }

    @Test
    fun configuredTopFolderTabsKeepTheUsersHorizontalPositionAfterSearchCloses() {
        val fixture = Fixture(1.25f, ColorSchemeMode.Dark)
        fixture.scene(topTabs = true).use { scene ->
            scene.settledFrame()
            scene.scrollList(fixture.density)
            val vertical = scene.verticalPosition()
            assertTrue(vertical >= 3f)
            scene.scrollFolderLabels()
            val horizontal = scene.horizontalPosition()
            assertTrue(horizontal > 0f, "The configured top folder labels must actually move away from the selected first tab.")

            scene.keyStroke(KeyEvent.VK_K, control = !desktopUsesCommandShortcuts, meta = desktopUsesCommandShortcuts)
            scene.settledFrame()
            assertTrue(scene.editableQuery(""), "The platform keyboard shortcut must open the production search editor.")
            scene.click(scene.description("关闭搜索"))
            scene.settledFrame()

            assertEquals(vertical, scene.verticalPosition(), 0.001f)
            assertEquals(horizontal, scene.horizontalPosition(), 0.001f,
                "The top folder strip must not reveal the first selected tab again when search closes.")
        }
    }

    @Test
    fun folderSwitchesRestoreSeparatePositionsWhileSearchAndAccountChangesResetTheirOwnViewports() {
        val fixture = Fixture(1f, ColorSchemeMode.Light)
        fixture.scene().use { scene ->
            scene.settledFrame()
            scene.scrollList(1f)
            val ordinaryPosition = scene.verticalPosition()
            assertTrue(ordinaryPosition >= 3f)
            scene.click(scene.description("搜索当前聊天列表"))
            scene.settledFrame()
            scene.typeQuery(fixture, "Alpha")
            assertEquals(0f, scene.verticalPosition(), 0.001f)
            assertTrue(scene.visibleTitles().isNotEmpty())
            assertFalse(scene.visibleTitles().any { it.startsWith("Read") })

            scene.scrollList(1f)
            assertTrue(scene.verticalPosition() >= 3f)
            scene.typeQuery(fixture, "Beta")
            assertEquals(0f, scene.verticalPosition(), 0.001f,
                "Changing the real query returns the native results to their top.")
            assertTrue(scene.visibleTitles().isNotEmpty())
            assertTrue(scene.visibleTitles().all { it.startsWith("Read Beta") })
            scene.click(scene.description("关闭搜索"))
            scene.settledFrame()
            assertEquals(ordinaryPosition, scene.verticalPosition(), 0.001f,
                "Changing search results must leave the ordinary chat list position intact.")

            scene.click(scene.tab("Synthetic folder 1"))
            scene.settledFrame()
            assertEquals(ChatListRef(1), fixture.snapshot.value.activeList)
            assertEquals(0f, scene.verticalPosition(), 0.001f)
            assertTrue(scene.tabSelected("Synthetic folder 1"))
            assertTrue(scene.visibleTitles().any { it.startsWith("Read") })
            scene.scrollList(1f)
            val folderPosition = scene.verticalPosition()
            assertTrue(folderPosition >= 3f)

            scene.click(scene.tab("全部"))
            scene.settledFrame()
            assertEquals(ordinaryPosition, scene.verticalPosition(), 0.001f)
            scene.click(scene.tab("Synthetic folder 1"))
            scene.settledFrame()
            assertEquals(folderPosition, scene.verticalPosition(), 0.001f)

            scene.click(scene.tab("归档"))
            scene.settledFrame()
            assertEquals(ChatListRef(-1), fixture.snapshot.value.activeList)
            scene.click(scene.tab("聊天"))
            scene.settledFrame()
            assertEquals(ChatListRef(), fixture.snapshot.value.activeList)
            assertEquals(ordinaryPosition, scene.verticalPosition(), 0.001f)
            assertTrue(scene.tabSelected("全部"))

            scene.scrollList(1f)
            scene.click(scene.tab("搜索"))
            scene.settledFrame()
            scene.typeQuery(fixture, "Beta")
            scene.scrollList(1f)
            fixture.snapshot.value = fixture.snapshot.value.copy(token = ChatToken(2, 0, null), search = ChatSearchState())
            scene.settledFrame()
            assertEquals(0f, scene.verticalPosition(), 0.001f)
            assertTrue(scene.tabSelected("全部"), "A new account generation must discard the old presentation state.")
            assertTrue(scene.visibleTitles().any { it.startsWith("Read") })
            assertTrue(scene.visibleTitles().any { it.startsWith("Unread") })
            scene.click(scene.description("搜索当前聊天列表"))
            scene.settledFrame()
            assertTrue(scene.editableQuery(""), "The new account's search must open with an empty editor.")
        }
    }

    @Test
    fun clickingTheActiveHorizontalFolderReturnsItsListToTheTop() {
        for (topTabs in listOf(false, true)) {
            val fixture = Fixture(1f, ColorSchemeMode.Light)
            fixture.scene(topTabs).use { scene ->
                scene.settledFrame()
                scene.click(scene.tab("Synthetic folder 1"))
                scene.settledFrame()
                scene.scrollList(1f)
                assertTrue(scene.verticalPosition() >= 3f)

                scene.click(scene.tab("Synthetic folder 1"))
                scene.settledFrame()

                assertEquals(0f, scene.verticalPosition(), 0.001f)
                assertEquals(listOf(ChatListRef(1)), fixture.listSelections)
            }
        }
    }

    private class Fixture(val density: Float, val mode: ColorSchemeMode) {
        val mounted = mutableStateOf(true)
        val rows = (0 until 80).map { index ->
            ChatItem(index + 1L, if (index % 2 == 0) "Unread Alpha $index" else "Read Beta $index",
                order = 100L - index, unreadCount = if (index % 2 == 0) 1 else 0,
                lastMessage = ChatMessage(id = index + 101L, chatId = index + 1L, text = "第一行预览\n第二行预览"))
        }
        val snapshot = mutableStateOf(ChatSnapshot(enabled = true, token = ChatToken(1, 0, null),
            items = rows.toPersistentList(), knownChats = rows.toPersistentList(), listEnd = true,
            folders = (1..6).map { ChatFolderInfo(it, "Synthetic folder $it") }.toPersistentList()))

        val searches = CopyOnWriteArrayList<ChatSearchQuery>()
        val listSelections = CopyOnWriteArrayList<ChatListRef>()
        private val features = ChatFeatureActions(
            search = { token, query, _ ->
                if (token == snapshot.value.token) {
                    searches += query
                    val results = if (query.text.isBlank()) emptyList() else rows.filter { it.title.contains(query.text, ignoreCase = true) }
                    snapshot.value = snapshot.value.copy(search = ChatSearchState(query = query, chats = results.toPersistentList(),
                        revision = snapshot.value.search.revision + 1))
                }
            },
            closeSearch = { token ->
                if (token == snapshot.value.token) snapshot.value = snapshot.value.copy(search = ChatSearchState())
            },
            selectList = { token, list ->
                if (token == snapshot.value.token) {
                    listSelections += list
                    snapshot.value = snapshot.value.copy(activeList = list)
                }
            },
        )

        fun scene(topTabs: Boolean = false) = ComposePixelScene((320 * density).roundToInt(), (500 * density).roundToInt()) {
            val current = snapshot.value
            val session = remember(current.token.generation) { ChatWorkspaceSession(current) }
            val drafts = remember(current.token.generation) { mutableStateMapOf<Long, TextFieldValue>() }
            val theme = remember { ThemeController(mode) }
            CompositionLocalProvider(LocalDensity provides Density(density)) {
                MiuixTheme(controller = theme) {
                    if (mounted.value) ChatWorkspace(current, ConnectionPhase.READY, drafts, onSettings = {},
                        onSelectChat = { token, chatId ->
                            if (token == snapshot.value.token) snapshot.value = snapshot.value.copy(
                                token = token.copy(selection = token.selection + 1, chatId = chatId),
                                selected = rows.first { it.id == chatId }, historyEnd = true)
                        }, onLoadChats = {}, onLoadOlder = {}, onSendText = { _, _, _ -> }, onRetryMessage = { _, _ -> },
                        onMarkRead = {}, windowFocused = true, features = features, darkTheme = mode == ColorSchemeMode.Dark,
                        onDarkTheme = {}, persistUiPreferences = false, session = session,
                        settingsFolderPreferences = ChatFolderPreferences(
                            placement = if (topTabs) FolderTabPlacement.TOP else FolderTabPlacement.LEFT))
                }
            }
        }
    }

    private fun ComposePixelScene.scrollList(density: Float) {
        repeat(3) {
            scrollAt(160f * density, 350f * density, deltaY = 4f)
            settledFrame(8)
        }
    }

    private fun ComposePixelScene.typeQuery(fixture: Fixture, query: String) {
        click(description("搜索消息"))
        settledFrame(2, 16)
        keyStroke(KeyEvent.VK_A, control = !desktopUsesCommandShortcuts, meta = desktopUsesCommandShortcuts)
        settledFrame(2, 16)
        keyStroke(KeyEvent.VK_BACK_SPACE)
        settledFrame(2, 16)
        assertTrue(editableQuery(""), "Actual select-all and deletion must clear the controlled editor.")
        query.forEach { character ->
            keyStroke(KeyEvent.getExtendedKeyCodeForChar(character.code), character)
            settledFrame(2, 16)
        }
        assertTrue(editableQuery(query), "Actual keyboard input must set the production search editor.")
        val deadline = System.nanoTime() + 1_500_000_000L
        while (fixture.searches.lastOrNull()?.text != query && System.nanoTime() < deadline) {
            settledFrame(2, 16)
            Thread.sleep(25)
        }
        assertEquals(query, fixture.searches.lastOrNull()?.text, "Debounced search must send the exact editor query.")
        settledFrame()
    }

    private fun ComposePixelScene.scrollFolderLabels() {
        val tab = tab("全部")
        scrollAt(tab.center.x, tab.center.y, deltaY = 12f)
        settledFrame()
    }

    private fun ComposePixelScene.tab(label: String): Rect = assertNotNull(semanticsBounds {
        it.getOrNull(SemanticsProperties.Role) == Role.Tab && it.hasText(label)
    }.firstOrNull { it.width > 0 && it.height > 0 }, "Missing visible tab $label")

    private fun ComposePixelScene.descriptions(label: String): List<Rect> = semanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.filter { it.width > 0 && it.height > 0 }

    private fun ComposePixelScene.description(label: String): Rect =
        assertNotNull(descriptions(label).firstOrNull(), "Missing accessible control $label")

    private fun ComposePixelScene.text(label: String): Rect? = semanticsBounds { it.hasText(label) }
        .firstOrNull { it.width > 0 && it.height > 0 }

    private fun ComposePixelScene.hasTwoLinePreview(density: Float): Boolean = unmergedSemanticsBounds {
        it.hasText("第一行预览\n第二行预览")
    }.any { it.width > 0 && it.height >= 28f * density }

    private fun SemanticsConfiguration.hasText(label: String): Boolean =
        getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }

    private fun ComposePixelScene.tabSelected(label: String): Boolean {
        var selected = false
        semanticsBounds {
            if (it.getOrNull(SemanticsProperties.Role) == Role.Tab &&
                it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }) {
                selected = it.getOrNull(SemanticsProperties.Selected) == true
            }
            false
        }
        return selected
    }

    private fun ComposePixelScene.editableQuery(query: String): Boolean = semanticsBounds {
        it.getOrNull(SemanticsProperties.EditableText)?.text == query
    }.isNotEmpty()

    private fun ComposePixelScene.visibleRowBounds(): List<Rect> = semanticsBounds {
        it.getOrNull(SemanticsProperties.Text).orEmpty().any { text ->
            text.text.startsWith("Unread Alpha") || text.text.startsWith("Read Beta")
        }
    }.filter { it.width > 0f && it.height > 0f }

    private fun ComposePixelScene.visibleTitles(): List<String> = buildList {
        semanticsBounds {
            it.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text }
                .filter { text -> text.startsWith("Unread Alpha") || text.startsWith("Read Beta") }.forEach(::add)
            false
        }
    }

    private fun ComposePixelScene.verticalPosition(): Float {
        val values = mutableListOf<Float>()
        semanticsBounds {
            it.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { range -> values += range.value() }
            false
        }
        return assertNotNull(values.maxOrNull())
    }

    private fun ComposePixelScene.horizontalPosition(): Float {
        val values = mutableListOf<Float>()
        semanticsBounds {
            it.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.let { range ->
                if (range.maxValue() > 0f) values += range.value()
            }
            false
        }
        return assertNotNull(values.maxOrNull())
    }

    private fun ComposePixelScene.click(bounds: Rect) {
        moveTo(bounds.center.x, bounds.center.y)
        pressAt(bounds.center.x, bounds.center.y)
        releaseAt(bounds.center.x, bounds.center.y)
    }
}
