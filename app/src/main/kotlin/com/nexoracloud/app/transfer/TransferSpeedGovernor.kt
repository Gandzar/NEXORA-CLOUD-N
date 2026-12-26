package com.nexoracloud.app.transfer

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.WakeLockManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale

data class AdvancedTransferConfig(
    val bwLimitEnabled: Boolean = false,
    val bwPreset: String = SettingsStore.BW_PRESET_MAX,
    val uploadKbps: Int = 0, // 0 = Unlimited, else 500..25000
    val downloadKbps: Int = 0, // 0 = Unlimited, else 500..25000
    val syncBothSpeed: Boolean = false,
    val thermalEnabled: Boolean = false,
    val thermalThresholdC: Int = 41,
    val thermalDropPct: Int = 50,
    val keepAliveEnabled: Boolean = true,
    val wifiLockEnabled: Boolean = true,
    val autoRetryEnabled: Boolean = true,
    val retryMaxCount: Int = 3, // -1 = Unlimited
    val retryDelaySec: Int = 10,
    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
    val schedulerEnabled: Boolean = false,
    val schedulerStartMin: Int = 22 * 60,
    val schedulerEndMin: Int = 6 * 60,
    val schedulerLargeOnly: Boolean = false,
    val checksumEnabled: Boolean = true,
    val checksumScope: String = SettingsStore.CHECKSUM_SCOPE_ALL,
    val historyClickAction: String = SettingsStore.HISTORY_CLICK_DETAIL,
) {
    companion object {
        const val LARGE_FILE_BYTES = 10L * 1024L * 1024L
        const val SCHED_LARGE_BYTES = 20L * 1024L * 1024L
        const val MIN_KBPS = 500
        const val MAX_SLIDER_KBPS = 25000

        fun fromSettings(s: SettingsStore): AdvancedTransferConfig = AdvancedTransferConfig(
            bwLimitEnabled = s.bool(SettingsStore.KEY_TRANSFER_BW_ENABLED, false),
            bwPreset = s.str(SettingsStore.KEY_TRANSFER_BW_PRESET, SettingsStore.BW_PRESET_MAX),
            uploadKbps = s.int(SettingsStore.KEY_TRANSFER_BW_UPLOAD_KBPS, 0).let { if (it <= 0) 0 else it.coerceIn(MIN_KBPS, MAX_SLIDER_KBPS) },
            downloadKbps = s.int(SettingsStore.KEY_TRANSFER_BW_DOWNLOAD_KBPS, 0).let { if (it <= 0) 0 else it.coerceIn(MIN_KBPS, MAX_SLIDER_KBPS) },
            syncBothSpeed = s.bool(SettingsStore.KEY_TRANSFER_BW_SYNC_BOTH, false),
            thermalEnabled = s.bool(SettingsStore.KEY_TRANSFER_THERMAL_ENABLED, false),
            thermalThresholdC = s.int(SettingsStore.KEY_TRANSFER_THERMAL_TEMP_C, 41).coerceIn(38, 45),
            thermalDropPct = s.int(SettingsStore.KEY_TRANSFER_THERMAL_DROP_PCT, 50).let { if (it in listOf(25, 50, 75)) it else 50 },
            keepAliveEnabled = s.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL),
            wifiLockEnabled = s.bool(SettingsStore.KEY_TRANSFER_WIFI_LOCK, true),
            autoRetryEnabled = s.bool(SettingsStore.KEY_TRANSFER_AUTO_RETRY_ENABLED, true),
            retryMaxCount = s.int(SettingsStore.KEY_TRANSFER_RETRY_MAX, 3).let { if (it in listOf(-1, 3, 5)) it else 3 },
            retryDelaySec = s.int(SettingsStore.KEY_TRANSFER_RETRY_DELAY_SEC, 10).coerceIn(3, 60),
            wifiOnly = s.bool(SettingsStore.KEY_TRANSFER_WIFI_ONLY, false),
            chargingOnly = s.bool(SettingsStore.KEY_TRANSFER_CHARGING_ONLY, false),
            schedulerEnabled = s.bool(SettingsStore.KEY_TRANSFER_SCHEDULER_ENABLED, false),
            schedulerStartMin = s.int(SettingsStore.KEY_TRANSFER_SCHED_START_MIN, 22 * 60).coerceIn(0, 1439),
            schedulerEndMin = s.int(SettingsStore.KEY_TRANSFER_SCHED_END_MIN, 6 * 60).coerceIn(0, 1439),
            schedulerLargeOnly = s.bool(SettingsStore.KEY_TRANSFER_SCHED_LARGE_ONLY, false),
            checksumEnabled = s.bool(SettingsStore.KEY_TRANSFER_CHECKSUM_ENABLED, true),
            checksumScope = s.str(SettingsStore.KEY_TRANSFER_CHECKSUM_SCOPE, SettingsStore.CHECKSUM_SCOPE_ALL),
            historyClickAction = s.str(SettingsStore.KEY_TRANSFER_HISTORY_CLICK_ACTION, SettingsStore.HISTORY_CLICK_DETAIL),
        )
    }
}

data class TransferRuntimeTelemetry(
    val batteryTempC: Float = 32.0f,
    val thermalThrottling: Boolean = false,
    val effectiveUploadKbps: Int = 0,
    val effectiveDownloadKbps: Int = 0,
    val wifiConnected: Boolean = true,
    val isCharging: Boolean = false,
    val withinSchedule: Boolean = true,
)

data class ChecksumVerificationResult(
    val verified: Boolean,
    val sha256: String,
    val statusLabel: String,
)

/**
 * Pengatur kecepatan bandwidth (upload/download), Smart Cooling suhu baterai, WifiLock/WakeLock,
 * evaluasi kondisi Wi-Fi / Charging / Scheduler, serta verifikasi integritas SHA-256.
 */
object TransferSpeedGovernor {
    private val _telemetry = MutableStateFlow(TransferRuntimeTelemetry())
    val telemetry: StateFlow<TransferRuntimeTelemetry> = _telemetry.asStateFlow()

    @Volatile private var appCtx: Context? = null
    @Volatile private var lastTempSampleMs = 0L
    @Volatile private var cachedTempC = 32.0f
    @Volatile private var thermalLatched = false

    private val uploadLock = Any()
    private var uploadWindowStartNs = System.nanoTime()
    private var uploadBytesInWindow = 0L

    private val downloadLock = Any()
    private var downloadWindowStartNs = System.nanoTime()
    private var downloadBytesInWindow = 0L

    fun bind(ctx: Context) {
        appCtx = ctx.applicationContext
        refreshTelemetry(appCtx!!)
    }

    fun readBatteryTempC(ctx: Context?): Float {
        val c = ctx?.applicationContext ?: appCtx ?: return cachedTempC
        val now = System.currentTimeMillis()
        if (now - lastTempSampleMs < 2000L) return cachedTempC
        val temp = runCatching {
            val intent = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val raw = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 320) ?: 320
            (raw / 10f).coerceIn(10f, 80f)
        }.getOrDefault(cachedTempC)
        cachedTempC = temp
        lastTempSampleMs = now
        return temp
    }

    fun isWifiConnected(ctx: Context?): Boolean {
        val c = ctx?.applicationContext ?: appCtx ?: return true
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun isWithinScheduleWindow(startMin: Int, endMin: Int, nowMin: Int = currentMinuteOfDay()): Boolean {
        val s = startMin.coerceIn(0, 1439)
        val e = endMin.coerceIn(0, 1439)
        if (s == e) return true
        return if (s < e) {
            nowMin in s until e
        } else {
            nowMin >= s || nowMin < e
        }
    }

    fun currentMinuteOfDay(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    fun formatMinutes(min: Int): String {
        val m = min.coerceIn(0, 1439)
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
    }

    fun formatKbps(kbps: Int): String = when {
        kbps <= 0 -> "Unlimited"
        kbps >= 1024 -> String.format(Locale.US, "%.1f MB/s", kbps / 1024f)
        else -> "$kbps KB/s"
    }

    fun refreshTelemetry(ctx: Context? = appCtx): TransferRuntimeTelemetry {
        val c = ctx?.applicationContext ?: appCtx ?: return _telemetry.value
        appCtx = c
        val cfg = runCatching { AdvancedTransferConfig.fromSettings(SettingsStore.getCached(c)) }
            .onFailure { err ->
                com.nexoracloud.app.data.AppHealthLogger.logError(c, "TransferSpeedGovernor", "Gagal membaca pengaturan transfer", err)
            }
            .getOrDefault(AdvancedTransferConfig())
        val temp = readBatteryTempC(c)
        thermalLatched = updateThermalLatch(temp, cfg)
        val upCap = computeEffectiveCapKbps(cfg, isUpload = true, throttling = thermalLatched)
        val downCap = computeEffectiveCapKbps(cfg, isUpload = false, throttling = thermalLatched)
        val snap = TransferRuntimeTelemetry(
            batteryTempC = temp,
            thermalThrottling = thermalLatched,
            effectiveUploadKbps = upCap,
            effectiveDownloadKbps = downCap,
            wifiConnected = isWifiConnected(c),
            isCharging = WakeLockManager.isDeviceCharging(c),
            withinSchedule = !cfg.schedulerEnabled || isWithinScheduleWindow(cfg.schedulerStartMin, cfg.schedulerEndMin),
        )
        _telemetry.value = snap
        return snap
    }

    private fun updateThermalLatch(tempC: Float, cfg: AdvancedTransferConfig): Boolean {
        if (!cfg.thermalEnabled) return false
        val threshold = cfg.thermalThresholdC.toFloat()
        return if (thermalLatched) {
            tempC > (threshold - 1.0f)
        } else {
            tempC >= threshold
        }
    }

    private fun computeEffectiveCapKbps(cfg: AdvancedTransferConfig, isUpload: Boolean, throttling: Boolean): Int {
        val configured = if (cfg.bwLimitEnabled) {
            if (isUpload) cfg.uploadKbps else cfg.downloadKbps
        } else {
            0
        }
        if (!throttling) return configured
        val factor = cfg.thermalDropPct.coerceIn(10, 90) / 100f
        return if (configured > 0) {
            (configured * factor).toInt().coerceAtLeast(250)
        } else {
            // Saat Unlimited tetapi Smart Cooling aktif: turunkan ke plafon aman agar suhu turun
            (6000 * factor).toInt().coerceAtLeast(500)
        }
    }

    fun effectiveCapKbps(ctx: Context?, isUpload: Boolean): Int {
        val c = ctx?.applicationContext ?: appCtx ?: return 0
        val cfg = AdvancedTransferConfig.fromSettings(SettingsStore.getCached(c))
        val temp = readBatteryTempC(c)
        val throttling = updateThermalLatch(temp, cfg).also { thermalLatched = it }
        return computeEffectiveCapKbps(cfg, isUpload, throttling)
    }

    /** Menyesuaikan ukuran chunk stream agar CPU & modem tidak panas saat limit/cooling aktif. */
    fun recommendedChunkSize(ctx: Context?, defaultBytes: Int, isUpload: Boolean): Int {
        val capKbps = effectiveCapKbps(ctx, isUpload)
        return when {
            capKbps <= 0 -> defaultBytes
            capKbps <= 1024 -> minOf(defaultBytes, 16 * 1024)
            capKbps <= 4096 -> minOf(defaultBytes, 32 * 1024)
            else -> minOf(defaultBytes, 64 * 1024)
        }
    }

    /** Throttling sinkron berbasis token-bucket + delay agar CPU/modem aman dan batas agregat terjaga. */
    fun paceBlocking(ctx: Context?, bytesCount: Int, isUpload: Boolean) {
        if (bytesCount <= 0) return
        val capKbps = effectiveCapKbps(ctx, isUpload)
        if (capKbps <= 0) return

        val capBytesPerSec = capKbps.toLong() * 1024L
        val lock = if (isUpload) uploadLock else downloadLock
        var sleepMs = 0L

        synchronized(lock) {
            val now = System.nanoTime()
            val windowStart = if (isUpload) uploadWindowStartNs else downloadWindowStartNs
            val elapsedNs = (now - windowStart).coerceAtLeast(0L)
            if (elapsedNs >= 1_000_000_000L) {
                if (isUpload) {
                    uploadWindowStartNs = now
                    uploadBytesInWindow = bytesCount.toLong()
                } else {
                    downloadWindowStartNs = now
                    downloadBytesInWindow = bytesCount.toLong()
                }
            } else {
                val curBytes = (if (isUpload) uploadBytesInWindow else downloadBytesInWindow) + bytesCount.toLong()
                if (isUpload) uploadBytesInWindow = curBytes else downloadBytesInWindow = curBytes
                val expectedElapsedNs = (curBytes * 1_000_000_000L) / capBytesPerSec
                if (expectedElapsedNs > elapsedNs) {
                    sleepMs = ((expectedElapsedNs - elapsedNs) / 1_000_000L).coerceIn(1L, 160L)
                }
            }
        }
        if (sleepMs > 0L) {
            runCatching { Thread.sleep(sleepMs) }
        }
    }

    fun blockingReason(ctx: Context, fileSizeBytes: Long, bypassConditions: Boolean): String? {
        if (bypassConditions) return null
        val cfg = AdvancedTransferConfig.fromSettings(SettingsStore.getCached(ctx))
        if (cfg.wifiOnly && !isWifiConnected(ctx)) {
            return "Menunggu jaringan Wi-Fi"
        }
        if (cfg.chargingOnly && !WakeLockManager.isDeviceCharging(ctx)) {
            return "Menunggu pengisian daya"
        }
        if (cfg.schedulerEnabled) {
            val applies = !cfg.schedulerLargeOnly || fileSizeBytes <= 0L || fileSizeBytes >= AdvancedTransferConfig.SCHED_LARGE_BYTES
            if (applies && !isWithinScheduleWindow(cfg.schedulerStartMin, cfg.schedulerEndMin)) {
                return "Terjadwal ${formatMinutes(cfg.schedulerStartMin)}–${formatMinutes(cfg.schedulerEndMin)}"
            }
        }
        return null
    }

    fun shouldVerifyChecksum(cfg: AdvancedTransferConfig, sizeBytes: Long): Boolean {
        if (!cfg.checksumEnabled) return false
        return cfg.checksumScope == SettingsStore.CHECKSUM_SCOPE_ALL ||
            sizeBytes >= AdvancedTransferConfig.LARGE_FILE_BYTES
    }

    fun computeSha256(stream: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun computeSha256(file: File): String = FileInputStream(file).use { computeSha256(it) }

    fun computeSha256(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { computeSha256(it) }
    }.getOrNull()

    fun verifyFileIntegrity(
        file: File,
        expectedSize: Long,
        expectedSha: String,
        cfg: AdvancedTransferConfig,
    ): ChecksumVerificationResult {
        if (!file.isFile) {
            return ChecksumVerificationResult(false, "", "Berkas tidak ditemukan")
        }
        if (!shouldVerifyChecksum(cfg, file.length().coerceAtLeast(expectedSize))) {
            return ChecksumVerificationResult(true, "", "Verifikasi dilewati (sesuai aturan)")
        }
        val sha = runCatching { computeSha256(file) }.getOrDefault("")
        if (expectedSize > 0L && file.length() != expectedSize) {
            return ChecksumVerificationResult(false, sha, "Ukuran tidak cocok (${file.length()} / $expectedSize byte)")
        }
        val cleanExpected = expectedSha.trim().lowercase(Locale.US)
        if (cleanExpected.length == 64 && sha.isNotBlank() && sha != cleanExpected) {
            return ChecksumVerificationResult(false, sha, "Hash SHA-256 tidak cocok")
        }
        return ChecksumVerificationResult(
            verified = sha.isNotBlank(),
            sha256 = sha,
            statusLabel = if (cleanExpected.length == 64) "SHA-256 cocok 100%" else "SHA-256 terhitung & utuh",
        )
    }
}
