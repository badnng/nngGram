package dev.nucleusframework.window.tao.scene

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Surface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class TaoComposeSceneCompatibilityTest {
    private val size = IntSize(12, 10)
    private val density = Density(1f)

    @Test
    fun canvasLayersRenderAndDispose() {
        assertRendersAndDisposes(
            canvasLayersSceneBundle(Dispatchers.Unconfined, density, LayoutDirection.Ltr, size, PlatformContext.Empty()) {},
        )
    }

    @Test
    fun platformLayersRenderAndDispose() {
        val context = object : ComposeSceneContext {
            override val platformContext = PlatformContext.Empty()
        }
        assertRendersAndDisposes(
            platformLayersSceneBundle(Dispatchers.Unconfined, density, LayoutDirection.Ltr, size, context) {},
        )
    }

    private fun assertRendersAndDisposes(bundle: TaoSceneBundle) {
        var disposed = false
        bundle.use { sceneBundle ->
            Surface.makeRasterN32Premul(size.width, size.height).use { surface ->
                sceneBundle.scene.setContent {
                    DisposableEffect(Unit) { onDispose { disposed = true } }
                    Layout(
                        content = {},
                        modifier = Modifier.drawBehind { drawRect(Color.Red) }
                            .semantics { contentDescription = "Tao test node" },
                    ) { _, constraints ->
                        layout(constraints.maxWidth, constraints.maxHeight) {}
                    }
                }
                sceneBundle.render(surface.canvas, System.nanoTime())
                val pixel = surface.makeImageSnapshot().use { image ->
                    Bitmap.makeFromImage(image).use { it.getColor(size.width / 2, size.height / 2) }
                }
                assertEquals(Color.Red.toArgb(), pixel)
            }
        }
        assertTrue(disposed, "Closing the Tao scene must dispose its composition")
    }
}
