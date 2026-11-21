package com.badnng.moe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.badnng.moe.chat.ChatFolderInfo
import com.badnng.moe.chat.ChatSnapshot
import com.badnng.moe.folders.*
import kotlin.random.Random
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal interface FolderSettingsPageLease { fun active(): Boolean; fun close() }
internal expect fun folderSettingsPageLease(): FolderSettingsPageLease

private class FolderOverviewPage(val lease: FolderSettingsPageLease, val generation: Long, val pageId: Long) {
    var token: FolderSettingsToken? = null
    fun owns(snapshot: FolderSettingsSnapshot): Boolean {
        if (!lease.active() || !snapshot.opened || snapshot.token.generation != generation || snapshot.token.pageId != pageId) return false
        return token?.let { it == snapshot.token } ?: true
    }
}

private data class FolderApplyConfirmation(val token: FolderSettingsToken, val draft: FolderOverviewDraft)

private data class FolderOverviewEntry(
    val entry: FolderDraftEntry,
    val label: String,
    val folder: ChatFolderInfo?,
    val removed: Boolean,
    val previous: FolderDraftEntry?,
    val next: FolderDraftEntry?,
)

/** The overview belongs to the native controller; leaving it only revokes work, never applies it. */
@Composable
internal fun FolderSettingsFollowupOverview(
    snapshot: ChatSnapshot, features: ChatFeatureActions, preferences: ChatFolderPreferences,
    onPreferencesChange: (ChatFolderPreferences) -> Unit, state: LazyListState, modifier: Modifier = Modifier,
) {
    val active = LocalSettingsPageActive.current
    val settings = snapshot.folderSettings
    val actions = features.folders
    val currentActions by rememberUpdatedState(actions)
    var page by remember(snapshot.token.generation) { mutableStateOf<FolderOverviewPage?>(null) }
    var confirmation by remember(snapshot.token.generation) { mutableStateOf<FolderApplyConfirmation?>(null) }
    var colorFolder by remember(snapshot.token.generation) { mutableStateOf<Int?>(null) }
    DisposableEffect(active, snapshot.token.generation) {
        val requested = FolderOverviewPage(folderSettingsPageLease(), snapshot.token.generation, Random.nextLong(1, Long.MAX_VALUE))
        page = requested
        if (active) actions.open(snapshot.token, requested.pageId, requested.lease::active) else requested.lease.close()
        onDispose {
            requested.lease.close()
            requested.token?.let { currentActions.close(it) }
            confirmation = null
            colorFolder = null
            if (page === requested) page = null
        }
    }
    val owner = page
    val owned = active && owner?.owns(settings) == true
    // Claim only the first owner published for this page's identity. An outgoing
    // composition must not close another page's subsequently published token.
    SideEffect { if (owned && owner?.token == null) owner?.token = settings.token }
    val draft = settings.draft
    val busy = settings.busy || settings.loading || snapshot.folderSaving
    val enabled = owned && !busy
    val editable = enabled && !settings.conflict && draft != null
    val dirty = draft?.dirty == true
    val independent = editable && !dirty
    val capability = settings.capabilities
    val premiumEditable = capability?.premium == true && snapshot.account?.isPremium != false
    val applyRequiresPremium = draft?.let { value -> value.order.filter {
        it !is FolderDraftEntry.Existing || it.id !in value.removed
    }.indexOf(FolderDraftEntry.Main) > 0 } == true
    val applyAllowed = !applyRequiresPremium || premiumEditable
    val effectiveCount = draft?.let { value -> value.order.count { it != FolderDraftEntry.Main &&
        (it !is FolderDraftEntry.Existing || it.id !in value.removed) } } ?: settings.nativeState.folders.size
    val capacity = capability?.folderLimit?.let { effectiveCount < it } == true
    val folders = draft?.source?.folders ?: settings.nativeState.folders
    val recommendations = remember(settings.recommendations) { settings.recommendations.associateBy { it.key } }
    val order = draft?.order.orEmpty()
    val removedIds = draft?.removed.orEmpty()
    val entries = remember(order, removedIds, folders, recommendations) {
        val foldersById = folders.associateBy { it.id }
        order.mapIndexed { index, entry ->
            val folder = (entry as? FolderDraftEntry.Existing)?.let { foldersById[it.id] }
            val label = when (entry) {
                FolderDraftEntry.Main -> "全部"
                is FolderDraftEntry.Existing -> folder?.name ?: "文件夹不可用"
                is FolderDraftEntry.Recommended -> recommendations[entry.key]?.title ?: "推荐不可用"
            }
            FolderOverviewEntry(entry, label, folder, folder != null && folder.id in removedIds,
                order.getOrNull(index - 1), order.getOrNull(index + 1))
        }
    }
    LaunchedEffect(active, settings.token, draft?.revision, settings.conflict, settings.busy, premiumEditable, independent) {
        if (!active || confirmation?.let { it.token != settings.token || it.draft != draft } == true || settings.conflict || settings.busy || !applyAllowed)
            confirmation = null
        if (!active || !independent || !premiumEditable) colorFolder = null
    }
    LazyColumn(modifier.fillMaxWidth().overScrollVertical(), state = state,
        contentPadding = PaddingValues(horizontal = 12.dp)) {
        item("folders:intro") { Box(Modifier.padding(bottom = 12.dp)) {
            SettingsNote("按聊天用途整理文件夹。排序、推荐和移除先保留在本页草稿，点“应用更改”后才提交。")
        } }
        when {
            settings.busy -> item("folders:status") {
                SettingsRow("正在提交文件夹更改…", summary = "已发出的操作无法撤回；离页会停止尚未发送的步骤。")
            }
            settings.loading || !owned -> item("folders:status") { SettingsRow("正在读取文件夹设置…") }
        }
        capability?.let { item("folders:capacity") {
            SettingsRow(if (premiumEditable) "Telegram 高级版" else "普通账号", "$effectiveCount / ${it.folderLimit}",
                "当前账号的原生文件夹容量；指定聊天上限 ${it.chosenChatLimit}。")
        } }
        if (settings.acceptedSteps > 0) item("folders:accepted") { Box(Modifier.padding(bottom = 12.dp)) {
            SettingsNote("TDLib 已接受 ${settings.acceptedSteps} 项操作并安排同步；跨设备结果仍以服务端同步为准。")
        } }
        if (settings.conflict) item("folders:conflict") { Box(Modifier.padding(bottom = 12.dp)) {
            SettingsNote("文件夹已在其他位置更改。当前草稿保留；放弃草稿后才能读取并编辑最新内容。", error = true)
        } }
        settings.error?.let { item("folders:error") { Box(Modifier.padding(bottom = 12.dp)) {
            SettingsNote(settingsErrorText(it), error = true)
        } } }
        item("folders:reload") {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatButton("刷新推荐与能力", Modifier.weight(1f), enabled = enabled && !dirty) { actions.refresh(settings.token) }
                ChatButton("放弃草稿", Modifier.weight(1f), enabled = enabled && (dirty || settings.conflict)) { actions.reset(settings.token) }
            }
        }
        settingsGroupItems("folders:order", "我的文件夹", listOf(SettingsListRow("summary", interactive = false) {
            Box(Modifier.padding(12.dp)) {
                SettingsNote(if (premiumEditable) "包含“全部”的完整顺序。上移或下移后应用。" else "普通账号的“全部”固定在首位。")
            }
        }))
        entries.forEach { item ->
            val (entry, label, existing, removed, previous, next) = item
            val entryKey = entry.folderEntryKey()
            val canEdit = independent && existing != null && !removed
            val canColor = independent && premiumEditable && settings.nativeState.tagsEnabled && existing?.isShareable == false
            settingsGroupItems(entryKey, "", buildList {
                add(settingsListRow("name", label,
                    value = when { removed -> "待移除"; entry is FolderDraftEntry.Recommended -> "待添加"; else -> null },
                    summary = if (existing?.isShareable == true) "共享文件夹定义只读。" else null,
                    enabled = canEdit, onClick = existing?.let { folder -> ({ if (canEdit) features.editFolder(snapshot.token, folder.id) }) }))
                add(SettingsListRow("order", interactive = editable) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChatButton("上移", Modifier.weight(1f).semantics { contentDescription = "上移 $label" },
                            enabled = editable && !removed && previous != null &&
                                (premiumEditable || entry != FolderDraftEntry.Main && previous != FolderDraftEntry.Main)) {
                            actions.move(settings.token, entry, -1)
                        }
                        ChatButton("下移", Modifier.weight(1f).semantics { contentDescription = "下移 $label" },
                            enabled = editable && !removed && next != null &&
                                (premiumEditable || entry != FolderDraftEntry.Main && next != FolderDraftEntry.Main)) {
                            actions.move(settings.token, entry, 1)
                        }
                        if (existing != null) ChatButton(if (removed) "恢复" else "移除", Modifier.weight(1f)
                            .semantics { contentDescription = if (removed) "恢复 $label" else "移除 $label" },
                            enabled = editable && !existing.isShareable && (!removed || capacity)) {
                            if (removed) actions.restore(settings.token, existing.id) else actions.remove(settings.token, existing.id)
                        }
                        if (entry is FolderDraftEntry.Recommended) ChatButton("取消添加", Modifier.weight(1f)
                            .semantics { contentDescription = "取消添加 $label" }, enabled = editable) {
                            actions.stageRecommendation(settings.token, entry.key)
                        }
                    }
                })
                if (existing != null && !removed) add(SettingsListRow("color", interactive = canColor) {
                    ChatButton("颜色：${folderColorLabel(existing.colorId)}", Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .semantics { contentDescription = "设置 $label 的颜色" }, enabled = canColor) {
                        colorFolder = if (colorFolder == existing.id) null else existing.id
                    }
                })
            })
            if (existing != null) item("$entryKey:color-choices") {
                val expanded = colorFolder == existing.id && canColor && !removed
                AnimatedVisibility(expanded, Modifier.clipToBounds(),
                    enter = expandVertically(folmeSpring(damping = 1f, response = .30f), expandFrom = Alignment.Top),
                    exit = shrinkVertically(folmeSpring(damping = 1f, response = .26f), shrinkTowards = Alignment.Top)) {
                    SettingsCardSegment(true, true, interactive = expanded, modifier = Modifier.padding(bottom = 12.dp)) {
                        Column(Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
                            FolderNativeColorChoices(existing, expanded) { color ->
                                colorFolder = null
                                actions.color(settings.token, existing, color)
                            }
                        }
                    }
                }
            }
        }
        item("folders:create") {
            SettingsAction("创建新文件夹", enabled = independent && capacity) { features.editFolder(snapshot.token, 0) }
        }
        if (!capacity && capability != null) item("folders:full") {
            SettingsNote("已达到当前文件夹容量。移除并应用更改后可创建新文件夹。")
        }
        if (capability == null && !settings.loading) item("folders:unknown-capacity") {
            SettingsNote("无法确定原生容量，请刷新后再添加。")
        }
        item("folders:apply") {
            SettingsAction("应用更改", enabled = editable && dirty && capability != null && applyAllowed) {
                draft?.let { confirmation = FolderApplyConfirmation(settings.token, it) }
            }
        }
        if (dirty) item("folders:retain-draft") { Box(Modifier.padding(bottom = 12.dp)) {
            SettingsNote("离页会保留未提交草稿，不会自动删除或添加文件夹。")
        } }
        if (dirty && !applyAllowed) item("folders:premium-required") { Box(Modifier.padding(bottom = 12.dp)) {
            SettingsNote("当前账号无法提交“全部”不在首位的顺序。草稿仍保留，可放弃草稿后按普通账号规则重新排序。", error = true)
        } }
        settingsGroupItems("folders:recommendations", "推荐文件夹", settings.recommendations.map { recommendation ->
            val staged = FolderDraftEntry.Recommended(recommendation.key) in order
            settingsListRow(recommendation.key.toString(), recommendation.title,
                if (staged) "取消添加" else "添加到草稿", recommendation.description, enabled = editable && (capacity || staged)) {
                actions.stageRecommendation(settings.token, recommendation.key)
            }
        })
        settingsGroupItems("folders:tags", "聊天行文件夹标签", listOf(
            settingsListToggle("show", "显示文件夹标签", settings.nativeState.tagsEnabled, enabled = independent && premiumEditable) {
                actions.toggleTags(settings.token, it)
            },
            SettingsListRow("summary", interactive = false) { Box(Modifier.padding(12.dp)) {
                SettingsNote(if (premiumEditable) "标签开关与颜色直接提交到 TDLib。“无颜色”对应原生色号 -1。"
                    else "文件夹标签与颜色需要 Telegram 高级版。此处不会启动购买。")
            } },
        ))
        settingsGroupItems("folders:placement", "标签位置（本机）", listOf(
            SettingsListRow("left", active) {
                SettingsAccountChoice("左侧标签", preferences.placement == FolderTabPlacement.LEFT, active) {
                    onPreferencesChange(preferences.copy(placement = FolderTabPlacement.LEFT))
                }
            },
            SettingsListRow("top", active) {
                SettingsAccountChoice("将分组显示在顶部", preferences.placement == FolderTabPlacement.TOP, active) {
                    onPreferencesChange(preferences.copy(placement = FolderTabPlacement.TOP))
                }
            },
        ))
        settingsGroupItems("folders:appearance", "标签外观（本机）",
            listOf(FolderTabAppearance.DEFAULT to "默认", FolderTabAppearance.TEXT_ONLY to "纯文本",
                FolderTabAppearance.ICON_TEXT to "文字和图标", FolderTabAppearance.ICON_ONLY to "仅限图标").map { (appearance, label) ->
                SettingsListRow(appearance.name, active) {
                    SettingsAccountChoice(label, preferences.appearance == appearance, active) { onPreferencesChange(preferences.copy(appearance = appearance)) }
                }
            })
        item("folders:list-bottom") { Spacer(Modifier.height(24.dp)) }
    }
    val target = confirmation?.takeIf { active && owned && !busy && !settings.conflict && applyAllowed && it.token == settings.token && it.draft == draft }
    LocalSettingsSecurityConfirmationHost.current.Content(target != null, "应用文件夹更改", null, 520.dp, { confirmation = null }) {
        if (target != null) Column(Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp)) {
                SettingsNote("将按本页草稿提交 ${target.draft.removed.size} 项移除、${target.draft.order.count { it is FolderDraftEntry.Recommended }} 项添加和完整顺序。只移除文件夹，聊天保留，不退出群组或频道。")
                if (target.draft.removed.isNotEmpty()) SettingsRow("将移除", summary = target.draft.source.folders
                    .filter { it.id in target.draft.removed }.joinToString("、") { it.name })
                SettingsRow("最终顺序", summary = target.draft.order.filter { it !is FolderDraftEntry.Existing || it.id !in target.draft.removed }
                    .joinToString(" → ") { entry -> when (entry) {
                        FolderDraftEntry.Main -> "全部"
                        is FolderDraftEntry.Existing -> target.draft.source.folders.firstOrNull { it.id == entry.id }?.name ?: "文件夹不可用"
                        is FolderDraftEntry.Recommended -> recommendations[entry.key]?.title ?: "推荐不可用"
                    } })
                SettingsNote("这是多步提交。TDLib 接受的操作不能撤回；后续失败时会保留尚未接受的部分。")
            }
            ChatDialogButtons("确认应用更改", cancelLabel = "取消应用", onCancel = { confirmation = null },
                onConfirm = {
                    confirmation = null
                    if (active && owner?.lease?.active() == true && settings.token == target.token && draft == target.draft && applyAllowed)
                        actions.apply(target.token, target.draft.revision)
                })
        }
    }
}

private fun FolderDraftEntry.folderEntryKey(): String = when (this) {
    FolderDraftEntry.Main -> "main"
    is FolderDraftEntry.Existing -> "folder:$id"
    is FolderDraftEntry.Recommended -> "recommended:$key"
}
private fun folderColorLabel(color: Int) = when (color) {
    -1 -> "无颜色"
    0 -> "红色"
    1 -> "橙色"
    2 -> "绿色"
    3 -> "海蓝色"
    4 -> "蓝色"
    5 -> "紫色"
    6 -> "粉色"
    else -> "颜色不可用"
}

@Composable
private fun FolderNativeColorChoices(folder: ChatFolderInfo, enabled: Boolean, onSelect: (Int) -> Unit) {
    (-1..6).chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { color -> ChatButton(folderColorLabel(color), Modifier.weight(1f), enabled = enabled && folder.colorId != color,
                primary = folder.colorId == color, onClick = { onSelect(color) }) }
        }
    }
}
