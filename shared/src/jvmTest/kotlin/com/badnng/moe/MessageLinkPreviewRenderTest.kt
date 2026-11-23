package com.badnng.moe

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.badnng.moe.chat.ChatItem
import com.badnng.moe.chat.ChatMessage
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.ChatToken
import com.badnng.moe.chat.MediaDownloadOwner
import com.badnng.moe.chat.MediaDownloadPurpose
import com.badnng.moe.chat.MediaFile
import com.badnng.moe.chat.MessageLinkPreview
import com.badnng.moe.chat.MessageLinkPreviewOptions
import com.badnng.moe.chat.MessageMedia
import com.badnng.moe.chat.RichMessageText
import kotlinx.collections.immutable.persistentListOf
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class MessageLinkPreviewRenderTest {
    @Test fun nativePlacementChangesWithoutFoldingCardTextIntoTheMessageBody() {
        val fixture = Fixture()
        fixture.scene.use { scene ->
            scene.settledFrame()
            assertTrue(scene.text(BODY).bottom < scene.text(SITE).top)
            assertTrue(scene.text(SITE).bottom <= scene.text(TITLE).top)
            assertTrue(scene.text(TITLE).bottom <= scene.text(SUMMARY).top)
            fixture.update(fixture.message.copy(linkPreview = fixture.preview.copy(showAboveText = true)))
            scene.settledFrame()
            assertTrue(scene.text(SUMMARY).bottom < scene.text(BODY).top)
            fixture.update(fixture.message.copy(linkPreviewOptions = MessageLinkPreviewOptions(disabled = true)))
            scene.settledFrame()
            assertTrue(scene.textBounds(SITE).isEmpty())
            assertTrue(scene.textBounds(BODY).isNotEmpty())
        }
    }

    @Test fun cardUsesTheActualAddressAndRejectsConfirmationAgainstAChangedPreview() {
        val fixture = Fixture()
        fixture.scene.use { scene ->
            scene.settledFrame()
            scene.click(scene.text(TITLE))
            scene.settledFrame()
            assertTrue(scene.textBounds(ACTUAL_URL).isNotEmpty())
            assertTrue(scene.textBounds(fixture.preview.displayUrl).isEmpty())
            assertTrue(fixture.opened.isEmpty())
            val confirm = scene.button("打开链接")
            fixture.update(fixture.message.copy(linkPreview = fixture.preview.copy(url = "https://example.org/replacement")))
            scene.click(confirm)
            scene.settledFrame()
            assertTrue(fixture.opened.isEmpty())
            assertTrue(scene.textBounds(ACTUAL_URL).isEmpty())
            fixture.update(fixture.message)
            scene.settledFrame()
            scene.click(scene.text(TITLE))
            scene.settledFrame()
            scene.click(scene.button("打开链接"))
            scene.settledFrame()
            assertEquals(listOf(ACTUAL_URL), fixture.opened)
        }
    }

    @Test fun previewPhotoAcquiresOnlyWhileItsMessageIsVisibleAndThePageIsActive() {
        val fixture = Fixture()
        fixture.visible = false
        fixture.update(fixture.message.copy(linkPreview = fixture.preview.copy(showLargeMedia = true,
            photo = MessageMedia(MediaFile(14, canDownload = true), width = 640, height = 360))))
        fixture.scene.use { scene ->
            scene.settledFrame()
            assertTrue(fixture.acquired.isEmpty())
            fixture.visible = true
            scene.settledFrame()
            val owner = fixture.acquired.single()
            assertEquals(MediaDownloadPurpose.WEB_PREVIEW, owner.purpose)
            assertEquals(fixture.message.id, owner.messageId)
            fixture.active = false
            scene.settledFrame()
            assertEquals(listOf(owner), fixture.released)
        }
    }

    @Test fun readyLargePhotoUsesTheNativePositionAndStaysInsideTheMessageAt125Percent() {
        val file = Files.createTempFile("nnggram-web-preview", ".png")
        try {
            val photo = BufferedImage(240, 135, BufferedImage.TYPE_INT_RGB)
            photo.createGraphics().apply {
                color = java.awt.Color(0x115349)
                fillRect(0, 0, 240, 135)
                color = java.awt.Color(0x00BF9E)
                fillRect(65, 33, 110, 68)
                dispose()
            }
            assertTrue(ImageIO.write(photo, "png", file.toFile()))
            val fixture = Fixture()
            val media = MessageMedia(MediaFile(22, downloaded = true, localPath = file.toString()), width = 240, height = 135)
            val preview = fixture.preview.copy(showLargeMedia = true, photo = media)
            fixture.update(fixture.message.copy(linkPreview = preview))
            fixture.scene.use { scene ->
                val photoBounds = scene.awaitPhoto()
                assertTrue(scene.text(SUMMARY).bottom < photoBounds.top)
                assertTrue(photoBounds.width >= 220f && photoBounds.right <= 478f)
                val frame = scene.settledFrame()
                val rendered = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_ARGB)
                for (y in 0 until frame.height) for (x in 0 until frame.width) rendered.setRGB(x, y, frame[x, y])
                val output = Path.of(System.getProperty("java.io.tmpdir"), "web-preview-dark-1.25.png")
                assertTrue(ImageIO.write(rendered, "png", output.toFile()))
                fixture.update(fixture.message.copy(linkPreview = preview.copy(showMediaAboveDescription = true)))
                assertTrue(scene.awaitPhoto().bottom < scene.text(SUMMARY).top)
                assertTrue(fixture.acquired.isEmpty())
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    private class Fixture {
        val preview = MessageLinkPreview(ACTUAL_URL, displayUrl = "different.example", siteName = SITE,
            title = TITLE, description = RichMessageText(SUMMARY))
        val message = ChatMessage(10, 5, text = BODY, linkPreview = preview)
        var snapshot by mutableStateOf(ChatSnapshot(enabled = true, token = ChatToken(1, 2, 5),
            selected = ChatItem(5, "Synthetic chat"), messages = persistentListOf(message)))
        val opened = mutableListOf<String>()
        val acquired = mutableListOf<MediaDownloadOwner>()
        val released = mutableListOf<MediaDownloadOwner>()
        var visible by mutableStateOf(true)
        var active by mutableStateOf(true)
        private val features = ChatFeatureActions(readCurrentChatSnapshot = { snapshot }, acquireOwnedMedia = { owner, _ -> acquired += owner },
            releaseOwnedMedia = { owner, _ -> released += owner })

        fun update(message: ChatMessage) { snapshot = snapshot.copy(messages = persistentListOf(message)) }

        val scene = ComposePixelScene(488, 500) {
            val theme = remember { ThemeController(ColorSchemeMode.Dark) }
            CompositionLocalProvider(LocalDensity provides Density(1.25f)) {
                MiuixTheme(controller = theme) {
                    Scaffold(Modifier.fillMaxSize(), contentWindowInsets = WindowInsets(0, 0, 0, 0)) {
                        Box(Modifier.fillMaxSize().padding(10.dp)) { Bubble() }
                    }
                }
            }
        }

        @Composable private fun Bubble() {
            MessageBubble(snapshot.messages.single(), "", showSender = false, endsGroup = true,
                onBounds = {}, retrying = false, highlighted = false, read = false, onRetry = {},
                snapshot = snapshot, features = features, visible = visible, animate = active,
                onEnlarge = {}, onSave = { _, _ -> }, onPlay = {}, playing = false,
                onStopPlaying = {}, onVideoBounds = {}, playbackSession = null, onExpandVideo = {}, menuOpen = false,
                onMenuOpen = {}, onMenuDismiss = {}, onReply = {}, onQuote = {}, onJumpToReply = {}, onReact = {},
                onReadDetails = {}, onEdit = {}, onForward = {}, onDelete = {}, onSearchSender = {},
                onOpenLink = { opened += it; true })
        }
    }

    private fun ComposePixelScene.textBounds(value: String) = unmergedSemanticsBounds {
        it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == value }
    }

    private fun ComposePixelScene.text(value: String) = textBounds(value).single()

    private fun ComposePixelScene.awaitPhoto(): Rect {
        val deadline = System.nanoTime() + 5_000_000_000L
        do {
            settledFrame(2)
            unmergedSemanticsBounds { "网页预览图片" in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                .singleOrNull()?.let { return it }
            Thread.sleep(5)
        } while (System.nanoTime() < deadline)
        error("The synthetic preview photo did not finish decoding")
    }

    private fun ComposePixelScene.button(value: String): Rect = semanticsBounds {
        it.getOrNull(SemanticsProperties.Role) == Role.Button &&
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == value }
    }.single()

    private fun ComposePixelScene.click(rect: Rect) {
        moveTo(rect.center.x, rect.center.y)
        pressAt(rect.center.x, rect.center.y)
        releaseAt(rect.center.x, rect.center.y)
    }

    private companion object {
        const val BODY = "Native message body"
        const val SITE = "Example site"
        const val TITLE = "Example webpage title"
        const val SUMMARY = "Native webpage summary"
        const val ACTUAL_URL = "https://example.org/actual"
    }
}
