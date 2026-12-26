@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nexoracloud.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.nexoracloud.app.data.ChannelEntryKind
import com.nexoracloud.app.data.CloudFileManager
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.DeviceTagManager
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.PrivateChannel
import com.nexoracloud.app.data.PrivateChannelEntry
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.ui.components.ChannelNoteEditorDialog
import com.nexoracloud.app.ui.components.CrossTargetChoice
import com.nexoracloud.app.ui.components.CrossTargetPickerSheet
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrivateChannelEditorDialog
import com.nexoracloud.app.ui.components.UnifiedRenameDialog
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrivateChannelTabContent(
    channels: List<PrivateChannel>,
    entries: List<PrivateChannelEntry>,
    openedChannelId: String?,
    onOpenChannel: (String?) -> Unit,
    knownDevices: List<String>,
    allLocalMedia: List<MediaItem>,
    settings: SettingsStore,
    onOpenCloudItem: (List<CloudMediaItem>, Int) -> Unit,
    onShowChannelCreate: () -> Unit,
    onRequestConsent: (android.content.IntentSender, () -> Unit) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var editingChannel by remember { mutableStateOf<PrivateChannel?>(null) }
    var deletingChannel by remember { mutableStateOf<PrivateChannel?>(null) }

    var entryFilter by remember { mutableStateOf<String>("all") } // all | note | media_file
    var selectedEntryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showNewNoteDialog by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<PrivateChannelEntry?>(null) }
    var showRenameEntriesDialog by remember { mutableStateOf(false) }
    var targetPickerModeIsCopy by remember { mutableStateOf<Boolean?>(null) }
    var deletingEntriesConfirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val openedChannel = remember(channels, openedChannelId) {
        channels.firstOrNull { it.id == openedChannelId }
    }

    if (openedChannel != null) {
        BackHandler {
            if (selectedEntryIds.isNotEmpty()) {
                selectedEntryIds = emptySet()
            } else {
                onOpenChannel(null)
            }
        }
    }

    // Pemilih dokumen/media dari perangkat untuk dimasukkan & opsional diunggah ke Channel Pribadi
    val pickFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        val ch = openedChannel ?: return@rememberLauncherForActivityResult
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val deviceTag = DeviceTagManager.activeDeviceName(ctx, settings)
        val channelFolder = "Channels/${DeviceTagManager.sanitizeSegment(ch.name).ifBlank { "Pribadi" }}"
        val targetProvider = when {
            Graph.td.auth.value.ready -> "telegram"
            settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE) -> "gdrive"
            settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV) -> "webdav"
            settings.isProviderConnected(SettingsStore.PROVIDER_FTP) -> "ftp"
            settings.isProviderConnected(SettingsStore.PROVIDER_S3) -> "s3"
            settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX) -> "dropbox"
            settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB) && settings.str("gh_repo").contains('/') -> "github"
            else -> null
        }
        val uploadRequests = ArrayList<UploadRequest>()

        uris.forEach { uri ->
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "berkas"
            var size = 0L
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val iN = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val iS = c.getColumnIndex(OpenableColumns.SIZE)
                    if (iN >= 0) name = c.getString(iN) ?: name
                    if (iS >= 0) size = c.getLong(iS)
                }
            }
            val mime = ctx.contentResolver.getType(uri) ?: mimeFromName(name)
            val kind = if (mime.startsWith("image/") || mime.startsWith("video/")) {
                ChannelEntryKind.MEDIA
            } else {
                ChannelEntryKind.FILE
            }
            Graph.privateChannels.addUploadedOrCustomEntry(
                channelId = ch.id,
                kind = kind,
                fileName = name,
                mime = mime,
                sizeBytes = size,
                source = GallerySource.LOCAL,
                originDeviceTag = deviceTag,
                folderPath = channelFolder,
                localUri = uri.toString(),
            )
            if (targetProvider != null) {
                uploadRequests += UploadRequest(
                    uri = uri,
                    name = name,
                    folder = channelFolder,
                    chatId = ch.telegramChatId ?: settings.cloudChatId,
                    size = size,
                    target = targetProvider,
                    mime = mime,
                )
            }
        }
        if (uploadRequests.isNotEmpty()) {
            Graph.transfers.enqueueUploads(uploadRequests)
            ToastEngine.show(
                title = "${uris.size} Berkas Ditambahkan",
                message = "Disimpan ke '${ch.name}' dan masuk antrean unggah",
                kind = ToastKind.SUCCESS,
                ctx = ctx,
            )
        } else {
            ToastEngine.show(
                title = "${uris.size} Berkas Ditambahkan",
                message = "Tersimpan di Channel '${ch.name}'",
                kind = ToastKind.SUCCESS,
                ctx = ctx,
            )
        }
    }

    if (openedChannel == null) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                GlassSurface(
                    Modifier.fillMaxWidth().testTag("create_private_channel_card"),
                    shape = RoundedCornerShape(20.dp),
                    strong = true,
                    onClick = onShowChannelCreate,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(t.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = t.accent)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Buat Channel Pribadi Baru", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Simpan catatan, file, & media terpisah per topik atau perangkat", color = t.palette.muted, fontSize = 12.sp)
                        }
                    }
                }
            }

            items(channels, key = { it.id }) { ch ->
                val chEntries = entries.filter { it.channelId == ch.id }
                val noteCount = chEntries.count { it.kind == ChannelEntryKind.NOTE }
                val fileCount = chEntries.size - noteCount

                GlassSurface(
                    Modifier.fillMaxWidth().testTag("private_channel_card_${ch.id}"),
                    shape = RoundedCornerShape(20.dp),
                    onClick = { onOpenChannel(ch.id) },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(t.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Campaign, contentDescription = null, tint = t.accent)
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    ch.name,
                                    color = t.palette.text,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (ch.pinned) {
                                    Icon(Icons.Rounded.PushPin, contentDescription = "Disematkan", tint = t.accent, modifier = Modifier.size(14.dp))
                                }
                            }
                            if (ch.description.isNotBlank()) {
                                Text(ch.description, color = t.palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                "$noteCount catatan • $fileCount file/media",
                                color = t.accent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        IconButton(
                            onClick = { Graph.privateChannels.togglePinChannel(ch.id) },
                            modifier = Modifier.testTag("pin_channel_${ch.id}"),
                        ) {
                            Icon(
                                Icons.Rounded.PushPin,
                                contentDescription = "Sematkan Channel",
                                tint = if (ch.pinned) t.accent else t.palette.muted,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(
                            onClick = { editingChannel = ch },
                            modifier = Modifier.testTag("edit_channel_${ch.id}"),
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Ubah Nama Channel", tint = t.palette.text, modifier = Modifier.size(19.dp))
                        }
                        IconButton(
                            onClick = { deletingChannel = ch },
                            modifier = Modifier.testTag("delete_channel_${ch.id}"),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Hapus Channel", tint = Color(0xFFEF4444), modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }
        }
    } else {
        val channelEntries = remember(entries, openedChannel.id, entryFilter) {
            entries.filter { it.channelId == openedChannel.id }.filter {
                when (entryFilter) {
                    "note" -> it.kind == ChannelEntryKind.NOTE
                    "media_file" -> it.kind != ChannelEntryKind.NOTE
                    else -> true
                }
            }
        }
        val selectedEntries = remember(channelEntries, selectedEntryIds) {
            channelEntries.filter { it.id in selectedEntryIds }
        }

        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = if (selectedEntries.isNotEmpty()) 104.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), strong = true) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(
                                    onClick = { onOpenChannel(null) },
                                    modifier = Modifier.testTag("channel_detail_back"),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali ke daftar Channel", tint = t.palette.text)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(openedChannel.name, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 16.5.sp)
                                    if (openedChannel.description.isNotBlank()) {
                                        Text(openedChannel.description, color = t.palette.muted, fontSize = 12.sp)
                                    }
                                }
                                IconButton(
                                    onClick = { editingChannel = openedChannel },
                                    modifier = Modifier.testTag("channel_detail_rename"),
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit Nama Channel", tint = t.accent)
                                }
                            }

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(t.accent.copy(alpha = 0.15f))
                                        .combinedClickable(onClick = { showNewNoteDialog = true })
                                        .testTag("channel_add_note_btn"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = null, tint = t.accent, modifier = Modifier.size(18.dp))
                                        Text("+ Catatan", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(t.accent)
                                        .combinedClickable(onClick = {
                                            pickFilesLauncher.launch(arrayOf("*/*"))
                                        })
                                        .testTag("channel_add_file_btn"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.AttachFile, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Text("+ File / Media", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }

                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf("all" to "Semua", "note" to "Catatan", "media_file" to "File & Media").forEach { (id, lbl) ->
                                    val active = entryFilter == id
                                    Box(
                                        Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(CircleShape)
                                            .background(if (active) t.accent else t.palette.surface.copy(alpha = 0.55f))
                                            .combinedClickable(onClick = { entryFilter = id })
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(lbl, color = if (active) Color.White else t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                if (channelEntries.isEmpty()) {
                    item {
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(
                                Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.Campaign, contentDescription = null, tint = t.accent, modifier = Modifier.size(36.dp))
                                Text("Belum ada catatan atau file", color = t.palette.text, fontWeight = FontWeight.Bold)
                                Text("Tambahkan catatan, unggah file/media, atau pindahkan dari Folder HP.", color = t.palette.muted, fontSize = 12.sp)
                            }
                        }
                    }
                }

                items(channelEntries, key = { it.id }) { entry ->
                    val isSelected = entry.id in selectedEntryIds
                    val iconVec = when {
                        entry.kind == ChannelEntryKind.NOTE -> Icons.Rounded.Description
                        entry.isVideo -> Icons.Rounded.PlayCircle
                        entry.mime.startsWith("image/") -> Icons.Rounded.Image
                        else -> Icons.Rounded.InsertDriveFile
                    }
                    GlassSurface(
                        Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isSelected) 2.dp else 0.dp,
                                color = if (isSelected) t.accent else Color.Transparent,
                                shape = RoundedCornerShape(18.dp),
                            )
                            .combinedClickable(
                                onClick = {
                                    if (selectedEntryIds.isNotEmpty()) {
                                        selectedEntryIds = if (isSelected) selectedEntryIds - entry.id else selectedEntryIds + entry.id
                                    } else if (entry.kind == ChannelEntryKind.NOTE) {
                                        editingNote = entry
                                    } else {
                                        val cloudItem = entry.toCloudMediaItemOrNull()
                                        if (cloudItem != null) {
                                            onOpenCloudItem(listOf(cloudItem), 0)
                                        } else if (entry.localUri.isNotBlank()) {
                                            runCatching {
                                                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(Uri.parse(entry.localUri), entry.mime.ifBlank { "*/*" })
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                ctx.startActivity(viewIntent)
                                            }.onFailure {
                                                ToastEngine.show("Tidak ada penampil", "Gunakan aplikasi eksternal untuk membuka berkas ini", ToastKind.INFO, ctx = ctx)
                                            }
                                        }
                                    }
                                },
                                onLongClick = {
                                    selectedEntryIds = if (isSelected) selectedEntryIds - entry.id else selectedEntryIds + entry.id
                                },
                            )
                            .testTag("channel_entry_${entry.id}"),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(t.accent.copy(alpha = if (isSelected) 0.25f else 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (isSelected) Icons.Rounded.CheckCircle else iconVec,
                                    contentDescription = null,
                                    tint = t.accent,
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.title,
                                    color = t.palette.text,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (entry.kind == ChannelEntryKind.NOTE) {
                                    Text(entry.noteBody, color = t.palette.muted, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                } else {
                                    val sizeStr = if (entry.sizeBytes > 0L) "${humanSize(entry.sizeBytes)} • " else ""
                                    val srcLabel = entry.source?.displayName ?: "Lokal"
                                    val devLabel = entry.originDeviceTag.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                                    Text("$sizeStr$srcLabel$devLabel", color = t.palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (entry.kind == ChannelEntryKind.NOTE) {
                                IconButton(
                                    onClick = {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText(entry.title, entry.noteBody))
                                        ToastEngine.show("Catatan disalin", entry.title, ToastKind.SUCCESS, ctx = ctx)
                                    },
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin catatan", tint = t.palette.muted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (selectedEntries.isNotEmpty()) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { selectedEntryIds = emptySet() }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Batal pilih", tint = t.palette.text)
                                }
                                Text("${selectedEntries.size} dipilih", color = t.palette.text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                IconButton(onClick = {
                                    selectedEntryIds = if (selectedEntryIds.size == channelEntries.size) emptySet()
                                    else channelEntries.map { it.id }.toSet()
                                }) {
                                    Icon(Icons.Rounded.SelectAll, contentDescription = "Pilih semua", tint = t.accent)
                                }
                            }
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ChannelBarAction("Ubah Nama", Icons.Rounded.DriveFileRenameOutline, !busy) { showRenameEntriesDialog = true }
                                ChannelBarAction("Pindah", Icons.AutoMirrored.Rounded.DriveFileMove, !busy) { targetPickerModeIsCopy = false }
                                ChannelBarAction("Salin", Icons.Rounded.ContentCopy, !busy) { targetPickerModeIsCopy = true }
                                ChannelBarAction("Hapus", Icons.Rounded.Delete, !busy, Color(0xFFEF4444)) { deletingEntriesConfirm = true }
                            }
                        }
                    }
                }
            }
        }
    }

    editingChannel?.let { ch ->
        PrivateChannelEditorDialog(
            initialName = ch.name,
            initialDescription = ch.description,
            isEdit = true,
            onDismiss = { editingChannel = null },
            onConfirm = { newName, newDesc ->
                Graph.privateChannels.renameOrEditChannel(ch.id, newName, newDesc)
                editingChannel = null
                ToastEngine.show("Channel diperbarui", newName, ToastKind.SUCCESS, ctx = ctx)
            },
        )
    }

    deletingChannel?.let { ch ->
        AlertDialog(
            onDismissRequest = { deletingChannel = null },
            title = { Text("Hapus Channel \"${ch.name}\"?") },
            text = { Text("Seluruh catatan & daftar referensi di dalam channel ini akan dihapus. File asli di cloud tidak terhapus.") },
            confirmButton = {
                TextButton(onClick = {
                    Graph.privateChannels.deleteChannel(ch.id)
                    if (openedChannelId == ch.id) onOpenChannel(null)
                    deletingChannel = null
                    ToastEngine.show("Channel dihapus", ch.name, ToastKind.INFO, ctx = ctx)
                }) {
                    Text("Hapus", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { deletingChannel = null }) { Text("Batal") } },
        )
    }

    if (showNewNoteDialog && openedChannel != null) {
        ChannelNoteEditorDialog(
            isEdit = false,
            onDismiss = { showNewNoteDialog = false },
            onConfirm = { title, body ->
                Graph.privateChannels.addNote(
                    channelId = openedChannel.id,
                    title = title,
                    body = body,
                    originDeviceTag = DeviceTagManager.activeDeviceName(ctx, settings),
                )
                showNewNoteDialog = false
                ToastEngine.show("Catatan disimpan", title.ifBlank { "Catatan Pribadi" }, ToastKind.SUCCESS, ctx = ctx)
            },
        )
    }

    editingNote?.let { note ->
        ChannelNoteEditorDialog(
            initialTitle = note.title,
            initialBody = note.noteBody,
            isEdit = true,
            onDismiss = { editingNote = null },
            onConfirm = { title, body ->
                Graph.privateChannels.updateNote(note.id, title, body)
                editingNote = null
                ToastEngine.show("Catatan diperbarui", title, ToastKind.SUCCESS, ctx = ctx)
            },
        )
    }

    if (showRenameEntriesDialog && openedChannel != null) {
        val selected = entries.filter { it.channelId == openedChannel.id && it.id in selectedEntryIds }
        UnifiedRenameDialog(
            title = "Ubah Nama Entri Channel",
            targetNames = selected.map { it.title },
            isFolder = false,
            onDismiss = { showRenameEntriesDialog = false },
            onConfirm = { pattern ->
                showRenameEntriesDialog = false
                busy = true
                scope.launch {
                    val targets = CloudFileManager.buildBatchTargetNames(selected.map { it.title }, pattern, preserveExtension = true)
                    var cloudFailed = 0
                    selected.forEachIndexed { idx, e ->
                        val nextName = targets[idx]
                        val cloud = e.toCloudMediaItemOrNull()
                        if (cloud != null) {
                            val res = CloudFileManager.renameCloudItems(ctx, settings, listOf(cloud), nextName)
                            cloudFailed += res.failed
                        } else {
                            Graph.privateChannels.renameEntry(e.id, nextName)
                        }
                    }
                    busy = false
                    selectedEntryIds = emptySet()
                    ToastEngine.show(
                        title = "Ubah Nama Selesai",
                        message = if (cloudFailed == 0) "${selected.size} item diperbarui" else "$cloudFailed item cloud gagal diubah",
                        kind = if (cloudFailed == 0) ToastKind.SUCCESS else ToastKind.WARNING,
                        ctx = ctx,
                    )
                }
            },
        )
    }

    targetPickerModeIsCopy?.let { isCopyDefault ->
        if (openedChannel != null) {
            val selected = entries.filter { it.channelId == openedChannel.id && it.id in selectedEntryIds }
            CrossTargetPickerSheet(
                title = if (isCopyDefault) "Salin ${selected.size} Item" else "Pindah ${selected.size} Item",
                initialCopy = isCopyDefault,
                settings = settings,
                channels = channels,
                knownDevices = knownDevices,
                initialPreferChannel = false,
                onCreateChannel = { n, d -> Graph.privateChannels.createChannel(n, d) },
                onDismiss = { targetPickerModeIsCopy = null },
                onConfirm = { choice ->
                    targetPickerModeIsCopy = null
                    busy = true
                    scope.launch {
                        when (choice) {
                            is CrossTargetChoice.Channel -> {
                                if (choice.isCopy) {
                                    Graph.privateChannels.copyEntriesToChannel(selected.map { it.id }, choice.channelId)
                                } else {
                                    Graph.privateChannels.moveEntriesToChannel(selected.map { it.id }, choice.channelId)
                                }
                                busy = false
                                selectedEntryIds = emptySet()
                                ToastEngine.show(
                                    title = if (choice.isCopy) "Disalin ke Channel" else "Dipindah ke Channel",
                                    message = "${selected.size} item → ${choice.channelName}",
                                    kind = ToastKind.SUCCESS,
                                    ctx = ctx,
                                )
                            }
                            is CrossTargetChoice.DeviceFolder -> {
                                val res = CloudFileManager.transferChannelEntriesToDeviceFolder(
                                    ctx = ctx,
                                    settings = settings,
                                    entries = selected,
                                    deviceFolder = choice.fullFolderPath,
                                    allLocalMedia = allLocalMedia,
                                    isMove = !choice.isCopy,
                                )
                                busy = false
                                if (res.consentIntentSender != null) {
                                    onRequestConsent(res.consentIntentSender) {
                                        selectedEntryIds = emptySet()
                                    }
                                } else {
                                    selectedEntryIds = emptySet()
                                    ToastEngine.show(
                                        title = if (choice.isCopy) "Salin ke Folder HP" else "Pindah ke Folder HP",
                                        message = "${res.succeeded} berhasil, ${res.failed} gagal → ${choice.fullFolderPath}",
                                        kind = if (res.failed == 0) ToastKind.SUCCESS else ToastKind.WARNING,
                                        ctx = ctx,
                                    )
                                }
                            }
                        }
                    }
                },
            )
        }
    }

    if (deletingEntriesConfirm && openedChannel != null) {
        val count = selectedEntryIds.size
        AlertDialog(
            onDismissRequest = { deletingEntriesConfirm = false },
            title = { Text("Hapus $count Item dari Channel?") },
            text = { Text("Item yang dipilih akan dihapus dari daftar Channel Pribadi.") },
            confirmButton = {
                TextButton(onClick = {
                    Graph.privateChannels.deleteEntries(selectedEntryIds)
                    selectedEntryIds = emptySet()
                    deletingEntriesConfirm = false
                    ToastEngine.show("Item dihapus", "$count item dihapus dari channel", ToastKind.INFO, ctx = ctx)
                }) {
                    Text("Hapus", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { deletingEntriesConfirm = false }) { Text("Batal") } },
        )
    }
}

@Composable
private fun ChannelBarAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    tint: Color = Nx.tokens.accent,
    onClick: () -> Unit,
) {
    val bg = tint.copy(alpha = if (enabled) 0.14f else 0.06f)
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(bg)
            .combinedClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
            Text(label, color = tint, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
        }
    }
}
