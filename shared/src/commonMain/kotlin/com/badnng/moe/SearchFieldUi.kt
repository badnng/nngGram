package com.badnng.moe

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal expect val desktopUsesCommandShortcuts: Boolean

internal fun isWorkspaceSearchShortcut(event: KeyEvent): Boolean = event.key == Key.K && event.hasSearchShortcutModifiers()

internal fun isConversationSearchShortcut(event: KeyEvent): Boolean = event.key == Key.F && event.hasSearchShortcutModifiers()

private fun KeyEvent.hasSearchShortcutModifiers(): Boolean = !isAltPressed && !isShiftPressed &&
    if (desktopUsesCommandShortcuts) isMetaPressed && !isCtrlPressed else isCtrlPressed && !isMetaPressed

/** The actual editor and native results belong to the search page mounted by this control. */
@Composable
internal fun WorkspaceSearchCapsule(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = MiuixTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val tint = if (hovered && enabled) colors.secondaryContainer
        else colors.onSurface.copy(alpha = 0.055f).compositeOver(colors.surfaceContainer)
    Row(modifier.fillMaxWidth().height(36.dp)
        .chatSquircleSurface(tint, 18.dp)
        .chatHandCursor(enabled)
        .clickable(interactionSource = interactions, indication = LocalIndication.current,
            enabled = enabled, role = Role.Button, onClickLabel = "搜索聊天", onClick = onClick)
        .semantics { contentDescription = "搜索当前聊天列表" }
        .padding(horizontal = 14.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        Icon(MiuixIcons.Regular.Search, null, Modifier.size(16.dp), tint = colors.onSurfaceVariantSummary)
        Spacer(Modifier.width(8.dp))
        Text("搜索（${if (desktopUsesCommandShortcuts) "⌘K" else "Ctrl+K"}）",
            fontSize = 12.sp, color = colors.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** TextField does not add trailing padding when a trailing icon is supplied. */
@Composable
internal fun SearchFieldClearButton(label: String, onClick: () -> Unit) {
    Box(Modifier.padding(end = 6.dp, top = 6.dp, bottom = 6.dp)) {
        IconButton(onClick, Modifier.size(30.dp).clip(CircleShape), minWidth = 30.dp, minHeight = 30.dp,
            cornerRadius = 15.dp, backgroundColor = Color.Transparent) {
            Icon(MiuixIcons.Regular.Close, label, Modifier.size(18.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}
