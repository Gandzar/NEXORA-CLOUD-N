package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.nexoracloud.app.util.AppIdentityManager
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.backup.AutoBackup
import com.nexoracloud.app.data.backup.BackupCodec
import com.nexoracloud.app.data.backup.BackupManager
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.GitHubAuthManager
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.ui.components.BackupDecryptPasswordDialog
import com.nexoracloud.app.ui.components.BackupExportChoiceDialog
import com.nexoracloud.app.ui.components.CloudStatusPill
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SaveSessionSwitchRow
import com.nexoracloud.app.ui.components.groupShape
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.BatteryOptimizationHelper
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material3.Switch
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nexoracloud.app.data.SettingsCategory
import com.nexoracloud.app.data.backup.BackupImportPreview
import com.nexoracloud.app.data.backup.ExternalBackupStorage
import com.nexoracloud.app.ui.components.BackupImportConfirmDialog
import com.nexoracloud.app.ui.components.GlassField
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RestartAlt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit) {
    val t = Nx.tokens
    Row(
        Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassSurface(Modifier.size(48.dp), shape = CircleShape, strong = true, onClick = onBack) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = t.palette.text)
            }
        }
        Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
    }
}

/** Header tetap di atas area gulir dengan latar kaca buram & inset status bar aman. */
@Composable
fun PinnedScreenHeader(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    scrolled: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val t = Nx.tokens
    Column(
        Modifier
            .fillMaxWidth()
            .background(t.palette.bg.copy(alpha = if (t.perf.glassEffects) 0.88f else 0.98f))
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSurface(
                Modifier.size(48.dp).testTag("header_back_button"),
                shape = CircleShape,
                strong = true,
                onClick = onBack,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = t.palette.text)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    maxLines = 1,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                    )
                }
            }
            actions()
        }
        if (scrolled) {
            HorizontalDivider(color = t.palette.muted.copy(alpha = 0.16f))
        }
    }
}

@Composable
private fun Section(title: String, hint: String? = null) {
    Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 16.dp, bottom = 8.dp)) {
        Text(title, color = Nx.tokens.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (!hint.isNullOrBlank()) {
            Text(hint, color = Nx.tokens.palette.muted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onRoute: (String) -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    hoistedSearchQuery: String? = null,
    onHoistedSearchQueryChange: ((String) -> Unit)? = null,
    hoistedExpandedCategory: SettingsCategory? = null,
    hasHoistedExpandedCategory: Boolean = false,
    onHoistedExpandedCategoryChange: ((SettingsCategory?) -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val tgAuth by Graph.td.auth.collectAsState()
    var confirmWipe by remember { mutableStateOf(false) }
    var confirmClearSessions by remember { mutableStateOf(false) }
    var wiping by remember { mutableStateOf(false) }
    var batteryIgnored by remember { mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)) }
    val isMiui = remember { BatteryOptimizationHelper.isMiuiOrHyperOs(ctx) }
    var showBatteryBanner by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED)) }
    var bgAntiKill by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL)) }
    var ramHud by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.DEBUG_RAM_HUD)) }
    var floatingDebug by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON)) }
    var saveSessionGlobal by remember { mutableStateOf(settings.isSaveSessionGlobal()) }
    var localSearchQuery by remember { mutableStateOf("") }
    var localExpandedCategory by remember { mutableStateOf<SettingsCategory?>(SettingsCategory.MODE) }
    val searchQuery = hoistedSearchQuery ?: localSearchQuery
    val setSearchQuery: (String) -> Unit = { q ->
        if (onHoistedSearchQueryChange != null) onHoistedSearchQueryChange(q) else localSearchQuery = q
    }
    val expandedCategory = if (hasHoistedExpandedCategory) hoistedExpandedCategory else localExpandedCategory
    val setExpandedCategory: (SettingsCategory?) -> Unit = { cat ->
        if (hasHoistedExpandedCategory && onHoistedExpandedCategoryChange != null) {
            onHoistedExpandedCategoryChange(cat)
        } else {
            localExpandedCategory = cat
        }
    }
    var showSantaiSetup by remember { mutableStateOf(false) }
    var confirmResetAll by remember { mutableStateOf(false) }
    var pendingResetCategory by remember { mutableStateOf<SettingsCategory?>(null) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                batteryIgnored = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    var showExportDialog by remember { mutableStateOf(false) }
    var exportToExternalFolder by remember { mutableStateOf(false) }
    var pendingExportPass by remember { mutableStateOf("") }
    var pendingEncryptedImportRaw by remember { mutableStateOf<String?>(null) }
    var importDecryptError by remember { mutableStateOf<String?>(null) }
    var pendingConfirmImport by remember { mutableStateOf<Pair<JSONObject, BackupImportPreview>?>(null) }
    var externalFolderTick by remember { mutableStateOf(0) }

    val saveConfigLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val pass = pendingExportPass
        pendingExportPass = ""
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = withContext(Dispatchers.Default) {
                        BackupCodec.encode(BackupManager.build(settings, includeSecrets = true), pass)
                    }
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    }
                }.onSuccess {
                    Graph.log.ok("Konfigurasi ${if (pass.isNotBlank()) "terenkripsi" else "JSON standar"} disimpan")
                    Toast.makeText(ctx, "Konfigurasi tersimpan ke .json", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(ctx, "Gagal menyimpan: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val externalFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val label = ExternalBackupStorage.persistFolderPermission(ctx, uri)
            settings.setExternalBackupTree(uri.toString(), label)
            externalFolderTick++
            Toast.makeText(ctx, "Folder backup eksternal dipilih: $label", Toast.LENGTH_SHORT).show()
        }
    }

    suspend fun writeExternalBackup(pass: String) {
        val json = withContext(Dispatchers.Default) {
            BackupCodec.encode(BackupManager.build(settings, includeSecrets = true), pass)
        }
        val fileName = ExternalBackupStorage.defaultBackupFileName(pass.isNotBlank())
        withContext(Dispatchers.IO) {
            ExternalBackupStorage.writeBackupJson(ctx, settings.backupTreeUri, fileName, json)
        }.onSuccess { savedName ->
            settings.markExternalBackupSaved()
            Graph.log.ok("Backup konfigurasi eksternal tersimpan: $savedName (${settings.backupTreeLabel})")
            Toast.makeText(ctx, "Tersimpan ke folder eksternal: $savedName", Toast.LENGTH_LONG).show()
        }.onFailure { err ->
            Toast.makeText(ctx, "Gagal menulis ke folder eksternal: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    suspend fun previewBackupJson(raw: String, pass: String) {
        val obj = withContext(Dispatchers.Default) { BackupCodec.decode(raw, pass) }
        val preview = withContext(Dispatchers.Default) { BackupManager.inspectPreview(obj) }
        if (!preview.isRecognized) {
            Toast.makeText(ctx, "Tidak ada data yang dikenali di file ini.", Toast.LENGTH_LONG).show()
        } else {
            pendingConfirmImport = obj to preview
        }
    }

    fun applyConfirmedBackup(obj: JSONObject, replaceAll: Boolean) {
        val msg = BackupManager.apply(settings, obj, replaceAll = replaceAll)
        AutoBackup.apply(ctx, settings)
        bgAntiKill = settings.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL)
        showBatteryBanner = settings.featureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED)
        ramHud = settings.featureEnabled(FeatureSwitches.DEBUG_RAM_HUD)
        floatingDebug = settings.featureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON)
        saveSessionGlobal = settings.isSaveSessionGlobal()
        Graph.log.ok(msg)
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    val restoreConfigLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                    }
                    if (com.nexoracloud.app.ui.components.isEncryptedBackupJson(raw)) {
                        pendingEncryptedImportRaw = raw
                        importDecryptError = null
                    } else {
                        previewBackupJson(raw, "")
                    }
                }.onFailure {
                    Toast.makeText(ctx, "Gagal memulihkan: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val verName = settings.appVersionName
    val verCode = settings.appVersionCode
    val gridMode = settings.settingsGridMode

    val cloudSessionsContent: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SaveSessionSwitchRow(
                label = "Simpan Sesi Cloud (Global)",
                subtitle = if (saveSessionGlobal) "Aktif (Default) — sesi tersimpan terenkripsi per layanan."
                else "Nonaktif — semua layanan hanya memakai memori RAM hingga app ditutup.",
                checked = saveSessionGlobal,
                testTag = "settings_save_session_global",
                onCheckedChange = {
                    saveSessionGlobal = it
                    settings.setSaveSessionGlobal(it)
                },
            )
            val sessionStates by com.nexoracloud.app.data.cloud.CloudSessionValidator.states.collectAsState()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CloudStatusPill(connected = tgAuth.ready, label = "Telegram", sessionState = sessionStates[SettingsStore.PROVIDER_TELEGRAM])
                CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE), label = "Drive", sessionState = sessionStates[SettingsStore.PROVIDER_GDRIVE])
                CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB), label = "GitHub", sessionState = sessionStates[SettingsStore.PROVIDER_GITHUB])
                CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV), label = "WebDAV", sessionState = sessionStates[SettingsStore.PROVIDER_WEBDAV])
                CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_FTP), label = "FTP/SFTP", sessionState = sessionStates[SettingsStore.PROVIDER_FTP])
                CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_S3), label = "S3/R2", sessionState = sessionStates[SettingsStore.PROVIDER_S3])
                CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX), label = "Dropbox", sessionState = sessionStates[SettingsStore.PROVIDER_DROPBOX])
            }
            PrimaryButton(
                text = "Hapus Semua Sesi Cloud",
                onClick = { confirmClearSessions = true },
                tonal = true,
                icon = Icons.AutoMirrored.Rounded.Logout,
                modifier = Modifier.testTag("settings_clear_all_sessions_btn"),
            )
        }
    }

    val dataConfigContent: @Composable () -> Unit = {
        val folderConfigured = settings.backupTreeUri.isNotBlank()
        val folderWritable = remember(settings.backupTreeUri, externalFolderTick) {
            ExternalBackupStorage.isFolderWritable(ctx, settings.backupTreeUri)
        }
        val lastExt = settings.backupLastExternalMs

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Data & Konfigurasi Lokal",
                color = t.accent,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(
                    text = "Simpan Konfigurasi",
                    onClick = {
                        exportToExternalFolder = false
                        showExportDialog = true
                    },
                    modifier = Modifier.weight(1f).testTag("settings_save_config"),
                    icon = Icons.Rounded.Save,
                )
                PrimaryButton(
                    text = "Pulihkan",
                    onClick = { restoreConfigLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier = Modifier.weight(0.75f).testTag("settings_restore_config"),
                    tonal = true,
                    icon = Icons.Rounded.Download,
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(t.palette.surface.copy(alpha = 0.45f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "Folder Backup Eksternal (SAF)",
                    color = t.palette.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                )
                Text(
                    if (!folderConfigured) "Simpan JSON langsung ke folder eksternal pilihan Anda (Downloads/Documents) di luar folder data app."
                    else if (folderWritable) "Folder: ${settings.backupTreeLabel.ifBlank { "Folder Eksternal" }}" +
                        if (lastExt > 0L) "  •  Terakhir: ${DateFormat.getDateTimeInstance().format(Date(lastExt))}" else ""
                    else "Izin folder '${settings.backupTreeLabel}' perlu diperbarui.",
                    color = if (folderConfigured && !folderWritable) Color(0xFFF59E0B) else t.palette.muted,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = if (folderConfigured) "Ganti Folder" else "Pilih Folder Eksternal",
                        onClick = { externalFolderLauncher.launch(null) },
                        modifier = Modifier.weight(1f).testTag("settings_pick_external_folder"),
                        tonal = true,
                        icon = if (folderConfigured) Icons.Rounded.FolderOpen else Icons.Rounded.CreateNewFolder,
                    )
                    if (folderConfigured && folderWritable) {
                        PrimaryButton(
                            text = "Backup ke Folder",
                            onClick = {
                                exportToExternalFolder = true
                                showExportDialog = true
                            },
                            modifier = Modifier.weight(1f).testTag("settings_save_external_backup"),
                            icon = Icons.Rounded.Save,
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                    .pressable(enabled = !wiping) { confirmWipe = true }
                    .testTag("settings_wipe_data"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.DeleteForever, "Buang Data", tint = Color(0xFFEF4444), modifier = Modifier.size(20.dp))
                Text(
                    if (wiping) "Membersihkan data…" else "Buang Data (Reset Lokal Total)",
                    color = Color(0xFFEF4444),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                "Keterangan: 'Simpan Konfigurasi' & 'Backup ke Folder' mencadangkan seluruh kredensial Telegram, Drive, GitHub, WebDAV, FTP, S3 & Dropbox dalam satu file JSON. 'Buang Data' membersihkan cache, sesi cloud & indeks lokal tanpa menghapus media asli di server cloud Anda.",
                color = t.palette.muted,
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp,
            )
        }
    }

    val matchingCategories = remember(searchQuery) {
        SettingsCategory.entries.filter { categoryMatchesQuery(it, searchQuery) }
    }
    val totalItemsCount = remember {
        SettingsCategory.entries.sumOf { settingsCategoryItemCount(it) }
    }

    Column(Modifier.fillMaxSize()) {
        PinnedScreenHeader(
            title = "Pengaturan",
            onBack = onBack,
            scrolled = scrollState.value > 6,
        )
        Column(
            Modifier
                .weight(1f)
                .clipToBounds()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(top = 6.dp, bottom = 28.dp),
        ) {
            val activeIcon = AppIdentityManager.iconOption(settings.str(SettingsStore.KEY_APP_ICON_ID, AppIdentityManager.DEFAULT_ICON_ID))
            val effectiveName = AppIdentityManager.effectiveAppName(settings)
            val effectiveTagline = AppIdentityManager.effectiveTagline(settings)
            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(activeIcon.previewRes),
                        contentDescription = "Ikon aplikasi $effectiveName",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(80.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .border(2.dp, t.accent.copy(alpha = 0.45f), RoundedCornerShape(24.dp)),
                    )
                    Text(effectiveName, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, modifier = Modifier.padding(top = 10.dp))
                    Text(effectiveTagline, color = t.palette.muted, fontSize = 12.5.sp)
                    Row(
                        Modifier
                            .padding(top = 6.dp)
                            .clip(CircleShape)
                            .background(t.accent.copy(alpha = 0.16f))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            "v$verName • Build $verCode • 7 Kategori ($totalItemsCount)",
                            color = t.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                        )
                    }
                }
            }

            val hasHealthErrors = remember { com.nexoracloud.app.data.AppHealthLogger.hasErrors(ctx) }
            if (hasHealthErrors) {
                GlassSurface(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    shape = RoundedCornerShape(16.dp),
                    strong = true,
                    onClick = { onRoute("health_logs") }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.BugReport, null, tint = MaterialTheme.colorScheme.error)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Peringatan Diagnostik Modul", fontWeight = FontWeight.Bold, color = t.palette.text, fontSize = 14.sp)
                            Text("Ditemukan error saat inisialisasi startup modul.", color = t.palette.muted, fontSize = 12.sp)
                        }
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.error) {
                            Text(
                                text = "!",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                color = MaterialTheme.colorScheme.onError,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            } else {
                PrimaryButton(
                    text = "Log Error & Diagnostik Modul",
                    onClick = { onRoute("health_logs") },
                    tonal = true,
                    icon = Icons.Rounded.BugReport,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
            }

            Section(
                "7 Kategori Terpadu",
                "Seluruh menu & sakelar kini dikelompokkan rapi tanpa duplikasi. Mematikan fitur tidak menghapus data Anda.",
            )
            Row(
                Modifier.fillMaxWidth().padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Tata letak Setelan",
                    color = t.palette.text,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                )
                SettingsLayoutToggle(
                    gridMode = gridMode,
                    onChange = { settings.setSettingsGridMode(it) },
                )
            }
            GlassField(
                value = searchQuery,
                onValueChange = setSearchQuery,
                label = "Cari pengaturan atau menu…",
                modifier = Modifier.padding(bottom = 12.dp).testTag("settings_search_input"),
            )

            if (showBatteryBanner && !batteryIgnored) {
                val accentColor = Color(0xFFF59E0B)
                GlassSurface(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                        .testTag("settings_battery_banner"),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier.size(38.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.BatteryAlert, contentDescription = null, tint = accentColor)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Optimasi Baterai Masih Aktif",
                                    color = t.palette.text,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                )
                                Text(
                                    "Abaikan agar transfer latar belakang tidak diputus sistem.",
                                    color = t.palette.muted,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = "Abai Optimasi",
                                onClick = { BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(ctx) },
                                modifier = Modifier.weight(1f).testTag("settings_ignore_battery_btn"),
                            )
                            PrimaryButton(
                                text = if (isMiui) "Autostart MIUI" else "Izin Latar",
                                onClick = { BatteryOptimizationHelper.openMiuiAutostartSettings(ctx) },
                                tonal = true,
                                modifier = Modifier.weight(1f).testTag("settings_miui_autostart_btn"),
                            )
                        }
                    }
                }
            }

            if (matchingCategories.isEmpty()) {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("Tidak ada menu yang cocok", color = t.palette.text, fontWeight = FontWeight.Bold)
                        Text("Coba kata kunci lain seperti Telegram, Grid, Orbit, atau Debug.", color = t.palette.muted, fontSize = 12.sp)
                    }
                }
            } else if (!gridMode) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    matchingCategories.forEach { cat ->
                        SettingsCategoryCard(
                            category = cat,
                            expanded = expandedCategory == cat,
                            query = searchQuery,
                            gridMode = false,
                            settings = settings,
                            onToggleExpand = {
                                setExpandedCategory(if (expandedCategory == cat) null else cat)
                            },
                            onResetCategory = { pendingResetCategory = cat },
                            onRoute = onRoute,
                            onFlagsChange = { settings.updateAppFlags(it) },
                            onRequestSantaiSetup = { showSantaiSetup = true },
                            ramHud = ramHud,
                            onRamHudChange = { ramHud = it },
                            floatingDebug = floatingDebug,
                            onFloatingDebugChange = { floatingDebug = it },
                            bgAntiKill = bgAntiKill,
                            onBgAntiKillChange = { bgAntiKill = it },
                            cloudSessionsContent = cloudSessionsContent,
                            dataConfigContent = dataConfigContent,
                        )
                    }
                }
            } else {
                val forceExpand = searchQuery.trim().isNotEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    matchingCategories.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { cat ->
                                val isOpen = expandedCategory == cat || forceExpand
                                SettingsCategoryGridTile(
                                    category = cat,
                                    expanded = isOpen,
                                    onClick = {
                                        setExpandedCategory(if (expandedCategory == cat) null else cat)
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        val openInRow = pair.filter { expandedCategory == it || forceExpand }
                        openInRow.forEach { openCat ->
                            AnimatedVisibility(visible = true) {
                                GlassSurface(
                                    Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    strong = true,
                                ) {
                                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(categoryIcon(openCat), null, tint = t.accent, modifier = Modifier.size(19.dp))
                                            Text(
                                                openCat.title,
                                                color = t.palette.text,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 15.sp,
                                                modifier = Modifier.weight(1f),
                                            )
                                            CategoryCountBadge(count = settingsCategoryItemCount(openCat), highlighted = true)
                                        }
                                        SettingsCategoryBody(
                                            category = openCat,
                                            gridMode = true,
                                            settings = settings,
                                            onResetCategory = { pendingResetCategory = openCat },
                                            onRoute = onRoute,
                                            onFlagsChange = { settings.updateAppFlags(it) },
                                            onRequestSantaiSetup = { showSantaiSetup = true },
                                            ramHud = ramHud,
                                            onRamHudChange = { ramHud = it },
                                            floatingDebug = floatingDebug,
                                            onFloatingDebugChange = { floatingDebug = it },
                                            bgAntiKill = bgAntiKill,
                                            onBgAntiKillChange = { bgAntiKill = it },
                                            cloudSessionsContent = cloudSessionsContent,
                                            dataConfigContent = dataConfigContent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            PrimaryButton(
                text = "Reset Semua Pengaturan (Data Aman)",
                onClick = { confirmResetAll = true },
                tonal = true,
                icon = Icons.Rounded.RestartAlt,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).testTag("settings_reset_all_prefs"),
            )
            Spacer(Modifier.heightIn(min = 6.dp))
        }
    }

    if (confirmClearSessions) {
        AlertDialog(
            onDismissRequest = { if (!wiping) confirmClearSessions = false },
            title = { Text("Hapus Semua Sesi Cloud?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "Seluruh sesi login, token, dan kredensial Telegram, Google Drive, GitHub, WebDAV, FTP/SFTP, S3/R2, dan Dropbox di perangkat ini akan dihapus tanpa menghapus file asli Anda di server cloud.",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !wiping,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444)),
                    onClick = {
                        wiping = true
                        scope.launch {
                            runCatching { Graph.td.logoutAndWipe { settings.clearTelegramAuthData() } }
                            runCatching { GoogleAuthManager.signOutProvider(ctx, settings, SettingsStore.PROVIDER_GDRIVE) }
                            runCatching { GitHubAuthManager.logout(settings) }
                            runCatching { DropboxAuthManager.logout(settings) }
                            settings.clearAllCloudSessions()
                            wiping = false
                            confirmClearSessions = false
                            Toast.makeText(ctx, "Semua sesi cloud berhasil diputuskan", Toast.LENGTH_LONG).show()
                        }
                    },
                ) { Text("Ya, Hapus Semua Sesi", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(enabled = !wiping, onClick = { confirmClearSessions = false }) { Text("Batal") }
            },
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { if (!wiping) confirmWipe = false },
            title = { Text("Buang Seluruh Data Lokal?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "Semua sesi login Telegram, token Google & GitHub, pengaturan aplikasi, log diagnostik, cache offline, dan brankas Aman lokal di perangkat ini akan dihapus bersih.\n\nDisarankan klik 'Simpan Konfigurasi' terlebih dahulu jika Anda masih memerlukan setelan saat ini.",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !wiping,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444)),
                    onClick = {
                        wiping = true
                        scope.launch {
                            BackupManager.wipeAllData(ctx, settings)
                            wiping = false
                            confirmWipe = false
                            Toast.makeText(ctx, "Semua data lokal berhasil dibuang", Toast.LENGTH_LONG).show()
                        }
                    },
                ) { Text("Ya, Buang Semua", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(enabled = !wiping, onClick = { confirmWipe = false }) { Text("Batal") }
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
                    saveConfigLauncher.launch("nexora-konfigurasi-terenkripsi-${System.currentTimeMillis()}.json")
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
                    saveConfigLauncher.launch("nexora-konfigurasi-${System.currentTimeMillis()}.json")
                }
            },
        )
    }

    pendingEncryptedImportRaw?.let { rawJson ->
        BackupDecryptPasswordDialog(
            errorText = importDecryptError,
            onDismiss = {
                pendingEncryptedImportRaw = null
                importDecryptError = null
            },
            onDecrypt = { pass ->
                scope.launch {
                    runCatching { previewBackupJson(rawJson, pass) }
                        .onSuccess {
                            pendingEncryptedImportRaw = null
                            importDecryptError = null
                        }
                        .onFailure {
                            importDecryptError = "Password salah atau file konfigurasi rusak."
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

    if (showSantaiSetup) {
        SantaiSetupDialog(
            settings = settings,
            onDismiss = { showSantaiSetup = false },
            onConfirmed = { provider, prefix ->
                showSantaiSetup = false
                settings.setSantaiDefaults(provider, prefix, settings.strSet("ab_buckets"))
                Toast.makeText(ctx, "Mode Santai aktif ($provider • $prefix)", Toast.LENGTH_SHORT).show()
            },
        )
    }

    pendingResetCategory?.let { cat ->
        AlertDialog(
            onDismissRequest = { pendingResetCategory = null },
            title = { Text("Reset Kategori ${cat.title}?", fontWeight = FontWeight.ExtraBold) },
            text = { Text("Seluruh sakelar di kategori ${cat.title} dikembalikan ke nilai bawaan yang aman. Foto, file, brankas, dan sesi cloud Anda tidak akan dihapus.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        settings.resetCategory(cat)
                        ramHud = settings.featureEnabled(FeatureSwitches.DEBUG_RAM_HUD)
                        floatingDebug = settings.featureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON)
                        bgAntiKill = settings.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL)
                        pendingResetCategory = null
                        Toast.makeText(ctx, "Kategori ${cat.title} direset", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("Reset", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingResetCategory = null }) { Text("Batal") }
            },
        )
    }

    if (confirmResetAll) {
        AlertDialog(
            onDismissRequest = { confirmResetAll = false },
            title = { Text("Reset Semua Pengaturan?", fontWeight = FontWeight.ExtraBold) },
            text = { Text("Semua sakelar dan mode kembali ke bawaan (Mode Ori yang bersih & luas). Tidak ada foto, file, brankas Aman, atau sesi cloud yang dihapus.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        settings.resetAllPreferences()
                        ramHud = settings.featureEnabled(FeatureSwitches.DEBUG_RAM_HUD)
                        floatingDebug = settings.featureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON)
                        bgAntiKill = settings.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL)
                        confirmResetAll = false
                        Toast.makeText(ctx, "Seluruh pengaturan dikembalikan ke bawaan", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("Ya, Reset Pengaturan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetAll = false }) { Text("Batal") }
            },
        )
    }
}
