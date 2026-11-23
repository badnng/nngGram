package com.badnng.moe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.ChatToken
import com.badnng.moe.chat.ConversationHistoryIndex
import com.badnng.moe.chat.playableVoice
import com.badnng.moe.media.LocalWindowActivity
import com.badnng.moe.media.MAX_VOICE_PLAYBACK_BYTES
import com.badnng.moe.media.VoiceNotePlaybackState
import com.badnng.moe.media.VoiceNotePlayer
import com.badnng.moe.media.createVoiceNotePlayer
import com.badnng.moe.media.ownedMediaRangeReader

internal data class VoicePlaybackTarget(val messageId: Long, val fileId: Int)

/** One user-selected note per conversation. Pausing keeps its position and releases playback resources. */
@Stable
internal class ConversationVoicePlayback {
    internal data class Binding(val target: VoicePlaybackTarget, val player: VoiceNotePlayer)

    var binding by mutableStateOf<Binding?>(null)
        private set
    var requested by mutableStateOf(false)
        private set

    fun toggle(target: VoicePlaybackTarget, create: () -> VoiceNotePlayer) {
        val existing = binding
        if (existing?.target == target) {
            if (requested) pause() else {
                requested = true
                existing.player.play()
            }
            return
        }
        clear()
        val player = create()
        binding = Binding(target, player)
        requested = true
        player.play()
    }

    fun pause() {
        if (!requested) return
        requested = false
        binding?.player?.pause()
    }

    fun clear() {
        val retiring = binding
        binding = null
        requested = false
        retiring?.player?.close()
    }

    fun finished(owner: Binding) {
        if (binding === owner) requested = false
    }

    @Composable
    fun stateFor(messageId: Long, fileId: Int): VoiceNotePlaybackState? {
        val current = binding?.takeIf { it.target == VoicePlaybackTarget(messageId, fileId) } ?: return null
        return current.player.state.collectAsState().value
    }
}

@Composable
internal fun rememberConversationVoicePlayback(token: ChatToken, snapshot: ChatSnapshot, history: ConversationHistoryIndex,
    features: ChatFeatureActions, active: Boolean, visibleIds: Set<Long>): ConversationVoicePlayback {
    val playback = remember(token) { ConversationVoicePlayback() }
    val windowActivity = LocalWindowActivity.current
    val latestFeatures by rememberUpdatedState(features)
    val latestSnapshot by rememberUpdatedState(snapshot)
    val currentActive by rememberUpdatedState(active)
    val binding = playback.binding
    val currentMedia = binding?.target?.let { target ->
        history.message(target.messageId)?.let { it.playableVoice(snapshot.mediaFiles[target.fileId] ?: it.media?.file) }
    }
    val currentIdentity by rememberUpdatedState(binding != null && snapshot.enabled && snapshot.token == token &&
        snapshot.selected?.id == token.chatId && snapshot.selected?.isSecret == false && currentMedia?.file?.id == binding.target.fileId)
    val currentVisible by rememberUpdatedState(binding?.target?.messageId in visibleIds)
    LaunchedEffect(binding, currentIdentity, currentVisible, active) {
        if (!currentIdentity) playback.clear()
        else if (!active || !currentVisible) playback.pause()
    }
    LaunchedEffect(windowActivity, playback) {
        windowActivity?.collect { if (!it) playback.pause() }
    }
    LaunchedEffect(binding) {
        if (binding == null) return@LaunchedEffect
        var reported = false
        binding.player.state.collect { state ->
            if (!state.loading && !state.playing) playback.finished(binding)
            if (state.started && !reported && playback.binding === binding && currentActive && currentIdentity &&
                currentVisible && windowActivity?.value != false) {
                val live = latestFeatures.readCurrentChatSnapshot?.invoke() ?: latestSnapshot
                val target = binding.target
                val message = live.messages.firstOrNull { it.chatId == token.chatId && it.id == target.messageId }
                val voice = message?.playableVoice(live.mediaFiles[target.fileId] ?: message.media?.file)
                if (live.enabled && live.token == token && live.selected?.isSecret == false && message?.outgoing == false &&
                    voice != null && voice.file.id == target.fileId && voice.voice?.listened == false) {
                    reported = true
                    latestFeatures.openVoiceMessage(token, binding.target.messageId, binding.target.fileId)
                }
            }
        }
    }
    DisposableEffect(playback) { onDispose { playback.clear() } }
    return playback
}

internal fun ConversationVoicePlayback.toggleVoiceNote(snapshot: ChatSnapshot, token: ChatToken, messageId: Long,
    fileId: Int, features: ChatFeatureActions, sourceIsActive: () -> Boolean) {
    if (!sourceIsActive() || !snapshot.enabled || snapshot.token != token || snapshot.selected?.id != token.chatId ||
        snapshot.selected?.isSecret != false) return
    val source = snapshot.messages.firstOrNull { it.id == messageId && it.chatId == token.chatId } ?: return
    val file = snapshot.mediaFiles[fileId] ?: source.media?.file ?: return
    val media = source.playableVoice(file)?.takeIf { it.file.id == fileId } ?: return
    val size = file.size.takeIf { it > 0 } ?: file.expectedSize
    if (size !in 1..MAX_VOICE_PLAYBACK_BYTES || !(file.downloaded || file.canDownload || file.downloading)) return
    val target = VoicePlaybackTarget(messageId, fileId)
    toggle(target) {
        createVoiceNotePlayer(size, media.durationSeconds,
            ownedMediaRangeReader(features, token, messageId, fileId), sourceIsActive)
    }
}
