package com.badnng.moe.chat

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf

enum class ChatMutationKind { DELETE, FORWARD }
enum class BotStartState { HIDDEN, CHECKING, READY }

/** Content is transient UI state. Never serialize this snapshot into diagnostics. */
@Immutable
data class ChatSnapshot(
    val enabled: Boolean = false,
    val token: ChatToken = ChatToken(0, 0, null),
    val items: ImmutableList<ChatItem> = persistentListOf(),
    val selected: ChatItem? = null,
    val messages: ImmutableList<ChatMessage> = persistentListOf(),
    val listLoading: Boolean = false,
    val listEnd: Boolean = false,
    val listError: ChatError? = null,
    val historyLoading: Boolean = false,
    val historyEnd: Boolean = false,
    val historyError: ChatError? = null,
    val sendPending: Boolean = false,
    val sendAttemptRevision: Long = 0,
    val sendError: ChatError? = null,
    val sendErrorChatId: Long? = null,
    val acceptedSendId: Long = 0,
    val acceptedSendChatId: Long? = null,
    val acceptedSendText: String? = null,
    val acceptedSendEntities: ImmutableList<MessageEntity> = persistentListOf(),
    val retryingIds: PersistentSet<Long> = persistentSetOf(),
    val readPending: Boolean = false,
    val readError: ChatError? = null,
    val senderNames: ImmutableMap<Long, String> = persistentMapOf(),
    val senderAvatars: ImmutableMap<Long, MediaFile> = persistentMapOf(),
    val senderAppearances: ImmutableMap<Long, com.badnng.moe.settings.SettingsProfileColorsValues> = persistentMapOf(),
    val appearanceCatalog: com.badnng.moe.settings.SettingsProfileColorsCatalog = com.badnng.moe.settings.SettingsProfileColorsCatalog(),
    val activeList: ChatListRef = ChatListRef(),
    val folders: ImmutableList<ChatFolderInfo> = persistentListOf(),
    val mainListPosition: Int = 0,
    val folderTagsEnabled: Boolean = false,
    val folderSettings: com.badnng.moe.folders.FolderSettingsSnapshot = com.badnng.moe.folders.FolderSettingsSnapshot(),
    val unreadChats: ImmutableMap<ChatListRef, Int> = persistentMapOf(),
    val knownChats: ImmutableList<ChatItem> = persistentListOf(),
    val folderEditorId: Int? = null,
    val folderEditor: ChatFolder? = null,
    val folderLoading: Boolean = false,
    val folderSaving: Boolean = false,
    val folderError: ChatError? = null,
    val folderRevision: Long = 0,
    val mediaFiles: ImmutableMap<Int, MediaFile> = persistentMapOf(),
    val autoMediaSettings: AutoMediaSettings = AutoMediaSettings(),
    val fileErrors: ImmutableMap<Int, ChatError> = persistentMapOf(),
    val downloadingFiles: PersistentSet<Int> = persistentSetOf(),
    val stickerOutlines: ImmutableMap<Int, StickerOutline> = persistentMapOf(),
    val stickerSets: ImmutableList<StickerPack> = persistentListOf(),
    val stickerSections: ImmutableList<StickerSection> = persistentListOf(),
    val stickers: ImmutableList<StickerItem> = persistentListOf(),
    val selectedStickerSetId: Long? = null,
    val stickersLoading: Boolean = false,
    val stickersError: ChatError? = null,
    val replyTarget: ChatMessage? = null,
    val replyQuote: MessageQuote? = null,
    val readDetailsMessageId: Long? = null,
    val readDetails: MessageReadDetails? = null,
    val readDetailsLoading: Boolean = false,
    val readDetailsError: ChatError? = null,
    val actionsMessageId: Long? = null,
    val actionsLoading: Boolean = false,
    val actionsError: ChatError? = null,
    val messageActions: MessageActions? = null,
    val editTarget: ChatMessage? = null,
    val editDraftRevision: Long = 0,
    val editPending: Boolean = false,
    val editError: ChatError? = null,
    val mutationMessageId: Long? = null,
    val mutationKind: ChatMutationKind? = null,
    val mutationPending: Boolean = false,
    val mutationError: ChatError? = null,
    val mutationRevision: Long = 0,
    val reactionMessageId: Long? = null,
    val reactionOptions: MessageReactionOptions? = null,
    val reactionsLoading: Boolean = false,
    val reactionPending: Boolean = false,
    val reactionError: ChatError? = null,
    val reactionErrorMessageId: Long? = null,
    val reactionVisuals: ImmutableMap<ReactionKey, ReactionVisual> = persistentMapOf(),
    val reactionVisualLoading: PersistentSet<ReactionKey> = persistentSetOf(),
    val reactionVisualErrors: PersistentSet<ReactionKey> = persistentSetOf(),
    val reactionPacks: ImmutableList<StickerPack> = persistentListOf(),
    val reactionPackEmojis: ImmutableList<ReactionChoice> = persistentListOf(),
    val reactionPackId: Long? = null,
    val reactionPacksLoading: Boolean = false,
    val reactionGroupSourceId: Long? = null,
    val reactionGroupPack: StickerPack? = null,
    val reactionGroupLoading: Boolean = false,
    val reactionGroupError: ChatError? = null,
    val account: AccountProfile? = null,
    val search: ChatSearchState = ChatSearchState(),
    val details: ChatDetailsState = ChatDetailsState(),
    val mediaIndex: ChatMediaIndexState = ChatMediaIndexState(),
    val jumpMessageId: Long? = null,
    val pinned: ChatPinnedState = ChatPinnedState(),
    val headerStatus: ChatHeaderStatus = ChatHeaderStatus(),
    val unreadBoundary: ChatUnreadBoundary? = null,
    val historyHasNewer: Boolean = false,
    val newerLoading: Boolean = false,
    val newerError: ChatError? = null,
    val jumpRevision: Long = 0,
    /** Only explicit message navigation authorizes a transient row highlight. */
    val jumpHighlight: Boolean = false,
    val forwardSourceNames: ImmutableMap<ForwardSourceIdentity, String> = persistentMapOf(),
    /** null uses the official defaults; an empty native list intentionally trusts no domains. */
    val linkConfirmationDomains: PersistentSet<String>? = null,
    val navigationFailureRevision: Long = 0,
    val reportSpam: ChatReportSpamState = ChatReportSpamState(),
    val botStart: BotStartState = BotStartState.HIDDEN,
) {
    override fun toString() = "ChatSnapshot(<redacted>)"
}

/** User IDs and sender-chat IDs are separate native identities, even when their numbers match. */
internal fun ChatSnapshot.senderAvatar(message: ChatMessage): MediaFile? = when {
    message.senderIsChat -> knownChats.firstOrNull { it.id == message.senderId }?.avatar
    message.senderId == account?.userId -> account?.avatar
    else -> senderAvatars[message.senderId]
}
