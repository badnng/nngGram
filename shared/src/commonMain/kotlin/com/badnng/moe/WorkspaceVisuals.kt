package com.badnng.moe

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal val WorkspaceUnreadBadgeContainer = Color(0xFF666C74)
internal val WorkspaceUnreadBadgeForeground = Color.White
internal val WorkspaceIdentityAvatarColors = listOf(
    Color(0xFF3482FF),
    Color(0xFF8D79BF),
    Color(0xFF61A7B4),
    Color(0xFFD6A36D),
    Color(0xFF7BA78C),
    Color(0xFFBA8E97),
    Color(0xFF87A4C6),
)

internal fun Modifier.chatHandCursor(enabled: Boolean = true): Modifier =
    if (enabled) pointerHoverIcon(PointerIcon.Hand) else this

/** Clickable shares Miuix's current indication for press, hover and focus. */
internal fun Modifier.chatMenuClickable(onClick: () -> Unit, enabled: Boolean = true, role: Role? = null): Modifier =
    chatHandCursor(enabled).clickable(enabled = enabled, role = role, onClick = onClick)

@Composable
internal fun Modifier.chatMenuSurface(enabled: Boolean, color: Color = Color.Transparent): Modifier = when {
    enabled -> chatSquircleSurface(color, 15.dp)
    color != Color.Transparent -> chatSquircleBackground(color, 15.dp)
    else -> this
}
