package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FlipToBack
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MagicResult
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SelectionActionId
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val infoDateFmt = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss", Locale("id"))

internal fun selectionActionIcon(id: SelectionActionId): ImageVector = when (id) {
    SelectionActionId.OPEN_WITH -> Icons.AutoMirrored.Rounded.OpenInNew
    SelectionActionId.SHARE -> Icons.Rounded.Share
    SelectionActionId.UPLOAD -> Icons.Rounded.Upload
    SelectionActionId.MOVE -> Icons.AutoMirrored.Rounded.DriveFileMove
    SelectionActionId.COPY -> Icons.Rounded.ContentCopy
    SelectionActionId.RENAME -> Icons.Rounded.DriveFileRenameOutline
    SelectionActionId.TO_CHANNEL -> Icons.Rounded.Campaign
    SelectionActionId.COMPRESS -> Icons.Rounded.FolderZip
    SelectionActionId.SAFE -> Icons.Rounded.Lock
    SelectionActionId.INFO -> Icons.Rounded.Info
    SelectionActionId.DELETE -> Icons.Rounded.Delete
}

/**
 * Bilah Mode Pilih lanjut: jumlah + total ukuran, pilih semua / balik / per tanggal,
 * tombol kustom yang bisa dipilih & diurutkan pengguna.
 */
@Composable
fun SelectionBarExtended(
    selectedItems: List<MediaItem>,
    actionOrder: List<SelectionActionId>,
    enabledActions: Set<SelectionActionId>,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onConfigureActions: () -> Unit,
    onAction: (SelectionActionId) -> Unit,
) {
    val t = Nx.tokens
    var menuOpen by remember { mutableStateOf(false) }
    val totalSize = remember(selectedItems) { selectedItems.sumOf { it.size.coerceAtLeast(0L) } }
    val visibleActions = remember(actionOrder, enabledActions) {
        actionOrder.filter { it in enabledActions }
    }

    val barShape = RoundedCornerShape(26.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(10.dp, barShape, ambientColor = t.accent.copy(alpha = 0.14f), spotColor = Color.Black.copy(alpha = 0.18f))
            .clip(barShape)
            .background(t.palette.surface.copy(alpha = 0.96f))
            .border(1.dp, t.accent.copy(alpha = 0.22f), barShape),
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onCancel, modifier = Modifier.testTag("sel_ext_cancel")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Batal pilih", tint = t.palette.text)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "${selectedItems.size} dipilih",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                        maxLines = 1,
                    )
                    Text(
                        humanSize(totalSize),
                        color = t.palette.muted,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("sel_ext_quick_menu")) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = "Opsi pilih cepat", tint = t.accent)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Pilih semua") },
                            leadingIcon = { Icon(Icons.Rounded.SelectAll, null) },
                            onClick = { menuOpen = false; onSelectAll() },
                        )
                        DropdownMenuItem(
                            text = { Text("Balik pilihan") },
                            leadingIcon = { Icon(Icons.Rounded.FlipToBack, null) },
                            onClick = { menuOpen = false; onInvertSelection() },
                        )
                        DropdownMenuItem(
                            text = { Text("Ketuk tanggal di grid untuk pilih per grup", fontSize = 11.5.sp) },
                            enabled = false,
                            onClick = {},
                        )
                    }
                }
                IconButton(onClick = onConfigureActions, modifier = Modifier.testTag("sel_ext_config_btn")) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Atur tombol aksi", tint = t.palette.text)
                }
            }

            if (visibleActions.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    visibleActions.forEach { act ->
                        val isDelete = act == SelectionActionId.DELETE
                        val isPrimary = act == SelectionActionId.UPLOAD
                        val bg = when {
                            isDelete -> Color(0xFFEF4444)
                            isPrimary -> t.accent
                            else -> t.accent.copy(alpha = 0.14f)
                        }
                        val fg = if (isDelete || isPrimary) Color.White else t.accent
                        val singleOnly = act == SelectionActionId.OPEN_WITH || act == SelectionActionId.INFO
                        val active = !singleOnly || selectedItems.size == 1
                        Row(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(if (active) bg else t.palette.surface.copy(alpha = 0.5f))
                                .border(
                                    1.dp,
                                    if (isDelete || isPrimary || !active) Color.Transparent else t.accent.copy(alpha = 0.3f),
                                    CircleShape,
                                )
                                .clickable(enabled = active) { onAction(act) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("sel_act_${act.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                selectionActionIcon(act),
                                contentDescription = act.label,
                                tint = if (active) fg else t.palette.muted.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                act.label,
                                color = if (active) fg else t.palette.muted.copy(alpha = 0.6f),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Dialog kustomisasi tombol & urutan aksi di Mode Pilih. */
@Composable
fun SelectionActionOrderDialog(
    initialOrder: List<SelectionActionId>,
    initialEnabled: Set<SelectionActionId>,
    onDismiss: () -> Unit,
    onSave: (order: List<SelectionActionId>, enabled: Set<SelectionActionId>) -> Unit,
) {
    val t = Nx.tokens
    var order by remember { mutableStateOf(initialOrder) }
    var enabled by remember { mutableStateOf(initialEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tombol & Urutan Aksi Pilih", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "Centang tombol yang ingin ditampilkan dan gunakan panah untuk mengubah urutan.",
                    color = t.palette.muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                order.forEachIndexed { idx, act ->
                    val checked = act in enabled
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(t.palette.surface.copy(alpha = 0.65f))
                            .padding(start = 4.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { on ->
                                enabled = if (on) enabled + act else enabled - act
                            },
                        )
                        Icon(selectionActionIcon(act), null, tint = if (checked) t.accent else t.palette.muted, modifier = Modifier.size(18.dp))
                        Text(
                            act.label,
                            color = if (checked) t.palette.text else t.palette.muted,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = {
                                if (idx > 0) {
                                    val m = order.toMutableList()
                                    val tmp = m[idx - 1]
                                    m[idx - 1] = m[idx]
                                    m[idx] = tmp
                                    order = m
                                }
                            },
                            enabled = idx > 0,
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, "Geser ke atas", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                if (idx < order.lastIndex) {
                                    val m = order.toMutableList()
                                    val tmp = m[idx + 1]
                                    m[idx + 1] = m[idx]
                                    m[idx] = tmp
                                    order = m
                                }
                            },
                            enabled = idx < order.lastIndex,
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, "Geser ke bawah", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (idx < order.lastIndex) HorizontalDivider(color = Color.Transparent, modifier = Modifier.height(2.dp))
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    order = SelectionActionId.defaultOrder
                    enabled = SelectionActionId.entries.toSet()
                }) { Text("Reset") }
                TextButton(onClick = onDismiss) { Text("Batal") }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(order, enabled) }, modifier = Modifier.testTag("sel_cfg_save_btn")) {
                Text("Simpan", fontWeight = FontWeight.Bold)
            }
        },
    )
}

/** Pill bawah kaca untuk Urungkan hapus/pindah lokal sebelum dieksekusi. */
@Composable
fun UndoBanner(
    message: String,
    modifier: Modifier = Modifier,
    onUndo: () -> Unit,
    onExecuteNow: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    GlassSurface(
        modifier = modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .testTag("undo_banner"),
        shape = CircleShape,
        strong = true,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                message,
                color = t.palette.text,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onExecuteNow != null) {
                TextButton(onClick = onExecuteNow) {
                    Text("Sekarang", color = t.palette.muted, fontSize = 12.sp)
                }
            }
            Row(
                Modifier
                    .heightIn(min = 42.dp)
                    .clip(CircleShape)
                    .background(t.accent)
                    .clickable(onClick = onUndo)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("undo_banner_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.Undo, contentDescription = "Urungkan", tint = Color.White, modifier = Modifier.size(16.dp))
                Text("Urungkan", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }
    }
}

/** Dialog rincian informasi berkas media + Magic Bytes + tombol Salin per baris. */
@Composable
fun MediaInfoDialog(
    item: MediaItem,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens
    var magic by remember(item.id) {
        mutableStateOf(
            MagicBytesInspector.getCachedLocal(item.id, item.size)
                ?: MagicBytesInspector.quickFilenameCheck(item.name)
                ?: MagicResult(MagicStatus.PENDING),
        )
    }
    LaunchedEffect(item.id) {
        if (magic.status == MagicStatus.PENDING) {
            magic = MagicBytesInspector.inspectLocalCached(ctx, item.id, item.size, item.uri, item.name, item.mime)
        }
    }
    val dateStr = remember(item.dateMs) {
        if (item.dateMs > 0L) Instant.ofEpochMilli(item.dateMs).atZone(ZoneId.systemDefault()).format(infoDateFmt) else "—"
    }
    val statusText = when (magic.status) {
        MagicStatus.PENDING -> "Memeriksa Magic Bytes…"
        MagicStatus.DISGUISED_FILE -> "Samaran! Terdeteksi: ${magic.detectedLabel}"
        else -> magic.detectedLabel.ifBlank { "Sesuai ekstensi" }
    }
    val rows = remember(item, dateStr, statusText) {
        buildList {
            add("Nama Berkas" to item.name)
            add("Ukuran" to humanSize(item.size))
            add("Tipe MIME" to item.mime.ifBlank { if (item.isVideo) "video/*" else "image/*" })
            if (item.width > 0 && item.height > 0) add("Resolusi" to "${item.width} × ${item.height} px")
            add("Tanggal & Jam" to dateStr)
            add("Album / Folder" to item.bucket.ifBlank { "—" })
            add("Magic Bytes" to statusText)
            add("Jalur URI" to item.uri.toString())
        }
    }

    var copiedKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(copiedKey) {
        if (copiedKey != null) {
            kotlinx.coroutines.delay(1500L)
            copiedKey = null
        }
    }
    fun copyRow(label: String, value: String, key: String = label) {
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
        copiedKey = key
        android.widget.Toast.makeText(ctx, "$label disalin", android.widget.Toast.LENGTH_SHORT).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Info Berkas", fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = {
                        val all = rows.joinToString("\n") { "${it.first}: ${it.second}" }
                        copyRow("Semua metadata", all, "__all__")
                    },
                    modifier = Modifier.testTag("sel_info_copy_all_btn"),
                ) {
                    Icon(
                        imageVector = if (copiedKey == "__all__") Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "Salin semua metadata",
                        tint = if (copiedKey == "__all__") Color(0xFF16A34A) else t.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (copiedKey == "__all__") " Disalin" else " Salin Semua",
                        color = if (copiedKey == "__all__") Color(0xFF16A34A) else t.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rows.forEach { (label, value) ->
                    val highlight = label == "Magic Bytes" && magic.status == MagicStatus.DISGUISED_FILE
                    InfoRow(
                        label = label,
                        value = value,
                        highlight = highlight,
                        copied = copiedKey == label,
                        onCopy = { copyRow(label, value) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup", fontWeight = FontWeight.Bold) }
        },
    )
}

@Composable
private fun InfoRow(
    label: String,
    value: String,
    highlight: Boolean = false,
    copied: Boolean = false,
    onCopy: () -> Unit = {},
) {
    val t = Nx.tokens
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, color = t.palette.muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Text(
                value,
                color = if (highlight) Color(0xFFD97706) else t.palette.text,
                fontSize = 12.5.sp,
                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.testTag("sel_info_copy_${label.lowercase().replace(' ', '_')}"),
        ) {
            Icon(
                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = "Salin $label",
                tint = if (copied) Color(0xFF16A34A) else t.palette.muted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Dialog ganti nama berkas media lokal. */
@Composable
fun RenameMediaDialog(
    item: MediaItem,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
) {
    var text by remember(item.id) { mutableStateOf(item.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ganti Nama Berkas", fontWeight = FontWeight.ExtraBold) },
        text = {
            GlassField(
                value = text,
                onValueChange = { text = it },
                label = "Nama baru (sertakan ekstensi)",
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
        confirmButton = {
            TextButton(
                onClick = { val v = text.trim(); if (v.isNotEmpty()) onRename(v) },
                enabled = text.trim().isNotEmpty() && text.trim() != item.name,
                modifier = Modifier.testTag("rename_media_confirm_btn"),
            ) { Text("Simpan", fontWeight = FontWeight.Bold) }
        },
    )
}
