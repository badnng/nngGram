package com.badnng.moe.tdlib

import com.badnng.moe.chat.MediaFormat
import com.badnng.moe.chat.MessageMedia
import com.badnng.moe.chat.VoiceMessageMedia
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.drinkless.tdlib.TdApi

/** Full native messages are needed to distinguish ordinary voice from expiring/alternate content. */
internal fun mapVoiceMessage(message: TdApi.Message): MessageMedia? {
    val content = message.content as? TdApi.MessageVoiceNote ?: return null
    if (message.selfDestructType != null || message.selfDestructIn != 0.0 || message.ephemeralContent != null ||
        message.ephemeralMessageId != 0 || message.schedulingState != null) return null
    val voice = content.voiceNote ?: return null
    val file = voice.voice?.takeIf { it.id > 0 } ?: return null
    return MessageMedia(mapMediaFile(file), format = MediaFormat.VOICE, mimeType = voice.mimeType.orEmpty(),
        durationSeconds = voice.duration.coerceAtLeast(0),
        voice = VoiceMessageMedia(unpackVoiceWaveform(voice.waveform), content.isListened))
}

/** Telegram stores consecutive little-endian 5-bit peaks, regardless of byte boundaries. */
internal fun unpackVoiceWaveform(bytes: ByteArray?): ImmutableList<Int> {
    if (bytes == null || bytes.isEmpty() || bytes.size > MAX_WAVEFORM_BYTES) return persistentListOf()
    return List(bytes.size * 8 / 5) { index ->
        val bit = index * 5
        val offset = bit / 8
        val low = bytes[offset].toInt() and 0xff
        val high = (bytes.getOrNull(offset + 1)?.toInt() ?: 0) and 0xff
        ((low or (high shl 8)) ushr (bit % 8)) and 0x1f
    }.toPersistentList()
}

private const val MAX_WAVEFORM_BYTES = 640
