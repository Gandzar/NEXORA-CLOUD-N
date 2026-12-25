package com.nexoracloud.app.ui.screens

import android.app.Activity
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.data.store.TrashEntry
import com.nexoracloud.app.data.tdlib.CloudFile
import com.nexoracloud.app.data.engines.DuplicateFinderEngine
import com.nexoracloud.app.data.engines.DuplicateGroup
import com.nexoracloud.app.data.engines.DuplicateRecommendation
import com.nexoracloud.app.data.engines.EngineStore
import com.nexoracloud.app.data.engines.FileEntry
import com.nexoracloud.app.data.engines.ProviderId
import com.nexoracloud.app.data.engines.buildActiveAdapters
import com.nexoracloud.app.data.engines.isEngineAbort
import com.nexoracloud.app.data.engines.isProviderReady
import com.nexoracloud.app.data.engines.shortMsg
import com.nexoracloud.app.ui.components.DuplicatePreviewDialog
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.EngineEntryThumb
import com.nexoracloud.app.ui.components.EngineQueueBanner
import com.nexoracloud.app.ui.components.EngineSkeletonList
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.MediaThumb
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

private fun sha256(ctx: android.content.Context, m: MediaItem): String? = runCatching {
    val md = MessageDigest.getInstance("SHA-256")
    ctx.contentResolver.openInputStream(m.uri)?.use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n <= 0) break; md.update(b, 0, n) } }
    md.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

@Composable
fun DuplicatesScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()
    var tab by remember { mutableStateOf("engine") }

    // ---- Lintas Folder (Smart Duplicate Finder Engine) ----
    val queue by EngineStore.queue.collectAsState()
    var engineGroups by remember { mutableStateOf<List<DuplicateGroup>>(emptyList()) }
    var engineScanning by remember { mutableStateOf(false) }
    var engineScanned by remember { mutableStateOf(false) }
    var engineError by remember { mutableStateOf<String?>(null) }
    var previewGroup by remember { mutableStateOf<DuplicateGroup?>(null) }

    fun scanCrossFolder() {
        val ctl = EngineStore.beginQueueTask("Smart Duplicate Finder Lintas Folder")
        engineScanning = true
        engineError = null
        engineGroups = emptyList()
        EngineStore.engineScope.launch {
            try {
                EngineStore.ensureInit(ctx)
                val adapters = buildActiveAdapters(ctx, settings)
                val roots = buildList {
                    add(DuplicateFinderEngine.ScanRoot(ProviderId.LOCAL, ""))
                    EngineStore.safUris.value.keys.forEach { ext ->
                        add(DuplicateFinderEngine.ScanRoot(ext, ""))
                    }
                    ProviderId.cloudProviders.forEach { p ->
                        if (isProviderReady(ctx, settings, p)) {
                            add(DuplicateFinderEngine.ScanRoot(p, ""))
                        }
                    }
                }
                val primary = listOf(
                    DuplicateFinderEngine.ScanRoot(ProviderId.LOCAL, "DCIM/Camera"),
                    DuplicateFinderEngine.ScanRoot(ProviderId.LOCAL, "Pictures"),
                )
                val res = DuplicateFinderEngine.findDuplicates(
                    adapters = adapters,
                    options = DuplicateFinderEngine.DuplicateOptions(
                        roots = roots,
                        primaryFolders = primary,
                        concurrency = EngineStore.defaultConcurrency,
                        onProgress = { d, tot -> EngineStore.updateQueue(d, tot, "Memeriksa hash $d/$tot") },
                    ),
                    ctl = ctl,
                )
                withContext(Dispatchers.Main) {
                    engineGroups = res.groups
                    engineScanned = true
                    engineScanning = false
                    if (res.failures.isNotEmpty()) {
                        engineError = "${res.failures.size} berkas dilewati: ${res.failures.first().error}"
                    }
                }
                EngineStore.finishQueue("Ditemukan ${res.groups.size} grup duplikat lintas folder")
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { engineScanning = false }
                if (e.isEngineAbort()) {
                    EngineStore.finishQueue("Pemindaian dibatalkan")
                } else {
                    withContext(Dispatchers.Main) { engineError = e.shortMsg() }
                    EngineStore.finishQueue("", e.shortMsg())
                }
            }
        }
    }

    fun deleteEngineFiles(groupKey: String, targets: List<FileEntry>) {
        if (targets.isEmpty()) return
        val ctl = EngineStore.beginQueueTask("Menghapus Duplikat Terkonfirmasi", targets.size)
        EngineStore.engineScope.launch {
            try {
                val adapters = buildActiveAdapters(ctx, settings)
                var deleted = 0
                var failed = 0
                targets.forEachIndexed { idx, file ->
                    ctl.checkpoint()
                    EngineStore.updateQueue(idx + 1, targets.size, "Menghapus ${file.path.substringAfterLast('/')}")
                    runCatching {
                        adapters[file.provider]?.delete(file.path, ctl)
                            ?: error("Adapter ${file.provider.label} tidak aktif")
                    }.onSuccess { deleted++ }
                        .onFailure { failed++ }
                }
                withContext(Dispatchers.Main) {
                    engineGroups = engineGroups.filterNot { it.key == groupKey }
                    Toast.makeText(
                        ctx,
                        if (failed == 0) "$deleted salinan duplikat dihapus" else "$deleted dihapus, $failed gagal",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                EngineStore.finishQueue("Hapus duplikat selesai: $deleted berhasil, $failed gagal")
            } catch (e: Throwable) {
                EngineStore.finishQueue("", e.shortMsg())
            }
        }
    }

    // ---- Cloud (Telegram) ----
    var cloudGroups by remember { mutableStateOf<List<List<CloudFile>>>(emptyList()) }
    var cloudLoading by remember { mutableStateOf(false) }
    var cloudError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val tick by Graph.transfers.changeTick.collectAsState()

    LaunchedEffect(tab, auth.ready, reload, tick) {
        if (tab != "cloud" || !auth.ready) return@LaunchedEffect
        cloudLoading = true; cloudError = null
        try {
            val hidden = Graph.trash.hiddenIds(settings.cloudChatId)
            val all = Graph.td.getChatHistory(settings.cloudChatId, 1000).filter { it.messageId !in hidden && it.sha256.isNotEmpty() }
            cloudGroups = all.groupBy { it.sha256 }.values.filter { it.size > 1 }.map { g -> g.sortedBy { it.dateMs } }
        } catch (e: Exception) { cloudError = e.message } finally { cloudLoading = false }
    }

    // ---- Lokal ----
    var localGroups by remember { mutableStateOf<List<List<MediaItem>>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) { localGroups = emptyList(); Graph.log.ok("Duplikat lokal dihapus"); Toast.makeText(ctx, "Duplikat dihapus", Toast.LENGTH_SHORT).show() }
    }

    fun scan() {
        scope.launch {
            scanning = true
            try {
                val media = MediaRepository.load(ctx)
                val sameSize = media.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }.flatten().take(600)
                val byHash = HashMap<String, MutableList<MediaItem>>()
                withContext(Dispatchers.IO) {
                    sameSize.forEachIndexed { i, m ->
                        progress = "Memeriksa ${i + 1}/${sameSize.size}"
                        sha256(ctx, m)?.let { byHash.getOrPut(it) { ArrayList() }.add(m) }
                    }
                }
                localGroups = byHash.values.filter { it.size > 1 }.map { g -> g.sortedBy { it.dateMs } }
                Graph.log.info("Pemindaian duplikat lokal: ${localGroups.size} grup")
            } finally { scanning = false; progress = "" }
        }
    }

    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PinnedScreenHeader(
            "Deteksi Duplikat",
            onBack,
            scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6,
        )
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("engine" to "Lintas Folder", "cloud" to "Telegram", "local" to "Perangkat").forEach { (id, label) ->
                val sel = tab == id
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(if (sel) t.accent else t.accent.copy(alpha = 0.12f))
                        .pressable { tab = id }
                        .testTag("dup_tab_$id"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).clipToBounds(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (tab == "engine") {
                item {
                    EngineQueueBanner(
                        state = queue,
                        onPause = { EngineStore.pauseActive() },
                        onResume = { EngineStore.resumeActive() },
                        onCancel = { EngineStore.abortActive() },
                    )
                }
                item {
                    PrimaryButton(
                        text = if (engineScanning) "Memindai lintas folder…" else "Pindai Duplikat Lintas Folder",
                        enabled = !queue.running,
                        onClick = { scanCrossFolder() },
                        modifier = Modifier.testTag("scan_cross_folder_duplicates_btn"),
                    )
                }
                engineError?.let { msg ->
                    item { Text(msg, color = Color(0xFFDC2626), fontSize = 12.sp, modifier = Modifier.padding(4.dp)) }
                }
                if (engineScanning) {
                    item { EngineSkeletonList(count = 4) }
                } else if (engineGroups.isEmpty()) {
                    item {
                        EmptyHint(
                            if (engineScanned) {
                                "Tidak ada duplikat berlebih lintas folder & cloud. Salinan utama lokal + backup tetap aman terlindungi."
                            } else {
                                "Memindai lokal, SD Card/USB OTG, dan semua cloud aktif. Otomatis menyimpan minimal 1 salinan lokal & 1 per cloud."
                            },
                        )
                    }
                } else {
                    item {
                        val totalSave = engineGroups.sumOf { it.reclaimableBytes }
                        Text(
                            "${engineGroups.size} grup duplikat · Potensi hemat ${humanSize(totalSave)} (wajib preview sebelum hapus)",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    items(engineGroups, key = { it.key }) { g ->
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    EngineEntryThumb(entry = g.locations.first().file, modifier = Modifier.size(54.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            g.locations.first().file.path.substringAfterLast('/'),
                                            color = t.palette.text,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "${g.locations.size} lokasi · ${humanSize(g.size)}/file · Hemat ${humanSize(g.reclaimableBytes)}",
                                            color = t.palette.muted,
                                            fontSize = 11.5.sp,
                                        )
                                    }
                                }
                                g.locations.forEach { loc ->
                                    val keep = loc.recommendation == DuplicateRecommendation.KEEP
                                    val badgeColor = if (keep) Color(0xFF2E7D32) else Color(0xFFC62828)
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(badgeColor.copy(alpha = 0.08f))
                                            .border(1.dp, badgeColor.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            if (keep) "DIREKOMENDASIKAN SIMPAN" else "DIREKOMENDASIKAN HAPUS",
                                            color = badgeColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            "${loc.file.provider.label} · ${loc.file.path}",
                                            color = t.palette.text,
                                            fontSize = 11.5.sp,
                                        )
                                        Text(loc.reason, color = t.palette.muted, fontSize = 10.5.sp)
                                    }
                                }
                                PrimaryButton(
                                    text = "Preview & Konfirmasi Hapus",
                                    icon = Icons.Rounded.Visibility,
                                    tonal = true,
                                    onClick = { previewGroup = g },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("dup_preview_open_${g.key.take(8)}"),
                                )
                            }
                        }
                    }
                }
            } else if (tab == "cloud") {
                if (!auth.ready) item { Text("Masuk Telegram untuk memeriksa duplikat di cloud.", color = t.palette.muted, modifier = Modifier.padding(8.dp)) }
                if (cloudLoading) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
                cloudError?.let { item { Text(it, color = Color(0xFFDC2626), fontSize = 13.sp) } }
                if (auth.ready && !cloudLoading && cloudGroups.isEmpty() && cloudError == null) item { Text("Tidak ada duplikat (berdasarkan SHA-256). 🎉", color = t.palette.muted, modifier = Modifier.padding(8.dp)) }
                if (cloudGroups.isNotEmpty()) {
                    val extras = cloudGroups.sumOf { it.size - 1 }
                    val saved = cloudGroups.sumOf { g -> g.drop(1).sumOf { it.sizeBytes } }
                    item {
                        PrimaryButton("Pindahkan $extras duplikat ke sampah (hemat ${humanSize(saved)})", {
                            cloudGroups.forEach { g -> g.drop(1).forEach { f -> Graph.trash.add(TrashEntry(f.messageId, settings.cloudChatId, f.fileId, f.name, f.mime, f.sizeBytes, f.folder, System.currentTimeMillis())) } }
                            Graph.log.warn("$extras duplikat cloud dipindah ke sampah"); Graph.transfers.notifyCloudChanged(); reload++
                        })
                    }
                    items(cloudGroups, key = { it.first().sha256 }) { g ->
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${g.size}× ${g.first().name}", color = t.palette.text, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                g.forEachIndexed { i, f ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            (if (i == 0) "Simpan • " else "Duplikat • ") + "${f.folder.ifEmpty { "/" }}  ${humanSize(f.sizeBytes)}",
                                            color = if (i == 0) t.accent else t.palette.muted, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                        if (i > 0) Box(Modifier.clip(CircleShape).background(t.accent.copy(alpha = 0.14f)).pressable {
                                            Graph.trash.add(TrashEntry(f.messageId, settings.cloudChatId, f.fileId, f.name, f.mime, f.sizeBytes, f.folder, System.currentTimeMillis()))
                                            Graph.transfers.notifyCloudChanged(); reload++
                                        }.padding(horizontal = 12.dp, vertical = 6.dp)) { Text("Sampah", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    if (!hasMediaAccess(ctx)) Text("Beri izin media di tab Foto terlebih dahulu.", color = t.palette.muted, modifier = Modifier.padding(8.dp))
                    else PrimaryButton(if (scanning) progress.ifEmpty { "Memindai…" } else "Pindai duplikat di perangkat", { scan() }, loading = scanning && progress.isEmpty(), enabled = !scanning)
                }
                if (localGroups.isNotEmpty()) {
                    val toDelete = localGroups.flatMap { it.drop(1) }
                    item {
                        PrimaryButton("Hapus ${toDelete.size} duplikat (hemat ${humanSize(toDelete.sumOf { it.size })})", {
                            val uris = toDelete.map { it.uri }
                            try {
                                if (Build.VERSION.SDK_INT >= 30) {
                                    val sender: IntentSender = MediaStore.createDeleteRequest(ctx.contentResolver, uris).intentSender
                                    deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                } else {
                                    uris.forEach { ctx.contentResolver.delete(it, null, null) }
                                    localGroups = emptyList(); Toast.makeText(ctx, "Duplikat dihapus", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) { Toast.makeText(ctx, e.message ?: "Gagal menghapus", Toast.LENGTH_LONG).show() }
                        })
                    }
                    items(localGroups, key = { it.first().id }) { g ->
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("${g.size}× ${g.first().name} • ${humanSize(g.first().size)}", color = t.palette.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    g.take(4).forEachIndexed { i, m ->
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            MediaThumb(m, 200, Modifier.size(70.dp).clip(RoundedCornerShape(12.dp)))
                                            Text(if (i == 0) "simpan" else "hapus", color = if (i == 0) t.accent else t.palette.muted, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (!scanning) {
                    item { EmptyHint("Cari berkas dengan isi persis sama (ukuran lalu SHA-256). Berkas terlama dipertahankan.") }
                }
            }
        }
    }

    val openPreview = previewGroup
    if (openPreview != null) {
        DuplicatePreviewDialog(
            group = openPreview,
            onDismiss = { previewGroup = null },
            onConfirmDelete = { toRemove ->
                val gk = openPreview.key
                previewGroup = null
                deleteEngineFiles(gk, toRemove)
            },
        )
    }
}

@Composable
private fun EmptyHint(text: String) = Text(text, color = Nx.tokens.palette.muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
