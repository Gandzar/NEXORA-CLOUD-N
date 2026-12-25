package com.nexoracloud.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

const val TRANSFER_CHANNEL = "nexora_transfer"
const val ALERTS_CHANNEL = "nexora_alerts"

fun ensureTransferChannel(ctx: Context) {
    if (Build.VERSION.SDK_INT >= 26) {
        ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(TRANSFER_CHANNEL, "Transfer Nexora", NotificationManager.IMPORTANCE_LOW))
    }
}

fun ensureAlertsChannel(ctx: Context) {
    if (Build.VERSION.SDK_INT >= 26) {
        val ch = NotificationChannel(ALERTS_CHANNEL, "Notifikasi Nexora", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Peringatan transfer, duplikat cloud/lokal, dan status Nexora AI"
            enableVibration(true)
        }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }
}

