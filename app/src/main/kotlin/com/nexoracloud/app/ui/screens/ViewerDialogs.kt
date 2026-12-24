package com.nexoracloud.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import androidx.core.content.FileProvider
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val viewerDateTimeFmt: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss", Locale("id"))

fun formatViewerTimestamp(ms: Long): String {
    if (ms <= 0L) return "Waktu tidak diketahui"
    return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(viewerDateTimeFmt)
}

data class DockAction(
    val label: String,
    val icon: ImageVector,
    val tag: String,
    val active: Boolean = false,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun ViewerTopHeader(
    fileName: String,
    metaLine: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    closeTestTag: String = "viewer_close_button",
    trailingContent: @Composable (() -> Unit)? = null,
) {
    val t = Nx.tokens
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.74f),
                        Color.Black.copy(alpha = 0.28f),
                        Color.Transparent,
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSurface(
                modifier = Modifier.size(48.dp).testTag(closeTestTag),
                shape = CircleShape,
                strong = true,
                onClick = onClose,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Tutup", tint = t.palette.text)
                }
            }
            Column(
                modifier = Modifier.weight(1f).testTag("viewer_header_meta"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = fileName,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailingContent?.invoke()
        }
    }
}

@Composable
fun ViewerBottomArea(
    actions: List<DockAction>,
    modifier: Modifier = Modifier,
    showActions: Boolean = true,
    playerControlBar: @Composable (() -> Unit)? = null,
) {
    val t = Nx.tokens
    if (playerControlBar == null && (!showActions || actions.isEmpty())) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (playerControlBar != null) {
            playerControlBar()
        }
        if (showActions && actions.isNotEmpty()) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth().testTag("viewer_action_dock"),
                shape = CircleShape,
                strong = true,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions.forEach { action ->
                        val fg = when {
                            action.destructive -> Color(0xFFEF4444)
                            action.active -> t.accent
                            else -> t.palette.text
                        }
                        val bg = if (action.active) t.accent.copy(alpha = 0.18f) else Color.Transparent
                        Column(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(bg)
                                .pressable(onClick = action.onClick)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag(action.tag),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(action.icon, action.label, tint = fg, modifier = Modifier.size(20.dp))
                            Text(
                                text = action.label,
                                color = fg,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MediaInfoDialog(
    title: String,
    rows: List<Pair<String, String>>,
    onDismiss: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val visibleRows = remember(rows) { rows.filter { it.second.isNotBlank() } }
    var copiedKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(copiedKey) {
        if (copiedKey != null) {
            delay(1500L)
            copiedKey = null
        }
    }

    fun copyText(label: String, value: String, key: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        copiedKey = key
        Toast.makeText(ctx, "$label disalin", Toast.LENGTH_SHORT).show()
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassSurface(strong = true, shape = RoundedCornerShape(24.dp)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title,
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val all = visibleRows.joinToString("\n") { "${it.first}: ${it.second}" }
                            copyText("Semua metadata", all, "__all__")
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("media_info_copy_all_btn"),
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
                            maxLines = 1,
                        )
                    }
                }
                visibleRows.forEach { (k, v) ->
                    val isCopied = copiedKey == k
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(k, color = t.palette.muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(v, color = t.palette.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        }
                        IconButton(
                            onClick = { copyText(k, v, k) },
                            modifier = Modifier.testTag("media_info_copy_${k.lowercase(Locale.ROOT).replace(' ', '_')}"),
                        ) {
                            Icon(
                                imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Salin $k",
                                tint = if (isCopied) Color(0xFF16A34A) else t.palette.muted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                PrimaryButton("Tutup", onDismiss, Modifier.padding(top = 6.dp))
            }
        }
    }
}

fun probeLocalVideoMetrics(ctx: Context, uri: Uri): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(ctx, uri)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.let { w ->
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.let { h ->
                out["Resolusi"] = "${w} × ${h}"
            }
        }
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { bps ->
            out["Bitrate"] = "${bps / 1000} kbps"
        }
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let { loc ->
            out["Lokasi"] = loc
        }
    } catch (_: Exception) {
    } finally {
        runCatching { r.release() }
    }
    return out
}

fun probeFileVideoMetrics(file: File): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(file.absolutePath)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.let { w ->
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.let { h ->
                out["Resolusi"] = "${w} × ${h}"
            }
        }
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { bps ->
            out["Bitrate"] = "${bps / 1000} kbps"
        }
    } catch (_: Exception) {
    } finally {
        runCatching { r.release() }
    }
    return out
}

fun shareLocalMediaUri(ctx: Context, uri: Uri, mime: String, name: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime.ifEmpty { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Bagikan $name"))
    }.onFailure {
        Toast.makeText(ctx, "Gagal membagikan berkas: ${it.message}", Toast.LENGTH_SHORT).show()
    }
}

fun shareCachedFile(ctx: Context, file: File, mime: String, name: String) {
    runCatching {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime.ifEmpty { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Bagikan $name"))
    }.onFailure {
        Toast.makeText(ctx, "Gagal membagikan berkas: ${it.message}", Toast.LENGTH_SHORT).show()
    }
}
