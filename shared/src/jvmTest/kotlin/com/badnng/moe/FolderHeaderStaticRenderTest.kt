package com.badnng.moe

import kotlinx.collections.immutable.toPersistentList

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import com.badnng.moe.chat.AccountProfile
import com.badnng.moe.chat.ChatFolderInfo
import com.badnng.moe.chat.ChatItem
import com.badnng.moe.chat.ChatListRef
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.ChatToken
import com.badnng.moe.status.ConnectionPhase
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Folder motion belongs to the body, between the fixed header and archive navigation. */
class FolderHeaderStaticRenderTest {
    private data class Configuration(val width: Int, val placement: FolderTabPlacement, val dark: Boolean, val density: Float)

    @Test
    fun actualFolderAndArchiveSelectionMovesOnlyTheListBodyAndKeepsOneInteractiveNavigation() {
        val configurations = listOf(
            Configuration(366, FolderTabPlacement.LEFT, false, 1f),
            Configuration(366, FolderTabPlacement.TOP, true, 1.25f),
            Configuration(1120, FolderTabPlacement.LEFT, true, 1f),
            Configuration(1120, FolderTabPlacement.TOP, false, 1.25f),
        )
        for ((width, placement, dark, density) in configurations) {
            val source = chats(100, "来源")
            val target = chats(200, "目标")
            val archive = chats(300, "归档")
            val mainList = chats(400, "全部")
            var snapshot by mutableStateOf(ChatSnapshot(
                enabled = true, token = ChatToken(1, 0, null), activeList = ChatListRef(1),
                folders = persistentListOf(ChatFolderInfo(1, "My Github"), ChatFolderInfo(2, "科技")),
                items = source.toPersistentList(), knownChats = (source + target + archive + mainList).toPersistentList(), listEnd = true,
                account = AccountProfile(900001, "合成测试账号"),
                unreadChats = persistentMapOf(ChatListRef() to 125, ChatListRef(2) to 24),
            ))
            val selectedLists = mutableListOf<ChatListRef>()
            val selectedChats = mutableListOf<Long>()
            var searchInk = 0
            var accountInk = 0
            val sample = "$width-$placement-${if (dark) "dark" else "light"}-$density"
            val outsideControlsX = (width - 3) * density
            val outsideControlsY = 797 * density
            ComposePixelScene((width * density).roundToInt(), (800 * density).roundToInt()) {
                val theme = remember { ThemeController(if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light) }
                val drafts = remember { mutableStateMapOf<Long, TextFieldValue>() }
                CompositionLocalProvider(LocalDensity provides Density(density)) {
                    MiuixTheme(controller = theme) {
                        val colors = MiuixTheme.colorScheme
                        searchInk = colors.onSurfaceVariantActions.toArgb()
                        accountInk = colors.onPrimary.toArgb()
                        ChatWorkspace(snapshot, ConnectionPhase.READY, drafts, onSettings = {},
                            onSelectChat = { _, id ->
                                selectedChats += id
                                // Finish this synthetic native request so a pending conversation cannot own the next list input.
                                snapshot = snapshot.copy(navigationFailureRevision = snapshot.navigationFailureRevision + 1)
                            }, onLoadChats = {}, onLoadOlder = {},
                            onSendText = { _, _, _ -> }, onRetryMessage = { _, _ -> }, onMarkRead = {},
                            windowFocused = true,
                            features = ChatFeatureActions(selectList = { _, list ->
                                selectedLists += list
                                val items = when (list.folderId) {
                                    -1 -> archive
                                    0 -> mainList
                                    2 -> target
                                    else -> source
                                }
                                snapshot = snapshot.copy(activeList = list, items = items.toPersistentList())
                            }), darkTheme = dark, onDarkTheme = {}, persistUiPreferences = false,
                            settingsFolderPreferences = ChatFolderPreferences(placement = placement))
                    }
                }
            }.use { scene ->
                scene.moveTo(outsideControlsX, outsideControlsY)
                val initial = scene.settledFrame()
                initial.save("$sample-source")
                val navigation = scene.navigationBounds()
                if (placement == FolderTabPlacement.LEFT) {
                    assertNotNull(navigation["manage"], "Left placement keeps one direct folder management control.")
                }
                if (width > 1000) assertNotNull(navigation["collapse"], "Wide navigation keeps the list-width control.")
                val sourceRow = scene.row(source.first().title)
                val avatar = navigation.getValue("avatar")
                val firstFolder = navigation.getValue("folder:全部")
                if (width > 1000 && placement == FolderTabPlacement.LEFT) {
                    assertTrue(avatar.right < sourceRow.left && avatar.bottom < firstFolder.top,
                        "The real account avatar belongs to the top of the left rail, above the native folders.")
                    assertTrue(firstFolder.top < navigation.getValue("folder:My Github").top &&
                        navigation.getValue("folder:My Github").top < navigation.getValue("folder:科技").top,
                        "The rail must retain the native folder order below the avatar.")
                } else {
                    assertTrue(avatar.left >= sourceRow.left && avatar.right <= sourceRow.right &&
                        avatar.bottom <= navigation.getValue("search").top,
                        "Top placement or a narrow window keeps one account button in the card header.")
                }
                assertTrue(navigation.getValue("archive").top > sourceRow.bottom,
                    "The unique archive entry belongs to the bottom bar, below the list body.")
                val masks = listOf(
                    inkMask("search", initial, navigation.getValue("search"), searchInk, 7f * density),
                    inkMask("avatar", initial, navigation.getValue("avatar"), accountInk, 10f * density),
                    archiveIconMask(initial, navigation.getValue("archive"), density),
                )
                scene.click(navigation.getValue("folder:科技"))
                scene.moveTo(outsideControlsX, outsideControlsY)
                assertEquals(listOf(ChatListRef(2)), selectedLists)
                var enteringRow: Rect? = null
                var intermediate: ComposePixelFrame? = null
                repeat(5) { index ->
                    val frame = scene.settledFrame(1)
                    if (index == 0 || index == 2 || index == 4) frame.save("$sample-switch-${index + 1}")
                    assertEquals(navigation, scene.navigationBounds(),
                        "The header, folders and footer must stay fixed with one copy at frame ${index + 1}, $sample.")
                    masks.forEach { it.assertStillPainted(frame, "Stationary glyphs must not fade or replay entry at frame ${index + 1}, $sample") }
                    val candidate = if (index >= 1 && enteringRow == null) scene.row(target.first().title) else null
                    if (candidate != null && candidate.left > sourceRow.left + 3f * density &&
                        bodyChanges(initial, frame, sourceRow, navigation.getValue("archive").top) > 500) {
                        enteringRow = candidate
                        intermediate = frame
                        frame.save("$sample-moving-body")
                        assertTrue(scene.rows(source.first().title).isEmpty(),
                            "The retained old body must immediately leave the interactive/accessibility tree.")
                        // This x is within the departing source row, before the entering
                        // target row's shifted left edge, so it cannot accidentally click B.
                        val oldX = sourceRow.left + 1.5f * density
                        assertTrue(oldX < candidate.left,
                            "The sampled target row must still be genuinely moving in from the right.")
                        scene.clickAt(oldX, sourceRow.center.y)
                        assertTrue(selectedChats.isEmpty(), "The painted outgoing folder body must reject clicks.")
                        scene.click(candidate)
                        assertEquals(listOf(target.first().id), selectedChats,
                            "Only the current target folder's real rows may accept input during the body animation.")
                        scene.moveTo(outsideControlsX, outsideControlsY)
                    }
                }
                val final = scene.settledFrame()
                final.save("$sample-target")
                val finalRow = scene.row(target.first().title)
                assertTrue(checkNotNull(enteringRow).left > finalRow.left + density,
                    "Only the actual list body must pass through intermediate horizontal positions.")
                assertEquals(navigation, scene.navigationBounds(), "The target list keeps the same single set of controls.")
                masks.forEach { it.assertStillPainted(final, "Settled controls retain their original foregrounds, $sample") }
                assertTrue(scene.rows(source.first().title).isEmpty())
                assertEquals(1, scene.rows(target.first().title).size)
                assertTrue(bodyChanges(initial, checkNotNull(intermediate), sourceRow, navigation.getValue("archive").top) > 500)
                assertTrue(bodyChanges(checkNotNull(intermediate), final, sourceRow, navigation.getValue("archive").top) > 500,
                    "The saved intermediate body must differ from both its source and target endpoints.")
                assertEquals(listOf(target.first().id), selectedChats)

                assertEquals(navigation.getValue("archive"), scene.tab("归档", selected = false))
                scene.click(navigation.getValue("archive"))
                scene.moveTo(outsideControlsX, outsideControlsY)
                assertEquals(listOf(ChatListRef(2), ChatListRef(-1)), selectedLists)
                repeat(4) {
                    scene.settledFrame(1)
                    assertEquals(navigation, scene.navigationBounds(), "Archive navigation must not shift the header or bottom bar.")
                    assertEquals(navigation.getValue("archive"), scene.tab("归档", selected = true))
                }
                scene.settledFrame()
                assertTrue(scene.rows(target.first().title).isEmpty())
                assertTrue(scene.row(archive.first().title).top < navigation.getValue("archive").top)
                scene.click(navigation.getValue("home"))
                assertEquals(listOf(ChatListRef(2), ChatListRef(-1), ChatListRef()), selectedLists)
                scene.settledFrame()
                assertEquals(navigation, scene.navigationBounds())
                assertEquals(navigation.getValue("archive"), scene.tab("归档", selected = false))
                assertTrue(scene.rows(archive.first().title).isEmpty())
                scene.row(mainList.first().title)
            }
        }
    }

    private fun chats(firstId: Long, prefix: String) = (1L..10L).map { index ->
        ChatItem(firstId + index, "$prefix 合成会话 $index", order = 100L - index)
    }

    private fun ComposePixelScene.navigationBounds(): Map<String, Rect> = buildMap {
        put("search", description("搜索当前聊天列表"))
        put("avatar", description("打开账号菜单"))
        put("start", description("开始聊天"))
        for ((key, label) in listOf("manage" to "管理文件夹", "collapse" to "收起聊天栏")) {
            val locations = descriptions(label)
            assertTrue(locations.size <= 1, "Expected at most one '$label' control; got $locations.")
            locations.singleOrNull()?.let { put(key, it) }
        }
        for (label in listOf("全部", "My Github", "科技")) put("folder:$label", tab(label))
        put("archive", tab("归档"))
        put("home", tab("聊天"))
        for (legacy in listOf("未读", "已归档")) {
            assertTrue(tabs(legacy).isEmpty(), "No legacy '$legacy' tab should be mounted beside the new controls.")
        }
    }

    private fun ComposePixelScene.tabs(label: String, selected: Boolean? = null): List<Rect> = semanticsBounds { config ->
        config.getOrNull(SemanticsProperties.Role) == Role.Tab &&
            (label in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }) &&
            (selected == null || config.getOrNull(SemanticsProperties.Selected) == selected)
    }

    private fun ComposePixelScene.tab(label: String, selected: Boolean? = null): Rect {
        val bounds = tabs(label, selected)
        return assertNotNull(bounds.singleOrNull(), "Expected exactly one '$label' tab with selected=$selected; got $bounds.")
    }

    private fun ComposePixelScene.descriptions(label: String): List<Rect> = semanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

    private fun ComposePixelScene.description(label: String): Rect =
        assertNotNull(descriptions(label).singleOrNull(), "Expected exactly one persistent header control: $label")

    private fun ComposePixelScene.rows(title: String): List<Rect> = semanticsBounds {
        it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == title }
    }

    private fun ComposePixelScene.row(title: String): Rect =
        assertNotNull(rows(title).singleOrNull(), "Expected exactly one current row: $title")

    private fun ComposePixelScene.click(bounds: Rect) = clickAt(bounds.center.x, bounds.center.y)

    private fun ComposePixelScene.clickAt(x: Float, y: Float) {
        moveTo(x, y)
        pressAt(x, y)
        releaseAt(x, y)
    }

    private data class InkPixel(val x: Int, val y: Int, val color: Int)
    private class InkMask(val label: String, val pixels: List<InkPixel>) {
        fun assertStillPainted(frame: ComposePixelFrame, message: String) {
            val persistent = pixels.count { colorDistance(it.color, frame[it.x, it.y]) <= 12 }
            assertTrue(persistent >= pixels.size * 0.97f, "$message; $label kept $persistent / ${pixels.size} solid foreground pixels.")
        }
    }

    private fun inkMask(label: String, frame: ComposePixelFrame, bounds: Rect, color: Int, inset: Float): InkMask {
        val region = buildList {
            for (y in ceil(bounds.top + inset).toInt() until floor(bounds.bottom - inset).toInt()) {
                for (x in ceil(bounds.left + inset).toInt() until floor(bounds.right - inset).toInt()) {
                    add(InkPixel(x, y, frame[x, y]))
                }
            }
        }
        val background = assertNotNull(region.groupingBy { it.color }.eachCount().maxByOrNull { it.value }?.key,
            "The $label control must provide a nonempty interior: $bounds, inset=$inset")
        // Miuix's summary foreground carries alpha. Compare its actual composited
        // raster ink with the sampled control fill, rather than treating RGB=0 with
        // alpha=.6 as opaque black (the actual light-theme glyph is RGB=101).
        val renderedInk = compositeArgb(color, background)
        val pixels = region.filter { colorDistance(it.color, renderedInk) <= 8 }
        assertTrue(pixels.size >= 6,
            "The synthetic $label control must render real glyphs before checking persistent foregrounds: " +
                "${pixels.size} pixels, foreground=${color.toUInt().toString(16)}, " +
                "fill=${background.toUInt().toString(16)}, raster=${renderedInk.toUInt().toString(16)}, bounds=$bounds.")
        return InkMask(label, pixels)
    }

    private fun archiveIconMask(frame: ComposePixelFrame, bounds: Rect, density: Float): InkMask {
        // Sample the icon area independently of the animated list color beneath the translucent footer.
        val region = buildList {
            for (y in ceil(bounds.top + 5f * density).toInt() until floor(bounds.top + 24f * density).toInt()) {
                for (x in ceil(bounds.center.x - 10f * density).toInt() until floor(bounds.center.x + 10f * density).toInt()) {
                    add(InkPixel(x, y, frame[x, y]))
                }
            }
        }
        val background = frame[(bounds.right - 5f * density).toInt(), bounds.center.y.toInt()]
        val contrast = region.maxOf { colorDistance(it.color, background) }
        val ink = region.filter { colorDistance(it.color, background) >= maxOf(45, contrast * 4 / 5) }
        assertTrue(ink.size >= 6, "The archive footer must already paint its icon before the animation.")
        return InkMask("archive", ink)
    }

    private fun bodyChanges(first: ComposePixelFrame, second: ComposePixelFrame, firstRow: Rect, footerTop: Float): Int {
        var count = 0
        for (y in ceil(firstRow.top).toInt() until floor(footerTop).toInt()) {
            for (x in ceil(firstRow.left).toInt() until floor(firstRow.right).toInt()) if (first[x, y] != second[x, y]) count++
        }
        return count
    }

    private fun ComposePixelFrame.save(name: String) {
        val directory = File(System.getProperty("java.io.tmpdir"), "folder-static-header")
        check(directory.isDirectory || directory.mkdirs())
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, width, height, IntArray(width * height) { index -> this[index % width, index / width] }, 0, width)
        check(ImageIO.write(image, "png", File(directory, "$name.png")))
    }

    companion object {
        private fun compositeArgb(foreground: Int, background: Int): Int {
            val alpha = (foreground ushr 24 and 255) / 255f
            fun channel(shift: Int): Int = (((foreground ushr shift and 255) * alpha) +
                ((background ushr shift and 255) * (1f - alpha))).roundToInt()
            return 0xff000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }

        private fun colorDistance(first: Int, second: Int): Int = maxOf(
            abs((first ushr 16 and 255) - (second ushr 16 and 255)),
            abs((first ushr 8 and 255) - (second ushr 8 and 255)),
            abs((first and 255) - (second and 255)),
        )
    }
}
