package com.badnng.moe

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val MinimumChatListWidth = 72.dp
internal val MinimumExpandedChatListWidth = 320.dp
internal val MaximumExpandedChatListWidth = 360.dp
internal val MinimumWorkspaceConversationWidth = 360.dp
internal val WorkspaceInformationWidth = 300.dp

/** Keep a usable conversation when the information pane or window size changes. */
internal fun maximumChatListWidth(workspaceWidth: Dp, railWidth: Dp, informationWidth: Dp): Dp {
    val railGap = if (railWidth > 0.dp) WorkspaceColumnGap else 0.dp
    val informationGap = if (informationWidth > 0.dp) WorkspaceColumnGap else 0.dp
    return (workspaceWidth - WorkspaceColumnGap * 3 - railWidth - railGap - informationWidth -
        informationGap - MinimumWorkspaceConversationWidth).coerceIn(MinimumChatListWidth, MaximumExpandedChatListWidth)
}

internal fun constrainedChatListWidth(requested: Dp, maximum: Dp): Dp {
    val end = maximum.coerceIn(MinimumChatListWidth, MaximumExpandedChatListWidth)
    return requested.coerceIn(minOf(MinimumExpandedChatListWidth, end), end)
}

/** Collapse has its own ownership; moving the splitter never discards the restored expanded width. */
@Stable
internal class ChatListResizeState {
    private var requestedWidth by mutableStateOf<Dp?>(null)
    var collapsed by mutableStateOf(false)
        private set

    fun width(default: Dp, maximum: Dp): Dp =
        if (collapsed) MinimumChatListWidth else constrainedChatListWidth(requestedWidth ?: default, maximum)

    fun setAvatarOnly(value: Boolean) {
        collapsed = value
    }

    fun resizeTo(width: Dp, maximum: Dp) {
        collapsed = width <= MinimumChatListWidth
        if (!collapsed) requestedWidth = constrainedChatListWidth(width, maximum)
    }

    fun resizeBy(delta: Dp, default: Dp, maximum: Dp) {
        if (collapsed) {
            if (delta > 0.dp) collapsed = false
        } else {
            requestedWidth = constrainedChatListWidth(width(default, maximum) + delta, maximum)
        }
    }
}
