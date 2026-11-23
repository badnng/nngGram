package com.badnng.moe

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.MessageMedia
import com.badnng.moe.media.VoiceNotePlaybackState
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Pause
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun VoiceMessageContent(
    media: MessageMedia,
    state: VoiceNotePlaybackState?,
    interactive: Boolean,
    onToggle: () -> Unit,
    showUnlistened: Boolean = true,
) {
    val voice = media.voice ?: return
    val colors = MiuixTheme.colorScheme
    val loading = state?.loading == true
    val playing = state?.playing == true
    val started = state?.started == true
    val failed = state?.failed == true
    val ended = state?.ended == true
    val unlistened = showUnlistened && !voice.listened && !started
    val duration = media.durationSeconds.coerceAtLeast(0)
    val position = (state?.positionSeconds ?: 0.0).takeIf(Double::isFinite)?.coerceIn(0.0, duration.toDouble()) ?: 0.0
    val progress = when {
        ended || unlistened && state == null -> 1f
        duration > 0 -> (position / duration).toFloat()
        else -> 0f
    }
    val action = when {
        failed -> "重试播放语音"
        loading -> "取消加载语音"
        playing -> "暂停语音"
        ended -> "重播语音"
        else -> "播放语音"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        IconButton(onClick = onToggle, enabled = interactive,
            modifier = Modifier.size(44.dp).clip(CircleShape).chatHandCursor(interactive)
                .semantics {
                    role = Role.Button
                    contentDescription = action
                },
            minWidth = 44.dp, minHeight = 44.dp, cornerRadius = 22.dp,
            backgroundColor = if (interactive) colors.primary else colors.surfaceContainer) {
            val icon = when {
                loading -> MiuixIcons.Regular.Close
                playing -> MiuixIcons.Pause
                else -> MiuixIcons.Play
            }
            Icon(icon, null, Modifier.size(if (loading) 15.dp else 22.dp),
                tint = if (interactive) colors.onPrimary else colors.disabledOnSurface)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            VoiceWaveform(voice.waveform, progress, Modifier.fillMaxWidth().height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val total = voicePlaybackTime(duration)
                val status = when {
                    failed -> "播放失败 · $total"
                    loading -> "加载中 · $total"
                    started && !ended -> "${voicePlaybackTime(position.toInt())} / $total"
                    else -> total
                }
                Text(status, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (failed) colors.error else colors.onSurfaceVariantSummary, modifier = Modifier.weight(1f, fill = false))
                if (unlistened) Spacer(Modifier.size(7.dp).background(colors.primary, CircleShape)
                    .semantics { contentDescription = "未播放" })
            }
        }
    }
}

private fun voicePlaybackTime(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/** The official document view compresses native peaks to the measured bar count. */
@Composable
private fun VoiceWaveform(samples: List<Int>, progress: Float, modifier: Modifier) {
    val active = MiuixTheme.colorScheme.primary
    val inactive = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = .55f)
    val currentProgress = rememberUpdatedState(progress)
    if (samples.isEmpty()) {
        // Keep playback progress readable when the native voice note provides no waveform.
        Canvas(modifier) {
            val top = (size.height - 2.dp.toPx()) / 2f
            val height = 2.dp.toPx()
            drawRect(inactive, Offset(0f, top), Size(size.width, height))
            drawRect(active, Offset(0f, top), Size(size.width * currentProgress.value, height))
        }
    } else Spacer(modifier.drawWithCache {
        val barWidth = 2.dp.toPx()
        val stride = barWidth + 1.dp.toPx()
        val count = minOf(samples.size, ((size.width + stride - barWidth) / stride).toInt())
        val norm = (samples.maxOrNull() ?: 0).coerceIn(0, 31) + 1
        val heights = FloatArray(count) { index ->
            val start = (index.toDouble() * samples.size / count).roundToInt()
            val end = ((index + 1.0) * samples.size / count).roundToInt()
            var peak = 0
            for (sample in start until end) peak = maxOf(peak, samples[sample].coerceIn(0, 31))
            (3 + (peak * 14 + norm / 2) / norm).dp.toPx()
        }
        val waveformWidth = if (count == 0) 0f else (count - 1) * stride + barWidth
        onDrawBehind {
            val boundary = waveformWidth * currentProgress.value
            heights.forEachIndexed { index, height ->
                val left = index * stride
                val top = (size.height - height) / 2f
                val filled = (boundary - left).coerceIn(0f, barWidth)
                if (filled > 0f) drawRect(active, Offset(left, top), Size(filled, height))
                if (filled < barWidth) drawRect(inactive, Offset(left + filled, top), Size(barWidth - filled, height))
            }
        }
    })
}
