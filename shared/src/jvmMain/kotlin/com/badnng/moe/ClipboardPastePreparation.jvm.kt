package com.badnng.moe

import com.badnng.moe.chat.AttachmentKind
import com.badnng.moe.chat.LocalAttachment
import com.badnng.moe.chat.MAX_ALBUM_ATTACHMENTS
import com.badnng.moe.media.AttachmentFailure
import com.badnng.moe.media.AttachmentFiles
import com.badnng.moe.media.PhotoAttachmentValidation
import com.badnng.moe.media.inspectMp4Layout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import java.nio.file.Path

internal actual suspend fun inspectClipboardFiles(paths: List<String>): List<PreparedClipboardItem> =
    inspectClipboardFiles(paths, AttachmentFiles::inspect)

internal suspend fun inspectClipboardFiles(paths: List<String>, inspect: (String, AttachmentKind) -> LocalAttachment): List<PreparedClipboardItem> {
    require(paths.size in 1..20)
    val scope = currentCoroutineContext()
    val prepared = ArrayList<PreparedClipboardItem>(paths.size)
    try {
        runInterruptible(Dispatchers.IO) {
            val selected = paths.map { path ->
                scope.ensureActive()
                require(path.isNotBlank() && path.length <= 32_768 && '\u0000' !in path)
                val native = Path.of(path).toAbsolutePath().normalize()
                val file = inspect(native.toString(), AttachmentKind.FILE)
                val dimensions = PhotoAttachmentValidation.dimensions(file.path)
                if (dimensions == null) PreparedClipboardItem(file, false)
                else PreparedClipboardItem(file.copy(width = dimensions.first, height = dimensions.second), true)
            }
            // Ordinary mixed file lists cannot become one album. Avoid FFprobe and preview
            // creation entirely when an entry is already known to be a document.
            val mayGroup = selected.size in 2..MAX_ALBUM_ATTACHMENTS && selected.all { item ->
                scope.ensureActive()
                item.asPhoto || inspectMp4Layout(Path.of(item.attachment.path)).isMp4
            }
            for (item in selected) {
                scope.ensureActive()
                val video = if (mayGroup && !item.asPhoto) {
                    try {
                        inspect(item.attachment.path, AttachmentKind.VIDEO)
                    } catch (_: AttachmentFailure) {
                        scope.ensureActive()
                        null
                    }
                } else null
                prepared += if (video == null) item else PreparedClipboardItem(video.copy(lease = null), false, video.lease)
            }
        }
        scope.ensureActive()
        return prepared
    } catch (error: Throwable) {
        prepared.forEach { it.lease?.release() }
        throw error
    }
}
