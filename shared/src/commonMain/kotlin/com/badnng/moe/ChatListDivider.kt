package com.badnng.moe

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal expect fun chatListResizePointerIcon(): PointerIcon

@Composable
internal fun ChatListDivider(width: () -> Dp, maximum: () -> Dp, onDelta: (Dp) -> Unit, onSetWidth: (Dp) -> Unit) {
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val hovered = interaction.collectIsHoveredAsState()
    val dragged = interaction.collectIsDraggedAsState()
    val focused = interaction.collectIsFocusedAsState()
    val accent = MiuixTheme.colorScheme.primary
    Spacer(Modifier.width(WorkspaceColumnGap).fillMaxHeight().drawBehind {
        if (hovered.value || dragged.value || focused.value) {
            val lineWidth = 2.dp.toPx()
            drawRect(accent.copy(alpha = 0.65f),
                topLeft = Offset((size.width - lineWidth) / 2, 0f), size = Size(lineWidth, size.height))
        }
    }
        .pointerHoverIcon(chatListResizePointerIcon())
        .hoverable(interaction)
        .draggable(rememberDraggableState { onDelta(with(density) { it.toDp() }) }, Orientation.Horizontal,
            interactionSource = interaction, startDragImmediately = true)
        .semantics {
            contentDescription = "调整聊天列表宽度"
            progressBarRangeInfo = ProgressBarRangeInfo(width().value, MinimumChatListWidth.value..maximum().value)
            setProgress { value ->
                if (!value.isFinite()) false else {
                    onSetWidth(value.dp)
                    true
                }
            }
        }
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                Key.DirectionLeft -> { onDelta((-16).dp); true }
                Key.DirectionRight -> { onDelta(16.dp); true }
                Key.MoveHome -> { onSetWidth(MinimumChatListWidth); true }
                Key.MoveEnd -> { onSetWidth(maximum()); true }
                else -> false
            }
        }.focusable(interactionSource = interaction))
}
