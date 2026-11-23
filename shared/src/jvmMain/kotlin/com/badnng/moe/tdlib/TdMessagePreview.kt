package com.badnng.moe.tdlib

import com.badnng.moe.chat.MessageLinkPreview
import com.badnng.moe.chat.MessageLinkPreviewOptions
import com.badnng.moe.chat.MessageMedia
import com.badnng.moe.chat.MAX_WEB_PREVIEW_PHOTO_BYTES
import org.drinkless.tdlib.TdApi

internal fun captionAboveMedia(content: TdApi.MessageContent?): Boolean = when (content) {
    is TdApi.MessagePhoto -> content.showCaptionAboveMedia
    is TdApi.MessageVideo -> content.showCaptionAboveMedia
    is TdApi.MessageAnimation -> content.showCaptionAboveMedia
    else -> false
}

internal fun mapLinkPreviewOptions(options: TdApi.LinkPreviewOptions) = MessageLinkPreviewOptions(
    options.isDisabled, options.url.orEmpty(), options.forceSmallMedia, options.forceLargeMedia, options.showAboveText,
)

internal fun TdApi.LinkPreviewOptions.copyPreviewOptions() = TdApi.LinkPreviewOptions(
    isDisabled, url.orEmpty(), forceSmallMedia, forceLargeMedia, showAboveText,
)

internal fun mapLinkPreview(preview: TdApi.LinkPreview) = MessageLinkPreview(
    preview.url.orEmpty(), preview.displayUrl.orEmpty(), preview.siteName.orEmpty(), preview.title.orEmpty(),
    mapRichText(preview.description), preview.showAboveText,
    photo = mapLinkPreviewPhoto(preview),
    showLargeMedia = preview.showLargeMedia,
    showMediaAboveDescription = preview.showMediaAboveDescription,
)

private fun mapLinkPreviewPhoto(preview: TdApi.LinkPreview): MessageMedia? {
    val photo = when (val type = preview.type) {
        is TdApi.LinkPreviewTypeArticle -> type.photo
        is TdApi.LinkPreviewTypePhoto -> type.photo
        is TdApi.LinkPreviewTypeApp -> type.photo
        else -> null
    } ?: return null
    val sizes = photo.sizes.orEmpty().filterNotNull().filter { size ->
        val file = size.photo
        file != null && file.id > 0 && maxOf(file.size, file.expectedSize) <= MAX_WEB_PREVIEW_PHOTO_BYTES &&
            (file.local?.canBeDownloaded == true || file.local?.isDownloadingCompleted == true) &&
            size.width in 1..1024 && size.height in 1..1024
    }.sortedBy { maxOf(it.width, it.height) }
    val targetEdge = if (preview.showLargeMedia) 640 else 160
    val size = sizes.firstOrNull { maxOf(it.width, it.height) >= targetEdge } ?: sizes.lastOrNull() ?: return null
    return MessageMedia(mapMediaFile(size.photo), width = size.width, height = size.height)
}
