package com.nexoracloud.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.WakeLockManager

@Composable
internal fun WakeLockSettingsSection(
    settings: SettingsStore,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val wlStatus by WakeLockManager.status.collectAsState()

    val badgeColor = when {
        wlStatus.held -> Color(0xFF16A34A)
        wlStatus.waitingForCharge -> Color(0xFFD97706)
        wlStatus.keepScreenOnActive -> t.accent
        else -> t.palette.muted
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Bolt, null, tint = t.accent, modifier = Modifier.size(20.dp))
                Column {
                    Text("Wake Lock & Layar", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text("Cegah CPU tidur saat proses penting", color = t.palette.muted, fontSize = 11.sp)
                }
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(badgeColor.copy(alpha = 0.16f))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
                    .testTag("wakelock_status_badge"),
            ) {
                Text(
                    text = wlStatus.statusText,
                    color = badgeColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        CategorySwitchRow(
            title = "WakeLock CPU Global",
            subtitle = "Jaga proses tetap berjalan meski layar redup atau mati",
            checked = settings.wakeCpuGlobal,
            tag = "switch_wake_cpu_global",
        ) { settings.setWakeCpuGlobal(it) }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.ScreenLockPortrait, null, tint = t.palette.muted, modifier = Modifier.size(16.dp))
                Text("Layar Tetap Menyala (Keep Screen On)", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            SegmentedChoiceRow(
                options = listOf(
                    SettingsStore.KEEP_SCREEN_OFF to "Mati",
                    SettingsStore.KEEP_SCREEN_MEDIA to "Media",
                    SettingsStore.KEEP_SCREEN_ALWAYS to "Selalu",
                ),
                selected = settings.keepScreenOnMode,
                tagPrefix = "keep_screen_mode_",
                onSelect = { settings.setKeepScreenOnMode(it) },
            )
        }

        HorizontalDivider(color = t.palette.muted.copy(alpha = 0.12f))
        Text("WakeLock Otomatis Per Tugas", color = t.palette.muted, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)

        CategorySwitchRow(
            title = "Otomatis saat Transfer",
            subtitle = "Menjaga unggah & unduh multi-cloud anti-terputus",
            checked = settings.wakeAutoTransfer,
            tag = "switch_wake_auto_transfer",
        ) {
            settings.put(SettingsStore.KEY_WAKE_AUTO_TRANSFER, it)
            WakeLockManager.syncGlobal(ctx, settings)
        }
        CategorySwitchRow(
            title = "Otomatis saat Auto-Backup",
            subtitle = "Aktif selama pekerja cadangan terjadwal berjalan",
            checked = settings.wakeAutoBackup,
            tag = "switch_wake_auto_backup",
        ) {
            settings.put(SettingsStore.KEY_WAKE_AUTO_BACKUP, it)
            WakeLockManager.syncGlobal(ctx, settings)
        }
        CategorySwitchRow(
            title = "Otomatis saat Indeks AI Lokal",
            subtitle = "Mencegah pemindaian wajah & objek ML Kit terhenti",
            checked = settings.wakeAutoAiIndex,
            tag = "switch_wake_auto_ai_index",
        ) {
            settings.put(SettingsStore.KEY_WAKE_AUTO_AI_INDEX, it)
            WakeLockManager.syncGlobal(ctx, settings)
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.BatteryChargingFull, null, tint = t.palette.muted, modifier = Modifier.size(16.dp))
                Text("Batas Waktu Aman (Timeout)", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            SegmentedChoiceRow(
                options = listOf(
                    "10" to "10 mnt",
                    "30" to "30 mnt",
                    "60" to "60 mnt",
                    "-1" to "Saat Cas",
                ),
                selected = settings.wakeTimeoutMinutes.toString(),
                tagPrefix = "wake_timeout_",
                onSelect = { settings.setWakeTimeoutMinutes(it.toIntOrNull() ?: 30) },
            )
        }
    }
}

@Composable
internal fun SegmentedChoiceRow(
    options: List<Pair<String, String>>,
    selected: String,
    tagPrefix: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(t.palette.surface.copy(alpha = if (t.perf.glassEffects) 0.62f else 0.94f))
            .border(1.dp, t.palette.muted.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (id, label) ->
            val picked = selected == id
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (picked) t.accent else Color.Transparent)
                    .clickable { onSelect(id) }
                    .padding(horizontal = 6.dp, vertical = 8.dp)
                    .testTag("$tagPrefix$id"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (picked) Color.White else t.palette.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
