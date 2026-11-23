package com.badnng.moe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal data class SettingsListRow(
    val key: String,
    val interactive: Boolean = true,
    val card: Boolean = true,
    val animatePlacement: Boolean = false,
    val content: @Composable () -> Unit,
)

internal fun settingsListRow(
    key: String,
    label: String,
    value: String? = null,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) = SettingsListRow(key, enabled && onClick != null) { SettingsRow(label, value, summary, enabled, onClick) }

internal fun settingsListAction(key: String, label: String, enabled: Boolean = true, onClick: () -> Unit) =
    SettingsListRow(key, enabled) { SettingsAction(label, enabled, onClick = onClick) }

internal fun settingsListToggle(key: String, label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    SettingsListRow(key, enabled) { SettingsToggle(label, checked, enabled, onChange) }

internal val LocalSettingsCardSegment = staticCompositionLocalOf { false }

@Composable
internal fun SettingsCardSegment(
    first: Boolean,
    last: Boolean,
    interactive: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val color = MiuixTheme.colorScheme.surfaceContainer
    val top = if (first) 16.dp else 0.dp
    val bottom = if (last) 16.dp else 0.dp
    val surface = when {
        !first && !last -> modifier.background(color)
        interactive -> modifier.squircleSurface(color, top, top, bottom, bottom)
        else -> modifier.squircleBackground(color, top, top, bottom, bottom)
    }
    Column(surface.fillMaxWidth()) {
        CompositionLocalProvider(LocalSettingsCardSegment provides true, content = content)
    }
}

private fun settingsGroupRows(groupKey: String, title: String, rows: List<SettingsListRow>, modifier: Modifier) = buildList {
    if (rows.isEmpty()) return@buildList
    if (title.isNotBlank()) add(SettingsListRow("$groupKey:heading", false) {
        Text(title, modifier.padding(start = 14.dp, end = 14.dp, top = 5.dp, bottom = 8.dp).semantics { heading() },
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.primary)
    })
    rows.forEachIndexed { index, row ->
        val lastInGroup = index == rows.lastIndex
        val first = rows.getOrNull(index - 1)?.card != true
        val last = rows.getOrNull(index + 1)?.card != true
        add(row.copy(key = "$groupKey:${row.key}", content = {
            val padded = modifier.padding(bottom = if (lastInGroup) 12.dp else 0.dp)
            if (row.card) {
                SettingsCardSegment(first, last, row.interactive, padded) {
                    Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp,
                        top = if (first) 5.dp else 0.dp, bottom = if (last) 5.dp else 0.dp)) {
                        row.content()
                    }
                }
            } else {
                Column(padded.fillMaxWidth().padding(vertical = 6.dp)) { row.content() }
            }
        }))
    }
}

internal fun LazyListScope.settingsGroupItems(key: String, title: String, rows: List<SettingsListRow>, modifier: Modifier = Modifier) {
    settingsGroupRows(key, title, rows, modifier).forEach { row -> item(row.key) { row.content() } }
}

internal class SettingsRows {
    val entries = mutableListOf<SettingsListRow>()
    val overlays = mutableListOf<SettingsListRow>()
    var placementSuppressed = false
        private set

    fun item(key: String, bottom: Dp = 12.dp, animatePlacement: Boolean = false, content: @Composable () -> Unit) {
        entries += SettingsListRow(key, animatePlacement = animatePlacement) {
            Column(Modifier.fillMaxWidth().padding(bottom = bottom)) { content() }
        }
    }

    fun group(key: String, title: String, rows: List<SettingsListRow>) {
        entries += settingsGroupRows(key, title, rows, Modifier)
    }

    fun overlay(key: String, content: @Composable () -> Unit) {
        overlays += SettingsListRow(key, content = content)
    }

    fun suppressPlacementWhile(moving: Boolean) {
        placementSuppressed = placementSuppressed || moving
    }
}

internal class SettingsListViewport(
    val state: LazyListState,
    val searchLocation: SettingsSearchState.Location?,
    val prefix: SettingsRows.() -> Unit,
) {
    constructor(state: LazyListState, prefix: SettingsRows.() -> Unit) : this(state, null, prefix)
}

internal val LocalSettingsListViewport = compositionLocalOf<SettingsListViewport?> { null }

@Composable
internal fun SettingsCollapsibleCardContent(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    collapsed: @Composable () -> Unit,
    content: (@Composable () -> Unit)?,
) {
    val progress = remember { Animatable(if (expanded) 1f else 0f) }
    val retainedContent = remember { arrayOfNulls<@Composable () -> Unit>(1) }
    var mounted by remember { mutableStateOf(expanded) }
    SideEffect { if (content != null) retainedContent[0] = content }
    LaunchedEffect(expanded) {
        if (expanded) mounted = true
        val target = if (expanded) 1f else 0f
        if (progress.value != target) progress.animateTo(target, folmeSpring(damping = 1f, response = .34f))
        if (!expanded) {
            mounted = false
            retainedContent[0] = null
        }
    }
    Layout(modifier = modifier.clipToBounds(), content = {
        Box(Modifier.fillMaxWidth()) { collapsed() }
        if (expanded || mounted) Box(Modifier.fillMaxWidth().workspacePageInput(expanded)) {
            (content ?: retainedContent[0])?.invoke()
        }
    }) { measurables, constraints ->
        val relaxed = constraints.copy(minHeight = 0)
        val summary = measurables[0].measure(relaxed)
        val editor = measurables.getOrNull(1)?.measure(relaxed)
        val fraction = progress.value.coerceIn(0f, 1f)
        val height = summary.height + ((editor?.height ?: summary.height) - summary.height) * fraction
        layout(constraints.constrainWidth(maxOf(summary.width, editor?.width ?: 0)), constraints.constrainHeight(height.roundToInt())) {
            if (editor != null && fraction > 0f) editor.placeRelative(0, 0) else summary.placeRelative(0, 0)
        }
    }
}

internal fun Modifier.settingsRowReveal(fraction: () -> Float): Modifier = clipToBounds().layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0))
    val height = (placeable.height * fraction().coerceIn(0f, 1f)).roundToInt()
    layout(placeable.width, height) { if (height > 0) placeable.placeRelative(0, 0) }
}

private class SettingsRevealedRows {
    var entries: List<SettingsListRow> = emptyList()
}

internal data class SettingsRowReveal(val entries: List<SettingsListRow>, val moving: Boolean)

/** Preserve drawing through exit while the owning page revokes input and its native lease. */
@Composable
internal fun settingsRevealedRows(expanded: Boolean, rows: List<SettingsListRow>): SettingsRowReveal {
    val progress = remember { Animatable(if (expanded) 1f else 0f) }
    val retained = remember { SettingsRevealedRows() }
    var mounted by remember { mutableStateOf(expanded) }
    SideEffect { if (expanded) retained.entries = rows }
    LaunchedEffect(expanded) {
        if (expanded) mounted = true
        val target = if (expanded) 1f else 0f
        if (progress.value != target) progress.animateTo(target, folmeSpring(damping = 1f, response = .34f))
        if (!expanded) {
            mounted = false
            retained.entries = emptyList()
        }
    }
    val visible = if (expanded) rows else if (mounted) retained.entries else emptyList()
    val entries = visible.mapIndexed { index, row ->
        row.copy(content = {
            Box(Modifier.settingsRowReveal { progress.value * visible.size - index }.workspacePageInput(expanded)) {
                row.content()
            }
        })
    }
    return SettingsRowReveal(entries, mounted != expanded || progress.isRunning)
}

private val SettingsPlacementSpec = folmeSpring(damping = 1f, response = .34f, visibilityThreshold = IntOffset(1, 1))

/** Build the list outside item composition so page owners survive scrolling. */
@Composable
internal fun SettingsPageRows(content: SettingsRows.() -> Unit) {
    val viewport = LocalSettingsListViewport.current
    val page = SettingsRows().apply {
        viewport?.prefix?.invoke(this)
        content()
    }
    if (viewport == null) {
        Column(Modifier.fillMaxWidth()) {
            page.entries.forEach { row -> key(row.key) { row.content() } }
            page.overlays.forEach { overlay -> key(overlay.key) { overlay.content() } }
        }
    } else {
        val location = viewport.searchLocation
        val targetKey = location?.entry?.rowKey
        val targetIndex = if (targetKey == null) 0 else page.entries.indexOfFirst { it.key == targetKey }
        var found by remember(location) { mutableStateOf(false) }
        var highlighting by remember(location) { mutableStateOf(false) }
        val highlight = remember(location) { Animatable(0f) }
        LaunchedEffect(viewport.state, location, targetIndex) {
            if (location != null && !found && targetIndex >= 0) {
                viewport.state.scrollToItem(targetIndex)
                found = true
            }
        }
        LaunchedEffect(location, found) {
            if (found && targetKey != null) {
                highlighting = true
                highlight.animateTo(1f, tween(120))
                delay(680)
                highlight.animateTo(0f, tween(400))
                highlighting = false
            }
        }
        CompositionLocalProvider(LocalSettingsListViewport provides null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(Modifier.widthIn(max = 824.dp).fillMaxSize().overScrollVertical(), state = viewport.state,
                    contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp)) {
                    page.entries.forEach { row ->
                        item(row.key) {
                            if (row.animatePlacement) {
                                Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                                    placementSpec = if (page.placementSuppressed) null else SettingsPlacementSpec)) {
                                    row.content()
                                }
                            } else if (row.key == targetKey) {
                                Box(Modifier.fillMaxWidth()) {
                                    row.content()
                                    if (highlighting) Box(Modifier.matchParentSize().graphicsLayer { alpha = highlight.value }
                                        .chatSquircleBackground(MiuixTheme.colorScheme.primary.copy(alpha = .18f), 15.dp))
                                }
                            } else row.content()
                        }
                    }
                    item("settings:list-bottom") { Spacer(Modifier.height(24.dp)) }
                }
                WorkspaceScrollbar(viewport.state, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                page.overlays.forEach { overlay -> key(overlay.key) { overlay.content() } }
            }
        }
    }
}
