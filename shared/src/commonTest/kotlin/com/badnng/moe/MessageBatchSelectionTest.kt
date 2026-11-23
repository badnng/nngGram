package com.badnng.moe

import com.badnng.moe.chat.*
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.*

class MessageBatchSelectionTest {
    @Test fun destinationUsesTheNativePermissionForAnimationsAndRequiresKnownKinds() {
        val base = ChatItem(20, "Destination")
        val source = ChatMessage(1, 10, kind = MessageKind.ANIMATION)
        assertTrue(base.copy(canSendVideos = false).acceptsForward(source))
        assertFalse(base.copy(canSendStickers = false).acceptsForward(source))
        assertFalse(base.acceptsForward(source.copy(kind = MessageKind.OTHER)))
        assertFalse(base.copy(isSecret = true).acceptsForward(source))
        assertFalse(base.copy(isBlocked = true).acceptsForward(source))

        val video = source.copy(kind = MessageKind.VIDEO)
        val file = source.copy(kind = MessageKind.FILE)
        assertFalse(base.acceptsForward(video))
        assertFalse(base.acceptsForward(file))
        assertTrue(base.acceptsForward(video.copy(media = MessageMedia(MediaFile(1), format = MediaFormat.VIDEO))))
        assertTrue(base.acceptsForward(file.copy(media = MessageMedia(MediaFile(2), format = MediaFormat.FILE))))
    }

    @Test fun aDefinitiveForwardRejectionLeavesTheExactSelectionAvailableForReview() {
        val snapshot = ChatSnapshot(enabled = true, token = ChatToken(1, 1, 10),
            messages = listOf(ChatMessage(1, 10), ChatMessage(2, 10)).toPersistentList())
        val state = ConversationMessageSelection()
        state.toggle(snapshot, 1)
        state.toggle(snapshot, 2)
        state.acceptCapabilities(state.beginCapabilitiesRequest(), ChatResult(MessageBatchCapabilities(canForward = true)))
        state.openReview(ChatMutationKind.FORWARD)
        val review = assertNotNull(state.review)
        review.pending = true
        state.completeForward(review, ChatResult(error = ChatError.FORBIDDEN, code = 403))
        assertSame(review, state.review)
        assertFalse(review.pending)
        assertEquals(ChatError.FORBIDDEN, review.error)
        assertEquals(setOf(1L, 2L), state.selected.ids)
        assertNull(state.capabilities)
        assertEquals(1, state.retryRevision)
    }

    @Test fun rangeFollowsCurrentHistorySkipsIneligibleRowsAndStopsAtOneHundred() {
        val messages = (1L..112L).map { id ->
            when (id) {
                3L -> ChatMessage(id, 10, kind = MessageKind.SERVICE)
                4L -> ChatMessage(id, 10, delivery = MessageDelivery.PENDING)
                5L -> ChatMessage(id, 20)
                else -> ChatMessage(id, 10)
            }
        }
        val start = HistoryMessageSelection().toggle(messages, 10, 112, extend = false)
        val range = start.toggle(messages, 10, 1, extend = true)
        assertEquals((13L..112L).toSet(), range.ids)
        assertEquals(range, range.toggle(messages, 10, 3, extend = false))
        val shortened = range.toggle(messages, 10, 20, extend = false).toggle(messages, 10, 60, extend = true)
        assertFalse(shortened.ids.any { it in 20L..60L })
        assertEquals(setOf(18L, 19L), shortened.retain(messages.subList(17, 23), 10).ids)
    }

    @Test fun aPartialForwardClearsAcceptedIdsAndRejectsPreviousPermissionReceipts() {
        val snapshot = ChatSnapshot(enabled = true, token = ChatToken(1, 1, 10),
            messages = (1L..3L).map { ChatMessage(it, 10) }.toPersistentList())
        val state = ConversationMessageSelection()
        state.toggle(snapshot, 1)
        val previous = state.beginCapabilitiesRequest()
        state.toggle(snapshot, 3, extend = true)
        state.acceptCapabilities(previous, ChatResult(MessageBatchCapabilities(canForward = true)))
        assertNull(state.capabilities)
        state.acceptCapabilities(state.beginCapabilitiesRequest(), ChatResult(MessageBatchCapabilities(canForward = true)))
        state.openReview(ChatMutationKind.FORWARD)
        val review = assertNotNull(state.review)
        assertEquals(listOf(1L, 2L, 3L), review.ids)
        review.pending = true
        state.completeForward(review, ChatResult(MessageBatchForwardResult(listOf(1, 3), 3), ChatError.REQUEST_FAILED))
        assertEquals(setOf(2L), state.selected.ids)
        assertNull(state.review)
        assertNull(state.capabilities)
        assertNotNull(state.feedback)
        state.acceptCapabilities(state.beginCapabilitiesRequest(), ChatResult(MessageBatchCapabilities(canForward = true)))
        state.openReview(ChatMutationKind.FORWARD)
        val retry = assertNotNull(state.review)
        assertEquals(listOf(2L), retry.ids)
        retry.pending = true
        state.completeForward(retry, ChatResult(MessageBatchForwardResult(emptyList(), 1, remainingSourceIdsKnown = false), ChatError.REQUEST_FAILED))
        assertTrue(state.selected.ids.isEmpty())
        assertNull(state.review)
        assertNotNull(state.feedback)
    }
}
