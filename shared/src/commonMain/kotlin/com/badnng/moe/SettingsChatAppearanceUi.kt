package com.badnng.moe

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Help
import top.yukonga.miuix.kmp.icon.extended.ScreenMirroring
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.lightColorScheme

internal enum class AppearanceThemeChoice(val label: String) {
    SYSTEM("System"), DARK("Dark"), LIGHT("Light");

    companion object {
        fun from(theme: ColorSchemeMode): AppearanceThemeChoice = when (settingsThemeBaseMode(theme)) {
            ColorSchemeMode.Dark -> DARK
            ColorSchemeMode.Light -> LIGHT
            else -> SYSTEM
        }
    }
}

private enum class AppearanceTip(val heading: String, val description: String? = null) {
    SEARCH("Search", "Use the search field to find chats, messages, and media."),
    APPEARANCE("Appearance"),
    FOLDERS("Chat Folders", "Use the folder rail to switch lists. Open its management button to organize folders."),
}

@Stable
internal class AppearanceGuideState {
    private var tip by mutableStateOf(AppearanceTip.APPEARANCE)
    var visible by mutableStateOf(true)
        private set
    val title: String get() = tip.heading
    val description: String? get() = tip.description

    fun toggle() { visible = !visible }

    fun move(direction: Int) {
        val tips = AppearanceTip.entries
        tip = tips[(tip.ordinal + direction + tips.size) % tips.size]
    }
}

internal class AppearanceGuideActions(
    val state: AppearanceGuideState,
    val isCurrent: () -> Boolean,
    val onTheme: (AppearanceThemeChoice) -> Unit,
    val onMode: (SettingsChatMode) -> Unit,
    val onOpenSettings: () -> Unit,
)

internal val LocalWorkspaceAppearanceActions = staticCompositionLocalOf<AppearanceGuideActions?> { null }

/** Signed-in workspace tips. The wallpaper is sampled from outside this subtree. */
@Composable
internal fun EmptyConversationAppearance(
    modifier: Modifier = Modifier,
    darkTheme: Boolean,
    onOpenAppearance: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val backdrop = LocalWorkspaceWallpaperBackdrop.current
    val actions = LocalWorkspaceAppearanceActions.current
    val guide = actions?.state ?: remember { AppearanceGuideState() }
    val preferences = LocalSettingsPreferences.current
    val permitted = { actions?.isCurrent?.invoke() != false }
    Box(modifier.fillMaxSize()) {
        if (guide.visible) BoxWithConstraints(Modifier.matchParentSize()) {
            val viewportHeight = maxHeight
            val scroll = rememberScrollState()
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).heightIn(min = viewportHeight)
                    .padding(horizontal = 12.dp, vertical = 52.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Column(
                    Modifier.widthIn(max = 340.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Card(
                        Modifier.fillMaxWidth().testTag("appearance-guide")
                            .chatGlassSurface(22.dp, downwardShadow = true, backdrop = backdrop),
                        cornerRadius = 0.dp,
                        insideMargin = PaddingValues(0.dp),
                        colors = CardDefaults.defaultColors(color = Color.Transparent, contentColor = colors.onSurface),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 19.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(guide.title, Modifier.semantics { heading() }, fontSize = 15.sp,
                                fontWeight = FontWeight.Bold, color = colors.onSurface)
                            val description = guide.description
                            if (description != null) {
                                Text(description, fontSize = 13.sp, color = colors.onSurfaceVariantSummary, textAlign = TextAlign.Center)
                            } else {
                                AppearanceThemePills(AppearanceThemeChoice.from(preferences.theme), actions?.onTheme)
                                Text("Chat Mode", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                                ChatModePreviews(preferences.chatMode, darkTheme, actions?.onMode)
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("These options are also available in Settings.", fontSize = 12.sp,
                                        color = colors.onSurfaceVariantSummary, textAlign = TextAlign.Center)
                                    Text("Appearance", Modifier.chatSquircleSurface(Color.Transparent, 12.dp)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable(role = Role.Button) {
                                            if (permitted()) (actions?.onOpenSettings ?: onOpenAppearance)()
                                        }.semantics { contentDescription = "Open Appearance settings" }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        AppearanceTipButton(previous = true, backdrop = backdrop) { if (permitted()) guide.move(-1) }
                        AppearanceTipButton(previous = false, backdrop = backdrop) { if (permitted()) guide.move(1) }
                    }
                }
            }
        }
        IconButton(
            onClick = { if (permitted()) guide.toggle() },
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).size(38.dp)
                .chatGlassSurface(19.dp, circular = true, downwardShadow = true, backdrop = backdrop)
                .pointerHoverIcon(PointerIcon.Hand),
            minWidth = 35.dp,
            minHeight = 35.dp,
            cornerRadius = 19.dp,
            backgroundColor = Color.Transparent,
        ) {
            Icon(if (guide.visible) MiuixIcons.Regular.Close else MiuixIcons.Regular.Help,
                if (guide.visible) "Close tips" else "Show tips", Modifier.size(18.dp), tint = colors.onSurface)
        }
    }
}

@Composable
private fun AppearanceTipButton(previous: Boolean, backdrop: LayerBackdrop?, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val unit = Modifier.size(15.dp)
    Row(
        Modifier.height(35.dp).chatGlassSurface(18.dp, downwardShadow = true, backdrop = backdrop)
            .chatSquircleBackground(if (hovered) colors.secondaryContainer.copy(alpha = .64f) else Color.Transparent, 18.dp)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (previous) Icon(MiuixIcons.Regular.ChevronBackward, null, unit, tint = colors.onSurface)
        Text(if (previous) "Previous Tip" else "Next Tip", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
        if (!previous) Icon(MiuixIcons.Regular.ChevronForward, null, unit, tint = colors.onSurface)
    }
}

@Composable
private fun AppearanceThemePills(selected: AppearanceThemeChoice, onSelect: ((AppearanceThemeChoice) -> Unit)?) {
    val colors = MiuixTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val showIcons = maxWidth >= 246.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (choice in AppearanceThemeChoice.entries) {
                val checked = selected == choice
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val fill = if (hovered) colors.secondaryContainer else colors.surface
                val tint = if (checked) colors.primary else colors.onSurface
                Row(
                    Modifier.weight(1f).heightIn(min = 33.dp)
                        .chatSquircleSurface(fill, 18.dp)
                        .squircleBorder(1.5.dp, if (checked) colors.primary else Color.Transparent, 18.dp)
                        .selectable(checked, enabled = onSelect != null, role = Role.RadioButton) {
                            if (!checked) onSelect?.invoke(choice)
                        }
                        .hoverable(interaction, enabled = onSelect != null).pointerHoverIcon(PointerIcon.Hand)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showIcons) {
                        val icon = when (choice) {
                            AppearanceThemeChoice.SYSTEM -> MiuixIcons.Regular.ScreenMirroring
                            AppearanceThemeChoice.DARK -> AppearanceMoonIcon
                            AppearanceThemeChoice.LIGHT -> AppearanceSunIcon
                        }
                        Icon(icon, null, Modifier.size(16.dp), tint = tint)
                    }
                    Text(choice.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1)
                }
            }
        }
    }
}

// The pinned Miuix icon set has no day and night pair.
private val AppearanceSunIcon by lazy {
    appearanceOutlineIcon("Daylight",
        "M12 8 a4 4 0 1 1 0 8 a4 4 0 1 1 0 -8 Z " +
            "M12 2 v3 M12 19 v3 M2 12 h3 M19 12 h3 M5 5 l2 2 M17 17 l2 2 M19 5 l-2 2 M7 17 l-2 2")
}

private val AppearanceMoonIcon by lazy {
    appearanceOutlineIcon("Moonlight",
        "M20.6 15.2 C13.3 17.5 7 11.4 9.3 3.6 C5.7 4.8 3.3 8 3.3 11.9 " +
            "C3.3 16.7 7.3 20.7 12.1 20.7 C15.9 20.7 19.1 18.4 20.6 15.2 Z")
}

private fun appearanceOutlineIcon(name: String, outline: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        addPath(PathParser().parsePathString(outline).toNodes(),
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round)
    }.build()

@Composable
internal fun SettingsChatModeControls(mode: SettingsChatMode, onMode: (SettingsChatMode) -> Unit) {
    val enabled = LocalSettingsPageActive.current
    SettingsGroup("聊天模式") {
        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
            val darkTheme = LocalAppEffectiveDark.current ?: (MiuixTheme.colorScheme.surface.luminance() < .5f)
            Box(Modifier.widthIn(max = 360.dp)) {
                ChatModePreviews(mode, darkTheme, onMode.takeIf { enabled })
            }
        }
    }
}

@Composable
private fun ChatModePreviews(selected: SettingsChatMode, darkTheme: Boolean, onSelect: ((SettingsChatMode) -> Unit)?) {
    val colors = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsChatMode.entries.forEach { mode ->
            val checked = selected == mode
            val clickableSurface = if (onSelect != null) Modifier.chatSquircleSurface(Color.Transparent, 18.dp)
                .pointerHoverIcon(PointerIcon.Hand) else Modifier
            Column(Modifier.weight(1f).then(clickableSurface)
                .selectable(checked, enabled = onSelect != null, role = Role.RadioButton) {
                    if (!checked) onSelect?.invoke(mode)
                }
                .semantics { contentDescription = mode.label }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(94.dp)
                        .squircleBorder(2.dp, if (checked) colors.primary else Color.Transparent, 18.dp)
                        .padding(4.dp)
                        .chatSquircleBackground(colors.surface, 15.dp),
                ) {
                    val art = Modifier.matchParentSize().clipToBounds()
                    ChatModeThumbnail(mode, darkTheme,
                        if (mode == SettingsChatMode.COLORFUL) art.chatSquircleClip(15.dp) else art)
                }
                Text(mode.label, Modifier.clearAndSetSemantics {}, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = if (checked) colors.primary else colors.onSurface)
            }
        }
    }
}

@Composable
private fun ChatModeThumbnail(mode: SettingsChatMode, darkTheme: Boolean, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    val colorful = mode == SettingsChatMode.COLORFUL
    val sampleAccents = remember {
        listOf(SettingsAccentColor.GREEN, SettingsAccentColor.GOLD).map { Color(checkNotNull(it.seedArgb)) }
    }
    Box(modifier) {
        if (colorful) BuiltInConversationWallpaper(darkTheme, Modifier.matchParentSize(), ConversationWallpaperArtwork.THUMBNAIL)
        Column(
            Modifier.matchParentSize().padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            sampleAccents.forEachIndexed { index, avatar ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(19.dp).background(avatar, CircleShape))
                    val bodyWidth = if (index == 1 && colorful) .69f else 1f
                    Column(
                        Modifier.fillMaxWidth(bodyWidth)
                            .then(if (colorful) Modifier.chatSquircleBackground(colors.surface, 10.dp) else Modifier)
                            .padding(horizontal = if (colorful) 6.dp else 0.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val line = colors.onSurfaceVariantSummary.copy(alpha = .48f)
                        if (!colorful) Box(Modifier.fillMaxWidth(.37f).height(4.dp).chatSquircleBackground(avatar, 3.dp))
                        Box(Modifier.fillMaxWidth().height(4.dp).chatSquircleBackground(line, 3.dp))
                        Box(Modifier.fillMaxWidth(.57f).height(4.dp).chatSquircleBackground(line, 3.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun chatModeBubbleColor(outgoing: Boolean): Color {
    val colors = MiuixTheme.colorScheme
    return if (outgoing && LocalSettingsPreferences.current.chatMode == SettingsChatMode.COLORFUL)
        lerp(colors.surfaceContainer, colors.primary, .1f)
    else colors.surfaceContainer
}

/** Preserve the exact default Miuix palette; explicit hue choices use its native tonal generator. */
@Composable
internal fun rememberSettingsThemeController(
    mode: ColorSchemeMode,
    accent: SettingsAccentColor,
    systemDark: Boolean? = null,
): ThemeController = remember(mode, accent, systemDark) {
    if (accent == SettingsAccentColor.DEFAULT) ThemeController(mode, isDark = systemDark)
    else ThemeController(colorSchemeMode = when (mode) {
        ColorSchemeMode.Light, ColorSchemeMode.MonetLight -> ColorSchemeMode.MonetLight
        ColorSchemeMode.Dark, ColorSchemeMode.MonetDark -> ColorSchemeMode.MonetDark
        else -> ColorSchemeMode.MonetSystem
    }, keyColor = Color(checkNotNull(accent.seedArgb)), isDark = systemDark)
}

@Composable
internal fun SettingsAccentColorControls(
    preferences: SettingsPreferences,
    onPreferences: (SettingsPreferences) -> Unit,
    enabled: Boolean = LocalSettingsPageActive.current,
) {
    val currentPreferences by rememberUpdatedState(preferences)
    val currentOnPreferences by rememberUpdatedState(onPreferences)
    val currentEnabled by rememberUpdatedState(enabled)
    val defaultPreview = remember { lightColorScheme().primary }
    SettingsGroup("强调色") {
        FlowRow(Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingsAccentColor.entries.forEach { accent ->
                val selected = preferences.accentColor == accent
                Row(Modifier.widthIn(min = 104.dp)
                    .chatSquircleSurface(if (selected) MiuixTheme.colorScheme.tertiaryContainer else Color.Transparent, 15.dp)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) {
                        if (currentEnabled && currentPreferences.accentColor != accent)
                            currentOnPreferences(currentPreferences.copy(accentColor = accent))
                    }.semantics { contentDescription = "强调色 ${accent.label}" }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    androidx.compose.foundation.layout.Box(Modifier.size(16.dp).background(
                        accent.seedArgb?.let(::Color) ?: defaultPreview, CircleShape))
                    Text(accent.label, fontSize = 13.sp,
                        color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface)
                    RadioButton(selected, null, enabled = enabled,
                        modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }
    }
}
