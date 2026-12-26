package com.nexoracloud.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.transfer.AdvancedTransferConfig
import com.nexoracloud.app.transfer.TransferSpeedGovernor
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import com.nexoracloud.app.util.WakeLockManager
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private const val SLIDER_UNLIMITED_KBPS = 25000

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvancedTransferSettingsScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenTransfers: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val listState = rememberLazyListState()
    val telemetry by TransferSpeedGovernor.telemetry.collectAsState()
    val wakeStatus by WakeLockManager.status.collectAsState()

    var cfg by remember { mutableStateOf(AdvancedTransferConfig.fromSettings(settings)) }
    var expandSpeed by rememberSaveable { mutableStateOf(true) }
    var expandCond by rememberSaveable { mutableStateOf(true) }
    var expandSecurity by rememberSaveable { mutableStateOf(true) }
    var pickingStartTime by remember { mutableStateOf(false) }
    var pickingEndTime by remember { mutableStateOf(false) }

    fun reloadAndSync() {
        cfg = AdvancedTransferConfig.fromSettings(settings)
        WakeLockManager.syncGlobal(ctx, settings)
        TransferSpeedGovernor.refreshTelemetry(ctx)
        Graph.transfers.onConditionsChanged()
    }

    LaunchedEffect(Unit) {
        while (true) {
            TransferSpeedGovernor.refreshTelemetry(ctx)
            delay(2500L)
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PinnedScreenHeader(
            title = "Transfer & Performa Lanjutan",
            onBack = onBack,
            scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6,
            actions = {
                if (onOpenTransfers != null) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenTransfers)
                            .testTag("adv_transfer_open_queue_btn"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.SwapVert, "Buka Data Transfer", tint = t.accent)
                    }
                }
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.14f))
                        .clickable {
                            settings.resetAdvancedTransferSettings()
                            reloadAndSync()
                            ToastEngine.show(
                                title = "Pengaturan Transfer Direset",
                                message = "Kembali ke kecepatan Maksimal, Keep-Alive aktif & Verifikasi SHA-256 aktif.",
                                kind = ToastKind.INFO,
                                ctx = ctx,
                            )
                        }
                        .padding(horizontal = 14.dp)
                        .testTag("adv_transfer_reset_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.RestartAlt, "Reset pengaturan transfer", tint = t.accent, modifier = Modifier.size(18.dp))
                        Text("Reset", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            },
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).clipToBounds(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = padding.calculateBottomPadding() + 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Telemetry Langsung Real-Time
            item {
                val thermalColor = when {
                    telemetry.thermalThrottling -> Color(0xFFF59E0B)
                    telemetry.batteryTempC >= cfg.thermalThresholdC - 1 -> Color(0xFFFB923C)
                    else -> Color(0xFF10B981)
                }
                GlassSurface(
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, thermalColor.copy(alpha = 0.30f), RoundedCornerShape(22.dp))
                        .testTag("adv_transfer_telemetry_card"),
                    shape = RoundedCornerShape(22.dp),
                    strong = true,
                ) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Thermostat, null, tint = thermalColor, modifier = Modifier.size(20.dp))
                            Text(
                                String.format(Locale.US, "Suhu Baterai %.1f°C", telemetry.batteryTempC),
                                color = t.palette.text,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(thermalColor.copy(alpha = 0.16f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    if (telemetry.thermalThrottling) "Cooling -${100 - cfg.thermalDropPct}%" else "Suhu Aman",
                                    color = thermalColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusChipPill("↑ ${TransferSpeedGovernor.formatKbps(telemetry.effectiveUploadKbps)}", t.accent)
                            StatusChipPill("↓ ${TransferSpeedGovernor.formatKbps(telemetry.effectiveDownloadKbps)}", Color(0xFF3B82F6))
                            StatusChipPill(
                                if (telemetry.wifiConnected) "Wi-Fi Terhubung" else "Jaringan Seluler",
                                if (telemetry.wifiConnected) Color(0xFF10B981) else Color(0xFFF59E0B),
                            )
                            StatusChipPill(
                                if (telemetry.isCharging) "Sedang Dicas" else "Mode Baterai",
                                if (telemetry.isCharging) Color(0xFF10B981) else t.palette.muted,
                            )
                            StatusChipPill(
                                when {
                                    wakeStatus.wifiLockHeld -> "WakeLock + WifiLock"
                                    wakeStatus.held -> "WakeLock Aktif"
                                    cfg.keepAliveEnabled -> "Keep-Alive Siaga"
                                    else -> "Keep-Alive Nonaktif"
                                },
                                if (cfg.keepAliveEnabled) t.accent else t.palette.muted,
                            )
                        }
                    }
                }
            }

            // 1. KONTROL KECEPATAN & PERFORMA
            item {
                CollapsibleTransferCard(
                    title = "Kontrol Kecepatan & Performa",
                    subtitle = "Pembatas bandwidth, Smart Cooling suhu, dan stabilisasi layar mati",
                    icon = Icons.Rounded.Speed,
                    expanded = expandSpeed,
                    tag = "adv_card_speed",
                    onToggle = { expandSpeed = !expandSpeed },
                ) {
                    AdvSwitchRow(
                        title = "Pembatas Kecepatan (Bandwidth Limit)",
                        subtitle = "Atur batas unggah & unduh (500 KB/s – Unlimited) agar modem & CPU tetap dingin",
                        checked = cfg.bwLimitEnabled,
                        tag = "adv_switch_bw_limit",
                    ) { on ->
                        settings.put(SettingsStore.KEY_TRANSFER_BW_ENABLED, on)
                        reloadAndSync()
                    }
                    AnimatedVisibility(visible = cfg.bwLimitEnabled) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(t.accent.copy(alpha = 0.07f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Preset Cepat", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    Triple(SettingsStore.BW_PRESET_HEMAT, "Hemat (1–1.5 MB/s)", 1024 to 1536),
                                    Triple(SettingsStore.BW_PRESET_SEDANG, "Sedang (4–6 MB/s)", 4096 to 6144),
                                    Triple(SettingsStore.BW_PRESET_MAX, "Maksimal (Unlimited)", 0 to 0),
                                ).forEach { (id, label, pair) ->
                                    val selected = cfg.bwPreset == id
                                    ChoicePill(label, selected, "adv_bw_preset_$id") {
                                        settings.put(SettingsStore.KEY_TRANSFER_BW_PRESET, id)
                                        settings.put(SettingsStore.KEY_TRANSFER_BW_UPLOAD_KBPS, pair.first)
                                        settings.put(SettingsStore.KEY_TRANSFER_BW_DOWNLOAD_KBPS, pair.second)
                                        reloadAndSync()
                                    }
                                }
                            }

                            AdvSwitchRow(
                                title = "Gabungkan Slider Upload & Download",
                                subtitle = "Samakan batas kecepatan unggah dan unduh sekaligus",
                                checked = cfg.syncBothSpeed,
                                tag = "adv_switch_bw_sync",
                            ) { sync ->
                                settings.put(SettingsStore.KEY_TRANSFER_BW_SYNC_BOTH, sync)
                                if (sync) {
                                    settings.put(SettingsStore.KEY_TRANSFER_BW_DOWNLOAD_KBPS, cfg.uploadKbps)
                                }
                                reloadAndSync()
                            }

                            BandwidthSliderBlock(
                                label = if (cfg.syncBothSpeed) "Batas Kecepatan Gabungan (↑↓)" else "Batas Kecepatan Upload (↑)",
                                kbps = cfg.uploadKbps,
                                tag = "adv_slider_upload_kbps",
                            ) { newKbps ->
                                settings.put(SettingsStore.KEY_TRANSFER_BW_PRESET, SettingsStore.BW_PRESET_CUSTOM)
                                settings.put(SettingsStore.KEY_TRANSFER_BW_UPLOAD_KBPS, newKbps)
                                if (cfg.syncBothSpeed) {
                                    settings.put(SettingsStore.KEY_TRANSFER_BW_DOWNLOAD_KBPS, newKbps)
                                }
                                reloadAndSync()
                            }

                            if (!cfg.syncBothSpeed) {
                                BandwidthSliderBlock(
                                    label = "Batas Kecepatan Download (↓)",
                                    kbps = cfg.downloadKbps,
                                    tag = "adv_slider_download_kbps",
                                ) { newKbps ->
                                    settings.put(SettingsStore.KEY_TRANSFER_BW_PRESET, SettingsStore.BW_PRESET_CUSTOM)
                                    settings.put(SettingsStore.KEY_TRANSFER_BW_DOWNLOAD_KBPS, newKbps)
                                    reloadAndSync()
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))

                    AdvSwitchRow(
                        title = "Auto-Throttle Suhu (Smart Cooling)",
                        subtitle = "Turunkan kecepatan otomatis saat suhu baterai melewati ambang batas",
                        checked = cfg.thermalEnabled,
                        tag = "adv_switch_thermal",
                    ) { on ->
                        settings.put(SettingsStore.KEY_TRANSFER_THERMAL_ENABLED, on)
                        reloadAndSync()
                    }
                    AnimatedVisibility(visible = cfg.thermalEnabled) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFFF59E0B).copy(alpha = 0.08f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Batas Suhu Baterai", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                Text(
                                    "${cfg.thermalThresholdC}°C",
                                    color = Color(0xFFF59E0B),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Slider(
                                value = cfg.thermalThresholdC.toFloat(),
                                onValueChange = {
                                    settings.put(SettingsStore.KEY_TRANSFER_THERMAL_TEMP_C, it.roundToInt().coerceIn(38, 45))
                                    reloadAndSync()
                                },
                                valueRange = 38f..45f,
                                steps = 6,
                                modifier = Modifier.testTag("adv_slider_thermal_temp"),
                            )
                            Text("Target Kecepatan Saat Throttle", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(25 to "Turun ke 25%", 50 to "Turun ke 50%", 75 to "Turun ke 75%").forEach { (pct, label) ->
                                    ChoicePill(label, cfg.thermalDropPct == pct, "adv_thermal_pct_$pct") {
                                        settings.put(SettingsStore.KEY_TRANSFER_THERMAL_DROP_PCT, pct)
                                        reloadAndSync()
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))

                    AdvSwitchRow(
                        title = "Stabil Saat Layar Mati (Background Keep-Alive)",
                        subtitle = "Foreground Service + WakeLock agar transfer tidak terputus saat layar terkunci (matikan untuk hemat baterai ekstrem)",
                        checked = cfg.keepAliveEnabled,
                        tag = "adv_switch_keep_alive",
                    ) { on ->
                        settings.setFeatureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL, on)
                        reloadAndSync()
                    }
                    AnimatedVisibility(visible = cfg.keepAliveEnabled) {
                        AdvSwitchRow(
                            title = "WifiLock Performa Tinggi",
                            subtitle = "Jaga radio Wi-Fi tetap aktif penuh saat layar mati",
                            checked = cfg.wifiLockEnabled,
                            tag = "adv_switch_wifi_lock",
                        ) { on ->
                            settings.put(SettingsStore.KEY_TRANSFER_WIFI_LOCK, on)
                            reloadAndSync()
                        }
                    }
                }
            }

            // 2. KONDISI & OTOMATISASI
            item {
                CollapsibleTransferCard(
                    title = "Kondisi & Otomatisasi Antrean",
                    subtitle = "Auto-Retry, batasan Wi-Fi/Dicas, serta jadwal jam transfer",
                    icon = Icons.Rounded.Schedule,
                    expanded = expandCond,
                    tag = "adv_card_conditions",
                    onToggle = { expandCond = !expandCond },
                ) {
                    AdvSwitchRow(
                        title = "Auto-Retry & Resume Otomatis",
                        subtitle = "Ulangi otomatis & lanjutkan dari offset terakhir bila jaringan pulih",
                        checked = cfg.autoRetryEnabled,
                        tag = "adv_switch_auto_retry",
                    ) { on ->
                        settings.put(SettingsStore.KEY_TRANSFER_AUTO_RETRY_ENABLED, on)
                        settings.setFeatureEnabled(FeatureSwitches.HTTP_AUTO_RETRY, on)
                        reloadAndSync()
                    }
                    AnimatedVisibility(visible = cfg.autoRetryEnabled) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(t.accent.copy(alpha = 0.07f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Jumlah Percobaan Ulang", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(3 to "3x", 5 to "5x", -1 to "Tanpa Batas").forEach { (v, label) ->
                                    ChoicePill(label, cfg.retryMaxCount == v, "adv_retry_max_${if (v < 0) "inf" else v}") {
                                        settings.put(SettingsStore.KEY_TRANSFER_RETRY_MAX, v)
                                        reloadAndSync()
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Jeda Antar Percobaan", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                Text(
                                    "${cfg.retryDelaySec} detik",
                                    color = t.accent,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Slider(
                                value = cfg.retryDelaySec.toFloat(),
                                onValueChange = {
                                    settings.put(SettingsStore.KEY_TRANSFER_RETRY_DELAY_SEC, it.roundToInt().coerceIn(3, 60))
                                    reloadAndSync()
                                },
                                valueRange = 3f..60f,
                                modifier = Modifier.testTag("adv_slider_retry_delay"),
                            )
                        }
                    }

                    HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))

                    AdvSwitchRow(
                        title = "Hanya Wi-Fi",
                        subtitle = "Tahan transfer otomatis saat memakai data seluler (bisa dipaksa per item di antrean)",
                        checked = cfg.wifiOnly,
                        tag = "adv_switch_wifi_only",
                    ) { on ->
                        settings.put(SettingsStore.KEY_TRANSFER_WIFI_ONLY, on)
                        reloadAndSync()
                    }
                    AdvSwitchRow(
                        title = "Hanya Saat Dicas",
                        subtitle = "Tunggu perangkat tersambung ke pengisi daya sebelum mulai transfer",
                        checked = cfg.chargingOnly,
                        tag = "adv_switch_charging_only",
                    ) { on ->
                        settings.put(SettingsStore.KEY_TRANSFER_CHARGING_ONLY, on)
                        reloadAndSync()
                    }

                    HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))

                    AdvSwitchRow(
                        title = "Penjadwalan Transfer (Scheduler)",
                        subtitle = "Jalankan transfer otomatis hanya pada rentang jam yang ditentukan",
                        checked = cfg.schedulerEnabled,
                        tag = "adv_switch_scheduler",
                    ) { on ->
                        settings.put(SettingsStore.KEY_TRANSFER_SCHEDULER_ENABLED, on)
                        reloadAndSync()
                    }
                    AnimatedVisibility(visible = cfg.schedulerEnabled) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(t.accent.copy(alpha = 0.07f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TimePickerPill(
                                    label = "Jam Mulai",
                                    timeText = TransferSpeedGovernor.formatMinutes(cfg.schedulerStartMin),
                                    tag = "adv_sched_start_btn",
                                    modifier = Modifier.weight(1f),
                                ) { pickingStartTime = true }
                                TimePickerPill(
                                    label = "Jam Berhenti",
                                    timeText = TransferSpeedGovernor.formatMinutes(cfg.schedulerEndMin),
                                    tag = "adv_sched_end_btn",
                                    modifier = Modifier.weight(1f),
                                ) { pickingEndTime = true }
                            }
                            Text("Cakupan Jadwal", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ChoicePill("Semua Transfer", !cfg.schedulerLargeOnly, "adv_sched_scope_all") {
                                    settings.put(SettingsStore.KEY_TRANSFER_SCHED_LARGE_ONLY, false)
                                    reloadAndSync()
                                }
                                ChoicePill("File Besar ≥ 20 MB", cfg.schedulerLargeOnly, "adv_sched_scope_large") {
                                    settings.put(SettingsStore.KEY_TRANSFER_SCHED_LARGE_ONLY, true)
                                    reloadAndSync()
                                }
                            }
                        }
                    }
                }
            }

            // 3. INTEGRITAS BERKAS & AKSI KLIK RIWAYAT
            item {
                CollapsibleTransferCard(
                    title = "Keamanan File & Riwayat Unified",
                    subtitle = "Verifikasi checksum SHA-256 dan aksi klik item pada Data Transfer",
                    icon = Icons.Rounded.Security,
                    expanded = expandSecurity,
                    tag = "adv_card_security",
                    onToggle = { expandSecurity = !expandSecurity },
                ) {
                    AdvSwitchRow(
                        title = "Verifikasi Integritas (SHA-256 Checksum)",
                        subtitle = "Hitung & verifikasi hash SHA-256 file lokal/unduhan setelah transfer selesai",
                        checked = cfg.checksumEnabled,
                        tag = "adv_switch_checksum",
                    ) { on ->
                        settings.put(SettingsStore.KEY_TRANSFER_CHECKSUM_ENABLED, on)
                        reloadAndSync()
                    }
                    AnimatedVisibility(visible = cfg.checksumEnabled) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 4.dp),
                        ) {
                            ChoicePill(
                                "Semua File",
                                cfg.checksumScope == SettingsStore.CHECKSUM_SCOPE_ALL,
                                "adv_checksum_scope_all",
                            ) {
                                settings.put(SettingsStore.KEY_TRANSFER_CHECKSUM_SCOPE, SettingsStore.CHECKSUM_SCOPE_ALL)
                                reloadAndSync()
                            }
                            ChoicePill(
                                "Hanya File Besar (≥ 10 MB)",
                                cfg.checksumScope == SettingsStore.CHECKSUM_SCOPE_LARGE,
                                "adv_checksum_scope_large",
                            ) {
                                settings.put(SettingsStore.KEY_TRANSFER_CHECKSUM_SCOPE, SettingsStore.CHECKSUM_SCOPE_LARGE)
                                reloadAndSync()
                            }
                        }
                    }

                    HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.TouchApp, null, tint = t.accent, modifier = Modifier.size(18.dp))
                        Text(
                            "Aksi Klik Item Riwayat Data Transfer",
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            Triple(
                                SettingsStore.HISTORY_CLICK_OPEN,
                                "Langsung buka file",
                                "Buka file lokal via penampil bawaan/eksternal atau buka folder cloud tujuan",
                            ),
                            Triple(
                                SettingsStore.HISTORY_CLICK_FOLDER,
                                "Tunjukkan lokasi foldernya",
                                "Arahkan langsung ke folder penyimpanan lokal atau cloud tempat file disimpan",
                            ),
                            Triple(
                                SettingsStore.HISTORY_CLICK_DETAIL,
                                "Tampilkan pop-up detail info file terlebih dahulu",
                                "Lihat SHA-256 checksum, path lengkap, waktu & tombol aksi sebelum membuka",
                            ),
                        ).forEach { (id, title, hint) ->
                            val selected = cfg.historyClickAction == id
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) t.accent.copy(alpha = 0.12f) else Color.Transparent)
                                    .clickable {
                                        settings.put(SettingsStore.KEY_TRANSFER_HISTORY_CLICK_ACTION, id)
                                        reloadAndSync()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("adv_history_click_$id"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        settings.put(SettingsStore.KEY_TRANSFER_HISTORY_CLICK_ACTION, id)
                                        reloadAndSync()
                                    },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(title, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(hint, color = t.palette.muted, fontSize = 11.sp, lineHeight = 14.5.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (onOpenTransfers != null) {
                item {
                    PrimaryButton(
                        text = "Buka Tab Data Transfer & Riwayat",
                        icon = Icons.Rounded.SwapVert,
                        onClick = onOpenTransfers,
                        modifier = Modifier.fillMaxWidth().testTag("adv_open_transfers_footer"),
                    )
                }
            }
        }
    }

    if (pickingStartTime) {
        ScheduleTimePickerDialog(
            title = "Jam Mulai Transfer",
            initialMinutes = cfg.schedulerStartMin,
            onDismiss = { pickingStartTime = false },
            onConfirm = { newMin ->
                settings.put(SettingsStore.KEY_TRANSFER_SCHED_START_MIN, newMin)
                pickingStartTime = false
                reloadAndSync()
            },
        )
    }
    if (pickingEndTime) {
        ScheduleTimePickerDialog(
            title = "Jam Berhenti Transfer",
            initialMinutes = cfg.schedulerEndMin,
            onDismiss = { pickingEndTime = false },
            onConfirm = { newMin ->
                settings.put(SettingsStore.KEY_TRANSFER_SCHED_END_MIN, newMin)
                pickingEndTime = false
                reloadAndSync()
            },
        )
    }
}

@Composable
private fun CollapsibleTransferCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    expanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val t = Nx.tokens
    GlassSurface(
        Modifier.fillMaxWidth().testTag(tag),
        shape = RoundedCornerShape(22.dp),
        strong = expanded,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(t.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, tint = t.accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    Text(subtitle, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 14.5.sp)
                }
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Tutup $title" else "Buka $title",
                    tint = t.palette.muted,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = t.palette.muted.copy(alpha = 0.16f))
                    content()
                }
            }
        }
    }
}

@Composable
private fun AdvSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(subtitle, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun ChoicePill(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val t = Nx.tokens
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (selected) t.accent else t.palette.surface.copy(alpha = 0.80f))
            .border(1.dp, if (selected) t.accent else t.palette.muted.copy(alpha = 0.25f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) Color.White else t.palette.text,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun StatusChipPill(text: String, color: Color) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.13f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun BandwidthSliderBlock(
    label: String,
    kbps: Int,
    tag: String,
    onChangeKbps: (Int) -> Unit,
) {
    val t = Nx.tokens
    val sliderVal = if (kbps <= 0 || kbps >= SLIDER_UNLIMITED_KBPS) SLIDER_UNLIMITED_KBPS.toFloat() else kbps.toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            Text(
                TransferSpeedGovernor.formatKbps(kbps),
                color = t.accent,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 12.5.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Slider(
            value = sliderVal,
            onValueChange = { raw ->
                val stepped = ((raw / 500f).roundToInt() * 500).coerceIn(500, SLIDER_UNLIMITED_KBPS)
                onChangeKbps(if (stepped >= SLIDER_UNLIMITED_KBPS) 0 else stepped)
            },
            valueRange = 500f..SLIDER_UNLIMITED_KBPS.toFloat(),
            modifier = Modifier.testTag(tag),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("500 KB/s", color = t.palette.muted, fontSize = 10.sp)
            Text("Unlimited", color = t.palette.muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun TimePickerPill(
    label: String,
    timeText: String,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    Column(
        modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(t.palette.surface.copy(alpha = 0.85f))
            .border(1.dp, t.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, color = t.palette.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(timeText, color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun ScheduleTimePickerDialog(
    title: String,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val t = Nx.tokens
    var hour by remember { mutableIntStateOf((initialMinutes / 60).coerceIn(0, 23)) }
    var minute by remember { mutableIntStateOf((initialMinutes % 60).coerceIn(0, 59)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.ExtraBold) },
        text = {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TimeStepperColumn("Jam", hour, 24) { hour = it }
                Text(":", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp)
                TimeStepperColumn("Menit", minute, 60, step = 5) { minute = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(hour * 60 + minute) }) {
                Text("Simpan", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
    )
}

@Composable
private fun TimeStepperColumn(
    label: String,
    value: Int,
    modulo: Int,
    step: Int = 1,
    onChange: (Int) -> Unit,
) {
    val t = Nx.tokens
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = t.palette.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(t.accent.copy(alpha = 0.14f))
                .clickable { onChange((value + step) % modulo) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, "Tambah $label", tint = t.accent)
        }
        Text(
            String.format(Locale.US, "%02d", value),
            color = t.palette.text,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 24.sp,
            fontFamily = FontFamily.Monospace,
        )
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(t.accent.copy(alpha = 0.14f))
                .clickable { onChange((value - step + modulo) % modulo) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Remove, "Kurangi $label", tint = t.accent)
        }
    }
}
