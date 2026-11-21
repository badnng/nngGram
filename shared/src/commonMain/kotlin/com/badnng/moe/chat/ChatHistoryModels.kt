package com.badnng.moe.chat

import androidx.compose.runtime.Immutable

/** Frozen when a conversation opens; subsequent read acknowledgements never move this boundary. */
@Immutable
data class ChatUnreadBoundary(val afterMessageId: Long, val firstUnreadMessageId: Long? = null) {
    override fun toString() = "ChatUnreadBoundary(<redacted>)"
}
