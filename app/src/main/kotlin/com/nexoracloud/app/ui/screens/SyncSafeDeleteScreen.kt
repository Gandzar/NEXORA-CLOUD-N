package com.nexoracloud.app.ui.screens

import android.app.Activity
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.data.engines.EngineStore
import com.nexoracloud.app.data.engines.FileEntry
import com.nexoracloud.app.data.engines.LocalMediaStorageAdapter
import com.nexoracloud.app.data.engines.ProviderId
import com.nexoracloud.app.data.engines.RecordSource
import com.nexoracloud.app.data.engines.SafeCleanVerifier
import com.nexoracloud.app.data.engines.VerificationResult
import com.nexoracloud.app.data.engines.VerificationStatus
import com.nexoracloud.app.data.engines.buildActiveAdapters
import com.nexoracloud.app.data.engines.isEngineAbort
import com.nexoracloud.app.data.engines.shortMsg
import com.nexoracloud.app.data.sync.CrossCloudSyncEngine
import com.nexoracloud.app.data.sync.SafeDeleteTarget
import com.nexoracloud.app.data.sync.SyncCategory
import com.nexoracloud.app.data.sync.SyncedFileEntry
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.EngineEntryThumb
import com.nexoracloud.app.ui.components.EngineQueueBanner
import com.nexoracloud.app.ui.components.EngineSkeletonList
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.MediaThumb
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SafeCleanPreviewDialog
import com.nexoracloud.app.ui.components.SafeDeleteSheet
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SyncFilterTab(val label: String) {
    SAFE_IN_CLOUD("Sudah Aman di Cloud"),
    VERIFIED_CLEAN("Verifikasi Anti-Korup"),
    INTERNAL_DUPLICATE("Duplikat Internal"),
    UNBACKED_UP("Belum Ter-backup"),
    ALL("Semua"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SyncSafeDeleteScreen(
    settings: SettingsStore,
    localMedia: List<MediaItem>,
    onLocalDeleted: (Set<Long>) -> Unit,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenCrossFolder: () -> Unit = {},
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var filter by rememberSaveable { mutableStateOf(SyncFilterTab.SAFE_IN_CLOUD) }
    var scanning by remember { mutableStateOf(true) }
    var progressMsg by remember { mutableStateOf("Menyiapkan pemindaian lintas cloud…") }
    var entries by remember { mutableStateOf<List<SyncedFileEntry>>(emptyList()) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var scanNonce by remember { mutableIntStateOf(0) }
    var showSafeDeleteSheet by remember { mutableStateOf(false) }
    var executingDelete by remember { mutableStateOf(false) }
    var pendingLocalDeleteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val localDeleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            onLocalDeleted(pendingLocalDeleteIds)
            Toast.makeText(ctx, "${pendingLocalDeleteIds.size} berkas lokal dihapus aman", Toast.LENGTH_SHORT).show()
            selectedIds = emptySet()
            scanNonce++
        }
        pendingLocalDeleteIds = emptySet()
        executingDelete = false
    }

    // ---- Verified Safe Clean (SafeCleanVerifier anti-korup) ----
    val engineQueue by EngineStore.queue.collectAsState()
    var verifyingBatch by remember { mutableStateOf(false) }
    var verificationResults by remember { mutableStateOf<List<VerificationResult>>(emptyList()) }
    var selectedVerifiedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showVerifiedPreview by remember { mutableStateOf(false) }

    fun runAntiCorruptVerification() {
        EngineStore.ensureInit(ctx)
        val manifest = EngineStore.manifest.value
        val candidates = manifest.filter { it.source.provider.isLocal && !it.target.provider.isLocal }.map { rec ->
            SafeCleanVerifier.CleanCandidate(
                local = FileEntry(rec.source.provider, rec.source.path, rec.size, rec.savedAt, sha256 = rec.sha256),
                cloud = RecordSource(rec.target.provider, rec.target.path),
            )
        }
        if (candidates.isEmpty()) {
            Toast.makeText(
                ctx,
                "Belum ada manifest backup folder. Jalankan backup lewat menu Aturan Backup Folder dulu.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val ctl = EngineStore.beginQueueTask("Verifikasi Anti-Korup Cloud", candidates.size)
        verifyingBatch = true
        verificationResults = emptyList()
        selectedVerifiedKeys = emptySet()
        EngineStore.engineScope.launch {
            try {
                val adapters = buildActiveAdapters(ctx, settings)
                val results = SafeCleanVerifier.verifyBatch(
                    adapters = adapters,
                    items = candidates,
                    ctl = ctl,
                    concurrency = EngineStore.defaultConcurrency,
                    onProgress = { d, tot -> EngineStore.updateQueue(d, tot, "Membaca ulang cloud & cek magic bytes $d/$tot") },
                    onResult = { r ->
                        scope.launch(Dispatchers.Main) {
                            verificationResults = verificationResults + r
                        }
                    },
                )
                withContext(Dispatchers.Main) {
                    verificationResults = results
                    verifyingBatch = false
                }
                val okCount = results.count { it.status == VerificationStatus.VERIFIED && !it.locked }
                val badCount = results.count { it.locked }
                EngineStore.finishQueue("Verifikasi selesai: $okCount Aman Dihapus, $badCount Cloud Bermasalah (dikunci)")
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { verifyingBatch = false }
                if (e.isEngineAbort()) {
                    EngineStore.finishQueue("Verifikasi dibatalkan")
                } else {
                    EngineStore.finishQueue("", e.shortMsg())
                }
            }
        }
    }

    fun reuploadProblemItem(item: VerificationResult) {
        val ctl = EngineStore.beginQueueTask("Upload Ulang ${item.local.path.substringAfterLast('/')}", 1)
        EngineStore.engineScope.launch {
            try {
                val adapters = buildActiveAdapters(ctx, settings)
                val localAdapter = adapters[item.local.provider] ?: error("Adapter lokal belum siap")
                val cloudAdapter = adapters[item.cloud.provider] ?: error("Adapter ${item.cloud.provider.label} belum aktif")
                val localStat = localAdapter.stat(item.local.path, ctl) ?: error("File lokal tidak ditemukan")
                val written = cloudAdapter.write(item.cloud.path, localAdapter.openRead(item.local.path, null, ctl), localStat.size, ctl)
                val fresh = SafeCleanVerifier.verifyOne(
                    adapters,
                    SafeCleanVerifier.CleanCandidate(localStat, RecordSource(item.cloud.provider, written.path)),
                    ctl,
                )
                withContext(Dispatchers.Main) {
                    verificationResults = verificationResults.map {
                        if (it.local.path == item.local.path && it.cloud.path == item.cloud.path) fresh else it
                    }
                    Toast.makeText(
                        ctx,
                        if (fresh.status == VerificationStatus.VERIFIED) "Upload ulang sukses & terverifikasi Aman!" else "Masih bermasalah: ${fresh.detail}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                EngineStore.finishQueue("Upload ulang selesai")
            } catch (e: Throwable) {
                EngineStore.finishQueue("", e.shortMsg())
            }
        }
    }

    fun executeVerifiedDelete(targets: List<VerificationResult>) {
        val ctl = EngineStore.beginQueueTask("Hapus Lokal Terverifikasi", targets.size)
        EngineStore.engineScope.launch {
            try {
                val adapters = buildActiveAdapters(ctx, settings)
                val res = SafeCleanVerifier.deleteVerified(adapters, targets, ctl)
                val deletedSet = res.deleted.toSet()
                val localAdapter = adapters[ProviderId.LOCAL] as? LocalMediaStorageAdapter
                val needsPerm = localAdapter?.pendingPermissionUris?.toList().orEmpty()
                withContext(Dispatchers.Main) {
                    verificationResults = verificationResults.filterNot { it.local.path in deletedSet }
                    selectedVerifiedKeys = emptySet()
                    if (needsPerm.isNotEmpty() && Build.VERSION.SDK_INT >= 30) {
                        runCatching {
                            val sender = MediaStore.createDeleteRequest(ctx.contentResolver, needsPerm).intentSender
                            localDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                        }
                    } else {
                        Toast.makeText(
                            ctx,
                            "Dihapus: ${res.deleted.size} · Ditolak saat verifikasi ulang: ${res.refused.size} · Gagal: ${res.failures.size}",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                EngineStore.finishQueue("Aman Dihapus selesai: ${res.deleted.size} dihapus, ${res.refused.size} ditahan")
            } catch (e: Throwable) {
                EngineStore.finishQueue("", e.shortMsg())
            }
        }
    }

    LaunchedEffect(scanNonce) {
        scanning = true
        progressMsg = "Memuat daftar cloud yang terhubung…"
        CrossCloudSyncEngine.triggerMissingCloudLoads(settings)
        delay(650L)
        val media = if (localMedia.isNotEmpty()) localMedia else if (hasMediaAccess(ctx)) MediaRepository.load(ctx) else emptyList()
        entries = CrossCloudSyncEngine.scanAll(ctx, media) { msg -> progressMsg = msg }
        scanning = false
    }

    BackHandler(enabled = true) {
        if (selectedIds.isNotEmpty()) selectedIds = emptySet() else onBack()
    }

    val safeCount = remember(entries) { entries.count { it.category == SyncCategory.SAFE_IN_CLOUD } }
    val dupCount = remember(entries) { entries.count { it.category == SyncCategory.INTERNAL_DUPLICATE } }
    val unbackedCount = remember(entries) { entries.count { it.category == SyncCategory.UNBACKED_UP } }

    val filtered = remember(entries, filter) {
        when (filter) {
            SyncFilterTab.SAFE_IN_CLOUD -> entries.filter { it.category == SyncCategory.SAFE_IN_CLOUD }
            SyncFilterTab.VERIFIED_CLEAN -> emptyList()
            SyncFilterTab.INTERNAL_DUPLICATE -> entries.filter { it.category == SyncCategory.INTERNAL_DUPLICATE }
            SyncFilterTab.UNBACKED_UP -> entries.filter { it.category == SyncCategory.UNBACKED_UP }
            SyncFilterTab.ALL -> entries
        }
    }

    val selectedEntries = remember(entries, selectedIds) { entries.filter { it.entryId in selectedIds } }
    val selectedTotalBytes = remember(selectedEntries) { selectedEntries.sumOf { it.sizeBytes } }

    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            PinnedScreenHeader(
                "Scan & Aman Dihapus",
                onBack,
                scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6,
                actions = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .pressable { onOpenCrossFolder() }
                                .testTag("sync_open_cross_folder"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, "Deteksi beda folder", tint = t.accent)
                        }
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .pressable(enabled = !scanning) {
                                    selectedIds = emptySet()
                                    scanNonce++
                                }
                                .testTag("sync_scan_refresh"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Refresh, "Pindai ulang", tint = t.accent)
                        }
                    }
                },
            )

            // Ringkasan status sinkronisasi
            GlassSurface(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                shape = RoundedCornerShape(20.dp),
                strong = true,
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MiniSyncStat("Aman di Cloud", safeCount, Color(0xFF10B981))
                        MiniSyncStat("Duplikat", dupCount, t.accent)
                        MiniSyncStat("Belum Ter-backup", unbackedCount, Color(0xFFF59E0B))
                    }
                    if (scanning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = t.accent, trackColor = t.accent.copy(alpha = 0.16f))
                        Text(progressMsg, color = t.palette.muted, fontSize = 11.5.sp)
                    }
                }
            }

            // Filter kategori
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SyncFilterTab.entries.forEach { f ->
                    val sel = f == filter
                    val count = when (f) {
                        SyncFilterTab.SAFE_IN_CLOUD -> safeCount
                        SyncFilterTab.VERIFIED_CLEAN -> verificationResults.size
                        SyncFilterTab.INTERNAL_DUPLICATE -> dupCount
                        SyncFilterTab.UNBACKED_UP -> unbackedCount
                        SyncFilterTab.ALL -> entries.size
                    }
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.72f))
                            .pressable { filter = f }
                            .padding(horizontal = 14.dp)
                            .testTag("sync_filter_${f.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${f.label} ($count)",
                            color = if (sel) Color.White else t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }

            if (filter == SyncFilterTab.VERIFIED_CLEAN) {
                val safeVerified = verificationResults.filter { !it.locked && it.status == VerificationStatus.VERIFIED }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).clipToBounds(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 6.dp,
                        bottom = padding.calculateBottomPadding() + 92.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        EngineQueueBanner(
                            state = engineQueue,
                            onPause = { EngineStore.pauseActive() },
                            onResume = { EngineStore.resumeActive() },
                            onCancel = { EngineStore.abortActive() },
                        )
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = if (verifyingBatch) "Memverifikasi…" else "Verifikasi Cloud Anti-Korup",
                                icon = Icons.Rounded.VerifiedUser,
                                enabled = !engineQueue.running,
                                onClick = { runAntiCorruptVerification() },
                                modifier = Modifier
                                    .weight(1.3f)
                                    .testTag("safeclean_verify_btn"),
                            )
                            if (safeVerified.isNotEmpty()) {
                                PrimaryButton(
                                    text = "Pilih Aman (${safeVerified.size})",
                                    tonal = true,
                                    onClick = {
                                        selectedVerifiedKeys = safeVerified.map { "${it.local.provider.key}:${it.local.path}" }.toSet()
                                    },
                                    modifier = Modifier
                                        .weight(0.85f)
                                        .testTag("safeclean_select_all_safe"),
                                )
                            }
                        }
                    }
                    if (verifyingBatch) {
                        item { EngineSkeletonList(count = 4) }
                    }
                    if (!verifyingBatch && verificationResults.isEmpty()) {
                        item {
                            EmptyState(
                                icon = Icons.Rounded.Shield,
                                title = "Belum diverifikasi anti-korup",
                                message = "Engine akan membaca ulang isi file di cloud, mencocokkan byte & SHA-256, serta memeriksa magic bytes sebelum mengizinkan hapus lokal.",
                            )
                        }
                    } else {
                        items(verificationResults, key = { "${it.local.provider.key}:${it.local.path}" }) { r ->
                            val rKey = "${r.local.provider.key}:${r.local.path}"
                            val isProblem = r.locked || r.status == VerificationStatus.CLOUD_PROBLEM
                            val isSel = rKey in selectedVerifiedKeys && !isProblem
                            val accentC = if (isProblem) Color(0xFFC62828) else Color(0xFF2E7D32)
                            GlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                onClick = if (isProblem) null else {
                                    {
                                        selectedVerifiedKeys = if (isSel) selectedVerifiedKeys - rKey else selectedVerifiedKeys + rKey
                                    }
                                },
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        EngineEntryThumb(entry = r.local, modifier = Modifier.size(50.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Box(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(accentC.copy(alpha = 0.14f))
                                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                            ) {
                                                Text(
                                                    if (isProblem) "PERINGATAN: Cloud Bermasalah / Korup" else "Aman Dihapus",
                                                    color = accentC,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                            Text(
                                                r.local.path.substringAfterLast('/'),
                                                color = t.palette.text,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                "Lokal: ${r.local.path} (${humanSize(r.local.size)})",
                                                color = t.palette.muted,
                                                fontSize = 11.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                if (isProblem) {
                                                    "${r.failure?.shortLabel ?: "Gagal"} · ${r.detail.orEmpty()}"
                                                } else {
                                                    "Terverifikasi di ${r.cloud.provider.label}: ${r.cloud.path}"
                                                },
                                                color = accentC,
                                                fontSize = 11.sp,
                                            )
                                        }
                                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                            Icon(
                                                if (isProblem) Icons.Rounded.Lock
                                                else if (isSel) Icons.Rounded.CheckCircle
                                                else Icons.Rounded.RadioButtonUnchecked,
                                                contentDescription = if (isProblem) "Dikunci dari hapus otomatis" else "Pilih",
                                                tint = if (isProblem) Color(0xFFC62828) else if (isSel) t.accent else t.palette.muted,
                                            )
                                        }
                                    }
                                    if (isProblem) {
                                        PrimaryButton(
                                            text = "Upload Ulang ke ${r.cloud.provider.label}",
                                            icon = Icons.Rounded.CloudUpload,
                                            tonal = true,
                                            enabled = !engineQueue.running,
                                            onClick = { reuploadProblemItem(r) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("safeclean_reupload_${r.local.path.hashCode()}"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (selectedVerifiedKeys.isNotEmpty()) {
                        item {
                            PrimaryButton(
                                text = "Preview & Hapus Lokal Aman (${selectedVerifiedKeys.size})",
                                icon = Icons.Rounded.Delete,
                                onClick = { showVerifiedPreview = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("safeclean_open_preview_btn"),
                            )
                        }
                    }
                }
            } else {
            // Tombol Pilih Semua (Otomatis lewati file Belum Ter-backup!)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.15f))
                        .pressable(enabled = filtered.isNotEmpty()) {
                            val safePick = filtered.filter { it.category != SyncCategory.UNBACKED_UP }.map { it.entryId }.toSet()
                            val skipped = filtered.count { it.category == SyncCategory.UNBACKED_UP }
                            selectedIds = selectedIds + safePick
                            if (skipped > 0) {
                                Toast.makeText(
                                    ctx,
                                    "${safePick.size} dipilih ($skipped file belum ter-backup dilewati demi keamanan)",
                                    Toast.LENGTH_LONG,
                                ).show()
                            } else if (safePick.isEmpty()) {
                                Toast.makeText(ctx, "Tidak ada file aman yang dapat dicentang otomatis di tab ini", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(horizontal = 14.dp)
                        .testTag("sync_select_all_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.SelectAll, "Pilih semua aman", tint = t.accent, modifier = Modifier.size(18.dp))
                    Text("Pilih Semua Aman", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
                if (selectedIds.isNotEmpty()) {
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(t.palette.surface.copy(alpha = 0.72f))
                            .pressable { selectedIds = emptySet() }
                            .padding(horizontal = 14.dp)
                            .testTag("sync_clear_sel_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, "Batal pilih", tint = t.palette.muted, modifier = Modifier.size(17.dp))
                        Text("Batal (${selectedIds.size})", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }

            if (filtered.isEmpty() && !scanning) {
                EmptyState(
                    icon = Icons.Rounded.Shield,
                    title = "Tidak ada item pada kategori ini",
                    message = "Unggah atau muat galeri cloud terlebih dahulu untuk mendeteksi file yang sudah aman dicadangkan.",
                    modifier = Modifier.weight(1f),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).clipToBounds(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 6.dp,
                        bottom = padding.calculateBottomPadding() + 92.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { it.entryId }) { entry ->
                        val isSel = entry.entryId in selectedIds
                        val isUnbacked = entry.category == SyncCategory.UNBACKED_UP
                        val borderColor = when {
                            isSel -> t.accent
                            isUnbacked -> Color(0xFFF59E0B).copy(alpha = 0.45f)
                            else -> Color.Transparent
                        }
                        GlassSurface(
                            Modifier
                                .fillMaxWidth()
                                .border(if (isSel || isUnbacked) 1.5.dp else 0.dp, borderColor, RoundedCornerShape(18.dp))
                                .clickable {
                                    selectedIds = if (isSel) selectedIds - entry.entryId else selectedIds + entry.entryId
                                },
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                    val isArch = MagicBytesInspector.isArchiveNameOrLabel(entry.primaryName, entry.previewCloud?.magic)
                                    when {
                                        isArch -> Box(
                                            Modifier.fillMaxSize().background(t.accent.copy(alpha = 0.14f)),
                                            contentAlignment = Alignment.Center,
                                        ) { Icon(Icons.Rounded.FolderZip, null, tint = t.accent) }
                                        entry.previewLocal != null -> MediaThumb(entry.previewLocal!!, 180, Modifier.fillMaxSize())
                                        entry.previewCloud != null -> CloudThumb(entry.previewCloud!!, settings, 180, Modifier.fillMaxSize())
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        entry.primaryName,
                                        color = t.palette.text,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${humanSize(entry.sizeBytes)} • ${entry.matchMethod}",
                                        color = t.palette.muted,
                                        fontSize = 11.5.sp,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        entry.distinctSources.forEach { src ->
                                            val isLocal = src == GallerySource.LOCAL
                                            Row(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isLocal) t.accent.copy(alpha = 0.14f)
                                                        else Color(0xFF10B981).copy(alpha = 0.14f),
                                                    )
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(
                                                    if (isLocal) Icons.Rounded.PhoneAndroid else Icons.Rounded.CloudDone,
                                                    contentDescription = null,
                                                    tint = if (isLocal) t.accent else Color(0xFF10B981),
                                                    modifier = Modifier.size(11.dp),
                                                )
                                                Text(
                                                    if (isLocal) "Lokal" else src.displayName,
                                                    color = if (isLocal) t.accent else Color(0xFF10B981),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                        if (isUnbacked) {
                                            Row(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFF59E0B).copy(alpha = 0.18f))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFD97706), modifier = Modifier.size(11.dp))
                                                Text(
                                                    "Belum Ter-backup",
                                                    color = Color(0xFFD97706),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                )
                                            }
                                        }
                                    }
                                }
                                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        if (isSel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = if (isSel) "Dipilih" else "Pilih",
                                        tint = if (isSel) t.accent else t.palette.muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }

        if (selectedEntries.isNotEmpty()) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                PrimaryButton(
                    text = if (executingDelete) "Menghapus… " else "Aman Dihapus (${selectedEntries.size} • ${humanSize(selectedTotalBytes)})",
                    onClick = { if (!executingDelete) showSafeDeleteSheet = true },
                    icon = Icons.Rounded.Delete,
                    loading = executingDelete,
                    modifier = Modifier.testTag("sync_open_safe_delete_btn"),
                )
            }
        }
    }

    if (showSafeDeleteSheet && selectedEntries.isNotEmpty()) {
        val snapshot = selectedEntries.toList()
        SafeDeleteSheet(
            entries = snapshot,
            settings = settings,
            onDismiss = { showSafeDeleteSheet = false },
            onExecute = { target ->
                showSafeDeleteSheet = false
                executingDelete = true
                scope.launch {
                    val res = CrossCloudSyncEngine.executeCloudAndPrepareLocal(ctx, settings, snapshot, target)
                    if (res.cloudDeletedCount > 0) {
                        Graph.log.ok("Aman Dihapus: ${res.cloudDeletedCount} berkas cloud dihapus")
                    }
                    if (res.pendingLocalItems.isNotEmpty()) {
                        val ids = res.pendingLocalItems.map { it.id }.toSet()
                        if (Build.VERSION.SDK_INT >= 30) {
                            pendingLocalDeleteIds = ids
                            runCatching {
                                val sender = MediaStore.createDeleteRequest(
                                    ctx.contentResolver,
                                    res.pendingLocalItems.map { it.uri },
                                ).intentSender
                                localDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                            }.onFailure {
                                executingDelete = false
                                Toast.makeText(ctx, "Gagal meminta izin hapus lokal: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                        } else {
                            withContext(Dispatchers.IO) {
                                res.pendingLocalItems.forEach { m -> runCatching { ctx.contentResolver.delete(m.uri, null, null) } }
                            }
                            onLocalDeleted(ids)
                            executingDelete = false
                            selectedIds = emptySet()
                            scanNonce++
                            Toast.makeText(ctx, "Penghapusan aman selesai", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        executingDelete = false
                        selectedIds = emptySet()
                        scanNonce++
                        val msg = if (res.cloudFailedCount == 0) {
                            "${res.cloudDeletedCount} salinan cloud dihapus aman"
                        } else {
                            "${res.cloudDeletedCount} dihapus, ${res.cloudFailedCount} gagal"
                        }
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    if (showVerifiedPreview) {
        val chosen = verificationResults.filter {
            !it.locked && it.status == VerificationStatus.VERIFIED &&
                "${it.local.provider.key}:${it.local.path}" in selectedVerifiedKeys
        }
        if (chosen.isNotEmpty()) {
            SafeCleanPreviewDialog(
                items = chosen,
                onDismiss = { showVerifiedPreview = false },
                onConfirmDelete = {
                    showVerifiedPreview = false
                    executeVerifiedDelete(chosen)
                },
            )
        } else {
            showVerifiedPreview = false
        }
    }
}

@Composable
private fun MiniSyncStat(label: String, count: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(count.toString(), color = color, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
        Text(label, color = Nx.tokens.palette.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
