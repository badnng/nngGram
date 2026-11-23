package com.badnng.moe.chat

import androidx.compose.runtime.Immutable
import com.badnng.moe.media.MAX_VOICE_PLAYBACK_BYTES
import com.badnng.moe.media.MAX_VOICE_PLAYBACK_SECONDS
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** 0 is the main list, -1 the archive, and positive IDs are account folders. */
@Immutable
data class ChatListRef(val folderId: Int = 0)

enum class MediaFormat { PHOTO, WEBP, TGS, WEBM, VIDEO, ANIMATION, FILE, VOICE }

@Immutable
data class MediaFile(
    val id: Int,
    val size: Long = 0,
    val expectedSize: Long = 0,
    val localPath: String? = null,
    val downloaded: Boolean = false,
    val downloading: Boolean = false,
    val downloadedSize: Long = 0,
    val canDownload: Boolean = false,
    val uploading: Boolean = false,
    val uploadedSize: Long = 0,
    /** Stable native remote identity; never the temporary remote id or a local path. */
    val uniqueId: String = "",
) {
    override fun toString() = "MediaFile(<redacted>)"
}

/** Native inline JPEG bytes; immutable account content, never a file or a download request. */
@Immutable
class MediaMiniThumbnail(val width: Int, val height: Int, encoded: ByteArray) {
    private val bytes: ByteArray
    private val contentHash: Int

    init {
        require(width in 1..MAX_DIMENSION && height in 1..MAX_DIMENSION)
        require(encoded.size in 1..MAX_ENCODED_BYTES)
        bytes = encoded.copyOf()
        contentHash = 31 * (31 * width + height) + bytes.contentHashCode()
    }

    /** Decoders receive their own copy so a worker cannot mutate a published native snapshot. */
    fun encodedCopy(): ByteArray = bytes.copyOf()

    override fun equals(other: Any?): Boolean = this === other || other is MediaMiniThumbnail &&
        width == other.width && height == other.height && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = contentHash

    override fun toString() = "MediaMiniThumbnail(<redacted>)"

    companion object {
        /** The pinned TDLib reconstructs dimensions from unsigned bytes, not a strict 40 px cap. */
        const val MAX_DIMENSION = 255

        /** Application memory bound; TDLib documents JPEG data without a byte-count guarantee. */
        const val MAX_ENCODED_BYTES = 65_536
    }
}

@Immutable
data class MessageMedia(
    val file: MediaFile,
    val thumbnail: MediaFile? = null,
    val width: Int = 0,
    val height: Int = 0,
    val format: MediaFormat = MediaFormat.PHOTO,
    val emoji: String = "",
    val setId: Long = 0,
    val thumbnailFormat: MediaFormat? = null,
    val hasSpoiler: Boolean = false,
    val fileName: String = "",
    val mimeType: String = "",
    val durationSeconds: Int = 0,
    val animatedEmoji: AnimatedEmojiMedia? = null,
    val minithumbnail: MediaMiniThumbnail? = null,
    val voice: VoiceMessageMedia? = null,
) {
    override fun toString() = "MessageMedia(<redacted>)"
}

@Immutable
data class VoiceMessageMedia(
    val waveform: ImmutableList<Int> = persistentListOf(),
    val listened: Boolean = false,
)

internal fun ChatMessage.playableVoice(currentFile: MediaFile? = media?.file): MessageMedia? {
    if (kind != MessageKind.VOICE || delivery != MessageDelivery.SENT || id <= 0 || currentFile == null) return null
    val streamSize = currentFile.size.takeIf { it > 0 } ?: currentFile.expectedSize
    return media?.takeIf {
        it.format == MediaFormat.VOICE && it.voice != null && it.file.id > 0 && it.file.id == currentFile.id &&
            streamSize in 1..MAX_VOICE_PLAYBACK_BYTES && it.durationSeconds in 1..MAX_VOICE_PLAYBACK_SECONDS
    }
}

/** Picture metadata only. Animated-emoji sounds and click effects have separate native ownership. */
@Immutable
data class AnimatedEmojiMedia(
    val stickerWidth: Int,
    val stickerHeight: Int,
    val fitzpatrickType: Int,
    val isRegularEmoji: Boolean,
)

@Immutable
data class StickerItem(val id: Long, val setId: Long, val emoji: String, val media: MessageMedia) {
    override fun toString() = "StickerItem(<redacted>)"
}

/** Native, offline sticker minithumbnail path in the sticker's original coordinate space. */
@Immutable
data class StickerOutline(val svgPath: String, val width: Int, val height: Int) {
    override fun toString() = "StickerOutline(<redacted>)"
}

@Immutable
data class StickerPack(val id: Long, val title: String, val size: Int = 0, val cover: StickerItem? = null) {
    override fun toString() = "StickerPack(<redacted>)"
}

/** A native regular-sticker section; null identifies unattached recent stickers. */
@Immutable
data class StickerSection(
    val setId: Long? = null,
    val title: String = "",
    val stickers: ImmutableList<StickerItem> = persistentListOf(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: ChatError? = null,
) {
    override fun toString() = "StickerSection(<redacted>)"
}

@Immutable
data class ChatFolderInfo(
    val id: Int,
    val name: String,
    val iconName: String? = null,
    val colorId: Int = -1,
    val isShareable: Boolean = false,
    val hasMyInviteLinks: Boolean = false,
) {
    override fun toString() = "ChatFolderInfo(<redacted>)"
}

@Immutable
data class ChatFolder(
    val id: Int = 0,
    val name: String,
    val iconName: String? = null,
    val colorId: Int = -1,
    val isShareable: Boolean = false,
    val pinnedChatIds: ImmutableList<Long> = persistentListOf(),
    val includedChatIds: ImmutableList<Long> = persistentListOf(),
    val excludedChatIds: ImmutableList<Long> = persistentListOf(),
    val excludeMuted: Boolean = false,
    val excludeRead: Boolean = false,
    val excludeArchived: Boolean = false,
    val includeContacts: Boolean = false,
    val includeNonContacts: Boolean = false,
    val includeBots: Boolean = false,
    val includeGroups: Boolean = false,
    val includeChannels: Boolean = false,
    /** Opaque immutable native opening source; never persisted outside this engine session. */
    val sourceId: Long = 0,
    val editorRevision: Long = 0,
    val nameEntities: ImmutableList<MessageEntity> = persistentListOf(),
    val animateCustomEmoji: Boolean = false,
    val nameEditable: Boolean = true,
) {
    override fun toString() = "ChatFolder(<redacted>)"
}
