package com.badnng.moe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.*
import com.badnng.moe.media.windowActivityAllowsAnimation
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
internal fun ChatListPane(
    snapshot: ChatSnapshot,
    onSelect: (Long) -> Unit,
    onRetryLoad: () -> Unit,
    onSelectList: (ChatListRef) -> Unit,
    onManageFolders: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
    features: ChatFeatureActions,
    onSearch: () -> Unit = {},
    folderTabs: (@Composable () -> Unit)? = null,
    collapsed: Boolean = false,
    state: ChatListPaneState = rememberChatListPaneState(snapshot.token.generation, snapshot.activeList),
    pageInteractive: Boolean = true,
    onLockNow: (() -> Unit)? = null,
    chrome: ChatListCardChrome,
) {
    val colors = MiuixTheme.colorScheme
    val compact = LocalDesktopChatLayout.current.compact
    val slim = !LocalDesktopChatLayout.current.showRail
    val paneState = state.forList(snapshot.activeList)
    val filter = paneState.filter
    val filteredChats = remember(snapshot.items, filter.mode, filter.query) {
        visibleChatItems(snapshot.items, filter.mode, filter.query)
    }
    val folderOrder = remember(snapshot.folders, snapshot.mainListPosition) {
        snapshot.folders.map { it.id }.toMutableList().apply {
            add(snapshot.mainListPosition.coerceIn(0, size), 0)
            add(-1)
        }
    }
    val listState = paneState.listState
    val tabScroll = state.tabScroll
    val scrollScope = rememberCoroutineScope()
    val showScrollToTop by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val revealSelectedTabOnMount = !state.headerHasMounted
    SideEffect { state.headerHasMounted = true }
    val surface = colors.surfaceContainer
    val backdrop = rememberChatBackdrop(surface)
    var headerHeight by remember { mutableIntStateOf(0) }
    var listViewportHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val headerInset = with(density) { headerHeight.toDp() }
    val headerFeather = 24.dp
    val bodyContent = ChatListBodyContent(snapshot, paneState, filteredChats, filter.active)
    fun activateInlineFolder(list: ChatListRef) {
        if (!pageInteractive) return
        if (list == snapshot.activeList) listState.requestScrollToItem(0) else onSelectList(list)
    }
    val headerContent: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            if (collapsed) {
                Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    leadingContent?.invoke()
                    chrome.onToggleCollapsed?.let { onToggle ->
                        WorkspaceActionIcon(MiuixIcons.Regular.Sidebar, "展开聊天栏", onToggle,
                            enabled = pageInteractive, modifier = Modifier.chatListHeaderControlSurface(18.dp, circular = true))
                    }
                    WorkspaceActionIcon(MiuixIcons.Regular.Search, "搜索聊天", onSearch,
                        enabled = pageInteractive, modifier = Modifier.chatListHeaderControlSurface(18.dp, circular = true))
                    if (onLockNow != null) WorkspaceActionIcon(MiuixIcons.Regular.Lock, "锁定应用", onLockNow,
                        enabled = pageInteractive, modifier = Modifier.chatListHeaderControlSurface(18.dp, circular = true))
                    folderTabs?.invoke()
                }
            } else {
                ChatListCardHeader(
                    title = if (snapshot.activeList.folderId == 0) "聊天" else snapshot.listTitle(),
                    chrome = chrome, account = leadingContent, onSearch = onSearch, onLockNow = onLockNow,
                    onManageFolders = onManageFolders,
                    enabled = pageInteractive,
                )
                if (folderTabs != null) folderTabs() else if (chrome.showInlineFolders) Row(Modifier.fillMaxWidth()
                    .verticalWheelToHorizontal(tabScroll).horizontalScroll(tabScroll)
                    .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
                    ChatListTab("全部", snapshot.activeList.folderId == 0,
                        revealSelectedOnMount = revealSelectedTabOnMount,
                        revealSelectedOnChange = false,
                        unreadCount = if (slim) deviceFolderUnread(snapshot, ChatListRef())?.takeIf { it > 0 } else null) {
                        activateInlineFolder(ChatListRef())
                    }
                    (if (slim) snapshot.folders else snapshot.folders.take(2)).forEach { folder ->
                        ChatListTab(folder.name, snapshot.activeList.folderId == folder.id,
                            revealSelectedOnMount = revealSelectedTabOnMount,
                            revealSelectedOnChange = false,
                            unreadCount = if (slim) deviceFolderUnread(snapshot, ChatListRef(folder.id))?.takeIf { it > 0 } else null) {
                            activateInlineFolder(ChatListRef(folder.id))
                        }
                    }
                }
            }
        }
    }
    // The opaque card fill is visible independently of the layer recorded for glass sampling.
    Box(modifier.background(surface)) {
        CompositionLocalProvider(LocalChatBackdrop provides backdrop) {
        // Folder changes move only the sampled list body. The actual header and its
        // controls remain mounted once above this source through every transition frame.
        key(snapshot.token.generation) {
            AnimatedContent(snapshot.activeList,
                modifier = Modifier.fillMaxSize().chatBackdropSource(backdrop),
                label = "folder list body",
                transitionSpec = {
                    val direction = if (folderOrder.indexOf(targetState.folderId) >= folderOrder.indexOf(initialState.folderId)) 1 else -1
                    (slideInHorizontally(tween(220)) { direction * it / 8 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(180)) { -direction * it / 8 } + fadeOut(tween(140)))
                }) { shown ->
                val active = shown == snapshot.activeList
                val retained = remember(shown) { RetainedChatListBody(bodyContent) }
                if (active) SideEffect { retained.content = bodyContent }
                val content = if (active) bodyContent else retained.content
                val interactive = pageInteractive && active
                ChatListBody(content, headerInset, collapsed, features, interactive, onSelect, onRetryLoad,
                    onViewportHeight = { if (interactive) listViewportHeight = it })
            }
        }
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { headerHeight = it.height }) {
            ChatProgressiveBlur(backdrop, bottom = false,
                Modifier.matchParentSize().blurFeather(headerFeather, bottom = false), surface = surface)
            headerContent()
        }
        if (!collapsed) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(ChatListCardNavigationHeight)) {
                ChatProgressiveBlur(backdrop, bottom = true,
                    Modifier.matchParentSize().blurFeather(ChatListCardActionHeight + ChatListCardActionGap, bottom = true),
                    surface = surface)
                Box(Modifier.matchParentSize().chatListCardNavigationTint(surface))
            }
            ChatListCardStartAction(chrome.onStartChat, pageInteractive,
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = ChatListCardNavigationHeight + ChatListCardActionGap))
            ChatListCardNavigation(
                snapshot.activeList, onSearch, onSelectList, chrome.onOpenSettings, pageInteractive,
                modifier = Modifier.align(Alignment.BottomCenter),
                filterOwner = paneState,
                onApplyFilter = { updated ->
                    if (pageInteractive && paneState.filter != updated) {
                        paneState.filter = updated
                        listState.requestScrollToItem(0)
                    }
                },
            )
        }
        // Paint the return action and its shadow above the footer's feather.
        AnimatedVisibility(showScrollToTop,
            Modifier.align(if (collapsed) Alignment.BottomCenter else Alignment.BottomStart)
                .padding(start = if (collapsed) 0.dp else 10.dp,
                    bottom = if (collapsed) 10.dp else ChatListCardNavigationHeight + 10.dp),
            enter = fadeIn(), exit = fadeOut()) {
            FloatingScrollButton(up = true, modifier = Modifier.padding(8.dp),
                onClick = { scrollScope.launch { listState.animateScrollToItem(0) } },
                size = if (compact) 32.dp else 40.dp)
        }
        // Keep the thumb sharp and interactive above the glass, outside its sampled source.
        if (filteredChats.isNotEmpty() && listViewportHeight > 0) {
            WorkspaceScrollbar(listState, Modifier.align(Alignment.TopEnd)
                .height(with(density) { listViewportHeight.toDp() })
                .padding(start = 2.dp, end = 2.dp, top = headerInset + 8.dp,
                    bottom = if (collapsed) 8.dp else ChatListCardNavigationHeight + 8.dp))
        }
        }
    }
}

/** Freeze the outgoing folder's items and exact scroll owner while its body exits. */
private class ChatListBodyContent(
    val snapshot: ChatSnapshot,
    val state: ChatListPaneListState,
    val filteredChats: List<ChatItem>,
    val filterActive: Boolean,
) {
    override fun toString() = "ChatListBodyContent(redacted)"
}

private class RetainedChatListBody(var content: ChatListBodyContent)

@Composable
private fun ChatListBody(
    target: ChatListBodyContent,
    headerInset: Dp,
    collapsed: Boolean,
    features: ChatFeatureActions,
    interactive: Boolean,
    onSelect: (Long) -> Unit,
    onRetryLoad: () -> Unit,
    onViewportHeight: (Int) -> Unit,
) {
    val snapshot = target.snapshot
    val colors = MiuixTheme.colorScheme
    val menuOrder = remember(target.state, snapshot.token.generation, snapshot.activeList) { ChatListMenuOrder() }
    val chats by remember(menuOrder, target.filteredChats, snapshot.items) {
        derivedStateOf { menuOrder.display(target.filteredChats, snapshot.items) }
    }
    val nativeIds = remember(snapshot.items) { snapshot.items.mapTo(mutableSetOf()) { it.id } }
    val listState = target.state.listState
    var visibleViewport by remember { mutableStateOf<Rect?>(null) }
    val headerInsetPixels = with(LocalDensity.current) { headerInset.toPx() }
    val footerHeight = if (collapsed) 0.dp else ChatListCardNavigationHeight
    val bottomInset = if (collapsed) 0.dp else ChatListCardBottomInset
    val footerHeightPixels = with(LocalDensity.current) { footerHeight.toPx() }
    val visible by remember(listState, headerInsetPixels, footerHeightPixels) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val top = layout.viewportStartOffset + headerInsetPixels
            val bottom = layout.viewportEndOffset - footerHeightPixels
            layout.visibleItemsInfo.mapNotNull { item ->
                (item.key as? Long)?.takeIf { item.offset < bottom && item.offset + item.size > top }
            }.toSet()
        }
    }
    Column(Modifier.fillMaxSize().workspacePageInput(interactive)) {
        if (chats.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f).padding(top = headerInset, bottom = bottomInset)
                .padding(if (collapsed) 8.dp else 24.dp), contentAlignment = Alignment.Center) {
                Text(when {
                    collapsed -> if (snapshot.listLoading) "加载中" else "暂无"
                    snapshot.listLoading -> "正在加载聊天……"
                    snapshot.listError != null -> "聊天列表暂时无法加载"
                    target.filterActive -> "已加载的聊天中没有匹配项"
                    snapshot.listEnd -> "这个分类里还没有聊天"
                    else -> "等待聊天列表更新……"
                }, fontSize = if (collapsed) 11.sp else 14.sp, color = colors.onSurfaceVariantSummary)
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { onViewportHeight(it.height) }
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInWindow()
                    // The fixed header is drawn above this scrolling body. A lifted
                    // partially visible row keeps the same viewport clipping.
                    val listBottom = (bounds.bottom - footerHeightPixels).coerceAtLeast(bounds.top)
                    visibleViewport = Rect(bounds.left, (bounds.top + headerInsetPixels).coerceAtMost(listBottom),
                        bounds.right, listBottom)
                }) {
                val rowSidePadding = if (collapsed) 8.dp else 12.dp
                LazyColumn(Modifier.fillMaxSize().overScrollVertical(), state = listState,
                    contentPadding = PaddingValues(start = rowSidePadding, end = rowSidePadding, top = headerInset + 8.dp,
                        bottom = if (collapsed) 24.dp else bottomInset),
                    verticalArrangement = if (collapsed) Arrangement.spacedBy(5.dp) else Arrangement.Top) {
                    items(chats, key = { it.id }) { chat ->
                        val menuOwner = remember(menuOrder, snapshot.token, chat.id) { Any() }
                        var resumeAtTop by remember(menuOwner) { mutableStateOf(false) }
                        val sourceAvailable = chat.id in nativeIds
                        val row: @Composable () -> Unit = {
                            ChatListRow(chat, snapshot.selected?.id == chat.id, snapshot, features,
                                interactive && chat.id in visible, collapsed) {
                                if (interactive && sourceAvailable) onSelect(chat.id)
                            }
                        }
                        // Retain the source row and its graphics layer through exit;
                        // the anchor closes its native popup independently of this gate.
                        Box(Modifier.padding(bottom = if (collapsed) 0.dp else 12.dp)) {
                            ChatListActionsAnchor(chat, snapshot, features, interactive = interactive,
                                visibleViewport = visibleViewport, sourceAvailable = sourceAvailable, orderHoldKey = menuOrder,
                                onOrderHold = {
                                    resumeAtTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                                    menuOrder.hold(menuOwner, chats)
                                }, onOrderRelease = {
                                    if (menuOrder.isHeldBy(menuOwner)) {
                                        if (resumeAtTop) listState.requestScrollToItem(0, 0)
                                        menuOrder.release(menuOwner)
                                    }
                                }, content = row)
                        }
                    }
                    if (!collapsed) item(key = "chat-list-end") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
        snapshot.listError?.let {
            if (collapsed) {
                ChatButton("重试", Modifier.fillMaxWidth().padding(4.dp),
                    enabled = interactive && !snapshot.listLoading, onClick = { if (interactive) onRetryLoad() })
            } else {
                Row(Modifier.fillMaxWidth().padding(bottom = bottomInset).padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ChatErrorText(it) }
                    ChatButton("重试", enabled = interactive && !snapshot.listLoading,
                        onClick = { if (interactive) onRetryLoad() })
                }
            }
        }
    }
}

@Composable
internal fun ChatListTab(
    label: String,
    isSelected: Boolean,
    unreadCount: Int? = null,
    revealSelectedOnMount: Boolean = true,
    revealSelectedOnChange: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val compact = LocalDesktopChatLayout.current.compact
    val fontSize = if (compact) 12.sp else 14.sp
    val labelWidth = chatTabLabelWidth(label, fontSize)
    val bringIntoView = remember { BringIntoViewRequester() }
    var initialSelection by remember { mutableStateOf(true) }
    LaunchedEffect(isSelected) {
        val reveal = if (initialSelection) revealSelectedOnMount else revealSelectedOnChange
        if (isSelected && reveal) {
            bringIntoView.bringIntoView()
        }
        initialSelection = false
    }
    Box(Modifier.widthIn(min = if (compact) 50.dp else 70.dp, max = 128.dp).height(if (compact) 32.dp else 36.dp)
        .bringIntoViewRequester(bringIntoView)
        .chatListHeaderControlSurface(16.dp)
        .clickable(role = Role.Tab, onClick = onClick).semantics { selected = isSelected }
        .padding(horizontal = if (compact) 10.dp else 16.dp), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, fontSize = fontSize, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) colors.primary else colors.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = (if (unreadCount != null) Modifier.weight(1f, fill = false) else Modifier).width(labelWidth))
            unreadCount?.let { ChatBadge(it) }
        }
    }
}

/** Reserve both real font advances so selection changes never resize the header's labels. */
@Composable
internal fun chatTabLabelWidth(label: String, fontSize: TextUnit): Dp {
    val measurer = rememberTextMeasurer(cacheSize = 4)
    val style = MiuixTheme.textStyles.main.copy(fontSize = fontSize)
    val normal = measurer.measure(label, style = style.copy(fontWeight = FontWeight.Normal), softWrap = false, maxLines = 1)
    val selected = measurer.measure(label, style = style.copy(fontWeight = FontWeight.SemiBold), softWrap = false, maxLines = 1)
    return with(LocalDensity.current) { maxOf(normal.size.width, selected.size.width).toDp() }
}

/** Sample the list once for each control, with its downward shadow kept outside the glass. */
@Composable
internal fun Modifier.chatListHeaderControlSurface(
    cornerRadius: Dp,
    circular: Boolean = false,
): Modifier {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val shape = if (circular) CircleShape else rememberMiuixSquircleShape(cornerRadius)
    val context = LocalGraphicsContext.current
    val shadow = remember(dark) {
        Shadow(radius = 6.dp, color = Color.Black.copy(alpha = if (dark) 0.45f else 0.16f),
            offset = DpOffset(0.dp, 3.dp))
    }
    val painter = remember(context, shape, shadow) { context.shadowContext.createDropShadowPainter(shape, shadow) }
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = when (outline) {
            is Outline.Generic -> outline.path
            is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
            is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
        }
        onDrawBehind {
            clipPath(path, ClipOp.Difference) { with(painter) { draw(size) } }
        }
    }.chatGlassSurface(cornerRadius, shadow = false, circular = circular)
}

@Composable
private fun ChatListRow(
    chat: ChatItem, isSelected: Boolean, snapshot: ChatSnapshot, features: ChatFeatureActions,
    visible: Boolean, collapsed: Boolean, onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    if (collapsed) {
        val interactions = remember { MutableInteractionSource() }
        val focused by interactions.collectIsFocusedAsState()
        Box(Modifier.fillMaxWidth().height(64.dp)) {
            Box(Modifier.matchParentSize()
                .chatSquircleSurface(if (isSelected) colors.tertiaryContainer else Color.Transparent, 16.dp)
                .then(if (visible && focused) Modifier.squircleBorder(1.5.dp, colors.primary, 16.dp) else Modifier)
                .chatHandCursor(visible)
                .clickable(interactionSource = interactions, indication = LocalIndication.current,
                    enabled = visible, onClick = onClick)
                .semantics {
                    selected = isSelected
                    contentDescription = chat.title
                    if (chat.isMuted) stateDescription = "已静音"
                },
                contentAlignment = Alignment.Center) {
                ChatIdentityAvatar(chat, snapshot, features, size = 44.dp, visible = visible)
            }
            if (chat.hasChatListBadges) {
                // These badges are siblings of the clipped selection surface and stay inside the row.
                ChatRowAttentionBadges(chat, snapshot.activeList, collapsed = true,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 2.dp, bottom = 5.dp))
            }
        }
        return
    }
    ChatListCardRow(chat, isSelected, snapshot, features, visible, onClick)
}

@Composable
private fun ChatListCardRow(
    chat: ChatItem,
    isSelected: Boolean,
    snapshot: ChatSnapshot,
    features: ChatFeatureActions,
    visible: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val rowText = chatMessageTextStyle()
    val tags = remember(chat.chatLists, snapshot.folderTagsEnabled, snapshot.folders, snapshot.activeList) {
        chatFolderTags(chat, snapshot)
    }
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val scrollTitle = visible && (hovered || focused) &&
        LocalContextMenuBackdrop.current?.hasMountedMenus != true && windowActivityAllowsAnimation()
    val fill = when {
        isSelected -> colors.tertiaryContainer
        visible && hovered -> colors.secondaryContainer
        else -> Color.Transparent
    }
    Box(Modifier.fillMaxWidth().height(if (tags.isEmpty()) 68.dp else 85.dp)
        .chatSquircleSurface(fill, 14.dp)
        .then(if (visible && focused) Modifier.squircleBorder(1.5.dp, colors.primary, 14.dp) else Modifier)
        .chatHandCursor(visible)
        .clickable(interactionSource = interactions, indication = LocalIndication.current,
            enabled = visible, onClick = onClick)
        .semantics { selected = isSelected }) {
        ChatIdentityAvatar(chat, snapshot, features, size = 50.dp, visible = visible,
            modifier = Modifier.padding(start = 4.dp, top = 7.dp))
        Row(Modifier.fillMaxWidth().padding(start = 64.dp, end = 5.dp).offset(y = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val titleModifier = Modifier.weight(1f, fill = false)
                Text(chat.title.ifBlank { "未命名聊天" }, style = rowText.copy(fontWeight = FontWeight.Bold),
                    color = colors.onSurface,
                    modifier = if (scrollTitle) titleModifier.basicMarquee(iterations = Int.MAX_VALUE) else titleModifier,
                    maxLines = 1, softWrap = false,
                    overflow = if (scrollTitle) TextOverflow.Clip else TextOverflow.Ellipsis)
                if (chat.isMuted) {
                    Icon(MiuixIcons.Regular.VolumeOff, "已静音", Modifier.size(12.dp), tint = colors.onSurfaceVariantActions)
                }
            }
            ChatListCardDelivery(chat, chat.lastMessage)
            chat.lastMessage?.let {
                Text(chatListTime(it.date), style = rowText.copy(fontSize = 11.sp),
                    color = colors.onSurfaceVariantActions, maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 64.dp, end = 5.dp).offset(y = 27.dp).height(37.dp),
            verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(chat.lastMessage?.let { (if (it.outgoing) "你：" else "") + messagePreview(it) } ?: "暂无消息",
                style = rowText.copy(lineHeight = 17.sp), color = colors.onSurfaceVariantSummary,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            val badge = Modifier.align(Alignment.Bottom)
            if (chat.hasChatListBadges) {
                ChatRowAttentionBadges(chat, snapshot.activeList, collapsed = false, modifier = badge)
            } else if (snapshot.activeList in chat.pinnedLists) {
                Icon(MiuixIcons.Regular.Pin, "已置顶", badge.size(15.dp), tint = colors.onSurfaceVariantActions)
            }
        }
        if (tags.isNotEmpty()) ChatFolderTagStrip(tags,
            Modifier.fillMaxWidth().padding(start = 64.dp, end = 6.dp).offset(y = 64.dp), selected = isSelected)
    }
}

private val ChatItem.hasChatListBadges: Boolean
    get() = unreadMentionCount > 0 || unreadCount > 0 || markedUnread

@Composable
private fun ChatRowAttentionBadges(chat: ChatItem, list: ChatListRef, collapsed: Boolean, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        if (chat.unreadMentionCount > 0) {
            val archive = ChatListRef(-1)
            val archived = list == archive || (chat.chatLists?.contains(archive) ?: ((chat.positions[archive] ?: 0) > 0))
            val mentionFill = if (archived) WorkspaceUnreadBadgeContainer else colors.primary
            val fill = if (collapsed) Modifier.chatSquircleBackground(mentionFill, 9.dp) else Modifier
            Box(Modifier.size(18.dp).then(fill).clearAndSetSemantics {
                contentDescription = "${chat.unreadMentionCount} 条未读提及"
            }, contentAlignment = Alignment.Center) {
                Text("@", fontSize = if (collapsed) 12.sp else 15.sp, fontWeight = FontWeight.SemiBold,
                    lineHeight = 16.sp, maxLines = 1,
                    color = when {
                        collapsed && archived -> WorkspaceUnreadBadgeForeground
                        collapsed -> colors.onPrimary
                        archived -> colors.onSurfaceVariantActions
                        else -> colors.primary
                    })
            }
        }
        if (chat.unreadCount > 0 || chat.markedUnread) {
            UnreadBadge(chat.unreadCount.takeIf { it > 0 }, compact = true,
                containerColor = if (chat.isMuted) WorkspaceUnreadBadgeContainer else colors.primary,
                contentColor = if (chat.isMuted) WorkspaceUnreadBadgeForeground else colors.onPrimary)
        }
    }
}

@Composable
private fun ChatListCardDelivery(chat: ChatItem, message: ChatMessage?) {
    if (message?.outgoing != true) return
    val read = message.id > 0 && message.id <= chat.lastReadOutboxId
    val (glyph, label) = when (message.delivery) {
        MessageDelivery.PENDING -> "…" to "等待发送"
        MessageDelivery.FAILED -> "!" to "发送失败"
        MessageDelivery.SENT -> if (read) "✓✓" to "已读" else "✓" to "已发送"
    }
    val colors = MiuixTheme.colorScheme
    Text(glyph, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        color = when (message.delivery) {
            MessageDelivery.FAILED -> colors.error
            MessageDelivery.PENDING -> colors.onSurfaceVariantActions
            MessageDelivery.SENT -> if (read) colors.primary else colors.onSurfaceVariantActions
        }, modifier = Modifier.clearAndSetSemantics { contentDescription = label })
}
