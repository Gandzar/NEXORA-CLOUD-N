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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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

internal val AiGlassBackdropBrush = Brush.verticalGradient(
    listOf(
        Color(0xF0111026),
        Color(0xF2151230),
        Color(0xF50C0A1D),
    ),
)

internal fun multimodalIconFor(kind: MultimodalKind): ImageVector = when (kind) {
    MultimodalKind.VIDEO -> Icons.Rounded.PlayCircle
    MultimodalKind.AUDIO -> Icons.Rounded.AudioFile
    MultimodalKind.DOCUMENT -> Icons.Rounded.Description
    MultimodalKind.IMAGE -> Icons.Rounded.Image
    MultimodalKind.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

/** Kapsul melayang Mode Ringkas di bagian bawah galeri saat AI Live diminimalkan. */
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
    val activeVoice = voicePhase == AiVoicePhase.LISTENING || voicePhase == AiVoicePhase.SPEAKING || state.busy
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .clickable(onClick = onExpand)
            .testTag("ai_floating_pill"),
        shape = CircleShape,
        color = Color(0xEB13102B),
        border = BorderStroke(1.2.dp, AiGlassBorderBrush),
        shadowElevation = 14.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NexoraAiSparkleLogo(active = activeVoice, size = 26.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (voicePhase == AiVoicePhase.LISTENING) "Mendengarkan..." else "Nexora AI",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.statusNote.ifBlank { "Siap diperintah..." },
                    color = NexoraNeonCyan.copy(alpha = 0.88f),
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
                    tint = if (voicePhase == AiVoicePhase.LISTENING) NexoraNeonMagenta else NexoraNeonCyan,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = onExpand,
                modifier = Modifier.testTag("ai_pill_expand_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Buka panel Nexora AI Live",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("ai_pill_close_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tutup Nexora AI Live",
                    tint = Color(0xFFB4B4D0),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** Balon dialog percakapan user dan Nexora AI (foto, video, audio, & dokumen). */
@Composable
internal fun AiChatBubble(
    msg: AiLiveChatMessage,
    onOpenSearch: (String) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    val align = if (msg.isUser) Alignment.CenterEnd else Alignment.CenterStart
    val shape = RoundedCornerShape(16.dp)
    val bg: Brush = when {
        msg.isError -> Brush.verticalGradient(listOf(Color(0x38EF4444), Color(0x2CE93535)))
        msg.isUser -> Brush.horizontalGradient(
            listOf(NexoraNeonLavender.copy(alpha = 0.42f), NexoraNeonBlue.copy(alpha = 0.34f)),
        )
        else -> Brush.verticalGradient(listOf(Color(0x991C1838), Color(0x8814122B)))
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = align) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .clip(shape)
                .background(bg)
                .border(
                    width = 1.dp,
                    color = when {
                        msg.isError -> Color(0x88EF4444)
                        msg.isUser -> NexoraNeonLavender.copy(alpha = 0.55f)
                        else -> NexoraNeonCyan.copy(alpha = 0.25f)
                    },
                    shape = shape,
                )
                .padding(12.dp),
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
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                    )
                }
                if (msg.mediaLabel.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = multimodalIconFor(kind),
                            contentDescription = kind.label,
                            tint = NexoraNeonCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = msg.mediaLabel,
                            color = Color(0xFFE0F2FE),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Text(
                text = if (msg.isUser) "Anda: ${msg.text}" else msg.text,
                color = if (msg.isError) Color(0xFFFCA5A5) else Color(0xFFF5F3FF),
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                fontWeight = if (msg.isUser) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (msg.model.isNotBlank()) {
                Text(
                    text = msg.model,
                    color = Color(0xFF9F9EC4),
                    fontSize = 10.5.sp,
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
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("ai_bubble_view_search"),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, NexoraNeonCyan.copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = NexoraNeonCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Lihat Hasil", color = NexoraNeonCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    msg.navigateRoute?.let { r ->
                        OutlinedButton(
                            onClick = { onOpenRoute(r) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("ai_bubble_open_route"),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, NexoraNeonLavender.copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = NexoraNeonLavender, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Buka Layar", color = NexoraNeonLavender, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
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
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_attached_media_chip"),
        shape = RoundedCornerShape(16.dp),
        color = Color(0x451D1938),
        border = BorderStroke(1.dp, NexoraNeonCyan.copy(alpha = 0.5f)),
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
                        .background(NexoraNeonLavender.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = multimodalIconFor(media.kind),
                        contentDescription = media.kind.label,
                        tint = NexoraNeonCyan,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = media.name,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${media.badgeLabel.ifBlank { media.kind.label }} • Siap dianalisis Gemini",
                    color = NexoraNeonCyan,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("ai_remove_media_btn"),
            ) {
                Icon(Icons.Rounded.Close, "Hapus lampiran media", tint = Color(0xFFC4C2DE), modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Kartu konfirmasi visual untuk perintah sensitif: [YA] / [BATAL] + nomor antrean. */
@Composable
internal fun AiPendingConfirmationCard(
    pending: PendingAiConfirmation,
    queueCount: Int,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_pending_confirm_card"),
        shape = RoundedCornerShape(16.dp),
        color = Color(0x452A1B3D),
        border = BorderStroke(1.2.dp, Color(0xCCF59E0B)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.WarningAmber, "Konfirmasi perintah sensitif", tint = Color(0xFFFBBF24), modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    val queueTag = if (queueCount > 1) " (1 dari $queueCount antrean)" else ""
                    Text(
                        text = "Perintah: ${pending.action.label.ifBlank { pending.commandText }}$queueTag",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                    Text(
                        text = "Konfirmasi diperlukan sebelum mengeksekusi tindakan ini.",
                        color = Color(0xFFD6D3EC),
                        fontSize = 11.5.sp,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_confirm_cancel_btn"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xFF9F9EC4)),
                ) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("BATAL", color = Color.White, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onConfirm,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_confirm_yes_btn"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NexoraNeonLavender),
                ) {
                    Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("YA", color = Color.White, fontWeight = FontWeight.ExtraBold)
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
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_undo_card"),
        shape = RoundedCornerShape(16.dp),
        color = Color(0x360EA5E9),
        border = BorderStroke(1.dp, NexoraNeonCyan.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = undo.summary,
                color = Color(0xFFE0F2FE),
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedButton(
                onClick = onUndo,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_undo_button"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, NexoraNeonCyan),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, null, tint = NexoraNeonCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Urungkan", color = NexoraNeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
    val canSend = (value.isNotBlank() || hasAttachment) && !busy
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        maxLines = 3,
        placeholder = { Text(placeholder, color = Color(0xFF9F9EC4), fontSize = 12.5.sp) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedBorderColor = NexoraNeonCyan,
            unfocusedBorderColor = NexoraNeonLavender.copy(alpha = 0.45f),
            focusedContainerColor = Color(0x660B091D),
            unfocusedContainerColor = Color(0x550B091D),
            cursorColor = NexoraNeonCyan,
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
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = NexoraNeonCyan)
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Kirim perintah AI",
                        tint = if (canSend) NexoraNeonCyan else Color(0xFF6B6A8E),
                    )
                }
            }
        },
    )
}

@Composable
internal fun AiQuickActionChip(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String,
) {
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = if (active) NexoraNeonLavender.copy(alpha = 0.34f) else Color(0x55181432),
        border = BorderStroke(1.dp, if (active) NexoraNeonCyan else Color.White.copy(alpha = 0.12f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) NexoraNeonCyan else Color(0xFFDCD8F8),
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                color = if (active) Color.White else Color(0xFFDCD8F8),
                fontSize = 10.5.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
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
            modifier = modifier.background(Color(0xFF1D1A3B)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isVideo) Icons.Rounded.PlayCircle else Icons.Rounded.Image,
                contentDescription = contentDescription,
                tint = NexoraNeonCyan.copy(alpha = 0.75f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
