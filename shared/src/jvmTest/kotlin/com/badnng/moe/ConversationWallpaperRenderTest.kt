package com.badnng.moe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

class ConversationWallpaperRenderTest {
    @Test fun officialLocalAssetsPaintLightAndDarkBackgroundsInsideTheirViewport() {
        for (dark in listOf(false, true)) {
            ComposePixelScene(140, 120) {
                Box(Modifier.fillMaxSize().background(Color.Magenta)) {
                    ConversationWallpaper(Modifier.offset(20.dp, 20.dp).size(100.dp, 80.dp), darkTheme = dark, useChatMode = false)
                }
            }.use { scene ->
                val frame = scene.settledFrame()
                for ((x, y) in listOf(10 to 60, 130 to 60, 70 to 10, 70 to 110)) {
                    assertEquals(Color.Magenta.toArgb(), frame[x, y], "The wallpaper must not paint outside the conversation.")
                }
                val center = frame[70, 60]
                val channels = listOf(16, 8, 0).map { shift -> center ushr shift and 255 }
                if (dark) assertTrue(channels.all { it < 50 }, "Night must use the official dark asset.")
                else assertTrue(channels.sum() > 300 && channels[1] > channels[2],
                    "Day must use the official yellow-green wallpaper rather than a white surface.")
            }
        }
    }

    @Test fun minimalistReplacesOnlyTheAutomaticConversationWallpaperAndKeepsTheWorkspaceArtwork() {
        var preferences by mutableStateOf(SettingsPreferences(theme = ColorSchemeMode.Light))
        var surface = 0
        ComposePixelScene(240, 100) {
            val controller = rememberSettingsThemeController(preferences.theme, preferences.accentColor)
            MiuixTheme(controller = controller) {
                surface = MiuixTheme.colorScheme.surface.toArgb()
                CompositionLocalProvider(LocalSettingsPreferences provides preferences) {
                    Box(Modifier.fillMaxSize()) {
                        ConversationWallpaper(Modifier.offset(x = 120.dp).size(120.dp, 100.dp), useChatMode = true)
                        ConversationWallpaper(Modifier.size(120.dp, 100.dp), useChatMode = false)
                    }
                }
            }
        }.use { scene ->
            val colorful = scene.settledFrame()
            assertEquals(colorful[60, 50], colorful[180, 50])
            assertNotEquals(surface, colorful[180, 50])
            preferences = preferences.copy(chatMode = SettingsChatMode.MINIMALIST)
            val minimalist = scene.settledFrame()
            assertEquals(colorful[60, 50], minimalist[60, 50])
            assertEquals(surface, minimalist[180, 50])
            preferences = preferences.copy(wallpaper = SettingsWallpaper.NIGHT)
            val explicitlyNight = scene.settledFrame()
            assertEquals(explicitlyNight[60, 50], explicitlyNight[180, 50])
            assertNotEquals(surface, explicitlyNight[180, 50])
        }
    }

    @Test fun aCommittedLocalWallpaperSurvivesBothChatModes() {
        val backend = WallpaperTestBackend().apply { loaded = LocalWallpaperSelection(WallpaperTestFrame(), blurred = true) }
        var mode by mutableStateOf(SettingsChatMode.COLORFUL)
        ComposePixelScene(140, 100) {
            val scope = rememberCoroutineScope()
            val controller = remember { LocalWallpaperController(backend, scope) }
            DisposableEffect(controller) {
                controller.load()
                onDispose { controller.close() }
            }
            CompositionLocalProvider(LocalLocalWallpaperController provides controller,
                LocalSettingsPreferences provides SettingsPreferences(chatMode = mode)) {
                ConversationWallpaper(useChatMode = true)
            }
        }.use { scene ->
            assertEquals(Color.Blue.toArgb(), scene.settledFrame()[70, 50])
            mode = SettingsChatMode.MINIMALIST
            assertEquals(Color.Blue.toArgb(), scene.settledFrame()[70, 50])
        }
    }

    @Test fun nightWorkspaceHasSubtlePatternWhileTheConversationRetainsTheBundledNightImage() {
        ComposePixelScene(640, 350) {
            val theme = rememberSettingsThemeController(ColorSchemeMode.Dark, SettingsAccentColor.DEFAULT)
            MiuixTheme(controller = theme) {
                Box(Modifier.fillMaxSize()) {
                    BuiltInConversationWallpaper(true, Modifier.size(320.dp, 350.dp),
                        ConversationWallpaperArtwork.CONVERSATION)
                    BuiltInConversationWallpaper(true, Modifier.offset(x = 320.dp).size(320.dp, 350.dp),
                        ConversationWallpaperArtwork.WORKSPACE)
                }
            }
        }.use { scene ->
            val frame = scene.settledFrame()
            var patterned = 0
            for (y in 0 until frame.height step 3) for (x in 0 until frame.width / 2 step 3) {
                val base = frame[x, y]
                val wallpaper = frame[x + frame.width / 2, y]
                val difference = maxOf(
                    abs((wallpaper ushr 16 and 255) - (base ushr 16 and 255)),
                    abs((wallpaper ushr 8 and 255) - (base ushr 8 and 255)),
                    abs((wallpaper and 255) - (base and 255)),
                )
                assertTrue(difference <= 16, "The night pattern remains a low-contrast layer.")
                if (difference >= 4) patterned++
            }
            assertTrue(patterned > 100, "The real pattern must remain visible in the night workspace.")
        }
    }
}
