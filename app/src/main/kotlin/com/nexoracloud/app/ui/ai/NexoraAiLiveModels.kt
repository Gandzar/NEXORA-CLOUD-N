package com.nexoracloud.app.ui.ai

import android.content.Context
import android.net.Uri
import com.nexoracloud.app.ai.AiActionOutcome
import com.nexoracloud.app.ai.AiCommandAction
import com.nexoracloud.app.ai.AiCommandExecutor
import com.nexoracloud.app.ai.AiCommandPlan
import com.nexoracloud.app.ai.AiVoicePhase
import com.nexoracloud.app.ai.GeminiAiService
import com.nexoracloud.app.ai.HybridAiCoordinator
import com.nexoracloud.app.ai.MultimodalKind
import com.nexoracloud.app.ai.NexoraVoiceEngine
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AiLiveDisplayMode {
    HIDDEN,
    COMPACT,
    MEDIUM,
    FULL,
}

enum class AiAuditStatus {
    SUCCESS,
    DENIED,
    CANCELLED,
    UNDONE,
}

data class AiAuditLogEntry(
    val id: Long = System.nanoTime(),
    val timeLabel: String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()),
    val commandText: String,
    val actionLabel: String,
    val summary: String,
    val status: AiAuditStatus,
)

data class AiAttachedMedia(
    val uri: Uri,
    val name: String,
    val mime: String,
    val kind: MultimodalKind,
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val badgeLabel: String = "",
)

data class AiLiveChatMessage(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val text: String,
    val model: String = "",
    val isError: Boolean = false,
    val searchQuery: String? = null,
    val navigateRoute: String? = null,
    val mediaUri: Uri? = null,
    val mediaKind: MultimodalKind? = null,
    val mediaLabel: String = "",
)

data class PendingAiConfirmation(
    val commandText: String,
    val action: AiCommandAction,
)

data class AiUndoSnapshot(
    val label: String,
    val summary: String,
    val onUndo: suspend () -> String,
)

data class NexoraAiLiveUiState(
    val mode: AiLiveDisplayMode = AiLiveDisplayMode.HIDDEN,
    val lastExpandedMode: AiLiveDisplayMode = AiLiveDisplayMode.MEDIUM,
    val liveTalkActive: Boolean = false,
    val showInlineComposer: Boolean = false,
    val inputDraft: String = "",
    val attachedMedia: AiAttachedMedia? = null,
    val busy: Boolean = false,
    val statusNote: String = "Siap diperintah...",
    val messages: List<AiLiveChatMessage> = listOf(defaultWelcomeMessage()),
    val pendingQueue: List<PendingAiConfirmation> = emptyList(),
    val undoSnapshot: AiUndoSnapshot? = null,
    val auditLog: List<AiAuditLogEntry> = emptyList(),
) {
    val pendingConfirmation: PendingAiConfirmation?
        get() = pendingQueue.firstOrNull()
}

private fun defaultWelcomeMessage(): AiLiveChatMessage = AiLiveChatMessage(
    isUser = false,
    text = "Halo! Saya Nexora AI Live. Ucapkan, tulis perintah, atau lampirkan video, audio, dokumen, maupun foto untuk dianalisis mendalam.",
)

class NexoraAiLiveController(
    private val appContext: Context,
    private val settings: SettingsStore,
    private val voiceEngine: NexoraVoiceEngine,
    private val scope: CoroutineScope,
    private val onSearchQuery: (String) -> Unit,
    private val onNavigateRoute: (String) -> Unit,
    private val onRequestDeleteItems: (List<MediaItem>, Boolean) -> Unit,
    private val onMediaChanged: () -> Unit,
) {
    private val _ui = MutableStateFlow(NexoraAiLiveUiState())
    val ui: StateFlow<NexoraAiLiveUiState> = _ui.asStateFlow()

    val voicePhase: StateFlow<AiVoicePhase> = voiceEngine.phase
    val voiceAmplitude: StateFlow<Float> = voiceEngine.amplitude
    val partialTranscript: StateFlow<String> = voiceEngine.partialText

    fun openFromTopBar() {
        _ui.update { cur ->
            val target = if (cur.mode == AiLiveDisplayMode.HIDDEN) {
                cur.lastExpandedMode.takeIf { it == AiLiveDisplayMode.MEDIUM || it == AiLiveDisplayMode.FULL }
                    ?: AiLiveDisplayMode.MEDIUM
            } else if (cur.mode == AiLiveDisplayMode.COMPACT) {
                cur.lastExpandedMode
            } else {
                cur.mode
            }
            cur.copy(mode = target, statusNote = "Siap diperintah...")
        }
    }

    fun setMode(next: AiLiveDisplayMode) {
        if (next == AiLiveDisplayMode.HIDDEN || next == AiLiveDisplayMode.COMPACT) {
            voiceEngine.stopListening()
            voiceEngine.stopSpeaking()
        }
        _ui.update { cur ->
            val expanded = if (next == AiLiveDisplayMode.MEDIUM || next == AiLiveDisplayMode.FULL) next else cur.lastExpandedMode
            cur.copy(
                mode = next,
                lastExpandedMode = expanded,
                liveTalkActive = if (next == AiLiveDisplayMode.HIDDEN) false else cur.liveTalkActive,
            )
        }
    }

    fun toggleInlineComposer() {
        _ui.update { it.copy(showInlineComposer = !it.showInlineComposer) }
    }

    fun updateDraft(text: String) {
        _ui.update { it.copy(inputDraft = text) }
    }

    fun attachMedia(uri: Uri?) {
        if (uri == null) {
            _ui.update { it.copy(attachedMedia = null, statusNote = "Siap diperintah...") }
            return
        }
        val initialName = uri.lastPathSegment?.substringAfterLast('/') ?: "lampiran"
        _ui.update {
            it.copy(
                attachedMedia = AiAttachedMedia(
                    uri = uri,
                    name = initialName,
                    mime = appContext.contentResolver.getType(uri).orEmpty(),
                    kind = MultimodalKind.OTHER,
                    badgeLabel = "Memeriksa…",
                ),
                showInlineComposer = true,
                statusNote = "Memeriksa lampiran media…",
            )
        }
        scope.launch {
            val summary = HybridAiCoordinator.inspectAttachmentSummary(appContext, uri)
            _ui.update { cur ->
                if (cur.attachedMedia?.uri != uri) cur
                else cur.copy(
                    attachedMedia = AiAttachedMedia(
                        uri = uri,
                        name = summary.displayName,
                        mime = summary.mimeType,
                        kind = summary.kind,
                        sizeBytes = summary.sizeBytes,
                        durationMs = summary.durationMs,
                        badgeLabel = summary.badgeLabel,
                    ),
                    statusNote = "${summary.kind.label} terlampir (${summary.badgeLabel}) — ajukan pertanyaan atau kirim analisis.",
                )
            }
        }
    }

    fun clearConversation() {
        _ui.update {
            it.copy(
                messages = listOf(defaultWelcomeMessage()),
                pendingQueue = emptyList(),
                undoSnapshot = null,
                auditLog = emptyList(),
                attachedMedia = null,
                statusNote = "Riwayat percakapan & audit dibersihkan.",
            )
        }
    }

    fun startSingleVoiceNote() {
        _ui.update { it.copy(liveTalkActive = false, statusNote = "Mendengarkan pesan suara…") }
        beginListeningInternal()
    }

    fun toggleLiveTalk() {
        val currentlyLive = _ui.value.liveTalkActive
        if (currentlyLive) {
            voiceEngine.stopListening()
            voiceEngine.stopSpeaking()
            _ui.update { it.copy(liveTalkActive = false, statusNote = "Mode Live dijeda.") }
        } else {
            _ui.update { it.copy(liveTalkActive = true, statusNote = "Mode Live Aktif — silakan bicara…") }
            beginListeningInternal()
        }
    }

    fun stopVoiceNow() {
        voiceEngine.stopListening()
        voiceEngine.stopSpeaking()
        _ui.update { it.copy(liveTalkActive = false, statusNote = "Siap diperintah...") }
    }

    private fun beginListeningInternal() {
        voiceEngine.startListening(
            onFinalResult = { spoken ->
                _ui.update { it.copy(statusNote = "Memahami: \"$spoken\"") }
                submitCommand(spoken, fromVoice = true)
            },
            onError = { err ->
                _ui.update {
                    it.copy(
                        liveTalkActive = false,
                        statusNote = err,
                        messages = it.messages + AiLiveChatMessage(isUser = false, text = err, isError = true),
                    )
                }
            },
        )
    }

    fun submitCommand(raw: String, fromVoice: Boolean = false) {
        val media = _ui.value.attachedMedia
        val cmd = raw.trim().ifBlank {
            when (media?.kind) {
                MultimodalKind.VIDEO -> "Analisis video ini secara mendalam: alur waktu adegan (mm:ss), aksi, objek, teks, audio, nuansa, dan detail teknis."
                MultimodalKind.AUDIO -> "Analisis audio ini: transkrip/ringkasan ucapan, suasana, musik latar, dan metadata teknis."
                MultimodalKind.DOCUMENT -> "Analisis dokumen ini: maksud & konteks, poin penting, teks/data utama, dan struktur berkas."
                MultimodalKind.IMAGE -> "Analisis isi foto ini secara kontekstual & teknis, teks penting jika ada, dan saran nama file."
                MultimodalKind.OTHER -> "Jelaskan isi, fungsi, dan metadata teknis berkas terlampir ini."
                null -> ""
            }
        }
        if (cmd.isEmpty() || _ui.value.busy) return
        voiceEngine.stopSpeaking()
        _ui.update { cur ->
            cur.copy(
                inputDraft = "",
                attachedMedia = null,
                busy = true,
                statusNote = if (media != null) "Menganalisis ${media.kind.label.lowercase()} dengan Gemini…" else "Memproses perintah…",
                messages = cur.messages + AiLiveChatMessage(
                    isUser = true,
                    text = cmd,
                    mediaUri = media?.uri,
                    mediaKind = media?.kind,
                    mediaLabel = media?.let { "${it.name} (${it.badgeLabel.ifBlank { it.kind.label }})" }.orEmpty(),
                ),
            )
        }
        voiceEngine.setProcessing(true)

        scope.launch {
            try {
                if (media != null) {
                    handleMultimodalAttachmentQuestion(media, cmd, fromVoice)
                    return@launch
                }

                val (cloudOk, reason) = HybridAiCoordinator.canUseCloud(appContext, settings)
                val historySummary = _ui.value.messages
                    .takeLast(4)
                    .joinToString("\n") { m -> if (m.isUser) "Pengguna: ${m.text}" else "Nexora AI: ${m.text}" }

                val plan: AiCommandPlan = if (!cloudOk) {
                    if (settings.aiEngineMode == SettingsStore.AI_MODE_CLOUD) {
                        val msg = reason ?: "Cloud AI tidak tersedia saat ini."
                        appendAssistantMessage(msg, isError = true, speakReply = fromVoice)
                        return@launch
                    }
                    AiCommandExecutor.planLocalCommand(cmd, appContext)
                } else {
                    val contextSummary = HybridAiCoordinator.buildContextSummary(appContext, settings)
                    GeminiAiService.planCommand(
                        userCommand = cmd,
                        appContextSummary = contextSummary,
                        conversationContext = historySummary,
                        onStreamText = { partial ->
                            _ui.update { it.copy(statusNote = "Merencanakan (${partial.length} karakter)…") }
                        },
                    )
                }

                var spokenReply = plan.reply.ifBlank { "Perintah dipahami." }
                var resultSearch: String? = null
                var resultRoute: String? = null
                val queued = ArrayList<PendingAiConfirmation>()

                for (act in plan.actions) {
                    if (act.type.equals("ANSWER_ONLY", ignoreCase = true)) continue
                    if (AiCommandExecutor.requiresUserConfirmation(act, settings)) {
                        queued += PendingAiConfirmation(commandText = cmd, action = act)
                    } else {
                        val outcome = AiCommandExecutor.execute(appContext, settings, act)
                        applyOutcomeSideEffects(cmd, act.label.ifBlank { act.type }, outcome)
                        if (outcome.searchQuery != null) resultSearch = outcome.searchQuery
                        if (outcome.navigateRoute != null) resultRoute = outcome.navigateRoute
                        if (outcome.message.isNotBlank() && outcome.message != spokenReply) {
                            spokenReply = "$spokenReply\n${outcome.message}"
                        }
                    }
                }

                if (queued.isNotEmpty()) {
                    val labels = queued.joinToString(", ") { it.action.label.ifBlank { it.action.type } }
                    spokenReply = "$spokenReply\nKonfirmasi diperlukan untuk: $labels."
                }

                _ui.update { cur ->
                    val mergedQueue = cur.pendingQueue + queued
                    cur.copy(
                        pendingQueue = mergedQueue,
                        statusNote = if (mergedQueue.isNotEmpty()) {
                            "Menunggu konfirmasi (${mergedQueue.size} antrean)…"
                        } else {
                            "Siap diperintah..."
                        },
                    )
                }
                appendAssistantMessage(
                    text = spokenReply.trim(),
                    model = plan.modelUsed,
                    isError = false,
                    searchQuery = resultSearch,
                    navigateRoute = resultRoute,
                    speakReply = fromVoice || _ui.value.liveTalkActive,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val err = "Gagal memproses perintah: ${e.localizedMessage ?: "Kesalahan tidak diketahui."}"
                appendAssistantMessage(err, isError = true, speakReply = false)
            } finally {
                voiceEngine.setProcessing(false)
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun handleMultimodalAttachmentQuestion(
        media: AiAttachedMedia,
        question: String,
        fromVoice: Boolean,
    ) {
        val (cloudOk, reason) = HybridAiCoordinator.canUseCloud(appContext, settings)
        if (!cloudOk) {
            val msg = "${reason ?: "Cloud AI nonaktif."} Aktifkan mode Hibrida/Cloud AI di Pusat AI untuk analisis multimodal langsung."
            appendAssistantMessage(msg, isError = true, speakReply = fromVoice)
            return
        }
        _ui.update { it.copy(statusNote = "Menyiapkan ${media.kind.label.lowercase()} (${media.badgeLabel})…") }
        val extracted = HybridAiCoordinator.prepareAttachmentForAi(appContext, media.uri, media.mime, media.name)
        try {
            val (reply, model) = GeminiAiService.askAboutMultimodal(
                extracted = extracted,
                question = question,
                onStreamText = { txt ->
                    _ui.update { it.copy(statusNote = "Menganalisis ${media.kind.label.lowercase()} (${txt.length} karakter)…") }
                },
            )
            recordAudit(
                commandText = question,
                actionLabel = "Analisis ${media.kind.label}",
                summary = "${media.name}: ${reply.take(70)}",
                status = AiAuditStatus.SUCCESS,
            )
            _ui.update { it.copy(statusNote = "Analisis ${media.kind.label.lowercase()} selesai.") }
            appendAssistantMessage(
                text = reply,
                model = "Gemini Multimodal ($model)",
                isError = false,
                speakReply = fromVoice || _ui.value.liveTalkActive,
            )
        } finally {
            extracted.cleanupBitmaps()
        }
    }

    fun confirmPendingAction() {
        val pending = _ui.value.pendingQueue.firstOrNull() ?: return
        _ui.update { cur ->
            cur.copy(
                pendingQueue = cur.pendingQueue.drop(1),
                busy = true,
                statusNote = "Menjalankan perintah…",
            )
        }
        scope.launch {
            try {
                val outcome = AiCommandExecutor.execute(appContext, settings, pending.action)
                applyOutcomeSideEffects(pending.commandText, pending.action.label.ifBlank { pending.action.type }, outcome)
                appendAssistantMessage(
                    text = outcome.message,
                    isError = !outcome.ok,
                    searchQuery = outcome.searchQuery,
                    navigateRoute = outcome.navigateRoute,
                    speakReply = _ui.value.liveTalkActive,
                )
            } finally {
                val remaining = _ui.value.pendingQueue.size
                _ui.update {
                    it.copy(
                        busy = false,
                        statusNote = if (remaining > 0) "Menunggu konfirmasi ($remaining tersisa)…" else "Siap diperintah...",
                    )
                }
            }
        }
    }

    fun cancelPendingAction() {
        val pending = _ui.value.pendingQueue.firstOrNull() ?: return
        val label = pending.action.label.ifBlank { pending.action.type }
        recordAudit(
            commandText = pending.commandText,
            actionLabel = label,
            summary = "Dibatalkan oleh pengguna",
            status = AiAuditStatus.CANCELLED,
        )
        _ui.update { cur ->
            val nextQueue = cur.pendingQueue.drop(1)
            cur.copy(
                pendingQueue = nextQueue,
                statusNote = if (nextQueue.isNotEmpty()) "Menunggu konfirmasi berikutnya…" else "Perintah dibatalkan.",
                messages = cur.messages + AiLiveChatMessage(
                    isUser = false,
                    text = "Perintah \"$label\" dibatalkan.",
                ),
            )
        }
    }

    fun triggerUndo() {
        val snap = _ui.value.undoSnapshot ?: return
        _ui.update { it.copy(undoSnapshot = null, busy = true, statusNote = "Membatalkan tindakan…") }
        scope.launch {
            try {
                val msg = runCatching { snap.onUndo() }.getOrElse { "Gagal Undo: ${it.message}" }
                onMediaChanged()
                recordAudit(
                    commandText = snap.label,
                    actionLabel = "Undo",
                    summary = msg,
                    status = AiAuditStatus.UNDONE,
                )
                _ui.update { cur ->
                    cur.copy(
                        busy = false,
                        statusNote = "Tindakan diurungkan.",
                        messages = cur.messages + AiLiveChatMessage(isUser = false, text = msg),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun applyOutcomeSideEffects(
        commandText: String,
        actionLabel: String,
        outcome: AiActionOutcome,
    ) {
        recordAudit(
            commandText = commandText,
            actionLabel = actionLabel,
            summary = outcome.message,
            status = if (outcome.ok) AiAuditStatus.SUCCESS else AiAuditStatus.DENIED,
        )
        if (outcome.pendingDeleteItems.isNotEmpty()) {
            onRequestDeleteItems(outcome.pendingDeleteItems, outcome.bypassConfirmationRequested)
        }
        val undoFn = outcome.undoBlock
        if (outcome.ok && undoFn != null) {
            _ui.update { cur ->
                cur.copy(
                    undoSnapshot = AiUndoSnapshot(
                        label = outcome.undoLabel ?: "Urungkan $actionLabel",
                        summary = outcome.message,
                        onUndo = undoFn,
                    ),
                )
            }
        }
        if (outcome.ok && (outcome.undoBlock != null || outcome.pendingDeleteItems.isNotEmpty())) {
            onMediaChanged()
        }
        outcome.navigateRoute?.let { r ->
            onNavigateRoute(r)
            setMode(AiLiveDisplayMode.COMPACT)
        }
        outcome.searchQuery?.let { q ->
            onSearchQuery(q)
        }
    }

    private fun recordAudit(
        commandText: String,
        actionLabel: String,
        summary: String,
        status: AiAuditStatus,
    ) {
        _ui.update { cur ->
            val entry = AiAuditLogEntry(
                commandText = commandText,
                actionLabel = actionLabel,
                summary = summary,
                status = status,
            )
            cur.copy(auditLog = (listOf(entry) + cur.auditLog).take(15))
        }
    }

    private fun appendAssistantMessage(
        text: String,
        model: String = "",
        isError: Boolean = false,
        searchQuery: String? = null,
        navigateRoute: String? = null,
        speakReply: Boolean = false,
    ) {
        _ui.update { cur ->
            cur.copy(
                messages = cur.messages + AiLiveChatMessage(
                    isUser = false,
                    text = text,
                    model = model,
                    isError = isError,
                    searchQuery = searchQuery,
                    navigateRoute = navigateRoute,
                ),
            )
        }
        val shouldSpeak = speakReply && settings.aiVoiceTts && !isError
        if (shouldSpeak) {
            voiceEngine.speak(text) {
                if (_ui.value.liveTalkActive && _ui.value.mode == AiLiveDisplayMode.MEDIUM) {
                    _ui.update { it.copy(statusNote = "Mode Live: giliran Anda bicara…") }
                    beginListeningInternal()
                }
            }
        } else if (_ui.value.liveTalkActive && !isError) {
            _ui.update { it.copy(liveTalkActive = false) }
        }
    }
}
