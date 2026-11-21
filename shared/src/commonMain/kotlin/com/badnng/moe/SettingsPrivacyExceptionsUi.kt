package com.badnng.moe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.badnng.moe.settings.*
import kotlin.coroutines.resume
import kotlin.random.Random
import top.yukonga.miuix.kmp.basic.TextField

/** Only native identities and draft values are saved in the route's transient saveable registry. */
internal val SettingsPrivacyDraftSaver = listSaver<PrivacyDraft?, String>(save = { draft ->
    if (draft == null) emptyList() else listOf(draft.source.base?.name.orEmpty(), draft.source.editable.toString(),
        draft.source.rules.joinToString(";") { it.kind.name + ":" + it.ids.joinToString(",") }, draft.base.name,
        draft.allowUsers.joinToString(","), draft.allowChats.joinToString(","), draft.denyUsers.joinToString(","),
        draft.denyChats.joinToString(","), draft.allowPremium.toString(), draft.revision.toString())
}, restore = { values ->
    if (values.isEmpty()) null else runCatching {
        fun ids(value: String) = if (value.isEmpty()) emptyList() else value.split(',').map(String::toLong)
        val rules = if (values[2].isEmpty()) emptyList() else values[2].split(';').map { encoded ->
            val parts = encoded.split(':', limit = 2)
            PrivacyRule(PrivacyRuleKind.valueOf(parts[0]), ids(parts[1]))
        }
        PrivacyDraft(PrivacyRules(values[0].takeIf(String::isNotEmpty)?.let(PrivacyBase::valueOf), rules, values[1].toBoolean()),
            PrivacyBase.valueOf(values[3]), ids(values[4]), ids(values[5]), ids(values[6]), ids(values[7]),
            values[8].toBoolean(), values[9].toLong())
    }.getOrNull()
})

private class PrivacyEditorLease { var active = true; var token: PrivacyEditorToken? = null }

@Composable
internal fun SettingsPrivacyDraftEditor(
    snapshot: SettingsSnapshot, actions: SettingsActions, key: PrivacyKey, draft: PrivacyDraft,
    enabled: Boolean, onChange: (PrivacyDraft) -> Unit, onCancel: () -> Unit, onSave: (PrivacyEditorToken) -> Unit,
) {
    val rows = rememberSettingsPrivacyDraftRows(snapshot, actions, key, draft, enabled, onChange, onCancel, onSave)
    SettingsPageRows { group("privacy-editor", "", rows) }
}

@Composable
internal fun rememberSettingsPrivacyDraftRows(
    snapshot: SettingsSnapshot, actions: SettingsActions, key: PrivacyKey, draft: PrivacyDraft,
    enabled: Boolean, onChange: (PrivacyDraft) -> Unit, onCancel: () -> Unit, onSave: (PrivacyEditorToken) -> Unit,
): List<SettingsListRow> {
    val active = LocalSettingsPageActive.current
    var editor by remember(snapshot.token.generation, key) { mutableStateOf<PrivacyEditorToken?>(null) }
    var openingError by remember(snapshot.token.generation, key) { mutableStateOf<SettingsError?>(null) }
    var retryOpen by remember { mutableStateOf(0) }
    var choosing by remember(snapshot.token.generation, key) { mutableStateOf<PrivacyExceptionTarget?>(null) }
    var queryRevision by remember(snapshot.token.generation, key) { mutableStateOf(0L) }
    val currentDraft by rememberUpdatedState(draft)
    val currentActions by rememberUpdatedState(actions)
    DisposableEffect(active, snapshot.token, key, retryOpen) {
        val lease = PrivacyEditorLease()
        // Owned synchronously, before GetMe or any other native eligibility request can finish.
        val openingRequestId = Random.nextLong(1, Long.MAX_VALUE)
        editor = null
        openingError = null
        if (active) actions.openPrivacyEditor(snapshot.token, key, openingRequestId) { response ->
            val token = response.value
            if (!lease.active) token?.let { currentActions.closePrivacyEditor(snapshot.token, it) }
            else { lease.token = token; editor = token; openingError = response.error }
        }
        onDispose {
            lease.active = false
            if (active) currentActions.cancelPrivacyEditorOpening(snapshot.token, openingRequestId)
            lease.token?.let { currentActions.closePrivacyEditor(snapshot.token, it) }
        }
    }
    val conflict = draft.source != snapshot.privacy[key] || snapshot.errors[SettingsSection.PRIVACY] == SettingsError.CONFLICT
    val replacement = draft.replacement(key)
    val target = choosing
    val token = editor
    val pickerRows = if (target != null && token != null) rememberPrivacyPeerPickerRows(snapshot.token, token, actions, target, draft,
        enabled = enabled && active && !conflict,
        nextRevision = { ++queryRevision },
        onCancel = { choosing = null },
        onDone = { selected, premium -> onChange(currentDraft.withSelection(target, selected, premium)); choosing = null })
    else emptyList()
    return buildList {
        add(settingsPrivacyNote("question", key.settingsQuestion()))
        val choices = if (key == PrivacyKey.FIND_BY_PHONE_NUMBER) listOf(PrivacyBase.EVERYBODY, PrivacyBase.CONTACTS)
            else PrivacyBase.entries
        choices.forEach { base ->
            add(settingsPrivacyChoice("base:${base.name}", base.settingsLabel(), draft.base == base, enabled && choosing == null) {
                onChange(draft.copy(base = base, revision = draft.revision + 1))
            })
        }
        if (key != PrivacyKey.FIND_BY_PHONE_NUMBER) {
            if (draft.base != PrivacyBase.EVERYBODY) add(settingsListRow("allow", "始终允许", privacyDraftListSummary(draft, PrivacyExceptionTarget.ALLOW),
                enabled = enabled && token != null && choosing == null) { choosing = PrivacyExceptionTarget.ALLOW })
            if (draft.base != PrivacyBase.NOBODY) add(settingsListRow("deny", "永不允许", privacyDraftListSummary(draft, PrivacyExceptionTarget.DENY),
                enabled = enabled && token != null && choosing == null) { choosing = PrivacyExceptionTarget.DENY })
            add(settingsPrivacyNote("exceptions", "群组例外适用于群组成员。子选择只更新当前草稿，保存本页后才会生效。"))
        }
        if (key == PrivacyKey.VOICE_VIDEO_MESSAGES) add(settingsPrivacyNote("premium", "此规则仅限 Telegram 高级版账号，打开和保存时都会重新验证资格。"))
        val special = draft.source.rules.any { it.kind in setOf(PrivacyRuleKind.ALLOW_BOTS, PrivacyRuleKind.RESTRICT_BOTS, PrivacyRuleKind.RESTRICT_CONTACTS) }
        if (special) add(settingsPrivacyNote("special-rules", "当前原生机器人及联系人特殊规则和优先次序会保留。"))
        openingError?.let { error ->
            add(settingsPrivacyNote("open-error", settingsErrorText(error), error = true))
            add(settingsListAction("retry-open", "重新验证编辑资格", enabled) { retryOpen++ })
        }
        if (conflict) add(settingsPrivacyNote("conflict", "原生规则已变化，当前草稿仍保留。请取消本次编辑并重新读取后再修改。", error = true))
        if (replacement == null) add(settingsPrivacyNote("invalid", "规则无法安全保存：请检查用户总数不超过 1000、群组总数不超过 20，且允许与禁止名单互斥。", error = true))
        addAll(pickerRows.map { it.copy(key = "picker:${target?.name}:${it.key}") })
        add(SettingsListRow("actions", card = false) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatButton("取消", Modifier.weight(1f), enabled = enabled, onClick = onCancel)
                ChatButton("保存", Modifier.weight(1f), enabled = enabled && active && !conflict && token != null && choosing == null &&
                    replacement != null && replacement != draft.source, primary = true, onClick = { token?.let(onSave) })
            }
        })
    }
}

@Composable
private fun rememberPrivacyPeerPickerRows(
    settingsToken: SettingsToken, editor: PrivacyEditorToken, actions: SettingsActions,
    target: PrivacyExceptionTarget, draft: PrivacyDraft, enabled: Boolean, nextRevision: () -> Long,
    onCancel: () -> Unit, onDone: (List<PrivacyPeerId>, Boolean) -> Unit,
): List<SettingsListRow> {
    var selected by remember(editor, target, draft.revision) { mutableStateOf(draft.selected(target)) }
    var premium by remember(editor, target, draft.revision) { mutableStateOf(draft.allowPremium) }
    var source by remember(editor, target) { mutableStateOf(PrivacyPeerSource.CONTACTS) }
    var text by remember(editor, target) { mutableStateOf(TextFieldValue()) }
    var textDirty by remember(editor, target) { mutableStateOf(false) }
    var limit by remember(editor, target) { mutableStateOf(32) }
    var page by remember(editor, target) { mutableStateOf(0) }
    var refresh by remember(editor, target) { mutableStateOf(0L) }
    var peers by remember(editor, target) { mutableStateOf<SettingsPrivacyPeers?>(null) }
    var error by remember(editor, target) { mutableStateOf<SettingsError?>(null) }
    var loading by remember(editor, target) { mutableStateOf(false) }
    val currentActions by rememberUpdatedState(actions)
    val currentNextRevision by rememberUpdatedState(nextRevision)
    val currentDraft by rememberUpdatedState(draft)
    DisposableEffect(editor, target) {
        onDispose {
            // Empty selected-query is an actor-only invalidation; it sends no native metadata requests.
            currentActions.privacyPeers(settingsToken, editor, PrivacyPeerQuery(target, currentDraft.revision,
                currentNextRevision(), PrivacyPeerSource.SELECTED)) {}
        }
    }
    LaunchedEffect(editor, target, draft.revision, source, page, refresh, enabled, text.text, textDirty) {
        if (!enabled) return@LaunchedEffect
        // Cancel the previous native chain immediately; typing and changing source revoke its ownership.
        actions.privacyPeers(settingsToken, editor, PrivacyPeerQuery(target, draft.revision,
            nextRevision(), PrivacyPeerSource.SELECTED)) {}
        loading = false
        error = null
        peers = null
        if (source == PrivacyPeerSource.SERVER && text.text.isBlank()) return@LaunchedEffect
        if (source != PrivacyPeerSource.SELECTED && textDirty) return@LaunchedEffect
        val revision = nextRevision()
        val query = PrivacyPeerQuery(target, draft.revision, revision, source, text.text, limit,
            if (source == PrivacyPeerSource.SELECTED) selected.drop(page * 32).take(32) else emptyList())
        var live = true
        loading = true
        error = null
        peers = null
        try {
            kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
                continuation.invokeOnCancellation { live = false }
                actions.privacyPeers(settingsToken, editor, query) { response ->
                    if (live && continuation.isActive) {
                        peers = response.value; error = response.error; loading = false
                        continuation.resume(Unit)
                    }
                }
            }
        } finally { live = false }
    }
    val users = selected.count { !it.isChat }
    val chats = selected.count { it.isChat }
    val otherUsers = if (target == PrivacyExceptionTarget.ALLOW) draft.denyUsers else draft.allowUsers
    val otherChats = if (target == PrivacyExceptionTarget.ALLOW) draft.denyChats else draft.allowChats
    val totalUsers = users + otherUsers.count { id -> selected.none { !it.isChat && it.id == id } }
    val totalChats = chats + otherChats.count { id -> selected.none { it.isChat && it.id == id } }
    val valid = totalUsers <= 1000 && totalChats <= 20
    val entries = peers?.entries.orEmpty()
    val selectedIdentities = remember(selected) { selected.toSet() }
    val peersByIdentity = remember(entries) { entries.associateBy { it.identity } }
    return buildList {
        val title = if (target == PrivacyExceptionTarget.ALLOW) "选择允许例外" else "选择禁止例外"
        add(settingsPrivacyNote("intro", "$title · 当前名单：$users 个用户、$chats 个群组。已选身份可随时移除；不可用身份不会被新结果代替。"))
        listOf(PrivacyPeerSource.CONTACTS to "联系人", PrivacyPeerSource.CHATS to "已知聊天与群组",
            PrivacyPeerSource.SERVER to "服务端查找已知聊天", PrivacyPeerSource.SELECTED to "当前已选").forEach { (value, label) ->
            add(settingsPrivacyChoice("source:${value.name}", label, source == value, enabled && !loading) {
                source = value; page = 0; limit = 32; textDirty = false
                if (source == PrivacyPeerSource.SERVER && text.text.isBlank()) peers = null
            })
        }
        if (source != PrivacyPeerSource.SELECTED) {
            add(SettingsListRow("search-input", card = false) {
                TextField(text, { text = it; limit = 32; textDirty = true }, label = "搜索姓名或群名", singleLine = true,
                    enabled = enabled, modifier = Modifier.fillMaxWidth())
            })
            add(settingsListAction("search", "搜索", enabled && !loading && (source != PrivacyPeerSource.SERVER || text.text.isNotBlank())) {
                limit = 32; textDirty = false; refresh++
            })
        }
        if (target == PrivacyExceptionTarget.ALLOW && editor.key == PrivacyKey.CHAT_INVITES)
            add(settingsListToggle("premium", "始终允许高级版用户", premium, enabled) { premium = it })
        if (loading) add(settingsPrivacyNote("loading", "正在读取真实身份…"))
        error?.let {
            add(settingsPrivacyNote("error", settingsErrorText(it), error = true))
            add(settingsListAction("retry", "重试身份读取", enabled && !loading) { refresh++ })
        }
        if (source == PrivacyPeerSource.SELECTED) selected.drop(page * 32).take(32).forEach { identity ->
            val peer = peersByIdentity[identity]
            add(settingsListRow("selected:${identity.isChat}:${identity.id}",
                peer?.title ?: if (identity.isChat) "无法读取的原生群组" else "无法读取的原生用户",
                "移除", summary = if (identity.isChat) "群组成员" else "用户", enabled = enabled) {
                selected = selected - identity
            })
        } else entries.forEach { peer ->
            val identity = peer.identity
            val checked = identity in selectedIdentities
            val countedOnOtherSide = if (peer.isGroup) identity.id in otherChats else identity.id in otherUsers
            add(settingsListRow("candidate:${identity.isChat}:${identity.id}", peer.title, if (checked) "已选择" else "选择",
                summary = if (peer.isGroup) "群组成员" else "用户",
                enabled = enabled && (checked || countedOnOtherSide || if (peer.isGroup) totalChats < 20 else totalUsers < 1000)) {
                selected = if (identity in selected) selected - identity else selected + identity
            })
        }
        if (!loading && entries.isEmpty()) {
            add(settingsPrivacyNote("empty", if (source == PrivacyPeerSource.SELECTED) "本页没有可读取的已选身份。" else "没有匹配的可选联系人或群组。"))
        }
        if (source == PrivacyPeerSource.SELECTED) {
            if (page > 0) add(settingsListAction("previous", "上一页已选", enabled && !loading) { page-- })
            if ((page + 1) * 32 < selected.size) add(settingsListAction("next", "下一页已选", enabled && !loading) { page++ })
        } else if (peers?.mayHaveMore == true && limit < 100) add(settingsListAction("load-more", "读取更多候选", enabled && !loading) {
            limit = if (limit == 32) 64 else 100; refresh++
        })
        if (source != PrivacyPeerSource.SELECTED && peers?.mayHaveMore == true && limit == 100)
            add(settingsPrivacyNote("limit", "最多显示 100 个候选，请输入更具体的姓名或群名继续查找。"))
        if (!valid) add(settingsPrivacyNote("invalid", "允许和禁止两边合计最多 1000 个用户、20 个群组。", error = true))
        add(SettingsListRow("actions", card = false) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatButton("取消选择", Modifier.weight(1f), enabled = enabled, onClick = onCancel)
                ChatButton("保存选择", Modifier.weight(1f), primary = true, enabled = enabled && valid,
                    onClick = { onDone(selected, premium) })
            }
        })
    }
}

internal fun settingsPrivacyNote(key: String, text: String, error: Boolean = false) =
    SettingsListRow(key, interactive = false) { SettingsNote(text, error = error) }

internal fun settingsPrivacyChoice(key: String, label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) =
    SettingsListRow(key, interactive = enabled) { SettingsAccountChoice(label, selected, enabled, onClick) }

internal class SettingsPrivacyRows(val rows: SettingsRows.() -> Unit, val overlay: @Composable () -> Unit = {})

private fun privacyDraftListSummary(draft: PrivacyDraft, target: PrivacyExceptionTarget): String {
    val identities = draft.selected(target)
    val users = identities.count { !it.isChat }
    val chats = identities.count { it.isChat }
    val suffix = if (target == PrivacyExceptionTarget.ALLOW && draft.allowPremium) "，高级版用户" else ""
    return "$users 个用户、$chats 个群组$suffix"
}
