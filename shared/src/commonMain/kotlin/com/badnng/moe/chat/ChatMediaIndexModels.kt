package com.badnng.moe.chat

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf

/** Each category has a corresponding native chat-message search filter. */
enum class ChatMediaCategory { PHOTOS_AND_VIDEOS, FILES, LINKS, AUDIO, VOICE }

/** Transient, independently paged media index; unknown counts are never represented as zero. */
@Immutable
data class ChatMediaIndexState(
    val chatId: Long? = null,
    val category: ChatMediaCategory = ChatMediaCategory.PHOTOS_AND_VIDEOS,
    val messages: ImmutableList<ChatMessage> = persistentListOf(),
    val totalCount: Int? = null,
    val nextOffset: String = "",
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: ChatError? = null,
    val counts: ImmutableMap<ChatMediaCategory, Int> = persistentMapOf(),
    val countsLoading: PersistentSet<ChatMediaCategory> = persistentSetOf(),
    val countErrors: ImmutableMap<ChatMediaCategory, ChatError> = persistentMapOf(),
    val revision: Long = 0,
) {
    override fun toString() = "ChatMediaIndexState(<redacted>)"
}
