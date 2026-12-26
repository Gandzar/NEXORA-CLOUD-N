package com.nexoracloud.app.util

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.view.WindowManager
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class WakeReason(val label: String) {
    GLOBAL("CPU Global"),
    TRANSFER("Transfer"),
    BACKUP("Auto-Backup"),
    AI_INDEX("Indeks AI"),
}

data class WakeLockStatus(
    val held: Boolean = false,
    val wifiLockHeld: Boolean = false,
    val reasons: Set<WakeReason> = emptySet(),
    val timeoutMinutes: Int = 30,
    val chargingOnly: Boolean = false,
    val isCharging: Boolean = false,
    val waitingForCharge: Boolean = false,
    val keepScreenOnActive: Boolean = false,
    val statusText: String = "Siaga",
)

/**
 * Pengelola terpusat PARTIAL_WAKE_LOCK, WifiLock, & FLAG_KEEP_SCREEN_ON Nexora Cloud:
 * - Melacak alasan aktif (Global CPU, Transfer, Auto-Backup, Indeks AI)
 * - Mengaktifkan WifiLock performa tinggi saat transfer/backup layar mati bila diaktifkan
 * - Mendukung batas waktu aman (10/30/60 menit) atau khusus saat diisi daya (-1)
 * - Mencegah kebocoran WakeLock/WifiLock dan menjaga baterai tetap aman.
 */
object WakeLockManager {
    private const val TAG = "NexoraCloud::UnifiedWakeLock"
    private const val WIFI_TAG = "NexoraCloud::TransferWifiLock"
    private const val CHARGING_CAP_MS = 120 * 60 * 1000L

    private val lock = Any()
    private val activeReasons = LinkedHashSet<WakeReason>()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var currentKeepScreenOn = false

    private val _status = MutableStateFlow(WakeLockStatus())
    val status: StateFlow<WakeLockStatus> = _status.asStateFlow()

    fun isDeviceCharging(ctx: Context): Boolean = runCatching {
        val intent = ctx.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
    }.getOrDefault(false)

    fun acquire(ctx: Context, reason: WakeReason, settings: SettingsStore? = null) {
        val s = settings ?: SettingsStore.getCached(ctx)
        if (!isReasonAllowed(reason, s)) {
            release(ctx, reason, s)
            return
        }
        synchronized(lock) {
            activeReasons.add(reason)
            syncHardwareLocked(ctx.applicationContext, s)
        }
    }

    fun release(ctx: Context, reason: WakeReason, settings: SettingsStore? = null) {
        val s = settings ?: SettingsStore.getCached(ctx)
        synchronized(lock) {
            activeReasons.remove(reason)
            syncHardwareLocked(ctx.applicationContext, s)
        }
    }

    fun releaseAll(ctx: Context? = null) {
        synchronized(lock) {
            activeReasons.clear()
            releaseHardwareLocked()
            val s = ctx?.let { runCatching { SettingsStore.getCached(it) }.getOrNull() }
            val timeout = s?.wakeTimeoutMinutes ?: 30
            _status.value = WakeLockStatus(
                held = false,
                wifiLockHeld = false,
                reasons = emptySet(),
                timeoutMinutes = timeout,
                chargingOnly = timeout < 0,
                isCharging = ctx?.let(::isDeviceCharging) ?: false,
                waitingForCharge = false,
                keepScreenOnActive = currentKeepScreenOn,
                statusText = if (currentKeepScreenOn) "Layar Aktif" else "Siaga",
            )
        }
    }

    fun syncGlobal(ctx: Context, settings: SettingsStore) {
        synchronized(lock) {
            if (settings.wakeCpuGlobal) {
                activeReasons.add(WakeReason.GLOBAL)
            } else {
                activeReasons.remove(WakeReason.GLOBAL)
            }
            if (!settings.wakeAutoTransfer && !FeatureSwitches.bgTransferAntiKill) {
                activeReasons.remove(WakeReason.TRANSFER)
            }
            if (!settings.wakeAutoBackup) {
                activeReasons.remove(WakeReason.BACKUP)
            }
            if (!settings.wakeAutoAiIndex) {
                activeReasons.remove(WakeReason.AI_INDEX)
            }
            syncHardwareLocked(ctx.applicationContext, settings)
        }
    }

    fun applyKeepScreenOn(activity: Activity?, settings: SettingsStore, isMediaViewerOpen: Boolean) {
        val shouldKeep = when (settings.keepScreenOnMode) {
            SettingsStore.KEEP_SCREEN_ALWAYS -> true
            SettingsStore.KEEP_SCREEN_MEDIA -> isMediaViewerOpen
            else -> false
        }
        currentKeepScreenOn = shouldKeep
        activity?.runOnUiThread {
            if (shouldKeep) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        synchronized(lock) {
            val cur = _status.value
            _status.value = cur.copy(
                keepScreenOnActive = shouldKeep,
                statusText = buildStatusText(cur.held, cur.reasons, cur.waitingForCharge, shouldKeep),
            )
        }
    }

    private fun isReasonAllowed(reason: WakeReason, s: SettingsStore): Boolean = when (reason) {
        WakeReason.GLOBAL -> s.wakeCpuGlobal
        WakeReason.TRANSFER -> s.wakeAutoTransfer || FeatureSwitches.bgTransferAntiKill
        WakeReason.BACKUP -> s.wakeAutoBackup
        WakeReason.AI_INDEX -> s.wakeAutoAiIndex
    }

    @SuppressLint("WakelockTimeout")
    private fun syncHardwareLocked(appCtx: Context, s: SettingsStore) {
        val timeoutMin = s.wakeTimeoutMinutes
        val chargingOnly = timeoutMin < 0
        val charging = isDeviceCharging(appCtx)
        val hasReasons = activeReasons.isNotEmpty()
        val waitingForCharge = hasReasons && chargingOnly && !charging
        val shouldHold = hasReasons && (!chargingOnly || charging)
        val wantWifiLock = shouldHold &&
            FeatureSwitches.bgTransferAntiKill &&
            s.bool(SettingsStore.KEY_TRANSFER_WIFI_LOCK, true) &&
            (WakeReason.TRANSFER in activeReasons || WakeReason.BACKUP in activeReasons)

        if (shouldHold) {
            val timeoutMs = when {
                chargingOnly -> CHARGING_CAP_MS
                timeoutMin <= 0 -> 30 * 60 * 1000L
                else -> timeoutMin.coerceIn(5, 120) * 60 * 1000L
            }
            runCatching {
                val pm = appCtx.getSystemService(PowerManager::class.java)
                val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG).apply {
                    setReferenceCounted(false)
                }.also { wakeLock = it }
                wl.acquire(timeoutMs)
            }
        } else {
            releaseWakeLockOnly()
        }

        if (wantWifiLock) {
            runCatching {
                val wm = appCtx.applicationContext.getSystemService(WifiManager::class.java)
                if (wm != null) {
                    @Suppress("DEPRECATION")
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    val lockObj = wifiLock ?: wm.createWifiLock(mode, WIFI_TAG).apply {
                        setReferenceCounted(false)
                    }.also { wifiLock = it }
                    if (!lockObj.isHeld) lockObj.acquire()
                }
            }
        } else {
            releaseWifiLockOnly()
        }

        val held = wakeLock?.isHeld == true
        val wifiHeld = wifiLock?.isHeld == true
        val reasonsCopy = activeReasons.toSet()
        _status.value = WakeLockStatus(
            held = held,
            wifiLockHeld = wifiHeld,
            reasons = reasonsCopy,
            timeoutMinutes = timeoutMin,
            chargingOnly = chargingOnly,
            isCharging = charging,
            waitingForCharge = waitingForCharge,
            keepScreenOnActive = currentKeepScreenOn,
            statusText = buildStatusText(held, reasonsCopy, waitingForCharge, currentKeepScreenOn),
        )
    }

    private fun releaseWakeLockOnly() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun releaseWifiLockOnly() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun releaseHardwareLocked() {
        releaseWakeLockOnly()
        releaseWifiLockOnly()
    }

    private fun buildStatusText(
        held: Boolean,
        reasons: Set<WakeReason>,
        waitingForCharge: Boolean,
        keepScreenOn: Boolean,
    ): String = when {
        held && reasons.isNotEmpty() -> "Aktif (${reasons.joinToString(", ") { it.label }})"
        waitingForCharge -> "Menunggu Cas"
        keepScreenOn -> "Layar Aktif"
        else -> "Siaga"
    }
}
