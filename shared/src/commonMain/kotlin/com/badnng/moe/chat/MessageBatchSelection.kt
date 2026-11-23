package com.badnng.moe.chat

const val MAX_SELECTED_MESSAGES = 100

data class MessageBatchCapabilities(
    val canForward: Boolean = false,
    val canDeleteForSelf: Boolean = false,
    val canDeleteForAll: Boolean = false,
)

data class MessageBatchForwardResult(
    val forwardedSourceIds: List<Long>,
    val total: Int,
    val remainingSourceIdsKnown: Boolean = true,
)

internal fun ChatItem.acceptsForward(message: ChatMessage): Boolean {
    if (id == 0L || isBlocked || isSecret) return false
    return when (message.kind) {
        MessageKind.TEXT, MessageKind.ANIMATED_EMOJI -> canSend
        MessageKind.PHOTO -> canSendPhotos
        // Video notes and audio share display kinds but have separate native permissions.
        MessageKind.VIDEO -> message.media?.format == MediaFormat.VIDEO && canSendVideos
        MessageKind.FILE -> message.media?.format == MediaFormat.FILE && canSendDocuments
        MessageKind.STICKER, MessageKind.ANIMATION -> canSendStickers // TDLib canSendOtherMessages
        MessageKind.VOICE -> canSendVoiceNotes
        MessageKind.SERVICE, MessageKind.OTHER -> false
    }
}

internal fun ChatMessage.canEnterMessageSelection(chatId: Long?): Boolean =
    chatId == this.chatId && id > 0 && delivery == MessageDelivery.SENT && kind != MessageKind.SERVICE

internal data class HistoryMessageSelection(val ids: Set<Long> = emptySet(), val anchorId: Long? = null) {
    fun toggle(messages: List<ChatMessage>, chatId: Long?, messageId: Long, extend: Boolean): HistoryMessageSelection {
        val target = messages.indexOfFirst { it.id == messageId && it.canEnterMessageSelection(chatId) }
        if (target < 0) return this
        val anchor = if (extend) messages.indexOfFirst { it.id == anchorId && it.canEnterMessageSelection(chatId) } else -1
        if (anchor >= 0 && target != anchor) {
            val range = if (anchor < target) anchor..target else anchor downTo target
            val next = ids.toMutableSet()
            val add = anchorId in ids
            for (index in range) {
                val message = messages[index]
                if (!message.canEnterMessageSelection(chatId)) continue
                if (add && next.size < MAX_SELECTED_MESSAGES) next.add(message.id)
                if (!add) next.remove(message.id)
            }
            return copy(ids = next)
        }
        if (messageId in ids) return HistoryMessageSelection(ids - messageId, messageId)
        if (ids.size == MAX_SELECTED_MESSAGES) return this
        return HistoryMessageSelection(ids + messageId, messageId)
    }

    fun retain(messages: List<ChatMessage>, chatId: Long?): HistoryMessageSelection {
        if (ids.isEmpty()) return this
        val retained = messages.asSequence().filter { it.canEnterMessageSelection(chatId) && it.id in ids }.map { it.id }.toSet()
        return if (retained == ids) this else HistoryMessageSelection(retained, anchorId.takeIf { it in retained })
    }
}
