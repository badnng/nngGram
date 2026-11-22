package com.badnng.moe

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.ChatListRef
import com.badnng.moe.chat.ChatListFilter
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.icon.extended.Folder
import top.yukonga.miuix.kmp.icon.extended.Filter
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Lock
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Sidebar
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class ChatListCardChrome(
    val onStartChat: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onToggleCollapsed: (() -> Unit)? = null,
    val showInlineFolders: Boolean = false,
)

internal val ChatListCardNavigationHeight = 54.dp
internal val ChatListCardActionHeight = 42.dp
internal val ChatListCardActionGap = 10.dp
internal val ChatListCardBottomInset = ChatListCardNavigationHeight + ChatListCardActionHeight + ChatListCardActionGap

/** Tint the sampled list under navigation while leaving the floating action above the feather. */
internal fun Modifier.chatListCardNavigationTint(surface: Color): Modifier = drawWithCache {
    val feather = ChatListCardActionGap.toPx()
    val height = size.height + feather
    val tint = Brush.verticalGradient(
        0f to surface.copy(alpha = 0f),
        feather / height to surface.copy(alpha = 0.88f),
        1f to surface.copy(alpha = 0.96f),
        startY = -feather,
        endY = size.height,
    )
    onDrawBehind {
        drawRect(tint, topLeft = Offset(0f, -feather), size = Size(size.width, height))
    }
}

@Composable
internal fun ChatListCardHeader(
    title: String,
    chrome: ChatListCardChrome,
    account: (@Composable () -> Unit)?,
    onSearch: () -> Unit,
    onLockNow: (() -> Unit)?,
    onManageFolders: () -> Unit,
    enabled: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    Layout(content = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            account?.invoke()
            val toggle = chrome.onToggleCollapsed
            if (toggle != null) {
                WorkspaceActionIcon(MiuixIcons.Regular.Sidebar, "收起聊天栏", toggle, enabled = enabled)
            } else if (chrome.showInlineFolders) {
                WorkspaceActionIcon(MiuixIcons.Regular.Tune, "管理文件夹", onManageFolders, enabled = enabled)
            }
        }
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onLockNow != null) WorkspaceActionIcon(MiuixIcons.Regular.Lock, "锁定应用", onLockNow, enabled = enabled)
            IconButton(chrome.onStartChat, Modifier.size(35.dp).clip(CircleShape).chatHandCursor(enabled), enabled = enabled,
                minWidth = 35.dp, minHeight = 35.dp, cornerRadius = 17.5.dp, backgroundColor = colors.secondaryContainer) {
                Icon(MiuixIcons.Regular.Edit, "开始聊天", Modifier.size(20.dp), tint = colors.primary)
            }
        }
    }, modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 12.dp)) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val contentConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val start = measurables[0].measure(contentConstraints)
        val end = measurables[2].measure(contentConstraints)
        // Both edges reserve the larger action group so the title has an independent center.
        val inset = maxOf(start.width, end.width) + 6.dp.roundToPx()
        val titleWidth = (width - inset * 2).coerceAtLeast(0)
        val heading = measurables[1].measure(contentConstraints.copy(maxWidth = titleWidth))
        layout(width, height) {
            start.placeRelative(0, (height - start.height) / 2)
            heading.placeRelative((width - heading.width) / 2, (height - heading.height) / 2)
            end.placeRelative(width - end.width, (height - end.height) / 2)
        }
    }
    WorkspaceSearchCapsule(onSearch, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp), enabled = enabled)
    WorkspaceDivider()
}

@Composable
internal fun ChatListCardStartAction(onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val primary = MiuixTheme.colorScheme.primary
    val shape = rememberMiuixSquircleShape(22.dp)
    val shadow = remember(primary) {
        Shadow(7.dp, color = primary.copy(alpha = 0.28f), offset = DpOffset(0.dp, 4.dp))
    }
    Button(onClick, modifier.dropShadow(shape, shadow).chatHandCursor(enabled), enabled = enabled,
        minWidth = 140.dp, minHeight = ChatListCardActionHeight, cornerRadius = 22.dp,
        insideMargin = PaddingValues(horizontal = 22.dp, vertical = 8.dp), colors = ButtonDefaults.buttonColorsPrimary()) {
        Text("打开聊天", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun ChatListCardNavigation(
    list: ChatListRef,
    onSearch: () -> Unit,
    onSelectList: (ChatListRef) -> Unit,
    onOpenSettings: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    filterOwner: ChatListPaneListState,
    onApplyFilter: (ChatListFilterSelection) -> Unit,
) {
    val filter = filterOwner.filter
    var filterOpen by remember(filterOwner) { mutableStateOf(false) }
    var draftMode by remember(filterOwner) { mutableStateOf(ChatListFilter.ALL) }
    var draftTitle by remember(filterOwner) { mutableStateOf(TextFieldValue()) }
    LaunchedEffect(enabled) { if (!enabled) filterOpen = false }
    val showFilter = filterOpen && enabled && list.folderId == 0
    val filterStatus = when {
        list.folderId != 0 -> null
        filter.mode == ChatListFilter.UNREAD && filter.query.isNotBlank() -> "按标题和未读筛选"
        filter.mode == ChatListFilter.UNREAD -> "仅未读"
        filter.query.isNotBlank() -> "按标题筛选"
        else -> null
    }
    Column(modifier.fillMaxWidth().height(ChatListCardNavigationHeight)) {
        WorkspaceDivider()
        Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp)) {
            ChatListNavigationItem(MiuixIcons.Regular.Search, "搜索", enabled, onClick = onSearch)
            ChatListNavigationItem(MiuixIcons.Regular.Folder, "归档", enabled, selected = list.folderId == -1) {
                if (list.folderId != -1) onSelectList(ChatListRef(-1))
            }
            ChatListNavigationItem(
                if (filterStatus != null) MiuixIcons.Regular.Filter else MiuixIcons.Regular.Home,
                "聊天",
                enabled,
                selected = list.folderId != -1,
                clickLabel = if (list.folderId == 0) "筛选当前聊天列表" else "返回所有聊天",
                status = filterStatus,
                popup = {
                    ChatShortcutPopup(showFilter, onDismissRequest = { filterOpen = false },
                        width = 250.dp, verticalMargin = 8.dp, paneTitle = "筛选当前聊天列表") {
                        ChatListFilterControls(
                            draftMode, { draftMode = it }, draftTitle, { draftTitle = it },
                            onClear = {
                                onApplyFilter(ChatListFilterSelection())
                                filterOpen = false
                            },
                            onCancel = { filterOpen = false },
                            onApply = {
                                onApplyFilter(ChatListFilterSelection(draftMode, draftTitle.text.trim()))
                                filterOpen = false
                            },
                        )
                    }
                },
            ) {
                if (list.folderId != 0) {
                    onSelectList(ChatListRef())
                } else {
                    draftMode = filter.mode
                    draftTitle = TextFieldValue(filter.query)
                    filterOpen = true
                }
            }
            ChatListNavigationItem(MiuixIcons.Regular.Settings, "设置", enabled, onClick = onOpenSettings)
        }
    }
}

@Composable
private fun RowScope.ChatListNavigationItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    selected: Boolean = false,
    clickLabel: String? = null,
    status: String? = null,
    popup: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val tint = if (selected) lerp(colors.primary, colors.onSurface, 0.28f)
        else lerp(colors.surfaceContainer, colors.onSurface, 0.82f)
    Column(Modifier.weight(1f).fillMaxHeight()
        .chatSquircleSurface(if (hovered && enabled) colors.secondaryContainer else Color.Transparent, 13.dp)
        .chatHandCursor(enabled)
        .clickable(interactionSource = interactions, indication = LocalIndication.current,
            enabled = enabled, role = Role.Tab, onClickLabel = clickLabel, onClick = onClick)
        .semantics {
            this.selected = selected
            if (status != null) stateDescription = status
        },
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        popup?.invoke()
    }
}

@Composable
private fun ChatListFilterControls(
    mode: ChatListFilter,
    onMode: (ChatListFilter) -> Unit,
    query: TextFieldValue,
    onQuery: (TextFieldValue) -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("当前聊天列表筛选", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        TextField(query, onQuery, Modifier.fillMaxWidth().semantics { contentDescription = "筛选聊天标题" },
            label = "聊天标题", useLabelAsPlaceholder = true, singleLine = true, insideMargin = DpSize(10.dp, 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChatButton("全部", Modifier.weight(1f).semantics { selected = mode == ChatListFilter.ALL },
                primary = mode == ChatListFilter.ALL, onClick = { onMode(ChatListFilter.ALL) })
            ChatButton("未读", Modifier.weight(1f).semantics { selected = mode == ChatListFilter.UNREAD },
                primary = mode == ChatListFilter.UNREAD, onClick = { onMode(ChatListFilter.UNREAD) })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChatButton("清除", Modifier.weight(1f), onClick = onClear)
            ChatButton("取消", Modifier.weight(1f), onClick = onCancel)
            ChatButton("应用", Modifier.weight(1f), primary = true, onClick = onApply)
        }
    }
}
