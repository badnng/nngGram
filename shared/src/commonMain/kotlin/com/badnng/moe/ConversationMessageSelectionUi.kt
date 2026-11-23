package com.badnng.moe

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Forward
import top.yukonga.miuix.kmp.icon.extended.Update
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Stable
internal class ConversationMessageSelection {
    var selected by mutableStateOf(HistoryMessageSelection())
        private set
    var capabilities by mutableStateOf<MessageBatchCapabilities?>(null)
        private set
    var capabilityError by mutableStateOf(false)
        private set
    var retryRevision by mutableIntStateOf(0)
        private set
    var review by mutableStateOf<Review?>(null)
        private set
    var feedback by mutableStateOf<String?>(null)
        private set

    class Review(val kind: ChatMutationKind, val ids: List<Long>) {
        var pending by mutableStateOf(false)
        var error by mutableStateOf<ChatError?>(null)
    }

    private var capabilityRequest: Any? = null

    fun toggle(snapshot: ChatSnapshot, messageId: Long, extend: Boolean = false) {
        if (!snapshot.enabled || review != null) return
        changeSelection(selected.toggle(snapshot.messages, snapshot.token.chatId, messageId, extend))
        feedback = null
    }

    fun retain(snapshot: ChatSnapshot) {
        val retained = selected.retain(snapshot.messages, snapshot.token.chatId)
        if (retained.ids == selected.ids) return
        changeSelection(retained)
        if (review?.pending != true) review = null
    }

    private fun changeSelection(next: HistoryMessageSelection) {
        if (next.ids != selected.ids) {
            capabilityRequest = null
            capabilities = null
            capabilityError = false
        }
        selected = next
    }

    fun beginCapabilitiesRequest(): Any {
        val request = Any()
        capabilityRequest = request
        capabilities = null
        capabilityError = false
        return request
    }

    fun acceptCapabilities(request: Any, result: ChatResult<MessageBatchCapabilities>) {
        if (request !== capabilityRequest) return
        capabilityRequest = null
        capabilities = result.value.takeIf { result.error == null }
        capabilityError = capabilities == null
    }

    fun retryCapabilities() { retryRevision++ }

    private fun refreshCapabilitiesAfterDenial(error: ChatError?) {
        if (error != ChatError.FORBIDDEN) return
        capabilities = null
        retryCapabilities()
    }

    fun openReview(kind: ChatMutationKind) {
        if (review != null || selected.ids.isEmpty()) return
        val allowed = capabilities ?: return
        if (kind == ChatMutationKind.FORWARD && !allowed.canForward) return
        if (kind == ChatMutationKind.DELETE && !allowed.canDeleteForSelf && !allowed.canDeleteForAll) return
        review = Review(kind, selected.ids.sorted())
    }

    fun dismissReview() {
        if (review?.pending != true) review = null
    }

    fun clear() {
        changeSelection(HistoryMessageSelection())
        review = null
        feedback = null
    }

    fun completeDelete(owner: Review, result: ChatResult<Unit>) {
        if (review !== owner || !owner.pending) return
        if (result.error == null && result.value != null) clear()
        else {
            owner.pending = false
            owner.error = result.error ?: ChatError.REQUEST_FAILED
            refreshCapabilitiesAfterDenial(result.error)
        }
    }

    fun completeForward(owner: Review, result: ChatResult<MessageBatchForwardResult>) {
        if (review !== owner || !owner.pending) return
        val outcome = result.value
        if (outcome != null && outcome.total == owner.ids.size && outcome.forwardedSourceIds.all { it in owner.ids }) {
            val forwarded = outcome.forwardedSourceIds.toSet()
            if (!outcome.remainingSourceIdsKnown) {
                clear()
                feedback = "Telegram 未能确认全部转发结果，请先查看目标聊天。"
            } else if (forwarded.size == owner.ids.size && result.error == null) clear()
            else if (forwarded.isNotEmpty()) {
                changeSelection(HistoryMessageSelection(selected.ids - forwarded))
                review = null
                feedback = "已转发 ${forwarded.size} 条，剩余消息仍处于选中状态。"
            } else {
                owner.pending = false
                owner.error = result.error ?: ChatError.REQUEST_FAILED
                refreshCapabilitiesAfterDenial(result.error)
            }
        } else {
            owner.pending = false
            owner.error = result.error ?: ChatError.REQUEST_FAILED
            refreshCapabilitiesAfterDenial(result.error)
        }
    }
}

@Composable
internal fun rememberConversationMessageSelection(snapshot: ChatSnapshot, interactive: Boolean, features: ChatFeatureActions): ConversationMessageSelection {
    val state = remember(snapshot.token) { ConversationMessageSelection() }
    val ids = state.selected.ids
    val token = snapshot.token
    val scope = rememberCoroutineScope()
    val currentSnapshot by rememberUpdatedState(snapshot)
    LaunchedEffect(snapshot.messages, snapshot.enabled, interactive) {
        if (interactive && snapshot.enabled) state.retain(snapshot) else state.clear()
    }
    LaunchedEffect(ids, interactive, snapshot.selected?.hasProtectedContent, state.retryRevision) {
        if (!interactive || ids.isEmpty()) return@LaunchedEffect
        val request = state.beginCapabilitiesRequest()
        delay(80)
        val complete: (ChatResult<MessageBatchCapabilities>) -> Unit = { result ->
            scope.launch {
                if (currentSnapshot.token == token) state.acceptCapabilities(request, result)
            }
        }
        try { features.loadMessageBatchCapabilities(token, ids.sorted(), complete) }
        catch (failure: CancellationException) { throw failure }
        catch (_: Exception) { complete(ChatResult(error = ChatError.REQUEST_FAILED)) }
    }
    return state
}

@Composable
internal fun ConversationSelectionBar(state: ConversationMessageSelection, canShare: Boolean, onCancel: () -> Unit) {
    val count = state.selected.ids.size
    val capabilities = state.capabilities
    val height = 64.dp
    FloatingToolbar(modifier = Modifier.fillMaxWidth().chatGlassSurface(height / 2), color = Color.Transparent,
        cornerRadius = height / 2, outSidePadding = PaddingValues(0.dp), shadowElevation = 0.dp) {
        Row(Modifier.fillMaxWidth().height(height).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("已选 $count 条", modifier = Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (state.capabilityError) ComposerActionIcon(MiuixIcons.Regular.Update, "重试获取所选消息权限", onClick = state::retryCapabilities)
            if (canShare && capabilities?.canForward == true) {
                ComposerActionIcon(MiuixIcons.Regular.Forward, "转发所选消息", enabled = state.review == null,
                    onClick = { state.openReview(ChatMutationKind.FORWARD) })
            }
            if (capabilities?.let { it.canDeleteForSelf || it.canDeleteForAll } == true) {
                ComposerActionIcon(MiuixIcons.Regular.Delete, "删除所选消息", enabled = state.review == null,
                    onClick = { state.openReview(ChatMutationKind.DELETE) })
            }
            ComposerActionIcon(MiuixIcons.Regular.Close, "取消选择", enabled = state.review == null, onClick = onCancel)
        }
    }
}

@Composable
internal fun ConversationMessageSelectionOverlay(selected: Boolean, enabled: Boolean, onToggle: ((Boolean) -> Unit)?, modifier: Modifier) {
    val window = LocalWindowInfo.current
    val select = if (onToggle == null) Modifier.pointerInput(Unit) { detectTapGestures {} }
    else Modifier.toggleable(selected, enabled = enabled, role = Role.Checkbox) {
        onToggle(window.keyboardModifiers.isShiftPressed)
    }.semantics { contentDescription = "选择消息" }
    val colors = MiuixTheme.colorScheme
    Box(modifier.then(select).background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)) {
        if (onToggle != null) {
            Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
                Checkbox(if (selected) ToggleableState.On else ToggleableState.Off, onClick = null, enabled = enabled)
            }
        }
    }
}

@Composable
internal fun ConversationSelectionConfirmation(
    state: ConversationMessageSelection,
    snapshot: ChatSnapshot,
    features: ChatFeatureActions,
    currentSnapshot: () -> ChatSnapshot,
) {
    val review = state.review ?: return
    val scope = rememberCoroutineScope()
    val token = snapshot.token
    val selected = remember(snapshot.messages, review) { snapshot.messages.filter { it.id in review.ids } }
    if (selected.size != review.ids.size && !review.pending) return
    val count = review.ids.size
    val preview = if (count == 1 && selected.isNotEmpty()) messagePreview(selected.single()) else "已选择 $count 条消息"
    val capabilities = state.capabilities ?: MessageBatchCapabilities()
    fun canSubmit(latest: ChatSnapshot): Boolean {
        return state.review === review && !review.pending && latest.enabled && latest.token == token &&
            latest.messages.count { it.id in review.ids && it.canEnterMessageSelection(token.chatId) } == review.ids.size
    }
    key(review) {
        when (review.kind) {
            ChatMutationKind.DELETE -> DeleteMessagesConfirmation(preview, count,
                capabilities.canDeleteForSelf && snapshot.selected?.isSecret == false,
                capabilities.canDeleteForAll, review.pending, review.error, onDelete = { revoke ->
                    val latest = currentSnapshot()
                    val allowed = if (revoke) capabilities.canDeleteForAll else capabilities.canDeleteForSelf && latest.selected?.isSecret == false
                    if (!canSubmit(latest) || !allowed) return@DeleteMessagesConfirmation
                    review.pending = true
                    review.error = null
                    val complete: (ChatResult<Unit>) -> Unit = { result ->
                        scope.launch { if (currentSnapshot().token == token) state.completeDelete(review, result) }
                    }
                    try { features.deleteMessageBatch(token, review.ids, revoke, complete) }
                    catch (_: Exception) { complete(ChatResult(error = ChatError.REQUEST_FAILED)) }
                }, onDismiss = state::dismissReview)
            ChatMutationKind.FORWARD -> {
                val eligible = remember(snapshot.knownChats, selected) {
                    snapshot.knownChats.filter { chat -> selected.isNotEmpty() && selected.all(chat::acceptsForward) }
                }
                val protected = snapshot.selected?.let { it.hasProtectedContent || it.isSecret } != false
                val error = review.error ?: ChatError.FORBIDDEN.takeIf { protected && !review.pending }
                ForwardMessagesConfirmation(preview, eligible, review.pending, error, onForward = { chatId ->
                    val latest = currentSnapshot()
                    val source = latest.selected
                    if (!canSubmit(latest) || source == null || source.hasProtectedContent || source.isSecret || !capabilities.canForward) {
                        return@ForwardMessagesConfirmation
                    }
                    val target = latest.knownChats.firstOrNull { it.id == chatId } ?: return@ForwardMessagesConfirmation
                    if (latest.messages.any { it.id in review.ids && !target.acceptsForward(it) }) return@ForwardMessagesConfirmation
                    review.pending = true
                    review.error = null
                    val complete: (ChatResult<MessageBatchForwardResult>) -> Unit = { result ->
                        scope.launch { if (currentSnapshot().token == token) state.completeForward(review, result) }
                    }
                    try { features.forwardMessageBatch(token, review.ids, chatId, complete) }
                    catch (_: Exception) { complete(ChatResult(error = ChatError.REQUEST_FAILED)) }
                }, onDismiss = state::dismissReview, canForward = !protected && capabilities.canForward)
            }
        }
    }
}
