package com.badnng.moe

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.max
import kotlin.math.min

/** Positions may exist for chats outside a folder. Only actual native membership authorizes a tag. */
internal fun chatFolderTags(chat: ChatItem, snapshot: ChatSnapshot): List<ChatFolderInfo> {
    val lists = chat.chatLists ?: return emptyList()
    if (!snapshot.folderTagsEnabled) return emptyList()
    return snapshot.folders.filter { it.colorId in 0..6 && it.id != snapshot.activeList.folderId && ChatListRef(it.id) in lists }
}

// Native color_indices.style defines these seven hue families. Miuix contrast adapts their tones.
private val folderTagSeeds = listOf(Color(0xFFC55245), Color(0xFFDF8A49), Color(0xFF52B440),
    Color(0xFF45BCE7), Color(0xFF447BC4), Color(0xFF9978C8), Color(0xFFD46C99))

private data class MeasuredFolderTag(val key: Any, val text: String, val colorId: Int, val width: Int)

/** One real measured line, in native folder order, with +N replacing the last tag when needed. */
@Composable
internal fun ChatFolderTagStrip(tags: List<ChatFolderInfo>, modifier: Modifier = Modifier, selected: Boolean = false) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = chatMessageTextStyle().copy(fontSize = 10.sp, lineHeight = TextUnit.Unspecified)
    val surface = MiuixTheme.colorScheme.surfaceContainer
    val onSurface = MiuixTheme.colorScheme.onSurface
    val primary = MiuixTheme.colorScheme.primary
    val onPrimary = MiuixTheme.colorScheme.onPrimary
    val height = remember(measurer, style) { measurer.measure("X", style, maxLines = 1).size.height }
    val padding = remember(measurer, style) {
        measurer.measure("   ", style, maxLines = 1, softWrap = false).size.width
    }
    val labels = remember(tags, measurer, style, padding) {
        tags.map { tag ->
            val text = tag.name.uppercase()
            val width = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width + padding
            MeasuredFolderTag(tag.id, text, tag.colorId, width)
        }
    }
    val palettes = remember(surface, onSurface, primary, onPrimary, selected) {
        folderTagSeeds.map { seed ->
            if (selected) onPrimary to primary
            else {
                val background = seed.copy(alpha = .15f).compositeOver(surface)
                val backgroundLuminance = background.luminance()
                var foreground = seed
                var step = 0
                fun contrast(): Float {
                    val luminance = foreground.luminance()
                    return (max(luminance, backgroundLuminance) + .05f) / (min(luminance, backgroundLuminance) + .05f)
                }
                while (contrast() < 4.5f && step < 10) {
                    step++
                    foreground = lerp(seed, onSurface, step / 10f)
                }
                background to foreground
            }
        }
    }
    SubcomposeLayout(modifier.clipToBounds()) { constraints ->
        val gap = 4.dp.roundToPx()
        val entries = mutableListOf<MeasuredFolderTag>()
        var used = 0
        for (label in labels) {
            val required = label.width + if (entries.isEmpty()) 0 else gap
            if (used + required > constraints.maxWidth) break
            entries += label
            used += required
        }
        if (entries.size < labels.size) {
            while (true) {
                val text = "+${labels.size - entries.size}"
                val width = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width + padding
                val required = width + if (entries.isEmpty()) 0 else gap
                if (used + required <= constraints.maxWidth) {
                    entries += MeasuredFolderTag("more", text, 4, width)
                    used += required
                    break
                }
                if (entries.isEmpty()) break
                val removed = entries.removeAt(entries.lastIndex)
                used -= removed.width + if (entries.isEmpty()) 0 else gap
            }
        }
        val measured = entries.map { (key, text, colorId, width) ->
            val (background, foreground) = palettes[colorId]
            subcompose(key) {
                Box(Modifier.chatSquircleBackground(background, 4.dp).semantics { contentDescription = "文件夹标签 $text" }
                    .padding(start = with(density) { (padding / 2).toDp() },
                        end = with(density) { (padding - padding / 2).toDp() }), contentAlignment = Alignment.Center) {
                    Text(text, style = style, color = foreground, maxLines = 1, softWrap = false)
                }
            }.single().measure(Constraints.fixed(width, height))
        }
        layout(constraints.constrainWidth(used), constraints.constrainHeight(height)) {
            var x = 0
            measured.forEach { it.placeRelative(x, 0); x += it.width + gap }
        }
    }
}
