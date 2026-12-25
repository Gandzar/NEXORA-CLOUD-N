package com.nexoracloud.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Size
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nexoracloud.app.data.engines.ConflictPolicy
import com.nexoracloud.app.data.engines.DuplicateGroup
import com.nexoracloud.app.data.engines.DuplicateRecommendation
import com.nexoracloud.app.data.engines.EndpointRef
import com.nexoracloud.app.data.engines.EngineQueueState
import com.nexoracloud.app.data.engines.FileEntry
import com.nexoracloud.app.data.engines.ProviderId
import com.nexoracloud.app.data.engines.RestoreMode
import com.nexoracloud.app.data.engines.RestoreOptions
import com.nexoracloud.app.data.engines.VerificationResult
import com.nexoracloud.app.data.engines.normalizePath
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EngineSkeletonList(
    count: Int = 4,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    val transition = rememberInfiniteTransition(label = "engine_shimmer")
    val shift by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer_x",
    )
    val baseColor = t.palette.surface.copy(alpha = if (t.isDark) 0.55f else 0.72f)
    val hiColor = t.accent.copy(alpha = if (t.isDark) 0.22f else 0.14f)
    val brush = Brush.linearGradient(
        colors = listOf(baseColor, hiColor, baseColor),
        start = androidx.compose.ui.geometry.Offset(shift, 0f),
        end = androidx.compose.ui.geometry.Offset(shift + 320f, 160f),
    )
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(brush)
                    .border(1.dp, t.palette.muted.copy(alpha = 0.12f), RoundedCornerShape(18.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(t.palette.muted.copy(alpha = 0.18f)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.68f)
                                .height(13.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(t.palette.muted.copy(alpha = 0.20f)),
                        )
                        Box(
                            Modifier
                                .fillMaxWidth(0.42f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(t.palette.muted.copy(alpha = 0.14f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EngineQueueBanner(
    state: EngineQueueState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    if (!state.running && state.lastSummary.isBlank() && state.error.isBlank()) return
    GlassSurface(modifier = modifier.fillMaxWidth(), strong = true) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (state.running) {
                            if (state.paused) "Dijeda: ${state.title}" else state.title
                        } else if (state.error.isNotBlank()) "Perhatian" else "Antrean Selesai",
                        color = if (state.error.isNotBlank()) Color(0xFFEF5350) else t.palette.text,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = when {
                        state.running && state.detail.isNotBlank() -> state.detail
                        state.running && state.total > 0 -> "${state.done}/${state.total} berkas"
                        state.error.isNotBlank() -> state.error
                        else -> state.lastSummary
                    }
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            color = t.palette.muted,
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state.running) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { if (state.paused) onResume() else onPause() },
                            modifier = Modifier.testTag(if (state.paused) "queue_resume_button" else "queue_pause_button"),
                        ) {
                            Icon(
                                if (state.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = if (state.paused) "Lanjutkan" else "Jeda",
                                tint = t.accent,
                            )
                        }
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("queue_cancel_button"),
                        ) {
                            Icon(
                                Icons.Rounded.Stop,
                                contentDescription = "Batalkan antrean",
                                tint = Color(0xFFEF5350),
                            )
                        }
                    }
                }
            }
            if (state.running) {
                if (state.total > 0) {
                    LinearProgressIndicator(
                        progress = { (state.done.toFloat() / state.total.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = if (state.paused) Color(0xFFFFB300) else t.accent,
                        trackColor = t.accent.copy(alpha = 0.16f),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = if (state.paused) Color(0xFFFFB300) else t.accent,
                        trackColor = t.accent.copy(alpha = 0.16f),
                    )
                }
            }
        }
    }
}

@Composable
fun EngineEntryThumb(
    entry: FileEntry,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens
    var bmp by remember(entry.previewUri, entry.path) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(entry.previewUri, entry.path) {
        val raw = entry.previewUri ?: return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(raw)
                if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content") {
                    ctx.contentResolver.loadThumbnail(uri, Size(240, 240), null)
                } else if (uri.scheme == "file" && uri.path != null) {
                    val f = File(uri.path!!)
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.absolutePath, opts)
                    val sample = maxOf(1, maxOf(opts.outWidth, opts.outHeight) / 240)
                    BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                } else {
                    ctx.contentResolver.openInputStream(uri)?.use { inp ->
                        BitmapFactory.decodeStream(inp)
                    }
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(t.accent.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        val ready = bmp
        if (ready != null) {
            Image(
                bitmap = ready.asImageBitmap(),
                contentDescription = entry.path,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Icon(
                Icons.Rounded.InsertDriveFile,
                contentDescription = entry.path,
                tint = t.accent,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

private fun formatDateTime(ms: Long): String {
    if (ms <= 0L) return "Tanggal tidak tersedia"
    return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(ms))
}

/* ---------- Modal 3 Opsi Restore ---------- */

@Composable
fun RestoreModeDialog(
    recordCount: Int,
    defaultMode: RestoreMode,
    defaultConflict: ConflictPolicy,
    onDismiss: () -> Unit,
    onConfirm: (RestoreOptions) -> Unit,
) {
    val t = Nx.tokens
    var mode by remember { mutableStateOf(defaultMode) }
    var conflict by remember { mutableStateOf(defaultConflict) }
    var destProvider by remember { mutableStateOf(ProviderId.LOCAL) }
    var destFolder by remember { mutableStateOf("NexoraRestore") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.palette.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Pilih Tujuan Restore", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("$recordCount berkas dari manifest backup", color = t.palette.muted, fontSize = 12.sp)
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RestoreMode.entries.forEach { option ->
                    val selected = mode == option
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) t.accent.copy(alpha = 0.14f)
                                else t.palette.muted.copy(alpha = 0.06f),
                            )
                            .border(
                                1.dp,
                                if (selected) t.accent else Color.Transparent,
                                RoundedCornerShape(14.dp),
                            )
                            .clickable { mode = option }
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                            .testTag("restore_mode_${option.key}"),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(selected = selected, onClick = { mode = option })
                        Column(Modifier.weight(1f)) {
                            Text(option.label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(option.description, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 16.sp)
                        }
                    }
                }
                if (mode != RestoreMode.RESTORE_ORIGINAL) {
                    Text("Penyimpanan tujuan", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ProviderId.localProviders.forEach { p ->
                            val sel = destProvider == p
                            Box(
                                Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) t.accent else t.palette.muted.copy(alpha = 0.12f))
                                    .clickable { destProvider = p }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    p.label,
                                    color = if (sel) Color.White else t.palette.text,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = destFolder,
                        onValueChange = { destFolder = it },
                        label = { Text("Folder tujuan baru") },
                        placeholder = { Text("Contoh: Download/RestoreNexora") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("restore_dest_folder_input"),
                    )
                }
                Text("Jika file sudah ada di tujuan", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConflictPolicy.entries.forEach { c ->
                        val sel = conflict == c
                        Box(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) t.accent.copy(alpha = 0.16f) else t.palette.muted.copy(alpha = 0.08f))
                                .border(1.dp, if (sel) t.accent else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable { conflict = c }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(c.label, color = t.palette.text, fontSize = 11.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        },
        confirmButton = {
            PrimaryButton(
                text = "Mulai Restore",
                onClick = {
                    val dest = if (mode == RestoreMode.RESTORE_ORIGINAL) null else {
                        EndpointRef(destProvider, runCatching { normalizePath(destFolder) }.getOrDefault("NexoraRestore"))
                    }
                    onConfirm(RestoreOptions(mode = mode, destination = dest, conflict = conflict))
                },
                modifier = Modifier.testTag("restore_confirm_button"),
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal", color = t.palette.muted) }
        },
    )
}

/* ---------- Modal Preview Wajib Smart Duplicate Finder ---------- */

@Composable
fun DuplicatePreviewDialog(
    group: DuplicateGroup,
    onDismiss: () -> Unit,
    onConfirmDelete: (List<FileEntry>) -> Unit,
) {
    val t = Nx.tokens
    var selectedIdx by remember { mutableIntStateOf(0) }
    val safeIdx = selectedIdx.coerceIn(0, (group.locations.size - 1).coerceAtLeast(0))
    val recommendedDeletes = remember(group) {
        group.locations.filter { it.recommendation == DuplicateRecommendation.DELETE }.map { it.file }
    }
    var confirmChecked by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(24.dp),
            strong = true,
        ) {
            Column(
                Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Preview Duplikat Wajib", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            "${group.locations.size} lokasi identik · Hemat ${humanSize(group.reclaimableBytes)}",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("dup_preview_close")) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup", tint = t.palette.text)
                    }
                }

                // Preview besar item aktif (carousel selector)
                val activeLoc = group.locations[safeIdx]
                val isKeep = activeLoc.recommendation == DuplicateRecommendation.KEEP
                val badgeColor = if (isKeep) Color(0xFF2E7D32) else Color(0xFFC62828)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(t.palette.muted.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) {
                    EngineEntryThumb(entry = activeLoc.file, modifier = Modifier.size(144.dp))
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(CircleShape)
                            .background(badgeColor)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (isKeep) "DIREKOMENDASIKAN SIMPAN" else "DIREKOMENDASIKAN HAPUS",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(t.palette.muted.copy(alpha = 0.07f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(activeLoc.file.path.substringAfterLast('/'), color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                    Text("Provider: ${activeLoc.file.provider.label}", color = t.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("Path Lengkap: ${activeLoc.file.path}", color = t.palette.muted, fontSize = 11.5.sp)
                    Text("Ukuran: ${humanSize(activeLoc.file.size)}" + if (activeLoc.file.width > 0) " · ${activeLoc.file.width}×${activeLoc.file.height}" else "", color = t.palette.muted, fontSize = 11.5.sp)
                    Text("Tanggal: ${formatDateTime(activeLoc.file.modifiedAt)}", color = t.palette.muted, fontSize = 11.5.sp)
                    Text("Alasan: ${activeLoc.reason}", color = badgeColor, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    Text("SHA-256: ${group.sha256.take(20)}…", color = t.palette.muted, fontSize = 10.5.sp)
                }

                Text("Pilih lokasi untuk dibandingkan:", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                group.locations.forEachIndexed { idx, loc ->
                    val keep = loc.recommendation == DuplicateRecommendation.KEEP
                    val c = if (keep) Color(0xFF2E7D32) else Color(0xFFC62828)
                    val selected = idx == safeIdx
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) t.accent.copy(alpha = 0.12f) else Color.Transparent)
                            .border(1.dp, if (selected) t.accent else t.palette.muted.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                            .clickable { selectedIdx = idx }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, tint = c, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${loc.file.provider.label} · ${loc.file.path}",
                                color = t.palette.text,
                                fontSize = 11.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (keep) "SIMPAN" else "HAPUS",
                                color = c,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFEF5350).copy(alpha = 0.10f))
                        .clickable { confirmChecked = !confirmChecked }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("dup_preview_confirm_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        if (confirmChecked) Icons.Rounded.VerifiedUser else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (confirmChecked) Color(0xFF2E7D32) else Color(0xFFEF5350),
                    )
                    Text(
                        "Saya sudah memeriksa preview & setuju menghapus ${recommendedDeletes.size} salinan duplikat.",
                        color = t.palette.text,
                        fontSize = 11.5.sp,
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Batal", color = t.palette.muted)
                    }
                    PrimaryButton(
                        text = "Hapus ${recommendedDeletes.size} Duplikat",
                        enabled = confirmChecked && recommendedDeletes.isNotEmpty(),
                        icon = Icons.Rounded.Delete,
                        onClick = { onConfirmDelete(recommendedDeletes) },
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("dup_preview_delete_button"),
                    )
                }
            }
        }
    }
}

/* ---------- Modal Preview Wajib Verified Safe Clean ---------- */

@Composable
fun SafeCleanPreviewDialog(
    items: List<VerificationResult>,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit,
) {
    val t = Nx.tokens
    val totalBytes = remember(items) { items.sumOf { it.local.size } }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 620.dp),
            shape = RoundedCornerShape(24.dp),
            strong = true,
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = Color(0xFF2E7D32))
                    Column(Modifier.weight(1f)) {
                        Text("Konfirmasi Hapus Lokal Aman", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 16.5.sp)
                        Text(
                            "${items.size} berkas (${humanSize(totalBytes)}) · Akan diverifikasi ulang sebelum hapus",
                            color = t.palette.muted,
                            fontSize = 11.5.sp,
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items, key = { "${it.local.provider.key}:${it.local.path}" }) { r ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(t.palette.muted.copy(alpha = 0.06f))
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            EngineEntryThumb(entry = r.local, modifier = Modifier.size(46.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.local.path.substringAfterLast('/'), color = t.palette.text, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Asal: ${r.local.path}", color = t.palette.muted, fontSize = 10.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("Aman di ${r.cloud.provider.label} · ${humanSize(r.local.size)}", color = Color(0xFF2E7D32), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Batal", color = t.palette.muted)
                    }
                    PrimaryButton(
                        text = "Hapus Lokal (${items.size})",
                        icon = Icons.Rounded.Delete,
                        onClick = onConfirmDelete,
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("safeclean_confirm_delete_btn"),
                    )
                }
            }
        }
    }
}
