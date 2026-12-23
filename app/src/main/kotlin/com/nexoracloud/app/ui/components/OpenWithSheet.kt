package com.nexoracloud.app.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.AppFeatureFlags
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.OpenWithCategory
import com.nexoracloud.app.data.OpenWithKind
import com.nexoracloud.app.data.OpenWithStore
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun launchExternalViewer(ctx: Context, uri: Uri, mime: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(Intent.createChooser(intent, "Buka dengan aplikasi lain").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }.onFailure {
        Toast.makeText(ctx, "Tidak ada aplikasi untuk membuka berkas ini", Toast.LENGTH_SHORT).show()
    }
}

private fun openWithIcon(kind: OpenWithKind): ImageVector = when (kind) {
    OpenWithKind.IMAGE -> Icons.Rounded.Image
    OpenWithKind.VIDEO_AUDIO -> Icons.Rounded.PlayCircle
    OpenWithKind.ARCHIVE -> Icons.Rounded.FolderZip
    OpenWithKind.TEXT -> Icons.Rounded.Description
    OpenWithKind.PDF -> Icons.Rounded.PictureAsPdf
    OpenWithKind.INFO_MAGIC -> Icons.Rounded.Info
    OpenWithKind.EXTERNAL -> Icons.AutoMirrored.Rounded.OpenInNew
}

private fun openWithColor(kind: OpenWithKind): Color = when (kind) {
    OpenWithKind.IMAGE -> Color(0xFF0D9488)
    OpenWithKind.VIDEO_AUDIO -> Color(0xFFE11D48)
    OpenWithKind.ARCHIVE -> Color(0xFF8D6E63)
    OpenWithKind.TEXT -> Color(0xFF2563EB)
    OpenWithKind.PDF -> Color(0xFF9333EA)
    OpenWithKind.INFO_MAGIC -> Color(0xFFD97706)
    OpenWithKind.EXTERNAL -> Color(0xFF475569)
}

private fun openWithShortLabel(kind: OpenWithKind): String = when (kind) {
    OpenWithKind.IMAGE -> "Gambar"
    OpenWithKind.VIDEO_AUDIO -> "Video / Musik"
    OpenWithKind.ARCHIVE -> "Arsip"
    OpenWithKind.TEXT -> "Teks / Kode"
    OpenWithKind.PDF -> "PDF"
    OpenWithKind.INFO_MAGIC -> "Info & Magic"
    OpenWithKind.EXTERNAL -> "Aplikasi lain"
}

@Composable
fun OpenWithDialog(
    item: MediaItem,
    flags: AppFeatureFlags,
    onDismiss: () -> Unit,
    onResetDefaults: () -> Unit,
    onPick: (OpenWithKind, rememberDefault: Boolean) -> Unit,
) {
    val t = Nx.tokens
    val category: OpenWithCategory = remember(item) { OpenWithStore.classify(item.name, item.mime, item.isVideo) }
    var alwaysUse by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val options = remember(flags) {
        buildList {
            if (flags.openWithShowImage) add(OpenWithKind.IMAGE)
            if (flags.openWithShowVideoAudio) add(OpenWithKind.VIDEO_AUDIO)
            if (flags.openWithShowArchive) add(OpenWithKind.ARCHIVE)
            if (flags.openWithShowText) add(OpenWithKind.TEXT)
            if (flags.openWithShowPdf) add(OpenWithKind.PDF)
            if (flags.openWithShowInfoMagic) add(OpenWithKind.INFO_MAGIC)
            if (flags.openWithShowExternal) add(OpenWithKind.EXTERNAL)
        }
    }
    val filteredOptions = remember(options, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) options
        else options.filter {
            it.label.lowercase().contains(q) || openWithShortLabel(it).lowercase().contains(q)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(28.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(shape)
                .background(t.palette.surface.copy(alpha = 0.97f))
                .border(1.dp, t.accent.copy(alpha = 0.2f), shape),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Buka dengan...",
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 19.sp,
                        )
                        Text(
                            "${item.name} • ${humanSize(item.size)}",
                            color = t.palette.muted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) searchQuery = ""
                        },
                        modifier = Modifier.testTag("ow_search_toggle"),
                    ) {
                        Icon(
                            if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = if (showSearch) "Tutup pencarian" else "Cari opsi buka dengan",
                            tint = t.palette.muted,
                        )
                    }
                }

                if (showSearch) {
                    GlassField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = "Cari penampil…",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("ow_search_input"),
                    )
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (filteredOptions.isEmpty()) {
                        Text(
                            "Tidak ada opsi yang cocok. Atur di Setelan → Buka dengan.",
                            color = t.palette.muted,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        )
                    } else {
                        filteredOptions.chunked(3).forEach { rowItems ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                rowItems.forEach { kind ->
                                    val badgeColor = openWithColor(kind)
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable { onPick(kind, alwaysUse) }
                                            .padding(vertical = 8.dp, horizontal = 4.dp)
                                            .testTag("ow_opt_${kind.id}"),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(badgeColor),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                openWithIcon(kind),
                                                contentDescription = kind.label,
                                                tint = Color.White,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                        Text(
                                            openWithShortLabel(kind),
                                            color = t.palette.text,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            lineHeight = 14.5.sp,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) {
                                    Box(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { alwaysUse = !alwaysUse }
                            .padding(horizontal = 4.dp)
                            .testTag("ow_always_use_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = alwaysUse, onCheckedChange = { alwaysUse = it })
                        Text(
                            "Selalu pakai ini untuk ${category.label}",
                            color = t.palette.text,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                HorizontalDivider(color = t.palette.muted.copy(alpha = 0.16f))

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = onResetDefaults,
                        modifier = Modifier.testTag("ow_reset_btn"),
                    ) {
                        Icon(Icons.Rounded.RestartAlt, null, tint = t.accent, modifier = Modifier.size(16.dp))
                        Text("  RESET", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("ow_close_btn"),
                    ) {
                        Text("TUTUP", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}

/** Penampil teks/kode ringan bawaan (maks 128 KB pertama agar bebas lag). */
@Composable
fun TextPreviewDialog(
    item: MediaItem,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens
    var text by remember(item.id) { mutableStateOf<String?>(null) }
    var truncated by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(item.id) {
        val (content, cut) = withContext(Dispatchers.IO) {
            runCatching {
                val maxBytes = 128 * 1024
                ctx.contentResolver.openInputStream(item.uri)?.use { input ->
                    val buf = ByteArray(maxBytes + 1)
                    var total = 0
                    while (total < buf.size) {
                        val n = input.read(buf, total, buf.size - total)
                        if (n <= 0) break
                        total += n
                    }
                    val isCut = total > maxBytes
                    val len = total.coerceAtMost(maxBytes)
                    String(buf, 0, len, Charsets.UTF_8) to isCut
                } ?: ("Tidak dapat membuka berkas teks." to false)
            }.getOrElse { "Gagal membaca: ${it.message}" to false }
        }
        text = content
        truncated = cut
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.name, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            val loaded = text
            if (loaded == null) {
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = t.accent, modifier = Modifier.size(32.dp))
                }
            } else {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    if (truncated) {
                        Text(
                            "Menampilkan 128 KB pertama agar ringan.",
                            color = Color(0xFFD97706),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    Text(
                        loaded,
                        color = t.palette.text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { launchExternalViewer(ctx, item.uri, item.mime.ifBlank { "text/plain" }) }) {
                Text("Aplikasi lain")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup", fontWeight = FontWeight.Bold) }
        },
    )
}

/** Inspeksi isi arsip ZIP & deteksi arsip terpecah (.001, .part1.rar, .z01). */
@Composable
fun ArchiveInspectorDialog(
    item: MediaItem,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens
    val isSplit = remember(item.name) { OpenWithStore.isSplitArchiveName(item.name) }
    var entries by remember(item.id) { mutableStateOf<List<String>?>(null) }
    var errorMsg by remember(item.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(item.id) {
        if (isSplit) {
            entries = emptyList()
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            runCatching {
                val list = ArrayList<String>()
                ctx.contentResolver.openInputStream(item.uri)?.use { raw ->
                    ZipInputStream(raw).use { zis ->
                        while (list.size < 120) {
                            val ze = zis.nextEntry ?: break
                            list += "${if (ze.isDirectory) "📁" else "📄"} ${ze.name}" +
                                if (ze.size > 0L) " (${humanSize(ze.size)})" else ""
                            zis.closeEntry()
                        }
                    }
                }
                list
            }.onSuccess { entries = it }
                .onFailure { errorMsg = it.message ?: "Format bukan ZIP standar" }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Isi Arsip", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                when {
                    isSplit -> Text(
                        "Terdeteksi sebagai bagian arsip terpecah (.001 / .part / .z01). " +
                            "Pastikan semua bagian berada di folder yang sama lalu buka dengan aplikasi arsip eksternal untuk menggabungkan & mengekstrak.",
                        color = Color(0xFFD97706),
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                    )
                    errorMsg != null -> Text(
                        "Tidak bisa membaca daftar isi langsung ($errorMsg). Gunakan tombol Aplikasi lain untuk format RAR/7Z/terenkripsi.",
                        color = t.palette.muted,
                        fontSize = 12.5.sp,
                    )
                    entries == null -> Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = t.accent, modifier = Modifier.size(28.dp))
                    }
                    entries.orEmpty().isEmpty() -> Text("Arsip kosong atau format tidak didukung.", color = t.palette.muted, fontSize = 12.5.sp)
                    else -> entries.orEmpty().forEach { line ->
                        Text(line, color = t.palette.text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { launchExternalViewer(ctx, item.uri, item.mime.ifBlank { "application/zip" }) }) {
                Text("Aplikasi lain")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup", fontWeight = FontWeight.Bold) }
        },
    )
}

/** Penampil PDF bawaan Android (PdfRenderer) dengan navigasi halaman ringan. */
@Composable
fun PdfPreviewDialog(
    item: MediaItem,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens
    var pageIdx by remember(item.id) { mutableIntStateOf(0) }
    var pageCount by remember(item.id) { mutableIntStateOf(0) }
    var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember(item.id) { mutableStateOf<String?>(null) }

    val rendererHolder = remember(item.id) {
        runCatching {
            val pfd = ctx.contentResolver.openFileDescriptor(item.uri, "r") ?: return@runCatching null
            pfd to PdfRenderer(pfd)
        }.onFailure { errorMsg = it.message }.getOrNull()
    }

    DisposableEffect(rendererHolder) {
        onDispose {
            runCatching { rendererHolder?.second?.close() }
            runCatching { rendererHolder?.first?.close() }
        }
    }

    LaunchedEffect(rendererHolder, pageIdx) {
        val renderer = rendererHolder?.second ?: return@LaunchedEffect
        pageCount = renderer.pageCount
        if (pageCount <= 0) return@LaunchedEffect
        val safeIdx = pageIdx.coerceIn(0, pageCount - 1)
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                renderer.openPage(safeIdx).use { page ->
                    val w = (page.width * 2).coerceIn(400, 1280)
                    val h = (page.height.toFloat() / page.width.coerceAtLeast(1) * w).toInt().coerceIn(400, 1800)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.onFailure { errorMsg = it.message }.getOrNull()
        }
        bitmap = rendered
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(item.name, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (pageCount > 0) Text("${pageIdx + 1}/$pageCount", color = t.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            val bmp = bitmap
            when {
                errorMsg != null -> Text("Gagal membuka PDF: $errorMsg", color = Color(0xFFEF4444), fontSize = 12.5.sp)
                bmp == null -> Box(Modifier.fillMaxWidth().heightIn(min = 200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = t.accent)
                }
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Halaman PDF ${pageIdx + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat())
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White),
                    )
                    if (pageCount > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { if (pageIdx > 0) pageIdx-- }, enabled = pageIdx > 0) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Halaman sebelumnya")
                            }
                            Text("Hal. ${pageIdx + 1} dari $pageCount", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = { if (pageIdx < pageCount - 1) pageIdx++ }, enabled = pageIdx < pageCount - 1) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Halaman berikutnya")
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { launchExternalViewer(ctx, item.uri, "application/pdf") }) {
                Text("Aplikasi lain")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup", fontWeight = FontWeight.Bold) }
        },
    )
}
