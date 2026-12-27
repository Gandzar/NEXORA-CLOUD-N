package com.nexoracloud.app.ui.components

import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.DeviceTagManager
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.tdlib.CloudChat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Person
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.tdlib.TelegramChatDeleteAction
import com.nexoracloud.app.data.tdlib.TelegramFolderFilter
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.launch

enum class CosmicTransferMode { UPLOAD, COPY, MOVE }

enum class FolderStructureMode(val id: String, val label: String, val hint: String) {
    MERGE_SINGLE("merge", "Gabungkan ke satu folder", "Semua berkas disimpan dalam satu folder pilihan"),
    SEPARATE_MIRROR("mirror", "Pisahkan 1:1 (Mirroring)", "Pertahankan struktur subfolder asli"),
    MANUAL_PER_FOLDER("manual", "Atur manual per folder", "Tentukan folder tujuan secara khusus"),
}

enum class TransferConflictPolicy(val id: String, val label: String) {
    SKIP("skip", "Lewati duplikat (Skip)"),
    OVERWRITE("overwrite", "Timpa (Overwrite)"),
    RENAME("rename", "Simpan keduanya (Rename)"),
}

data class CosmicDestinationChoice(
    val provider: String, // "telegram" | "gdrive" | "github" | "webdav" | "ftp" | "s3" | "dropbox"
    val chatId: Long,
    val folder: String,
    val folderMode: FolderStructureMode = FolderStructureMode.SEPARATE_MIRROR,
    val conflictPolicy: TransferConflictPolicy = TransferConflictPolicy.SKIP,
    val manualFolderPrefix: String = "",
)

private data class CosmicProviderOption(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val connected: Boolean,
    val statusLine: String,
)

/**
 * Dialog Cosmic Material 3 untuk memilih tujuan multi-cloud:
 * Telegram, Google Drive, GitHub, WebDAV, FTP/SFTP, S3/R2, atau Dropbox.
 */
@Composable
fun CosmicDestinationSheet(
    title: String,
    itemCount: Int,
    mode: CosmicTransferMode,
    settings: SettingsStore,
    defaultFolder: String = "",
    excludeProvider: String? = null,
    onRequestTelegramLogin: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (CosmicDestinationChoice) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()

    val tgReady = auth.ready
    val driveReady = settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE)
    val ghReady = settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB) && settings.str("gh_repo").contains('/')
    val davReady = settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)
    val ftpReady = settings.isProviderConnected(SettingsStore.PROVIDER_FTP)
    val s3Ready = settings.isProviderConnected(SettingsStore.PROVIDER_S3)
    val dbReady = settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)

    val providers = remember(tgReady, driveReady, ghReady, davReady, ftpReady, s3Ready, dbReady, auth.displayName, excludeProvider) {
        buildList {
            if (excludeProvider != "telegram") {
                add(
                    CosmicProviderOption(
                        "telegram",
                        "Telegram Cloud",
                        Icons.AutoMirrored.Rounded.Send,
                        tgReady,
                        if (tgReady) auth.displayName.ifEmpty { "Terhubung" } else "Perlu login Telegram",
                    ),
                )
            }
            if (excludeProvider != "gdrive") {
                add(
                    CosmicProviderOption(
                        "gdrive",
                        "Google Drive",
                        Icons.Rounded.Workspaces,
                        driveReady,
                        if (driveReady) "Folder: ${settings.str("gdrive_folder", "Nexora")}" else "Token Drive belum diisi",
                    ),
                )
            }
            if (excludeProvider != "webdav") {
                add(
                    CosmicProviderOption(
                        "webdav",
                        "WebDAV (Koofr/InfiniCLOUD)",
                        Icons.Rounded.Language,
                        davReady,
                        if (davReady) settings.str("webdav_folder", "/NexoraCloud") else "Akun WebDAV belum diisi",
                    ),
                )
            }
            if (excludeProvider != "ftp") {
                add(
                    CosmicProviderOption(
                        "ftp",
                        "FTP / SFTP",
                        Icons.Rounded.Dns,
                        ftpReady,
                        if (ftpReady) "${settings.str("ftp_protocol", "SFTP")} • ${settings.str("ftp_host")}" else "Server FTP/SFTP belum diatur",
                    ),
                )
            }
            if (excludeProvider != "s3") {
                add(
                    CosmicProviderOption(
                        "s3",
                        "S3 / Cloudflare R2 / B2",
                        Icons.Rounded.Storage,
                        s3Ready,
                        if (s3Ready) "Bucket: ${settings.str("s3_bucket")}" else "Bucket S3/R2 belum diatur",
                    ),
                )
            }
            if (excludeProvider != "dropbox") {
                add(
                    CosmicProviderOption(
                        "dropbox",
                        "Dropbox",
                        Icons.Rounded.Inventory2,
                        dbReady,
                        if (dbReady) settings.str("dropbox_email", "Terhubung") else "Akun Dropbox belum terhubung",
                    ),
                )
            }
            if (excludeProvider != "github") {
                add(
                    CosmicProviderOption(
                        "github",
                        "GitHub",
                        Icons.Rounded.Code,
                        ghReady,
                        if (ghReady) settings.str("gh_repo") else "Repo / PAT belum diatur",
                    ),
                )
            }
        }
    }

    var selectedProvider by remember {
        mutableStateOf(
            providers.firstOrNull { it.connected && it.id != excludeProvider }?.id
                ?: providers.firstOrNull { it.connected }?.id
                ?: providers.first().id,
        )
    }
    var selectedChatId by remember { mutableLongStateOf(settings.cloudChatId) }
    var writableChats by remember { mutableStateOf<List<CloudChat>>(emptyList()) }
    var chatsLoading by remember { mutableStateOf(false) }
    var showCreateChannel by remember { mutableStateOf(false) }
    var newChannelTitle by remember { mutableStateOf("Nexora Cloud") }
    var creatingChannel by remember { mutableStateOf(false) }
    var folderInput by remember { mutableStateOf(defaultFolder) }
    // Confirmed Phase 1 defaults: Pisahkan 1:1 (Mirroring) & Lewati Duplikat (Skip)
    var folderMode by remember { mutableStateOf(FolderStructureMode.SEPARATE_MIRROR) }
    var conflictPolicy by remember { mutableStateOf(TransferConflictPolicy.SKIP) }
    var manualFolderNote by remember { mutableStateOf(defaultFolder) }
    var includeDeviceTag by remember { mutableStateOf(mode == CosmicTransferMode.UPLOAD && DeviceTagManager.isEnabled(settings)) }
    val activeDeviceTag = remember { DeviceTagManager.activeDeviceName(ctx, settings) }

    LaunchedEffect(tgReady, selectedProvider) {
        if (tgReady && selectedProvider == "telegram" && writableChats.isEmpty()) {
            chatsLoading = true
            writableChats = runCatching { Graph.td.getChats(150, writableOnly = true) }.getOrDefault(emptyList())
            if (writableChats.isNotEmpty() && writableChats.none { it.chatId == selectedChatId }) {
                selectedChatId = writableChats.first().chatId
            }
            chatsLoading = false
        }
    }

    val chosenOption = providers.firstOrNull { it.id == selectedProvider }
    val actionWord = when (mode) {
        CosmicTransferMode.UPLOAD -> "Unggah"
        CosmicTransferMode.COPY -> "Salin"
        CosmicTransferMode.MOVE -> "Pindahkan"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            strong = true,
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(
                    "$itemCount berkas • Pilih penyedia cloud & folder/channel tujuan.",
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    providers.forEach { p ->
                        val selected = p.id == selectedProvider
                        val borderMod = if (selected) {
                            Modifier.border(1.5.dp, t.accent, RoundedCornerShape(18.dp))
                        } else Modifier
                        GlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(borderMod)
                                .testTag("dest_provider_${p.id}"),
                            shape = RoundedCornerShape(18.dp),
                            onClick = { selectedProvider = p.id },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) t.accent else t.accent.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(p.icon, p.title, tint = if (selected) Color.White else t.accent, modifier = Modifier.size(20.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(p.title, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(
                                        p.statusLine,
                                        color = if (p.connected) t.palette.muted else Color(0xFFD97706),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (selected) {
                                    Icon(Icons.Rounded.CheckCircle, "Dipilih", tint = t.accent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }

                if (selectedProvider == "telegram") {
                    if (!tgReady) {
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("Akun Telegram belum masuk.", color = t.palette.muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                                if (onRequestTelegramLogin != null) {
                                    Text(
                                        "Login",
                                        color = t.accent,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(t.accent.copy(alpha = 0.16f))
                                            .pressable { onDismiss(); onRequestTelegramLogin() }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Channel / Chat Tujuan",
                                color = t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(t.accent.copy(alpha = 0.14f))
                                    .pressable { showCreateChannel = !showCreateChannel }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Add, "Buat channel", tint = t.accent, modifier = Modifier.size(16.dp))
                                Text("Channel Baru", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                            }
                        }

                        if (showCreateChannel) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    GlassField(newChannelTitle, { newChannelTitle = it }, "Nama channel privat")
                                }
                                PrimaryButton(
                                    text = "Buat",
                                    onClick = {
                                        scope.launch {
                                            creatingChannel = true
                                            runCatching { Graph.td.createPrivateChannel(newChannelTitle) }
                                                .onSuccess { c ->
                                                    writableChats = listOf(c) + writableChats
                                                    selectedChatId = c.chatId
                                                    showCreateChannel = false
                                                    Toast.makeText(ctx, "Channel \"${c.title}\" siap dipakai", Toast.LENGTH_SHORT).show()
                                                }
                                                .onFailure {
                                                    Toast.makeText(ctx, it.message ?: "Gagal membuat channel", Toast.LENGTH_SHORT).show()
                                                }
                                            creatingChannel = false
                                        }
                                    },
                                    modifier = Modifier.size(width = 86.dp, height = 48.dp),
                                    loading = creatingChannel,
                                )
                            }
                        }

                        if (chatsLoading) {
                            Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(22.dp), color = t.accent, strokeWidth = 2.5.dp)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 170.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(writableChats, key = { it.chatId }) { c ->
                                    val chosen = c.chatId == selectedChatId
                                        val icon = when (c.type) {
                                            "saved" -> Icons.Rounded.Bookmark
                                            "bot" -> Icons.Rounded.SmartToy
                                            "private" -> Icons.Rounded.Person
                                            "forum" -> Icons.Rounded.Forum
                                            "supergroup" -> Icons.Rounded.Group
                                            else -> Icons.Rounded.Campaign
                                        }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (chosen) t.accent.copy(alpha = 0.16f) else t.palette.variant.copy(alpha = 0.65f))
                                            .clickable { selectedChatId = c.chatId }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(icon, null, tint = if (chosen) t.accent else t.palette.muted, modifier = Modifier.size(18.dp))
                                        Text(
                                            c.title,
                                            color = t.palette.text,
                                            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (chosen) Icon(Icons.Rounded.CheckCircle, "Dipilih", tint = t.accent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                GlassField(
                    value = folderInput,
                    onValueChange = { folderInput = it },
                    label = if (folderMode == FolderStructureMode.MERGE_SINGLE) "Nama Folder Gabungan / Buat Baru" else "Folder Induk Tujuan (opsional)",
                )
                if (selectedProvider == "telegram" && tgReady) {
                    val customForTarget = settings.customFoldersForChat(selectedChatId, auth.selfChatId)
                    var showAddUploadFolder by remember { mutableStateOf(false) }
                    val targetChatTitle = writableChats.firstOrNull { it.chatId == selectedChatId }?.title
                        ?: settings.cloudChatTitle.ifBlank { "Saved Messages" }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(t.accent.copy(alpha = 0.14f))
                                .clickable { showAddUploadFolder = true }
                                .padding(horizontal = 12.dp)
                                .testTag("dest_add_custom_folder_chip"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Buat folder custom", tint = t.accent, modifier = Modifier.size(16.dp))
                                Text("Folder Custom", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                            }
                        }
                        customForTarget.forEach { cf ->
                            val active = folderInput.trim().equals(cf, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (active) t.accent else t.palette.variant.copy(alpha = 0.7f))
                                    .clickable { folderInput = cf }
                                    .padding(horizontal = 12.dp)
                                    .testTag("dest_custom_folder_${cf.hashCode().toUInt().toString(16)}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.FolderSpecial,
                                        contentDescription = null,
                                        tint = if (active) Color.White else t.accent,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        cf,
                                        color = if (active) Color.White else t.palette.text,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                    if (showAddUploadFolder) {
                        CreateCustomFolderDialog(
                            chatTitle = targetChatTitle,
                            onDismiss = { showAddUploadFolder = false },
                            onCreate = { rawPath ->
                                val added = settings.addCustomChatFolder(selectedChatId, rawPath, auth.selfChatId)
                                if (added != null) {
                                    folderInput = added
                                    Toast.makeText(ctx, "Folder \"$added\" siap dipakai", Toast.LENGTH_SHORT).show()
                                }
                                showAddUploadFolder = false
                            },
                        )
                    }
                }
                if (mode == CosmicTransferMode.UPLOAD) {
                    val rawBase = if (folderMode == FolderStructureMode.MANUAL_PER_FOLDER) {
                        manualFolderNote.trim().ifBlank { folderInput.trim() }
                    } else {
                        folderInput.trim()
                    }
                    val taggedPreview = DeviceTagManager.resolveUploadFolder(ctx, settings, rawBase, includeDeviceTag = includeDeviceTag)
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = t.accent, modifier = Modifier.size(18.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Tag Folder HP: $activeDeviceTag", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                Text(
                                    "Tujuan cloud: ${taggedPreview.ifBlank { "Root" }}",
                                    color = t.accent,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = includeDeviceTag,
                                onCheckedChange = { includeDeviceTag = it },
                                modifier = Modifier.testTag("dest_device_tag_switch"),
                            )
                        }
                    }
                }

                // Mode Struktur Folder (default: Pisahkan 1:1 Mirroring)
                Text("Mode Struktur Folder", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FolderStructureMode.entries.forEach { fm ->
                        val picked = folderMode == fm
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (picked) t.accent.copy(alpha = 0.14f) else t.palette.variant.copy(alpha = 0.55f))
                                .border(if (picked) 1.5.dp else 1.dp, if (picked) t.accent else Color.Transparent, RoundedCornerShape(14.dp))
                                .clickable { folderMode = fm }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("dest_folder_mode_${fm.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.Storage,
                                contentDescription = fm.label,
                                tint = if (picked) t.accent else t.palette.muted,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(fm.label, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                Text(fm.hint, color = t.palette.muted, fontSize = 10.5.sp)
                            }
                        }
                    }
                }
                if (folderMode == FolderStructureMode.MANUAL_PER_FOLDER) {
                    GlassField(
                        value = manualFolderNote,
                        onValueChange = { manualFolderNote = it },
                        label = "Pemetaan Folder Manual (contoh: Kamera/2026)",
                    )
                }

                // Kebijakan Konflik (default: Lewati Duplikat / Skip)
                Text("Kebijakan Konflik File", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransferConflictPolicy.entries.forEach { cp ->
                        val picked = conflictPolicy == cp
                        Box(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (picked) t.accent else t.palette.variant.copy(alpha = 0.6f))
                                .clickable { conflictPolicy = cp }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("dest_conflict_${cp.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                when (cp) {
                                    TransferConflictPolicy.SKIP -> "Lewati"
                                    TransferConflictPolicy.OVERWRITE -> "Timpa"
                                    TransferConflictPolicy.RENAME -> "Rename"
                                },
                                color = if (picked) Color.White else t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    "Aktif: ${conflictPolicy.label}",
                    color = t.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                if (mode == CosmicTransferMode.MOVE) {
                    Text(
                        "Mode Pindahkan: berkas di cloud asal akan dihapus otomatis setelah unggahan ke tujuan selesai 100%.",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Batal", onDismiss, Modifier.weight(1f), tonal = true)
                    PrimaryButton(
                        text = "$actionWord ($itemCount)",
                        onClick = {
                            val chosenFolder = when (folderMode) {
                                FolderStructureMode.MANUAL_PER_FOLDER -> manualFolderNote.trim().ifBlank { folderInput.trim() }
                                else -> folderInput.trim()
                            }
                            val finalFolder = if (mode == CosmicTransferMode.UPLOAD) {
                                DeviceTagManager.resolveUploadFolder(ctx, settings, chosenFolder, includeDeviceTag = includeDeviceTag)
                            } else {
                                chosenFolder
                            }
                            onConfirm(
                                CosmicDestinationChoice(
                                    provider = selectedProvider,
                                    chatId = selectedChatId,
                                    folder = finalFolder,
                                    folderMode = folderMode,
                                    conflictPolicy = conflictPolicy,
                                    manualFolderPrefix = manualFolderNote.trim(),
                                ),
                            )
                        },
                        modifier = Modifier.weight(1.3f).testTag("cosmic_dest_confirm"),
                        enabled = chosenOption?.connected == true,
                    )
                }
            }
        }
    }
}

/**
 * Bottom Sheet / Dialog Konfirmasi Wajib Sebelum Download (Internal, SD Card, USB OTG)
 * dengan pilihan Mode Struktur Folder (default: Pisahkan 1:1) & Kebijakan Konflik (default: Lewati Duplikat).
 */
@Composable
fun MandatoryDownloadConfirmSheet(
    title: String,
    itemCount: Int,
    savedTreeUri: String,
    savedLocationLabel: String,
    onPickExternalFolder: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (treeOverride: String?, folderMode: FolderStructureMode, conflictPolicy: TransferConflictPolicy, folderName: String) -> Unit,
) {
    val t = Nx.tokens
    var useSavedExternal by remember(savedTreeUri) { mutableStateOf(false) }
    var folderMode by remember { mutableStateOf(FolderStructureMode.SEPARATE_MIRROR) }
    var conflictPolicy by remember { mutableStateOf(TransferConflictPolicy.SKIP) }
    var customFolder by remember { mutableStateOf("Nexora Cloud") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("mandatory_download_confirm_sheet"),
            strong = true,
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Konfirmasi Unduhan", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text("$title ($itemCount berkas) • Pilih tujuan, struktur folder, dan kebijakan konflik.", color = t.palette.muted, fontSize = 12.sp)

                Text("Penyimpanan Tujuan", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (!useSavedExternal) t.accent.copy(alpha = 0.14f) else t.palette.variant.copy(alpha = 0.55f))
                        .border(if (!useSavedExternal) 1.5.dp else 1.dp, if (!useSavedExternal) t.accent else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { useSavedExternal = false }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("dl_target_internal"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = if (!useSavedExternal) t.accent else t.palette.muted, modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Internal (Download/Nexora Cloud)", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Tersedia langsung di galeri & pengelola file", color = t.palette.muted, fontSize = 11.sp)
                    }
                }
                if (savedTreeUri.isNotBlank()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (useSavedExternal) t.accent.copy(alpha = 0.14f) else t.palette.variant.copy(alpha = 0.55f))
                            .border(if (useSavedExternal) 1.5.dp else 1.dp, if (useSavedExternal) t.accent else Color.Transparent, RoundedCornerShape(14.dp))
                            .clickable { useSavedExternal = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("dl_target_saved_external"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Storage, null, tint = if (useSavedExternal) t.accent else t.palette.muted, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text("SD Card / USB OTG Tersimpan", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(savedLocationLabel, color = t.palette.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                PrimaryButton(
                    text = "Pilih Folder SD Card / USB OTG…",
                    onClick = onPickExternalFolder,
                    tonal = true,
                    modifier = Modifier.fillMaxWidth().testTag("dl_pick_external_btn"),
                )

                Text("Mode Struktur Folder", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FolderStructureMode.entries.forEach { fm ->
                        val picked = folderMode == fm
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (picked) t.accent.copy(alpha = 0.14f) else t.palette.variant.copy(alpha = 0.55f))
                                .border(if (picked) 1.5.dp else 1.dp, if (picked) t.accent else Color.Transparent, RoundedCornerShape(14.dp))
                                .clickable { folderMode = fm }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("dl_folder_mode_${fm.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.Storage,
                                contentDescription = fm.label,
                                tint = if (picked) t.accent else t.palette.muted,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(fm.label, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                Text(fm.hint, color = t.palette.muted, fontSize = 10.5.sp)
                            }
                        }
                    }
                }
                if (folderMode != FolderStructureMode.SEPARATE_MIRROR) {
                    GlassField(
                        value = customFolder,
                        onValueChange = { customFolder = it },
                        label = if (folderMode == FolderStructureMode.MERGE_SINGLE) "Folder Gabungan / Baru" else "Folder Tujuan Manual",
                    )
                }

                Text("Kebijakan Konflik File", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransferConflictPolicy.entries.forEach { cp ->
                        val picked = conflictPolicy == cp
                        Box(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (picked) t.accent else t.palette.variant.copy(alpha = 0.6f))
                                .clickable { conflictPolicy = cp }
                                .padding(horizontal = 6.dp)
                                .testTag("dl_conflict_${cp.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                when (cp) {
                                    TransferConflictPolicy.SKIP -> "Lewati"
                                    TransferConflictPolicy.OVERWRITE -> "Timpa"
                                    TransferConflictPolicy.RENAME -> "Rename"
                                },
                                color = if (picked) Color.White else t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                }
                Text("Aktif: ${conflictPolicy.label}", color = t.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Batal", onDismiss, Modifier.weight(1f), tonal = true)
                    PrimaryButton(
                        text = "Mulai Unduh ($itemCount)",
                        onClick = {
                            onConfirm(
                                if (useSavedExternal && savedTreeUri.isNotBlank()) savedTreeUri else null,
                                folderMode,
                                conflictPolicy,
                                customFolder.trim().ifBlank { "Nexora Cloud" },
                            )
                        },
                        modifier = Modifier.weight(1.3f).testTag("dl_confirm_execute_btn"),
                    )
                }
            }
        }
    }
}

/**
 * Dialog Checklist Multi-Channel Telegram:
 * Pengguna dapat memilih 1 channel atau mencentang beberapa channel (termasuk channel baca-saja)
 * untuk digabungkan dalam satu tampilan galeri Telegram Cloud.
 */
@Composable
fun TelegramChannelChecklistSheet(
    settings: SettingsStore,
    onDismiss: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()
    val selfId = auth.selfChatId
    val showMediaCounts = settings.featureEnabled(FeatureSwitches.SHOW_FOLDER_MEDIA_COUNTS)

    var chats by remember { mutableStateOf<List<CloudChat>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var checkedFolders by remember(settings.readChatFolders, selfId) {
        mutableStateOf(
            TelegramFolderFilter.canonicalizeFolderMap(
                settings.readChatFolders,
                selfId,
            ),
        )
    }
    var expandedChatIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var autoExpandedOnce by remember { mutableStateOf(false) }

    var createFolderForChat by remember { mutableStateOf<CloudChat?>(null) }
    var deleteCustomTarget by remember { mutableStateOf<Pair<CloudChat, String>?>(null) }
    var pendingDelete by remember { mutableStateOf<Pair<CloudChat, TelegramChatDeleteAction>?>(null) }
    var deleteBusy by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var showRestoreHidden by remember { mutableStateOf(false) }

    val hiddenIds = settings.hiddenReadChatIds
    val visibleChats = remember(chats, hiddenIds, selfId) {
        chats.filter { c ->
            c.isSavedMessages || TelegramFolderFilter.canonicalChatId(c.chatId, selfId) !in hiddenIds
        }
    }
    val hiddenChats = remember(chats, hiddenIds, selfId) {
        chats.filter { c ->
            !c.isSavedMessages && TelegramFolderFilter.canonicalChatId(c.chatId, selfId) in hiddenIds
        }
    }

    val structuresCache = rememberTelegramChatStructuresCache(
        chats = visibleChats,
        settings = settings,
        selfChatId = selfId,
    )

    LaunchedEffect(Unit) {
        loading = true
        val loaded = runCatching { Graph.td.getChats(150, writableOnly = false) }.getOrDefault(emptyList())
        chats = loaded.distinctBy {
            TelegramFolderFilter.canonicalChatId(it.chatId, selfId)
        }
        loading = false
    }

    LaunchedEffect(structuresCache.byChat) {
        if (!autoExpandedOnce && structuresCache.byChat.isNotEmpty()) {
            val partialIds = checkedFolders.entries
                .filter { (cid, set) ->
                    set.isNotEmpty() && structuresCache.byChat[cid]?.hasAnyContentNode == true
                }
                .map { it.key }
                .toSet()
            if (partialIds.isNotEmpty()) expandedChatIds = partialIds
            autoExpandedOnce = true
        }
    }

    val activeCount = checkedFolders.size

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            strong = true,
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Sumber Channel Telegram", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(
                    "Centang channel atau perluas panah untuk memilih sub-folder virtual, topik forum, Root Channel, atau kategori media.",
                    color = t.palette.muted,
                    fontSize = 12.sp,
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        "Semua (${visibleChats.size})",
                        {
                            if (visibleChats.isNotEmpty()) {
                                checkedFolders = visibleChats.associate {
                                    TelegramFolderFilter.canonicalChatId(it.chatId, selfId) to emptySet()
                                }
                            }
                        },
                        Modifier.weight(1f).testTag("checklist_select_all_button"),
                        tonal = true,
                    )
                    PrimaryButton(
                        "Hanya Tujuan Unggah",
                        {
                            val targetCanon = TelegramFolderFilter.canonicalChatId(
                                settings.cloudChatId,
                                selfId,
                            )
                            checkedFolders = mapOf(targetCanon to emptySet())
                        },
                        Modifier.weight(1f).testTag("checklist_upload_only_button"),
                        tonal = true,
                    )
                }

                if (hiddenChats.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(t.accent.copy(alpha = 0.12f))
                            .clickable { showRestoreHidden = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("show_hidden_chats_chip"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Restore,
                            contentDescription = "Pulihkan chat tersembunyi",
                            tint = t.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Tampilkan chat tersembunyi (${hiddenChats.size})",
                            color = t.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                        )
                    }
                }

                if ((structuresCache.loading || structuresCache.probingCount > 0) && !loading) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = t.accent,
                            strokeWidth = 2.dp,
                        )
                        Text(
                            if (structuresCache.probingCount > 0) {
                                "Memindai kategori media ringan (${structuresCache.probingCount} chat)…"
                            } else {
                                "Memuat indeks sub-folder lokal…"
                            },
                            color = t.palette.muted,
                            fontSize = 11.5.sp,
                        )
                    }
                }

                if (loading) {
                    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = t.accent)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = visibleChats,
                            key = {
                                TelegramFolderFilter.canonicalChatId(it.chatId, selfId)
                            },
                        ) { c ->
                            val canonId = TelegramFolderFilter.canonicalChatId(c.chatId, selfId)
                            val structure = structuresCache.byChat[canonId] ?: ChatSourceStructure()
                            val role = if (c.canPost) "Baca & Tulis" else "Baca-saja"
                            TelegramChannelTreeRow(
                                chat = c,
                                selfChatId = selfId,
                                selectionMap = checkedFolders,
                                structure = structure,
                                expanded = canonId in expandedChatIds,
                                showLeadingIcon = false,
                                showMediaCounts = showMediaCounts,
                                subtitleText = "${c.type} • $role",
                                onToggleExpand = {
                                    expandedChatIds = if (canonId in expandedChatIds) {
                                        expandedChatIds - canonId
                                    } else {
                                        expandedChatIds + canonId
                                    }
                                },
                                onToggleParent = {
                                    checkedFolders = TelegramFolderFilter.toggleParentChannel(
                                        current = checkedFolders,
                                        chatId = canonId,
                                        selfChatId = selfId,
                                    )
                                },
                                onToggleToken = { token ->
                                    checkedFolders = TelegramFolderFilter.toggleSubfolder(
                                        current = checkedFolders,
                                        chatId = canonId,
                                        subfolderPath = token,
                                        allKnownSubfolders = structure.allFilterTokens,
                                        selfChatId = selfId,
                                    )
                                },
                                onCreateCustomFolder = { createFolderForChat = c },
                                onDeleteCustomFolder = { folder -> deleteCustomTarget = c to folder },
                                onSelectDeleteAction = { action ->
                                    deleteError = null
                                    pendingDelete = c to action
                                },
                            )
                        }
                    }
                }

                if (activeCount == 0 && !loading) {
                    Text(
                        "Pilih minimal 1 sumber",
                        color = t.accent,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 4.dp).testTag("checklist_empty_hint"),
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Batal", onDismiss, Modifier.weight(1f), tonal = true)
                    PrimaryButton(
                        text = "Terapkan ($activeCount)",
                        enabled = activeCount > 0,
                        onClick = {
                            val chosen = TelegramFolderFilter.canonicalizeFolderMap(
                                checkedFolders,
                                selfId,
                            )
                            if (chosen.isEmpty()) return@PrimaryButton
                            settings.setReadChatFolders(chosen, selfId)
                            CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
                            val folderFilterCount = chosen.values.count { it.isNotEmpty() }
                            val msg = if (folderFilterCount > 0) {
                                "${chosen.size} channel aktif (dengan filter sub-folder)"
                            } else {
                                "${chosen.size} channel dipilih untuk galeri"
                            }
                            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1.2f).testTag("checklist_apply_button"),
                    )
                }
            }
        }
    }

    createFolderForChat?.let { target ->
        val canonId = TelegramFolderFilter.canonicalChatId(target.chatId, selfId)
        CreateCustomFolderDialog(
            chatTitle = target.title,
            onDismiss = { createFolderForChat = null },
            onCreate = { rawPath ->
                val added = settings.addCustomChatFolder(canonId, rawPath, selfId)
                if (added != null) {
                    expandedChatIds = expandedChatIds + canonId
                    val curSet = checkedFolders[canonId]
                    if (curSet == null) {
                        checkedFolders = LinkedHashMap(checkedFolders).apply {
                            put(canonId, setOf(added))
                        }
                    } else if (curSet.isNotEmpty()) {
                        checkedFolders = LinkedHashMap(checkedFolders).apply {
                            put(canonId, TelegramFolderFilter.compactRecursiveSelection(curSet + added))
                        }
                    }
                    Toast.makeText(ctx, "Folder \"$added\" ditambahkan", Toast.LENGTH_SHORT).show()
                }
                createFolderForChat = null
            },
        )
    }

    deleteCustomTarget?.let { (target, folderPath) ->
        val canonId = TelegramFolderFilter.canonicalChatId(target.chatId, selfId)
        ConfirmDeleteCustomFolderDialog(
            chatTitle = target.title,
            folderPath = folderPath,
            onDismiss = { deleteCustomTarget = null },
            onConfirm = {
                settings.removeCustomChatFolder(canonId, folderPath, selfId)
                val curSet = checkedFolders[canonId]
                if (curSet != null && curSet.isNotEmpty()) {
                    val remaining = curSet.filterNot {
                        TelegramFolderFilter.coversPath(folderPath, it)
                    }.toSet()
                    checkedFolders = LinkedHashMap(checkedFolders).apply {
                        if (remaining.isEmpty()) remove(canonId) else put(canonId, remaining)
                    }
                }
                deleteCustomTarget = null
            },
        )
    }

    pendingDelete?.let { (target, action) ->
        val canonId = TelegramFolderFilter.canonicalChatId(target.chatId, selfId)
        TelegramChatDeleteDoubleConfirmDialog(
            chat = target,
            action = action,
            busy = deleteBusy,
            errorText = deleteError,
            onDismiss = {
                if (!deleteBusy) {
                    pendingDelete = null
                    deleteError = null
                }
            },
            onExecute = {
                scope.launch {
                    deleteBusy = true
                    deleteError = null
                    val res = executeTelegramChatAction(settings, target, action, selfId)
                    deleteBusy = false
                    res.onSuccess { msg ->
                        checkedFolders = LinkedHashMap(checkedFolders).apply { remove(canonId) }
                        if (action != TelegramChatDeleteAction.REMOVE_FROM_NEXORA &&
                            action != TelegramChatDeleteAction.CLEAR_HISTORY
                        ) {
                            chats = chats.filterNot {
                                TelegramFolderFilter.canonicalChatId(it.chatId, selfId) == canonId
                            }
                        }
                        pendingDelete = null
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        deleteError = err.message ?: "Terjadi kesalahan TDLib."
                    }
                }
            },
        )
    }

    if (showRestoreHidden) {
        RestoreHiddenChatsDialog(
            hiddenChats = hiddenChats,
            onDismiss = { showRestoreHidden = false },
            onRestoreOne = { c ->
                settings.unhideReadChat(c.chatId, selfId)
                Toast.makeText(ctx, "\"${c.title}\" dipulihkan", Toast.LENGTH_SHORT).show()
            },
            onRestoreAll = {
                settings.unhideAllReadChats()
                showRestoreHidden = false
                Toast.makeText(ctx, "Semua chat tersembunyi dipulihkan", Toast.LENGTH_SHORT).show()
            },
        )
    }
}
