package com.badnng.moe

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image

/** CPU-raster UI tests with real pointer input and a deterministic animation clock. */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
internal class ComposePixelScene(
    width: Int,
    height: Int,
    queueTaoFrameEffects: Boolean = false,
    content: @Composable () -> Unit,
) : AutoCloseable {
    private val asynchronousFailure = AtomicReference<Throwable?>()
    private val previousHandler = onEventThread {
        Thread.currentThread().uncaughtExceptionHandler.also {
            Thread.currentThread().uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error ->
                asynchronousFailure.compareAndSet(null, error)
            }
        }
    }
    private val frameDispatcher = if (queueTaoFrameEffects) TaoFrameTestDispatcher() else null
    private val scene = try {
        onEventThread {
            ImageComposeScene(
                width, height,
                coroutineContext = frameDispatcher ?: Dispatchers.Unconfined,
                content = content,
            )
        }
    } catch (error: Throwable) {
        onEventThread { Thread.currentThread().uncaughtExceptionHandler = previousHandler }
        throw error
    }
    private var timeNanos = 0L

    fun moveTo(x: Float, y: Float) = pointer(PointerEventType.Move, x, y)

    fun dragTo(x: Float, y: Float) = pointer(PointerEventType.Move, x, y, pressed = true)

    fun pressAt(x: Float, y: Float) = pointer(PointerEventType.Press, x, y, pressed = true)

    fun releaseAt(x: Float, y: Float) = pointer(PointerEventType.Release, x, y)

    fun secondaryClickAt(x: Float, y: Float) {
        pointer(PointerEventType.Press, x, y, pressed = true, secondary = true)
        pointer(PointerEventType.Release, x, y, secondary = true)
    }

    /** Keys stay inside the in-memory scene; no system keyboard input is generated. */
    fun keyStroke(code: Int, character: Char = java.awt.event.KeyEvent.CHAR_UNDEFINED, control: Boolean = false,
        shift: Boolean = false, meta: Boolean = false) = onEventThread {
        checkAsynchronousFailure()
        val source = object : java.awt.Component() {}
        val modifiers = (if (control) java.awt.event.InputEvent.CTRL_DOWN_MASK else 0) or
            (if (shift) java.awt.event.InputEvent.SHIFT_DOWN_MASK else 0) or
            (if (meta) java.awt.event.InputEvent.META_DOWN_MASK else 0)
        fun send(type: Int, keyCode: Int, char: Char) {
            val nativeEvent = java.awt.event.KeyEvent(source, type,
                timeNanos / 1_000_000, modifiers, keyCode, char)
            scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(
                key = androidx.compose.ui.input.key.Key(nativeKeyCode = keyCode),
                type = when (type) {
                    java.awt.event.KeyEvent.KEY_PRESSED -> androidx.compose.ui.input.key.KeyEventType.KeyDown
                    java.awt.event.KeyEvent.KEY_RELEASED -> androidx.compose.ui.input.key.KeyEventType.KeyUp
                    else -> androidx.compose.ui.input.key.KeyEventType.Unknown
                },
                codePoint = char.code, isCtrlPressed = control, isShiftPressed = shift, isMetaPressed = meta,
                nativeEvent = nativeEvent,
            ))
        }
        send(java.awt.event.KeyEvent.KEY_PRESSED, code, character)
        if (character != java.awt.event.KeyEvent.CHAR_UNDEFINED && !control && !meta)
            send(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, character)
        send(java.awt.event.KeyEvent.KEY_RELEASED, code, character)
    }

    fun scrollAt(x: Float, y: Float, deltaX: Float = 0f, deltaY: Float = 0f) =
        pointer(PointerEventType.Scroll, x, y, scrollDelta = Offset(deltaX, deltaY))

    /** Resolve current layout on the UI thread; no live semantics/layout nodes escape the scene. */
    fun semanticsBounds(predicate: (SemanticsConfiguration) -> Boolean): List<Rect> = nodeBounds(false, predicate)

    fun buttonBounds(label: String): Rect = semanticsBounds {
        it.getOrNull(SemanticsProperties.Role) == Role.Button && it.getOrNull(SemanticsActions.OnClick) != null &&
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
    }.single { it.width > 0 && it.height > 0 }

    /** Inspect actual child image nodes when a clickable surface merges their accessibility data. */
    fun unmergedSemanticsBounds(predicate: (SemanticsConfiguration) -> Boolean): List<Rect> = nodeBounds(true, predicate)

    private fun nodeBounds(unmerged: Boolean, predicate: (SemanticsConfiguration) -> Boolean): List<Rect> = onEventThread {
        checkAsynchronousFailure()
        buildList {
            fun visit(node: SemanticsNode) {
                // Lazy prefetch can expose measured semantics before their layout is placed.
                if (!node.layoutInfo.isPlaced) return
                if (predicate(node.config)) add(node.boundsInRoot)
                node.children.forEach(::visit)
            }
            // Use the accessibility tree so a clickable parent's role and its icon/text label
            // share one configuration. Independent nested click targets remain separate nodes.
            scene.semanticsOwners.forEach { visit(if (unmerged) it.unmergedRootSemanticsNode else it.rootSemanticsNode) }
        }
    }

    /** Each frame yields the EDT so effects, input handlers and draws cannot race. */
    fun settledFrame(frameCount: Int = 24, stepMillis: Long = 64): ComposePixelFrame {
        require(frameCount > 0)
        require(stepMillis > 0)
        repeat(frameCount - 1) {
            onEventThread {
                checkAsynchronousFailure()
                timeNanos += stepMillis * 1_000_000L
                renderFrame().close()
            }
        }
        return onEventThread {
            checkAsynchronousFailure()
            timeNanos += stepMillis * 1_000_000L
            renderFrame().use { image ->
                Bitmap.makeFromImage(image).use { pixels ->
                    ComposePixelFrame(pixels.width, pixels.height,
                        IntArray(pixels.width * pixels.height) { index ->
                            pixels.getColor(index % pixels.width, index / pixels.width)
                        })
                }
            }
        }
    }

    private fun renderFrame(): Image {
        frameDispatcher?.drain()
        val frame = scene.render(timeNanos)
        try {
            frameDispatcher?.drain()
            return frame
        } catch (error: Throwable) {
            frame.close()
            throw error
        }
    }

    private fun pointer(type: PointerEventType, x: Float, y: Float, pressed: Boolean = false,
        scrollDelta: Offset = Offset.Zero, secondary: Boolean = false) {
        onEventThread {
            checkAsynchronousFailure()
            scene.sendPointerEvent(
                eventType = type,
                position = Offset(x, y),
                scrollDelta = scrollDelta,
                timeMillis = timeNanos / 1_000_000L,
                buttons = PointerButtons(isPrimaryPressed = pressed && !secondary, isSecondaryPressed = pressed && secondary),
                button = if (type == PointerEventType.Press || type == PointerEventType.Release)
                    if (secondary) PointerButton.Secondary else PointerButton.Primary else null,
            )
        }
    }

    override fun close() {
        try {
            onEventThread {
                scene.close()
                frameDispatcher?.drain()
            }
        } finally {
            onEventThread { Thread.currentThread().uncaughtExceptionHandler = previousHandler }
        }
        checkAsynchronousFailure()
    }

    private fun checkAsynchronousFailure() {
        asynchronousFailure.get()?.let { throw AssertionError("Compose pixel scene failed on the EDT.", it) }
    }
}

/** Nucleus queues scene continuations and drains them outside measurement and drawing. */
private class TaoFrameTestDispatcher : CoroutineDispatcher() {
    private val queue = ConcurrentLinkedQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        queue.add(block)
    }

    fun drain() {
        repeat(queue.size) { queue.poll()?.run() }
    }
}

internal class ComposePixelFrame(val width: Int, val height: Int, private val colors: IntArray) {
    operator fun get(x: Int, y: Int): Int {
        require(x in 0 until width && y in 0 until height)
        return colors[y * width + x]
    }
}

private fun <T> onEventThread(action: () -> T): T {
    if (SwingUtilities.isEventDispatchThread()) return action()
    val task = FutureTask(Callable(action))
    SwingUtilities.invokeAndWait(task)
    return try {
        task.get()
    } catch (error: ExecutionException) {
        throw error.cause ?: error
    }
}
