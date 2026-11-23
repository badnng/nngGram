package com.badnng.moe.chat

internal const val MAX_WEB_PREVIEW_PHOTO_BYTES = 4 * 1024 * 1024

internal fun MessageLinkPreview.externalUrl(): String? {
    if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return null
    return safeExternalLink(url)
}

internal fun ChatMessage.displayableLinkPreview(): MessageLinkPreview? {
    if (kind != MessageKind.TEXT || linkPreviewOptions?.disabled == true) return null
    return linkPreview?.takeIf {
        it.externalUrl() != null && (it.siteName.isNotBlank() || it.title.isNotBlank() ||
            it.description.text.isNotBlank() || it.photo != null)
    }
}

internal data class MessagePreviewLinkRequest(
    val token: ChatToken,
    val chatId: Long,
    val messageId: Long,
    val body: RichMessageText,
    val preview: MessageLinkPreview,
) {
    override fun toString() = "MessagePreviewLinkRequest(<redacted>)"
}

internal fun validatedMessagePreviewLink(snapshot: ChatSnapshot, request: MessagePreviewLinkRequest,
    pageInteractive: Boolean): String? {
    if (!pageInteractive || !snapshot.enabled || snapshot.token != request.token ||
        snapshot.token.chatId != request.chatId || snapshot.selected?.id != request.chatId || request.messageId <= 0) return null
    val current = snapshot.messages.firstOrNull { it.id == request.messageId && it.chatId == request.chatId } ?: return null
    val preview = current.displayableLinkPreview() ?: return null
    if (current.delivery != MessageDelivery.SENT || current.richText() != request.body || preview != request.preview) return null
    return preview.externalUrl()
}
