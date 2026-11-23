package com.badnng.moe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.badnng.moe.chat.MediaFile
import com.badnng.moe.chat.MediaFormat
import com.badnng.moe.chat.MessageMedia
import com.badnng.moe.chat.VoiceMessageMedia
import com.badnng.moe.media.VoiceNotePlaybackState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class VoiceMessageRenderTest {
    @Test
    fun voiceControlHasRealPointerTargetsForPlayCancelPauseAndRetry() {
        var playback by mutableStateOf<VoiceNotePlaybackState?>(null)
        var enabled by mutableStateOf(true)
        var clicks = 0
        scene(200, 1.25f, ColorSchemeMode.Dark) {
            VoiceMessageContent(media, playback, enabled, { clicks++ })
        }.use { scene ->
            scene.settledFrame(1)
            assertEquals(1, scene.described("未播放").size)
            assertTrue(scene.hasText("1:00"))
            scene.click(scene.described("播放语音").single())
            assertEquals(1, clicks)

            playback = VoiceNotePlaybackState(loading = true)
            scene.settledFrame(1)
            assertTrue(scene.hasText("加载中 · 1:00"))
            scene.click(scene.described("取消加载语音").single())
            assertEquals(2, clicks)

            playback = VoiceNotePlaybackState(loading = false, playing = true, started = true, positionSeconds = 30.0)
            scene.settledFrame(1)
            assertTrue(scene.described("未播放").isEmpty())
            assertTrue(scene.hasText("0:30 / 1:00"))
            scene.click(scene.described("暂停语音").single())
            assertEquals(3, clicks)

            playback = VoiceNotePlaybackState(loading = false, failed = true)
            scene.settledFrame(1)
            assertTrue(scene.hasText("播放失败 · 1:00"))
            scene.click(scene.described("重试播放语音").single())
            assertEquals(4, clicks)

            enabled = false
            scene.settledFrame(1)
            scene.click(scene.described("重试播放语音").single())
            assertEquals(4, clicks)
        }
    }

    @Test
    fun waveformUsesNativePeaksAndClipsProgressAtTheMeasuredMidpoint() {
        var data by mutableStateOf(media)
        val playback = VoiceNotePlaybackState(loading = false, started = true, positionSeconds = 30.0)
        val density = 1.25f
        var primary = 0
        scene(206, density, ColorSchemeMode.Light) {
            primary = MiuixTheme.colorScheme.primary.toArgb()
            VoiceMessageContent(data, playback, interactive = true, onToggle = {})
        }.use { scene ->
            val frame = scene.settledFrame(1)
            val waveformLeft = (55 * density).roundToInt() + 1
            val coloredAt = (waveformLeft until 245).map { x ->
                (0 until (20 * density).roundToInt()).count { y -> frame[x, y] == primary }
            }
            assertTrue((coloredAt.maxOrNull() ?: 0) > 6, "Native peaks should produce tall bars")
            assertTrue(coloredAt.take(84).count { it == 0 } > 8, "Bars should have gaps at scaled density")
            assertTrue(coloredAt.drop(110).all { it == 0 }, "Half playback must leave the final portion unfilled")

            data = media.copy(voice = checkNotNull(media.voice).copy(waveform = persistentListOf()))
            val noWaveform = scene.settledFrame(1)
            val fallbackHeights = (waveformLeft until waveformLeft + 32).map { x ->
                (0 until (20 * density).roundToInt()).count { y -> noWaveform[x, y] == primary }
            }
            assertTrue(fallbackHeights.first() > 0)
            assertTrue(fallbackHeights.distinct().size == 1 && fallbackHeights.first() <= 3,
                "No native samples should draw only a thin progress line")
        }
    }

    private fun ComposePixelScene.described(label: String) = semanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

    private fun ComposePixelScene.hasText(label: String) = semanticsBounds {
        it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
    }.isNotEmpty()

    private fun ComposePixelScene.click(bounds: Rect) {
        pressAt(bounds.center.x, bounds.center.y)
        releaseAt(bounds.center.x, bounds.center.y)
    }

    private fun scene(width: Int, density: Float, mode: ColorSchemeMode, content: @Composable () -> Unit) =
        ComposePixelScene((width * density).roundToInt(), (60 * density).roundToInt()) {
            CompositionLocalProvider(LocalDensity provides Density(density)) {
                MiuixTheme(controller = remember { ThemeController(mode) }) {
                    Box(Modifier.width(width.dp).background(MiuixTheme.colorScheme.surface)) { content() }
                }
            }
        }

    private val media = MessageMedia(MediaFile(10), format = MediaFormat.VOICE, durationSeconds = 60,
        voice = VoiceMessageMedia(waveform = List(80) { if (it % 3 == 0) 31 else it % 9 }.toPersistentList()))
}
