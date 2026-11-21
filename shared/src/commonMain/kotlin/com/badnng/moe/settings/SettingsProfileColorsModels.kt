package com.badnng.moe.settings

import androidx.compose.runtime.Immutable
import com.badnng.moe.chat.StickerItem
import kotlinx.collections.immutable.ImmutableList

enum class SettingsProfileColorPart { NAME, PROFILE }

@Immutable
data class SettingsNameAccentColor(
    val id: Int, val builtInColorId: Int, val lightColors: ImmutableList<Int>, val darkColors: ImmutableList<Int>,
    val minimumChannelBoostLevel: Int = 0,
)

@Immutable
data class SettingsProfileAccentPalette(
    val paletteColors: ImmutableList<Int>, val backgroundColors: ImmutableList<Int>, val storyColors: ImmutableList<Int>,
)

@Immutable
data class SettingsProfileAccentColor(
    val id: Int, val light: SettingsProfileAccentPalette, val dark: SettingsProfileAccentPalette,
    val minimumSupergroupBoostLevel: Int = 0, val minimumChannelBoostLevel: Int = 0,
)

/** Null lists mean unknown, including before an early native update has been received. */
@Immutable
data class SettingsProfileColorsCatalog(
    val nameColors: ImmutableList<SettingsNameAccentColor>? = null,
    val availableNameColorIds: ImmutableList<Int>? = null,
    val profileColors: ImmutableList<SettingsProfileAccentColor>? = null,
    val availableProfileColorIds: ImmutableList<Int>? = null,
    val revision: Long = 0,
    val nameError: SettingsError? = null, val profileError: SettingsError? = null,
) {
    override fun toString() = "SettingsProfileColorsCatalog(<redacted>)"
}

@Immutable
data class SettingsUpgradedGiftColors(
    val id: Long, val modelCustomEmojiId: Long, val symbolCustomEmojiId: Long,
    val lightAccentColor: Int, val lightColors: ImmutableList<Int>,
    val darkAccentColor: Int, val darkColors: ImmutableList<Int>,
) {
    override fun toString() = "SettingsUpgradedGiftColors(<redacted>)"
}

@Immutable
data class SettingsProfileColorValue(val colorId: Int, val backgroundCustomEmojiId: Long = 0) {
    override fun toString() = "SettingsProfileColorValue(<redacted>)"
}

@Immutable
data class SettingsProfileColorsValues(
    val name: SettingsProfileColorValue,
    val profile: SettingsProfileColorValue,
    val gift: SettingsUpgradedGiftColors? = null,
) {
    fun value(part: SettingsProfileColorPart) = if (part == SettingsProfileColorPart.NAME) name else profile
    override fun toString() = "SettingsProfileColorsValues(<redacted>)"
}

/** Current known native state. A fresh GetMe may use TDLib's cache; this is not server CAS. */
@Immutable
data class SettingsProfileColorsData(
    val userId: Long, val premium: Boolean, val values: SettingsProfileColorsValues,
    val catalog: SettingsProfileColorsCatalog, val nativeRevision: Long = 0,
) {
    override fun toString() = "SettingsProfileColorsData(<redacted>)"
}

data class SettingsProfileColorMutationResult(
    val locallyAccepted: Boolean = false, val actual: SettingsProfileColorsData? = null,
    val error: SettingsError? = null,
) {
    override fun toString() = "SettingsProfileColorMutationResult(<redacted>, accepted=$locallyAccepted, error=$error)"
}

/** A real custom-emoji identity, never ordinary sticker-selector send permission. */
@Immutable
data class SettingsBackgroundEmoji(val customEmojiId: Long, val sticker: StickerItem, val needsRepainting: Boolean = false) {
    override fun toString() = "SettingsBackgroundEmoji(<redacted>)"
}
