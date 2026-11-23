package com.badnng.moe

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnng.moe.chat.*
import com.badnng.moe.media.LocalAttachmentClipboard
import com.badnng.moe.media.ClipboardAttachmentContent
import com.badnng.moe.media.MediaPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

internal val LocalAttachmentPasteRequest = staticCompositionLocalOf<(() -> Unit)?> { null }
internal val LocalClipboardPasteActive = staticCompositionLocalOf { false }

/** Clipboard input is staged only after an editor shortcut and sent only after explicit confirmation. */
@Composable
internal fun ClipboardPasteHost(snapshot: ChatSnapshot, features: ChatFeatureActions,
    prepare: suspend (ClipboardAttachmentContent) -> PreparedClipboardBatch = { prepareClipboardBatch(it) },
    composerDraft: (ChatToken) -> TextFieldValue = { TextFieldValue() },
    composerDraftRevision: (ChatToken) -> Long = { 0 },
    onComposerDraftAccepted: (ComposerDraftTransfer) -> Unit = {},
    content: @Composable () -> Unit) {
    val inheritedFocusReturn = LocalComposerModalFocusReturn.current
    val modalFocusReturn = inheritedFocusReturn ?: remember { ComposerModalFocusReturn() }
    if (inheritedFocusReturn == null) ComposerModalFocusReturnEffect(modalFocusReturn)
    val clipboard = LocalAttachmentClipboard.current
    val scope = rememberCoroutineScope()
    val latestSnapshot by rememberUpdatedState(snapshot)
    val currentComposerDraft by rememberUpdatedState(composerDraft)
    val currentComposerDraftRevision by rememberUpdatedState(composerDraftRevision)
    val currentDraftAccepted by rememberUpdatedState(onComposerDraftAccepted)
    var revision by remember { mutableLongStateOf(0) }
    var sourceToken by remember { mutableStateOf<ChatToken?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var batch by remember { mutableStateOf<PreparedClipboardBatch?>(null) }
    var retainedBatch by remember { mutableStateOf<PreparedClipboardBatch?>(null) }
    var caption by remember { mutableStateOf(TextFieldValue()) }
    var sendAsFile by remember { mutableStateOf(false) }
    var groupAlbum by remember { mutableStateOf(false) }
    var captionAbove by remember { mutableStateOf(false) }
    var itemOrder by remember { mutableStateOf(emptyList<Int>()) }
    var draftTransfer by remember { mutableStateOf<ComposerDraftTransfer?>(null) }
    var preparationFailed by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf<ClipboardSendQueue?>(null) }
    var queueTick by remember { mutableIntStateOf(0) }
    var dialogMounted by remember { mutableStateOf(false) }
    var focusIntent by remember { mutableStateOf<ComposerModalFocusReturn.Intent?>(null) }
    fun close(returnFocus: Boolean) {
        val confirmedFocusIntent = focusIntent
        focusIntent = null
        revision++
        job?.cancel()
        job = null
        preparing = false
        batch?.close()
        batch = null
        queue = null
        preparationFailed = false
        sourceToken = null
        draftTransfer = null
        if (returnFocus) modalFocusReturn.accepted(confirmedFocusIntent) { !dialogMounted }
        else modalFocusReturn.cancel(confirmedFocusIntent)
    }
    fun cancel() = close(returnFocus = false)
    LaunchedEffect(snapshot.token, snapshot.enabled, snapshot.editTarget?.id, snapshot.botStart) {
        if (sourceToken != null && (!snapshot.enabled || sourceToken != snapshot.token || snapshot.editTarget != null ||
                snapshot.botStart != BotStartState.HIDDEN)) cancel()
    }
    DisposableEffect(Unit) { onDispose { job?.cancel(); batch?.close(); retainedBatch?.close() } }
    val request: (() -> Unit)? = clipboard?.takeIf { snapshot.editTarget == null }?.let { native -> ({
        val source = latestSnapshot
        if (source.enabled && source.editTarget == null && source.botStart == BotStartState.HIDDEN &&
            !preparing && !dialogMounted && batch == null && !preparationFailed &&
            source.selected?.id == source.token.chatId && source.token.chatId != null) {
            sourceToken = source.token
            val capturedRevision = ++revision
            preparing = true
            sendAsFile = source.selected?.let { !it.canSendPhotos && it.canSendDocuments } == true
            groupAlbum = false
            captionAbove = false
            itemOrder = emptyList()
            draftTransfer = ComposerDraftTransfer(source.token, currentComposerDraft(source.token), currentComposerDraftRevision(source.token))
            caption = checkNotNull(draftTransfer).caption
            job = scope.launch {
                var prepared: PreparedClipboardBatch? = null
                try {
                    val input = native.readAttachments()
                    if (input == null) {
                        if (revision == capturedRevision) cancel()
                        return@launch
                    }
                    prepared = prepare(input)
                    if (isActive && revision == capturedRevision && latestSnapshot.token == source.token && latestSnapshot.editTarget == null) {
                        batch = prepared
                        itemOrder = prepared.items.indices.toList()
                        retainedBatch?.close()
                        retainedBatch = prepared.retainForDisplay()
                        prepared = null
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (revision == capturedRevision && latestSnapshot.token == source.token && latestSnapshot.editTarget == null) preparationFailed = true
                } finally {
                    prepared?.close()
                    if (revision == capturedRevision) { preparing = false; job = null }
                }
            }
        }
    }) }
    LaunchedEffect(snapshot, queue, queueTick) {
        val sending = queue ?: return@LaunchedEffect
        val previousPhase = sending.phase
        sending.observe(snapshot)
        val next = sending.next(snapshot)
        if (previousPhase != sending.phase) queueTick++
        if (sending.phase == ClipboardQueuePhase.COMPLETE || sending.phase == ClipboardQueuePhase.STALE)
            close(returnFocus = sending.phase == ClipboardQueuePhase.COMPLETE)
        else if (next != null) {
            val dispatchedDraft = draftTransfer
            var completionHandled = false
            val complete: (ChatResult<AlbumSubmission>) -> Unit = { result ->
                scope.launch {
                    if (completionHandled) return@launch
                    completionHandled = true
                    val accepted = result.error == null && result.value == AlbumSubmission.ACCEPTED
                    val unconfirmed = result.error == null && result.value == AlbumSubmission.UNCONFIRMED
                    if (accepted && latestSnapshot.enabled &&
                        latestSnapshot.token == sending.token && latestSnapshot.editTarget == null) {
                        // Stopping the remaining queue cannot recall its already dispatched item.
                        // A matching accepted item still consumes only its borrowed source draft.
                        dispatchedDraft?.let(currentDraftAccepted)
                        if (draftTransfer === dispatchedDraft) draftTransfer = null
                    }
                    if (queue === sending) {
                        val acceptedCaption = sending.index == 0 && accepted
                        if (unconfirmed) sending.markUnconfirmed(next.requestId, latestSnapshot)
                        else sending.complete(next.requestId,
                            if (accepted) ChatResult(Unit) else ChatResult(error = result.error ?: ChatError.REQUEST_FAILED, code = result.code),
                            latestSnapshot)
                        if (sending.phase == ClipboardQueuePhase.FAILED || sending.phase == ClipboardQueuePhase.UNCONFIRMED)
                            modalFocusReturn.cancel(focusIntent)
                        // Once the file carrying the shared caption is accepted, a later
                        // file's retry must not reuse that caption. The user may explicitly
                        // write a new caption for the remaining files after a failure.
                        if (acceptedCaption) caption = TextFieldValue()
                        queueTick++
                        if (sending.phase == ClipboardQueuePhase.COMPLETE || sending.phase == ClipboardQueuePhase.STALE)
                            close(returnFocus = sending.phase == ClipboardQueuePhase.COMPLETE)
                    }
                }
            }
            try {
                if (next.isAlbum) {
                    val attachments = next.items.map { item ->
                        AlbumAttachment(item.attachment.copy(lease = item.lease ?: item.attachment.lease), item.asPhoto)
                    }
                    features.submitClipboardAlbum(sending.token, attachments, next.caption, sending.captionAbove, complete)
                } else {
                    val item = next.item
                    val completeSingle: (ChatResult<Unit>) -> Unit = { result ->
                        complete(if (result.error == null && result.value != null) ChatResult(AlbumSubmission.ACCEPTED)
                            else ChatResult(error = result.error ?: ChatError.REQUEST_FAILED, code = result.code))
                    }
                    if (item.asPhoto) features.submitClipboardPhoto(sending.token, item.attachment.path, next.caption, item.lease, completeSingle)
                    else {
                        // Clipboard videos keep their existing file route when grouping is off.
                        val attachment = if (item.attachment.kind == AttachmentKind.VIDEO) with(item.attachment) {
                            LocalAttachment(AttachmentKind.FILE, path, fileName, size, source = source)
                        } else item.attachment.copy(lease = item.lease ?: item.attachment.lease)
                        features.submitClipboardFile(sending.token, attachment, next.caption, completeSingle)
                    }
                }
            } catch (_: Exception) {
                complete(if (next.isAlbum) ChatResult(AlbumSubmission.UNCONFIRMED) else ChatResult(error = ChatError.REQUEST_FAILED))
            }
        }
    }
    val open = preparing || batch != null || preparationFailed
    CompositionLocalProvider(LocalAttachmentPasteRequest provides request, LocalClipboardPasteActive provides (open || dialogMounted),
        LocalComposerModalFocusReturn provides modalFocusReturn) {
        Box(Modifier.fillMaxSize().then(if (inheritedFocusReturn == null)
            Modifier.observeComposerModalFocusInput(modalFocusReturn) else Modifier)) { content() }
        WindowDialog(show = open, title = "粘贴附件", maxWidth = 520.dp, onDismissRequest = ::cancel) {
            DisposableEffect(Unit) {
                dialogMounted = true
                onDispose {
                    dialogMounted = false
                    retainedBatch?.close()
                    retainedBatch = null
                }
            }
            val shown = batch ?: retainedBatch
            // This discrete tick publishes the pure queue's phase/index to the dialog.
            val phase = remember(queueTick, queue) { queue?.phase }
            val sending = phase == ClipboardQueuePhase.WAITING || phase == ClipboardQueuePhase.READY
            val unconfirmed = phase == ClipboardQueuePhase.UNCONFIRMED
            val orderedItems = shown?.let { current -> itemOrder.map(current.items::get) }.orEmpty()
            val unsentItems = queue?.remainingItems ?: orderedItems
            val canChooseFileMode = unsentItems.any { it.asPhoto }
            val groupable = unsentItems.canSendAsClipboardAlbum()
            val canChangeOptions = !sending && !unconfirmed && batch != null && snapshot.token == sourceToken
            val groupPermission = snapshot.selected?.let { chat ->
                unsentItems.all { if (it.asPhoto) chat.canSendPhotos else chat.canSendVideos }
            } == true
            Column(Modifier.fillMaxWidth().heightIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    preparing -> Text("正在读取剪贴板附件……", fontSize = 13.sp)
                    preparationFailed -> Text("无法读取附件。请检查文件是否仍然可用，图片是否过大。", fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.error)
                    shown != null -> {
                        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (orderedItems.canSendAsClipboardAlbum()) {
                                ClipboardAlbumOrder(orderedItems, enabled = canChangeOptions && queue == null, onMove = { from, to ->
                                    if (batch != null && queue == null && sourceToken == latestSnapshot.token &&
                                        from in itemOrder.indices && to in itemOrder.indices && from != to) {
                                        itemOrder = itemOrder.toMutableList().apply { add(to, removeAt(from)) }
                                    }
                                })
                            } else {
                                orderedItems.firstOrNull { it.asPhoto }?.let { photo ->
                                    MediaPreview(photo.attachment.path, MediaFormat.PHOTO,
                                        Modifier.fillMaxWidth().height(190.dp).chatSquircleClip(15.dp), animate = false,
                                        contentDescription = "待发送图片", sourceLease = photo.lease)
                                }
                                orderedItems.forEachIndexed { index, item ->
                                    Text("${index + 1}. ${item.attachment.fileName}" + if (item.asPhoto && !sendAsFile) " · 图片" else " · 文件",
                                        fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        RichTextEditor(caption, { caption = it }, "说明（可选）", enabled = !sending && !unconfirmed,
                            maxLines = 3, compactControls = true)
                        if (canChooseFileMode) {
                            val canChangeMode = canChangeOptions &&
                                (sendAsFile || snapshot.selected?.canSendDocuments == true)
                            ClipboardAttachmentSwitch("以文件形式发送", sendAsFile, canChangeMode) { checked ->
                                sendAsFile = checked
                                if (checked) groupAlbum = false
                            }
                        }
                        if (!sendAsFile && groupable) ClipboardAttachmentSwitch("合并项目", groupAlbum,
                            canChangeOptions && (groupAlbum || groupPermission)) { groupAlbum = it }
                        if (!sendAsFile && groupable && groupAlbum && caption.text.isNotBlank())
                            ClipboardAttachmentSwitch("说明显示在媒体上方", captionAbove, canChangeOptions) { captionAbove = it }
                        queue?.failure?.let { ChatErrorText(it) }
                        if (unconfirmed) Text("暂时无法确认相册是否已提交，请返回聊天查看。", fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.error)
                        if (sending) Text(if (queue?.groupAlbum == true) "正在提交相册……"
                            else "正在发送 ${((queue?.index ?: 0) + 1).coerceAtMost(shown.items.size)} / ${shown.items.size}……", fontSize = 12.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChatButton(if (sending) "停止后续发送" else "取消", onClick = ::cancel)
                    if (batch != null && !unconfirmed) ChatButton(if (queue?.phase == ClipboardQueuePhase.FAILED) "重试未发送部分" else "发送",
                        enabled = !sending && !snapshot.sendPending && snapshot.editTarget == null && snapshot.token == sourceToken,
                        primary = true, onClick = {
                            val items = queue?.remainingItems ?: batch?.let { current -> itemOrder.map(current.items::get) }.orEmpty()
                            if (items.isNotEmpty() && latestSnapshot.editTarget == null && sourceToken == latestSnapshot.token) {
                                focusIntent = modalFocusReturn.begin(latestSnapshot.token)
                                queue = ClipboardSendQueue(latestSnapshot.token, items, caption.richText().withMarkdownFormatting(),
                                    sendAsFile, groupAlbum && !sendAsFile && items.canSendAsClipboardAlbum(), captionAbove)
                            }
                        })
                }
            }
        }
    }
}

@Composable
private fun ClipboardAttachmentSwitch(label: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().chatSquircleSurface(MiuixTheme.colorScheme.secondaryContainer, 15.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp)
        Switch(checked, null, enabled = enabled, modifier = Modifier.clearAndSetSemantics {})
    }
}
