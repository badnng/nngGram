package com.badnng.moe

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.*
import java.awt.event.KeyEvent
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Actual list measurement and Popup source capture, using synthetic chats and no account requests. */
class ChatListDensityRenderTest {
    @Test
    fun standaloneHeadingStaysCenteredWithAsymmetricControlsAndTheCardCanHostTheActualAccount() {
        for ((density, mode) in listOf(1f to ColorSchemeMode.Light, 1.25f to ColorSchemeMode.Dark)) {
            val width = (340f * density).roundToInt()
            val actions = mutableListOf<String>()
            val cardOwnsAccount = mutableStateOf(false)
            val snapshot = ChatSnapshot(enabled = true, listEnd = true, account = AccountProfile(11, "合成账号"))
            val features = ChatFeatureActions()
            ComposePixelScene(width, (500f * density).roundToInt()) {
                val theme = remember { ThemeController(mode) }
                CompositionLocalProvider(LocalDensity provides Density(density)) {
                    MiuixTheme(controller = theme) {
                        ChatListPane(
                            snapshot, onSelect = {}, onRetryLoad = {}, onSelectList = {}, onManageFolders = {},
                            features = features, onSearch = { actions += "search" }, onLockNow = { actions += "lock" },
                            leadingContent = if (cardOwnsAccount.value) ({
                                AccountAvatarButton(snapshot, features, expanded = false, onBounds = {},
                                    onClick = { actions += "account" })
                            }) else null,
                            chrome = ChatListCardChrome(onStartChat = { actions += "start" }, onOpenSettings = {},
                                onToggleCollapsed = { actions += "collapse" }),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }.use { scene ->
                scene.settledFrame()
                val search = assertNotNull(scene.descriptionBounds("搜索当前聊天列表").singleOrNull())
                val heading = assertNotNull(scene.unmergedSemanticsBounds { config ->
                    config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "聊天" }
                }.singleOrNull { it.bottom <= search.top })
                val collapse = assertNotNull(scene.descriptionBounds("收起聊天栏").singleOrNull())
                val lock = assertNotNull(scene.descriptionBounds("锁定应用").singleOrNull())
                val start = assertNotNull(scene.descriptionBounds("开始聊天").singleOrNull())
                assertTrue(abs(width / 2f - heading.center.x) <= 1f,
                    "A centered title must use the whole panel width, including the side with the lock action.")
                assertTrue(collapse.right < heading.left && heading.right < lock.left && lock.right < start.left)
                assertTrue(scene.descriptionBounds("打开账号菜单").isEmpty())
                assertTrue(scene.descriptionBounds("账号资料暂不可用").isEmpty())

                for (button in listOf(collapse, lock, start, search)) scene.click(button)
                assertEquals(listOf("collapse", "lock", "start", "search"), actions)

                cardOwnsAccount.value = true
                scene.settledFrame()
                val account = assertNotNull(scene.descriptionBounds("打开账号菜单").singleOrNull())
                val fallbackCollapse = assertNotNull(scene.descriptionBounds("收起聊天栏").singleOrNull())
                val fallbackHeading = assertNotNull(scene.unmergedSemanticsBounds { config ->
                    config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "聊天" }
                }.singleOrNull { it.bottom <= search.top })
                close(search.left, account.left, "Without a rail, the avatar is the first control on the left edge.")
                assertTrue(account.bottom <= search.top && account.right < fallbackCollapse.left)
                assertTrue(fallbackCollapse.right < fallbackHeading.left && fallbackHeading.right < lock.left)
                assertTrue(abs(width / 2f - fallbackHeading.center.x) <= 1f,
                    "Moving the avatar into the left group must leave the title centered.")
                assertTrue(scene.descriptionBounds("账号资料暂不可用").isEmpty())
                scene.click(account)
                assertEquals(listOf("collapse", "lock", "start", "search", "account"), actions)
            }
        }
    }

    @Test
    fun expandedCardsKeepTheirMeasuredWorkspaceDensityAcrossWindowSizesAndThemes() {
        for (width in listOf(280, 420)) for (density in listOf(1f, 1.25f)) {
            for (mode in listOf(ColorSchemeMode.Light, ColorSchemeMode.Dark)) {
                val fixture = Fixture(width, density, mode)
                fixture.scene().use { scene ->
                    val initialFrame = scene.settledFrame()
                    val row = scene.rowBounds(fixture.chats[0].title)
                    val second = scene.rowBounds(fixture.chats[1].title)
                    val rowPixels = (68f * density).roundToInt().toFloat()
                    val gapPixels = (12f * density).roundToInt().toFloat()
                    close(rowPixels, row.height, "The complete workspace row must measure 68dp, including its children.")
                    close(gapPixels, second.top - row.bottom, "Each item reserves a 12dp gap outside the painted row.")
                    val gapY = ((row.bottom + second.top) / 2f).roundToInt()
                    val background = initialFrame[(row.left / 2f).roundToInt(), gapY]
                    val gapStartX = (row.left + row.width * .3f).roundToInt()
                    val gapEndX = (row.left + row.width * .7f).roundToInt()
                    assertTrue((gapStartX..gapEndX).all { x ->
                        colorDistance(background, initialFrame[x, gapY]) <= 2
                    }, "The measured gap must expose the actual list background between the painted cards.")
                    val title = scene.textBounds(fixture.chats[0].title)
                    val previewText = "你：" + fixture.chats[0].lastMessage!!.text
                    val preview = scene.textBounds(previewText)
                    close(64f * density, title.left - row.left, "The title clears the measured avatar column.")
                    close((5f * density).roundToInt().toFloat(), title.top - row.top, "The title uses the 5dp top inset.")
                    close(64f * density, preview.left - row.left, "The two-line summary aligns with the title.")
                    close((27f * density).roundToInt().toFloat(), preview.top - row.top, "The summary starts below the title.")
                    val photoCenterY = (row.top + 32f * density).roundToInt()
                    val rowFill = initialFrame[(row.left + 62f * density).roundToInt(), photoCenterY]
                    val avatarDiameter = ((row.left + 1f * density).roundToInt() until
                        (row.left + 62f * density).roundToInt()).count { x ->
                        colorDistance(initialFrame[x, photoCenterY], rowFill) > 4
                    }
                    assertTrue(abs(avatarDiameter - 50f * density) <= 2f,
                        "The actual circular avatar paints 50dp inside the row, diameter=$avatarDiameter.")
                    val titleLayout = scene.textLayout(fixture.chats[0].title)
                    val previewLayout = scene.textLayout(previewText)
                    assertEquals(13.sp, titleLayout.layoutInput.style.fontSize)
                    assertEquals(FontWeight.Bold, titleLayout.layoutInput.style.fontWeight)
                    assertEquals(13.sp, previewLayout.layoutInput.style.fontSize)
                    assertEquals(FontWeight.Normal, previewLayout.layoutInput.style.fontWeight)
                    assertEquals(17.sp, previewLayout.layoutInput.style.lineHeight)
                    assertEquals(2, previewLayout.lineCount)
                    val badge = assertNotNull(scene.descriptionBounds("1000 条未读").singleOrNull())
                    assertTrue(badge.top >= row.top && badge.bottom <= row.bottom && badge.right <= row.right,
                        "The complete capped badge remains inside the workspace row.")
                    val action = scene.textButtonBounds("打开聊天")
                    val completeVisible = fixture.chats.mapNotNull { scene.rowBoundsOrNull(it.title) }.count {
                        abs(it.height - rowPixels) <= 1.5f && it.top >= row.top - 1 && it.bottom <= action.top + 1
                    }
                    val expectedVisible = floor((action.top - row.top + gapPixels) /
                        (rowPixels + gapPixels)).toInt()
                    assertEquals(expectedVisible, completeVisible,
                        "Visible capacity includes complete cards and gaps above the floating controls.")
                    val header = scene.headerBounds()
                    scene.scrollAt(width * density / 2, (row.top + action.top) / 2, deltaY = 12f)
                    scene.settledFrame()
                    assertTrue(fixture.state.forList(ChatListRef()).listState.firstVisibleItemIndex > 0)
                    assertEquals(header, scene.headerBounds(), "Scrolling the denser list must leave the mounted header coordinates fixed.")
                    writeFrame(scene.settledFrame(), "rows-$width-$density-$mode")
                }
            }
        }
    }

    @Test
    fun rightClickKeepsTheWorkspaceCardAtItsMeasuredPosition() {
        for (width in listOf(280, 420)) for (density in listOf(1f, 1.25f)) {
            for (mode in listOf(ColorSchemeMode.Light, ColorSchemeMode.Dark)) {
                val fixture = Fixture(width, density, mode)
                fixture.scene().use { scene ->
                    scene.settledFrame()
                    val source = scene.rowBounds(fixture.chats[1].title)
                    val header = scene.headerBounds()
                    scene.secondaryClickAt(source.center.x, source.center.y)
                    scene.settledFrame()
                    val lifted = assertNotNull(scene.descriptionBounds("会话卡片").singleOrNull())
                    close(source.left, lifted.left, "The original card keeps its horizontal position.")
                    close(source.top, lifted.top, "Opening the menu must leave the original card in place.")
                    close(source.width, lifted.width, "The actual source graphics layer retains its measured width.")
                    close(source.height, lifted.height, "The actual source graphics layer retains its measured height.")
                    close((68f * density).roundToInt().toFloat(), lifted.height, "The Popup must capture only the 68dp row.")
                    assertEquals(header, scene.headerBounds(), "Opening the row menu must not relayout the header.")
                    writeFrame(scene.settledFrame(), "lift-$width-$density-$mode")
                }
            }
        }
    }

    @Test
    fun workspaceCardKeepsNativeRowsAndFixedActionsAtBothDesktopDensities() {
        for ((density, mode) in listOf(1f to ColorSchemeMode.Light, 1.25f to ColorSchemeMode.Dark)) {
            val fixture = Fixture(340, density, mode)
            fixture.scene().use { scene ->
                val frame = scene.settledFrame()
                assertEquals(fixture.cardSurface, frame[2, fixture.heightPixels / 2],
                    "The unoccupied list card has its actual opaque theme surface.")
                val first = fixture.chats.first()
                val preview = "你：" + first.lastMessage!!.text
                val title = scene.rowBounds(first.title)
                val second = scene.rowBounds(fixture.chats[1].title)
                close((12f * density).roundToInt().toFloat(), second.top - title.bottom,
                    "Card rows keep the new per-item spacing outside the clickable surface.")
                assertEquals(2, scene.textLayout(preview).lineCount, "The native message preview must draw two lines.")
                assertNotNull(scene.descriptionBounds("已读").singleOrNull())
                assertNotNull(scene.descriptionBounds("已静音").singleOrNull())
                assertNotNull(scene.descriptionBounds("已置顶").singleOrNull())
                val badge = assertNotNull(scene.descriptionBounds("1000 条未读").singleOrNull())
                assertTrue(badge.bottom <= title.bottom && badge.right <= title.right)
                val numbers = scene.textLayout("999+")
                assertEquals(9.sp, numbers.layoutInput.style.fontSize)
                assertEquals(FontWeight.Bold, numbers.layoutInput.style.fontWeight)

                val searchHint = if (desktopUsesCommandShortcuts) "⌘K" else "Ctrl+K"
                val search = scene.textBounds("搜索（$searchHint）")
                val start = scene.textBounds("打开聊天")
                val tabs = listOf("搜索", "归档", "聊天", "设置").map { scene.navigationTab(it) }
                assertTrue(search.bottom < title.top)
                assertTrue(tabs.all { start.bottom < it.top })
                writeFrame(frame, "workspace-card-$density-$mode")

                scene.secondaryClickAt(second.center.x, second.center.y)
                scene.settledFrame()
                assertEquals(second, assertNotNull(scene.descriptionBounds("会话卡片").singleOrNull()),
                    "The new card's padding stays outside the popup's measured source.")
                assertEquals(search, scene.textBounds("搜索（$searchHint）"))
                scene.keyStroke(KeyEvent.VK_ESCAPE)
                scene.settledFrame()
                assertTrue(scene.descriptionBounds("会话卡片").isEmpty())

                repeat(4) {
                    scene.scrollAt(220f * density, 380f * density, deltaY = 25f)
                    scene.settledFrame(8)
                }
                assertEquals(search, scene.textBounds("搜索（$searchHint）"))
                assertEquals(start, scene.textBounds("打开聊天"))
                assertEquals(tabs, listOf("搜索", "归档", "聊天", "设置").map { scene.navigationTab(it) })
                val lastRow = scene.rowBounds(fixture.chats.last().title)
                assertTrue(lastRow.bottom < start.top - 24f * density,
                    "The last real chat and the bottom buffer must clear the floating primary action.")

                scene.click(search)
                scene.click(assertNotNull(scene.descriptionBounds("开始聊天").singleOrNull()))
                scene.click(start)
                scene.click(scene.navigationTab("搜索"))
                scene.click(scene.navigationTab("归档"))
                scene.settledFrame()
                scene.click(scene.navigationTab("聊天"))
                scene.settledFrame()
                scene.click(scene.navigationTab("设置"))
                assertEquals(listOf("search", "start", "start", "search", "list:-1", "list:0", "settings"), fixture.events)
            }
        }
    }

    @Test
    fun footerLabelsKeepContrastOverTheLiveListBackdrop() {
        for ((density, mode) in listOf(1f to ColorSchemeMode.Light, 1.25f to ColorSchemeMode.Dark)) {
            val fixture = Fixture(340, density, mode)
            fixture.scene().use { scene ->
                val populated = scene.settledFrame()
                val labels = listOf("搜索", "归档", "聊天", "设置")
                val navTop = labels.minOf { scene.navigationTab(it).top }
                val cta = scene.textBounds("打开聊天")
                assertTrue(cta.bottom < navTop)
                val foregroundBounds = labels.map { label ->
                    assertNotNull(scene.unmergedSemanticsBounds {
                        it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
                    }.singleOrNull { it.top >= navTop })
                }

                fixture.snapshot = fixture.snapshot.copy(items = persistentListOf())
                val empty = scene.settledFrame()
                val maxBackdropDelta = ((navTop.roundToInt() + 3) until populated.height).maxOf { y ->
                    (2 until populated.width - 2).maxOf { x -> colorDistance(populated[x, y], empty[x, y]) }
                }
                assertTrue(maxBackdropDelta in 1..24,
                    "The live backdrop must remain visible as slight shading under navigation: $mode, delta=$maxBackdropDelta")
                foregroundBounds.forEachIndexed { index, bounds ->
                    val base = Color(populated[2, bounds.center.y.roundToInt()]).luminance()
                    val contrast = (bounds.top.toInt() until bounds.bottom.roundToInt()).maxOf { y ->
                        (bounds.left.toInt() until bounds.right.roundToInt()).maxOf { x ->
                            val ink = Color(populated[x, y]).luminance()
                            (maxOf(base, ink) + 0.05f) / (minOf(base, ink) + 0.05f)
                        }
                    }
                    assertTrue(contrast >= 4.5f, "The painted label ${labels[index]} must remain legible: $mode, contrast=$contrast")
                }
                writeFrame(populated, "workspace-footer-$density-$mode")
            }
        }
    }

    @Test
    fun reselectingChatsOpensAKeyboardAccessibleLocalFilterWithItsOwnListState() {
        val fixture = Fixture(340, 1f, ColorSchemeMode.Light)
        val first = ChatItem(42, "Alpha unread", order = 4, unreadCount = 2)
        val differentTitle = ChatItem(13, "Beta unread", order = 3, unreadCount = 3,
            lastMessage = ChatMessage(9, 13, text = "Alpha appears only in the preview"))
        val manuallyMarked = ChatItem(77, "Alpha marked", order = 2, markedUnread = true)
        val alreadyRead = ChatItem(7, "Alpha read", order = 1)
        val unloaded = ChatItem(99, "Alpha known only", unreadCount = 10)
        val loaded = persistentListOf(first, differentTitle, manuallyMarked, alreadyRead)
        fixture.snapshot = fixture.snapshot.copy(items = loaded, knownChats = loaded.add(unloaded), selected = null)
        fixture.scene().use { scene ->
            scene.settledFrame()
            var focused = false
            scene.semanticsBounds { config ->
                if (config.getOrNull(SemanticsProperties.Role) == Role.Tab &&
                    config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "聊天" }) {
                    focused = config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() == true
                }
                false
            }
            assertTrue(focused, "The real Chats tab must support keyboard focus.")
            scene.keyStroke(KeyEvent.VK_ENTER)
            scene.settledFrame()
            assertNotNull(scene.descriptionBounds("筛选当前聊天列表").singleOrNull())
            scene.click(assertNotNull(scene.descriptionBounds("筛选聊天标题").singleOrNull()))
            "Alpha".forEach { char ->
                scene.keyStroke(KeyEvent.getExtendedKeyCodeForChar(char.code), char)
                scene.settledFrame(2)
            }
            scene.click(scene.textButtonBounds("未读"))
            scene.click(scene.textButtonBounds("应用"))
            scene.settledFrame()

            val shown = (loaded + unloaded).mapNotNull { chat -> scene.rowBoundsOrNull(chat.title)?.let { chat.id to it.top } }
                .sortedBy { it.second }.map { it.first }
            assertEquals(listOf(first.id, manuallyMarked.id), shown,
                "The filter must use native order, the loaded titles and both native unread states.")
            assertEquals(1, scene.semanticsBounds {
                it.getOrNull(SemanticsProperties.StateDescription) == "按标题和未读筛选"
            }.size)
            assertTrue(fixture.events.isEmpty(), "Local filtering must not call global search or change the native list.")

            scene.click(scene.navigationTab("聊天"))
            scene.settledFrame()
            assertEquals(1, scene.semanticsBounds { it.getOrNull(SemanticsProperties.EditableText)?.text == "Alpha" }.size)
            scene.click(scene.textButtonBounds("清除"))
            scene.settledFrame()
            loaded.forEach { assertNotNull(scene.rowBoundsOrNull(it.title)) }
            assertTrue(scene.semanticsBounds {
                it.getOrNull(SemanticsProperties.StateDescription) == "按标题和未读筛选"
            }.isEmpty())

            scene.click(scene.navigationTab("聊天"))
            scene.settledFrame()
            scene.click(scene.textButtonBounds("未读"))
            scene.click(scene.textButtonBounds("应用"))
            scene.settledFrame()
            assertEquals(1, scene.semanticsBounds { it.getOrNull(SemanticsProperties.StateDescription) == "仅未读" }.size)
            scene.click(scene.navigationTab("归档"))
            scene.settledFrame()
            assertNotNull(scene.rowBoundsOrNull(alreadyRead.title), "The new native list starts with its own unfiltered state.")
            scene.click(scene.navigationTab("聊天"))
            scene.settledFrame()
            assertEquals(listOf("list:-1", "list:0"), fixture.events)
            assertTrue(scene.descriptionBounds("筛选当前聊天列表").isEmpty())
            assertNotNull(scene.rowBoundsOrNull(alreadyRead.title))
        }
    }

    private class Fixture(val width: Int, val density: Float, val mode: ColorSchemeMode) {
        val heightPixels = (700f * density).roundToInt()
        val chats = (1L..30L).map { id ->
            val nativeStates = id == 1L
            ChatItem(id, "Synthetic chat $id", order = 100 - id,
                unreadCount = if (id == 1L) 1000 else 0, isMuted = nativeStates,
                lastReadOutboxId = if (nativeStates) id else 0L,
                pinnedLists = if (id == 2L) persistentSetOf(ChatListRef()) else persistentSetOf(),
                lastMessage = ChatMessage(id, id, date = 1_700_000_000, outgoing = nativeStates,
                    text = if (nativeStates) "Synthetic message preview wraps. ".repeat(5) else "Synthetic preview $id"))
        }.toPersistentList()
        var snapshot by mutableStateOf(ChatSnapshot(enabled = true, token = ChatToken(1, 0, null), items = chats.toPersistentList(),
            knownChats = chats.toPersistentList(), selected = chats.first(), folders = persistentListOf(ChatFolderInfo(1, "Work")), listEnd = true))
        val state = ChatListPaneState(ChatListRef())
        val events = mutableListOf<String>()
        var cardSurface = 0
            private set

        fun scene() = ComposePixelScene((width * density).roundToInt(), heightPixels) {
            val theme = remember { ThemeController(mode) }
            CompositionLocalProvider(LocalDensity provides Density(density),
                LocalDesktopChatLayout provides DesktopChatLayout(compact = width < 320, showRail = width >= 320)) {
                MiuixTheme(controller = theme) {
                    val surface = MiuixTheme.colorScheme.surfaceContainer.toArgb()
                    SideEffect { cardSurface = surface }
                    ChatListPane(snapshot, {}, {}, { list ->
                        events += "list:${list.folderId}"
                        state.selectList(list)
                        snapshot = snapshot.copy(activeList = list)
                    }, {}, modifier = Modifier.fillMaxSize(), features = ChatFeatureActions(), state = state,
                        onSearch = { events += "search" },
                        chrome = ChatListCardChrome(
                            onStartChat = { events += "start" },
                            onOpenSettings = { events += "settings" },
                            showInlineFolders = width < 320,
                        ))
                }
            }
        }
    }

    private fun ComposePixelScene.navigationTab(label: String): Rect = assertNotNull(semanticsBounds {
        it.getOrNull(SemanticsProperties.Role) == Role.Tab &&
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
    }.singleOrNull())

    private fun ComposePixelScene.textButtonBounds(label: String): Rect = assertNotNull(semanticsBounds {
        it.getOrNull(SemanticsProperties.Role) == Role.Button &&
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
    }.singleOrNull())

    private fun ComposePixelScene.click(bounds: Rect) {
        moveTo(bounds.center.x, bounds.center.y)
        pressAt(bounds.center.x, bounds.center.y)
        releaseAt(bounds.center.x, bounds.center.y)
    }

    private fun ComposePixelScene.rowBoundsOrNull(title: String): Rect? = semanticsBounds {
        it.getOrNull(SemanticsProperties.Selected) != null &&
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == title }
    }.singleOrNull()

    private fun ComposePixelScene.rowBounds(title: String): Rect = assertNotNull(rowBoundsOrNull(title))
    private fun ComposePixelScene.descriptionBounds(description: String): List<Rect> = semanticsBounds {
        description in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

    private fun ComposePixelScene.headerBounds(): List<Rect> = semanticsBounds {
        "搜索当前聊天列表" in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == "全部" || text.text == "Work" }
    }

    private fun ComposePixelScene.textBounds(text: String): Rect = assertNotNull(unmergedSemanticsBounds {
        it.getOrNull(SemanticsProperties.Text).orEmpty().any { value -> value.text == text }
    }.singleOrNull())

    private fun ComposePixelScene.textLayout(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        unmergedSemanticsBounds {
            val matches = it.getOrNull(SemanticsProperties.Text).orEmpty().any { value -> value.text == text }
            if (matches) it.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            matches
        }
        return layouts.single()
    }

    private fun close(expected: Float, actual: Float, reason: String) =
        assertTrue(abs(expected - actual) <= 1.5f, "$reason expected=$expected, actual=$actual")

    private fun colorDistance(first: Int, second: Int): Int = listOf(16, 8, 0).maxOf {
        abs((first ushr it and 255) - (second ushr it and 255))
    }

    private fun writeFrame(frame: ComposePixelFrame, name: String) {
        val directory = Path.of(System.getProperty("java.io.tmpdir"), "behavior-alignment-chat-list")
        Files.createDirectories(directory)
        val image = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until frame.height) for (x in 0 until frame.width) image.setRGB(x, y, frame[x, y])
        check(ImageIO.write(image, "png", directory.resolve("$name.png").toFile()))
    }
}
