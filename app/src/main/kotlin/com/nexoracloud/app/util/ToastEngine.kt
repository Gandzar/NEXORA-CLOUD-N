package com.nexoracloud.app.util

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.nexoracloud.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

enum class ToastStyle(val id: String, val label: String, val subtitle: String) {
    NATIVE("native", "Native Bawaan", "Toast & notifikasi standar Android"),
    DYNAMIC_ISLAND("dynamic_island", "Dynamic Island", "Kapsul pegas interaktif + aksi cepat"),
    LIQUID_BAR("liquid_bar", "Liquid Bar", "Border bercahaya + gelombang fluida 60fps"),
    CLASSIC_NOTIF("classic_notif", "Classic Notif", "Kartu heads-up multi-baris bergaya SMS");

    companion object {
        fun fromId(id: String?): ToastStyle =
            entries.firstOrNull { it.id == id } ?: DYNAMIC_ISLAND
    }
}

enum class ToastPosition(val id: String, val label: String) {
    TOP("top", "Atas (Top)"),
    BOTTOM("bottom", "Bawah (Di atas Navbar)");

    companion object {
        fun fromId(id: String?): ToastPosition =
            entries.firstOrNull { it.id == id } ?: TOP
    }
}

enum class ToastKind {
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
    TRANSFER,
    DUPLICATE,
    AI,
}

data class ToastAction(
    val label: String,
    val tag: String = "",
    val routeTarget: String? = null,
    val onClick: () -> Unit = {},
)

data class ToastConfig(
    val style: ToastStyle = ToastStyle.DYNAMIC_ISLAND,
    val position: ToastPosition = ToastPosition.TOP,
    val durationMs: Long = 3500L,
    val hapticEnabled: Boolean = true,
    val nativeFallback: Boolean = true,
)

data class NexoraToast(
    val id: Long,
    val title: String,
    val message: String = "",
    val kind: ToastKind = ToastKind.INFO,
    val progress: Float? = null,
    val actions: List<ToastAction> = emptyList(),
    val durationMs: Long = 3500L,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Mesin notifikasi & toast terpusat bergaya AlisaGit:
 * - Default: Dynamic Island di Atas (Top) layar
 * - 4 gaya visual GPU-light, posisi Atas/Bawah, durasi kustom, haptic 10ms
 * - Fallback otomatis ke notifikasi status bar native Android saat aplikasi di latar belakang / layar mati
 */
object ToastEngine {
    private const val PREF_NAME = "nexora_toast_engine_v1"
    private const val KEY_STYLE = "style"
    private const val KEY_POSITION = "position"
    private const val KEY_DURATION = "duration_ms"
    private const val KEY_HAPTIC = "haptic_10ms"
    private const val KEY_NATIVE_FALLBACK = "native_fallback"

    const val EXTRA_NAV_ROUTE = "nexora_notif_route"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val seq = AtomicLong(1L)
    private var dismissJob: Job? = null

    @Volatile
    private var appCtx: Context? = null

    @Volatile
    private var initialized = false

    @Volatile
    var isAppInForeground: Boolean = true

    private val _config = MutableStateFlow(ToastConfig())
    val config: StateFlow<ToastConfig> = _config.asStateFlow()

    private val _current = MutableStateFlow<NexoraToast?>(null)
    val current: StateFlow<NexoraToast?> = _current.asStateFlow()

    fun ensureInit(ctx: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val application = ctx.applicationContext
            appCtx = application
            val p = application.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            _config.value = ToastConfig(
                style = ToastStyle.fromId(p.getString(KEY_STYLE, ToastStyle.DYNAMIC_ISLAND.id)),
                position = ToastPosition.fromId(p.getString(KEY_POSITION, ToastPosition.TOP.id)),
                durationMs = p.getLong(KEY_DURATION, 3500L).coerceIn(1500L, 10000L),
                hapticEnabled = p.getBoolean(KEY_HAPTIC, true),
                nativeFallback = p.getBoolean(KEY_NATIVE_FALLBACK, true),
            )
            ensureAlertsChannel(application)
            initialized = true
        }
    }

    fun updateConfig(ctx: Context, transform: ToastConfig.() -> ToastConfig) {
        ensureInit(ctx)
        val next = _config.value.transform().let {
            it.copy(durationMs = it.durationMs.coerceIn(1500L, 10000L))
        }
        _config.value = next
        ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_STYLE, next.style.id)
            .putString(KEY_POSITION, next.position.id)
            .putLong(KEY_DURATION, next.durationMs)
            .putBoolean(KEY_HAPTIC, next.hapticEnabled)
            .putBoolean(KEY_NATIVE_FALLBACK, next.nativeFallback)
            .apply()
    }

    fun resetConfig(ctx: Context) {
        updateConfig(ctx) { ToastConfig() }
    }

    fun show(
        title: String,
        message: String = "",
        kind: ToastKind = ToastKind.INFO,
        progress: Float? = null,
        actions: List<ToastAction> = emptyList(),
        durationOverrideMs: Long? = null,
        routeHint: String? = null,
        ctx: Context? = null,
    ) {
        ctx?.let { ensureInit(it) }
        val c = appCtx
        val cfg = _config.value
        val dur = (durationOverrideMs ?: cfg.durationMs).coerceIn(1500L, 10000L)

        if (cfg.hapticEnabled && c != null) {
            triggerHaptic10ms(c)
        }

        val screenOn = c?.let { isScreenInteractive(it) } ?: true
        val useNativeSystemNotif = cfg.nativeFallback && (!isAppInForeground || !screenOn)

        if (useNativeSystemNotif && c != null) {
            postSystemNotification(c, title, message, kind, routeHint ?: actions.firstOrNull { it.routeTarget != null }?.routeTarget)
            return
        }

        if (cfg.style == ToastStyle.NATIVE) {
            if (c != null) {
                scope.launch {
                    val text = if (message.isNotBlank()) "$title\n$message" else title
                    Toast.makeText(c, text, if (dur > 3500L) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                }
            }
            return
        }

        val toast = NexoraToast(
            id = seq.getAndIncrement(),
            title = title,
            message = message,
            kind = kind,
            progress = progress,
            actions = actions.take(3),
            durationMs = dur,
        )
        _current.value = toast
        dismissJob?.cancel()
        dismissJob = scope.launch {
            delay(dur)
            if (_current.value?.id == toast.id) {
                _current.value = null
            }
        }
    }

    fun dismiss() {
        dismissJob?.cancel()
        _current.value = null
    }

    private fun isScreenInteractive(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(PowerManager::class.java)?.isInteractive ?: true
    }.getOrDefault(true)

    private fun triggerHaptic10ms(ctx: Context) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(10L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(10L)
                }
            }
        }
    }

    private fun postSystemNotification(
        ctx: Context,
        title: String,
        message: String,
        kind: ToastKind,
        routeHint: String?,
    ) {
        runCatching {
            ensureAlertsChannel(ctx)
            val intent = Intent(ctx, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (!routeHint.isNullOrBlank()) {
                    putExtra(EXTRA_NAV_ROUTE, routeHint)
                }
            }
            val pi = PendingIntent.getActivity(
                ctx,
                (System.currentTimeMillis() and 0xFFFF).toInt(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val icon = when (kind) {
                ToastKind.TRANSFER -> android.R.drawable.stat_sys_upload_done
                ToastKind.ERROR -> android.R.drawable.stat_notify_error
                else -> android.R.drawable.stat_notify_more
            }
            val notif = NotificationCompat.Builder(ctx, ALERTS_CHANNEL)
                .setSmallIcon(icon)
                .setContentTitle(title)
                .setContentText(message.ifBlank { "Ketuk untuk membuka Nexora Cloud" })
                .setStyle(NotificationCompat.BigTextStyle().bigText(message.ifBlank { title }))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            ctx.getSystemService(NotificationManager::class.java)
                .notify((5000 + (seq.get() % 500)).toInt(), notif)
        }
    }
}
