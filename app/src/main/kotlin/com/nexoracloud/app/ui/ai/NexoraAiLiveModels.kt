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

data class AiLiveChatMessage(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val text: String,
    val model: String = "",
    val isError: Boolean = false,
    val searchQuery: String? = null,
    val navigateRoute: String? = null,
    val photoUri: Uri? = null,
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
    val attachedPhotoUri: Uri? = null,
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
    text = "Halo! Saya Nexora AI Live. Ucapkan, tulis perintah apa saja, atau lampirkan foto untuk dianalisis langsung.",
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

    fun attachPhoto(uri: Uri?) {
        _ui.update {
            it.copy(
                attachedPhotoUri = uri,
                showInlineComposer = if (uri != null) true else it.showInlineComposer,
                statusNote = if (uri != null) "Foto terlampir — ajukan pertanyaan atau kirim analisis." else "Siap diperintah...",
            )
        }
    }

    fun clearConversation() {
        _ui.update {
            it.copy(
                messages = listOf(defaultWelcomeMessage()),
                pendingQueue = emptyList(),
                undoSnapshot = null,
                auditLog = emptyList(),
                attachedPhotoUri = null,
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
        val photoUri = _ui.value.attachedPhotoUri
        val cmd = raw.trim().ifBlank {
            if (photoUri != null) "Analisis isi foto ini, teks penting/identitas jika ada, dan saran nama file." else ""
        }
        if (cmd.isEmpty() || _ui.value.busy) return
        voiceEngine.stopSpeaking()
        _ui.update { cur ->
            cur.copy(
                inputDraft = "",
                attachedPhotoUri = null,
                busy = true,
                statusNote = if (photoUri != null) "Menganalisis foto dengan Gemini Vision…" else "Memproses perintah…",
                messages = cur.messages + AiLiveChatMessage(isUser = true, text = cmd, photoUri = photoUri),
            )
        }
        voiceEngine.setProcessing(true)

        scope.launch {
            try {
                if (photoUri != null) {
                    handlePhotoQuestion(photoUri, cmd, fromVoice)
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

    private suspend fun handlePhotoQuestion(
        photoUri: Uri,
        question: String,
        fromVoice: Boolean,
    ) {
        val (cloudOk, reason) = HybridAiCoordinator.canUseCloud(appContext, settings)
        if (!cloudOk) {
            val msg = "${reason ?: "Cloud AI nonaktif."} Aktifkan mode Hibrida/Cloud AI di Pusat AI untuk analisis foto langsung."
            appendAssistantMessage(msg, isError = true, speakReply = fromVoice)
            return
        }
        val bmp = HybridAiCoordinator.decodeImageForVision(appContext, photoUri, maxPx = 1024)
        if (bmp == null) {
            appendAssistantMessage("Gagal membaca gambar terpilih.", isError = true, speakReply = fromVoice)
            return
        }
        try {
            val (reply, model) = GeminiAiService.askAboutPhoto(
                bitmap = bmp,
                question = question,
                onStreamText = { txt ->
                    _ui.update { it.copy(statusNote = "Membaca foto (${txt.length} karakter)…") }
                },
            )
            recordAudit(
                commandText = question,
                actionLabel = "Analisis Foto Vision",
                summary = reply.take(90),
                status = AiAuditStatus.SUCCESS,
            )
            _ui.update { it.copy(statusNote = "Analisis foto selesai.") }
            appendAssistantMessage(
                text = reply,
                model = "Gemini Vision ($model)",
                isError = false,
                speakReply = fromVoice || _ui.value.liveTalkActive,
            )
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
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
