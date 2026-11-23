package com.badnng.moe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.*
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ContactsCircle
import top.yukonga.miuix.kmp.icon.extended.FavoritesFill
import top.yukonga.miuix.kmp.icon.extended.FolderFill
import top.yukonga.miuix.kmp.icon.extended.Messages
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.icon.extended.VolumeUp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

private data class FolderNavigationEntry(val list: ChatListRef, val name: String, val iconName: String?)

@Composable
private fun folderNavigationEntries(snapshot: ChatSnapshot): List<FolderNavigationEntry> =
    remember(snapshot.folders, snapshot.mainListPosition) {
        snapshot.folders.map { FolderNavigationEntry(ChatListRef(it.id), it.name, it.iconName) }.toMutableList().apply {
            add(snapshot.mainListPosition.coerceIn(0, size), FolderNavigationEntry(ChatListRef(), "全部", null))
        }
    }

@Composable
internal fun ChatFolderRail(
    snapshot: ChatSnapshot, onSelect: (ChatListRef) -> Unit, modifier: Modifier = Modifier,
    features: ChatFeatureActions, accountMenuOpen: Boolean, onAccountBounds: (Rect) -> Unit, onAccount: () -> Unit,
    preferences: ChatFolderPreferences = ChatFolderPreferences(),
    hideAccountAvatar: Boolean = false,
    onManageFolders: (() -> Unit)? = null,
) {
    val entries = folderNavigationEntries(snapshot)
    val colors = MiuixTheme.colorScheme
    val compact = LocalDesktopChatLayout.current.compact
    val backdrop = LocalWorkspaceWallpaperBackdrop.current
    val state = rememberLazyListState()
    val selectedIndex = entries.indexOfFirst { it.list == snapshot.activeList }
    val position = animateFloatAsState(selectedIndex.coerceAtLeast(0).toFloat(),
        folmeSpring(damping = 1f, response = .28f, visibilityThreshold = .001f), label = "folder rail moving selection")
    val iconAndLabel = preferences.appearance == FolderTabAppearance.DEFAULT ||
        preferences.appearance == FolderTabAppearance.ICON_TEXT
    val itemHeight = if (iconAndLabel) 58.dp else 46.dp
    LaunchedEffect(selectedIndex, entries, preferences.appearance) {
        if (selectedIndex >= 0) {
            val viewport = state.layoutInfo
            val item = viewport.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
            if (item == null || item.offset < viewport.viewportStartOffset ||
                item.offset + item.size > viewport.viewportEndOffset) state.animateScrollToItem(selectedIndex)
        }
    }
    Column(modifier.width(72.dp).fillMaxHeight()
        .chatGlassSurface(cornerRadius = 18.dp, shadow = false, tintAlpha = .66f,
            backdrop = backdrop, fallbackSurface = colors.surface)
        .padding(start = 5.dp, top = if (compact) 12.dp else 16.dp, end = 5.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        AccountAvatarButton(snapshot, features, accountMenuOpen, onAccountBounds, onAccount,
            hideContent = hideAccountAvatar)
        Spacer(Modifier.height(if (compact) 14.dp else 20.dp))
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            if (selectedIndex >= 0) {
                Box(Modifier.align(Alignment.TopCenter).offset {
                    val first = state.layoutInfo.visibleItemsInfo.firstOrNull()
                    val y = if (first == null) -itemHeight.roundToPx() else
                        first.offset + ((position.value - first.index) * itemHeight.roundToPx()).roundToInt() + 4.dp.roundToPx()
                    IntOffset(0, y)
                }.size(width = 45.dp, height = 34.dp)
                    .chatSquircleBackground(colors.primary.copy(alpha = .10f), 14.dp))
            }
            LazyColumn(Modifier.fillMaxSize().overScrollVertical(), state = state) {
                itemsIndexed(entries, key = { _, entry -> entry.list.folderId }) { _, entry ->
                    FolderRailItem(entry, entry.list == snapshot.activeList,
                        deviceFolderUnread(snapshot, entry.list)?.takeIf { it > 0 }, preferences.appearance,
                        Modifier.height(itemHeight)) { onSelect(entry.list) }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
        onManageFolders?.let { manage ->
            IconButton(onClick = manage, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                backgroundColor = colors.secondaryContainer, minWidth = 35.dp, minHeight = 35.dp) {
                Icon(MiuixIcons.Regular.Tune, "管理文件夹", Modifier.size(22.dp), tint = colors.onSurface)
            }
        }
    }
}

@Composable
private fun FolderRailItem(
    entry: FolderNavigationEntry, isSelected: Boolean, unread: Int?, appearance: FolderTabAppearance,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val showIcon = appearance != FolderTabAppearance.TEXT_ONLY
    val showLabel = appearance != FolderTabAppearance.ICON_ONLY
    Column(modifier.fillMaxWidth().padding(bottom = 3.dp)
        .chatSquircleSurface(Color.Transparent, 14.dp).clickable(role = Role.Tab, onClick = onClick)
        .pointerHoverIcon(PointerIcon.Hand)
        .semantics { selected = isSelected; contentDescription = entry.name }
        .padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(34.dp),
            contentAlignment = Alignment.Center) {
            if (showIcon) FolderNavigationIcon(entry, isSelected, Modifier.size(26.dp))
            else FolderNavigationLabel(entry.name, isSelected, Modifier.padding(end = if (unread == null) 0.dp else 18.dp))
            if (unread != null) UnreadBadge(unread, Modifier.align(Alignment.TopEnd).padding(end = 1.dp), compact = true)
        }
        if (showIcon && showLabel) FolderNavigationLabel(entry.name, isSelected)
    }
}

@Composable
private fun FolderNavigationLabel(name: String, isSelected: Boolean, modifier: Modifier = Modifier) {
    Text(name, fontSize = 11.sp, lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        modifier = modifier.padding(horizontal = 2.dp))
}

@Composable
private fun FolderNavigationIcon(entry: FolderNavigationEntry, selected: Boolean, modifier: Modifier) {
    Icon(when {
        entry.list.folderId == 0 || entry.iconName == "Chats" -> MiuixIcons.Regular.Messages
        entry.iconName == "Groups" || entry.iconName == "Private" || entry.iconName == "Contacts" ->
            MiuixIcons.Regular.ContactsCircle
        entry.iconName == "Channels" -> MiuixIcons.Regular.VolumeUp
        entry.iconName == "Favorite" || entry.iconName == "Star" -> MiuixIcons.Regular.FavoritesFill
        else -> MiuixIcons.Regular.FolderFill
    }, null, modifier, tint = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface)
}

@Composable
internal fun ChatFolderTopTabs(
    snapshot: ChatSnapshot, onSelect: (ChatListRef) -> Unit,
    preferences: ChatFolderPreferences = ChatFolderPreferences(), modifier: Modifier = Modifier,
    state: ChatFolderTopTabsState = remember { ChatFolderTopTabsState() },
    onReselect: () -> Unit = {},
) {
    val entries = folderNavigationEntries(snapshot)
    val colors = MiuixTheme.colorScheme
    val listState = state.listState
    val selectedIndex = entries.indexOfFirst { it.list == snapshot.activeList }
    val position = animateFloatAsState(selectedIndex.coerceAtLeast(0).toFloat(),
        folmeSpring(damping = 1f, response = .28f, visibilityThreshold = .001f), label = "folder top moving selection")
    val density = LocalDensity.current
    val measured = remember(entries, preferences.appearance, listState, density) { mutableMapOf<Int, Float>() }
    val visible = remember(listState) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.map { FolderItemMeasure(it.index, it.offset.toFloat(), it.size.toFloat()) }
        }
    }
    LaunchedEffect(state, selectedIndex, entries, preferences.appearance) {
        if (state.claimSelectionReveal(snapshot, preferences.appearance) && selectedIndex >= 0) {
            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
            // Clicking a visible (even partially visible) label changes its feedback,
            // without shifting the persistent header strip underneath the pointer.
            if (item == null) listState.animateScrollToItem(selectedIndex)
        }
    }
    // The scroll viewport includes real vertical room for each glass tab's exterior shadow.
    Box(modifier.height(52.dp).verticalWheelToHorizontal(listState).clipToBounds()) {
        LazyRow(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = 6.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(entries, key = { _, entry -> entry.list.folderId }) { _, entry ->
                val selected = entry.list == snapshot.activeList
                Row(Modifier.height(36.dp).widthIn(min = 44.dp, max = 180.dp)
                    .chatListHeaderControlSurface(16.dp).clickable(role = Role.Tab) {
                        if (selected) onReselect() else onSelect(entry.list)
                    }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .semantics { this.selected = selected; contentDescription = entry.name }
                    .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (preferences.appearance == FolderTabAppearance.ICON_ONLY || preferences.appearance == FolderTabAppearance.ICON_TEXT)
                        FolderNavigationIcon(entry, selected, Modifier.size(20.dp))
                    if (preferences.appearance != FolderTabAppearance.ICON_ONLY) {
                        val labelWidth = chatTabLabelWidth(entry.name, 13.sp)
                        Text(entry.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) colors.primary else colors.onSurfaceVariantSummary,
                            modifier = Modifier.weight(1f, fill = false).width(labelWidth))
                    }
                    deviceFolderUnread(snapshot, entry.list)?.takeIf { it > 0 }?.let { ChatBadge(it) }
                }
            }
        }
        // Keep the small selection mark legible above the tabs' hover/press indication.
        // This overlay has no input handler; the actual tab remains the click target.
        if (selectedIndex >= 0) Box(Modifier.layout { measurable, _ ->
            val items = visible.value
            items.forEach { measured[it.index] = it.size }
            val bounds = folderIndicatorBounds(position.value, entries.size, items, measured, 80.dp.toPx(), 6.dp.toPx())
            val width = bounds?.let { (it.size - 24.dp.toPx()).roundToInt().coerceAtLeast(14.dp.roundToPx()) } ?: 0
            val mark = measurable.measure(Constraints.fixed(width, 2.dp.roundToPx()))
            layout(0, 0) {
                if (bounds != null) mark.placeRelative((bounds.offset + 12.dp.toPx()).roundToInt(), 40.dp.roundToPx())
            }
        }.chatSquircleBackground(colors.primary, 1.dp))
    }
}

/** The workspace retains this alongside its list position while the pane is absent. */
@Stable
internal class ChatFolderTopTabsState {
    val listState = LazyListState()
    private var revealTarget: FolderTopTabsRevealTarget? = null

    internal fun claimSelectionReveal(snapshot: ChatSnapshot, appearance: FolderTabAppearance): Boolean {
        val target = FolderTopTabsRevealTarget(snapshot.activeList, snapshot.folders, snapshot.mainListPosition, appearance)
        if (revealTarget == target) return false
        // Claim before animation so a user-cancelled reveal is not retried after remount.
        revealTarget = target
        return true
    }
}

private data class FolderTopTabsRevealTarget(
    val list: ChatListRef,
    val folders: List<ChatFolderInfo>,
    val mainListPosition: Int,
    val appearance: FolderTabAppearance,
)

internal data class FolderItemMeasure(val index: Int, val offset: Float, val size: Float)
internal data class FolderIndicatorBounds(val offset: Float, val size: Float)

/** Fractional indices follow the actual measured path; offsets stay relative to the scrolling viewport. */
internal fun folderIndicatorBounds(
    position: Float, count: Int, visible: List<FolderItemMeasure>, measured: Map<Int, Float>, fallbackSize: Float,
    spacing: Float = 0f,
): FolderIndicatorBounds? {
    if (count == 0 || visible.isEmpty()) return null
    val clamped = position.coerceIn(0f, (count - 1).toFloat())
    fun size(index: Int) = visible.firstOrNull { it.index == index }?.size ?: measured[index] ?: fallbackSize
    fun offset(index: Int): Float {
        visible.firstOrNull { it.index == index }?.let { return it.offset }
        val anchor = visible.minBy { abs(it.index - index) }
        return if (index > anchor.index) anchor.offset + (anchor.index until index).sumOf { (size(it) + spacing).toDouble() }.toFloat()
        else anchor.offset - (index until anchor.index).sumOf { (size(it) + spacing).toDouble() }.toFloat()
    }
    val low = floor(clamped).toInt()
    val high = (low + 1).coerceAtMost(count - 1)
    val fraction = clamped - low
    return FolderIndicatorBounds(offset(low) + (offset(high) - offset(low)) * fraction,
        size(low) + (size(high) - size(low)) * fraction)
}
