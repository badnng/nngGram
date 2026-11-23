package com.badnng.moe

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.badnng.moe.chat.ChatListFilter
import com.badnng.moe.chat.ChatListRef

/** In-memory list presentation state, owned by the workspace rather than its visible pane. */
@Stable
internal class ChatListPaneState(initialList: ChatListRef) {
    val tabScroll = ScrollState(0)
    val topTabsState = ChatFolderTopTabsState()
    internal var headerHasMounted = false
    private var activeList = initialList
    private val lists = mutableMapOf<ChatListRef, ChatListPaneListState>()

    internal fun selectList(list: ChatListRef) {
        if (activeList == list) return
        activeList = list
        val previous = lists[list]
        // An archive opening and a previously filtered list start with a fresh viewport.
        // Ordinary folder switches keep the list's position for the workspace session.
        if (list.folderId == -1 || (previous != null && previous.filter != ChatListFilterSelection())) {
            lists.remove(list)
        }
    }

    internal fun forList(list: ChatListRef): ChatListPaneListState =
        lists.getOrPut(list) { ChatListPaneListState() }
}

@Stable
internal class ChatListPaneListState {
    val listState = LazyListState()
    var filter by mutableStateOf(ChatListFilterSelection())
}

internal data class ChatListFilterSelection(
    val mode: ChatListFilter = ChatListFilter.ALL,
    val query: String = "",
) {
    val active: Boolean get() = mode == ChatListFilter.UNREAD || query.isNotBlank()

    override fun toString() = "ChatListFilterSelection(redacted)"
}

@Composable
internal fun rememberChatListPaneState(generation: Long, activeList: ChatListRef): ChatListPaneState {
    val state = remember(generation) { ChatListPaneState(activeList) }
    return remember(state, activeList) { state.apply { selectList(activeList) } }
}
