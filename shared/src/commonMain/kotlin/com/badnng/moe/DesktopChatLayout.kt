package com.badnng.moe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val WorkspaceColumnGap = 8.dp
internal val WorkspaceRailWidth = 72.dp
val LocalDesktopCaptionHeightPx = staticCompositionLocalOf { 0 }

@Composable
internal fun desktopCaptionInset(): Dp = with(LocalDensity.current) { LocalDesktopCaptionHeightPx.current.toDp() }

@Immutable
internal data class DesktopChatLayout(
    val railWidth: Dp = WorkspaceRailWidth,
    val listWidth: Dp = 340.dp,
    val compact: Boolean = false,
    val threeColumns: Boolean = true,
    val showRail: Boolean = true,
)

internal val LocalDesktopChatLayout = staticCompositionLocalOf { DesktopChatLayout() }

/** Side-by-side navigation fits only when the expanded list and conversation have room to work. */
internal fun desktopChatLayout(width: Dp, height: Dp): DesktopChatLayout = DesktopChatLayout(
    compact = width < 1320.dp || height < 760.dp,
    threeColumns = width >= WorkspaceRailWidth + MinimumExpandedChatListWidth +
        MinimumWorkspaceConversationWidth + WorkspaceColumnGap * 4,
    showRail = width >= WorkspaceRailWidth + MinimumExpandedChatListWidth + WorkspaceColumnGap * 3,
)

/** The information column is measured first so its animated width is available to the other columns. */
@Composable
internal fun WorkspaceColumns(
    modifier: Modifier,
    railWidth: Dp,
    listWidth: (Dp) -> Dp,
    list: @Composable () -> Unit,
    divider: @Composable () -> Unit,
    conversation: @Composable () -> Unit,
    information: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            list()
            divider()
            conversation()
            information()
        },
    ) { (listContent, dividerContent, conversationContent, informationContent), constraints ->
        val height = constraints.maxHeight
        val width = constraints.maxWidth
        val gap = WorkspaceColumnGap.roundToPx()
        val rail = railWidth.roundToPx()
        val railAndGap = if (rail > 0) rail + gap else 0
        val informationPane = informationContent.measure(Constraints(maxWidth = width, minHeight = height, maxHeight = height))
        val informationGap = if (informationPane.width > 0) gap else 0
        val mainWidth = (width - informationPane.width - informationGap - gap).coerceAtLeast(0)
        val leadingWidth = (listWidth(informationPane.width.toDp()).roundToPx() + railAndGap).coerceIn(0, mainWidth)
        val leading = listContent.measure(Constraints.fixed(leadingWidth, height))
        val resize = dividerContent.measure(Constraints.fixed(gap, height))
        val main = conversationContent.measure(Constraints.fixed(mainWidth - leadingWidth, height))
        layout(width, height) {
            leading.placeRelative(0, 0)
            resize.placeRelative(leading.width, 0)
            main.placeRelative(leading.width + resize.width, 0)
            informationPane.placeRelative(width - informationPane.width, 0)
        }
    }
}
