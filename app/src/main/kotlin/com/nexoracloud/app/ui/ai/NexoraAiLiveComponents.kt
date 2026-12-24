package com.nexoracloud.app.ui.ai

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiVoicePhase
import com.nexoracloud.app.ai.MultimodalKind
import com.nexoracloud.app.util.ImageQualityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val AiGlassBorderBrush = Brush.linearGradient(
    listOf(
        NexoraNeonCyan.copy(alpha = 0.55f),
        NexoraNeonLavender.copy(alpha = 0.65f),
        NexoraNeonMagenta.copy(alpha = 0.40f),
    ),
)

internal fun multimodalIconFor(kind: MultimodalKind): ImageVector = when (kind) {
    MultimodalKind.VIDEO -> Icons.Rounded.PlayCircle
    MultimodalKind.AUDIO -> Icons.Rounded.AudioFile
    MultimodalKind.DOCUMENT -> Icons.Rounded.Description
    MultimodalKind.IMAGE -> Icons.Rounded.Image
    MultimodalKind.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

/** Kapsul melayang Mode Ringkas di bagian bawah galeri yang mengikuti tema aktif Nexora. */
@Composable
fun NexoraAiLiveFloatingPill(
    state: NexoraAiLiveUiState,
    voicePhase: AiVoicePhase,
    amplitude: Float,
    onExpand: () -> Unit,
    onMicClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val activeVoice = voicePhase == AiVoicePhase.LISTENING || voicePhase == AiVoicePhase.SPEAKING || state.busy
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .clickable(onClick = onExpand)
            .testTag("ai_floating_pill"),
        shape = CircleShape,
        color = cs.surfaceContainerHigh.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.8f)),
        shadowElevation = 10.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NexoraAiSparkleLogo(active = activeVoice, size = 26.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (voicePhase == AiVoicePhase.LISTENING) "Mendengarkan..." else "Nexora AI",
                    color = cs.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.statusNote.ifBlank { "Siap diperintah..." },
                    color = cs.primary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            NexoraMiniWaveform(active = activeVoice, amplitude = amplitude)
            IconButton(
                onClick = onMicClick,
                modifier = Modifier.testTag("ai_pill_mic_button"),
            ) {
                Icon(
                    imageVector = if (voicePhase == AiVoicePhase.LISTENING) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = "Perintah suara cepat",
                    tint = if (voicePhase == AiVoicePhase.LISTENING) cs.error else cs.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = onExpand,
                modifier = Modifier.testTag("ai_pill_expand_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Buka panel Nexora AI",
                    tint = cs.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("ai_pill_close_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tutup Nexora AI",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Tampilan pesan bergaya Google Gemini (Material Design 3):
 * - Pesan pengguna: tonal pill lembut di kanan
 * - Jawaban AI: mengalir lega tanpa bubble kaku berlebihan, dengan ikon sparkle kecil
 */
@Composable
internal fun AiChatBubble(
    msg: AiLiveChatMessage,
    onOpenSearch: (String) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    if (msg.isUser) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.84f),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                color = cs.primaryContainer,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    msg.mediaUri?.let { uri ->
                        val kind = msg.mediaKind ?: MultimodalKind.IMAGE
                        if (kind == MultimodalKind.IMAGE || kind == MultimodalKind.VIDEO) {
                            AiUriThumbnail(
                                uri = uri,
                                isVideo = kind == MultimodalKind.VIDEO,
                                contentDescription = "Pratinjau ${kind.label} terlampir",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 96.dp, max = 148.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                            )
                        }
                        if (msg.mediaLabel.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(multimodalIconFor(kind), kind.label, tint = cs.primary, modifier = Modifier.size(16.dp))
                                Text(
                                    text = msg.mediaLabel,
                                    color = cs.onPrimaryContainer,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Text(
                        text = msg.text,
                        color = cs.onPrimaryContainer,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.padding(top = 2.dp)) {
                NexoraAiSparkleLogo(active = false, size = 22.dp)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = msg.text,
                    color = if (msg.isError) cs.error else cs.onSurface,
                    fontSize = 14.sp,
                    lineHeight = 20.5.sp,
                )
                if (msg.model.isNotBlank()) {
                    Text(
                        text = msg.model,
                        color = cs.onSurfaceVariant,
                        fontSize = 11.sp,
                    )
                }
                if (msg.searchQuery != null || msg.navigateRoute != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        msg.searchQuery?.let { q ->
                            OutlinedButton(
                                onClick = { onOpenSearch(q) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_bubble_view_search"),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Lihat Hasil", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        msg.navigateRoute?.let { r ->
                            OutlinedButton(
                                onClick = { onOpenRoute(r) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_bubble_open_route"),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Buka Layar", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Kolom input berbentuk pil mengambang (Floating Pill Bar) bergaya Google Gemini:
 * - Tombol + untuk lampirkan foto/video atau dokumen/audio
 * - Input teks
 * - Tombol mikrofon (VN)
 * - Tombol kirim / Mode Live waveform
 */
@Composable
internal fun GeminiFloatingPillBar(
    value: String,
    busy: Boolean,
    hasAttachment: Boolean,
    listening: Boolean,
    liveActive: Boolean,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onPickMedia: () -> Unit,
    onPickDocument: () -> Unit,
    onMicClick: () -> Unit,
    onLiveClick: () -> Unit,
    onSend: () -> Unit,
    testTag: String,
) {
    val cs = MaterialTheme.colorScheme
    var attachMenuOpen by remember { mutableStateOf(false) }
    val canSend = (value.isNotBlank() || hasAttachment) && !busy

    Surface(
        modifier = Modifier.fillMaxWidth().testTag("${testTag}_pill"),
        shape = RoundedCornerShape(28.dp),
        color = cs.surfaceContainerHighest,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.7f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                IconButton(
                    onClick = { attachMenuOpen = true },
                    modifier = Modifier.testTag("${testTag}_attach_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Lampirkan foto, video, atau dokumen",
                        tint = cs.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = attachMenuOpen,
                    onDismissRequest = { attachMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Foto / Video") },
                        leadingIcon = { Icon(Icons.Rounded.VideoLibrary, null) },
                        onClick = {
                            attachMenuOpen = false
                            onPickMedia()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Dokumen / Audio") },
                        leadingIcon = { Icon(Icons.Rounded.AttachFile, null) },
                        onClick = {
                            attachMenuOpen = false
                            onPickDocument()
                        },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = cs.onSurfaceVariant,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = TextStyle(color = cs.onSurface, fontSize = 14.sp),
                    cursorBrush = SolidColor(cs.primary),
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                    modifier = Modifier.fillMaxWidth().testTag(testTag),
                )
            }

            IconButton(
                onClick = onMicClick,
                modifier = Modifier.testTag("${testTag}_mic_btn"),
            ) {
                Icon(
                    imageVector = if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (listening) "Hentikan VN" else "Rekam pesan suara",
                    tint = if (listening) cs.error else cs.onSurfaceVariant,
                )
            }

            if (canSend || busy) {
                Surface(
                    onClick = { if (canSend) onSend() },
                    shape = CircleShape,
                    color = cs.primary,
                    modifier = Modifier.size(48.dp).testTag("${testTag}_send_btn"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = cs.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Kirim perintah AI",
                                tint = cs.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            } else {
                Surface(
                    onClick = onLiveClick,
                    shape = CircleShape,
                    color = if (liveActive) cs.primary else cs.primaryContainer,
                    modifier = Modifier.size(48.dp).testTag("${testTag}_live_btn"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Buka Mode Live",
                            tint = if (liveActive) cs.onPrimary else cs.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Chip pratinjau lampiran multimodal (Video, Audio, Dokumen, Foto) sebelum dikirim. */
@Composable
internal fun AiAttachedMediaChip(
    media: AiAttachedMedia,
    onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_attached_media_chip"),
        shape = RoundedCornerShape(16.dp),
        color = cs.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (media.kind == MultimodalKind.IMAGE || media.kind == MultimodalKind.VIDEO) {
                AiUriThumbnail(
                    uri = media.uri,
                    isVideo = media.kind == MultimodalKind.VIDEO,
                    contentDescription = "${media.kind.label} siap dianalisis",
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(cs.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = multimodalIconFor(media.kind),
                        contentDescription = media.kind.label,
                        tint = cs.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = media.name,
                    color = cs.onSecondaryContainer,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${media.badgeLabel.ifBlank { media.kind.label }} • Siap diproses",
                    color = cs.primary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("ai_remove_media_btn"),
            ) {
                Icon(Icons.Rounded.Close, "Hapus lampiran media", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Kartu konfirmasi visual untuk perintah sensitif tunggal: [YA] / [BATAL]. */
@Composable
internal fun AiPendingConfirmationCard(
    pending: PendingAiConfirmation,
    queueCount: Int,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_pending_confirm_card"),
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerHigh,
        border = BorderStroke(1.2.dp, cs.tertiary.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.WarningAmber, "Konfirmasi perintah sensitif", tint = cs.tertiary, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    val queueTag = if (queueCount > 1) " (1 dari $queueCount antrean)" else ""
                    Text(
                        text = "Perintah: ${pending.action.label.ifBlank { pending.commandText }}$queueTag",
                        color = cs.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                    Text(
                        text = "Konfirmasi diperlukan sebelum mengeksekusi tindakan ini.",
                        color = cs.onSurfaceVariant,
                        fontSize = 11.5.sp,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_confirm_cancel_btn"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Close, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("BATAL", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onConfirm,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_confirm_yes_btn"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("YA", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

/** Banner pembatalan (Undo) pasca-eksekusi perintah AI. */
@Composable
internal fun AiUndoActionCard(
    undo: AiUndoSnapshot,
    onUndo: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_undo_card"),
        shape = RoundedCornerShape(16.dp),
        color = cs.primaryContainer.copy(alpha = 0.7f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = undo.summary,
                color = cs.onPrimaryContainer,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedButton(
                onClick = onUndo,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_undo_button"),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Urungkan", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun AiCommandInputField(
    value: String,
    busy: Boolean,
    hasAttachment: Boolean = false,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    testTag: String,
) {
    val cs = MaterialTheme.colorScheme
    val canSend = (value.isNotBlank() || hasAttachment) && !busy
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().testTag(testTag),
        shape = RoundedCornerShape(24.dp),
        maxLines = 3,
        placeholder = { Text(placeholder, color = cs.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = cs.primary,
            unfocusedBorderColor = cs.outlineVariant,
            focusedContainerColor = cs.surfaceContainerHighest,
            unfocusedContainerColor = cs.surfaceContainerHighest,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
        trailingIcon = {
            IconButton(
                onClick = onSend,
                enabled = canSend,
                modifier = Modifier.testTag("${testTag}_send"),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Kirim perintah AI",
                        tint = if (canSend) cs.primary else cs.onSurfaceVariant,
                    )
                }
            }
        },
    )
}

@Composable
internal fun AiUriThumbnail(
    uri: Uri,
    isVideo: Boolean = false,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    var bitmap by remember(uri, isVideo) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri, isVideo) {
        bitmap = withContext(Dispatchers.IO) {
            if (isVideo) {
                val mmr = MediaMetadataRetriever()
                runCatching {
                    mmr.setDataSource(ctx, uri)
                    mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull().also { runCatching { mmr.release() } }
            } else {
                ImageQualityManager.decodeUriThumbFallback(ctx, uri, 360)
            }
        }
    }
    val bmp = bitmap
    val cs = MaterialTheme.colorScheme
    if (bmp != null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            if (isVideo) {
                Icon(
                    imageVector = Icons.Rounded.PlayCircle,
                    contentDescription = "Video",
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    } else {
        Box(
            modifier = modifier.background(cs.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isVideo) Icons.Rounded.PlayCircle else Icons.Rounded.Image,
                contentDescription = contentDescription,
                tint = cs.primary.copy(alpha = 0.75f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
