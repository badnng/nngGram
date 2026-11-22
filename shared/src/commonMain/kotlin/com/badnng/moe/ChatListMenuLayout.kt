package com.badnng.moe

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import kotlin.math.roundToInt

internal class ChatListOverlayPosition : PopupPositionProvider {
    // Compose calls the provider during placement. A move can leave the overlay size unchanged.
    var origin by mutableStateOf(IntOffset.Zero)

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset = origin
}

internal data class ChatListMenuPlacement(val offset: IntOffset, val above: Boolean)

/** The work area and the source anchor are both in owner-window coordinates. */
internal fun anchoredChatListMenuPlacement(anchor: IntRect, workArea: IntRect, menu: IntSize,
    shadow: Int, gap: Int, layoutDirection: LayoutDirection = LayoutDirection.Ltr): ChatListMenuPlacement {
    val bodyHeight = (menu.height - 2 * shadow).coerceAtLeast(0)
    val below = (workArea.bottom - anchor.bottom - gap - shadow).coerceAtLeast(0)
    val above = (anchor.top - workArea.top - gap - shadow).coerceAtLeast(0)
    val opensAbove = bodyHeight > below && above > below
    val x = if (layoutDirection == LayoutDirection.Rtl) anchor.right - menu.width + shadow else anchor.left - shadow
    val y = if (opensAbove) anchor.top - gap - bodyHeight - shadow else anchor.bottom + gap - shadow
    return ChatListMenuPlacement(IntOffset(
        x.coerceIn(workArea.left, (workArea.right - menu.width).coerceAtLeast(workArea.left)),
        y.coerceIn(workArea.top, (workArea.bottom - menu.height).coerceAtLeast(workArea.top))), opensAbove)
}

/** One fixed source layer and an independently measured menu share the native overlay window. */
@Composable
internal fun ChatListAnchoredMenuLayout(
    source: ChatListMenuPreview,
    viewport: IntSize,
    workArea: IntRect?,
    position: ChatListOverlayPosition,
    shadow: Int,
    gap: Int,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onDirection: (Boolean) -> Unit,
    menuContent: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val visible = source.visibleBounds
    val left = visible.left.roundToInt()
    val top = visible.top.roundToInt()
    val width = visible.width.roundToInt().coerceAtLeast(0)
    val height = visible.height.roundToInt().coerceAtLeast(0)
    val sizeModifier = if (workArea != null) Modifier else Modifier.requiredSize(
        with(density) { viewport.width.toDp() }, with(density) { viewport.height.toDp() })
    Layout(modifier = sizeModifier.pointerInput(expanded) { detectTapGestures { if (expanded) onDismiss() } },
        content = {
            Box { menuContent() }
            Box(Modifier.clipToBounds().drawWithContent {
                translate(source.bounds.left - left, source.bounds.top - top) { drawLayer(source.layer) }
            }.pointerInput(Unit) { detectTapGestures {} }
                .then(if (expanded) Modifier.semantics { contentDescription = "会话卡片" }
                    else Modifier.clearAndSetSemantics {}))
        }) { measurables, constraints ->
        val menu = measurables[0].measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight))
        val card = measurables[1].measure(Constraints.fixed(width, height))
        val placement = anchoredChatListMenuPlacement(IntRect(left, top, left + width, top + height),
            workArea ?: IntRect(IntOffset.Zero, viewport), IntSize(menu.width, menu.height), shadow, gap, layoutDirection)
        onDirection(placement.above)
        val origin = if (workArea == null) IntOffset.Zero else
            IntOffset(minOf(left, placement.offset.x), minOf(top, placement.offset.y))
        val overlaySize = if (workArea == null) viewport else IntSize(
            maxOf(left + width, placement.offset.x + menu.width) - origin.x,
            maxOf(top + height, placement.offset.y + menu.height) - origin.y,
        )
        position.origin = origin
        layout(overlaySize.width, overlaySize.height) {
            menu.place(placement.offset - origin)
            // The layer never scales or fades with the menu; its original composition remains mounted.
            card.place(left - origin.x, top - origin.y)
        }
    }
}
