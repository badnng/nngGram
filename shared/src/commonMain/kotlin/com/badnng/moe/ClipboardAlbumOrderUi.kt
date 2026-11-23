package com.badnng.moe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.AttachmentKind
import com.badnng.moe.chat.MediaFormat
import com.badnng.moe.media.MediaPreview
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.File
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ClipboardAlbumOrder(items: List<PreparedClipboardItem>, enabled: Boolean, onMove: (from: Int, to: Int) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { index, item ->
            key(item) {
                val attachment = item.attachment
                val name = attachment.fileName
                val preview = if (item.asPhoto) attachment.path else attachment.thumbnail?.path
                val label = when {
                    item.asPhoto -> "图片"
                    attachment.kind == AttachmentKind.VIDEO -> "视频"
                    else -> "文件"
                }
                Row(Modifier.fillMaxWidth().chatSquircleBackground(colors.secondaryContainer, 15.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).chatSquircleBackground(colors.surfaceContainer, 8.dp).chatSquircleClip(8.dp),
                        contentAlignment = Alignment.Center) {
                        val placeholder: @Composable () -> Unit = {
                            Icon(MiuixIcons.Regular.File, null, Modifier.size(20.dp), tint = colors.onSurfaceVariantSummary)
                        }
                        if (preview != null) {
                            MediaPreview(preview, MediaFormat.PHOTO, Modifier.fillMaxSize(), "${label}预览 $name",
                                animate = false, placeholder = placeholder, contentScale = ContentScale.Crop, sourceLease = item.lease)
                        } else placeholder()
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(label, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    }
                    ChatButton("上移", Modifier.semantics { contentDescription = "上移 $name" }, enabled = enabled && index > 0) {
                        onMove(index, index - 1)
                    }
                    ChatButton("下移", Modifier.semantics { contentDescription = "下移 $name" }, enabled = enabled && index < items.lastIndex) {
                        onMove(index, index + 1)
                    }
                }
            }
        }
    }
}
