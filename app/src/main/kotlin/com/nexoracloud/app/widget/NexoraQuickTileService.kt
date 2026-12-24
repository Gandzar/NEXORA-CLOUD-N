package com.nexoracloud.app.widget

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.nexoracloud.app.MainActivity
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.ShortcutNavigationBus

/**
 * Quick Settings Tile Nexora: buka cepat Unggah / Beresin dari panel atas Android.
 * Menghormati sakelar `quickSettingsTileEnabled` di Setelan → Otomatisasi.
 */
class NexoraQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val enabled = runCatching { SettingsStore.getCached(this).appFlags.quickSettingsTileEnabled }.getOrDefault(false)
        qsTile?.let { tile ->
            tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.label = if (enabled) "Nexora Unggah" else "Nexora (Nonaktif)"
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val enabled = runCatching { SettingsStore.getCached(this).appFlags.quickSettingsTileEnabled }.getOrDefault(false)
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (enabled) action = ShortcutNavigationBus.ACTION_QUICK_UPLOAD
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(
                this,
                401,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}
