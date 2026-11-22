package com.badnng.moe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.badnng.moe.status.ConnectionPhase
import com.badnng.moe.status.presentation
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@OptIn(ExperimentalComposeUiApi::class)
class DesktopTitleBarRenderTest {
    @Test
    fun windowsPreviewDrawsTheTitleAndThreeHostGlyphsAboveTheBody() {
        verifyCaption(widthDp = 1280, scale = 1f, dark = false, connection = ConnectionPhase.READY)
        verifyCaption(widthDp = 380, scale = 1.25f, dark = true, connection = ConnectionPhase.WAITING_NETWORK)
    }

    private fun verifyCaption(widthDp: Int, scale: Float, dark: Boolean, connection: ConnectionPhase) {
        val density = Density(scale)
        val width = (widthDp * scale).roundToInt()
        val captionHeight = with(density) { 44.dp.roundToPx() }
        val buttonWidth = with(density) { 46.dp.roundToPx() }
        val bodyTop = captionHeight + with(density) { 1.dp.roundToPx() }
        var body = Rect.Zero
        var surface = 0
        val connectionLabel = connection.presentation().label
        ImageComposeScene(width, (300 * scale).roundToInt(), density = density) {
            val controller = remember { ThemeController(if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light) }
            MiuixTheme(controller = controller) {
                surface = MiuixTheme.colorScheme.surface.toArgb()
                DesktopWindowLayout(
                    titleBar = { DesktopTitlePreview(connection, dark, showLabel = widthDp >= 520, windowsControls = true) },
                ) {
                    Box(Modifier.fillMaxSize().background(Color.Magenta)
                        .onGloballyPositioned { body = it.boundsInRoot() })
                }
            }
        }.use { scene ->
            scene.render(16_000_000L).use { image ->
                Bitmap.makeFromImage(image).use { pixels ->
                    assertEquals(bodyTop, body.top.roundToInt())
                    assertEquals(surface, pixels.getColor(0, captionHeight / 2))
                    assertEquals(Color.Magenta.toArgb(), pixels.getColor(0, bodyTop))
                    val captionSlotsStart = width - 3 * buttonWidth
                    for (slot in 0..2) {
                        val center = captionSlotsStart + slot * buttonWidth + buttonWidth / 2
                        assertTrue((center - 12..center + 12).any { x ->
                            (captionHeight / 2 - 10..captionHeight / 2 + 10).any { y -> pixels.getColor(x, y) != surface }
                        }, "The Windows caption glyph in slot ${slot + 1} did not paint.")
                    }
                    val nodes = scene.semanticsOwners.flatMap { it.rootSemanticsNode.descendants().toList() }
                    val brand = assertNotNull(nodes.firstOrNull { node ->
                        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "nngGram" }
                    })
                    val status = assertNotNull(nodes.firstOrNull {
                        connectionLabel in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    })
                    assertTrue(brand.boundsInRoot.right < status.boundsInRoot.left)
                    assertTrue(status.boundsInRoot.right <= captionSlotsStart + 1)
                    val hasReadyIndicator = (status.boundsInRoot.left.toInt() until status.boundsInRoot.right.roundToInt())
                        .any { x -> pixels.getColor(x, captionHeight / 2) == 0xFF3BA56C.toInt() }
                    assertEquals(connection == ConnectionPhase.READY, hasReadyIndicator)
                    assertFalse(nodes.any { it.config.getOrNull(SemanticsActions.OnClick) != null },
                        "The offscreen caption must not expose fake window actions.")
                }
            }
        }
    }

    private fun SemanticsNode.descendants(): Sequence<SemanticsNode> =
        sequenceOf(this) + children.asSequence().flatMap { it.descendants() }
}
