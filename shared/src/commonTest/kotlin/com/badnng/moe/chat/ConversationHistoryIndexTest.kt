package com.badnng.moe.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConversationHistoryIndexTest {
    @Test
    fun viewportLookupsReadOnlyTheRequestedRowsAfterIndexing() {
        val messages = List(4_000) { ChatMessage(id = it.toLong() + 1, chatId = 1) }
        var reads = 0
        val trackedHistory = object : AbstractList<ChatMessage>() {
            override val size: Int get() = messages.size
            override fun get(index: Int): ChatMessage {
                reads++
                return messages[index]
            }
        }
        val index = ConversationHistoryIndex(trackedHistory)
        reads = 0
        val visibleIds = (3_987L..4_000L).mapNotNull(index::messageIdAtPresentation).toSet()

        assertEquals(messages.takeLast(14), index.inHistoryOrder(visibleIds))
        assertEquals(14, reads)
    }

    @Test
    fun visibleAndMountedRowsKeepHistoryOrderAcrossNativeIdReplacement() {
        val older = ChatMessage(id = 20, chatId = 1)
        val pending = ChatMessage(id = -1, chatId = 1, delivery = MessageDelivery.PENDING)
        val sent = pending.copy(id = 30, delivery = MessageDelivery.SENT)
        val before = ConversationHistoryIndex(listOf(pending, older))
        val after = ConversationHistoryIndex(listOf(older, sent))

        assertEquals(pending.id, before.messageIdAtPresentation(pending.presentationId))
        assertEquals(1, before.reverseIndex(pending.id))
        assertEquals(sent.id, after.messageIdAtPresentation(pending.presentationId))
        assertNull(after.message(pending.id))
        assertEquals(0, after.reverseIndex(sent.id))
        assertEquals(1, after.reverseIndex(older.id))
        assertEquals(-1, after.reverseIndex(pending.id))
        assertEquals(listOf(older, sent), after.inHistoryOrder(setOf(sent.id, pending.id, older.id)))
    }
}
