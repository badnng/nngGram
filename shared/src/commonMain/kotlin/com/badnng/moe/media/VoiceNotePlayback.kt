package com.badnng.moe.media

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.StateFlow

internal const val MAX_VOICE_PLAYBACK_BYTES = 64L * 1024 * 1024
internal const val MAX_VOICE_PLAYBACK_SECONDS = 3600

@Immutable
internal data class VoiceNotePlaybackState(
    val loading: Boolean = true,
    val playing: Boolean = false,
    val started: Boolean = false,
    val failed: Boolean = false,
    val ended: Boolean = false,
    val positionSeconds: Double = 0.0,
)

internal interface VoiceNotePlayer : AutoCloseable {
    val state: StateFlow<VoiceNotePlaybackState>
    fun play()
    fun pause()
    override fun close()
}

internal expect fun createVoiceNotePlayer(
    streamSize: Long,
    durationSeconds: Int,
    reader: MediaRangeReader,
    sourceIsActive: () -> Boolean,
): VoiceNotePlayer
