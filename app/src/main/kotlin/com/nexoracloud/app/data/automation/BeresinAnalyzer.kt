package com.nexoracloud.app.data.automation

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.backup.BackupLedger
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BeresinReport(
    val duplicates: List<MediaItem> = emptyList(),
    val safeToDelete: List<MediaItem> = emptyList(),
    val cacheBytes: Long = 0L,
    val trashFiles: List<File> = emptyList(),
) {
    val dupBytes: Long get() = duplicates.sumOf { it.size.coerceAtLeast(0L) }
    val safeBytes: Long get() = safeToDelete.sumOf { it.size.coerceAtLeast(0L) }
    val trashBytes: Long get() = cacheBytes + trashFiles.sumOf { it.length().coerceAtLeast(0L) }
}

/** Penganalisis fitur "Beresin": duplikat, aman dihapus (sudah dicadangkan), dan sampah/cache. */
object BeresinAnalyzer {
    suspend fun scan(ctx: Context, settings: SettingsStore, localMedia: List<MediaItem>): BeresinReport =
        withContext(Dispatchers.IO) {
            // 1. Deteksi duplikat (ukuran identik > 0 & nama sama, sisakan 1 salinan terbaru)
            val dupes = ArrayList<MediaItem>()
            localMedia
                .filter { it.size > 0L }
                .groupBy { "${it.size}:${it.name.lowercase(Locale.ROOT)}" }
                .values
                .filter { it.size > 1 }
                .forEach { group ->
                    dupes += group.sortedByDescending { it.dateMs }.drop(1)
                }

            // 2. Aman dihapus: media lokal yang sudah tercatat di BackupLedger target cloud aktif
            val ledger = BackupLedger(ctx)
            val target = settings.str("ab_target", SettingsStore.PROVIDER_TELEGRAM)
            val safe = localMedia.filter { ledger.has(target, it.id) }

            // 3. Sampah: cache aplikasi + berkas temp (.tmp / .part / .cache)
            val cacheFiles = collectTrashFiles(ctx.cacheDir) +
                (ctx.externalCacheDir?.let { collectTrashFiles(it) } ?: emptyList())
            val totalCacheBytes = cacheFiles.sumOf { it.length().coerceAtLeast(0L) }

            BeresinReport(
                duplicates = dupes,
                safeToDelete = safe,
                cacheBytes = totalCacheBytes,
                trashFiles = cacheFiles,
            )
        }

    private fun collectTrashFiles(dir: File?): List<File> {
        if (dir == null || !dir.exists()) return emptyList()
        val out = ArrayList<File>()
        runCatching {
            dir.walkTopDown().maxDepth(4).forEach { f ->
                if (f.isFile) out += f
            }
        }
        return out
    }

    suspend fun clearAppTrash(report: BeresinReport): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        report.trashFiles.forEach { f ->
            val len = f.length().coerceAtLeast(0L)
            if (runCatching { f.delete() }.getOrDefault(false)) freed += len
        }
        freed
    }
}

/** Dialog ringkasan "Beresin" (selalu menampilkan ringkasan sebelum menghapus apa pun). */
@Composable
fun BeresinDialog(
    settings: SettingsStore,
    localMedia: List<MediaItem>,
    onDismiss: () -> Unit,
    onExecuteMediaDelete: (List<MediaItem>) -> Unit,
    onTrashCleaned: (Long) -> Unit,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens
    var report by remember { mutableStateOf<BeresinReport?>(null) }
    var cleanDup by remember { mutableStateOf(false) }
    var cleanSafe by remember { mutableStateOf(false) }
    var cleanTrash by remember { mutableStateOf(true) }
    var running by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(Unit) {
        report = BeresinAnalyzer.scan(ctx, settings, localMedia)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.CleaningServices, null, tint = t.accent)
                Text("Ringkasan Beresin", fontWeight = FontWeight.ExtraBold)
            }
        },
        text = {
            val r = report
            if (r == null) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(color = t.accent, modifier = Modifier.size(28.dp))
                    Text("  Memindai duplikat, backup & sampah…", fontSize = 12.5.sp)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Periksa ringkasan di bawah sebelum membersihkan. Tidak ada data yang dihapus sebelum Anda konfirmasi.",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                    BeresinCheckRow(
                        icon = Icons.Rounded.FileCopy,
                        title = "Duplikat (${r.duplicates.size} berkas)",
                        subtitle = if (r.duplicates.isEmpty()) "Tidak ada duplikat ditemukan" else "Potensi hemat ${humanSize(r.dupBytes)} (salinan terbaru disimpan)",
                        checked = cleanDup && r.duplicates.isNotEmpty(),
                        enabled = r.duplicates.isNotEmpty(),
                        onChange = { cleanDup = it },
                    )
                    BeresinCheckRow(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "Aman dihapus (${r.safeToDelete.size} berkas)",
                        subtitle = if (r.safeToDelete.isEmpty()) "Belum ada media yang tercatat sudah terunggah" else "Sudah ter-backup (${humanSize(r.safeBytes)})",
                        checked = cleanSafe && r.safeToDelete.isNotEmpty(),
                        enabled = r.safeToDelete.isNotEmpty(),
                        onChange = { cleanSafe = it },
                    )
                    BeresinCheckRow(
                        icon = Icons.Rounded.DeleteSweep,
                        title = "Sampah & Cache",
                        subtitle = if (r.trashBytes <= 0L) "Cache sudah bersih" else "${r.trashFiles.size} file sementara • ${humanSize(r.trashBytes)}",
                        checked = cleanTrash && r.trashBytes > 0L,
                        enabled = r.trashBytes > 0L,
                        onChange = { cleanTrash = it },
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !running) { Text("Batal") }
        },
        confirmButton = {
            val r = report
            val canRun = !running && r != null && (
                (cleanDup && r.duplicates.isNotEmpty()) ||
                    (cleanSafe && r.safeToDelete.isNotEmpty()) ||
                    (cleanTrash && r.trashBytes > 0L)
                )
            TextButton(
                enabled = canRun,
                modifier = Modifier.testTag("beresin_confirm_btn"),
                onClick = {
                    val snap = report ?: return@TextButton
                    running = true
                    val toDelete = buildList {
                        if (cleanDup) addAll(snap.duplicates)
                        if (cleanSafe) addAll(snap.safeToDelete)
                    }.distinctBy { it.id }
                    val doTrash = cleanTrash && snap.trashBytes > 0L
                    scope.launch {
                        if (doTrash) {
                            val freed = BeresinAnalyzer.clearAppTrash(snap)
                            onTrashCleaned(freed)
                        }
                        if (toDelete.isNotEmpty()) {
                            onExecuteMediaDelete(toDelete)
                        }
                        onDismiss()
                    }
                },
            ) {
                Text("Beresin Sekarang", fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun BeresinCheckRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(t.palette.surface.copy(alpha = 0.72f))
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, enabled = enabled, onCheckedChange = onChange)
        Icon(icon, null, tint = if (enabled) t.accent else t.palette.muted, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp, end = 6.dp)) {
            Text(title, color = if (enabled) t.palette.text else t.palette.muted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(subtitle, color = t.palette.muted, fontSize = 11.sp, lineHeight = 14.sp)
        }
    }
}
