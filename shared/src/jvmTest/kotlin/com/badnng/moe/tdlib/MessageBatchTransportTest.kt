package com.badnng.moe.tdlib

import com.badnng.moe.chat.ChatError
import com.badnng.moe.chat.ChatResult
import com.badnng.moe.chat.MAX_SELECTED_MESSAGES
import org.drinkless.tdlib.TdApi
import kotlin.test.*

class MessageBatchTransportTest {
    @Test
    fun batchDeletionUsesOnlyTheExactAuthorizedIdsAndScope() {
        val fixture = Fixture()
        val results = mutableListOf<ChatResult<Unit>>()
        fixture.session.deleteAuthorizedMessageBatch(10, listOf(31, 33), false, results::add)
        val deletion = assertIs<TdApi.DeleteMessages>(fixture.last.command)
        assertEquals(10L, deletion.chatId)
        assertContentEquals(longArrayOf(31, 33), deletion.messageIds)
        assertFalse(deletion.revoke)
        fixture.last.result(TdApi.Ok())
        assertEquals(Unit, results.single().value)

        listOf(emptyList(), listOf(31L, 31L), listOf(33L, 31L), listOf(0L, 31L),
            (1L..MAX_SELECTED_MESSAGES + 1L).toList()).forEach { ids ->
            fixture.session.deleteAuthorizedMessageBatch(10, ids, true, results::add)
            assertNotNull(results.last().error)
        }
        assertEquals(1, fixture.requests.size)
    }

    @Test
    fun nativeForwardRetainsAttributionAndSettlesDefiniteSlotsWithoutPayment() {
        val fixture = Fixture()
        val results = mutableListOf<ChatResult<NativeMessageBatchForwardResult>>()
        fixture.session.forwardAuthorizedMessageBatch(10, listOf(31, 33, 38), 20, results::add)
        val forward = assertIs<TdApi.ForwardMessages>(fixture.last.command)
        assertEquals(10L, forward.fromChatId)
        assertEquals(20L, forward.chatId)
        assertContentEquals(longArrayOf(31, 33, 38), forward.messageIds)
        assertFalse(forward.sendCopy)
        assertFalse(forward.removeCaption)
        assertFalse(forward.options.allowPaidBroadcast)
        assertFalse(forward.options.onlyPreview)
        assertEquals(0L, forward.options.paidMessageStarCount)
        fixture.last.result(TdApi.Messages(3, arrayOf(targetMessage(70), null, targetMessage(71))))

        val result = results.single()
        assertEquals(ChatError.REQUEST_FAILED, result.error)
        val value = assertNotNull(result.value)
        assertTrue(value.remainingSourceIdsKnown)
        assertEquals(listOf(31L to 70L, 38L to 71L), value.accepted.map { (source, target) -> source to target.id })
        assertEquals(1, fixture.requests.size)
    }

    @Test
    fun malformedResponsesDoNotGuessRejectedIdsOrAcceptAnotherChatsMessage() {
        val cases = listOf(
            TdApi.Messages(3, arrayOf(targetMessage(70))) to emptyList(),
            TdApi.Messages(3, arrayOf(targetMessage(70), targetMessage(71).apply { chatId = 25 }, null)) to listOf(31L),
            TdApi.Messages(3, arrayOf(targetMessage(70), targetMessage(70), targetMessage(71))) to listOf(38L),
        )
        for ((native, expected) in cases) {
            val fixture = Fixture()
            val results = mutableListOf<ChatResult<NativeMessageBatchForwardResult>>()
            fixture.session.forwardAuthorizedMessageBatch(10, listOf(31, 33, 38), 20, results::add)
            fixture.last.result(native)
            val result = results.single()
            assertEquals(ChatError.REQUEST_FAILED, result.error)
            val value = assertNotNull(result.value)
            assertFalse(value.remainingSourceIdsKnown)
            assertEquals(expected, value.accepted.map { it.first })
        }
    }

    @Test
    fun protectedSourceRejectionKeepsTheNativePermissionCodeWithoutASettlement() {
        val fixture = Fixture()
        val results = mutableListOf<ChatResult<NativeMessageBatchForwardResult>>()
        fixture.session.forwardAuthorizedMessageBatch(10, listOf(31, 33), 20, results::add)
        fixture.last.result(TdApi.Error(400, "Message has protected content and can't be forwarded"))
        assertEquals(ChatError.FORBIDDEN, results.single().error)
        assertEquals(400, results.single().code)
        assertNull(results.single().value)
    }

    private fun targetMessage(messageId: Long) = TdApi.Message().apply {
        id = messageId
        chatId = 20
        senderId = TdApi.MessageSenderUser(5)
        content = TdApi.MessageText(TdApi.FormattedText("synthetic forwarded message", emptyArray()), null, null)
    }

    private class Fixture {
        val requests = mutableListOf<Request>()
        val session = OfficialTdChatSession { command, result, _ -> requests += Request(command, result) }
        val last get() = requests.last()
    }

    private class Request(val command: TdApi.Function<*>, val result: (TdApi.Object) -> Unit)
}
