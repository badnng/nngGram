package com.badnng.moe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsPowerPage(
    preferences: SettingsPreferences,
    onPreferences: (SettingsPreferences) -> Unit,
) {
    val active = LocalSettingsPageActive.current
    var picker by remember(active, preferences.playStickerPickerAnimations) {
        mutableStateOf(preferences.playStickerPickerAnimations)
    }
    var chat by remember(active, preferences.playChatStickerAnimations) {
        mutableStateOf(preferences.playChatStickerAnimations)
    }
    val changed = picker != preferences.playStickerPickerAnimations || chat != preferences.playChatStickerAnimations
    SettingsPageRows {
        group("sticker-power", "贴纸动画", listOf(
            settingsListToggle("picker", "贴纸面板动画", picker, active) { picker = it },
            settingsListToggle("chat", "聊天贴纸动画", chat, active) { chat = it },
        ))
        item("sticker-power:actions") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatButton("取消", Modifier.weight(1f), enabled = active && changed, onClick = {
                    picker = preferences.playStickerPickerAnimations
                    chat = preferences.playChatStickerAnimations
                })
                ChatButton("保存", Modifier.weight(1f), enabled = active && changed, primary = true, onClick = {
                    onPreferences(preferences.copy(playStickerPickerAnimations = picker, playChatStickerAnimations = chat))
                })
            }
        }
    }
}
