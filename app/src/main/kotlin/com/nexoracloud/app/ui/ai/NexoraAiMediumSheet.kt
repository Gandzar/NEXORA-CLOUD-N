package com.nexoracloud.app.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiVoicePhase

/**
 * Mode Medium bergaya Google Gemini (Material Design 3):
 * - Header 1 baris bersih (tidak pernah terjepit vertikal)
 * - Percakapan lega mengikuti tema aktif Nexora (Nx.tokens / MaterialTheme)
 * - Kartu Smart Delete 2 daftar & Error Action transparan
 * - Floating Pill Composer di bawah dengan tombol lampirkan, VN, kirim, & Mode Live
 */
@Composable
internal fun NexoraAiMediumPanel(
    state: NexoraAiLiveUiState,
    voicePhase: AiVoicePhase,
    amplitude: Float,
    partialTranscript: String,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onSwitchToFull: () -> Unit,
    onPickMedia: () -> Unit,
    onPickDocument: () -> Unit,
    onRemoveMedia: () -> Unit,
    onQuickSuggestion: (String) -> Unit,
    onVoiceNote: () -> Unit,
    onToggleLive: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onConfirmSmartDelete: () -> Unit,
    onMoveProtectedToVault: () -> Unit,
    onCancelSmartDelete: () -> Unit,
    onGrantStoragePermission: () -> Unit,
    onFixApiKey: () -> Unit,
    onSwitchLocalMode: () -> Unit,
    onDismissErrorAction: () -> Unit,
    onUndo: () -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val topBarPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size, state.streamingText.length) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topBarPad + 8.dp, start = 10.dp, end = 10.dp, bottom = 8.dp)
            .navigationBarsPadding()
            .imePadding()
            .testTag("ai_medium_overlay"),
        shape = RoundedCornerShape(26.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.65f)),
        shadowElevation = 14.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header bersih satu baris: Sparkle + judul weight(1f) + Perbesar + Minimalkan + Tutup
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NexoraAiSparkleLogo(
                    active = state.liveTalkActive || voicePhase != AiVoicePhase.IDLE || state.busy,
                    size = 26.dp,
                )
                Text(
                    text = "Nexora AI Live",
                    color = cs.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onSwitchToFull,
                    modifier = Modifier.testTag("ai_medium_expand_full_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = "Buka konsol penuh AI",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier.testTag("ai_medium_minimize_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimalkan ke kapsul ringkas",
                        tint = cs.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("ai_medium_close_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Tutup Nexora AI",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (voicePhase != AiVoicePhase.IDLE || partialTranscript.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cs.surfaceContainerHigh)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        NexoraAiLiveWaveform(phase = voicePhase, amplitude = amplitude)
                        if (partialTranscript.isNotBlank()) {
                            Text(
                                text = "\"$partialTranscript\"",
                                color = cs.primary,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Stream percakapan lega
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                items(state.messages.takeLast(20), key = { it.id }) { msg ->
                    AiChatBubble(msg = msg, onOpenSearch = onOpenSearch, onOpenRoute = onOpenRoute)
                }
                if (state.streamingText.isNotBlank()) {
                    item(key = "streaming_preview") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            NexoraAiSparkleLogo(active = true, size = 20.dp)
                            Text(
                                text = state.streamingText,
                                color = cs.onSurfaceVariant,
                                fontSize = 13.5.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Chip saran cepat satu baris tanpa terpotong
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    SuggestionChip(
                        onClick = { onQuickSuggestion("Audit dan ringkas galeri sekarang") },
                        enabled = !state.busy,
                        label = { Text("Audit Galeri", maxLines = 1) },
                        icon = { Icon(Icons.Rounded.AutoGraph, null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_medium_briefing_chip"),
                    )
                }
                item {
                    SuggestionChip(
                        onClick = { onQuickSuggestion("Hapus semua screenshot kecuali kata sandi") },
                        enabled = !state.busy,
                        label = { Text("Bersihkan Screenshot Aman", maxLines = 1) },
                        icon = { Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_medium_clean_ss_chip"),
                    )
                }
                item {
                    SuggestionChip(
                        onClick = { onQuickSuggestion("Cek statistik indeks dan identitas wajah") },
                        enabled = !state.busy,
                        label = { Text("Cek Indeks & Wajah", maxLines = 1) },
                        icon = { Icon(Icons.Rounded.Face, null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_medium_stats_chip"),
                    )
                }
            }

            state.errorActionType?.let { errType ->
                AiErrorActionCard(
                    errorType = errType,
                    message = state.errorActionMessage ?: "Terjadi kendala saat menjalankan perintah.",
                    onGrantStoragePermission = onGrantStoragePermission,
                    onFixApiKey = onFixApiKey,
                    onSwitchLocalMode = onSwitchLocalMode,
                    onDismiss = onDismissErrorAction,
                )
            }

            state.pendingSmartDelete?.let { partition ->
                AiSmartDeleteConfirmCard(
                    partition = partition,
                    busy = state.busy,
                    onConfirmDelete = onConfirmSmartDelete,
                    onMoveProtectedToVault = onMoveProtectedToVault,
                    onCancel = onCancelSmartDelete,
                )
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

            GeminiFloatingPillBar(
                value = state.inputDraft,
                busy = state.busy,
                hasAttachment = state.attachedMedia != null,
                listening = voicePhase == AiVoicePhase.LISTENING,
                liveActive = state.liveTalkActive,
                placeholder = if (state.attachedMedia != null) "Tanya atau bilang \"ini namanya ...\"" else "Tanya atau perintahkan Nexora AI…",
                onValueChange = onDraftChange,
                onPickMedia = onPickMedia,
                onPickDocument = onPickDocument,
                onMicClick = onVoiceNote,
                onLiveClick = onToggleLive,
                onSend = onSend,
                testTag = "ai_medium_command_input",
            )
        }
    }
}
