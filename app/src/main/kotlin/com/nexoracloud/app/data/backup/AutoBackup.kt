package com.nexoracloud.app.data.backup

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.util.TRANSFER_CHANNEL
import com.nexoracloud.app.util.WakeLockManager
import com.nexoracloud.app.util.WakeReason
import com.nexoracloud.app.util.ensureTransferChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Daftar id media yang sudah dicadangkan per target (agar tidak diunggah dua kali). */
class BackupLedger(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("nexora_backup_ledger", Context.MODE_PRIVATE)
    fun has(target: String, id: Long): Boolean = sp.getStringSet("l_$target", emptySet())?.contains(id.toString()) == true
    @Synchronized fun mark(target: String, id: Long) {
        val cur = HashSet(sp.getStringSet("l_$target", emptySet()) ?: emptySet())
        cur.add(id.toString())
        sp.edit().putStringSet("l_$target", cur).apply()
    }
    fun count(target: String): Int = sp.getStringSet("l_$target", emptySet())?.size ?: 0
    fun reset(target: String) { sp.edit().remove("l_$target").apply() }
}

object AutoBackup {
    private const val UNIQUE = "nexora_auto_backup"

    fun apply(ctx: Context, s: SettingsStore) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (!s.bool("ab_enabled")) { wm.cancelUniqueWork(UNIQUE); return }
        if (s.long("ab_since") == 0L) s.put("ab_since", System.currentTimeMillis() - 24L * 3600 * 1000)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (s.bool("ab_wifi", true)) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(s.bool("ab_charging"))
            .build()
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(s.int("ab_hours", 12).toLong().coerceAtLeast(1), TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun runNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<AutoBackupWorker>().setInputData(workDataOf("manual" to true)).build()
        WorkManager.getInstance(ctx.applicationContext).enqueue(req)
    }
}

class AutoBackupWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private fun notif(text: String, done: Int, total: Int): Notification {
        ensureTransferChannel(ctx)
        return NotificationCompat.Builder(ctx, TRANSFER_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("Auto-backup Nexora").setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).setProgress(total, done, total == 0).build()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val n = notif("Menyiapkan…", 0, 0)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(4202, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(4202, n)
    }

    override suspend fun doWork(): Result {
        val s = SettingsStore.getCached(ctx)
        val manual = inputData.getBoolean("manual", false)
        if (!manual && !s.bool("ab_enabled")) return Result.success()
        if (!hasMediaAccess(ctx)) { Graph.log.warn("Auto-backup dilewati: izin media belum diberikan"); return Result.success() }
        val target = s.str("ab_target", "telegram")
        runCatching { setForeground(getForegroundInfo()) }

        if (target == "telegram") {
            com.nexoracloud.app.data.tdlib.TelegramAccountStore.ensureInitialized(ctx, s)
            val activeAcc = com.nexoracloud.app.data.tdlib.TelegramAccountStore.activeAccount()
            if (activeAcc != null) com.nexoracloud.app.data.tdlib.TelegramAccountStore.syncAccountToSettings(s, activeAcc)
            val restoreId = activeAcc?.accountId?.ifBlank { "default" } ?: "default"
            val restoreApiId = activeAcc?.apiId?.toIntOrNull() ?: s.apiId.toIntOrNull() ?: 0
            val restoreApiHash = activeAcc?.apiHash?.takeIf { it.length == 32 } ?: s.apiHash
            val restoreProxy = activeAcc?.proxyConfig() ?: s.proxyConfig()
            val tgVerified = (activeAcc?.hasValidCreds == true && activeAcc.sessionVerified) ||
                (s.hasTelegramCreds && s.tgSessionVerified)
            if (restoreApiId <= 0 || restoreApiHash.length != 32 || !tgVerified) {
                Graph.log.warn("Auto-backup: Telegram belum terverifikasi")
                com.nexoracloud.app.util.IssueNotificationHelper.notifyLoginExpired(ctx, s, "Telegram")
                return Result.success()
            }
            if (!Graph.td.auth.value.ready) {
                runCatching { Graph.td.start(restoreApiId, restoreApiHash, proxy = restoreProxy, accountId = restoreId) }
            }
            val ready = withTimeoutOrNull(90_000) { Graph.td.auth.first { it.ready } }
            if (ready == null) { Graph.log.warn("Auto-backup: Telegram belum siap, mencoba lagi nanti"); return Result.retry() }
        } else if (!s.isProviderConnected(target)) {
            Graph.log.warn("Auto-backup: penyedia tujuan '$target' belum dikonfigurasi/terhubung")
            com.nexoracloud.app.util.IssueNotificationHelper.notifyLoginExpired(ctx, s, target)
            return Result.success()
        }

        val ledger = BackupLedger(ctx)
        val since = if (manual) 0L else s.long("ab_since")
        val albums = s.strSet("ab_buckets")
        val prefix = s.str("upload_prefix", "Cadangan")
        val pending = MediaRepository.load(ctx).filter {
            it.dateMs >= since && (albums.isEmpty() || it.bucket in albums) && !ledger.has(target, it.id)
        }
        if (pending.isEmpty()) { s.put("ab_last_run", System.currentTimeMillis()); s.put("ab_last_count", 0); return Result.success() }

        var ok = 0
        var failed = 0
        WakeLockManager.acquire(ctx, WakeReason.BACKUP, s)
        try {
            for ((i, m) in pending.withIndex()) {
                if (isStopped) break
                runCatching { setForeground(ForegroundInfo(4202, notif("${i + 1}/${pending.size} • ${m.name}", i, pending.size), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)) }
                try {
                    val resolvedFolder = com.nexoracloud.app.data.DeviceTagManager.resolveUploadFolder(ctx, s, "$prefix/${m.bucket}")
                    Graph.transfers.uploadNow(UploadRequest(m.uri, m.name, resolvedFolder, s.cloudChatId, m.size, target, m.mime))
                    ledger.mark(target, m.id)
                    ok++
                } catch (e: Exception) {
                    failed++
                    Graph.log.warn("Auto-backup ${m.name} gagal: ${e.message}")
                    if (failed >= 5) break
                }
            }
        } finally {
            WakeLockManager.release(ctx, WakeReason.BACKUP, s)
        }
        s.put("ab_last_run", System.currentTimeMillis()); s.put("ab_last_count", ok)
        Graph.log.ok("Auto-backup selesai: $ok berkas terunggah, $failed gagal")
        if (failed > 0) {
            com.nexoracloud.app.util.IssueNotificationHelper.notifyBackupFailed(
                ctx, s, "$failed berkas gagal dicadangkan ke $target ($ok berhasil).",
            )
        }
        if (ok > 0) Graph.transfers.notifyCloudChanged()
        return if (failed > 0 && ok == 0) Result.retry() else Result.success()
    }
}
