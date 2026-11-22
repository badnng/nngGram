package com.badnng.moe

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlurEffect
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Sources record only scrolling content, never consumers of this same backdrop. */
internal val LocalChatBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** Menus can extend past an individual list or conversation's sampled content bounds. */
internal val LocalWorkspaceMenuBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** The conversation reserves this whole feather above its naturally measured input overlay. */
internal val ConversationComposerBlurFeather = 24.dp

@Composable
internal fun rememberChatBackdrop(
    surface: Color = MiuixTheme.colorScheme.surface,
    shouldCapture: () -> Boolean = { true },
): LayerBackdrop? {
    if (!isRuntimeShaderSupported()) return null
    return rememberLayerBackdrop {
        if (shouldCapture()) {
            drawRect(surface)
            drawContent()
        }
    }
}

/** Keep the source coordinates attached and record content while a glass consumer is mounted. */
@Composable
internal fun rememberWorkspaceMenuBackdrop(owners: ContextMenuBackdropState): LayerBackdrop? =
    rememberChatBackdrop(shouldCapture = { owners.hasWorkspaceGlassOwners })

/** The visible workspace and popup backdrop replay the same recorded workspace content. */
internal fun Modifier.workspaceMenuBackdropSource(backdrop: LayerBackdrop?): Modifier =
    if (backdrop != null) layerBackdrop(backdrop).graphicsLayer() else this

/** The wallpaper source already draws its own backing and is shared across panels. */
@Composable
internal fun rememberChatWallpaperBackdrop(): LayerBackdrop? =
    if (isRuntimeShaderSupported()) rememberLayerBackdrop() else null

internal fun Modifier.chatBackdropSource(backdrop: LayerBackdrop?): Modifier =
    if (backdrop != null) layerBackdrop(backdrop) else this

/**
 * Matches Hypernotesuper's back-button mixing, saturation and soft centered shadow.
 * [downwardShadow] lowers and slightly strengthens that shadow for controls resting on a
 * blurred band, like the official history-down button's separate bottom shadow layer.
 * An animated reveal can pass `clipContent = false` when its measured outline already clips the surface.
 */
@Composable
internal fun Modifier.chatGlassSurface(
    cornerRadius: Dp,
    shadow: Boolean = true,
    circular: Boolean = false,
    tintAlpha: Float? = null,
    downwardShadow: Boolean = false,
    backdrop: LayerBackdrop? = LocalChatBackdrop.current,
    fallbackSurface: Color = MiuixTheme.colorScheme.surfaceContainer,
    clipContent: Boolean = true,
    desktopBackdrop: ShortcutDesktopBackdrop? = null,
    liveDesktop: Boolean = false,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val samplingBackdrop = remember(backdrop, desktopBackdrop, fallbackSurface) {
        backdrop?.let { source ->
            val workspace = WindowAlignedChatBackdrop(source)
            desktopBackdrop?.mixWith(workspace, fallbackSurface) ?: workspace
        }
    }
    val dark = colors.surface.luminance() < 0.5f
    val tintOpacity = (tintAlpha ?: if (dark) 0.88f else 0.78f).coerceIn(0f, 1f)
    val shadowModifier = if (shadow) {
        val shape: Shape = if (circular) CircleShape else rememberMiuixSquircleShape(cornerRadius)
        val shadowColor = if (dark) colors.surface else colors.onSurface
        val shade = remember(dark, shadowColor, downwardShadow) {
            if (downwardShadow) Shadow(8.dp, color = shadowColor.copy(alpha = if (dark) 0.5f else 0.22f),
                offset = DpOffset(0.dp, 3.dp))
            else Shadow(6.dp, color = shadowColor.copy(alpha = if (dark) 0.4f else 0.16f), offset = DpOffset.Zero)
        }
        Modifier.dropShadow(shape, shade)
    } else Modifier
    val clipModifier = when {
        !clipContent -> Modifier
        circular -> Modifier.clip(CircleShape)
        else -> Modifier.chatSquircleClip(cornerRadius)
    }
    val surfaceModifier = if (liveDesktop) {
        Modifier.background(fallbackSurface.copy(alpha = tintOpacity))
    } else if (samplingBackdrop != null) {
        val tint = fallbackSurface.copy(alpha = tintOpacity)
        val blendColors = remember(tint) { listOf(BlendColorEntry(tint)) }
        val blurColors = BlurDefaults.blurColors(blendColors = blendColors, saturation = 1.1f)
        Modifier.textureBlur(backdrop = samplingBackdrop, shape = RectangleShape, blurRadius = 12f,
            noiseCoefficient = 0f, colors = blurColors)
    } else Modifier.background(fallbackSurface)
    return then(shadowModifier).then(clipModifier).then(surfaceModifier)
}

/** Stretch the reference falloff across the whole background, including its feather. */
internal fun chatProgressiveGradient(bottom: Boolean): ProgressiveBlur =
    (if (bottom) ProgressiveBlur.Bottom else ProgressiveBlur.Top).copy(
        startFraction = 0.15f, endFraction = 1f, curve = 1.25f)

@Composable
internal fun ChatProgressiveBlur(
    backdrop: LayerBackdrop?,
    bottom: Boolean,
    modifier: Modifier = Modifier,
    surface: Color = MiuixTheme.colorScheme.surface,
) {
    val gradient = remember(bottom) { chatProgressiveGradient(bottom) }
    val radius = minOf(18f, 52f / LocalDensity.current.density)
    val blendColors = remember(surface) { listOf(BlendColorEntry(surface.copy(alpha = 0.52f))) }
    val tint = BlurDefaults.blurColors(blendColors = blendColors)
    Box(if (backdrop == null) modifier.background(surface) else modifier.drawBackdrop(
        backdrop = backdrop, shape = { RectangleShape }, progressiveGradient = gradient,
        effects = { progressiveTextureBlurEffect(blurRadiusX = radius, gradient = gradient,
            noiseCoefficient = 0f, colors = tint) },
    ))
}

/** Extends only the sampled background, keeping control measurements and hit regions unchanged. */
internal fun Modifier.blurFeather(extra: Dp, bottom: Boolean): Modifier = layout { measurable, constraints ->
    val feather = extra.roundToPx()
    val child = measurable.measure(constraints.offset(vertical = feather))
    layout(child.width, (child.height - feather).coerceAtLeast(0)) {
        child.placeRelative(0, if (bottom) -feather else 0)
    }
}
