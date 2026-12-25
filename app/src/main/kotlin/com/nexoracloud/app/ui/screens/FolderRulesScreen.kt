package com.nexoracloud.app.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.engines.AutoSort
import com.nexoracloud.app.data.engines.EndpointRef
import com.nexoracloud.app.data.engines.EngineStore
import com.nexoracloud.app.data.engines.FolderMappingRule
import com.nexoracloud.app.data.engines.FolderMirrorEngine
import com.nexoracloud.app.data.engines.PlanAction
import com.nexoracloud.app.data.engines.PlanItem
import com.nexoracloud.app.data.engines.ProviderId
import com.nexoracloud.app.data.engines.buildActiveAdapters
import com.nexoracloud.app.data.engines.isEngineAbort
import com.nexoracloud.app.data.engines.isProviderReady
import com.nexoracloud.app.data.engines.normalizePath
import com.nexoracloud.app.data.engines.shortMsg
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.EngineQueueBanner
import com.nexoracloud.app.ui.components.EngineSkeletonList
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import com.nexoracloud.app.ui.components.RestoreModeDialog
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FolderRulesScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenCrossFolder: () -> Unit = {},
) {
    BackHandler { onBack() }
    val ctx = LocalContext.current
    val t = Nx.tokens
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { EngineStore.ensureInit(ctx) }
    val rules by EngineStore.rules.collectAsState()
    val manifest by EngineStore.manifest.collectAsState()
    val queue by EngineStore.queue.collectAsState()
    val safUris by EngineStore.safUris.collectAsState()

    var editingRule by remember { mutableStateOf<FolderMappingRule?>(null) }
    var showRuleEditor by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf(false) }
    var plan by remember { mutableStateOf<List<PlanItem>?>(null) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var pendingSafTarget by remember { mutableStateOf<ProviderId?>(null) }

    val safPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val target = pendingSafTarget
        pendingSafTarget = null
        if (uri != null && target != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            EngineStore.setSafUri(ctx, target, uri.toString())
            Toast.makeText(ctx, "${target.label} tersambung via SAF", Toast.LENGTH_SHORT).show()
        }
    }

    val exportRulesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = EngineStore.exportRulesJson(ctx)
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                Toast.makeText(ctx, "Aturan berhasil diekspor (rules.json v1)", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(ctx, "Gagal ekspor: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importRulesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val count = EngineStore.importRulesJson(ctx, json, replace = false)
                Toast.makeText(ctx, "$count aturan folder berhasil diimpor", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(ctx, "Gagal impor: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun runDryRun() {
        if (rules.none { it.enabled }) {
            Toast.makeText(ctx, "Aktifkan minimal satu aturan backup terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        val ctl = EngineStore.beginQueueTask("Dry-Run Preview Backup")
        previewing = true
        plan = null
        EngineStore.engineScope.launch {
            try {
                val adapters = buildActiveAdapters(ctx, settings)
                val result = FolderMirrorEngine.previewBackup(adapters, rules, ctl) { done, total, cur ->
                    EngineStore.updateQueue(done, total, cur.substringAfterLast('/'))
                }
                withContext(Dispatchers.Main) {
                    plan = result
                    previewing = false
                }
                val uploads = result.count { it.action == PlanAction.UPLOAD || it.action == PlanAction.RENAME }
                val skips = result.count { it.action == PlanAction.SKIP_IDENTICAL || it.action == PlanAction.SKIP_CONFLICT }
                EngineStore.finishQueue("Preview selesai: $uploads baru/ubah nama, $skips dilewati")
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { previewing = false }
                if (e.isEngineAbort()) {
                    EngineStore.finishQueue("Preview dibatalkan")
                } else {
                    EngineStore.finishQueue("", e.shortMsg())
                }
            }
        }
    }

    fun executeBackup(itemsToRun: List<PlanItem>) {
        if (itemsToRun.isEmpty()) return
        val ctl = EngineStore.beginQueueTask("Menjalankan Backup Folder", itemsToRun.size)
        EngineStore.engineScope.launch {
            try {
                val adapters = buildActiveAdapters(ctx, settings)
                val res = FolderMirrorEngine.runBackup(
                    adapters = adapters,
                    plan = itemsToRun,
                    ctl = ctl,
                    concurrency = EngineStore.defaultConcurrency,
                    onProgress = { d, tot -> EngineStore.updateQueue(d, tot, "Menyalin & memverifikasi $d/$tot") },
                    onRecord = { rec -> EngineStore.recordBackup(ctx, rec) },
                )
                EngineStore.finishQueue("Backup selesai: ${res.records.size} terverifikasi, ${res.failures.size} gagal")
                Graph.log.ok("Backup Folder: ${res.records.size} file (${res.failures.size} gagal)")
                withContext(Dispatchers.Main) { plan = null }
            } catch (e: Throwable) {
                if (e.isEngineAbort()) {
                    EngineStore.finishQueue("Backup dibatalkan (manifest progres tersimpan)")
                } else {
                    EngineStore.finishQueue("", e.shortMsg())
                }
            }
        }
    }

    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PinnedScreenHeader(
            title = "Aturan Backup & Restore Folder",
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

            // Akses cepat SD Card / USB OTG SAF
            item {
                GlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Penyimpanan Eksternal (SAF)", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(ProviderId.SDCARD, ProviderId.USB).forEach { ext ->
                                val linked = !safUris[ext].isNullOrBlank()
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (linked) Color(0xFF2E7D32).copy(alpha = 0.14f) else t.palette.muted.copy(alpha = 0.10f))
                                        .clickable {
                                            pendingSafTarget = ext
                                            safPicker.launch(null)
                                        }
                                        .padding(horizontal = 10.dp)
                                        .testTag("saf_link_${ext.key}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.SdStorage,
                                        contentDescription = ext.label,
                                        tint = if (linked) Color(0xFF2E7D32) else t.accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        if (linked) "${ext.label} Aktif" else "Pilih ${ext.label}",
                                        color = t.palette.text,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Tombol aksi utama
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = "Tambah Aturan",
                        icon = Icons.Rounded.Add,
                        onClick = {
                            editingRule = null
                            showRuleEditor = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_folder_rule_button"),
                    )
                    PrimaryButton(
                        text = "Dry-Run Preview",
                        icon = Icons.Rounded.Preview,
                        tonal = true,
                        enabled = !queue.running && rules.any { it.enabled },
                        onClick = { runDryRun() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dry_run_backup_button"),
                    )
                }
            }

            // Ekspor / Impor & Restore & Cross-Folder
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SmallActionChip("Restore (${manifest.size})", Icons.Rounded.Restore, "open_restore_modal") {
                        if (manifest.isEmpty()) {
                            Toast.makeText(ctx, "Belum ada manifest backup. Jalankan backup dulu.", Toast.LENGTH_SHORT).show()
                        } else {
                            showRestoreDialog = true
                        }
                    }
                    SmallActionChip("Cek Beda Folder", Icons.Rounded.SwapHoriz, "open_cross_folder_from_rules") {
                        onOpenCrossFolder()
                    }
                    SmallActionChip("Ekspor JSON", Icons.Rounded.FileUpload, "export_rules_json") {
                        exportRulesLauncher.launch("rules.json")
                    }
                    SmallActionChip("Impor JSON", Icons.Rounded.FileDownload, "import_rules_json") {
                        importRulesLauncher.launch(arrayOf("application/json", "*/*"))
                    }
                }
            }

            if (previewing) {
                item { EngineSkeletonList(count = 3) }
            }

            // Ringkasan Dry-Run Preview
            val currentPlan = plan
            if (currentPlan != null) {
                item {
                    val cUpload = currentPlan.count { it.action == PlanAction.UPLOAD }
                    val cRename = currentPlan.count { it.action == PlanAction.RENAME }
                    val cSkip = currentPlan.count { it.action == PlanAction.SKIP_IDENTICAL || it.action == PlanAction.SKIP_CONFLICT }
                    GlassSurface(modifier = Modifier.fillMaxWidth(), strong = true) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Hasil Dry-Run Preview", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                "File Baru: $cUpload · Konflik Ganti Nama: $cRename · Dilewati (Identik): $cSkip",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                            currentPlan.take(8).forEach { p ->
                                Text(
                                    "• [${p.action.label}] ${p.relativePath} → ${p.target.provider.label}:${p.target.path}",
                                    color = if (p.action == PlanAction.SKIP_IDENTICAL) t.palette.muted else t.palette.text,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (currentPlan.size > 8) {
                                Text("…dan ${currentPlan.size - 8} file lainnya.", color = t.palette.muted, fontSize = 11.sp)
                            }
                            PrimaryButton(
                                text = "Jalankan Backup (${cUpload + cRename} berkas)",
                                icon = Icons.Rounded.CloudUpload,
                                enabled = !queue.running && (cUpload + cRename > 0),
                                onClick = { executeBackup(currentPlan) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("execute_backup_plan_button"),
                            )
                        }
                    }
                }
            }

            if (rules.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Rounded.FolderCopy,
                        title = "Belum ada aturan folder",
                        message = "Tambahkan pemetaan Mirroring 1:1, Smart Mapping, Auto-Sort (Tipe/YYYY-MM), atau Cross-Cloud Sync.",
                    )
                }
            } else {
                items(rules, key = { it.id }) { rule ->
                    val srcReady = isProviderReady(ctx, settings, rule.source.provider)
                    val dstReady = isProviderReady(ctx, settings, rule.target.provider)
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        rule.label.ifBlank { "${rule.source.provider.label} → ${rule.target.provider.label}" },
                                        color = t.palette.text,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                    )
                                    Text(
                                        "${rule.source.provider.label}:/${rule.source.root}  →  ${rule.target.provider.label}:/${rule.target.root}",
                                        color = t.palette.muted,
                                        fontSize = 11.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { EngineStore.toggleRule(ctx, rule.id, it) },
                                    modifier = Modifier.testTag("rule_toggle_${rule.id}"),
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BadgePill(rule.autoSort.label, t.accent)
                                if (!srcReady || !dstReady) {
                                    BadgePill("Provider belum aktif", Color(0xFFFFA000))
                                }
                                if (rule.ignore.isNotEmpty()) {
                                    BadgePill("+${rule.ignore.size} ignore", t.palette.muted)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                IconButton(
                                    onClick = {
                                        editingRule = rule
                                        showRuleEditor = true
                                    },
                                    modifier = Modifier.testTag("rule_edit_${rule.id}"),
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Ubah aturan", tint = t.accent)
                                }
                                IconButton(
                                    onClick = { EngineStore.deleteRule(ctx, rule.id) },
                                    modifier = Modifier.testTag("rule_delete_${rule.id}"),
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Hapus aturan", tint = Color(0xFFEF5350))
                                }
                            }
                        }
                    }
                }
            }

            if (manifest.isNotEmpty()) {
                item {
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Manifest Backup Tersimpan", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                val totalBytes = manifest.sumOf { it.size }
                                Text("${manifest.size} berkas (${humanSize(totalBytes)}) siap direstore", color = t.palette.muted, fontSize = 11.5.sp)
                            }
                            PrimaryButton(
                                text = "Restore",
                                icon = Icons.Rounded.Download,
                                tonal = true,
                                onClick = { showRestoreDialog = true },
                                modifier = Modifier.testTag("manifest_restore_btn"),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRuleEditor) {
        RuleEditorDialog(
            initial = editingRule,
            settings = settings,
            onDismiss = { showRuleEditor = false },
            onSave = { saved ->
                EngineStore.saveRule(ctx, saved)
                showRuleEditor = false
                Toast.makeText(ctx, "Aturan backup disimpan", Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (showRestoreDialog) {
        RestoreModeDialog(
            recordCount = manifest.size,
            defaultMode = EngineStore.defaultRestoreMode,
            defaultConflict = EngineStore.defaultConflictPolicy,
            onDismiss = { showRestoreDialog = false },
            onConfirm = { options ->
                showRestoreDialog = false
                EngineStore.defaultRestoreMode = options.mode
                EngineStore.defaultConflictPolicy = options.conflict
                val ctl = EngineStore.beginQueueTask("Restore ${options.mode.label}", manifest.size)
                EngineStore.engineScope.launch {
                    try {
                        val adapters = buildActiveAdapters(ctx, settings)
                        val res = FolderMirrorEngine.restore(adapters, manifest, options, ctl) { d, tot ->
                            EngineStore.updateQueue(d, tot, "Memverifikasi & memulihkan $d/$tot")
                        }
                        EngineStore.finishQueue(
                            "Restore selesai: ${res.restored.size} pulih, ${res.skipped.size} dilewati, ${res.failures.size} gagal",
                        )
                    } catch (e: Throwable) {
                        if (e.isEngineAbort()) {
                            EngineStore.finishQueue("Restore dibatalkan")
                        } else {
                            EngineStore.finishQueue("", e.shortMsg())
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun SmallActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tag: String,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(t.palette.surface.copy(alpha = 0.85f))
            .border(1.dp, t.palette.muted.copy(alpha = 0.22f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = t.accent, modifier = Modifier.size(16.dp))
        Text(label, color = t.palette.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun BadgePill(text: String, color: Color) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(text, color = color, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RuleEditorDialog(
    initial: FolderMappingRule?,
    settings: SettingsStore,
    onDismiss: () -> Unit,
    onSave: (FolderMappingRule) -> Unit,
) {
    val t = Nx.tokens
    var label by remember { mutableStateOf(initial?.label.orEmpty()) }
    var srcProvider by remember { mutableStateOf(initial?.source?.provider ?: ProviderId.LOCAL) }
    var srcRoot by remember { mutableStateOf(initial?.source?.root ?: "DCIM/Camera") }
    var dstProvider by remember { mutableStateOf(initial?.target?.provider ?: ProviderId.GDRIVE) }
    var dstRoot by remember {
        mutableStateOf(
            initial?.target?.root
                ?: if (dstProvider == ProviderId.TELEGRAM && settings.cloudChatId != 0L) {
                    "${settings.cloudChatId}/Backup"
                } else "NexoraBackup",
        )
    }
    var autoSort by remember { mutableStateOf(initial?.autoSort ?: AutoSort.NONE) }
    var ignoreText by remember { mutableStateOf(initial?.ignore?.joinToString(", ").orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.palette.surface,
        title = {
            Text(
                if (initial == null) "Aturan Backup Baru" else "Ubah Aturan Backup",
                color = t.palette.text,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
            )
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Nama aturan (opsional)") },
                    placeholder = { Text("Contoh: Kamera → Google Drive") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Sumber (Lokal atau Cloud)", color = t.palette.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                ProviderRow(srcProvider) { srcProvider = it }
                OutlinedTextField(
                    value = srcRoot,
                    onValueChange = { srcRoot = it },
                    label = { Text("Folder sumber") },
                    placeholder = { Text("DCIM/Camera atau channelId/folder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Tujuan Backup (Cross-Cloud didukung)", color = t.palette.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                ProviderRow(dstProvider) {
                    dstProvider = it
                    if (it == ProviderId.TELEGRAM && settings.cloudChatId != 0L && !dstRoot.startsWith(settings.cloudChatId.toString())) {
                        dstRoot = "${settings.cloudChatId}/Backup"
                    }
                }
                OutlinedTextField(
                    value = dstRoot,
                    onValueChange = { dstRoot = it },
                    label = { Text("Folder / Channel tujuan") },
                    placeholder = { Text("NexoraBackup atau channelId/subfolder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Mode Penataan Folder", color = t.palette.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                AutoSort.entries.forEach { mode ->
                    val sel = autoSort == mode
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) t.accent.copy(alpha = 0.16f) else t.palette.muted.copy(alpha = 0.08f))
                            .border(1.dp, if (sel) t.accent else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable { autoSort = mode }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(mode.label, color = t.palette.text, fontSize = 12.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
                OutlinedTextField(
                    value = ignoreText,
                    onValueChange = { ignoreText = it },
                    label = { Text("Ignore list tambahan (pisahkan koma)") },
                    placeholder = { Text("*.bak, WhatsApp Stickers, secret") },
                    supportingText = { Text("Default selalu aktif: .nomedia, .thumbnails, cache, temp, *.tmp, *.part") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            PrimaryButton(
                text = "Simpan",
                onClick = {
                    val extras = ignoreText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    val cleanSrc = runCatching { normalizePath(srcRoot) }.getOrDefault(srcRoot.trim('/'))
                    val cleanDst = runCatching { normalizePath(dstRoot) }.getOrDefault(dstRoot.trim('/'))
                    onSave(
                        FolderMappingRule(
                            id = initial?.id ?: EngineStore.newRuleId(),
                            enabled = initial?.enabled ?: true,
                            source = EndpointRef(srcProvider, cleanSrc),
                            target = EndpointRef(dstProvider, cleanDst),
                            autoSort = autoSort,
                            ignore = extras,
                            label = label.trim(),
                        ),
                    )
                },
                modifier = Modifier.testTag("save_folder_rule_button"),
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal", color = t.palette.muted) }
        },
    )
}

@Composable
private fun ProviderRow(selected: ProviderId, onSelect: (ProviderId) -> Unit) {
    val t = Nx.tokens
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProviderId.entries.forEach { p ->
            val sel = selected == p
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(if (sel) t.accent else t.palette.muted.copy(alpha = 0.12f))
                    .clickable { onSelect(p) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(p.label, color = if (sel) Color.White else t.palette.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
