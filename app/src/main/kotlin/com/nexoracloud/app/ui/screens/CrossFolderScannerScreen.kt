package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.nexoracloud.app.data.engines.AlignAction
import com.nexoracloud.app.data.engines.AlignActionType
import com.nexoracloud.app.data.engines.CrossFolderScanner
import com.nexoracloud.app.data.engines.EngineStore
import com.nexoracloud.app.data.engines.LocationMismatch
import com.nexoracloud.app.data.engines.buildActiveAdapters
import com.nexoracloud.app.data.engines.isEngineAbort
import com.nexoracloud.app.data.engines.shortMsg
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.EngineEntryThumb
import com.nexoracloud.app.ui.components.EngineQueueBanner
import com.nexoracloud.app.ui.components.EngineSkeletonList
import com.nexoracloud.app.ui.components.GlassSurface
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CrossFolderScannerScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenRules: () -> Unit = {},
) {
    BackHandler { onBack() }
    val ctx = LocalContext.current
    val t = Nx.tokens
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { EngineStore.ensureInit(ctx) }
    val rules by EngineStore.rules.collectAsState()
    val ignored by EngineStore.ignoredMismatches.collectAsState()
    val queue by EngineStore.queue.collectAsState()

    var scanning by remember { mutableStateOf(false) }
    var scannedOnce by remember { mutableStateOf(false) }
    var mismatches by remember { mutableStateOf<List<LocationMismatch>>(emptyList()) }
    var errorMsg by remember { mutableStateOf("") }

    fun startScan() {
        if (rules.none { it.enabled }) {
            Toast.makeText(ctx, "Tambahkan/aktifkan aturan backup folder dulu.", Toast.LENGTH_SHORT).show()
            return
        }
        val ctl = EngineStore.beginQueueTask("Cross-Folder Location Scanner")
        scanning = true
        errorMsg = ""
        mismatches = emptyList()
        EngineStore.engineScope.launch {
            try {
                val adapters = buildActiveAdapters(ctx, settings)
                val res = CrossFolderScanner.scanLocations(adapters, rules, ctl) { done, total ->
                    EngineStore.updateQueue(done, total, "Membandingkan path $done/$total")
                }
                withContext(Dispatchers.Main) {
                    mismatches = res.mismatches
                    scannedOnce = true
                    scanning = false
                    if (res.failures.isNotEmpty()) {
                        errorMsg = "${res.failures.size} item gagal dipindai: ${res.failures.first().error}"
                    }
                }
                EngineStore.finishQueue("Selesai: ${res.mismatches.size} lokasi berbeda ditemukan")
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { scanning = false }
                if (e.isEngineAbort()) {
                    EngineStore.finishQueue("Pemindaian dibatalkan")
                } else {
                    withContext(Dispatchers.Main) { errorMsg = e.shortMsg() }
                    EngineStore.finishQueue("", e.shortMsg())
                }
            }
        }
    }

    fun applyAction(item: LocationMismatch, action: AlignAction) {
        val ctl = EngineStore.beginQueueTask("Menyelaraskan Folder", 1)
        EngineStore.engineScope.launch {
            try {
                val adapters = buildActiveAdapters(ctx, settings)
                val res = CrossFolderScanner.applyAlignments(adapters, listOf(action), ctl)
                withContext(Dispatchers.Main) {
                    if (res.applied.isNotEmpty()) {
                        mismatches = mismatches.filterNot { it.stableId == item.stableId }
                        Toast.makeText(ctx, "Berhasil diselaraskan", Toast.LENGTH_SHORT).show()
                    } else if (res.failures.isNotEmpty()) {
                        Toast.makeText(ctx, "Gagal: ${res.failures.first().error}", Toast.LENGTH_LONG).show()
                    }
                }
                EngineStore.finishQueue(
                    if (res.applied.isNotEmpty()) "1 file berhasil diselaraskan" else "Penyelarasan gagal",
                )
            } catch (e: Throwable) {
                EngineStore.finishQueue("", e.shortMsg())
            }
        }
    }

    val visibleItems = remember(mismatches, ignored) {
        mismatches.filterNot { it.stableId in ignored }
    }

    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PinnedScreenHeader(
            title = "Deteksi Beda Folder",
            onBack = onBack,
            scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6,
        )
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = padding.calculateBottomPadding() + 90.dp),
        ) {
            item {
                EngineQueueBanner(
                    state = queue,
                    onPause = { EngineStore.pauseActive() },
                    onResume = { EngineStore.resumeActive() },
                    onCancel = { EngineStore.abortActive() },
                )
            }

            item {
                GlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Cross-Folder Location Scanner",
                            color = t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                        Text(
                            "Mendeteksi file identik (SHA-256 sama) yang berada di folder berbeda antara lokal dan cloud sesuai aturan backup Anda.",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = if (scanning) "Memindai…" else "Pindai Sekarang",
                                icon = Icons.Rounded.Radar,
                                enabled = !queue.running,
                                onClick = { startScan() },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("cross_folder_scan_button"),
                            )
                            PrimaryButton(
                                text = "Aturan Folder",
                                icon = Icons.Rounded.SwapHoriz,
                                tonal = true,
                                onClick = onOpenRules,
                                modifier = Modifier.weight(0.85f),
                            )
                        }
                        if (ignored.isNotEmpty()) {
                            TextButton(
                                onClick = { EngineStore.clearIgnoredMismatches(ctx) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Tampilkan ulang ${ignored.size} yang dibiarkan", color = t.accent, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            if (errorMsg.isNotBlank()) {
                item {
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            errorMsg,
                            color = Color(0xFFEF5350),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            if (scanning) {
                item { EngineSkeletonList(count = 4) }
            } else if (visibleItems.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Rounded.CheckCircle,
                        title = if (scannedOnce) "Semua folder selaras" else "Belum dipindai",
                        message = if (scannedOnce) {
                            "Tidak ada file identik yang berbeda lokasi folder antara lokal dan cloud."
                        } else {
                            "Tekan \"Pindai Sekarang\" untuk memeriksa perbedaan lokasi folder berdasarkan aturan backup aktif."
                        },
                    )
                }
            } else {
                items(visibleItems, key = { it.stableId }) { item ->
                    val moveCloudAction = item.actions.firstOrNull { it.type == AlignActionType.MOVE_REMOTE }
                    val moveLocalAction = item.actions.firstOrNull { it.type == AlignActionType.MOVE_LOCAL }
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                EngineEntryThumb(entry = item.local, modifier = Modifier.size(52.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(Color(0xFFFFA000).copy(alpha = 0.16f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    ) {
                                        Text(
                                            "Lokasi Berbeda",
                                            color = Color(0xFFE65100),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        item.local.path.substringAfterLast('/'),
                                        color = t.palette.text,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${humanSize(item.local.size)} · SHA ${item.sha256.take(10)}…",
                                        color = t.palette.muted,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(t.palette.muted.copy(alpha = 0.06f))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text("Lokal (${item.local.provider.label}): ${item.local.path}", color = t.palette.text, fontSize = 11.sp)
                                Text("Cloud (${item.remote.provider.label}): ${item.remote.path}", color = Color(0xFFE65100), fontSize = 11.sp)
                                Text("Seharusnya: ${item.expectedRemotePath}", color = Color(0xFF2E7D32), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (moveCloudAction != null) {
                                    PrimaryButton(
                                        text = "Selaraskan Folder di Cloud",
                                        icon = Icons.Rounded.DriveFileMove,
                                        enabled = !queue.running,
                                        onClick = { applyAction(item, moveCloudAction) },
                                        modifier = Modifier
                                            .weight(1.4f)
                                            .testTag("align_cloud_${item.stableId}"),
                                    )
                                }
                                TextButton(
                                    onClick = { EngineStore.ignoreMismatch(ctx, item.stableId) },
                                    modifier = Modifier
                                        .weight(0.7f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ignore_mismatch_${item.stableId}"),
                                ) {
                                    Text("Biarkan", color = t.palette.muted, fontWeight = FontWeight.Medium)
                                }
                            }
                            if (moveLocalAction != null) {
                                TextButton(
                                    onClick = { applyAction(item, moveLocalAction) },
                                    enabled = !queue.running,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(moveLocalAction.label, color = t.accent, fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
