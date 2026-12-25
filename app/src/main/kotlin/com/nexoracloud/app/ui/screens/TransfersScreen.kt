package com.nexoracloud.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.transfer.ArchiveGroupCandidate
import com.nexoracloud.app.transfer.ArchiveMergeExtractResult
import com.nexoracloud.app.transfer.SmartArchiveManager
import com.nexoracloud.app.transfer.Transfer
import com.nexoracloud.app.transfer.TransferStatus
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.TurboDownloadCard
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.BatteryOptimizationHelper
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TransferFilterTab(val label: String) {
    ACTIVE("⏳ Aktif/Dijeda"),
    DONE("✓ Berhasil"),
    FAILED("⚠ Gagal"),
}

private val transferDateFmt = SimpleDateFormat("dd MMM HH:mm", Locale("id", "ID"))

private fun formatTransferTimestamp(ms: Long): String = runCatching {
    transferDateFmt.format(Date(ms))
}.getOrDefault("-")

@Composable
fun TransfersScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val list by Graph.transfers.transfers.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    var antiKill by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL)) }
    var notifControls by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.TRANSFER_NOTIF_CONTROLS)) }
    var showBatteryBanner by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED)) }
    val smoothAnim = settings.featureEnabled(FeatureSwitches.SMOOTH_GLASS_ANIMATIONS)
    var showSwitchPanel by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(TransferFilterTab.ACTIVE) }

    var batteryIgnored by remember { mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)) }
    val isMiui = remember { BatteryOptimizationHelper.isMiuiOrHyperOs(ctx) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                batteryIgnored = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val scope = rememberCoroutineScope()
    var archiveGroups by remember { mutableStateOf<List<ArchiveGroupCandidate>>(emptyList()) }
    var scanningArchives by remember { mutableStateOf(false) }
    var workingArchiveId by remember { mutableStateOf<String?>(null) }
    var archiveProgressText by remember { mutableStateOf("") }
    var archiveProgressVal by remember { mutableFloatStateOf(0f) }
    var lastArchiveResult by remember { mutableStateOf<ArchiveMergeExtractResult?>(null) }

    fun refreshArchives() {
        scope.launch {
            scanningArchives = true
            archiveGroups = runCatching { SmartArchiveManager.scanDownloadArchives(ctx) }.getOrDefault(emptyList())
            scanningArchives = false
        }
    }

    LaunchedEffect(list.count { it.status == TransferStatus.DONE }) {
        refreshArchives()
    }

    // Real-time 5-column stats
    val queuedCount = remember(list) { list.count { it.status == TransferStatus.QUEUED } }
    val runningCount = remember(list) { list.count { it.status == TransferStatus.RUNNING } }
    val pausedCount = remember(list) { list.count { it.status == TransferStatus.PAUSED } }
    val doneCount = remember(list) { list.count { it.status == TransferStatus.DONE } }
    val failedCount = remember(list) { list.count { it.status == TransferStatus.FAILED || it.status == TransferStatus.CANCELED } }

    val activeItems = remember(list) { list.filter { it.active }.asReversed() }
    val doneItems = remember(list) { list.filter { it.status == TransferStatus.DONE }.sortedByDescending { it.timestampMs } }
    val failedItems = remember(list) { list.filter { it.status == TransferStatus.FAILED || it.status == TransferStatus.CANCELED }.sortedByDescending { it.timestampMs } }
    val shownList = when (selectedTab) {
        TransferFilterTab.ACTIVE -> activeItems
        TransferFilterTab.DONE -> doneItems
        TransferFilterTab.FAILED -> failedItems
    }

    val hasFinished = doneCount > 0 || failedCount > 0
    val listState = rememberLazyListState()

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PinnedScreenHeader(
            "Transfer & Antrean",
            onBack,
            scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6,
            actions = {
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.14f))
                        .clickable { Graph.transfers.retryAllFailed() }
                        .padding(horizontal = 12.dp)
                        .testTag("transfers_retry_all_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("↻ Ulangi Semua", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                }
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable { showSwitchPanel = !showSwitchPanel }
                        .testTag("transfers_toggle_panel_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Tune, "Sakelar transfer", tint = if (showSwitchPanel) t.accent else t.palette.text)
                }
                if (hasFinished) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .pressable { Graph.transfers.clearFinished() }
                            .testTag("transfers_clear_finished"),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.DeleteSweep, "Bersihkan selesai", tint = t.palette.text) }
                }
            },
        )

        // Real-time 5-column stats bar (Menunggu, Berjalan, Dijeda, Selesai, Gagal)
        GlassSurface(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).testTag("transfers_5col_stats"),
            shape = RoundedCornerShape(20.dp),
            strong = true,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                TransferStatCell("Menunggu", queuedCount, t.palette.muted)
                TransferStatCell("Berjalan", runningCount, Color(0xFF3B82F6))
                TransferStatCell("Dijeda", pausedCount, Color(0xFFF59E0B))
                TransferStatCell("Selesai", doneCount, Color(0xFF10B981))
                TransferStatCell("Gagal", failedCount, Color(0xFFEF4444))
            }
        }

        // 3 Filter Tabs (Chip/Pill)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val tabCounts = mapOf(
                TransferFilterTab.ACTIVE to activeItems.size,
                TransferFilterTab.DONE to doneItems.size,
                TransferFilterTab.FAILED to failedItems.size,
            )
            TransferFilterTab.entries.forEach { tab ->
                val sel = selectedTab == tab
                val cnt = tabCounts[tab] ?: 0
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.78f))
                        .border(1.dp, if (sel) t.accent else t.palette.muted.copy(alpha = 0.22f), CircleShape)
                        .clickable { selectedTab = tab }
                        .padding(horizontal = 15.dp)
                        .testTag("transfers_tab_${tab.name.lowercase(Locale.ROOT)}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${tab.label} ($cnt)",
                        color = if (sel) Color.White else t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).clipToBounds(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = padding.calculateBottomPadding() + 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                AnimatedVisibility(visible = showSwitchPanel) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TurboDownloadCard(settings)
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Kontrol Sakelar Transfer", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                TransferSwitchRow(
                                    label = "Transfer Latar Belakang Anti-Kill",
                                    hint = "Foreground Service, WakeLock, antrean disk & pemulihan WorkManager saat swipe Recent Apps",
                                    checked = antiKill,
                                    tag = "switch_bg_antikill",
                                ) {
                                    antiKill = it
                                    settings.setFeatureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL, it)
                                }
                                TransferSwitchRow(
                                    label = "Notifikasi Progres & Jeda/Batal",
                                    hint = "Tampilkan kecepatan langsung serta tombol Jeda, Lanjutkan, dan Batal di notifikasi",
                                    checked = notifControls,
                                    tag = "switch_notif_controls",
                                ) {
                                    notifControls = it
                                    settings.setFeatureEnabled(FeatureSwitches.TRANSFER_NOTIF_CONTROLS, it)
                                }
                                TransferSwitchRow(
                                    label = "Banner Optimasi Baterai & MIUI",
                                    hint = "Tampilkan pengingat pengecualian baterai & Autostart MIUI/HyperOS",
                                    checked = showBatteryBanner,
                                    tag = "switch_battery_banner",
                                ) {
                                    showBatteryBanner = it
                                    settings.setFeatureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED, it)
                                }
                            }
                        }
                    }
                }
            }

            if (selectedTab == TransferFilterTab.ACTIVE) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ActionPill("⏸ Jeda Semua", Icons.Rounded.Pause, Color(0xFFF59E0B), "transfers_pause_all") {
                                Graph.transfers.pauseAll()
                            }
                            ActionPill("▶ Lanjutkan Semua", Icons.Rounded.PlayArrow, Color(0xFF10B981), "transfers_resume_all") {
                                Graph.transfers.resumeAll()
                            }
                            if (activeItems.isNotEmpty()) {
                                ActionPill("Batalkan Semua", Icons.Rounded.Cancel, Color(0xFFEF4444), "transfers_cancel_all") {
                                    Graph.transfers.cancelAll()
                                }
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(t.accent.copy(alpha = 0.10f))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Info, null, tint = t.accent, modifier = Modifier.size(16.dp).padding(top = 1.dp))
                            Text(
                                "Unggahan berkas besar (chunk) dan unduhan Telegram melanjutkan dari bagian yang sudah selesai; transfer lain diulang dari awal bagian berkasnya",
                                color = t.palette.muted,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }
                }
            }

            if (showBatteryBanner && selectedTab == TransferFilterTab.ACTIVE) {
                item {
                    val accentColor = if (batteryIgnored) Color(0xFF10B981) else Color(0xFFF59E0B)
                    GlassSurface(
                        Modifier
                            .fillMaxWidth()
                            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                            .testTag("transfers_battery_banner"),
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        if (batteryIgnored) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryAlert,
                                        contentDescription = null,
                                        tint = accentColor,
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (batteryIgnored) "Baterai Tidak Dibatasi (Anti-Kill Siap)"
                                        else "Izinkan Latar Belakang & Abaikan Optimasi Baterai",
                                        color = t.palette.text,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp,
                                    )
                                    Text(
                                        if (batteryIgnored) "Unggahan & unduhan tetap berjalan saat layar mati atau aplikasi disapu."
                                        else "Agar unggah/unduh besar tidak diputus sistem saat layar mati atau swipe Recent Apps.",
                                        color = t.palette.muted,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.5.sp,
                                    )
                                }
                            }
                            if (!batteryIgnored || isMiui) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!batteryIgnored) {
                                        PrimaryButton(
                                            text = "Abaikan Baterai",
                                            onClick = {
                                                if (!BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(ctx)) {
                                                    Toast.makeText(ctx, "Buka Setelan Aplikasi untuk menonaktifkan pembatasan baterai", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            modifier = Modifier.weight(1f).testTag("transfers_ignore_battery_btn"),
                                        )
                                    }
                                    if (isMiui || !batteryIgnored) {
                                        PrimaryButton(
                                            text = if (isMiui) "Autostart MIUI/HyperOS" else "Setelan Aplikasi",
                                            onClick = {
                                                if (!BatteryOptimizationHelper.openMiuiAutostartSettings(ctx)) {
                                                    Toast.makeText(ctx, "Tidak dapat membuka menu Autostart", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            tonal = true,
                                            modifier = Modifier.weight(1f).testTag("transfers_miui_autostart_btn"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (shownList.isEmpty()) {
                item {
                    val emptyMsg = when (selectedTab) {
                        TransferFilterTab.ACTIVE -> "Tidak ada transfer aktif atau dijeda saat ini."
                        TransferFilterTab.DONE -> "Belum ada riwayat transfer berhasil."
                        TransferFilterTab.FAILED -> "Tidak ada transfer gagal atau dibatalkan."
                    }
                    EmptyState(
                        if (selectedTab == TransferFilterTab.DONE) Icons.Rounded.CheckCircle else Icons.Rounded.Upload,
                        selectedTab.label,
                        emptyMsg,
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                    )
                }
            } else {
                itemsIndexed(shownList, key = { _, tr -> tr.id }) { i, tr ->
                    when (selectedTab) {
                        TransferFilterTab.ACTIVE -> TransferActiveRow(tr, i, smoothAnim)
                        TransferFilterTab.DONE -> TransferDoneRow(tr, i) { uri, mime ->
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW)
                                        .setDataAndType(Uri.parse(uri), mime.ifEmpty { "*/*" })
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                )
                            }.onFailure {
                                Toast.makeText(ctx, "Tidak ada aplikasi untuk membuka berkas ini", Toast.LENGTH_SHORT).show()
                            }
                        }
                        TransferFilterTab.FAILED -> TransferFailedRow(tr, i)
                    }
                }
            }

            // Smart Archive Manager (kept intact at bottom of active tab)
            if (selectedTab == TransferFilterTab.ACTIVE) {
                item {
                    GlassSurface(
                        Modifier.fillMaxWidth().testTag("transfers_smart_archive_card"),
                        shape = RoundedCornerShape(22.dp),
                        strong = true,
                    ) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.FolderZip, null, tint = t.accent)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Pengelola Arsip Pintar (Gabung & Ekstrak)",
                                        color = t.palette.text,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 14.5.sp,
                                    )
                                    Text(
                                        if (archiveGroups.isEmpty()) "Deteksi otomatis berkas split .001, .zip.001.mp4, .7z.001, dan .zip di Download/Nexora Cloud"
                                        else "${archiveGroups.size} paket arsip siap digabung/ekstrak otomatis",
                                        color = t.palette.muted,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.5.sp,
                                    )
                                }
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .pressable(enabled = !scanningArchives) { refreshArchives() }
                                        .testTag("smart_archive_rescan"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Refresh, "Pindai ulang arsip", tint = t.accent)
                                }
                            }

                            lastArchiveResult?.let { res ->
                                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                                    Row(
                                        Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(Icons.Rounded.Unarchive, null, tint = Color(0xFF10B981))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                if (res.isZipExtracted) "${res.archiveName} diekstrak (${res.extractedFileCount} berkas)"
                                                else "${res.archiveName} digabung",
                                                color = t.palette.text,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp,
                                            )
                                            Text(
                                                "Disimpan ke ${res.extractedFolderLabel}",
                                                color = t.palette.muted,
                                                fontSize = 11.sp,
                                            )
                                        }
                                        if (res.needsExternalApp) {
                                            PrimaryButton(
                                                text = "Buka .${res.ext}",
                                                onClick = {
                                                    runCatching {
                                                        ctx.startActivity(
                                                            Intent(Intent.ACTION_VIEW)
                                                                .setDataAndType(Uri.parse(res.mergedUri), mimeFromName(res.archiveName))
                                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                                        )
                                                    }.onFailure {
                                                        Toast.makeText(ctx, "Gunakan ZArchiver / File Manager untuk membuka .${res.ext}", Toast.LENGTH_LONG).show()
                                                    }
                                                },
                                                modifier = Modifier.testTag("smart_archive_open_ext"),
                                            )
                                        }
                                    }
                                }
                            }

                            archiveGroups.forEach { grp ->
                                val isBusy = workingArchiveId == grp.id
                                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    "${grp.baseName}.${grp.detectedExt}",
                                                    color = t.palette.text,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    if (grp.isSplit) "${grp.parts.size} bagian terpecah • Total ${humanSize(grp.totalBytes)}"
                                                    else "Arsip tunggal • ${humanSize(grp.totalBytes)}",
                                                    color = t.palette.muted,
                                                    fontSize = 11.5.sp,
                                                )
                                            }
                                            PrimaryButton(
                                                text = when {
                                                    isBusy -> "Memproses…"
                                                    grp.isSplit && grp.detectedExt == "zip" -> "Gabung & Ekstrak"
                                                    grp.isSplit -> "Gabung .${grp.detectedExt}"
                                                    else -> "Ekstrak"
                                                },
                                                enabled = workingArchiveId == null,
                                                loading = isBusy,
                                                onClick = {
                                                    workingArchiveId = grp.id
                                                    archiveProgressVal = 0f
                                                    archiveProgressText = "Memulai…"
                                                    scope.launch {
                                                        runCatching {
                                                            SmartArchiveManager.mergeAndExtract(ctx, grp) { msg, frac ->
                                                                archiveProgressText = msg
                                                                archiveProgressVal = frac
                                                            }
                                                        }.onSuccess { res ->
                                                            lastArchiveResult = res
                                                            Graph.log.ok("Arsip ${res.archiveName} diproses ke ${res.extractedFolderLabel}")
                                                            Toast.makeText(
                                                                ctx,
                                                                if (res.isZipExtracted) "Berhasil diekstrak (${res.extractedFileCount} berkas)"
                                                                else "Berhasil digabung ke Downloads",
                                                                Toast.LENGTH_LONG,
                                                            ).show()
                                                            refreshArchives()
                                                        }.onFailure { e ->
                                                            Toast.makeText(ctx, e.message ?: "Gagal memproses arsip", Toast.LENGTH_LONG).show()
                                                        }
                                                        workingArchiveId = null
                                                    }
                                                },
                                                modifier = Modifier.testTag("smart_archive_action_${grp.baseName}"),
                                            )
                                        }
                                        if (isBusy) {
                                            LinearProgressIndicator(
                                                progress = { archiveProgressVal.coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth(),
                                                color = t.accent,
                                                trackColor = t.accent.copy(alpha = 0.16f),
                                            )
                                            Text(archiveProgressText, color = t.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferStatCell(label: String, count: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            count.toString(),
            color = color,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 19.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(label, color = Nx.tokens.palette.muted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TransferSwitchRow(label: String, hint: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val t = Nx.tokens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(hint, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.5.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.15f))
            .border(1.dp, color.copy(alpha = 0.35f), CircleShape)
            .pressable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, label, tint = color, modifier = Modifier.size(18.dp))
        Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun TransferActiveRow(tr: Transfer, index: Int, smoothAnim: Boolean) {
    val t = Nx.tokens
    val frac by animateFloatAsState(
        targetValue = tr.fraction,
        animationSpec = if (smoothAnim) spring() else androidx.compose.animation.core.snap(),
        label = "frac",
    )
    val speedLabel = if (tr.speedBps > 0L) " • ${humanSize(tr.speedBps)}/s" else ""
    val etaLabel = if (tr.status == TransferStatus.RUNNING && tr.speedBps > 0L && tr.total > tr.done) {
        val sec = ((tr.total - tr.done) / tr.speedBps).coerceAtLeast(1L)
        if (sec >= 60L) " • ETA ${sec / 60}m ${sec % 60}d" else " • ETA ${sec}d"
    } else ""
    val statusText = when (tr.status) {
        TransferStatus.QUEUED -> "Menunggu antrean • ${humanSize(tr.total)}"
        TransferStatus.RUNNING -> "${humanSize(tr.done)} / ${humanSize(tr.total)} • ${(tr.fraction * 100).toInt()}%$speedLabel$etaLabel"
        TransferStatus.PAUSED -> buildString {
            append("Dijeda • ${humanSize(tr.done)} / ${humanSize(tr.total)}")
            if (tr.isChunkResumable && tr.chunkOffset > 0L) append(" (Offset ${humanSize(tr.chunkOffset)} tersimpan)")
        }
        else -> ""
    }
    val barColor = when (tr.status) {
        TransferStatus.PAUSED -> Color(0xFFF59E0B)
        TransferStatus.RUNNING -> Color(0xFF3B82F6)
        else -> t.accent
    }
    GlassSurface(Modifier.fillMaxWidth().staggerIn(index), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(barColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(if (tr.upload) Icons.Rounded.Upload else Icons.Rounded.Download, null, tint = barColor) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr.name, color = t.palette.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tr.transferKindLabel.isNotBlank() || tr.folderModeLabel.isNotBlank()) {
                        Text(
                            listOf(tr.transferKindLabel, tr.folderModeLabel, tr.conflictPolicyLabel)
                                .filter { it.isNotBlank() }
                                .joinToString(" • "),
                            color = t.accent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        statusText,
                        color = if (tr.status == TransferStatus.PAUSED) Color(0xFFF59E0B) else t.palette.muted,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                when (tr.status) {
                    TransferStatus.RUNNING, TransferStatus.QUEUED -> {
                        IconAction(Icons.Rounded.Pause, "Jeda", Color(0xFFF59E0B), "transfer_pause_${tr.id}") { Graph.transfers.pause(tr.id) }
                        IconAction(Icons.Rounded.Cancel, "Batal", Color(0xFFEF4444), "transfer_cancel_${tr.id}") { Graph.transfers.cancel(tr.id) }
                    }
                    TransferStatus.PAUSED -> {
                        IconAction(Icons.Rounded.PlayArrow, "Lanjutkan", Color(0xFF10B981), "transfer_resume_${tr.id}") { Graph.transfers.resume(tr.id) }
                        IconAction(Icons.Rounded.Cancel, "Batal", Color(0xFFEF4444), "transfer_cancel_${tr.id}") { Graph.transfers.cancel(tr.id) }
                    }
                    else -> Unit
                }
            }
            if ((tr.status == TransferStatus.RUNNING || tr.status == TransferStatus.PAUSED) && tr.total > 0) {
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape), color = barColor, trackColor = barColor.copy(alpha = 0.16f))
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape), color = barColor, trackColor = barColor.copy(alpha = 0.16f))
            }
            if (tr.segmentFracs.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    tr.segmentFracs.forEach { sf ->
                        Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(barColor.copy(alpha = 0.16f))) {
                            Box(Modifier.fillMaxWidth(sf.coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(barColor))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferDoneRow(tr: Transfer, index: Int, onOpen: (String, String) -> Unit) {
    val t = Nx.tokens
    val green = Color(0xFF10B981)
    val savedName = tr.savedDisplayName.ifBlank { tr.name }
    GlassSurface(Modifier.fillMaxWidth().staggerIn(index), shape = RoundedCornerShape(20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(green.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.CheckCircle, "Berhasil", tint = green, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr.name, color = t.palette.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${tr.transferKindLabel.ifBlank { if (tr.upload) "Unggah" else "Unduh" }} • ${formatTransferTimestamp(tr.timestampMs)} • ${humanSize(tr.total)}",
                    color = t.palette.muted,
                    fontSize = 11.sp,
                )
                Text(
                    "Tersimpan sebagai $savedName",
                    color = green,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!tr.upload && tr.savedUri != null) {
                IconAction(Icons.AutoMirrored.Rounded.OpenInNew, "Buka berkas", t.accent, "transfer_open_${tr.id}") {
                    onOpen(tr.savedUri, tr.mime)
                }
            }
        }
    }
}

@Composable
private fun TransferFailedRow(tr: Transfer, index: Int) {
    val t = Nx.tokens
    val isCanceled = tr.status == TransferStatus.CANCELED || tr.canceledByUser
    val accent = if (isCanceled) Color(0xFFF59E0B) else Color(0xFFEF4444)
    val icon = if (isCanceled) Icons.Rounded.Block else Icons.Rounded.Close
    val explanation = if (isCanceled) "⊘ Dibatalkan pengguna" else "✕ Gagal sistem"

    GlassSurface(
        Modifier
            .fillMaxWidth()
            .staggerIn(index)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, explanation, tint = accent, modifier = Modifier.size(21.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr.name, color = t.palette.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "$explanation • ${formatTransferTimestamp(tr.timestampMs)}",
                        color = accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (!tr.error.isNullOrBlank()) {
                Text(
                    tr.error,
                    color = Color(0xFFDC2626),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.10f))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (tr.triggerSaved) {
                    Box(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(t.accent.copy(alpha = 0.16f))
                            .clickable { Graph.transfers.retry(tr.id) }
                            .padding(horizontal = 14.dp)
                            .testTag("transfer_retry_${tr.id}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.Replay, "Coba lagi", tint = t.accent, modifier = Modifier.size(16.dp))
                            Text("↻ Coba Lagi", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                } else {
                    Text(
                        "tidak dapat diulang (data pemicu tidak tersimpan)",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    tint: Color = Nx.tokens.accent,
    tag: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).pressable(onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = tint)
    }
}
