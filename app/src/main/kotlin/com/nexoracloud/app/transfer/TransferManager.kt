package com.nexoracloud.app.transfer

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.RemoteFile
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.data.store.ActivityLog
import com.nexoracloud.app.data.tdlib.CloudFile
import com.nexoracloud.app.data.tdlib.TdRepository
import com.nexoracloud.app.util.DebugCategory
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.ToastAction
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import com.nexoracloud.app.util.copyToDownloads
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException

enum class TransferStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELED }

data class Transfer(
    val id: String,
    val name: String,
    val upload: Boolean,
    val done: Long = 0L,
    val total: Long = 0L,
    val status: TransferStatus = TransferStatus.QUEUED,
    val error: String? = null,
    val savedUri: String? = null,
    val mime: String = "",
    val target: String = "telegram",
    val speedBps: Long = 0L,
    val retryCount: Int = 0,
    val modeLabel: String = "",
    val segmentFracs: List<Float> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis(),
    val chunkOffset: Long = 0L,
    val isChunkResumable: Boolean = false,
    val savedDisplayName: String = "",
    val transferKindLabel: String = "",
    val canceledByUser: Boolean = false,
    val triggerSaved: Boolean = true,
    val folderModeLabel: String = "",
    val conflictPolicyLabel: String = "",
    val localPathOrUri: String = "",
    val remoteFolderPath: String = "",
    val checksumSha256: String = "",
    val checksumStatus: String = "",
    val checksumVerified: Boolean = false,
    val bypassConditions: Boolean = false,
    val waitingReason: String = "",
) {
    val active: Boolean
        get() = status == TransferStatus.QUEUED || status == TransferStatus.RUNNING || status == TransferStatus.PAUSED
    val runningOrQueued: Boolean
        get() = status == TransferStatus.QUEUED || status == TransferStatus.RUNNING
    val fraction: Float
        get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** target: "telegram" | "gdrive" | "github" | "webdav" | "ftp" | "s3" | "dropbox" */
data class UploadRequest(
    val uri: Uri,
    val name: String,
    val folder: String,
    val chatId: Long,
    val size: Long,
    val target: String = "telegram",
    val mime: String = "",
    val folderModeLabel: String = "Pisahkan 1:1",
    val conflictPolicyLabel: String = "Lewati Duplikat",
)

private fun joinPath(vararg parts: String) = parts.map { it.trim('/') }.filter { it.isNotEmpty() }.joinToString("/")

private data class PersistedTask(
    val id: String,
    val kind: String, // upload | td_dl | cloud_dl | xcloud | remote_dl
    val title: String,
    val upload: Boolean,
    val total: Long,
    val mime: String,
    val target: String,
    val status: TransferStatus,
    val payload: JSONObject,
)

/**
 * Antrean transfer lintas-cloud anti-kill dengan persistensi disk, pengukuran kecepatan real-time,
 * kontrol Jeda / Lanjutkan / Batal, serta fallback WorkManager saat disapu dari Recent Apps.
 */
class TransferManager(context: Context, private val td: TdRepository, private val log: ActivityLog) {
    private val ctx = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(3)
    private val smallBatchGate = Semaphore(8)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val specs = ConcurrentHashMap<String, PersistedTask>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val canceledIds = ConcurrentHashMap.newKeySet<String>()
    private val bypassedIds = ConcurrentHashMap.newKeySet<String>()
    private val conditionPulse = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    private val counter = AtomicLong(0)

    private val queueFile = File(ctx.filesDir, "transfer_queue.json")
    private val stageDir = File(ctx.filesDir, "transfer_stage").apply { mkdirs() }

    private val _transfers = MutableStateFlow<List<Transfer>>(emptyList())
    val transfers: StateFlow<List<Transfer>> = _transfers.asStateFlow()

    private val _changeTick = MutableStateFlow(0)
    val changeTick: StateFlow<Int> = _changeTick.asStateFlow()

    init {
        runCatching { TransferSpeedGovernor.bind(ctx) }
            .onFailure { com.nexoracloud.app.data.AppHealthLogger.logError(ctx, "TransferSpeedGovernor", "Bind failed", it) }
        runCatching { restorePersistedQueue() }
            .onFailure { com.nexoracloud.app.data.AppHealthLogger.logError(ctx, "TransferManager", "Restore queue failed", it) }
        scope.launch {
            while (isActive) {
                delay(3_500L)
                if (_transfers.value.any { it.active }) {
                    runCatching { TransferSpeedGovernor.refreshTelemetry(ctx) }
                    conditionPulse.tryEmit(Unit)
                }
            }
        }
    }

    private fun patch(id: String, f: (Transfer) -> Transfer) {
        _transfers.update { list -> list.map { if (it.id == id) f(it) else it } }
    }

    private fun newId(prefix: String) = "${prefix}_${System.currentTimeMillis()}_${counter.incrementAndGet()}"

    private fun throttled(id: String): (Long, Long) -> Unit {
        var lastMs = System.currentTimeMillis()
        var lastBytes = 0L
        var smoothedBps = 0L
        return { done, total ->
            val now = System.currentTimeMillis()
            val dt = now - lastMs
            if (dt >= 250L || (total > 0L && done >= total)) {
                val delta = (done - lastBytes).coerceAtLeast(0L)
                if (dt > 0L && delta > 0L) {
                    val inst = (delta * 1000L) / dt
                    smoothedBps = if (smoothedBps == 0L) inst else ((smoothedBps * 2 + inst) / 3)
                }
                lastMs = now
                lastBytes = done
                patch(id) {
                    val keepOffset = if (it.isChunkResumable) maxOf(it.chunkOffset, done) else done
                    it.copy(
                        done = done,
                        total = total,
                        chunkOffset = keepOffset,
                        speedBps = if (total > 0L && done >= total) 0L else smoothedBps,
                    )
                }
            }
        }
    }

    private fun isChunkResumableTask(kind: String, target: String): Boolean {
        if (kind == "td_dl") return true
        if (kind == "cloud_dl" && target == "telegram") return true
        if (kind == "upload" && target in setOf("gdrive", "webdav", "github")) return true
        return false
    }

    private fun kindDisplayLabel(kind: String, upload: Boolean, target: String): String = when (kind) {
        "upload" -> "Unggah → ${targetLabel(target)}"
        "td_dl" -> "Unduh Telegram"
        "cloud_dl" -> "Unduh ${targetLabel(target)}"
        "remote_dl" -> "Unduh ${targetLabel(target)}"
        "xcloud" -> if (upload) "Lintas Cloud → ${targetLabel(target)}" else "Sinkronisasi Cloud"
        else -> if (upload) "Unggah" else "Unduh"
    }

    private fun targetLabel(t: String) = when (t) {
        "gdrive" -> "Google Drive"
        "github" -> "GitHub"
        "webdav" -> "WebDAV"
        "ftp" -> "FTP / SFTP"
        "s3" -> "S3 / R2"
        "dropbox" -> "Dropbox"
        else -> "Telegram"
    }

    private fun targetFromSource(source: GallerySource): String = when (source) {
        GallerySource.GOOGLE_DRIVE -> "gdrive"
        GallerySource.GITHUB -> "github"
        GallerySource.TELEGRAM -> "telegram"
        GallerySource.WEBDAV -> "webdav"
        GallerySource.FTP_SFTP -> "ftp"
        GallerySource.S3 -> "s3"
        GallerySource.DROPBOX -> "dropbox"
        GallerySource.LOCAL -> "local"
    }

    /** Memastikan URI file unggahan tetap bisa dibaca meski aplikasi disapu dari Recent Apps. */
    private fun prepareDurableSourceUri(id: String, uri: Uri, name: String): Pair<Uri, String?> {
        if (uri.scheme == "file") return uri to null
        val authority = uri.authority.orEmpty()
        if (authority == "media" || authority.startsWith("com.android.providers.media")) {
            return uri to null
        }
        val persisted = runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        }.getOrDefault(false)
        if (persisted) return uri to null
        if (!FeatureSwitches.bgTransferAntiKill) return uri to null

        val safeName = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val staged = File(stageDir, "${id}_$safeName")
        val copied = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                staged.outputStream().use { output -> input.copyTo(output) }
            } != null
        }.getOrDefault(false)
        return if (copied && staged.isFile) {
            Uri.fromFile(staged) to staged.absolutePath
        } else {
            staged.delete()
            uri to null
        }
    }

    private fun cleanupStagedFile(task: PersistedTask?) {
        val path = task?.payload?.optString("stagedPath").orEmpty()
        if (path.isNotBlank()) runCatching { File(path).delete() }
    }

    @Synchronized
    fun flushQueueToDisk() {
        runCatching {
            val arr = JSONArray()
            val allItems = _transfers.value
            val activeItems = allItems.filter { it.active }
            val finishedItems = allItems.filter { !it.active }.takeLast(150)
            val toSave = if (FeatureSwitches.bgTransferAntiKill) activeItems + finishedItems else finishedItems
            toSave.forEach { tr ->
                val spec = specs[tr.id]
                val persistedStatus = if (tr.status == TransferStatus.RUNNING) TransferStatus.QUEUED else tr.status
                val obj = JSONObject()
                    .put("id", tr.id)
                    .put("kind", spec?.kind ?: if (tr.upload) "upload" else "cloud_dl")
                    .put("title", tr.name)
                    .put("upload", tr.upload)
                    .put("done", tr.done)
                    .put("total", tr.total)
                    .put("mime", tr.mime)
                    .put("target", tr.target)
                    .put("status", persistedStatus.name)
                    .put("error", tr.error.orEmpty())
                    .put("savedUri", tr.savedUri.orEmpty())
                    .put("savedDisplayName", tr.savedDisplayName)
                    .put("transferKindLabel", tr.transferKindLabel)
                    .put("timestampMs", tr.timestampMs)
                    .put("chunkOffset", tr.chunkOffset)
                    .put("isChunkResumable", tr.isChunkResumable)
                    .put("canceledByUser", tr.canceledByUser)
                    .put("triggerSaved", spec != null && tr.triggerSaved)
                    .put("folderModeLabel", tr.folderModeLabel)
                    .put("conflictPolicyLabel", tr.conflictPolicyLabel)
                    .put("localPathOrUri", tr.localPathOrUri)
                    .put("remoteFolderPath", tr.remoteFolderPath)
                    .put("checksumSha256", tr.checksumSha256)
                    .put("checksumStatus", tr.checksumStatus)
                    .put("checksumVerified", tr.checksumVerified)
                    .put("bypassConditions", tr.bypassConditions)
                    .put("payload", spec?.payload ?: JSONObject())
                arr.put(obj)
            }
            if (arr.length() == 0) queueFile.delete()
            else queueFile.writeText(arr.toString())
        }
    }

    private fun restorePersistedQueue() {
        if (!queueFile.isFile) return
        val restoredPairs = runCatching {
            val arr = JSONArray(queueFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val rawStatus = runCatching { TransferStatus.valueOf(o.optString("status", "QUEUED")) }
                        .getOrDefault(TransferStatus.QUEUED)
                    val kind = o.optString("kind", "upload")
                    val target = o.optString("target", "telegram")
                    val upload = o.optBoolean("upload", true)
                    val payload = o.optJSONObject("payload") ?: JSONObject()
                    val hasPayload = payload.length() > 0
                    val triggerSaved = o.optBoolean("triggerSaved", hasPayload) && hasPayload
                    val resumable = o.optBoolean("isChunkResumable", isChunkResumableTask(kind, target))
                    val done = o.optLong("done", 0L)
                    val chunkOffset = o.optLong("chunkOffset", if (resumable) done else 0L)

                    val effectiveStatus = if (!FeatureSwitches.bgTransferAntiKill && (rawStatus == TransferStatus.QUEUED || rawStatus == TransferStatus.RUNNING)) {
                        TransferStatus.PAUSED
                    } else if (rawStatus == TransferStatus.RUNNING) {
                        TransferStatus.QUEUED
                    } else rawStatus

                    val tr = Transfer(
                        id = o.getString("id"),
                        name = o.optString("title", "Transfer"),
                        upload = upload,
                        done = if (effectiveStatus == TransferStatus.DONE) o.optLong("total", done) else if (resumable) maxOf(done, chunkOffset) else done,
                        total = o.optLong("total", 0L),
                        status = effectiveStatus,
                        error = o.optString("error").ifBlank { null },
                        savedUri = o.optString("savedUri").ifBlank { null },
                        mime = o.optString("mime"),
                        target = target,
                        timestampMs = o.optLong("timestampMs", System.currentTimeMillis()),
                        chunkOffset = chunkOffset,
                        isChunkResumable = resumable,
                        savedDisplayName = o.optString("savedDisplayName").ifBlank { o.optString("title", "") },
                        transferKindLabel = o.optString("transferKindLabel").ifBlank { kindDisplayLabel(kind, upload, target) },
                        canceledByUser = o.optBoolean("canceledByUser", effectiveStatus == TransferStatus.CANCELED),
                        triggerSaved = triggerSaved,
                        folderModeLabel = o.optString("folderModeLabel"),
                        conflictPolicyLabel = o.optString("conflictPolicyLabel"),
                        localPathOrUri = o.optString("localPathOrUri"),
                        remoteFolderPath = o.optString("remoteFolderPath"),
                        checksumSha256 = o.optString("checksumSha256"),
                        checksumStatus = o.optString("checksumStatus"),
                        checksumVerified = o.optBoolean("checksumVerified", false),
                        bypassConditions = o.optBoolean("bypassConditions", false),
                    )
                    if (tr.bypassConditions) bypassedIds.add(tr.id)
                    val spec = if (hasPayload) {
                        PersistedTask(
                            id = tr.id,
                            kind = kind,
                            title = tr.name,
                            upload = tr.upload,
                            total = tr.total,
                            mime = tr.mime,
                            target = tr.target,
                            status = effectiveStatus,
                            payload = payload,
                        )
                    } else null
                    add(tr to spec)
                }
            }
        }.getOrDefault(emptyList())

        if (restoredPairs.isEmpty()) return
        restoredPairs.forEach { (tr, spec) ->
            if (spec != null) specs[tr.id] = spec
        }
        val rows = restoredPairs.map { it.first }
        _transfers.value = rows
        restoredPairs
            .filter { (tr, spec) -> tr.status == TransferStatus.QUEUED && spec != null }
            .forEach { (_, spec) -> spec?.let { launchTask(it) } }
        if (rows.any { it.active }) {
            DebugLogger.log(DebugCategory.TRANSFER, "INFO", "Memulihkan ${rows.count { it.active }} antrean aktif & ${rows.count { !it.active }} riwayat dari disk")
            ensureService()
        }
    }

    /** Dipanggil oleh TransferWorker setelah task swipe atau process death. */
    fun ensureEngineActive() {
        if (specs.isEmpty()) restorePersistedQueue()
        _transfers.value
            .filter { it.status == TransferStatus.QUEUED && !jobs.containsKey(it.id) }
            .forEach { tr -> specs[tr.id]?.let { launchTask(it) } }
        if (hasActiveOrPaused()) ensureService()
    }

    fun hasPendingOrRunning(): Boolean = _transfers.value.any { it.runningOrQueued }
    fun hasActiveOrPaused(): Boolean = _transfers.value.any { it.active }

    /** Unggah langsung (dipakai antrean & worker auto-backup). */
    suspend fun uploadNow(r: UploadRequest, progress: (Long, Long) -> Unit = { _, _ -> }) = doUpload(r, progress)

    private suspend fun doUpload(r: UploadRequest, progress: (Long, Long) -> Unit) {
        val s = SettingsStore.getCached(ctx)
        val mime = r.mime.ifEmpty { mimeFromName(r.name) }
        when (r.target) {
            "gdrive" -> GoogleAuthManager.withFreshDriveToken(s) { tok ->
                DriveApi.upload(
                    ctx,
                    tok,
                    r.uri,
                    r.name,
                    mime,
                    joinPath(s.str("gdrive_folder", "Nexora"), r.folder),
                    r.size,
                    progress,
                )
            }
            "github" -> {
                GitHubApi.putFile(
                    ctx,
                    s.str("gh_repo"),
                    s.str("gh_branch", "main"),
                    s.str("gh_token"),
                    joinPath(s.str("gh_folder", "Nexora"), r.folder, r.name),
                    r.uri,
                    "Unggah ${r.name} via Nexora",
                    s.str("gh_api"),
                )
                progress(r.size.coerceAtLeast(1), r.size.coerceAtLeast(1))
            }
            "webdav" -> {
                WebDavApi.upload(
                    ctx,
                    s.str("webdav_url"),
                    s.str("webdav_user"),
                    s.str("webdav_pass"),
                    r.uri,
                    r.name,
                    joinPath(s.str("webdav_folder", "/NexoraCloud"), r.folder),
                    mime,
                    r.size,
                    progress,
                )
            }
            "ftp" -> {
                NexoraNetBridge.upload(
                    ctx,
                    FtpConfig.fromSettings(s),
                    r.uri,
                    r.name,
                    r.folder,
                    r.size,
                    progress,
                )
            }
            "s3" -> {
                S3Api.upload(
                    ctx,
                    S3Config.fromSettings(s),
                    r.uri,
                    r.name,
                    joinPath(s.str("s3_prefix", "NexoraCloud"), r.folder),
                    mime,
                    r.size,
                    progress,
                )
            }
            "dropbox" -> DropboxAuthManager.withFreshToken(s) { tok ->
                DropboxApi.upload(
                    ctx,
                    tok,
                    r.uri,
                    r.name,
                    joinPath(s.str("dropbox_folder", "/NexoraCloud"), r.folder),
                    r.size,
                    progress,
                )
            }
            else -> td.uploadFile(r.chatId, r.uri, r.name, r.folder, progress)
        }
    }

    private fun isPermanentTransferError(msg: String): Boolean {
        val m = msg.lowercase()
        return "401" in m || "403" in m || "belum diisi" in m || "belum lengkap" in m ||
            "dicabut" in m || "ruang penyimpanan tidak cukup" in m || "tidak ditemukan" in m
    }

    private fun launchTask(task: PersistedTask) {
        val id = task.id
        pausedIds.remove(id)
        canceledIds.remove(id)
        specs[id] = task
        jobs[id]?.cancel()
        val s = SettingsStore.getCached(ctx)
        val turboCfg = TurboConfig.fromSettings(s)
        val isSmallDownload = !task.upload && task.total in 1 until turboCfg.minSizeBytes && turboCfg.fastSmallBatch
        val chosenGate = if (isSmallDownload) smallBatchGate else gate
        jobs[id] = scope.launch {
            while (true) {
                if (id in pausedIds) {
                    patch(id) { it.copy(status = TransferStatus.PAUSED, speedBps = 0L, waitingReason = "") }
                    flushQueueToDisk()
                    return@launch
                }
                if (id in canceledIds) {
                    patch(id) { it.copy(status = TransferStatus.CANCELED, speedBps = 0L, waitingReason = "") }
                    cleanupStagedFile(task)
                    flushQueueToDisk()
                    return@launch
                }
                val bypass = (id in bypassedIds) || (_transfers.value.firstOrNull { it.id == id }?.bypassConditions == true)
                val blockReason = TransferSpeedGovernor.blockingReason(ctx, task.total, bypass)
                if (blockReason == null) {
                    patch(id) { it.copy(waitingReason = "") }
                    break
                }
                patch(id) { it.copy(status = TransferStatus.QUEUED, speedBps = 0L, waitingReason = blockReason) }
                withTimeoutOrNull(3_000L) {
                    conditionPulse.collect {
                        val bNow = (id in bypassedIds) || (_transfers.value.firstOrNull { it.id == id }?.bypassConditions == true)
                        if (id in pausedIds || id in canceledIds || TransferSpeedGovernor.blockingReason(ctx, task.total, bNow) == null) {
                            throw CancellationException("wake")
                        }
                    }
                }
            }

            chosenGate.withPermit {
                var attempt = _transfers.value.firstOrNull { it.id == id }?.retryCount ?: 0
                while (true) {
                    if (id in pausedIds) {
                        patch(id) { it.copy(status = TransferStatus.PAUSED, speedBps = 0L, waitingReason = "") }
                        flushQueueToDisk()
                        return@withPermit
                    }
                    if (id in canceledIds) {
                        patch(id) { it.copy(status = TransferStatus.CANCELED, speedBps = 0L, waitingReason = "") }
                        cleanupStagedFile(task)
                        flushQueueToDisk()
                        return@withPermit
                    }
                    patch(id) { it.copy(status = TransferStatus.RUNNING, error = null, waitingReason = "") }
                    try {
                        executePersistedTask(task)
                        cleanupStagedFile(task)
                        flushQueueToDisk()
                        return@withPermit
                    } catch (e: CancellationException) {
                        if (id in pausedIds) {
                            patch(id) { it.copy(status = TransferStatus.PAUSED, speedBps = 0L, waitingReason = "", timestampMs = System.currentTimeMillis()) }
                            flushQueueToDisk()
                        } else {
                            patch(id) { it.copy(status = TransferStatus.CANCELED, speedBps = 0L, waitingReason = "", canceledByUser = true, timestampMs = System.currentTimeMillis()) }
                            cleanupStagedFile(task)
                            flushQueueToDisk()
                        }
                        throw e
                    } catch (e: Exception) {
                        val errText = e.message ?: "Transfer gagal"
                        val advCfg = AdvancedTransferConfig.fromSettings(SettingsStore.getCached(ctx))
                        val maxRetries = advCfg.retryMaxCount
                        val nextAttempt = attempt + 1
                        val canRetry = advCfg.autoRetryEnabled &&
                            !isPermanentTransferError(errText) &&
                            (maxRetries < 0 || nextAttempt <= maxRetries)
                        if (canRetry) {
                            attempt = nextAttempt
                            val maxText = if (maxRetries < 0) "∞" else maxRetries.toString()
                            val waitSec = advCfg.retryDelaySec.coerceIn(3, 60)
                            patch(id) {
                                val keepDone = if (it.isChunkResumable) maxOf(it.done, it.chunkOffset) else 0L
                                it.copy(
                                    status = TransferStatus.QUEUED,
                                    done = keepDone,
                                    speedBps = 0L,
                                    retryCount = attempt,
                                    error = errText,
                                    waitingReason = "Coba ulang $attempt/$maxText dalam ${waitSec} dtk…",
                                    timestampMs = System.currentTimeMillis(),
                                )
                            }
                            log.warn("${task.title}: gagal sementara ($errText), coba ulang $attempt/$maxText")
                            flushQueueToDisk()
                            withTimeoutOrNull(waitSec * 1000L) {
                                conditionPulse.collect {
                                    if (id in pausedIds || id in canceledIds || id in bypassedIds) {
                                        throw CancellationException("wake")
                                    }
                                }
                            }
                            continue
                        }

                        patch(id) {
                            it.copy(
                                status = TransferStatus.FAILED,
                                speedBps = 0L,
                                error = errText,
                                waitingReason = "",
                                canceledByUser = false,
                                timestampMs = System.currentTimeMillis(),
                            )
                        }
                        log.warn("${task.title} gagal: $errText")
                        DebugLogger.log(DebugCategory.TRANSFER, "ERROR", "Transfer gagal: ${task.title}", errText)
                        ToastEngine.show(
                            title = "Transfer Gagal",
                            message = "${task.title}: $errText",
                            kind = ToastKind.ERROR,
                            actions = listOf(
                                ToastAction("Lihat", "toast_fail_view", routeTarget = "transfers"),
                            ),
                            ctx = ctx,
                        )
                        flushQueueToDisk()
                        return@withPermit
                    }
                }
            }
        }.also { job ->
            job.invokeOnCompletion { jobs.remove(id) }
        }
    }

    private suspend fun executePersistedTask(task: PersistedTask) {
        val id = task.id
        val p = task.payload
        val prog = throttled(id)
        val s = SettingsStore.getCached(ctx)

        val advCfg = AdvancedTransferConfig.fromSettings(s)

        when (task.kind) {
            "upload" -> {
                val req = UploadRequest(
                    uri = Uri.parse(p.getString("uri")),
                    name = p.getString("name"),
                    folder = p.optString("folder"),
                    chatId = p.optLong("chatId"),
                    size = p.optLong("size"),
                    target = task.target,
                    mime = task.mime,
                )
                val sha = if (TransferSpeedGovernor.shouldVerifyChecksum(advCfg, req.size)) {
                    TransferSpeedGovernor.computeSha256(ctx, req.uri).orEmpty()
                } else ""
                doUpload(req, prog)
                patch(id) {
                    it.copy(
                        status = TransferStatus.DONE,
                        done = it.total.coerceAtLeast(it.done),
                        chunkOffset = it.total.coerceAtLeast(it.done),
                        speedBps = 0L,
                        savedDisplayName = req.name,
                        localPathOrUri = req.uri.toString(),
                        remoteFolderPath = req.folder,
                        checksumSha256 = sha,
                        checksumVerified = sha.isNotBlank(),
                        checksumStatus = if (sha.isNotBlank()) "SHA-256 sumber terverifikasi" else "Verifikasi dilewati",
                        timestampMs = System.currentTimeMillis(),
                    )
                }
                log.ok("Unggah ${req.name} → ${targetLabel(req.target)} selesai")
                DebugLogger.log(DebugCategory.TRANSFER, "OK", "Unggah selesai: ${req.name} → ${targetLabel(req.target)}")
                ToastEngine.show(
                    title = "Unggahan Selesai",
                    message = "Tersimpan sebagai ${req.name} di ${targetLabel(req.target)}",
                    kind = ToastKind.SUCCESS,
                    actions = listOf(ToastAction("Lihat", "toast_done_view", routeTarget = "transfers")),
                    ctx = ctx,
                )
                _changeTick.update { it + 1 }
            }

            "td_dl" -> {
                val fileId = p.getInt("fileId")
                val name = p.getString("name")
                val treeOverride = p.optString("overrideTreeUri").ifBlank { null }
                val res = td.downloadFile(fileId, name, task.mime, true, treeOverride, prog)
                val check = TransferSpeedGovernor.verifyFileIntegrity(File(res.localPath), task.total, "", advCfg)
                if (!check.verified && TransferSpeedGovernor.shouldVerifyChecksum(advCfg, res.sizeBytes)) {
                    throw IOException("Verifikasi integritas gagal: ${check.statusLabel}")
                }
                patch(id) {
                    it.copy(
                        status = TransferStatus.DONE,
                        done = res.sizeBytes,
                        total = res.sizeBytes,
                        chunkOffset = res.sizeBytes,
                        speedBps = 0L,
                        savedUri = res.downloadsUri.ifEmpty { null },
                        localPathOrUri = res.downloadsUri.ifBlank { res.localPath },
                        savedDisplayName = name,
                        checksumSha256 = check.sha256,
                        checksumVerified = check.verified,
                        checksumStatus = check.statusLabel,
                        timestampMs = System.currentTimeMillis(),
                    )
                }
                log.ok("Unduh $name selesai")
                ToastEngine.show(
                    title = "Unduhan Selesai",
                    message = "Tersimpan sebagai $name",
                    kind = ToastKind.SUCCESS,
                    actions = listOf(ToastAction("Lihat", "toast_dl_view", routeTarget = "transfers")),
                    ctx = ctx,
                )
            }

            "cloud_dl" -> {
                val source = GallerySource.valueOf(p.getString("source"))
                val treeOverride = p.optString("overrideTreeUri").ifBlank { null }
                val item = CloudMediaItem(
                    source = source,
                    id = p.getString("itemId"),
                    name = p.getString("name"),
                    folder = p.optString("folder"),
                    mime = task.mime,
                    sizeBytes = p.optLong("sizeBytes"),
                    dateMs = p.optLong("dateMs"),
                    isVideo = p.optBoolean("isVideo"),
                    isVault = p.optBoolean("isVault"),
                    sha = p.optString("sha"),
                    messageId = p.optLong("messageId"),
                    fileId = p.optInt("fileId"),
                    chatId = p.optLong("chatId"),
                    localPath = p.optString("localPath"),
                )
                val file = CloudGalleryStore.downloadToPreviewFile(
                    ctx = ctx,
                    settings = s,
                    item = item,
                    onProgress = prog,
                    onTelemetry = { tel ->
                        patch(id) { it.copy(modeLabel = tel.modeLabel, segmentFracs = tel.segments) }
                    },
                )
                val check = TransferSpeedGovernor.verifyFileIntegrity(file, item.sizeBytes, item.sha, advCfg)
                if (!check.verified && TransferSpeedGovernor.shouldVerifyChecksum(advCfg, file.length())) {
                    throw IOException("Verifikasi integritas gagal: ${check.statusLabel}")
                }
                val savedUri = withContext(Dispatchers.IO) { copyToDownloads(ctx, file, item.name, item.mime, treeOverride) }
                patch(id) {
                    it.copy(
                        status = TransferStatus.DONE,
                        done = file.length(),
                        total = file.length(),
                        chunkOffset = file.length(),
                        speedBps = 0L,
                        savedUri = savedUri,
                        localPathOrUri = savedUri,
                        remoteFolderPath = item.folder,
                        savedDisplayName = item.name,
                        checksumSha256 = check.sha256,
                        checksumVerified = check.verified,
                        checksumStatus = check.statusLabel,
                        timestampMs = System.currentTimeMillis(),
                        segmentFracs = emptyList(),
                    )
                }
                log.ok("Unduh ${item.name} dari ${source.displayName} selesai")
                DebugLogger.log(DebugCategory.TRANSFER, "OK", "Unduh cloud selesai: ${item.name} (${source.displayName})")
                ToastEngine.show(
                    title = "Unduhan Selesai",
                    message = "Tersimpan sebagai ${item.name} (${source.displayName})",
                    kind = ToastKind.SUCCESS,
                    actions = listOf(ToastAction("Lihat", "toast_cdl_view", routeTarget = "transfers")),
                    ctx = ctx,
                )
            }

            "xcloud" -> {
                val source = GallerySource.valueOf(p.getString("source"))
                val item = CloudMediaItem(
                    source = source,
                    id = p.getString("itemId"),
                    name = p.getString("name"),
                    folder = p.optString("folder"),
                    mime = task.mime,
                    sizeBytes = p.optLong("sizeBytes"),
                    dateMs = p.optLong("dateMs"),
                    isVideo = p.optBoolean("isVideo"),
                    isVault = p.optBoolean("isVault"),
                    sha = p.optString("sha"),
                    messageId = p.optLong("messageId"),
                    fileId = p.optInt("fileId"),
                    chatId = p.optLong("chatId"),
                    localPath = p.optString("localPath"),
                )
                val targetProvider = p.getString("targetProvider")
                val targetChatId = p.optLong("targetChatId")
                val targetFolder = p.optString("targetFolder")
                val move = p.optBoolean("move")
                val verb = if (move) "Pindah" else "Salin"
                var stagedTemp: File? = null
                try {
                    val srcFile = CloudGalleryStore.downloadToPreviewFile(ctx, s, item)
                    val staged = File(ctx.cacheDir, "xcloud_stage").also { it.mkdirs() }
                        .let { File(it, "${System.nanoTime()}_${item.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")}") }
                    stagedTemp = staged
                    withContext(Dispatchers.IO) { srcFile.copyTo(staged, overwrite = true) }

                    val req = UploadRequest(
                        uri = Uri.fromFile(staged),
                        name = item.name,
                        folder = targetFolder.ifBlank { item.folder.ifBlank { "Nexora" } },
                        chatId = targetChatId,
                        size = staged.length().coerceAtLeast(item.sizeBytes),
                        target = targetProvider,
                        mime = item.mime,
                    )
                    doUpload(req, prog)
                    if (move) {
                        CloudGalleryStore.deleteItem(ctx, s, item)
                    }
                    patch(id) {
                        it.copy(
                            status = TransferStatus.DONE,
                            done = req.size,
                            total = req.size,
                            chunkOffset = req.size,
                            speedBps = 0L,
                            savedDisplayName = item.name,
                            timestampMs = System.currentTimeMillis(),
                        )
                    }
                    log.ok("$verb ${item.name} → ${targetLabel(targetProvider)} selesai")
                    DebugLogger.log(DebugCategory.TRANSFER, "OK", "$verb lintas-cloud: ${item.name} → ${targetLabel(targetProvider)}")
                    ToastEngine.show(
                        title = "$verb Lintas-Cloud Selesai",
                        message = "Tersimpan sebagai ${item.name} di ${targetLabel(targetProvider)}",
                        kind = ToastKind.SUCCESS,
                        actions = listOf(ToastAction("Lihat", "toast_xc_view", routeTarget = "transfers")),
                        ctx = ctx,
                    )
                    _changeTick.update { it + 1 }
                } finally {
                    stagedTemp?.delete()
                }
            }

            "remote_dl" -> {
                val source = p.getString("source")
                val remoteId = p.getString("remoteId")
                val name = p.getString("name")
                val treeOverride = p.optString("overrideTreeUri").ifBlank { null }
                val tmp = File(ctx.cacheDir, "remote_dl").also { it.mkdirs() }.let { File(it, "${System.nanoTime()}_$name") }
                try {
                    val telCb: (TurboTelemetry) -> Unit = { tel ->
                        patch(id) { it.copy(modeLabel = tel.modeLabel, segmentFracs = tel.segments) }
                    }
                    val turboCfg = TurboConfig.fromSettings(s)
                    when (source) {
                        "gdrive" -> GoogleAuthManager.withFreshDriveToken(s) { tok ->
                            DriveApi.download(tok, remoteId, task.mime, tmp, prog, ctx, task.total, telCb)
                        }
                        "webdav" -> WebDavApi.download(s.str("webdav_url"), s.str("webdav_user"), s.str("webdav_pass"), remoteId, tmp, prog, ctx, task.total, telCb)
                        "ftp" -> NexoraNetBridge.download(FtpConfig.fromSettings(s), remoteId, tmp, prog, turboCfg.bufferBytes, telCb)
                        "s3" -> S3Api.download(S3Config.fromSettings(s), remoteId, tmp, prog, ctx, task.total, telCb)
                        "dropbox" -> DropboxAuthManager.withFreshToken(s) { tok ->
                            DropboxApi.download(tok, remoteId, tmp, prog, ctx, task.total, telCb)
                        }
                        else -> GitHubApi.download(s.str("gh_repo"), s.str("gh_branch", "main"), s.str("gh_token"), remoteId, tmp, s.str("gh_api"), prog, ctx, task.total, telCb)
                    }
                    val check = TransferSpeedGovernor.verifyFileIntegrity(tmp, task.total, "", advCfg)
                    if (!check.verified && TransferSpeedGovernor.shouldVerifyChecksum(advCfg, tmp.length())) {
                        throw IOException("Verifikasi integritas gagal: ${check.statusLabel}")
                    }
                    val uri = withContext(Dispatchers.IO) { copyToDownloads(ctx, tmp, name, task.mime, treeOverride) }
                    patch(id) {
                        it.copy(
                            status = TransferStatus.DONE,
                            done = tmp.length(),
                            total = tmp.length(),
                            chunkOffset = tmp.length(),
                            speedBps = 0L,
                            savedUri = uri,
                            localPathOrUri = uri,
                            savedDisplayName = name,
                            checksumSha256 = check.sha256,
                            checksumVerified = check.verified,
                            checksumStatus = check.statusLabel,
                            timestampMs = System.currentTimeMillis(),
                        )
                    }
                    log.ok("Unduh $name dari ${targetLabel(source)} selesai")
                    ToastEngine.show(
                        title = "Unduhan Selesai",
                        message = "Tersimpan sebagai $name (${targetLabel(source)})",
                        kind = ToastKind.SUCCESS,
                        actions = listOf(ToastAction("Lihat", "toast_rdl_view", routeTarget = "transfers")),
                        ctx = ctx,
                    )
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    fun enqueueUploads(requests: List<UploadRequest>) {
        if (requests.isEmpty()) return
        requests.forEach { r ->
            val id = newId("up")
            val (durableUri, stagedPath) = prepareDurableSourceUri(id, r.uri, r.name)
            val payload = JSONObject()
                .put("uri", durableUri.toString())
                .put("stagedPath", stagedPath.orEmpty())
                .put("name", r.name)
                .put("folder", r.folder)
                .put("chatId", r.chatId)
                .put("size", r.size)
            val task = PersistedTask(
                id = id,
                kind = "upload",
                title = r.name,
                upload = true,
                total = r.size,
                mime = r.mime,
                target = r.target,
                status = TransferStatus.QUEUED,
                payload = payload,
            )
            _transfers.update {
                it + Transfer(
                    id = id,
                    name = r.name,
                    upload = true,
                    done = 0L,
                    total = r.size,
                    status = TransferStatus.QUEUED,
                    mime = r.mime,
                    target = r.target,
                    timestampMs = System.currentTimeMillis(),
                    isChunkResumable = isChunkResumableTask("upload", r.target),
                    savedDisplayName = r.name,
                    transferKindLabel = kindDisplayLabel("upload", true, r.target),
                    triggerSaved = true,
                    folderModeLabel = r.folderModeLabel,
                    conflictPolicyLabel = r.conflictPolicyLabel,
                    localPathOrUri = durableUri.toString(),
                    remoteFolderPath = r.folder,
                )
            }
            launchTask(task)
        }
        flushQueueToDisk()
        ensureService()
        ToastEngine.show(
            title = "${requests.size} Unggahan Ditambahkan",
            message = "Tujuan: ${targetLabel(requests.first().target)}",
            kind = ToastKind.TRANSFER,
            actions = listOf(
                ToastAction("Jeda", "toast_enq_pause") { pauseAll() },
                ToastAction("Lihat", "toast_enq_view", routeTarget = "transfers"),
                ToastAction("Batal", "toast_enq_cancel") { cancelAll() },
            ),
            ctx = ctx,
        )
    }

    fun enqueueDownload(
        file: CloudFile,
        overrideTreeUri: String? = null,
        folderModeLabel: String = "Pisahkan 1:1",
        conflictPolicyLabel: String = "Lewati Duplikat",
    ) {
        val id = newId("dl")
        val payload = JSONObject()
            .put("fileId", file.fileId)
            .put("name", file.name)
            .put("overrideTreeUri", overrideTreeUri.orEmpty())
        val task = PersistedTask(id, "td_dl", file.name, false, file.sizeBytes, file.mime, "telegram", TransferStatus.QUEUED, payload)
        _transfers.update {
            it + Transfer(
                id = id,
                name = file.name,
                upload = false,
                done = 0L,
                total = file.sizeBytes,
                status = TransferStatus.QUEUED,
                mime = file.mime,
                target = "telegram",
                timestampMs = System.currentTimeMillis(),
                isChunkResumable = true,
                savedDisplayName = file.name,
                transferKindLabel = kindDisplayLabel("td_dl", false, "telegram"),
                triggerSaved = true,
                folderModeLabel = folderModeLabel,
                conflictPolicyLabel = conflictPolicyLabel,
            )
        }
        launchTask(task)
        flushQueueToDisk()
        ensureService()
        ToastEngine.show(
            title = "Unduhan Dimulai",
            message = file.name,
            kind = ToastKind.TRANSFER,
            actions = listOf(
                ToastAction("Jeda", "toast_tddl_pause") { pause(id) },
                ToastAction("Lihat", "toast_tddl_view", routeTarget = "transfers"),
            ),
            ctx = ctx,
        )
    }

    /** Unduh massal dari semua Cloud ke folder pilihan (Download/Nexora Cloud atau SD Card / USB OTG). */
    fun enqueueCloudDownloads(
        items: List<CloudMediaItem>,
        settings: SettingsStore,
        overrideTreeUri: String? = null,
        folderModeLabel: String = "Pisahkan 1:1",
        conflictPolicyLabel: String = "Lewati Duplikat",
    ) {
        if (items.isEmpty()) return
        items.forEach { item ->
            val id = newId("dl")
            val target = targetFromSource(item.source)
            val payload = JSONObject()
                .put("source", item.source.name)
                .put("itemId", item.id)
                .put("name", item.name)
                .put("folder", item.folder)
                .put("sizeBytes", item.sizeBytes)
                .put("dateMs", item.dateMs)
                .put("isVideo", item.isVideo)
                .put("isVault", item.isVault)
                .put("sha", item.sha)
                .put("messageId", item.messageId)
                .put("fileId", item.fileId)
                .put("chatId", item.chatId)
                .put("localPath", item.localPath)
                .put("overrideTreeUri", overrideTreeUri.orEmpty())
            val task = PersistedTask(id, "cloud_dl", item.name, false, item.sizeBytes, item.mime, target, TransferStatus.QUEUED, payload)
            _transfers.update {
                it + Transfer(
                    id = id,
                    name = item.name,
                    upload = false,
                    done = 0L,
                    total = item.sizeBytes,
                    status = TransferStatus.QUEUED,
                    mime = item.mime,
                    target = target,
                    timestampMs = System.currentTimeMillis(),
                    isChunkResumable = isChunkResumableTask("cloud_dl", target),
                    savedDisplayName = item.name,
                    transferKindLabel = kindDisplayLabel("cloud_dl", false, target),
                    triggerSaved = true,
                    folderModeLabel = folderModeLabel,
                    conflictPolicyLabel = conflictPolicyLabel,
                    remoteFolderPath = item.folder,
                )
            }
            launchTask(task)
        }
        flushQueueToDisk()
        ensureService()
        ToastEngine.show(
            title = "${items.size} Unduhan Ditambahkan",
            message = "Mode: $folderModeLabel • $conflictPolicyLabel",
            kind = ToastKind.TRANSFER,
            actions = listOf(
                ToastAction("Jeda", "toast_cdl_pause") { pauseAll() },
                ToastAction("Lihat", "toast_cdl_view", routeTarget = "transfers"),
            ),
            ctx = ctx,
        )
    }

    fun enqueueCrossCloudTransfer(
        items: List<CloudMediaItem>,
        targetProvider: String,
        targetChatId: Long,
        targetFolder: String,
        move: Boolean,
        settings: SettingsStore,
    ) {
        if (items.isEmpty()) return
        items.forEach { item ->
            val id = newId(if (move) "mv" else "cp")
            val verb = if (move) "Pindah" else "Salin"
            val title = "$verb ${item.name} → ${targetLabel(targetProvider)}"
            val payload = JSONObject()
                .put("source", item.source.name)
                .put("itemId", item.id)
                .put("name", item.name)
                .put("folder", item.folder)
                .put("sizeBytes", item.sizeBytes)
                .put("dateMs", item.dateMs)
                .put("isVideo", item.isVideo)
                .put("isVault", item.isVault)
                .put("sha", item.sha)
                .put("messageId", item.messageId)
                .put("fileId", item.fileId)
                .put("chatId", item.chatId)
                .put("localPath", item.localPath)
                .put("targetProvider", targetProvider)
                .put("targetChatId", targetChatId)
                .put("targetFolder", targetFolder)
                .put("move", move)
            val total = item.sizeBytes.coerceAtLeast(1L)
            val task = PersistedTask(id, "xcloud", title, true, total, item.mime, targetProvider, TransferStatus.QUEUED, payload)
            _transfers.update {
                it + Transfer(
                    id = id,
                    name = title,
                    upload = true,
                    done = 0L,
                    total = total,
                    status = TransferStatus.QUEUED,
                    mime = item.mime,
                    target = targetProvider,
                    timestampMs = System.currentTimeMillis(),
                    isChunkResumable = isChunkResumableTask("xcloud", targetProvider),
                    savedDisplayName = item.name,
                    transferKindLabel = kindDisplayLabel("xcloud", true, targetProvider),
                    triggerSaved = true,
                    remoteFolderPath = targetFolder,
                )
            }
            launchTask(task)
        }
        flushQueueToDisk()
        ensureService()
    }

    /** Unduh dari Google Drive / GitHub / WebDAV / FTP / S3 / Dropbox ke folder pilihan. */
    fun enqueueRemoteDownload(
        f: RemoteFile,
        overrideTreeUri: String? = null,
        folderModeLabel: String = "Pisahkan 1:1",
        conflictPolicyLabel: String = "Lewati Duplikat",
    ) {
        val id = newId("dl")
        val payload = JSONObject()
            .put("source", f.source)
            .put("remoteId", f.id)
            .put("name", f.name)
            .put("overrideTreeUri", overrideTreeUri.orEmpty())
        val task = PersistedTask(id, "remote_dl", f.name, false, f.sizeBytes, f.mime, f.source, TransferStatus.QUEUED, payload)
        _transfers.update {
            it + Transfer(
                id = id,
                name = f.name,
                upload = false,
                done = 0L,
                total = f.sizeBytes,
                status = TransferStatus.QUEUED,
                mime = f.mime,
                target = f.source,
                timestampMs = System.currentTimeMillis(),
                isChunkResumable = isChunkResumableTask("remote_dl", f.source),
                savedDisplayName = f.name,
                transferKindLabel = kindDisplayLabel("remote_dl", false, f.source),
                triggerSaved = true,
                folderModeLabel = folderModeLabel,
                conflictPolicyLabel = conflictPolicyLabel,
                remoteFolderPath = f.folder,
            )
        }
        launchTask(task)
        flushQueueToDisk()
        ensureService()
        ToastEngine.show(
            title = "Unduhan Dimulai",
            message = "${f.name} (${targetLabel(f.source)})",
            kind = ToastKind.TRANSFER,
            actions = listOf(
                ToastAction("Jeda", "toast_rdl_pause") { pause(id) },
                ToastAction("Lihat", "toast_rdl_view", routeTarget = "transfers"),
            ),
            ctx = ctx,
        )
    }

    fun pause(id: String) {
        pausedIds.add(id)
        jobs[id]?.cancel()
        patch(id) {
            if (it.runningOrQueued) {
                it.copy(
                    status = TransferStatus.PAUSED,
                    speedBps = 0L,
                    chunkOffset = if (it.isChunkResumable) maxOf(it.chunkOffset, it.done) else it.chunkOffset,
                    timestampMs = System.currentTimeMillis(),
                )
            } else it
        }
        flushQueueToDisk()
    }

    fun resume(id: String) {
        val spec = specs[id] ?: return
        val updatedSpec = spec.copy(status = TransferStatus.QUEUED)
        patch(id) {
            val keepDone = if (it.isChunkResumable) maxOf(it.done, it.chunkOffset) else 0L
            it.copy(
                status = TransferStatus.QUEUED,
                done = keepDone,
                error = null,
                canceledByUser = false,
                retryCount = it.retryCount + 1,
                timestampMs = System.currentTimeMillis(),
            )
        }
        launchTask(updatedSpec)
        flushQueueToDisk()
        ensureService()
    }

    fun pauseAll() {
        val targets = _transfers.value.filter { it.runningOrQueued }
        if (targets.isEmpty()) return
        targets.forEach { pause(it.id) }
        ToastEngine.show(
            title = "${targets.size} Transfer Dijeda",
            message = "Offset chunk & unduhan Telegram tersimpan aman",
            kind = ToastKind.WARNING,
            actions = listOf(
                ToastAction("Lanjutkan", "toast_resume_all") { resumeAll() },
                ToastAction("Lihat", "toast_paused_view", routeTarget = "transfers"),
            ),
            ctx = ctx,
        )
    }

    fun resumeAll() {
        val targets = _transfers.value.filter { it.status == TransferStatus.PAUSED || (it.status == TransferStatus.FAILED && it.triggerSaved) }
        if (targets.isEmpty()) return
        targets.forEach { resume(it.id) }
        ToastEngine.show(
            title = "Melanjutkan ${targets.size} Transfer",
            message = "Transfer chunk/Telegram dilanjutkan dari bagian terakhir",
            kind = ToastKind.TRANSFER,
            actions = listOf(
                ToastAction("Jeda", "toast_pause_all") { pauseAll() },
                ToastAction("Lihat", "toast_resumed_view", routeTarget = "transfers"),
            ),
            ctx = ctx,
        )
    }

    fun retryAllFailed() {
        val retryable = _transfers.value.filter { (it.status == TransferStatus.FAILED || it.status == TransferStatus.CANCELED) && it.triggerSaved && specs.containsKey(it.id) }
        if (retryable.isEmpty()) {
            ToastEngine.show(
                title = "Tidak Ada yang Dapat Diulang",
                message = "Data pemicu tidak tersedia untuk item gagal/batal",
                kind = ToastKind.INFO,
                ctx = ctx,
            )
            return
        }
        retryable.forEach { retry(it.id) }
        ToastEngine.show(
            title = "Mengulangi ${retryable.size} Transfer",
            message = "Semua antrean gagal dengan data pemicu kembali berjalan",
            kind = ToastKind.TRANSFER,
            actions = listOf(ToastAction("Lihat", "toast_retry_view", routeTarget = "transfers")),
            ctx = ctx,
        )
    }

    fun cancel(id: String) {
        canceledIds.add(id)
        pausedIds.remove(id)
        jobs[id]?.cancel()
        patch(id) {
            if (it.active) it.copy(status = TransferStatus.CANCELED, speedBps = 0L, canceledByUser = true, timestampMs = System.currentTimeMillis())
            else it
        }
        flushQueueToDisk()
    }

    fun cancelAll() {
        _transfers.value.filter { it.active }.forEach { cancel(it.id) }
    }

    fun retry(id: String) {
        val spec = specs[id] ?: return
        patch(id) {
            val nextDone = if (it.isChunkResumable && it.status == TransferStatus.PAUSED) maxOf(it.done, it.chunkOffset) else 0L
            it.copy(
                status = TransferStatus.QUEUED,
                error = null,
                done = nextDone,
                speedBps = 0L,
                canceledByUser = false,
                retryCount = it.retryCount + 1,
                timestampMs = System.currentTimeMillis(),
            )
        }
        launchTask(spec.copy(status = TransferStatus.QUEUED))
        flushQueueToDisk()
        ensureService()
    }

    fun forceBypassConditions(id: String) {
        bypassedIds.add(id)
        patch(id) { it.copy(bypassConditions = true, waitingReason = "") }
        val tr = _transfers.value.firstOrNull { it.id == id }
        if (tr != null && (tr.status == TransferStatus.PAUSED || tr.status == TransferStatus.FAILED)) {
            resume(id)
        } else {
            conditionPulse.tryEmit(Unit)
            flushQueueToDisk()
        }
    }

    fun onConditionsChanged() {
        TransferSpeedGovernor.refreshTelemetry(ctx)
        conditionPulse.tryEmit(Unit)
    }

    fun clearFinished() {
        val finishedIds = _transfers.value.filter { !it.active }.map { it.id }.toSet()
        finishedIds.forEach { cleanupStagedFile(specs.remove(it)) }
        _transfers.update { list -> list.filter { it.active } }
        flushQueueToDisk()
    }

    fun notifyCloudChanged() = _changeTick.update { it + 1 }

    fun scheduleRecoveryWorker() {
        if (!FeatureSwitches.bgTransferAntiKill || !hasPendingOrRunning()) return
        flushQueueToDisk()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<TransferWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "nexora_transfer_recovery",
            ExistingWorkPolicy.REPLACE,
            req,
        )
        DebugLogger.log(DebugCategory.TRANSFER, "INFO", "TransferWorker anti-kill dijadwalkan untuk pemulihan antrean")
    }

    private fun ensureService() {
        if (FeatureSwitches.bgTransferAntiKill) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, TransferService::class.java)) }
        }
    }
}
