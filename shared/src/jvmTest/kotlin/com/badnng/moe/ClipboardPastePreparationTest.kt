package com.badnng.moe

import com.badnng.moe.chat.*
import com.badnng.moe.media.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.*

class ClipboardPastePreparationTest {
    @Test fun actualFileContentsChoosePhotoOrDocumentWithoutDeletingExplorerFiles() = runBlocking {
        val photo = Files.createTempFile("nnggram-paste-inspect-", ".txt")
        val file = Files.createTempFile("nnggram-paste-inspect-", ".png")
        try {
            check(ImageIO.write(BufferedImage(32, 20, BufferedImage.TYPE_INT_RGB), "png", photo.toFile()))
            Files.writeString(file, "synthetic plain text")
            val prepared = prepareClipboardBatch(ClipboardAttachmentContent.FileList(listOf(photo.toString(), file.toString())))
            assertEquals(listOf(true, false), prepared.items.map { it.asPhoto })
            assertEquals(32, prepared.items.first().attachment.width)
            prepared.close()
            assertTrue(Files.exists(photo) && Files.exists(file), "Clipboard files copied from Explorer never become owned temporary files.")
        } finally { Files.deleteIfExists(photo); Files.deleteIfExists(file) }
    }

    @Test fun screenshotOwnershipSurvivesUiDismissalUntilNativeAndRetainedDisplayHandlesRelease() = runBlocking {
        var closed = 0
        val staged = object : StagedClipboardImage {
            override val path = "synthetic-only.png"
            override val width = 20
            override val height = 20
            override fun close() { closed++ }
        }
        val prepared = prepareClipboardBatch(ClipboardAttachmentContent.PngImage(byteArrayOf(1)),
            stage = { staged }, inspect = { listOf(PreparedClipboardItem(LocalAttachment(AttachmentKind.FILE, staged.path, "native.png", 20), true)) })
        val display = prepared.retainForDisplay()
        val native = assertNotNull(prepared.items.single().lease?.retain())
        assertEquals("截图.png", prepared.items.single().attachment.fileName)
        prepared.close()
        assertEquals(0, closed)
        display.close()
        assertEquals(0, closed)
        native.release()
        native.release()
        prepared.close()
        assertEquals(1, closed)
    }

    @Test fun cancellationAfterStagingAndOversizedListsDoNotLeaveOwnedFiles() = runBlocking {
        var closed = 0
        var inspections = 0
        val staged = object : StagedClipboardImage {
            override val path = "synthetic.png"
            override val width = 20
            override val height = 20
            override fun close() { closed++ }
        }
        assertFailsWith<CancellationException> {
            prepareClipboardBatch(ClipboardAttachmentContent.PngImage(byteArrayOf(1)), stage = { staged }, inspect = { throw CancellationException() })
        }
        assertEquals(1, closed)
        assertFailsWith<IllegalArgumentException> {
            prepareClipboardBatch(ClipboardAttachmentContent.FileList(List(21) { "synthetic" }), inspect = { inspections++; emptyList() })
        }
        assertEquals(0, inspections)
    }

    @Test fun albumCandidatesKeepNativeVideoMetadataAndSeparateThumbnailOwnershipFromTheSourceFile() = runBlocking {
        val video = syntheticMp4()
        val unqualified = syntheticMp4()
        try {
            var released = 0
            val lease = ownedAttachmentLease { released++ }
            val thumbnail = LocalAttachmentThumbnail("thumbnail.jpg", 160, 90, 60)
            val items = inspectClipboardFiles(listOf(video.toString(), unqualified.toString())) { path, kind ->
                val file = AttachmentFiles.inspect(path, AttachmentKind.FILE)
                when {
                    kind == AttachmentKind.FILE -> file
                    path == video.toString() -> file.copy(kind = AttachmentKind.VIDEO, durationSeconds = 2,
                        width = 640, height = 360, supportsStreaming = true, thumbnail = thumbnail, lease = lease)
                    else -> throw AttachmentFailure(AttachmentFailure.Reason.VIDEO_FORMAT)
                }
            }
            val batch = PreparedClipboardBatch(items)
            val display = batch.retainForDisplay()
            assertEquals(listOf(AttachmentKind.VIDEO, AttachmentKind.FILE), items.map { it.attachment.kind })
            assertEquals(thumbnail, items.first().attachment.thumbnail)
            assertNotNull(items.first().attachment.source)
            assertNull(items.first().attachment.lease)
            assertSame(lease, items.first().lease)
            batch.close()
            assertEquals(0, released)
            display.close()
            assertEquals(1, released)
            assertTrue(Files.exists(video))
        } finally {
            Files.deleteIfExists(video)
            Files.deleteIfExists(unqualified)
        }
    }

    @Test fun cancelledClipboardInspectionReleasesEveryAlreadyPreparedVideoThumbnail() = runBlocking {
        val video = syntheticMp4()
        val interrupted = syntheticMp4()
        try {
            var released = 0
            assertFailsWith<CancellationException> {
                inspectClipboardFiles(listOf(video.toString(), interrupted.toString())) { path, kind ->
                    val file = AttachmentFiles.inspect(path, AttachmentKind.FILE)
                    when {
                        kind == AttachmentKind.FILE -> file
                        path == video.toString() -> file.copy(kind = AttachmentKind.VIDEO, lease = ownedAttachmentLease { released++ })
                        else -> throw CancellationException("cancel during second probe")
                    }
                }
            }
            assertEquals(1, released)
        } finally {
            Files.deleteIfExists(video)
            Files.deleteIfExists(interrupted)
        }
    }

    @Test fun aKnownDocumentLeavesMixedClipboardFilesOnTheExistingSerialPath() = runBlocking {
        val video = syntheticMp4()
        val document = Files.createTempFile("clipboard-mixed-document-", ".txt")
        try {
            Files.writeString(document, "synthetic document")
            val items = inspectClipboardFiles(listOf(video.toString(), document.toString())) { path, kind ->
                assertEquals(AttachmentKind.FILE, kind, "Do not probe videos in a batch that cannot become an album")
                AttachmentFiles.inspect(path, kind)
            }
            assertEquals(2, items.size)
            assertTrue(items.all { it.attachment.kind == AttachmentKind.FILE && it.lease == null })
        } finally {
            Files.deleteIfExists(video)
            Files.deleteIfExists(document)
        }
    }

    private fun syntheticMp4(): Path {
        val bytes = ByteBuffer.allocate(37)
            .putInt(20).putInt(0x66747970).putInt(0x69736F6D).putInt(0).putInt(0x69736F6D)
            .putInt(8).putInt(0x6D6F6F76)
            .putInt(9).putInt(0x6D646174).put(1)
            .array()
        return Files.write(Files.createTempFile("clipboard-album-detection-", ".mp4"), bytes)
    }
}
