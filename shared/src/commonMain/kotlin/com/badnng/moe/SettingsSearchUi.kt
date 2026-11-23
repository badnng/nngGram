package com.badnng.moe

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal data class SettingsSearchEntry(
    val destination: SettingsDestination,
    val title: String,
    val rowKey: String? = null,
    val keywords: String = "",
) {
    val breadcrumb: String
        get() = if (rowKey == null) "设置" else "设置 > ${destination.title}"
}

private val SearchableCategories = listOf(
    SettingsDestination.PROFILE, SettingsDestination.NOTIFICATIONS, SettingsDestination.PRIVACY,
    SettingsDestination.CHAT, SettingsDestination.FOLDERS, SettingsDestination.ADVANCED, SettingsDestination.POWER,
    SettingsDestination.HELP,
)

private val SettingsSearchIndex = SearchableCategories.map { SettingsSearchEntry(it, it.title) } + listOf(
    SettingsSearchEntry(SettingsDestination.NOTIFICATIONS, "此设备", "notifications:device:heading", "桌面通知 声音 闪烁"),
    SettingsSearchEntry(SettingsDestination.NOTIFICATIONS, "未读计数", "notifications:unread:heading", "未读消息 角标"),
    SettingsSearchEntry(SettingsDestination.PRIVACY, "两步验证", "privacy-security:password", "安全 密码"),
    SettingsSearchEntry(SettingsDestination.PRIVACY, "已登录设备", "privacy-security:sessions", "会话 设备"),
    SettingsSearchEntry(SettingsDestination.PRIVACY, "已连接网站", "privacy-security:websites", "网站"),
    SettingsSearchEntry(SettingsDestination.PRIVACY, "黑名单", "privacy-security:blocked", "屏蔽 封锁"),
    SettingsSearchEntry(SettingsDestination.PRIVACY, "本地密码", "privacy-security:local-lock", "安全 自动锁"),
    SettingsSearchEntry(SettingsDestination.PRIVACY, "新聊天自动删除消息", "privacy-auto-delete:open", "自动删除 消息保留"),
    SettingsSearchEntry(SettingsDestination.CHAT, "主题", "theme:heading", "外观 深色 浅色"),
    SettingsSearchEntry(SettingsDestination.CHAT, "字体", "font:heading", "字体大小 字体家族"),
    SettingsSearchEntry(SettingsDestination.CHAT, "聊天壁纸", "wallpaper:heading", "聊天背景"),
    SettingsSearchEntry(SettingsDestination.CHAT, "本地壁纸", "local-wallpaper:heading", "自定义壁纸 导入图片"),
    SettingsSearchEntry(SettingsDestination.CHAT, "循环播放动态贴纸", "stickers-and-emoji:loop", "循环播放 动画贴纸"),
    SettingsSearchEntry(SettingsDestination.CHAT, "按 Enter 键发送消息", "messages:enter", "发送消息"),
    SettingsSearchEntry(SettingsDestination.CHAT, "按 Ctrl+Enter 键发送消息", "messages:ctrl-enter", "发送消息 ctrl enter"),
    SettingsSearchEntry(SettingsDestination.CHAT, "群组翻译", "chat-translation", "翻译"),
    SettingsSearchEntry(SettingsDestination.ADVANCED, "数据与存储", "advanced:storage:heading", "数据 存储 缓存"),
    SettingsSearchEntry(SettingsDestination.ADVANCED, "下载", "download:heading", "下载路径 保存"),
    SettingsSearchEntry(SettingsDestination.ADVANCED, "自动媒体", "auto-media:heading", "自动下载 自动播放"),
    SettingsSearchEntry(SettingsDestination.ADVANCED, "连接类型", "advanced:proxies:heading", "代理 网络 连接"),
    SettingsSearchEntry(SettingsDestination.POWER, "贴纸动画", "sticker-power:heading", "动画 节能"),
    SettingsSearchEntry(SettingsDestination.POWER, "贴纸面板动画", "sticker-power:picker", "面板贴纸 动态贴纸"),
    SettingsSearchEntry(SettingsDestination.POWER, "聊天贴纸动画", "sticker-power:chat", "消息贴纸 动态贴纸"),
    SettingsSearchEntry(SettingsDestination.HELP, "Telegram 常见问题", "help:faq", "faq 常见问题"),
    SettingsSearchEntry(SettingsDestination.HELP, "键盘快捷键", "shortcuts:heading", "快捷键 键盘"),
)

private val SettingsSearchWhitespace = Regex("\\s+")

internal fun settingsSearchResults(query: String, recent: List<SettingsSearchEntry> = emptyList()): List<SettingsSearchEntry> {
    val normalized = query.trim().lowercase()
    if (normalized.isEmpty()) return recent.ifEmpty { SettingsSearchIndex.filter { it.destination == SettingsDestination.HELP } }
    val terms = normalized.split(SettingsSearchWhitespace).distinct()
    return SettingsSearchIndex.mapNotNull { entry ->
        val index = "${entry.title} ${entry.keywords}".lowercase().split(SettingsSearchWhitespace)
        val matches = terms.count { term -> index.any { it.startsWith(term) } }
        val exactTitle = entry.title.lowercase().startsWith(normalized)
        if (matches == 0 && !exactTitle) null else Triple(entry, matches, exactTitle)
    }.sortedWith(compareByDescending<Triple<SettingsSearchEntry, Int, Boolean>> { it.second }
        .thenByDescending { it.third }
        .thenBy { it.first.rowKey != null }
        .thenBy { it.first.title })
        .map { it.first }
}

/** Keep the saved query separate from the visited setting, including during a width change. */
internal class SettingsSearchState {
    data class Origin(val destination: SettingsDestination, val detailOpen: Boolean)
    class Location(val entry: SettingsSearchEntry)
    private data class ScrollPosition(val item: Int, val offset: Int)

    private val originalScrolls = mutableMapOf<LazyListState, ScrollPosition>()

    var origin by mutableStateOf<Origin?>(null)
        private set
    var location by mutableStateOf<Location?>(null)
        private set
    var query by mutableStateOf(TextFieldValue())
        private set
    var focusRevision by mutableLongStateOf(0L)
        private set
    val scroll = LazyListState()
    val recent = mutableStateListOf<SettingsSearchEntry>()

    fun open(destination: SettingsDestination, detailOpen: Boolean) {
        if (origin == null) origin = Origin(destination, detailOpen)
        returnToResults()
    }

    fun updateQuery(value: TextFieldValue) {
        if (query.text != value.text) scroll.requestScrollToItem(0)
        query = value
    }

    fun visit(entry: SettingsSearchEntry, pageScroll: LazyListState) {
        originalScrolls.getOrPut(pageScroll) {
            ScrollPosition(pageScroll.firstVisibleItemIndex, pageScroll.firstVisibleItemScrollOffset)
        }
        recent.remove(entry)
        recent.add(0, entry)
        if (recent.size > 8) recent.removeAt(recent.lastIndex)
        query = query.copy(composition = null)
        location = Location(entry)
    }

    fun returnToResults() {
        location = null
        focusRevision++
    }

    fun close() {
        originalScrolls.forEach { (scroll, position) -> scroll.requestScrollToItem(position.item, position.offset) }
        originalScrolls.clear()
        origin = null
        location = null
        updateQuery(TextFieldValue())
        scroll.requestScrollToItem(0)
    }
}

internal fun isSettingsSearchShortcut(event: KeyEvent): Boolean =
    event.key == Key.F && !event.isAltPressed && !event.isShiftPressed &&
        if (desktopUsesCommandShortcuts) event.isMetaPressed && !event.isCtrlPressed
        else event.isCtrlPressed && !event.isMetaPressed

@Composable
internal fun SettingsSearchPane(
    state: SettingsSearchState,
    active: Boolean,
    onResult: (SettingsSearchEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val query = state.query
    val recent = state.recent.toList()
    val results = remember(query.text, recent) { settingsSearchResults(query.text, recent) }
    LaunchedEffect(active, state.focusRevision) {
        if (active && state.location == null) focus.requestFocus()
    }
    Column(modifier.fillMaxSize()) {
        TextField(query, state::updateQuery,
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                .focusRequester(focus).semantics { contentDescription = "搜索设置" },
            label = "搜索设置", useLabelAsPlaceholder = true, singleLine = true, enabled = active,
            cornerRadius = 16.dp, insideMargin = DpSize(12.dp, 10.dp),
            trailingIcon = if (active && query.text.isNotEmpty()) ({
                SearchFieldClearButton("清除设置搜索") {
                    state.updateQuery(TextFieldValue())
                    focus.requestFocus()
                }
            }) else null)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize().overScrollVertical(), state = state.scroll,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
                if (query.text.isBlank() && recent.isNotEmpty()) item("settings-search:recent") {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { SettingsNote("最近打开") }
                }
                if (results.isEmpty()) item("settings-search:empty") {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { SettingsNote("未找到匹配的设置。") }
                }
                items(results, key = { it.rowKey ?: it.destination.name }) { result ->
                    SettingsRow(result.title, summary = result.breadcrumb, enabled = active, onClick = { onResult(result) })
                }
            }
            WorkspaceScrollbar(state.scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}
