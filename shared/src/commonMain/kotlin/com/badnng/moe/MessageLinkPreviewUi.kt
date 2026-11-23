package com.badnng.moe

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.MAX_WEB_PREVIEW_PHOTO_BYTES
import com.badnng.moe.chat.MediaDownloadOwner
import com.badnng.moe.chat.MediaDownloadPurpose
import com.badnng.moe.chat.MessageLinkPreview
import com.badnng.moe.chat.MessageMedia
import com.badnng.moe.media.MediaPreview
import com.badnng.moe.media.nextMediaDownloadLeaseId
import com.badnng.moe.media.windowActivityAllowsAnimation
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MessageLinkPreviewCard(preview: MessageLinkPreview, messageId: Long, snapshot: ChatSnapshot,
    features: ChatFeatureActions, visible: Boolean, active: Boolean, interactive: Boolean) {
    val colors = MiuixTheme.colorScheme
    val links = LocalMessageBodyLinks.current
    val accent = colors.primary
    val photo = preview.photo
    val largePhoto = photo != null && preview.showLargeMedia
    val compactPhoto = photo != null && !largePhoto
    val textStyle = chatMessageTextStyle()
    val description: @Composable () -> Unit = {
        if (preview.description.text.isNotBlank()) RichMessageBody(preview.description, maxLines = 3,
            selectable = false, foreground = colors.onSurfaceVariantSummary)
    }
    Column(Modifier.widthIn(max = 408.dp).fillMaxWidth()
        .chatSquircleSurface(accent.copy(alpha = .10f), 8.dp)
        .drawBehind {
            val rail = 3.dp.toPx().coerceAtMost(size.width)
            val x = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - rail
            drawRect(accent, Offset(x, 0f), Size(rail, size.height))
        }
        .clickable(enabled = interactive && links != null, role = Role.Button, onClickLabel = "打开网页预览链接") {
            links?.openPreview?.invoke()
        }
        .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (preview.siteName.isNotBlank()) Text(preview.siteName, color = accent, style = textStyle,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (preview.title.isNotBlank()) Text(preview.title, color = colors.onSurface, style = textStyle,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!largePhoto || !preview.showMediaAboveDescription) description()
            }
            if (compactPhoto && photo != null) MessageLinkPreviewPhoto(photo, messageId, snapshot, features,
                visible, active, Modifier.size(64.dp))
        }
        if (largePhoto && photo != null) {
            val ratio = (photo.width.toFloat() / photo.height.coerceAtLeast(1)).coerceIn(1f, 2.4f)
            MessageLinkPreviewPhoto(photo, messageId, snapshot, features, visible, active,
                Modifier.widthIn(min = 180.dp).fillMaxWidth().aspectRatio(ratio))
            if (preview.showMediaAboveDescription) description()
        }
    }
}

@Composable
private fun MessageLinkPreviewPhoto(photo: MessageMedia, messageId: Long, snapshot: ChatSnapshot,
    features: ChatFeatureActions, visible: Boolean, active: Boolean, modifier: Modifier) {
    val file = snapshot.mediaFiles[photo.file.id] ?: photo.file
    val owner = remember(snapshot.token, messageId, file.id) {
        MediaDownloadOwner(snapshot.token, messageId, MediaDownloadPurpose.WEB_PREVIEW, nextMediaDownloadLeaseId())
    }
    val currentFeatures by rememberUpdatedState(features)
    val withinBudget = maxOf(file.size, file.expectedSize) <= MAX_WEB_PREVIEW_PHOTO_BYTES
    val acquire = visible && active && windowActivityAllowsAnimation() && withinBudget &&
        file.canDownload && !file.downloaded && snapshot.fileErrors[file.id] == null
    DisposableEffect(owner, acquire) {
        if (acquire) currentFeatures.acquireOwnedMedia(owner, file.id)
        onDispose { if (acquire) currentFeatures.releaseOwnedMedia(owner, file.id) }
    }
    val path = file.localPath?.takeIf { file.downloaded && withinBudget && visible }
    Box(modifier.chatSquircleSurface(MiuixTheme.colorScheme.surfaceContainer, 5.dp),
        contentAlignment = Alignment.Center) {
        if (path != null) MediaPreview(path, photo.format, Modifier.fillMaxSize(), "网页预览图片",
            animate = false, contentScale = ContentScale.Crop)
        else MediaLoadingIndicator(acquire, "网页预览图片加载中")
    }
}
