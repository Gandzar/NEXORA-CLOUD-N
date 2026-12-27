package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Upload
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.backup.AutoBackup
import com.nexoracloud.app.data.backup.BackupCodec
import com.nexoracloud.app.data.backup.BackupImportPreview
import com.nexoracloud.app.data.backup.BackupLedger
import com.nexoracloud.app.data.backup.BackupManager
import com.nexoracloud.app.data.backup.ExternalBackupStorage
import com.nexoracloud.app.ui.components.BackupDecryptPasswordDialog
import com.nexoracloud.app.ui.components.BackupExportChoiceDialog
import com.nexoracloud.app.ui.components.BackupImportConfirmDialog
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.isEncryptedBackupJson
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Nx.tokens.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Nx.tokens.palette.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private val BackupTargets = listOf(
    SettingsStore.PROVIDER_TELEGRAM to "Telegram",
    SettingsStore.PROVIDER_GDRIVE to "Drive",
    SettingsStore.PROVIDER_GITHUB to "GitHub",
    SettingsStore.PROVIDER_WEBDAV to "WebDAV",
    SettingsStore.PROVIDER_FTP to "FTP/SFTP",
    SettingsStore.PROVIDER_S3 to "S3/R2",
    SettingsStore.PROVIDER_DROPBOX to "Dropbox",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenFolderRules: () -> Unit = {},
    onOpenCrossFolder: () -> Unit = {},
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // ---- Ekspor / impor konfigurasi ----
    var withSecrets by remember { mutableStateOf(true) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportToExternalFolder by remember { mutableStateOf(false) }
    var pendingExportPass by remember { mutableStateOf("") }
    var pendingEncryptedImportRaw by remember { mutableStateOf<String?>(null) }
    var importDecryptError by remember { mutableStateOf<String?>(null) }
    var pendingConfirmImport by remember { mutableStateOf<Pair<JSONObject, BackupImportPreview>?>(null) }
    var externalFolderTick by remember { mutableStateOf(0) }

    // ---- Auto-backup ----
    var enabled by remember { mutableStateOf(settings.bool("ab_enabled")) }
    var hours by remember { mutableStateOf(settings.int("ab_hours", 12)) }
    var wifi by remember { mutableStateOf(settings.bool("ab_wifi", true)) }
    var charging by remember { mutableStateOf(settings.bool("ab_charging")) }
    var target by remember { mutableStateOf(settings.str("ab_target", "telegram")) }
    var pendingTargetConfirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmManualRun by remember { mutableStateOf(false) }
    var prefix by remember { mutableStateOf(settings.str("upload_prefix", "Cadangan")) }
    var buckets by remember { mutableStateOf<List<String>>(emptyList()) }
    var chosen by remember { mutableStateOf(settings.strSet("ab_buckets")) }
    val ledger = remember { BackupLedger(ctx) }
    val lastRun = settings.long("ab_last_run")

    fun commit() {
        settings.put("ab_enabled", enabled); settings.put("ab_hours", hours); settings.put("ab_wifi", wifi); settings.put("ab_charging", charging)
        settings.put("ab_target", target); settings.put("upload_prefix", prefix.trim().ifEmpty { "Cadangan" }); settings.putStrSet("ab_buckets", chosen)
        AutoBackup.apply(ctx, settings)
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val pass = pendingExportPass
        pendingExportPass = ""
        if (uri != null) scope.launch {
            try {
                val text = withContext(Dispatchers.Default) { BackupCodec.encode(BackupManager.build(settings, withSecrets), pass) }
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
                Graph.log.ok("Ekspor konfigurasi ${if (pass.isNotBlank()) "terenkripsi AES-256" else "JSON standar"} selesai")
                Toast.makeText(ctx, "Cadangan konfigurasi tersimpan", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "Gagal mengekspor", Toast.LENGTH_LONG).show()
            }
        }
    }

    val externalFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val label = ExternalBackupStorage.persistFolderPermission(ctx, uri)
            settings.setExternalBackupTree(uri.toString(), label)
            externalFolderTick++
            Toast.makeText(ctx, "Folder backup eksternal disimpan: $label", Toast.LENGTH_SHORT).show()
        }
    }

    suspend fun writeExternalBackup(password: String) {
        val json = withContext(Dispatchers.Default) {
            BackupCodec.encode(BackupManager.build(settings, withSecrets), password)
        }
        val fileName = ExternalBackupStorage.defaultBackupFileName(password.isNotBlank())
        withContext(Dispatchers.IO) {
            ExternalBackupStorage.writeBackupJson(ctx, settings.backupTreeUri, fileName, json)
        }.onSuccess { savedName ->
            settings.markExternalBackupSaved()
            Graph.log.ok("Backup eksternal tersimpan: $savedName (${settings.backupTreeLabel})")
            Toast.makeText(ctx, "Backup tersimpan ke folder eksternal: $savedName", Toast.LENGTH_LONG).show()
        }.onFailure { err ->
            Toast.makeText(ctx, err.message ?: "Gagal menyimpan ke folder eksternal", Toast.LENGTH_LONG).show()
        }
    }

    suspend fun previewDecodedBackup(rawText: String, password: String) {
        val obj = withContext(Dispatchers.Default) { BackupCodec.decode(rawText, password) }
        val preview = withContext(Dispatchers.Default) { BackupManager.inspectPreview(obj) }
        if (!preview.isRecognized) {
            Toast.makeText(ctx, "Tidak ada data yang dikenali di file ini.", Toast.LENGTH_LONG).show()
        } else {
            pendingConfirmImport = obj to preview
        }
    }

    fun applyConfirmedBackup(obj: JSONObject, replaceAll: Boolean) {
        val msg = BackupManager.apply(settings, obj, replaceAll = replaceAll)
        target = settings.str("ab_target", "telegram")
        enabled = settings.bool("ab_enabled")
        hours = settings.int("ab_hours", 12)
        wifi = settings.bool("ab_wifi", true)
        charging = settings.bool("ab_charging")
        prefix = settings.str("upload_prefix", "Cadangan")
        chosen = settings.strSet("ab_buckets")
        Graph.log.ok(msg)
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        AutoBackup.apply(ctx, settings)
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "" }
                if (isEncryptedBackupJson(text)) {
                    pendingEncryptedImportRaw = text
                    importDecryptError = null
                } else {
                    previewDecodedBackup(text, "")
                }
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "Gagal memulihkan", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        buckets = runCatching { MediaRepository.load(ctx).groupingBy { it.bucket }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }.getOrDefault(emptyList())
    }

    val scrollState = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        PinnedScreenHeader("Data & Cadangan", onBack, scrolled = scrollState.value > 6)
        Column(
            Modifier
                .weight(1f)
                .clipToBounds()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card("Engine Backup & Sinkronisasi Folder") {
                Text(
                    "Mirroring 1:1, Smart Folder Mapping, Auto-Sort (Tipe / YYYY-MM), Dry-Run Preview, Restore 3 opsi, dan deteksi beda folder lintas cloud.",
                    color = t.palette.muted,
                    fontSize = 12.sp,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = "Aturan Folder",
                        onClick = onOpenFolderRules,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("backup_open_folder_rules"),
                    )
                    PrimaryButton(
                        text = "Beda Folder",
                        onClick = onOpenCrossFolder,
                        tonal = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("backup_open_cross_folder"),
                    )
                }
            }
            Card("Auto-backup foto & video") {
                SwitchRow("Aktifkan auto-backup", enabled) { enabled = it; commit() }
                Text("Tujuan Cadangan (Cloud & Protokol)", color = t.palette.muted, fontSize = 12.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BackupTargets.forEach { (id, label) ->
                        val sel = target == id
                        val isConn = settings.isProviderConnected(id)
                        Row(
                            Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(CircleShape)
                                .background(if (sel) t.accent else t.accent.copy(alpha = 0.12f))
                                .pressable {
                                    if (target != id) pendingTargetConfirm = id to label
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("backup_target_$id"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (isConn) Color(0xFF10B981) else t.palette.muted.copy(alpha = 0.5f))
                                    .padding(3.5.dp),
                            )
                            Text(label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
                Text("Jalankan setiap $hours jam", color = t.palette.text, fontWeight = FontWeight.SemiBold)
                Slider(value = hours.toFloat(), onValueChange = { hours = it.roundToInt() }, onValueChangeFinished = { commit() }, valueRange = 1f..24f, steps = 22)
                SwitchRow("Hanya saat Wi-Fi", wifi) { wifi = it; commit() }
                SwitchRow("Hanya saat mengisi daya", charging) { charging = it; commit() }
                GlassField(prefix, { prefix = it }, "Folder awalan (mis. Cadangan)")
                if (buckets.isNotEmpty()) {
                    Text(if (chosen.isEmpty()) "Album: semua" else "Album: ${chosen.size} dipilih", color = t.palette.muted, fontSize = 12.sp)
                    buckets.take(40).forEach { b ->
                        val sel = b in chosen
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (sel) t.accent.copy(alpha = 0.16f) else Color.Transparent)
                                .pressable { chosen = if (sel) chosen - b else chosen + b; commit() }.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) { Text(b, color = t.palette.text, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.weight(1f)); if (sel) Text("✓", color = t.accent, fontWeight = FontWeight.Bold) }
                    }
                }
                Text(
                    "Terakhir: ${if (lastRun > 0) DateFormat.getDateTimeInstance().format(Date(lastRun)) else "belum pernah"}" +
                        "  •  tercatat ${ledger.count(target)} berkas",
                    color = t.palette.muted, fontSize = 12.sp,
                )
                PrimaryButton(
                    text = "Cadangkan sekarang ke ${BackupTargets.firstOrNull { it.first == target }?.second ?: target}",
                    onClick = { confirmManualRun = true },
                    tonal = true,
                    modifier = Modifier.testTag("backup_run_now_btn"),
                )
                PrimaryButton("Reset catatan (unggah ulang semua)", { ledger.reset(target); Toast.makeText(ctx, "Catatan $target dihapus", Toast.LENGTH_SHORT).show() }, tonal = true)
            }

            Card("Cadangan konfigurasi (.json / .nexora)") {
                val folderConfigured = settings.backupTreeUri.isNotBlank()
                val folderWritable = remember(settings.backupTreeUri, externalFolderTick) {
                    ExternalBackupStorage.isFolderWritable(ctx, settings.backupTreeUri)
                }
                val lastExt = settings.backupLastExternalMs

                Text(
                    "Ekspor menyeluruh seluruh kredensial & multi-akun (Telegram API ID/Hash/Bot/Akun, Google Drive, GitHub, WebDAV, FTP/SFTP, S3/R2 & Dropbox) dengan enkripsi AES-256-GCM.",
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                )
                SwitchRow("Sertakan rahasia (Token, App Password, Key S3/FTP)", withSecrets) { withSecrets = it }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = "Ekspor File",
                        onClick = {
                            exportToExternalFolder = false
                            showExportDialog = true
                        },
                        icon = Icons.Rounded.Upload,
                        modifier = Modifier.weight(1f).testTag("backup_export_btn"),
                    )
                    PrimaryButton(
                        text = "Pulihkan",
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        tonal = true,
                        icon = Icons.Rounded.Download,
                        modifier = Modifier.weight(0.9f).testTag("backup_import_btn"),
                    )
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(t.palette.surface.copy(alpha = 0.48f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "Folder Backup Eksternal (Luar Data Aplikasi)",
                        color = t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                    Text(
                        if (!folderConfigured) "Belum dipilih. Simpan cadangan ke Downloads/Documents agar tetap aman meski aplikasi dihapus atau di-update."
                        else if (folderWritable) "Aktif: ${settings.backupTreeLabel.ifBlank { "Folder Terpilih" }}" +
                            if (lastExt > 0L) "  •  Terakhir: ${DateFormat.getDateTimeInstance().format(Date(lastExt))}" else ""
                        else "Izin folder '${settings.backupTreeLabel}' kadaluarsa. Silakan pilih ulang folder.",
                        color = if (folderConfigured && !folderWritable) Color(0xFFF59E0B) else t.palette.muted,
                        fontSize = 11.5.sp,
                        lineHeight = 15.5.sp,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = if (folderConfigured) "Ganti Folder" else "Pilih Folder Eksternal",
                            onClick = { externalFolderLauncher.launch(null) },
                            tonal = true,
                            icon = if (folderConfigured) Icons.Rounded.FolderOpen else Icons.Rounded.CreateNewFolder,
                            modifier = Modifier.weight(1f).testTag("backup_pick_external_folder_btn"),
                        )
                        if (folderConfigured && folderWritable) {
                            PrimaryButton(
                                text = "Simpan ke Folder",
                                onClick = {
                                    exportToExternalFolder = true
                                    showExportDialog = true
                                },
                                icon = Icons.Rounded.Save,
                                modifier = Modifier.weight(1.05f).testTag("backup_save_external_folder_btn"),
                            )
                        }
                    }
                    if (folderConfigured) {
                        TextButton(
                            onClick = {
                                settings.clearExternalBackupTree()
                                externalFolderTick++
                                Toast.makeText(ctx, "Tautan folder eksternal dihapus", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("backup_clear_external_folder_btn"),
                        ) {
                            Text("Lepas Tautan Folder Eksternal", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    pendingTargetConfirm?.let { (id, label) ->
        val ready = settings.isProviderConnected(id)
        AlertDialog(
            onDismissRequest = { pendingTargetConfirm = null },
            title = { Text("Ubah Tujuan Cadangan ke $label?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (ready) "Auto-Backup dan cadangan manual akan mengirim berkas baru ke tujuan $label."
                    else "Sesi $label belum terhubung penuh. Tetap atur $label sebagai tujuan cadangan sekarang? Pastikan Anda melengkapi login di menu Orbit sebelum menjalankan backup.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        target = id
                        commit()
                        pendingTargetConfirm = null
                        Toast.makeText(ctx, "Tujuan cadangan diatur ke $label", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("Ya, Gunakan $label", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingTargetConfirm = null }) { Text("Batal") }
            },
        )
    }

    if (confirmManualRun) {
        val label = BackupTargets.firstOrNull { it.first == target }?.second ?: target
        AlertDialog(
            onDismissRequest = { confirmManualRun = false },
            title = { Text("Jalankan Cadangan Manual?", fontWeight = FontWeight.ExtraBold) },
            text = { Text("Media perangkat yang belum terunggah akan dicadangkan sekarang ke $label (folder \"$prefix\").") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmManualRun = false
                        commit()
                        AutoBackup.runNow(ctx)
                        Toast.makeText(ctx, "Cadangan ke $label dimulai di latar belakang", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("Mulai Cadangkan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmManualRun = false }) { Text("Batal") }
            },
        )
    }

    if (showExportDialog) {
        BackupExportChoiceDialog(
            onDismiss = {
                showExportDialog = false
                exportToExternalFolder = false
            },
            onExportEncrypted = { pass ->
                val toFolder = exportToExternalFolder
                showExportDialog = false
                exportToExternalFolder = false
                if (toFolder) {
                    scope.launch { writeExternalBackup(pass) }
                } else {
                    pendingExportPass = pass
                    exportLauncher.launch("nexora-config-encrypted-${System.currentTimeMillis()}.json")
                }
            },
            onExportPlain = {
                val toFolder = exportToExternalFolder
                showExportDialog = false
                exportToExternalFolder = false
                if (toFolder) {
                    scope.launch { writeExternalBackup("") }
                } else {
                    pendingExportPass = ""
                    exportLauncher.launch("nexora-config-${System.currentTimeMillis()}.json")
                }
            },
        )
    }

    pendingEncryptedImportRaw?.let { raw ->
        BackupDecryptPasswordDialog(
            errorText = importDecryptError,
            onDismiss = {
                pendingEncryptedImportRaw = null
                importDecryptError = null
            },
            onDecrypt = { pass ->
                scope.launch {
                    runCatching { previewDecodedBackup(raw, pass) }
                        .onSuccess {
                            pendingEncryptedImportRaw = null
                            importDecryptError = null
                        }.onFailure { e ->
                            importDecryptError = e.message ?: "Password dekripsi salah"
                        }
                }
            },
        )
    }

    pendingConfirmImport?.let { (obj, preview) ->
        BackupImportConfirmDialog(
            preview = preview,
            onDismiss = { pendingConfirmImport = null },
            onConfirm = { replaceAll ->
                pendingConfirmImport = null
                applyConfirmedBackup(obj, replaceAll)
            },
        )
    }
}
