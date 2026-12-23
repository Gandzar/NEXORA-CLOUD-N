package com.nexoracloud.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.nexoracloud.app.MainActivity
import com.nexoracloud.app.R
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.ShortcutNavigationBus

/**
 * Widget layar utama Nexora: akses cepat Cari, Beresin, & Unggah.
 * Menghormati sakelar `widgetEnabled` di Setelan → Otomatisasi.
 */
class NexoraQuickWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            updateOne(context, appWidgetManager, id)
        }
    }

    companion object {
        private fun makePending(ctx: Context, reqCode: Int, action: String?): PendingIntent {
            val intent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (action != null) this.action = action
            }
            return PendingIntent.getActivity(
                ctx,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun updateOne(ctx: Context, mgr: AppWidgetManager, widgetId: Int) {
            val enabled = runCatching { SettingsStore.getCached(ctx).appFlags.widgetEnabled }.getOrDefault(false)
            val rv = RemoteViews(ctx.packageName, R.layout.widget_nexora_quick)
            if (enabled) {
                rv.setTextViewText(R.id.widget_title, "Nexora Cloud")
                rv.setViewVisibility(R.id.widget_buttons_row, View.VISIBLE)
                rv.setOnClickPendingIntent(R.id.widget_root, makePending(ctx, 10, null))
                rv.setOnClickPendingIntent(R.id.widget_btn_search, makePending(ctx, 11, ShortcutNavigationBus.ACTION_SEARCH))
                rv.setOnClickPendingIntent(R.id.widget_btn_beresin, makePending(ctx, 12, ShortcutNavigationBus.ACTION_BERESIN))
                rv.setOnClickPendingIntent(R.id.widget_btn_upload, makePending(ctx, 13, ShortcutNavigationBus.ACTION_QUICK_UPLOAD))
            } else {
                rv.setTextViewText(R.id.widget_title, "Widget nonaktif • Aktifkan di Setelan → Otomatisasi")
                rv.setViewVisibility(R.id.widget_buttons_row, View.GONE)
                rv.setOnClickPendingIntent(R.id.widget_root, makePending(ctx, 10, null))
            }
            mgr.updateAppWidget(widgetId, rv)
        }

        fun refreshAll(ctx: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(ctx.applicationContext)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx.applicationContext, NexoraQuickWidget::class.java))
                ids.forEach { updateOne(ctx.applicationContext, mgr, it) }
            }
        }
    }
}
