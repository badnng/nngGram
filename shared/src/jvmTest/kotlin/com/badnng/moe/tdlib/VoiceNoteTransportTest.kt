package com.badnng.moe.tdlib

import com.badnng.moe.chat.*
import org.drinkless.tdlib.TdApi
import kotlin.test.*

class VoiceNoteTransportTest {
    @Test
    fun receivedVoiceDecodesTheNativeWaveformAndKeepsOnlyOrdinaryContent() {
        val packed = byteArrayOf(0xe0.toByte(), 0x03)
        val voice = TdApi.MessageVoiceNote(TdApi.VoiceNote().apply {
            duration = 3
            waveform = packed
            mimeType = "audio/ogg"
            this.voice = TdApi.File().apply { id = 7; size = 4096 }
        }, TdApi.FormattedText("caption", emptyArray()), false)
        val native = TdApi.Message().apply { id = 5; chatId = 10; content = voice }
        val message = mapChatMessage(native)
        val media = assertNotNull(message.playableVoice())
        assertEquals("caption", message.text)
        assertEquals(MediaFormat.VOICE, media.format)
        assertEquals(3, media.durationSeconds)
        val waveform = assertNotNull(media.voice).waveform
        assertEquals(listOf(0, 31, 0), waveform.toList())
        packed.fill(0)
        assertEquals(listOf(0, 31, 0), waveform.toList())
        assertTrue(unpackVoiceWaveform(ByteArray(641)).isEmpty())

        native.selfDestructType = TdApi.MessageSelfDestructTypeImmediately()
        assertNull(mapChatMessage(native).media)
        native.selfDestructType = null
        native.ephemeralContent = TdApi.EphemeralMessageContent()
        assertNull(mapChatMessage(native).media)
        native.ephemeralContent = null
        native.schedulingState = TdApi.MessageSchedulingStateSendAtDate()
        assertNull(mapChatMessage(native).media)
    }

    @Test
    fun listenedReceiptUsesNativeContentOpenAndContentUpdatesCannotIntroduceFiles() {
        val requests = mutableListOf<TdApi.Function<*>>()
        val results = mutableListOf<ChatResult<Unit>>()
        val session = OfficialTdChatSession { request, handler, _ -> requests += request; handler(TdApi.Ok()) }
        session.openVoiceMessage(10, 5, results::add)
        val request = assertIs<TdApi.OpenMessageContent>(requests.single())
        assertEquals(10L, request.chatId)
        assertEquals(5L, request.messageId)
        assertEquals(Unit, results.single().value)

        val updates = mutableListOf<ChatEvent>()
        val mapper = TdChatUpdateMapper(updates::add)
        val nativeVoice = TdApi.MessageVoiceNote().apply {
            voiceNote = TdApi.VoiceNote().apply { voice = TdApi.File().apply { id = 7 } }
        }
        mapper.accept(TdApi.UpdateMessageContent(10, 5, nativeVoice))
        assertEquals(7, assertIs<ChatEvent.Content>(updates.last()).voiceFileId)
        assertNull(assertIs<ChatEvent.Content>(updates.last()).media)
        mapper.accept(TdApi.UpdateMessageContentOpened(10, 5))
        assertEquals(ChatEvent.MessageContentOpened(10, 5), updates.last())
        mapper.accept(TdApi.UpdateMessageEphemeralContent(10, 5, TdApi.EphemeralMessageContent()))
        assertEquals(ChatEvent.VoicePlaybackRevoked(10, 5), updates.last())
        mapper.accept(TdApi.UpdateNewChat(TdApi.Chat().apply { id = -10; type = TdApi.ChatTypeSecret(1, 8) }))
        assertTrue(assertIs<ChatEvent.NewChat>(updates.last()).chat.isSecret)
    }

    @Test
    fun voiceUsesThePinnedNativeInputWithActualWaveformReplyAndNoPaidSend() {
        val requests = mutableListOf<TdApi.Function<*>>()
        val session = OfficialTdChatSession { request, _, _ -> requests += request }
        val lease = ownedAttachmentLease {}
        try {
            val waveform = ByteArray(63) { it.toByte() }
            val draft = VoiceNoteDraft("C:/synthetic/voice.ogg", 4096, 3, waveform, lease)
            session.sendVoiceNoteReply(10, draft, OutgoingReply(20)) {}
            val send = assertIs<TdApi.SendMessage>(requests.single())
            val input = assertIs<TdApi.InputMessageVoiceNote>(send.inputMessageContent)
            assertEquals(draft.path, assertIs<TdApi.InputFileLocal>(input.voiceNote.voiceNote).path)
            assertEquals(3, input.voiceNote.duration)
            assertContentEquals(waveform, input.voiceNote.waveform)
            assertNotSame(waveform, input.voiceNote.waveform)
            assertEquals(20L, assertIs<TdApi.InputMessageReplyToMessage>(send.replyTo).messageId)
            assertNull(input.caption)
            assertNull(input.selfDestructType)
            assertEquals(0L, send.options.paidMessageStarCount)
            assertFalse(send.options.allowPaidBroadcast)
        } finally { lease.release() }
    }

    @Test
    fun nativeVoicePermissionRemainsIndependentFromTextAndChangesWithGroupRestrictions() {
        val events = mutableListOf<ChatEvent>()
        val mapper = TdChatUpdateMapper(events::add)
        mapper.accept(TdApi.UpdateBasicGroup(TdApi.BasicGroup(1, 5, TdApi.ChatMemberStatusMember(0), true, 0)))
        mapper.accept(TdApi.UpdateNewChat(TdApi.Chat().apply {
            id = 10; type = TdApi.ChatTypeBasicGroup(1)
            permissions = TdApi.ChatPermissions().apply { canSendVoiceNotes = true; canSendBasicMessages = false }
        }))
        val chat = assertIs<ChatEvent.NewChat>(events.last()).chat
        assertTrue(chat.canSendVoiceNotes)
        assertFalse(chat.canSend)
        mapper.accept(TdApi.UpdateChatPermissions(10, TdApi.ChatPermissions().apply {
            canSendVoiceNotes = false; canSendBasicMessages = true
        }))
        val permission = assertIs<ChatEvent.Permissions>(events.last())
        assertFalse(permission.canSendVoiceNotes)
        assertTrue(permission.canSend)
    }
}
