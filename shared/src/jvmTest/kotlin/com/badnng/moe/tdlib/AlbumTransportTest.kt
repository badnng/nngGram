package com.badnng.moe.tdlib

import com.badnng.moe.chat.AlbumAttachment
import com.badnng.moe.chat.AttachmentKind
import com.badnng.moe.chat.ChatError
import com.badnng.moe.chat.ChatMessage
import com.badnng.moe.chat.ChatResult
import com.badnng.moe.chat.LocalAttachment
import com.badnng.moe.chat.LocalAttachmentThumbnail
import com.badnng.moe.chat.MAX_ALBUM_ATTACHMENTS
import com.badnng.moe.chat.MessageDelivery
import com.badnng.moe.chat.MessageEntity
import com.badnng.moe.chat.MessageEntityKind
import com.badnng.moe.chat.MessageKind
import com.badnng.moe.chat.MessageQuote
import com.badnng.moe.chat.OutgoingReply
import com.badnng.moe.chat.RichMessageText
import com.badnng.moe.media.AttachmentFiles
import com.badnng.moe.settings.LoginEmailSuggestions
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.drinkless.tdlib.TdApi

class AlbumTransportTest {
    @Test fun mixedAlbumUsesOneOrderedNativeRequestWithRichCaptionAndValidatedQuote() {
        val fixture = Fixture()
        val caption = RichMessageText("✨ caption", listOf(MessageEntity(2, 7, MessageEntityKind.BOLD)))
        val quote = OutgoingReply(30, MessageQuote(7, RichMessageText("quoted")))
        fixture.session.sendAlbum(10, listOf(photo(), video()), caption, true, quote, fixture.results::add)
        fixture.answerQuote()

        val request = assertIs<TdApi.SendMessageAlbum>(fixture.last.command)
        assertEquals(10L, request.chatId)
        assertNull(request.topicId)
        assertFalse(request.options.allowPaidBroadcast)
        assertEquals(0L, request.options.paidMessageStarCount)
        assertFalse(request.options.onlyPreview)
        val nativeReply = assertIs<TdApi.InputMessageReplyToMessage>(request.replyTo)
        assertEquals(30L, nativeReply.messageId)
        assertEquals(7, nativeReply.quote.position)
        assertEquals("quoted", nativeReply.quote.text.text)
        val inputs = request.inputMessageContents
        assertEquals(2, inputs.size)
        val first = assertIs<TdApi.InputMessagePhoto>(inputs[0])
        assertEquals("C:/synthetic/image.jpg", assertIs<TdApi.InputFileLocal>(first.photo.photo).path)
        assertEquals(640, first.photo.width)
        assertEquals(caption, mapRichText(first.caption))
        assertTrue(first.showCaptionAboveMedia)
        val second = assertIs<TdApi.InputMessageVideo>(inputs[1])
        assertEquals("C:/synthetic/video.mp4", assertIs<TdApi.InputFileLocal>(second.video.video).path)
        assertEquals("C:/synthetic/thumb.jpg", assertIs<TdApi.InputFileLocal>(second.video.thumbnail.thumbnail).path)
        assertTrue(second.video.supportsStreaming)
        assertTrue(second.showCaptionAboveMedia)
        assertTrue(second.caption.text.isEmpty())
        assertTrue(second.caption.entities.isEmpty())

        fixture.last.result(TdApi.Messages(-1, arrayOf(photoMessage(), videoMessage())))
        val accepted = assertNotNull(fixture.results.single().value)
        assertEquals(listOf(-12L, 31L), accepted.map { it.id })
        assertEquals(listOf(MessageKind.PHOTO, MessageKind.VIDEO), accepted.map { it.kind })
        assertTrue(accepted.all { it.delivery == MessageDelivery.PENDING })
    }

    @Test fun uncertainNativeOutcomesStayDistinctFromADefiniteRejection() {
        val malformed = listOf(
            TdApi.Ok(),
            TdApi.Messages(2, arrayOf(photoMessage())),
            TdApi.Messages(2, arrayOf(photoMessage(), null)),
            TdApi.Messages(2, arrayOf(photoMessage(), videoMessage().apply { chatId = 11 })),
            TdApi.Messages(2, arrayOf(photoMessage(), videoMessage().apply { mediaAlbumId = 0 })),
            TdApi.Messages(2, arrayOf(photoMessage(), videoMessage().apply { mediaAlbumId = 6 })),
            TdApi.Messages(2, arrayOf(photoMessage(), videoMessage().apply { id = -12 })),
            TdApi.Messages(2, arrayOf(photoMessage(), videoMessage().apply { id = 0 })),
            TdApi.Messages(2, arrayOf(photoMessage(), videoMessage().apply { isOutgoing = false })),
            TdApi.Messages(2, arrayOf(photoMessage(), pendingMessage(31, TdApi.MessageVideoNote()))),
            TdApi.Messages(2, arrayOf(videoMessage(), photoMessage())),
        )
        for (response in malformed) {
            val fixture = submit()
            fixture.last.result(response)
            fixture.last.failed()
            assertEquals(ChatResult(emptyList<ChatMessage>()), fixture.results.single())
        }
        val abandoned = submit()
        abandoned.last.failed()
        abandoned.last.result(TdApi.Messages(2, arrayOf(photoMessage(), videoMessage())))
        assertEquals(ChatResult(emptyList<ChatMessage>()), abandoned.results.single())
        val rejected = submit()
        rejected.last.result(TdApi.Error(403, "synthetic rejection"))
        assertEquals(ChatError.FORBIDDEN, rejected.results.single().error)
        assertEquals(403, rejected.results.single().code)
        assertNull(rejected.results.single().value)
    }

    @Test fun invalidAlbumAndReplacedSelectionFailBeforeNativeSubmission() {
        for (attachments in listOf(listOf(photo()), List(MAX_ALBUM_ATTACHMENTS + 1) { photo() },
            listOf(photo(), photo().copy(asPhoto = false)))) {
            val fixture = Fixture()
            fixture.session.sendAlbum(10, attachments, RichMessageText(""), false, null, fixture.results::add)
            assertEquals(ChatError.REQUEST_FAILED, fixture.results.single().error)
            assertTrue(fixture.requests.isEmpty())
        }
        val path = Files.createTempFile("native-album-selection", ".jpg")
        try {
            Files.write(path, byteArrayOf(1))
            val first = AlbumAttachment(AttachmentFiles.inspect(path.toString(), AttachmentKind.FILE).copy(width = 2, height = 2), true)
            val fixture = Fixture()
            val quote = OutgoingReply(30, MessageQuote(7, RichMessageText("quoted")))
            fixture.session.sendAlbum(10, listOf(first, video()), RichMessageText(""), false, quote, fixture.results::add)
            Files.write(path, byteArrayOf(1, 2))
            fixture.answerQuote()
            assertTrue(fixture.requests.none { it.command is TdApi.SendMessageAlbum })
            assertEquals(ChatError.REQUEST_FAILED, fixture.results.single().error)
        } finally {
            Files.deleteIfExists(path)
        }
    }

    @Test fun admittedAlbumReceivesItsNativeReceiptWhenTheAccountBecomesGated() {
        val gate = TdUserInteractionGate()
        val requests = mutableListOf<Request>()
        val results = mutableListOf<Pair<Boolean, ChatResult<List<ChatMessage>>>>()
        val session = OfficialTdChatSession(gate.guard { command, result, failed -> requests += Request(command, result, failed) })
        session.sendAlbum(10, listOf(photo(), video()), RichMessageText(""), false, null) {
            results += gate.callbackIsTerminal() to it
        }
        gate.update(LoginEmailSuggestions(revision = 1, requiredPresent = true, requiredEpoch = 1))
        assertFalse(gate.allowsOrdinary())
        requests.single().result(TdApi.Messages(2, arrayOf(photoMessage(), videoMessage())))
        val (terminal, result) = results.single()
        assertTrue(terminal)
        assertEquals(listOf(-12L, 31L), result.value?.map { it.id })
    }

    private fun submit() = Fixture().apply {
        session.sendAlbum(10, listOf(photo(), video()), RichMessageText(""), false, null, results::add)
    }

    private fun photo() = AlbumAttachment(LocalAttachment(AttachmentKind.FILE, "C:/synthetic/image.jpg", "image.jpg", 400,
        width = 640, height = 360), true)

    private fun video() = AlbumAttachment(LocalAttachment(AttachmentKind.VIDEO, "C:/synthetic/video.mp4", "video.mp4", 900,
        durationSeconds = 4, width = 640, height = 360, supportsStreaming = true,
        thumbnail = LocalAttachmentThumbnail("C:/synthetic/thumb.jpg", 160, 90, 30)), false)

    private fun photoMessage() = pendingMessage(-12, TdApi.MessagePhoto())

    private fun videoMessage() = pendingMessage(31, TdApi.MessageVideo())

    private fun pendingMessage(messageId: Long, messageContent: TdApi.MessageContent) = TdApi.Message().apply {
        id = messageId
        chatId = 10
        isOutgoing = true
        mediaAlbumId = -5
        content = messageContent
        sendingState = TdApi.MessageSendingStatePending(0)
    }

    private class Fixture {
        val results = mutableListOf<ChatResult<List<ChatMessage>>>()
        val requests = mutableListOf<Request>()
        val session = OfficialTdChatSession { command, result, failed -> requests += Request(command, result, failed) }
        val last get() = requests.last()

        fun answerQuote() {
            assertIs<TdApi.GetMessageProperties>(last.command)
            last.result(TdApi.MessageProperties().apply { canBeReplied = true })
            assertIs<TdApi.GetMessage>(last.command)
            last.result(TdApi.Message().apply {
                id = 30
                chatId = 10
                content = TdApi.MessageText(TdApi.FormattedText("prefix quoted tail", emptyArray()), null, null)
            })
            assertEquals("message_reply_quote_length_max", assertIs<TdApi.GetOption>(last.command).name)
            last.result(TdApi.OptionValueInteger(256))
        }
    }

    private class Request(val command: TdApi.Function<*>, val result: (TdApi.Object) -> Unit, val failed: () -> Unit)
}
