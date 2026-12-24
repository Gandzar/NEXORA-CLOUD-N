package com.nexoracloud.app.ui.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiVoicePhase
import com.nexoracloud.app.data.SettingsStore

/** Mode Medium: Gemini Live & Dialog AI interaktif dengan lampiran Video, Foto, Audio, & Dokumen. */
@Composable
internal fun NexoraAiMediumPanel(
    state: NexoraAiLiveUiState,
    settings: SettingsStore,
    voicePhase: AiVoicePhase,
    amplitude: Float,
    partialTranscript: String,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onSwitchToFull: () -> Unit,
    onToggleTts: () -> Unit,
    onPickMedia: () -> Unit,
    onPickDocument: () -> Unit,
    onRemoveMedia: () -> Unit,
    onGalleryBriefing: () -> Unit,
    onVoiceNote: () -> Unit,
    onToggleLive: () -> Unit,
    onToggleType: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onUndo: () -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    val topBarPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val listState = rememberLazyListState()
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topBarPad + 8.dp, start = 12.dp, end = 12.dp)
            .imePadding()
            .testTag("ai_medium_overlay"),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(1.2.dp, AiGlassBorderBrush),
        shadowElevation = 18.dp,
    ) {
        Column(
            modifier = Modifier
                .background(AiGlassBackdropBrush)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                NexoraAiSparkleLogo(
                    active = state.liveTalkActive || voicePhase != AiVoicePhase.IDLE,
                    size = 28.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Nexora AI Live",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = when {
                            state.liveTalkActive -> "Mode Live • Suara Aktif"
                            voicePhase == AiVoicePhase.LISTENING -> "Mendengarkan suara Anda…"
                            voicePhase == AiVoicePhase.SPEAKING -> "Nexora AI berbicara…"
                            state.busy -> "Memproses multimodal…"
                            else -> "Dialog Cerdas • Video, Audio, Dokumen & Foto"
                        },
                        color = NexoraNeonCyan,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                IconButton(
                    onClick = onPickMedia,
                    modifier = Modifier.testTag("ai_medium_pick_photo_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VideoLibrary,
                        contentDescription = "Pilih video atau foto untuk dianalisis AI",
                        tint = NexoraNeonLavender,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(
                    onClick = onPickDocument,
                    modifier = Modifier.testTag("ai_medium_pick_doc_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AttachFile,
                        contentDescription = "Lampirkan audio, PDF, dokumen, atau berkas",
                        tint = NexoraNeonCyan,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(
                    onClick = onToggleTts,
                    modifier = Modifier.testTag("ai_medium_tts_toggle"),
                ) {
                    Icon(
                        imageVector = if (settings.aiVoiceTts) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = "Aktifkan atau matikan suara AI",
                        tint = if (settings.aiVoiceTts) NexoraNeonCyan else Color(0xFF9F9EC4),
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier.testTag("ai_medium_minimize_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimalkan ke Mode Ringkas",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("ai_medium_close_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Tutup AI Live",
                        tint = Color(0xFFC4C2DE),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x660B091D))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                NexoraAiLiveWaveform(phase = voicePhase, amplitude = amplitude)
            }

            if (partialTranscript.isNotBlank()) {
                Text(
                    text = "Transkrip langsung: \"$partialTranscript\"",
                    color = NexoraNeonCyan,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 210.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.messages.takeLast(14), key = { it.id }) { msg ->
                    AiChatBubble(msg = msg, onOpenSearch = onOpenSearch, onOpenRoute = onOpenRoute)
                }
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = !state.busy, onClick = onGalleryBriefing)
                        .testTag("ai_medium_briefing_chip"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x451D1B38),
                    border = BorderStroke(1.dp, NexoraNeonCyan.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.AutoGraph, null, tint = NexoraNeonCyan, modifier = Modifier.size(16.dp))
                        Text("Audit Galeri", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = !state.busy, onClick = onPickMedia)
                        .testTag("ai_medium_photo_chip"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x45261F4B),
                    border = BorderStroke(1.dp, NexoraNeonLavender.copy(alpha = 0.4f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.VideoLibrary, null, tint = NexoraNeonLavender, modifier = Modifier.size(16.dp))
                        Text("Tanya Video / Foto", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = !state.busy, onClick = onPickDocument)
                        .testTag("ai_medium_doc_chip"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x451D1B38),
                    border = BorderStroke(1.dp, NexoraNeonCyan.copy(alpha = 0.4f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.AttachFile, null, tint = NexoraNeonCyan, modifier = Modifier.size(16.dp))
                        Text("Audio / Dokumen", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            state.pendingConfirmation?.let { pending ->
                AiPendingConfirmationCard(
                    pending = pending,
                    queueCount = state.pendingQueue.size,
                    busy = state.busy,
                    onConfirm = onConfirmPending,
                    onCancel = onCancelPending,
                )
            }

            state.undoSnapshot?.let { undo ->
                AiUndoActionCard(undo = undo, onUndo = onUndo)
            }

            state.attachedMedia?.let { media ->
                AiAttachedMediaChip(media = media, onRemove = onRemoveMedia)
            }

            AnimatedVisibility(visible = state.showInlineComposer || state.attachedMedia != null) {
                AiCommandInputField(
                    value = state.inputDraft,
                    busy = state.busy,
                    hasAttachment = state.attachedMedia != null,
                    placeholder = state.attachedMedia?.let {
                        "Tanyakan tentang ${it.kind.label.lowercase()} ini (alur adegan, isi, transkrip)…"
                    } ?: "Tulis perintah suara/teks di sini…",
                    onValueChange = onDraftChange,
                    onSend = onSend,
                    testTag = "ai_medium_command_input",
                )
            }

            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val listening = voicePhase == AiVoicePhase.LISTENING
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                if (listening) listOf(NexoraNeonMagenta, NexoraNeonLavender)
                                else listOf(NexoraNeonCyan, NexoraNeonLavender),
                            ),
                        )
                        .border(2.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                        .clickable(onClick = onVoiceNote)
                        .testTag("ai_medium_voice_orb"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.busy) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = Color.White)
                    } else {
                        Icon(
                            imageVector = if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (listening) "Hentikan rekaman suara" else "Mulai bicara ke Nexora AI",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AiQuickActionChip(
                    label = if (voicePhase == AiVoicePhase.LISTENING) "Stop VN" else "Kirim VN",
                    icon = Icons.Rounded.Mic,
                    active = voicePhase == AiVoicePhase.LISTENING && !state.liveTalkActive,
                    onClick = onVoiceNote,
                    modifier = Modifier.weight(1f),
                    testTag = "ai_quick_vn",
                )
                AiQuickActionChip(
                    label = "Tulis",
                    icon = Icons.Rounded.Keyboard,
                    active = state.showInlineComposer,
                    onClick = onToggleType,
                    modifier = Modifier.weight(1f),
                    testTag = "ai_quick_type",
                )
                AiQuickActionChip(
                    label = if (state.liveTalkActive) "Live ON" else "Mode Live",
                    icon = Icons.Rounded.GraphicEq,
                    active = state.liveTalkActive,
                    onClick = onToggleLive,
                    modifier = Modifier.weight(1f),
                    testTag = "ai_quick_live",
                )
                AiQuickActionChip(
                    label = "Setelan",
                    icon = Icons.Rounded.Settings,
                    active = false,
                    onClick = onSwitchToFull,
                    modifier = Modifier.weight(1f),
                    testTag = "ai_quick_settings",
                )
            }
        }
    }
}
