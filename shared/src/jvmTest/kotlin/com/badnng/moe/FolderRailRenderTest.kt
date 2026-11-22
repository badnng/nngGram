package com.badnng.moe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.badnng.moe.chat.AccountProfile
import com.badnng.moe.chat.ChatFolderInfo
import com.badnng.moe.chat.ChatListRef
import com.badnng.moe.chat.ChatSnapshot
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class FolderRailRenderTest {
    @Test
    fun fullHeightRailSamplesWallpaperAndKeepsManagementFixedWhileNativeFoldersScroll() {
        val density = 1.25f
        val width = (120 * density).roundToInt()
        val height = (290 * density).roundToInt()
        val folders = (1..12).map { ChatFolderInfo(it, "分组 $it") }.toPersistentList()
        var list by mutableStateOf(ChatListRef(1))
        var wallpaper by mutableStateOf(Color(0xFF68994C))
        var railSize = IntSize.Zero
        var accountClicks = 0
        var managementClicks = 0
        var selectedInk = 0
        ComposePixelScene(width, height) {
            CompositionLocalProvider(LocalDensity provides Density(density)) {
                MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.Light) }) {
                    selectedInk = MiuixTheme.colorScheme.primary.toArgb()
                    val backdrop = rememberChatWallpaperBackdrop()
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.matchParentSize().chatBackdropSource(backdrop).background(wallpaper))
                        CompositionLocalProvider(LocalWorkspaceWallpaperBackdrop provides backdrop) {
                            ChatFolderRail(
                                ChatSnapshot(enabled = true, account = AccountProfile(43, "Synthetic account"),
                                    activeList = list, folders = folders, mainListPosition = 1,
                                    unreadChats = persistentMapOf(ChatListRef(1) to 24)),
                                onSelect = { list = it },
                                modifier = Modifier.onSizeChanged { railSize = it },
                                features = ChatFeatureActions(),
                                accountMenuOpen = false,
                                onAccountBounds = {},
                                onAccount = { accountClicks++ },
                                onManageFolders = { managementClicks++ },
                            )
                        }
                    }
                }
            }
        }.use { scene ->
            val before = scene.settledFrame()
            assertEquals(IntSize((72 * density).roundToInt(), height), railSize)
            val account = scene.description("打开账号菜单")
            val first = scene.folder("分组 1", selected = true)
            val main = scene.folder("全部", selected = false)
            assertTrue(account.bottom < first.top, "The account button has its own area above the native folders.")
            assertTrue(first.top < main.top, "Use TDLib's explicit place for the main list.")
            val badge = scene.description("24 条未读")
            assertTrue(badge.center.x > first.center.x && badge.center.y < first.center.y)
            assertTrue(before.hasInk(first, selectedInk), "The selected native folder must use the accent.")
            val button = scene.description("管理文件夹")
            assertTrue(button.bottom <= height && button.top > height - 65 * density)

            scene.moveTo(account.center.x, account.center.y)
            scene.pressAt(account.center.x, account.center.y)
            scene.releaseAt(account.center.x, account.center.y)
            assertEquals(1, accountClicks)
            scene.moveTo(main.center.x, main.center.y)
            scene.pressAt(main.center.x, main.center.y)
            scene.releaseAt(main.center.x, main.center.y)
            assertEquals(ChatListRef(), list)
            scene.moveTo(width - 3f, height - 3f)
            val selectedFrame = scene.settledFrame()
            assertTrue(selectedFrame.hasInk(scene.folder("全部", selected = true), selectedInk),
                "The accent follows the actual selection after pointer feedback settles.")
            val x = 5
            val y = height / 2
            wallpaper = Color(0xFF537BAF)
            val after = scene.settledFrame()
            assertTrue(selectedFrame[x, y] != after[x, y], "The rail must react to the underlying wallpaper.")

            scene.moveTo(first.center.x, main.center.y)
            repeat(8) {
                scene.scrollAt(first.center.x, main.center.y, deltaY = 10f)
                scene.settledFrame(4, 32)
            }
            assertEquals(button, scene.description("管理文件夹"), "The bottom button stays anchored while rows scroll.")
            assertEquals(account, scene.description("打开账号菜单"), "The account remains anchored while native folders scroll.")
            assertTrue(scene.folderBounds("分组 12").any { it.height > 0f }, "Wheel input reaches the last native folder.")
            assertTrue(scene.folderBounds("分组 1").none { it.height > 0f })
            scene.moveTo(button.center.x, button.center.y)
            scene.pressAt(button.center.x, button.center.y)
            scene.releaseAt(button.center.x, button.center.y)
            assertEquals(1, managementClicks)
        }
    }

    private fun ComposePixelScene.description(label: String): Rect = unmergedSemanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.single()

    private fun ComposePixelScene.folder(label: String, selected: Boolean): Rect = semanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty() &&
            it.getOrNull(SemanticsProperties.Selected) == selected
    }.single()

    private fun ComposePixelScene.folderBounds(label: String): List<Rect> = semanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

    private fun ComposePixelFrame.hasInk(bounds: Rect, color: Int): Boolean =
        (bounds.top.toInt() until bounds.bottom.toInt()).any { y ->
            (bounds.left.toInt() until bounds.right.toInt()).any { x -> this[x, y] == color }
        }
}
