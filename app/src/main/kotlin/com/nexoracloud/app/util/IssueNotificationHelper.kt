package com.nexoracloud.app.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nexoracloud.app.MainActivity
import com.nexoracloud.app.data.SettingsStore

/**
 * Pengirim notifikasi masalah (login kedaluwarsa, backup gagal, kuota hampir penuh).
 * Hanya aktif bila sakelar `issueNotificationsEnabled` ON (mati di Mode Ori).
 */
object IssueNotificationHelper {
    const val CHANNEL_ID = "nexora_issues"
    private const val ID_LOGIN = 4501
    private const val ID_BACKUP = 4502
    private const val ID_QUOTA = 4503

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Peringatan & Masalah Nexora",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = "Notifikasi saat login kedaluwarsa, backup gagal, atau kuota hampir penuh"
                    },
                )
            }
        }
    }

    private fun canNotify(ctx: Context, settings: SettingsStore): Boolean {
        if (!settings.appFlags.issueNotificationsEnabled) return false
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
        }
        return true
    }

    private fun post(ctx: Context, id: Int, title: String, message: String, shortcutAction: String? = null) {
        ensureChannel(ctx)
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (shortcutAction != null) action = shortcutAction
        }
        val pi = PendingIntent.getActivity(
            ctx,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
            // Permission revoked between check and notify
        }
    }

    fun notifyLoginExpired(ctx: Context, settings: SettingsStore, providerName: String) {
        if (!canNotify(ctx, settings)) return
        post(
            ctx,
            ID_LOGIN,
            "Sesi $providerName kedaluwarsa",
            "Ketuk untuk membuka Nexora dan masuk kembali agar sinkronisasi tetap berjalan.",
        )
    }

    fun notifyBackupFailed(ctx: Context, settings: SettingsStore, detail: String) {
        if (!canNotify(ctx, settings)) return
        post(
            ctx,
            ID_BACKUP,
            "Auto-backup gagal",
            detail.ifBlank { "Beberapa berkas gagal dicadangkan. Ketuk untuk memeriksa antrean." },
            ShortcutNavigationBus.ACTION_TRANSFERS,
        )
    }

    fun notifyQuotaNearFull(ctx: Context, settings: SettingsStore, providerName: String, percentUsed: Int) {
        if (!canNotify(ctx, settings)) return
        post(
            ctx,
            ID_QUOTA,
            "Kuota $providerName hampir penuh ($percentUsed%)",
            "Pertimbangkan menjalankan Beresin atau memindahkan cadangan ke cloud lain.",
            ShortcutNavigationBus.ACTION_BERESIN,
        )
    }
}
