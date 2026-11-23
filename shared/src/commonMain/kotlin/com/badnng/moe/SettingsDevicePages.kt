package com.badnng.moe

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusable
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.badnng.moe.settings.*
import com.badnng.moe.status.ConnectionPhase
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.layout.DialogDefaults

/** Optional offline observer of the actual callbacks passed to the send-key rows. */
internal class SettingsSendKeyCallbacks(val enter: () -> Unit, val ctrlEnter: () -> Unit)
internal val LocalSettingsSendKeyCallbacks = staticCompositionLocalOf<((SettingsSendKeyCallbacks) -> Unit)?> { null }

@Composable
internal fun SettingsChatPage(preferences: SettingsPreferences, onPreferences: (SettingsPreferences) -> Unit,
    onSaveFont: (SettingsChatFont) -> Boolean = { false },
    fontEditor: SettingsFontEditorSession = remember { SettingsFontEditorSession() },
    themeCoordinator: SettingsThemeCoordinator,
    themeOwner: () -> Boolean,
    onSaveTheme: (SettingsThemePreferences) -> Boolean,
) {
    val enter: () -> Unit = { onPreferences(preferences.copy(sendKey = SettingsSendKey.ENTER)) }
    val ctrlEnter: () -> Unit = { onPreferences(preferences.copy(sendKey = SettingsSendKey.CTRL_ENTER)) }
    val sendKeyObserver = LocalSettingsSendKeyCallbacks.current
    SideEffect { sendKeyObserver?.invoke(SettingsSendKeyCallbacks(enter, ctrlEnter)) }
    val active = LocalSettingsPageActive.current
    val localWallpaper = settingsLocalWallpaperRows(themeOwner)
    val fontRows = settingsFontRows(preferences, onSaveFont, active, fontEditor)
    val translationForm = settingsChatTranslationForm(preferences.translation) {
        if (active) onPreferences(preferences.copy(translation = it))
    }
    SettingsPageRows {
        group("theme", "主题", settingsSystemThemeRows(themeCoordinator, themeOwner, onSaveTheme, active))
        item("chat-mode") { SettingsChatModeControls(preferences.chatMode) {
            if (active) onPreferences(preferences.copy(chatMode = it))
        } }
        fontRows()
        item("accent-color") { SettingsAccentColorControls(preferences, onPreferences) }
        group("wallpaper", "聊天壁纸", listOf("跟随主题" to SettingsWallpaper.AUTOMATIC, "白天" to SettingsWallpaper.DAY,
            "夜间" to SettingsWallpaper.NIGHT).map { (label, wallpaper) ->
            settingsListRow(wallpaper.name, label, if (preferences.wallpaper == wallpaper) "已选中" else null, enabled = active) {
                onPreferences(preferences.copy(wallpaper = wallpaper))
            }
        })
        group("local-wallpaper", "本地壁纸", localWallpaper)
        group("stickers-and-emoji", "贴纸和表情符号", listOf(
            settingsListToggle("loop", "循环播放动态贴纸", preferences.stickerLoop, active) {
                onPreferences(preferences.copy(stickerLoop = it))
            },
        ))
        group("messages", "消息", listOf(
            SettingsListRow("enter", active) {
                SettingsAccountChoice("按 Enter 键发送消息", preferences.sendKey == SettingsSendKey.ENTER, active, enter)
            },
            SettingsListRow("ctrl-enter", active) {
                SettingsAccountChoice("按 Ctrl+Enter 键发送消息", preferences.sendKey == SettingsSendKey.CTRL_ENTER, active, ctrlEnter)
            },
            settingsListRow("newline", "换行", summary = when (preferences.sendKey) {
                SettingsSendKey.ENTER -> "按 Shift+Enter 换行。"
                SettingsSendKey.CTRL_ENTER -> "按 Enter 或 Shift+Enter 换行。"
            }),
        ))
        item("chat-translation") { SettingsGroup("群组翻译", translationForm) }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsAdvancedPage(snapshot: SettingsSnapshot, actions: SettingsActions, onOpenConfig: () -> Unit,
    connection: ConnectionPhase = ConnectionPhase.UNKNOWN,
    proxyChecksOwner: SettingsProxyChecksPageOwner = remember { SettingsProxyChecksPageOwner() },
    storageOwner: SettingsStoragePageOwner = remember { SettingsStoragePageOwner() },
    proxyNavigationRevision: Long = 0L,
    mediaRows: SettingsRows.() -> Unit = {},
    runtimeRows: SettingsRows.() -> Unit = {},
) {
    val pageActive = LocalSettingsPageActive.current
    val proxyChecksToken = rememberSettingsProxyChecksToken(snapshot, actions.proxyChecks, proxyChecksOwner,
        pageActive, proxyNavigationRevision)
    val proxyCheckRows = remember(snapshot.proxyChecks, snapshot.proxies, snapshot.token, proxyChecksToken) {
        settingsProxyCheckRows(snapshot, proxyChecksToken)
    }
    val loaded = SettingsSection.ADVANCED in snapshot.loaded
    val available = pageActive && snapshot.enabled && loaded && SettingsSection.ADVANCED !in snapshot.loading && SettingsSection.ADVANCED !in snapshot.saving
    // Capture the concrete visit that produced these callbacks. A retired button or
    // dialog cannot submit on behalf of a later visit with the same settings token.
    val proxyPage = proxyChecksOwner.current
    val ownsProxyPage = { proxyChecksOwner.owns(proxyPage) }
    val canWriteProxy = { available && ownsProxyPage() }
    var confirmRemoval by remember(snapshot.token.generation) { mutableStateOf<SettingsProxy?>(null) }
    var addingProxy by remember(snapshot.token.generation) { mutableStateOf(false) }
    var server by remember(snapshot.token.generation) { mutableStateOf(TextFieldValue()) }
    var port by remember(snapshot.token.generation) { mutableStateOf(TextFieldValue()) }
    var username by remember(snapshot.token.generation) { mutableStateOf(TextFieldValue()) }
    var password by remember(snapshot.token.generation) { mutableStateOf(TextFieldValue()) }
    var secret by remember(snapshot.token.generation) { mutableStateOf(TextFieldValue()) }
    var type by remember(snapshot.token.generation) { mutableStateOf(SettingsProxyType.SOCKS5) }
    var proxySaveBaseline by remember(snapshot.token.generation) { mutableStateOf<Long?>(null) }
    fun currentProxyDraft(): SettingsProxyDraft? {
        val host = server.text.trim()
        val number = port.text.toIntOrNull() ?: return null
        if (!addingProxy || host.isEmpty() || number !in 1..65535 ||
            (type == SettingsProxyType.MTPROTO && secret.text.isBlank())) return null
        return SettingsProxyDraft(host, number, type, username.text, password.text, secret.text)
    }
    LaunchedEffect(snapshot.completedSaveRevision, snapshot.failedSaveRevision) {
        proxySaveBaseline?.let { baseline ->
            if ((snapshot.completedSaveRevision[SettingsSection.ADVANCED] ?: 0L) > baseline) {
                addingProxy = false
                username = TextFieldValue()
                password = TextFieldValue()
                secret = TextFieldValue()
                proxySaveBaseline = null
            } else if ((snapshot.failedSaveRevision[SettingsSection.ADVANCED] ?: 0L) > baseline) {
                proxySaveBaseline = null
            }
        }
    }
    val storageRows = settingsStorageRows(LocalSettingsStorageSnapshot.current, LocalSettingsStorageActions.current,
        storageOwner, proxyNavigationRevision)
    val downloadRows = settingsDownloadRows(snapshot.token.generation, LocalDownloadAccountDataPath.current)
    val proxyRows = remember(snapshot.proxies, proxyCheckRows) {
        val occurrences = mutableMapOf<Int, Int>()
        settingsProxyDisplayRows(snapshot.proxies, proxyCheckRows).map { row ->
            val occurrence = occurrences[row.proxy.id] ?: 0
            occurrences[row.proxy.id] = occurrence + 1
            "${row.proxy.id}:$occurrence" to row
        }
    }
    val selectableTypes = remember { SettingsProxyType.entries.filter { it != SettingsProxyType.WEB }.map { it to it.name } }
    SettingsProxySharingHost(snapshot, proxyPage, proxyChecksToken, available, ownsProxyPage) { sharing ->
        val connectionRows = buildList {
            add(settingsListRow("direct", "不使用代理",
                if (!loaded) "尚未读取" else if (snapshot.proxies.none { it.enabled }) "当前连接" else null,
                enabled = available) { if (canWriteProxy()) actions.enableProxy(snapshot.token, null) })
            proxyRows.forEach { (rowKey, row) ->
                val current = { canWriteProxy() && snapshot.proxies.getOrNull(row.index) == row.proxy }
                add(SettingsListRow(rowKey, available, animatePlacement = true) {
                    SettingsProxyRow(row, connection, available, current,
                        onEnable = { if (current()) actions.enableProxy(snapshot.token, row.proxy.id) }, share = sharing)
                })
                add(SettingsListRow("remove:$rowKey", available, animatePlacement = true) {
                    SettingsAction("删除 ${row.proxy.server}:${row.proxy.port}", available, destructive = true) {
                        if (current()) confirmRemoval = row.proxy
                    }
                })
            }
            add(settingsListAction("share", "分享代理列表", sharing.canShareList) { sharing.shareList() })
            add(SettingsListRow("share-note", false) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    SettingsNote("包含所有可分享代理，包括此处未显示的代理；链接可能包含代理登录信息。")
                }
            })
            add(settingsListAction("add", if (addingProxy) "取消添加" else "添加代理", available) {
                if (canWriteProxy()) addingProxy = !addingProxy
            })
        }
        SettingsPageRows {
            group("advanced:storage", "数据与存储", listOf(snapshot.storage?.let { storage ->
                settingsListRow("cache", "本地媒体缓存", formatSettingsBytes(storage.totalSize), "近似统计 · ${storage.totalCount} 个文件")
            } ?: settingsListRow("cache", "缓存管理", summary = "打开此分类时读取实际缓存统计。")))
            storageRows()
            downloadRows()
            mediaRows()
            group("advanced:proxies", "连接类型", connectionRows.map { row ->
                row.copy(content = {
                    ProxyListShortcutTarget(pageActive, { !addingProxy && canWriteProxy() }, sharing, row.content)
                })
            })
            if (addingProxy) {
                item("advanced:proxy-type") {
                    ChatSingleChoiceRow("代理类型", selectableTypes, type, { if (canWriteProxy()) type = it }, enabled = available)
                }
                item("advanced:proxy-server") { TextField(server, { server = it }, label = "服务器", modifier = Modifier.fillMaxWidth(), enabled = available, singleLine = true) }
                item("advanced:proxy-port") { TextField(port, { port = it }, label = "端口", modifier = Modifier.fillMaxWidth(), enabled = available, singleLine = true) }
                if (type == SettingsProxyType.MTPROTO) {
                    item("advanced:proxy-secret") {
                        TextField(secret, { secret = it }, label = "密钥", modifier = Modifier.fillMaxWidth(), enabled = available,
                            visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    }
                } else {
                    item("advanced:proxy-username") {
                        TextField(username, { username = it }, label = "用户名（可选）", modifier = Modifier.fillMaxWidth(), enabled = available, singleLine = true)
                    }
                    item("advanced:proxy-password") {
                        TextField(password, { password = it }, label = "密码（可选）", modifier = Modifier.fillMaxWidth(), enabled = available,
                            visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    }
                }
                item("advanced:proxy-save") {
                    ChatButton("保存代理", enabled = available && currentProxyDraft() != null, primary = true) {
                        if (canWriteProxy()) currentProxyDraft()?.let { draft ->
                            proxySaveBaseline = snapshot.startedSaveRevision[SettingsSection.ADVANCED] ?: 0L
                            actions.addProxy(snapshot.token, draft)
                        }
                    }
                }
            }
            group("advanced:config", "本地配置", listOf(settingsListAction("open", "打开配置文件", onClick = onOpenConfig)))
            runtimeRows()
            overlay("advanced:remove-confirmation") { LocalSettingsSecurityConfirmationHost.current.Content(pageActive && confirmRemoval != null,
                title = "删除代理", summary = null, maxWidth = DialogDefaults.MaxWidth,
                onDismissRequest = { if (ownsProxyPage()) confirmRemoval = null }) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SettingsNote("删除选中的代理配置？")
                    ChatButton("取消", onClick = { if (ownsProxyPage()) confirmRemoval = null })
                    ChatButton("删除", enabled = available, onClick = {
                        if (canWriteProxy()) {
                            val target = confirmRemoval
                            confirmRemoval = null
                            if (target != null && snapshot.proxies.any { it == target }) actions.removeProxy(snapshot.token, target.id)
                        }
                    })
                }
            } }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ProxyListShortcutTarget(active: Boolean, ownsShortcut: () -> Boolean, sharing: SettingsProxySharingCallbacks,
    content: @Composable () -> Unit) {
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxWidth().focusRequester(focus)
        .onPointerEvent(PointerEventType.Release, pass = PointerEventPass.Final) {
            if (ownsShortcut()) focus.requestFocus()
        }.onPreviewKeyEvent { event ->
            if (ownsShortcut() && sharing.canShareList && event.key == Key.C && event.isCtrlPressed &&
                !event.isAltPressed && !event.isShiftPressed && !event.isMetaPressed) {
                if (event.type == KeyEventType.KeyUp) sharing.shareList()
                true
            } else false
        }.focusable(enabled = active)) { content() }
}

internal fun formatSettingsBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "${bytes / 1_073_741_824L}.${bytes % 1_073_741_824L * 10 / 1_073_741_824L} GB"
    bytes >= 1_048_576L -> "${bytes / 1_048_576L}.${bytes % 1_048_576L * 10 / 1_048_576L} MB"
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}
