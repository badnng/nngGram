package com.badnng.moe

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatListResizePolicyTest {
    @Test
    fun expandedDragIsBoundedAndIndependentCollapseRestoresTheChosenWidth() {
        val state = ChatListResizeState()
        fun width() = state.width(340.dp, 360.dp)

        state.resizeBy((-50).dp, 340.dp, 360.dp)
        assertEquals(320.dp, width())
        state.resizeBy(100.dp, 340.dp, 360.dp)
        assertEquals(360.dp, width())

        state.resizeTo(352.dp, 360.dp)
        state.setAvatarOnly(true)
        assertEquals(72.dp, width())
        state.setAvatarOnly(false)
        assertEquals(352.dp, width())
    }

    @Test
    fun openingInformationOrShrinkingTheWindowKeepsConversationSpace() {
        val max = maximumChatListWidth(980.dp, 72.dp, 300.dp)
        assertEquals(208.dp, max)
        assertEquals(208.dp, constrainedChatListWidth(400.dp, max))
        assertEquals(320.dp, maximumChatListWidth(1092.dp, 72.dp, 300.dp))
        assertEquals(360.dp, maximumChatListWidth(1494.dp, 72.dp, 0.dp))
    }

    @Test
    fun unreasonablySmallAvailableSpaceStillHasAValidMinimumRange() {
        assertEquals(72.dp, maximumChatListWidth(380.dp, 72.dp, 300.dp))
        assertEquals(72.dp, constrainedChatListWidth(300.dp, 40.dp))
    }
}
