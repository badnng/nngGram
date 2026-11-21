package com.badnng.moe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.popup.WindowDropdownDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference

@Composable
internal fun <T : Any> ChatSingleChoiceRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var show by remember { mutableStateOf(false) }
    val allowed = enabled && options.isNotEmpty()
    LaunchedEffect(allowed) { if (!allowed) show = false }
    val currentOptions by rememberUpdatedState(options)
    val currentEnabled by rememberUpdatedState(allowed)
    val currentSelect by rememberUpdatedState(onSelect)
    val entry = remember(options, selected) {
        DropdownEntry(options.map { (value, label) ->
            DropdownItem(text = label, selected = value == selected, onClick = {
                if (currentEnabled && currentOptions.any { it.first == value }) currentSelect(value)
            })
        })
    }
    ArrowPreference(title = title, modifier = modifier.chatHandCursor(allowed),
        summary = options.firstOrNull { it.first == selected }?.second, enabled = allowed, holdDownState = show && allowed,
        onClick = { show = true })
    WindowDropdownDialog(entry = entry, title = title, dialogButtonString = "取消", show = show && allowed,
        onDismiss = { show = false }, onDismissFinished = {},
        dropdownColors = DropdownDefaults.dialogDropdownColors())
}

@Composable
internal fun ChatDialogButtons(
    confirmLabel: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    enabled: Boolean = true,
    canConfirm: Boolean = true,
    onReset: (() -> Unit)? = null,
    modified: Boolean = false,
    cancelLabel: String = "取消",
    canReset: Boolean = true,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onReset != null) {
            val resetEnabled = enabled && modified && canReset
            TextButton(if (modified) "还原" else "未修改", onClick = onReset, enabled = resetEnabled,
                modifier = Modifier.weight(1f).chatHandCursor(resetEnabled), minWidth = 0.dp, minHeight = 35.dp, cornerRadius = 15.dp)
        }
        TextButton(cancelLabel, onClick = onCancel, enabled = enabled,
            modifier = Modifier.weight(1f).chatHandCursor(enabled), minWidth = 0.dp, minHeight = 35.dp, cornerRadius = 15.dp)
        TextButton(confirmLabel, onClick = onConfirm, enabled = enabled && canConfirm,
            modifier = Modifier.weight(1f).chatHandCursor(enabled && canConfirm), minWidth = 0.dp, minHeight = 35.dp, cornerRadius = 15.dp,
            colors = ButtonDefaults.textButtonColorsPrimary())
    }
}
