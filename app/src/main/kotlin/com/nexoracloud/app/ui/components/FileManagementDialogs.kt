package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nexoracloud.app.data.CloudFileManager
import com.nexoracloud.app.data.DeviceTagManager
import com.nexoracloud.app.data.PrivateChannel
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.theme.Nx

sealed interface CrossTargetChoice {
    data class DeviceFolder(val fullFolderPath: String, val isCopy: Boolean) : CrossTargetChoice
    data class Channel(val channelId: String, val channelName: String, val isCopy: Boolean) : CrossTargetChoice
}

@Composable
fun UnifiedRenameDialog(
    title: String,
    targetNames: List<String>,
    isFolder: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val t = Nx.tokens
    val isBatch = targetNames.size > 1
    var input by remember(targetNames) {
        mutableStateOf(
            if (isBatch) {
                if (isFolder) "Folder_Baru" else "File"
            } else {
                targetNames.firstOrNull().orEmpty()
            },
        )
    }
    val previews = remember(input, targetNames, isFolder) {
        CloudFileManager.buildBatchTargetNames(
            originals = targetNames.take(3),
            inputPattern = input.ifBlank { if (isFolder) "Folder" else "File" },
            preserveExtension = !isFolder,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null, tint = t.accent) },
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (isBatch) {
                        "Ubah nama massal ${targetNames.size} item. Gunakan awalan (otomatis _01, _02) atau sertakan {name}."
                    } else {
                        "Masukkan nama baru untuk \"${targetNames.firstOrNull().orEmpty()}\":"
                    },
                    fontSize = 13.sp,
                    color = t.palette.muted,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    label = { Text(if (isBatch) "Awalan / Pola Nama" else "Nama Baru") },
                    modifier = Modifier.fillMaxWidth().testTag("unified_rename_input"),
                )
                if (previews.isNotEmpty() && input.isNotBlank()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(t.accent.copy(alpha = 0.08f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text("Pratinjau:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = t.accent)
                        previews.forEach { p ->
                            Text("• $p", fontSize = 12.sp, color = t.palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (targetNames.size > 3) {
                            Text("... +${targetNames.size - 3} item lainnya", fontSize = 11.sp, color = t.palette.muted)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (input.isNotBlank()) onConfirm(input.trim()) },
                enabled = input.isNotBlank(),
                modifier = Modifier.testTag("unified_rename_confirm"),
            ) {
                Text("Simpan", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
    )
}

@Composable
fun CrossTargetPickerSheet(
    title: String,
    initialCopy: Boolean,
    settings: SettingsStore,
    channels: List<PrivateChannel>,
    knownDevices: List<String>,
    initialPreferChannel: Boolean = false,
    allowModeSwitch: Boolean = true,
    onCreateChannel: (name: String, desc: String) -> PrivateChannel,
    onDismiss: () -> Unit,
    onConfirm: (CrossTargetChoice) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val currentDevice = remember { DeviceTagManager.activeDeviceName(ctx, settings) }
    val allDevices = remember(currentDevice, knownDevices) {
        (listOf(currentDevice) + knownDevices).map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }

    var isCopy by remember { mutableStateOf(initialCopy) }
    var targetTab by remember { mutableStateOf(if (initialPreferChannel) 1 else 0) } // 0 = Folder HP, 1 = Channel Pribadi
    var selectedDevice by remember { mutableStateOf(currentDevice) }
    var subfolderInput by remember { mutableStateOf("Arsip") }
    var selectedChannelId by remember(channels) { mutableStateOf(channels.firstOrNull()?.id.orEmpty()) }
    var showInlineNewChannel by remember { mutableStateOf(false) }
    var newChannelName by remember { mutableStateOf("") }

    val resolvedFolder = remember(selectedDevice, subfolderInput) {
        DeviceTagManager.joinFolder(selectedDevice, subfolderInput)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), strong = true) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 600.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(t.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (isCopy) Icons.Rounded.ContentCopy else Icons.AutoMirrored.Rounded.DriveFileMove,
                                contentDescription = null,
                                tint = t.accent,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(title, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text("Pilih tujuan Folder HP atau Channel Pribadi", color = t.palette.muted, fontSize = 12.sp)
                        }
                    }

                    if (allowModeSwitch) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(false to "Pindah (Move)", true to "Salin (Copy)").forEach { (copyVal, lbl) ->
                                val active = isCopy == copyVal
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (active) t.accent.copy(alpha = 0.16f) else t.palette.surface.copy(alpha = 0.45f))
                                        .border(1.dp, if (active) t.accent else t.palette.muted.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                                        .clickable { isCopy = copyVal }
                                        .testTag(if (copyVal) "target_mode_copy" else "target_mode_move"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(lbl, color = if (active) t.accent else t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }
                    }

                    // Tab Tujuan: Folder HP vs Channel Pribadi
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Folder HP / Cloud", 1 to "Channel Pribadi").forEach { (idx, lbl) ->
                            val active = targetTab == idx
                            Box(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (active) t.accent else t.palette.surface.copy(alpha = 0.5f))
                                    .clickable { targetTab = idx }
                                    .testTag(if (idx == 0) "target_tab_device" else "target_tab_channel"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(
                                        if (idx == 0) Icons.Rounded.PhoneAndroid else Icons.Rounded.Campaign,
                                        contentDescription = null,
                                        tint = if (active) Color.White else t.palette.muted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        lbl,
                                        color = if (active) Color.White else t.palette.text,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                    )
                                }
                            }
                        }
                    }

                    if (targetTab == 0) {
                        Text("Pilih Folder Perangkat (HP):", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            allDevices.forEach { dev ->
                                val selected = selectedDevice.equals(dev, ignoreCase = true)
                                Box(
                                    Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) t.accent else t.palette.surface.copy(alpha = 0.55f))
                                        .border(1.dp, if (selected) t.accent else t.palette.muted.copy(alpha = 0.25f), CircleShape)
                                        .clickable { selectedDevice = dev }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = if (selected) Color.White else t.accent, modifier = Modifier.size(16.dp))
                                        Text(
                                            if (dev.equals(currentDevice, true)) "$dev (HP Ini)" else dev,
                                            color = if (selected) Color.White else t.palette.text,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = subfolderInput,
                            onValueChange = { subfolderInput = it },
                            singleLine = true,
                            label = { Text("Subfolder tujuan (kosongkan untuk root HP)") },
                            modifier = Modifier.fillMaxWidth().testTag("target_subfolder_input"),
                        )

                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf("Kamera", "Dokumen", "Unduhan", "Arsip", "").forEach { preset ->
                                val label = preset.ifBlank { "Root HP" }
                                Box(
                                    Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(t.accent.copy(alpha = 0.1f))
                                        .clickable { subfolderInput = preset }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(label, color = t.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(t.accent.copy(alpha = 0.10f))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Folder, contentDescription = null, tint = t.accent, modifier = Modifier.size(18.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Path tujuan:", fontSize = 11.sp, color = t.palette.muted)
                                Text(resolvedFolder.ifBlank { "Root" }, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = t.palette.text)
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Pilih Channel Pribadi:", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            TextButton(
                                onClick = { showInlineNewChannel = !showInlineNewChannel },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("target_new_channel_toggle"),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Buat Baru", fontWeight = FontWeight.Bold)
                            }
                        }

                        if (showInlineNewChannel) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = newChannelName,
                                    onValueChange = { newChannelName = it },
                                    singleLine = true,
                                    label = { Text("Nama Channel Baru") },
                                    modifier = Modifier.weight(1f).testTag("target_inline_channel_name"),
                                )
                                TextButton(
                                    onClick = {
                                        if (newChannelName.isNotBlank()) {
                                            val ch = onCreateChannel(newChannelName.trim(), "")
                                            selectedChannelId = ch.id
                                            newChannelName = ""
                                            showInlineNewChannel = false
                                        }
                                    },
                                    enabled = newChannelName.isNotBlank(),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Buat", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        channels.forEach { ch ->
                            val picked = ch.id == selectedChannelId
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (picked) t.accent.copy(alpha = 0.14f) else t.palette.surface.copy(alpha = 0.45f))
                                    .border(1.dp, if (picked) t.accent else Color.Transparent, RoundedCornerShape(14.dp))
                                    .clickable { selectedChannelId = ch.id }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = picked, onClick = { selectedChannelId = ch.id })
                                Column(Modifier.weight(1f)) {
                                    Text(ch.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    if (ch.description.isNotBlank()) {
                                        Text(ch.description, color = t.palette.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (picked) Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = t.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Batal")
                        }
                        Spacer(Modifier.width(8.dp))
                        val canConfirm = if (targetTab == 0) resolvedFolder.isNotBlank() else selectedChannelId.isNotBlank()
                        TextButton(
                            enabled = canConfirm,
                            onClick = {
                                if (targetTab == 0) {
                                    onConfirm(CrossTargetChoice.DeviceFolder(resolvedFolder, isCopy))
                                } else {
                                    val ch = channels.firstOrNull { it.id == selectedChannelId }
                                    if (ch != null) {
                                        onConfirm(CrossTargetChoice.Channel(ch.id, ch.name, isCopy))
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("target_confirm_button"),
                        ) {
                            Text(if (isCopy) "Salin Sekarang" else "Pindah Sekarang", fontWeight = FontWeight.Bold, color = t.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PrivateChannelEditorDialog(
    initialName: String = "",
    initialDescription: String = "",
    isEdit: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String) -> Unit,
) {
    val t = Nx.tokens
    var name by remember(initialName) { mutableStateOf(initialName) }
    var desc by remember(initialDescription) { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Campaign, contentDescription = null, tint = t.accent) },
        title = { Text(if (isEdit) "Edit Channel Pribadi" else "Buat Channel Pribadi", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Nama Channel") },
                    modifier = Modifier.fillMaxWidth().testTag("channel_editor_name"),
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    minLines = 2,
                    maxLines = 4,
                    label = { Text("Deskripsi (opsional)") },
                    modifier = Modifier.fillMaxWidth().testTag("channel_editor_desc"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim(), desc.trim()) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("channel_editor_confirm"),
            ) {
                Text(if (isEdit) "Simpan" else "Buat", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
    )
}

@Composable
fun ChannelNoteEditorDialog(
    initialTitle: String = "",
    initialBody: String = "",
    isEdit: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (title: String, body: String) -> Unit,
) {
    val t = Nx.tokens
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var body by remember(initialBody) { mutableStateOf(initialBody) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "Edit Catatan" else "Tambah Catatan ke Channel", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    label = { Text("Judul Catatan (opsional)") },
                    modifier = Modifier.fillMaxWidth().testTag("note_editor_title"),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    minLines = 4,
                    maxLines = 8,
                    label = { Text("Isi Catatan") },
                    modifier = Modifier.fillMaxWidth().testTag("note_editor_body"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (body.isNotBlank() || title.isNotBlank()) onConfirm(title.trim(), body.trim()) },
                enabled = body.isNotBlank() || title.isNotBlank(),
                modifier = Modifier.testTag("note_editor_confirm"),
            ) {
                Text("Simpan", fontWeight = FontWeight.Bold, color = t.accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
    )
}
