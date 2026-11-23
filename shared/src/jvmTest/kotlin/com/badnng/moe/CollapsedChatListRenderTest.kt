package com.badnng.moe

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.badnng.moe.chat.ChatFolderInfo
import com.badnng.moe.chat.ChatItem
import com.badnng.moe.chat.ChatListRef
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.ChatToken
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class CollapsedChatListRenderTest {
    @Test
    fun aMinimumWidthTopLayoutRetainsAccountSearchAndScrollableFolders() {
        val snapshot = ChatSnapshot(enabled = true, listEnd = true, folders = persistentListOf(ChatFolderInfo(1, "工作")))
        val preferences = ChatFolderPreferences(placement = FolderTabPlacement.TOP)
        var accountClicks = 0
        var searchClicks = 0
        var expandClicks = 0
        var selectedList: ChatListRef? = null
        ComposePixelScene(120, 400) {
            val controller = remember { ThemeController(ColorSchemeMode.Dark) }
            CompositionLocalProvider(LocalDesktopChatLayout provides DesktopChatLayout(compact = true, showRail = false)) {
                MiuixTheme(controller = controller) {
                    ChatListPane(snapshot, onSelect = {}, onRetryLoad = {}, onSelectList = { selectedList = it },
                        onManageFolders = {}, features = ChatFeatureActions(), collapsed = true,
                        modifier = Modifier.width(72.dp).fillMaxHeight(), onSearch = { searchClicks++ },
                        leadingContent = {
                            AccountAvatarButton(snapshot, ChatFeatureActions(), expanded = false, onBounds = {},
                                onClick = { accountClicks++ })
                        },
                        folderTabs = { ChatFolderTopTabs(snapshot, { selectedList = it }, preferences) },
                        chrome = ChatListCardChrome(onStartChat = {}, onOpenSettings = {}, onToggleCollapsed = { expandClicks++ }))
                }
            }
        }.use { scene ->
            scene.settledFrame()
            val account = assertNotNull(scene.descriptionBounds("打开账号菜单").firstOrNull())
            scene.click(account)
            scene.settledFrame()
            assertEquals(1, accountClicks, "The top-layout account/settings entry must survive collapse.")
            val search = assertNotNull(scene.descriptionBounds("搜索聊天").firstOrNull())
            scene.click(search)
            scene.settledFrame()
            assertEquals(1, searchClicks)
            scene.click(assertNotNull(scene.descriptionBounds("展开聊天栏").singleOrNull()))
            scene.settledFrame()
            assertEquals(1, expandClicks)

            val firstFolder = assertNotNull(scene.descriptionBounds("全部", Role.Tab).firstOrNull())
            scene.scrollAt(firstFolder.center.x, firstFolder.center.y, deltaY = 2f)
            scene.settledFrame()
            val work = assertNotNull(scene.descriptionBounds("工作", Role.Tab).firstOrNull())
            assertTrue(work.width >= 40f, "A 72dp list must allow the last top folder to scroll fully into view.")
            scene.click(work)
            scene.settledFrame()
            assertEquals(ChatListRef(1), selectedList)
        }
    }

    @Test
    fun cappedUnreadBadgeFitsAndPaintsCompletelyInsideAMinimumWidthChatRow() {
        val chat = ChatItem(10, "Synthetic chat", order = 1, unreadCount = 1_000)
        val snapshot = ChatSnapshot(enabled = true, token = ChatToken(1, 1, chat.id),
            items = persistentListOf(chat), selected = chat, listEnd = true)
        var primary = 0
        var muted by mutableStateOf(false)
        var selectedChat: Long? = null
        ComposePixelScene(120, 400) {
            val controller = remember { ThemeController(ColorSchemeMode.Dark) }
            CompositionLocalProvider(LocalDesktopChatLayout provides DesktopChatLayout(compact = true)) {
                MiuixTheme(controller = controller) {
                    val primaryColor = MiuixTheme.colorScheme.primary.toArgb()
                    SideEffect { primary = primaryColor }
                    ChatListPane(snapshot.copy(items = persistentListOf(chat.copy(isMuted = muted))),
                        onSelect = { selectedChat = it }, onRetryLoad = {}, onSelectList = {},
                        onManageFolders = {}, features = ChatFeatureActions(), collapsed = true,
                        modifier = Modifier.width(72.dp).fillMaxHeight(),
                        chrome = ChatListCardChrome(onStartChat = {}, onOpenSettings = {}))
                }
            }
        }.use { scene ->
            val frame = scene.settledFrame()
            val row = assertNotNull(scene.descriptionBounds(chat.title).firstOrNull())
            val badge = assertNotNull(scene.descriptionBounds("1000 条未读").firstOrNull())
            assertTrue(badge.left >= row.left && badge.right <= row.right && badge.bottom <= row.bottom,
                "The 999+ badge must fit inside the avatar row at the 72dp pane minimum: $badge vs $row.")
            val fillSamples = listOf(
                (badge.left + 2).toInt() to badge.center.y.toInt(),
                (badge.right - 3).toInt() to badge.center.y.toInt(),
                badge.center.x.toInt() to (badge.top + 2).toInt(),
                badge.center.x.toInt() to (badge.bottom - 3).toInt(),
            )
            fillSamples.forEach { (x, y) ->
                assertEquals(primary, frame[x, y], "The ordinary unread badge keeps its complete accent fill at ($x, $y).")
            }
            muted = true
            val mutedFrame = scene.settledFrame()
            assertEquals(badge, scene.descriptionBounds("1000 条未读").single())
            fillSamples.forEach { (x, y) ->
                assertEquals(WorkspaceUnreadBadgeContainer.toArgb(), mutedFrame[x, y],
                    "The muted badge retains its full count and neutral fill at ($x, $y).")
            }
            assertEquals(row, scene.semanticsBounds {
                it.getOrNull(SemanticsProperties.StateDescription) == "已静音"
            }.single())

            var focused = false
            scene.semanticsBounds { config ->
                if (chat.title in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()) {
                    focused = config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() == true
                }
                false
            }
            assertTrue(focused)
            val focusedFrame = scene.settledFrame()
            val left = row.left.toInt()
            val centerY = row.center.y.toInt()
            fun nearAccent(pixel: Int): Boolean = listOf(16, 8, 0).all { shift ->
                abs((pixel shr shift and 255) - (primary shr shift and 255)) <= 28
            }
            assertTrue((left..left + 2).any { x ->
                nearAccent(focusedFrame[x, centerY]) && !nearAccent(mutedFrame[x, centerY])
            }, "Keyboard focus paints a visible accent outline on the collapsed row.")

            scene.click(badge)
            scene.settledFrame()
            assertEquals(chat.id, selectedChat, "The badge must not block selection of its chat row.")
        }
    }

    @Test
    fun expandedAndCollapsedRowsKeepNativeMentionAndUnreadBadgesDistinct() {
        val folder = ChatListRef(1)
        val original = ChatItem(10, "Synthetic mentioned chat", unreadCount = 1_000, isMuted = true,
            pinnedLists = persistentSetOf(folder), unreadMentionCount = 7)
        for (collapsed in listOf(true, false)) {
            val width = if (collapsed) 72 else 320
            var chat by mutableStateOf(original)
            var primary = 0
            var archiveColor = 0
            var selected: Long? = null
            ComposePixelScene(width, 400) {
                val mode = if (collapsed) ColorSchemeMode.Dark else ColorSchemeMode.Light
                val theme = remember { ThemeController(mode) }
                CompositionLocalProvider(LocalDesktopChatLayout provides DesktopChatLayout(compact = true)) {
                    MiuixTheme(controller = theme) {
                        val colors = MiuixTheme.colorScheme
                        SideEffect {
                            primary = colors.primary.toArgb()
                            archiveColor = if (collapsed) WorkspaceUnreadBadgeContainer.toArgb()
                                else colors.onSurfaceVariantActions.compositeOver(colors.surfaceContainer).toArgb()
                        }
                        ChatListPane(ChatSnapshot(enabled = true, activeList = folder, items = persistentListOf(chat), listEnd = true),
                            onSelect = { selected = it }, onRetryLoad = {}, onSelectList = {}, onManageFolders = {},
                            features = ChatFeatureActions(), collapsed = collapsed, modifier = Modifier.width(width.dp).fillMaxHeight(),
                            chrome = ChatListCardChrome(onStartChat = {}, onOpenSettings = {}))
                    }
                }
            }.use { scene ->
                fun boundsOf(description: String): List<Rect> = scene.unmergedSemanticsBounds {
                    description in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                }
                val normal = scene.settledFrame()
                val mention = boundsOf("7 条未读提及").single()
                val unread = boundsOf("1000 条未读").single()
                assertTrue(mention.left >= 0f && mention.right <= unread.left && unread.right <= width)
                assertTrue(normal.hasColor(mention, primary), "A regular muted chat still highlights its mention.")
                assertTrue(normal.hasColor(unread, WorkspaceUnreadBadgeContainer.toArgb()))

                scene.click(mention)
                scene.settledFrame()
                assertEquals(chat.id, selected)
                scene.moveTo(width - 1f, 399f)
                chat = chat.copy(chatLists = persistentSetOf(folder, ChatListRef(-1)))
                val archived = scene.settledFrame()
                assertEquals(mention, boundsOf("7 条未读提及").single())
                // The expanded glyph uses a translucent Miuix foreground on the idle list surface.
                assertTrue(archived.hasColor(mention, archiveColor, tolerance = 3) && !archived.hasColor(mention, primary),
                    "An archived chat has a neutral mention even in a custom folder (collapsed=$collapsed).")

                chat = chat.copy(unreadCount = 0)
                scene.settledFrame()
                assertTrue(boundsOf("1000 条未读").isEmpty())
                assertTrue(boundsOf("7 条未读提及").isNotEmpty())
                assertTrue(boundsOf("已置顶").isEmpty(), "Mention-only state takes precedence over a pin.")
                chat = chat.copy(unreadMentionCount = 0)
                scene.settledFrame()
                assertTrue(boundsOf("7 条未读提及").isEmpty())
                if (!collapsed) assertTrue(boundsOf("已置顶").isNotEmpty())
            }
        }
    }

    private fun ComposePixelFrame.hasColor(bounds: Rect, color: Int, tolerance: Int = 0): Boolean =
        (bounds.top.toInt() until bounds.bottom.toInt()).any { y ->
            (bounds.left.toInt() until bounds.right.toInt()).any { x ->
                val pixel = this[x, y]
                (0..24 step 8).all { channel ->
                    abs((pixel ushr channel and 255) - (color ushr channel and 255)) <= tolerance
                }
            }
        }

    private fun ComposePixelScene.descriptionBounds(description: String, role: Role? = null): List<Rect> = semanticsBounds { config ->
        description in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() &&
            (role == null || config.getOrNull(SemanticsProperties.Role) == role)
    }

    private fun ComposePixelScene.click(bounds: Rect) {
        moveTo(bounds.center.x, bounds.center.y)
        pressAt(bounds.center.x, bounds.center.y)
        releaseAt(bounds.center.x, bounds.center.y)
    }
}
