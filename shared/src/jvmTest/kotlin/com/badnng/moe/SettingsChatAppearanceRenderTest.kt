package com.badnng.moe

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.badnng.moe.chat.ChatItem
import com.badnng.moe.chat.ChatMessage
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.chat.ChatToken
import com.badnng.moe.chat.MessageEntity
import com.badnng.moe.chat.MessageEntityKind
import com.badnng.moe.chat.MessageReaction
import com.badnng.moe.chat.RichMessageText
import com.badnng.moe.settings.SettingsSnapshot
import com.badnng.moe.settings.SettingsToken
import com.badnng.moe.status.AuthorizationPhase
import com.badnng.moe.status.ClientStatus
import com.badnng.moe.status.ConnectionPhase
import com.badnng.moe.status.EnginePhase
import com.badnng.moe.status.ProxyStatus
import com.badnng.moe.status.RuntimeSnapshot
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/** Native Miuix tone generation and real message/control consumers, with synthetic content only. */
class SettingsChatAppearanceRenderTest {
    @Test
    fun sendModesExposeExclusiveRadioSelectionAndUpdateTheNewlineHint() {
        var preferences by mutableStateOf(SettingsPreferences())
        val theme = SettingsThemeCoordinator(preferences.themeStatePreferences(), systemDark = false)
        val enter = "按 Enter 键发送消息"
        val ctrlEnter = "按 Ctrl+Enter 键发送消息"
        ComposePixelScene(540, 1300) {
            val controller = rememberSettingsThemeController(ColorSchemeMode.Light, SettingsAccentColor.DEFAULT, false)
            MiuixTheme(controller = controller) {
                SettingsChatPage(preferences, { preferences = it }, themeCoordinator = theme,
                    themeOwner = { true }, onSaveTheme = { true })
            }
        }.use { scene ->
            fun selected(label: String, expected: Boolean): Rect = assertNotNull(scene.semanticsBounds {
                it.getOrNull(SemanticsProperties.Role) == Role.RadioButton &&
                    it.getOrNull(SemanticsProperties.Selected) == expected &&
                    it.getOrNull(SemanticsProperties.Text).orEmpty().any { value -> value.text == label }
            }.singleOrNull(), label)
            scene.settledFrame()
            selected(enter, true)
            scene.textBounds("按 Shift+Enter 换行。")
            scene.click(selected(ctrlEnter, false))
            scene.settledFrame()
            assertEquals(SettingsSendKey.CTRL_ENTER, preferences.sendKey)
            selected(ctrlEnter, true)
            scene.textBounds("按 Enter 或 Shift+Enter 换行。")
            scene.click(selected(enter, false))
            scene.settledFrame()
            assertEquals(SettingsSendKey.ENTER, preferences.sendKey)
            selected(enter, true)
            selected(ctrlEnter, false)
        }
    }

    @Test
    fun centeredGuideFitsBothThemesAndDensitiesAndRetainsTheTipWhenClosed() {
        for (dark in listOf(false, true)) for (density in listOf(1f, 1.25f)) {
            val guide = AppearanceGuideState()
            var openedSettings = 0
            val actions = AppearanceGuideActions(guide, { true }, {}, {}) { openedSettings++ }
            guideScene(640, 640, density, dark, actions).use { scene ->
                val frame = scene.settledFrame()
                val card = scene.appearanceCard()
                val previous = scene.appearanceAction("Previous Tip")
                val next = scene.appearanceAction("Next Tip")
                val close = scene.appearanceAction("Close tips")
                assertTrue(abs(card.width / density - 340f) < 1f)
                assertTrue(abs(card.center.x - frame.width / 2f) <= 1f)
                assertTrue(previous.top > card.bottom && next.top > card.bottom && previous.right < next.left)
                assertTrue(close.right < frame.width && close.bottom < card.top)
                val minimalist = scene.appearanceAction("Minimalist")
                val colorful = scene.appearanceAction("Colorful")
                assertTrue(card.left < minimalist.left && minimalist.right < colorful.left && colorful.right < card.right)
                assertTrue(scene.isAppearanceChoiceSelected("Colorful"))
                assertNotEquals(frame[card.center.x.roundToInt(), card.top.roundToInt() + 3], frame[20, 20])
                frame.save("appearance-guide-$dark-$density")
                scene.click(next)
                scene.settledFrame()
                assertEquals("Chat Folders", guide.title)
                scene.click(scene.appearanceAction("Close tips"))
                scene.settledFrame()
                assertFalse(guide.visible)
                scene.click(scene.appearanceAction("Show tips"))
                scene.settledFrame()
                assertEquals("Chat Folders", guide.title)
                scene.click(scene.appearanceAction("Previous Tip"))
                scene.settledFrame()
                scene.click(scene.appearanceAction("Open Appearance settings"))
                scene.settledFrame()
                assertEquals(1, openedSettings)
            }
        }
    }

    @Test
    fun lowGuideCanScrollToTheActionsWhileCloseStaysAtTheTop() {
        val guide = AppearanceGuideState()
        val actions = AppearanceGuideActions(guide, { true }, {}, {}, {})
        guideScene(276, 240, 1.25f, true, actions).use { scene ->
            val initial = scene.settledFrame()
            val close = scene.appearanceAction("Close tips")
            fun visibleNext() = scene.appearanceActions("Next Tip").firstOrNull { it.height >= 43f && it.bottom < initial.height }
            assertEquals(null, visibleNext())
            repeat(4) {
                if (visibleNext() == null) {
                    scene.scrollAt(initial.width / 2f, initial.height * .7f, deltaY = 12f)
                    scene.settledFrame()
                }
            }
            val next = assertNotNull(visibleNext())
            assertEquals(close, scene.appearanceAction("Close tips"))
            scene.click(next)
            scene.settledFrame()
            assertEquals("Chat Folders", guide.title)
        }
    }

    @Test
    fun actualWorkspaceSavesThreeWayThemeAndChatModeAndLinksToAppearanceSettings() {
        val store = object : SettingsPreferencesAccess {
            var saved = SettingsPreferences()
            override fun load() = saved
            override fun save(preferences: SettingsPreferences): Boolean {
                saved = preferences
                return true
            }
        }
        val system = object : SettingsSystemThemeObservation {
            @Composable override fun current(): Boolean? = false
        }
        val chat = ChatItem(7, "Synthetic appearance test")
        var chats by mutableStateOf(ChatSnapshot(enabled = true, token = ChatToken(2, 1, null),
            items = persistentListOf(chat), knownChats = persistentListOf(chat), listEnd = true, historyEnd = true))
        ComposePixelScene(1_180, 760) {
            CompositionLocalProvider(LocalSettingsPreferencesAccess provides store, LocalSettingsSystemThemeObservation provides system) {
                App(
                    runtime = RuntimeSnapshot(configPath = "synthetic-appearance", generation = 2, clientActive = true,
                        status = ClientStatus(EnginePhase.INITIALIZED, AuthorizationPhase.READY, ConnectionPhase.READY),
                        proxy = ProxyStatus.DIRECT, chats = chats,
                        settings = SettingsSnapshot(token = SettingsToken(2), enabled = true)),
                    persistUiPreferences = false,
                    windowFocused = true,
                )
            }
        }.use { scene ->
            scene.settledFrame()
            assertTrue(scene.isAppearanceChoiceSelected("System"))
            for ((label, mode) in listOf("Light" to ColorSchemeMode.Light, "Dark" to ColorSchemeMode.Dark,
                "System" to ColorSchemeMode.System)) {
                scene.click(scene.appearanceAction(label))
                scene.settledFrame()
                assertEquals(mode, store.saved.theme)
                assertTrue(scene.isAppearanceChoiceSelected(label))
            }
            scene.click(scene.appearanceAction("Minimalist"))
            scene.settledFrame()
            assertEquals(SettingsChatMode.MINIMALIST, store.saved.chatMode)
            assertTrue(scene.isAppearanceChoiceSelected("Minimalist"))
            scene.click(scene.appearanceAction("Open Appearance settings"))
            scene.settledFrame()
            scene.textBounds("聊天模式")
            assertTrue(scene.isAppearanceChoiceSelected("Minimalist"))
            scene.click(scene.appearanceAction("Colorful"))
            scene.settledFrame()
            assertEquals(SettingsChatMode.COLORFUL, store.saved.chatMode)
            scene.click(scene.appearanceAction("返回聊天"))
            scene.settledFrame()
            assertTrue(scene.isAppearanceChoiceSelected("Colorful"))
            scene.click(scene.appearanceAction("Close tips"))
            scene.settledFrame()
            chats = chats.copy(token = ChatToken(2, 2, chat.id), selected = chat)
            scene.settledFrame()
            chats = chats.copy(token = ChatToken(2, 3, null), selected = null)
            scene.settledFrame()
            scene.click(scene.appearanceAction("Show tips"))
            scene.settledFrame()
            assertTrue(scene.isAppearanceChoiceSelected("Colorful"))
        }
    }

    @Test
    fun defaultPaletteStaysExactAndEveryExplicitSeedUsesReadableNativeLightDarkAndSystemTones() {
        for ((mode, dark) in listOf(ColorSchemeMode.Light to false, ColorSchemeMode.Dark to true,
            ColorSchemeMode.System to false, ColorSchemeMode.System to true)) {
            for (accent in SettingsAccentColor.entries) {
                var observed: Palette? = null
                var controllerMode: ColorSchemeMode? = null
                ComposePixelScene(200, 100) {
                    val controller = rememberSettingsThemeController(mode, accent, systemDark = dark)
                    MiuixTheme(controller = controller) {
                        val colors = MiuixTheme.colorScheme
                        SideEffect {
                            observed = Palette(colors.primary, colors.onPrimary, colors.surface, colors.onSurface)
                            controllerMode = controller.colorSchemeMode
                        }
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(colors.surface)
                            drawRect(colors.primary, size = androidx.compose.ui.geometry.Size(100f, size.height))
                        }
                    }
                }.use { scene ->
                    val frame = scene.settledFrame(3, 16)
                    val palette = assertNotNull(observed)
                    assertEquals(palette.primary.toArgb(), frame[20, 40])
                    assertEquals(palette.surface.toArgb(), frame[150, 40])
                    if (accent == SettingsAccentColor.DEFAULT) {
                        val original = if (dark) darkColorScheme() else lightColorScheme()
                        assertEquals(original.primary, palette.primary)
                        assertEquals(original.onPrimary, palette.onPrimary)
                        assertEquals(original.surface, palette.surface)
                        assertEquals(original.onSurface, palette.onSurface)
                        assertEquals(mode, controllerMode)
                    } else {
                        val nativeMode = when (mode) {
                            ColorSchemeMode.Light -> ColorSchemeMode.MonetLight
                            ColorSchemeMode.Dark -> ColorSchemeMode.MonetDark
                            else -> ColorSchemeMode.MonetSystem
                        }
                        assertEquals(nativeMode, controllerMode)
                        assertTrue(contrast(palette.primary, palette.onPrimary) >= 4.5f,
                            "The native on-accent pair must remain readable: $mode/$dark/$accent/$palette")
                    }
                    assertTrue(contrast(palette.surface, palette.onSurface) >= 4.5f)
                }
            }
        }
    }

    @Test
    fun selectingAccentRepaintsRealNativeLinkSendAndReactionConsumersWithoutChangingTextGeometryOrDraft() {
        for ((mode, density) in listOf(ColorSchemeMode.Light to 1f, ColorSchemeMode.Dark to 1.25f)) {
            val fixture = Fixture(mode, density)
            fixture.scene().use { scene ->
                val before = scene.settledFrame()
                val initialPalette = fixture.palette
                val bodyBefore = scene.bodyLayout()
                val bodyBounds = scene.textBounds(MESSAGE_TEXT)
                val metadataBefore = scene.textBounds(messageClock(MESSAGE.date))
                val composerBefore = scene.actualDraft()
                assertEquals(DRAFT_TEXT, composerBefore.first.text)
                assertEquals(TextRange(2, 10), composerBefore.second)
                assertTrue(before.countColor(scene.description("发送消息"), initialPalette.primary) > 5)

                scene.click(scene.description("强调色 绿色"))
                val green = scene.settledFrame(12, 64)
                assertEquals(SettingsAccentColor.GREEN, fixture.preferences.accentColor)
                assertNotEquals(initialPalette.primary, fixture.palette.primary)
                assertLinkUses(body = scene.bodyLayout(), accent = fixture.palette.primary)
                assertTrue(green.countColor(scene.description("发送消息"), fixture.palette.primary) > 5,
                    "The actual composer send artwork must consume the new native primary color.")
                assertTrue(green.countColor(scene.description("👍 3 条回应"),
                    reactionSelectedSurface(fixture.palette.primary, fixture.palette.onPrimary)) > 20,
                    "An already selected native reaction must consume its new readable accent surface.")
                assertEquals(bodyBounds, scene.textBounds(MESSAGE_TEXT))
                assertEquals(metadataBefore, scene.textBounds(messageClock(MESSAGE.date)))
                assertEquals(bodyBefore.layoutInput.text.text, scene.bodyLayout().layoutInput.text.text)
                assertEquals(bodyBefore.layoutInput.style.fontSize, scene.bodyLayout().layoutInput.style.fontSize)
                assertEquals(13f, scene.bodyLayout().layoutInput.style.fontSize.value)
                assertEquals(composerBefore, scene.actualDraft(),
                    "Changing colors cannot rewrite rich draft content or its selection.")
                green.save("accent-green-${mode.name.lowercase()}-$density")

                scene.click(scene.description("强调色 紫色"))
                scene.settledFrame(12, 64)
                assertEquals(SettingsAccentColor.PURPLE, fixture.preferences.accentColor)
                assertLinkUses(scene.bodyLayout(), fixture.palette.primary)
                assertEquals(composerBefore, scene.actualDraft())
                scene.click(scene.description("强调色 默认"))
                val restored = scene.settledFrame(12, 64)
                assertEquals(SettingsAccentColor.DEFAULT, fixture.preferences.accentColor)
                assertEquals(initialPalette, fixture.palette)
                assertEquals(bodyBounds, scene.textBounds(MESSAGE_TEXT))
                assertEquals(metadataBefore, scene.textBounds(messageClock(MESSAGE.date)))
                assertTrue(restored.countColor(scene.description("发送消息"), initialPalette.primary) > 5)
                assertTrue(fixture.sent.isEmpty())
            }
        }
    }

    @Test
    fun rejectedPersistenceAndInactiveControlsCannotClaimOrDispatchANewAccent() {
        val fixture = Fixture(ColorSchemeMode.Light, 1f)
        fixture.scene().use { scene ->
            val before = scene.settledFrame()
            val original = fixture.palette
            fixture.acceptChanges = false
            scene.click(scene.description("强调色 金色"))
            scene.settledFrame()
            assertEquals(listOf(SettingsAccentColor.GOLD), fixture.requests.map { it.accentColor })
            assertEquals(SettingsAccentColor.DEFAULT, fixture.preferences.accentColor)
            assertEquals(original, fixture.palette)
            assertTrue(before.countColor(scene.description("发送消息"), original.primary) > 5)
            fixture.acceptChanges = true
            fixture.enabled = false
            scene.settledFrame()
            scene.click(scene.description("强调色 绿色"))
            scene.settledFrame()
            assertEquals(1, fixture.requests.size)
            assertEquals(original, fixture.palette)
            assertTrue(fixture.sent.isEmpty())
        }
    }

    private data class Palette(val primary: Color, val onPrimary: Color, val surface: Color, val onSurface: Color)

    private class Fixture(mode: ColorSchemeMode, val density: Float) {
        var preferences by mutableStateOf(SettingsPreferences(theme = mode))
        var enabled by mutableStateOf(true)
        var acceptChanges = true
        val requests = CopyOnWriteArrayList<SettingsPreferences>()
        val sent = CopyOnWriteArrayList<Unit>()
        var palette = Palette(Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified)
        var draft by mutableStateOf(RichMessageText(DRAFT_TEXT,
            listOf(MessageEntity(0, 9, MessageEntityKind.BOLD))).editorValue(TextRange(2, 10)))
        private val chat = ChatItem(10, "Synthetic appearance", canSendStickers = false)
        private val snapshot = ChatSnapshot(enabled = true, token = ChatToken(1, 1, 10), selected = chat,
            messages = persistentListOf(MESSAGE), historyEnd = true)

        fun scene() = ComposePixelScene((1_180 * density).roundToInt(), (800 * density).roundToInt()) {
            CompositionLocalProvider(LocalDensity provides Density(density),
                LocalSettingsPreferences provides preferences,
                LocalDesktopChatLayout provides desktopChatLayout(1_180.dp, 800.dp)) {
                val controller = rememberSettingsThemeController(preferences.theme, preferences.accentColor)
                MiuixTheme(controller = controller) {
                    val colors = MiuixTheme.colorScheme
                    SideEffect { palette = Palette(colors.primary, colors.onPrimary, colors.surface, colors.onSurface) }
                    Row(Modifier.fillMaxSize().background(colors.surface)) {
                        Column(Modifier.width(320.dp)) {
                            SettingsAccentColorControls(preferences, { next ->
                                requests += next
                                if (acceptChanges) preferences = next
                            }, enabled = enabled)
                        }
                        Column(Modifier.weight(1f)) {
                            ConversationPane(snapshot = snapshot, chat = chat, draft = draft, onDraft = { draft = it },
                                onBack = null, onLoadOlder = {}, onSend = { sent += Unit }, onRetry = {}, onMarkRead = {},
                                features = ChatFeatureActions(), active = false, onSearch = {}, onSearchSender = {},
                                onAdmins = {}, onInfo = {}, showInfoButton = false, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }

    private fun ComposePixelScene.description(label: String): Rect = assertNotNull(semanticsBounds {
        label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.filter { it.width > 0f && it.height > 0f }.singleOrNull(), "Missing actual appearance consumer: $label")

    private fun ComposePixelScene.textBounds(text: String): Rect = assertNotNull(unmergedSemanticsBounds {
        it.getOrNull(SemanticsProperties.Text).orEmpty().any { value -> value.text == text }
    }.filter { it.width > 0f && it.height > 0f }.singleOrNull(), text)

    private fun ComposePixelScene.bodyLayout(): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        unmergedSemanticsBounds {
            val match = it.getOrNull(SemanticsProperties.Text).orEmpty().any { value -> value.text == MESSAGE_TEXT }
            if (match) it.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            false
        }
        return assertNotNull(layouts.singleOrNull(), "The actual native rich body must expose one measured paragraph.")
    }

    private fun ComposePixelScene.actualDraft(): Pair<AnnotatedString, TextRange> {
        val values = mutableListOf<Pair<AnnotatedString, TextRange>>()
        unmergedSemanticsBounds {
            val text = it.getOrNull(SemanticsProperties.EditableText)
            val selection = it.getOrNull(SemanticsProperties.TextSelectionRange)
            if (text != null && selection != null) values += text to selection
            false
        }
        return assertNotNull(values.singleOrNull())
    }

    private fun assertLinkUses(body: TextLayoutResult, accent: Color) {
        assertEquals(MESSAGE_TEXT, body.layoutInput.text.text)
        assertTrue(body.layoutInput.text.spanStyles.any { it.start == 0 && it.end == MESSAGE_TEXT.length && it.item.color == accent },
            "The real native TEXT_URL entity must retain its range and use the current Miuix accent.")
        assertEquals(MESSAGE_TEXT.length, body.getLineEnd(body.lineCount - 1))
    }

    private fun ComposePixelScene.click(bounds: Rect) {
        moveTo(bounds.center.x, bounds.center.y)
        pressAt(bounds.center.x, bounds.center.y)
        releaseAt(bounds.center.x, bounds.center.y)
    }

    private fun ComposePixelScene.appearanceCard(): Rect =
        assertNotNull(semanticsBounds { it.getOrNull(SemanticsProperties.TestTag) == "appearance-guide" }.singleOrNull())

    private fun ComposePixelScene.appearanceAction(label: String): Rect =
        assertNotNull(appearanceActions(label).firstOrNull { it.width > 0 && it.height > 0 }, label)

    private fun ComposePixelScene.appearanceActions(label: String): List<Rect> = semanticsBounds {
        it.getOrNull(SemanticsActions.OnClick) != null && (label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label })
    }

    private fun ComposePixelScene.isAppearanceChoiceSelected(label: String): Boolean = semanticsBounds {
        it.getOrNull(SemanticsProperties.Selected) == true && (label in it.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
            it.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label })
    }.any { it.width > 0 && it.height > 0 }

    private fun guideScene(width: Int, height: Int, density: Float, dark: Boolean, actions: AppearanceGuideActions) =
        ComposePixelScene((width * density).roundToInt(), (height * density).roundToInt()) {
            val controller = rememberSettingsThemeController(ColorSchemeMode.System, SettingsAccentColor.DEFAULT, dark)
            CompositionLocalProvider(LocalDensity provides Density(density), LocalWorkspaceAppearanceActions provides actions) {
                MiuixTheme(controller = controller) {
                    val backdrop = rememberChatWallpaperBackdrop()
                    CompositionLocalProvider(LocalWorkspaceWallpaperBackdrop provides backdrop) {
                        Box(Modifier.fillMaxSize()) {
                            BuiltInConversationWallpaper(dark, Modifier.matchParentSize().chatBackdropSource(backdrop),
                                ConversationWallpaperArtwork.WORKSPACE)
                            EmptyConversationAppearance(darkTheme = dark, onOpenAppearance = {})
                        }
                    }
                }
            }
        }

    private fun ComposePixelFrame.countColor(rect: Rect, color: Color): Int {
        val target = color.toArgb()
        var found = 0
        for (y in max(0, floor(rect.top).toInt()) until min(height, ceil(rect.bottom).toInt()))
            for (x in max(0, floor(rect.left).toInt()) until min(width, ceil(rect.right).toInt())) {
                val pixel = this[x, y]
                if (pixel ushr 24 >= 240 && abs((pixel ushr 16 and 255) - (target ushr 16 and 255)) <= 8 &&
                    abs((pixel ushr 8 and 255) - (target ushr 8 and 255)) <= 8 && abs((pixel and 255) - (target and 255)) <= 8) found++
            }
        return found
    }

    private fun ComposePixelFrame.save(name: String) {
        val output = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until height) for (x in 0 until width) output.setRGB(x, y, this[x, y])
        val target = File("build/settings-workspace-validation/frames/$name.png")
        target.parentFile.mkdirs()
        assertTrue(ImageIO.write(output, "png", target))
    }

    private fun contrast(first: Color, second: Color): Float =
        (max(first.luminance(), second.luminance()) + .05f) / (min(first.luminance(), second.luminance()) + .05f)

    companion object {
        private const val MESSAGE_TEXT = "Native docs"
        private const val DRAFT_TEXT = "Preserved rich draft"
        private val MESSAGE = ChatMessage(101, 10, outgoing = true, date = 1_700_000_000, text = MESSAGE_TEXT,
            canBeSaved = true, entities = persistentListOf(MessageEntity(0, MESSAGE_TEXT.length, MessageEntityKind.TEXT_URL,
                "https://example.invalid/native")), reactions = persistentListOf(MessageReaction("👍", 3, isChosen = true)))
    }
}
