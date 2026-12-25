package com.nexoracloud.app.ui.ai

import android.content.Context
import android.net.Uri
import com.nexoracloud.app.Graph
import com.nexoracloud.app.ai.AiActionOutcome
import com.nexoracloud.app.ai.AiCommandAction
import com.nexoracloud.app.ai.AiCommandExecutor
import com.nexoracloud.app.ai.AiCommandPlan
import com.nexoracloud.app.ai.AiVoicePhase
import com.nexoracloud.app.ai.GeminiAiService
import com.nexoracloud.app.ai.HybridAiCoordinator
import com.nexoracloud.app.ai.MultimodalKind
import com.nexoracloud.app.ai.NexoraVoiceEngine
import com.nexoracloud.app.ai.SmartDeletePartition
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val liveFullScreenOpen: Boolean = false,
    val showInlineComposer: Boolean = true,
    val inputDraft: String = "",
    val attachedMedia: AiAttachedMedia? = null,
    val busy: Boolean = false,
    val streamingText: String = "",
    val statusNote: String = "Siap diperintah...",
    val messages: List<AiLiveChatMessage> = listOf(defaultWelcomeMessage()),
    val pendingQueue: List<PendingAiConfirmation> = emptyList(),
    val pendingSmartDelete: SmartDeletePartition? = null,
    val errorActionType: AiErrorActionType? = null,
    val errorActionMessage: String? = null,
    val undoSnapshot: AiUndoSnapshot? = null,
    val auditLog: List<AiAuditLogEntry> = emptyList(),
) {
    val pendingConfirmation: PendingAiConfirmation?
        get() = pendingQueue.firstOrNull()
}

private fun defaultWelcomeMessage(): AiLiveChatMessage = AiLiveChatMessage(
    isUser = false,
    text = "Halo! Saya Nexora AI. Tulis, ucapkan perintah, atau lampirkan foto/video/dokumen — saya bisa mencari wajah, menghapus dengan perlindungan OCR sensitif, mengatur setelan, dan mengelola penyimpanan Anda.",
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
    private val onRequestRealDeleteItems: ((items: List<MediaItem>, protectedCount: Int, targetStorage: String, bypass: Boolean) -> Unit)? = null,
) {
    private val _ui = MutableStateFlow(NexoraAiLiveUiState())
    val ui: StateFlow<NexoraAiLiveUiState> = _ui.asStateFlow()

    val voicePhase: StateFlow<AiVoicePhase> = voiceEngine.phase
    val voiceAmplitude: StateFlow<Float> = voiceEngine.amplitude
    val partialTranscript: StateFlow<String> = voiceEngine.partialText
    private var liveTransientRetries = 0

    companion object {
        private val attachedFaceNameRegex = Regex("(?i)(?:ini\\s+(?:namanya|adalah|foto)|namanya|kenalin\\s+ini|daftar(?:kan)?\\s+wajah)\\s+([\\p{L}0-9'\\- ]{2,30})")
    }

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

    /** Dipanggil oleh Deep Link / App Actions: buka Nexora AI Live, isi perintah, dan langsung jalankan. */
    fun openAndRunCommand(rawCommand: String, sourceLabel: String = "Deep Link") {
        val clean = rawCommand.trim()
        if (clean.isEmpty()) {
            openFromTopBar()
            return
        }
        _ui.update { cur ->
            cur.copy(
                mode = AiLiveDisplayMode.MEDIUM,
                lastExpandedMode = AiLiveDisplayMode.MEDIUM,
                liveFullScreenOpen = false,
                showInlineComposer = true,
                inputDraft = clean,
                statusNote = "Menjalankan perintah dari $sourceLabel…",
            )
        }
        submitCommand(clean, fromVoice = false)
    }

    /** Dipanggil ketika App Actions juga membuka tab tertentu sambil mengisi draf Nexora AI Live. */
    fun openWithDraftOnly(rawCommand: String, sourceLabel: String = "App Actions") {
        val clean = rawCommand.trim()
        _ui.update { cur ->
            cur.copy(
                mode = AiLiveDisplayMode.MEDIUM,
                lastExpandedMode = AiLiveDisplayMode.MEDIUM,
                liveFullScreenOpen = false,
                showInlineComposer = true,
                inputDraft = clean,
                statusNote = "Siap dari $sourceLabel.",
            )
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
                liveFullScreenOpen = if (next == AiLiveDisplayMode.HIDDEN || next == AiLiveDisplayMode.COMPACT) false else cur.liveFullScreenOpen,
            )
        }
    }

    fun toggleInlineComposer() {
        _ui.update { it.copy(showInlineComposer = !it.showInlineComposer) }
    }

    fun updateDraft(text: String) {
        _ui.update { it.copy(inputDraft = text) }
    }

    fun dismissErrorAction() {
        _ui.update { it.copy(errorActionType = null, errorActionMessage = null) }
    }

    fun switchToLocalMode() {
        settings.setAiEngineMode(SettingsStore.AI_MODE_LOCAL)
        _ui.update {
            it.copy(
                errorActionType = null,
                errorActionMessage = null,
                statusNote = "Mode Lokal (Offline ML Kit) aktif.",
                messages = it.messages + AiLiveChatMessage(
                    isUser = false,
                    text = "Beralih ke Mode Lokal (Offline). Pencarian OCR, klasterisasi wajah, dan penghapusan aman tetap berjalan langsung di perangkat.",
                    model = "Mode Lokal",
                ),
            )
        }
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
                    statusNote = "${summary.kind.label} terlampir (${summary.badgeLabel}) — ajukan pertanyaan atau beri nama wajah.",
                )
            }
        }
    }

    fun clearConversation() {
        _ui.update {
            it.copy(
                messages = listOf(defaultWelcomeMessage()),
                pendingQueue = emptyList(),
                pendingSmartDelete = null,
                errorActionType = null,
                errorActionMessage = null,
                undoSnapshot = null,
                auditLog = emptyList(),
                attachedMedia = null,
                streamingText = "",
                statusNote = "Riwayat percakapan & audit dibersihkan.",
            )
        }
    }

    fun startSingleVoiceNote() {
        _ui.update { it.copy(liveTalkActive = false, liveFullScreenOpen = false, statusNote = "Mendengarkan pesan suara…") }
        beginListeningInternal()
    }

    fun toggleLiveTalk() {
        val currentlyLive = _ui.value.liveTalkActive || _ui.value.liveFullScreenOpen
        if (currentlyLive) {
            voiceEngine.stopListening()
            voiceEngine.stopSpeaking()
            _ui.update {
                it.copy(
                    liveTalkActive = false,
                    liveFullScreenOpen = false,
                    statusNote = "Mode Live dijeda.",
                )
            }
        } else {
            _ui.update {
                it.copy(
                    liveTalkActive = true,
                    liveFullScreenOpen = true,
                    statusNote = "Mode Live Aktif — silakan bicara…",
                )
            }
            beginListeningInternal()
        }
    }

    fun returnFromLiveCanvasToChat() {
        voiceEngine.stopListening()
        _ui.update {
            it.copy(
                liveFullScreenOpen = false,
                liveTalkActive = false,
                mode = AiLiveDisplayMode.MEDIUM,
                statusNote = "Kembali ke percakapan.",
            )
        }
    }

    fun stopVoiceNow() {
        liveTransientRetries = 0
        voiceEngine.stopListening()
        voiceEngine.stopSpeaking()
        _ui.update {
            it.copy(
                liveTalkActive = false,
                liveFullScreenOpen = false,
                statusNote = "Siap diperintah...",
            )
        }
    }

    private fun beginListeningInternal() {
        voiceEngine.startListening(
            onFinalResult = { spoken ->
                liveTransientRetries = 0
                _ui.update { it.copy(statusNote = "Memahami: \"$spoken\"") }
                submitCommand(spoken, fromVoice = true)
            },
            onError = { err ->
                val isTransient = err.contains("Tidak ada suara terdeteksi", ignoreCase = true) ||
                    err.contains("Suara belum jelas", ignoreCase = true)
                val isPermission = err.contains("Izin mikrofon", ignoreCase = true)
                val cur = _ui.value
                if (isTransient && cur.liveFullScreenOpen && cur.liveTalkActive && liveTransientRetries < 1) {
                    liveTransientRetries++
                    _ui.update { it.copy(statusNote = "Belum terdengar jelas — silakan ulangi…") }
                    beginListeningInternal()
                } else if (isPermission) {
                    liveTransientRetries = 0
                    _ui.update { it.copy(liveTalkActive = false, liveFullScreenOpen = false) }
                    handleAiError(err, speakReply = false)
                } else {
                    liveTransientRetries = 0
                    _ui.update {
                        it.copy(
                            liveTalkActive = false,
                            statusNote = err,
                            messages = it.messages + AiLiveChatMessage(isUser = false, text = err, isError = true),
                        )
                    }
                }
            },
            onStatusHint = { hint ->
                _ui.update { it.copy(statusNote = hint) }
            },
        )
    }

    fun submitCommand(raw: String, fromVoice: Boolean = false) {
        val media = _ui.value.attachedMedia
        val cmd = raw.trim().ifBlank {
            when (media?.kind) {
                MultimodalKind.VIDEO -> "Analisis video ini secara mendalam: alur waktu adegan (mm:ss), aksi, objek, teks, audio, dan detail teknis."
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
                streamingText = "",
                errorActionType = null,
                errorActionMessage = null,
                statusNote = if (media != null) "Menganalisis ${media.kind.label.lowercase()}…" else "Memproses perintah…",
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
                    val faceNameMatch = attachedFaceNameRegex.find(cmd)
                    if (faceNameMatch != null && media.kind == MultimodalKind.IMAGE) {
                        handleAttachedFaceRegistration(media, faceNameMatch.groupValues[1].trim(), cmd, fromVoice)
                        return@launch
                    }
                    handleMultimodalAttachmentQuestion(media, cmd, fromVoice)
                    return@launch
                }

                val (cloudOk, reason) = HybridAiCoordinator.canUseCloud(appContext, settings)
                val historySummary = _ui.value.messages
                    .takeLast(6)
                    .joinToString("\n") { m -> if (m.isUser) "Pengguna: ${m.text}" else "Nexora AI: ${m.text}" }

                val plan: AiCommandPlan = if (!cloudOk) {
                    if (settings.aiEngineMode == SettingsStore.AI_MODE_CLOUD) {
                        val msg = reason ?: "Cloud AI tidak tersedia saat ini."
                        handleAiError(msg, speakReply = fromVoice)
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
                            _ui.update {
                                it.copy(
                                    streamingText = "Merencanakan eksekusi (${partial.length} karakter)…",
                                    statusNote = "Merencanakan eksekusi…",
                                )
                            }
                        },
                    )
                }

                var spokenReply = plan.reply.ifBlank { "Perintah dipahami." }
                var resultSearch: String? = null
                var resultRoute: String? = null
                val queued = ArrayList<PendingAiConfirmation>()

                for (act in plan.actions) {
                    val upper = act.type.uppercase(Locale.ROOT)
                    if (upper == "ANSWER_ONLY") continue
                    val subAction = if (upper == "MANAGE_GALLERY_MEDIA") act.mediaAction.trim().lowercase(Locale.ROOT) else ""
                    // Penghapusan / pemindahan folder dengan pengecualian selalu menampilkan kartu 2 daftar terlebih dahulu
                    val isSmartPartitionAction = upper == "DELETE_MEDIA" ||
                        upper == "DELETE_DUPLICATES" ||
                        upper == "MANAGE_DUPLICATES" ||
                        subAction == "delete" ||
                        subAction == "move"
                    if (isSmartPartitionAction) {
                        val outcome = AiCommandExecutor.execute(appContext, settings, act)
                        applyOutcomeSideEffects(cmd, act.label.ifBlank { act.type }, outcome, showSmartCardIfPartition = true)
                        if (outcome.message.isNotBlank() && outcome.message != spokenReply) {
                            spokenReply = "$spokenReply\n${outcome.message}"
                        }
                    } else if (AiCommandExecutor.requiresUserConfirmation(act, settings)) {
                        queued += PendingAiConfirmation(commandText = cmd, action = act)
                    } else {
                        val outcome = AiCommandExecutor.execute(appContext, settings, act)
                        applyOutcomeSideEffects(cmd, act.label.ifBlank { act.type }, outcome, showSmartCardIfPartition = true)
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
                        streamingText = "",
                        statusNote = when {
                            cur.pendingSmartDelete != null -> "Periksa daftar hapus & perlindungan…"
                            mergedQueue.isNotEmpty() -> "Menunggu konfirmasi (${mergedQueue.size} antrean)…"
                            else -> "Siap diperintah..."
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
                val err = e.localizedMessage ?: "Kesalahan tidak diketahui."
                handleAiError("Gagal memproses perintah: $err", speakReply = false)
            } finally {
                voiceEngine.setProcessing(false)
                _ui.update { it.copy(busy = false, streamingText = "") }
            }
        }
    }

    private suspend fun handleAttachedFaceRegistration(
        media: AiAttachedMedia,
        personName: String,
        commandText: String,
        fromVoice: Boolean,
    ) {
        _ui.update { it.copy(statusNote = "Mendeteksi & menyimpan wajah \"$personName\"…") }
        val key = "attached:${media.uri.toString().hashCode()}"
        val res = SmartGalleryIndexer.registerFaceIdentity(
            ctx = appContext,
            uri = media.uri,
            itemKey = key,
            personName = personName,
            mergeSimilar = true,
        )
        res.fold(
            onSuccess = { (_, merged) ->
                val mergeText = if (merged > 0) " ($merged klaster wajah mirip ikut digabungkan)" else ""
                val msg = "Wajah di foto \"${media.name}\" berhasil didaftarkan sebagai identitas \"$personName\"$mergeText. Sekarang Anda bisa mencari \"foto $personName\"."
                recordAudit(commandText, "Daftar Identitas Wajah", msg, AiAuditStatus.SUCCESS)
                onMediaChanged()
                appendAssistantMessage(msg, model = "ML Kit Face Clustering", speakReply = fromVoice || _ui.value.liveTalkActive)
            },
            onFailure = { e ->
                val msg = e.message ?: "Tidak ditemukan wajah jelas pada foto ini."
                recordAudit(commandText, "Daftar Identitas Wajah", msg, AiAuditStatus.DENIED)
                appendAssistantMessage(msg, isError = true, speakReply = fromVoice)
            },
        )
    }

    private suspend fun handleMultimodalAttachmentQuestion(
        media: AiAttachedMedia,
        question: String,
        fromVoice: Boolean,
    ) {
        val (cloudOk, reason) = HybridAiCoordinator.canUseCloud(appContext, settings)
        if (!cloudOk) {
            val msg = "${reason ?: "Cloud AI nonaktif."} Aktifkan mode Hibrida/Cloud AI atau perbaiki API Key."
            handleAiError(msg, speakReply = fromVoice)
            return
        }
        _ui.update { it.copy(statusNote = "Menyiapkan ${media.kind.label.lowercase()} (${media.badgeLabel})…") }
        val extracted = HybridAiCoordinator.prepareAttachmentForAi(appContext, media.uri, media.mime, media.name)
        try {
            val (reply, model) = GeminiAiService.askAboutMultimodal(
                extracted = extracted,
                question = question,
                onStreamText = { txt ->
                    _ui.update {
                        it.copy(
                            streamingText = txt,
                            statusNote = "Menganalisis ${media.kind.label.lowercase()}…",
                        )
                    }
                },
            )
            recordAudit(
                commandText = question,
                actionLabel = "Analisis ${media.kind.label}",
                summary = "${media.name}: ${reply.take(70)}",
                status = AiAuditStatus.SUCCESS,
            )
            _ui.update { it.copy(statusNote = "Analisis ${media.kind.label.lowercase()} selesai.", streamingText = "") }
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

    fun confirmSmartDelete() {
        val partition = _ui.value.pendingSmartDelete ?: return
        if (partition.isMoveOperation) {
            val dest = partition.moveTargetFolder.ifBlank { "NexoraMoved" }
            _ui.update { it.copy(pendingSmartDelete = null, busy = true, statusNote = "Memindahkan ${partition.toDelete.size} berkas ke \"$dest\"…") }
            scope.launch {
                val res = com.nexoracloud.app.ai.AiGalleryDiagnostics.moveItemsToFolder(appContext, partition.toDelete, dest)
                val msg = buildString {
                    append("Berhasil memindahkan ${res.movedCount} berkas ke folder \"${res.targetFolder}\"")
                    if (partition.protected.isNotEmpty()) append(", ${partition.protected.size} file tetap dilindungi")
                    if (res.failedCount > 0) {
                        append(" (${res.failedCount} gagal: ${res.errors.take(2).joinToString(" | ")})")
                    }
                    append(".")
                }
                recordAudit("Pindah Folder", "Move → ${res.targetFolder}", msg, if (res.movedCount > 0 || res.failedCount == 0) AiAuditStatus.SUCCESS else AiAuditStatus.DENIED)
                onMediaChanged()
                _ui.update { it.copy(busy = false, statusNote = msg) }
                appendAssistantMessage(
                    text = msg,
                    model = "MediaStore Folder Move",
                    isError = res.movedCount == 0 && res.failedCount > 0,
                    speakReply = _ui.value.liveTalkActive,
                )
            }
            return
        }
        _ui.update { it.copy(pendingSmartDelete = null, statusNote = "Menghapus ${partition.toDelete.size} berkas secara nyata…") }
        val realHandler = onRequestRealDeleteItems
        if (realHandler != null) {
            realHandler(partition.toDelete, partition.protected.size, partition.targetStorage, true)
        } else {
            onRequestDeleteItems(partition.toDelete, true)
            reportRealDeleteResult(partition.toDelete.size, 0, partition.protected.size)
        }
    }

    fun moveProtectedToVault() {
        val partition = _ui.value.pendingSmartDelete ?: return
        if (partition.protected.isEmpty()) return
        _ui.update { it.copy(busy = true, statusNote = "Memindahkan ${partition.protected.size} file sensitif ke Brankas Aman…") }
        scope.launch {
            var moved = 0
            withContext(Dispatchers.IO) {
                partition.protected.forEach { entry ->
                    runCatching {
                        Graph.safeRegistry.protectLocalMedia(entry.item)
                        moved++
                    }
                }
            }
            onMediaChanged()
            recordAudit(
                commandText = "Pindahkan dilindungi ke Aman",
                actionLabel = "Amankan File Sensitif",
                summary = "$moved file sensitif dipindahkan ke tab Aman / Brankas.",
                status = AiAuditStatus.SUCCESS,
            )
            _ui.update { cur ->
                cur.copy(
                    busy = false,
                    pendingSmartDelete = cur.pendingSmartDelete?.copy(protected = emptyList()),
                    statusNote = "$moved file diamankan di Brankas.",
                    messages = cur.messages + AiLiveChatMessage(
                        isUser = false,
                        text = "$moved file sensitif telah dipindahkan ke tab Aman / Brankas. Anda sekarang dapat melanjutkan menghapus sisa berkas.",
                        model = "Brankas Aman",
                    ),
                )
            }
        }
    }

    fun cancelSmartDelete() {
        val partition = _ui.value.pendingSmartDelete ?: return
        _ui.update { cur ->
            cur.copy(
                pendingSmartDelete = null,
                statusNote = "Penghapusan dibatalkan.",
                messages = cur.messages + AiLiveChatMessage(
                    isUser = false,
                    text = "Penghapusan ${partition.toDelete.size} berkas dibatalkan. Semua file tetap utuh.",
                ),
            )
        }
        recordAudit("Hapus massal", "Smart Delete", "Dibatalkan oleh pengguna", AiAuditStatus.CANCELLED)
    }

    /** Dipanggil oleh NexoraApp setelah penghapusan MediaStore/file nyata selesai. */
    fun reportRealDeleteResult(deletedCount: Int, failedCount: Int, protectedCount: Int) {
        val msg = buildString {
            append("Berhasil menghapus $deletedCount berkas")
            if (protectedCount > 0) append(", $protectedCount file sensitif/dikecualikan tetap dilindungi")
            if (failedCount > 0) append(" ($failedCount gagal)")
            append(".")
        }
        recordAudit("Eksekusi Hapus Nyata", "MediaStore Delete", msg, if (deletedCount > 0 || failedCount == 0) AiAuditStatus.SUCCESS else AiAuditStatus.DENIED)
        onMediaChanged()
        appendAssistantMessage(
            text = msg,
            model = "Sistem File Lokal",
            isError = deletedCount == 0 && failedCount > 0,
            speakReply = _ui.value.liveTalkActive,
        )
        _ui.update { it.copy(statusNote = msg) }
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
                applyOutcomeSideEffects(pending.commandText, pending.action.label.ifBlank { pending.action.type }, outcome, showSmartCardIfPartition = true)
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

    private fun handleAiError(msg: String, speakReply: Boolean) {
        val low = msg.lowercase(Locale.ROOT)
        val kind = when {
            "api key" in low || "key not valid" in low || "unauthorized" in low || "403" in low || "firebase" in low -> AiErrorActionType.API_KEY
            "izin" in low || "permission" in low || "akses" in low || "penyimpanan" in low -> AiErrorActionType.PERMISSION
            else -> AiErrorActionType.LOCAL_MODE
        }
        _ui.update {
            it.copy(
                errorActionType = kind,
                errorActionMessage = msg,
                statusNote = "Perlu tindakan untuk melanjutkan.",
            )
        }
        appendAssistantMessage(msg, isError = true, speakReply = speakReply)
    }

    private fun applyOutcomeSideEffects(
        commandText: String,
        actionLabel: String,
        outcome: AiActionOutcome,
        showSmartCardIfPartition: Boolean = true,
    ) {
        recordAudit(
            commandText = commandText,
            actionLabel = actionLabel,
            summary = outcome.message,
            status = if (outcome.ok) AiAuditStatus.SUCCESS else AiAuditStatus.DENIED,
        )
        if (outcome.errorKind == "permission") {
            _ui.update {
                it.copy(
                    errorActionType = AiErrorActionType.PERMISSION,
                    errorActionMessage = outcome.message,
                )
            }
        }
        val partition = outcome.smartPartition
        if (showSmartCardIfPartition && partition != null && (partition.toDelete.isNotEmpty() || partition.protected.isNotEmpty())) {
            val needCard = !outcome.bypassConfirmationRequested || partition.protected.isNotEmpty() || partition.excludeQuery.isNotBlank()
            if (needCard) {
                _ui.update { it.copy(pendingSmartDelete = partition) }
            } else {
                val realHandler = onRequestRealDeleteItems
                if (realHandler != null) {
                    realHandler(partition.toDelete, partition.protected.size, partition.targetStorage, true)
                } else {
                    onRequestDeleteItems(partition.toDelete, true)
                }
            }
        } else if (outcome.pendingDeleteItems.isNotEmpty()) {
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
                if (_ui.value.liveTalkActive && (_ui.value.liveFullScreenOpen || _ui.value.mode == AiLiveDisplayMode.MEDIUM)) {
                    _ui.update { it.copy(statusNote = "Mode Live: giliran Anda bicara…") }
                    beginListeningInternal()
                }
            }
        } else if (_ui.value.liveTalkActive && !isError && !_ui.value.liveFullScreenOpen) {
            _ui.update { it.copy(liveTalkActive = false) }
        }
    }
}
