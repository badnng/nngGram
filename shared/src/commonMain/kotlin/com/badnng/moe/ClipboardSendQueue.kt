package com.badnng.moe

import com.badnng.moe.chat.*

internal enum class ClipboardQueuePhase { READY, WAITING, FAILED, UNCONFIRMED, COMPLETE, STALE }

internal data class ClipboardDispatch(val items: List<PreparedClipboardItem>, val requestId: Long, val caption: RichMessageText) {
    val item get() = items.single()
    val isAlbum get() = items.size > 1
}

internal fun List<PreparedClipboardItem>.canSendAsClipboardAlbum() = size in 2..MAX_ALBUM_ATTACHMENTS &&
    all { it.asPhoto || it.attachment.kind == AttachmentKind.VIDEO }

/** Only the completion belonging to this dispatch advances the batch. Global send counters cannot. */
internal class ClipboardSendQueue(
    val token: ChatToken,
    private val items: List<PreparedClipboardItem>,
    val caption: RichMessageText,
    private val sendAsFile: Boolean = false,
    val groupAlbum: Boolean = false,
    val captionAbove: Boolean = false,
) {
    var index: Int = 0
        private set
    var phase = ClipboardQueuePhase.READY
        private set
    var failure: ChatError? = null
        private set
    private var requestSequence = 0L
    private var waitingRequest: Long? = null
    private var waitingCount = 0
    val remainingItems get() = items.drop(index)

    fun next(snapshot: ChatSnapshot): ClipboardDispatch? {
        observe(snapshot)
        if (phase != ClipboardQueuePhase.READY || snapshot.sendPending) return null
        if (index >= items.size) { phase = ClipboardQueuePhase.COMPLETE; return null }
        if (groupAlbum && (sendAsFile || !items.canSendAsClipboardAlbum())) {
            failure = ChatError.UNSUPPORTED
            phase = ClipboardQueuePhase.FAILED
            return null
        }
        val next = if (groupAlbum) items else listOf(items[index].let { item ->
            if (sendAsFile && item.asPhoto) item.copy(asPhoto = false) else item
        })
        val chat = snapshot.selected
        if (chat == null || chat.id != token.chatId || next.any { item ->
                when {
                    item.asPhoto -> !chat.canSendPhotos
                    groupAlbum -> !chat.canSendVideos
                    else -> !chat.canSendDocuments
                }
            }) {
            failure = ChatError.FORBIDDEN
            phase = ClipboardQueuePhase.FAILED
            return null
        }
        waitingRequest = ++requestSequence
        waitingCount = next.size
        phase = ClipboardQueuePhase.WAITING
        // A shared confirmation caption belongs to the first accepted file only.
        // Failed dispatches keep index zero so an explicit retry still owns it.
        return ClipboardDispatch(next, requestSequence, if (index == 0) caption else RichMessageText(""))
    }

    fun observe(snapshot: ChatSnapshot) {
        if (!snapshot.enabled || snapshot.token != token || snapshot.editTarget != null || snapshot.botStart != BotStartState.HIDDEN) {
            phase = ClipboardQueuePhase.STALE
        }
    }

    fun complete(requestId: Long, result: ChatResult<Unit>, snapshot: ChatSnapshot) {
        observe(snapshot)
        if (phase != ClipboardQueuePhase.WAITING || waitingRequest != requestId) return
        waitingRequest = null
        when {
            result.error == null && result.value != null -> {
                repeat(waitingCount) {
                    items[index].lease?.release()
                    index++
                }
                phase = if (index == items.size) ClipboardQueuePhase.COMPLETE else ClipboardQueuePhase.READY
            }
            else -> {
                failure = result.error ?: ChatError.REQUEST_FAILED
                phase = ClipboardQueuePhase.FAILED
            }
        }
        waitingCount = 0
    }

    fun markUnconfirmed(requestId: Long, snapshot: ChatSnapshot) {
        observe(snapshot)
        if (groupAlbum && phase == ClipboardQueuePhase.WAITING && waitingRequest == requestId) {
            waitingRequest = null
            waitingCount = 0
            phase = ClipboardQueuePhase.UNCONFIRMED
        }
    }

    override fun toString() = "ClipboardSendQueue(<redacted>)"
}
