package com.nexoracloud.app.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiVoicePhase
import com.nexoracloud.app.data.SettingsStore

/** Mode Full: Pusat Otoritas AI & Kendali (Superuser Mode) mengikuti tema aktif Nexora. */
@Composable
internal fun NexoraAiFullSuperuserPanel(
    state: NexoraAiLiveUiState,
    settings: SettingsStore,
    voicePhase: AiVoicePhase,
    partialTranscript: String,
    onSwitchToMedium: () -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onPickMedia: () -> Unit,
    onPickDocument: () -> Unit,
    onRemoveMedia: () -> Unit,
    onMic: () -> Unit,
    onToggleLive: () -> Unit,
    onQuickPrompt: (String) -> Unit,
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
    onClearHistory: () -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenRoute: (String) -> Unit,
    onOpenFullAiHub: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val topBarPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val scroll = rememberScrollState()

    val quickPrompts = listOf(
        "Audit dan ringkas galeri sekarang",
        "Hapus semua screenshot kecuali kata sandi",
        "Pindai duplikat di perangkat",
        "Jalankan indeks wajah & OCR baru",
        "Cek statistik ruang penyimpanan",
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topBarPad + 4.dp, start = 8.dp, end = 8.dp, bottom = 8.dp)
            .navigationBarsPadding()
            .imePadding()
            .testTag("ai_full_superuser_overlay"),
        shape = RoundedCornerShape(26.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.65f)),
        shadowElevation = 18.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header bersih satu baris
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AdminPanelSettings, "Superuser", tint = cs.primary, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = "Otoritas Nexora AI",
                    color = cs.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onSwitchToMedium,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_full_to_medium_btn"),
                ) {
                    Text("Chat", maxLines = 1, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = onMinimize, modifier = Modifier.testTag("ai_full_minimize_btn")) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Minimalkan", tint = cs.onSurface)
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("ai_full_close_btn")) {
                    Icon(Icons.Rounded.Close, "Tutup", tint = cs.onSurfaceVariant)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scroll)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (partialTranscript.isNotBlank()) {
                    Text("Mendengarkan: \"$partialTranscript\"", color = cs.primary, fontSize = 12.5.sp)
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(quickPrompts) { prompt ->
                        SuggestionChip(
                            onClick = { onQuickPrompt(prompt) },
                            label = { Text(prompt, maxLines = 1) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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

                Text(
                    text = "OTORITAS & KONFIRMASI TINDAKAN",
                    color = cs.primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                    letterSpacing = 0.5.sp,
                )

                AiAuthoritySwitchRow(
                    title = "Konfirmasi Hapus & Edit",
                    subtitle = "Selalu meminta konfirmasi sebelum menghapus atau mengubah media.",
                    checked = settings.aiConfirmSensitive,
                    testTag = "ai_switch_confirm_sensitive",
                    onCheckedChange = { settings.put(SettingsStore.KEY_AI_CONFIRM_SENSITIVE, it) },
                )
                AiAuthoritySwitchRow(
                    title = "Bypass Perintah Langsung",
                    subtitle = "Eksekusi hapus/ubah eksplisit tanpa dialog tambahan (kecuali file sensitif/pengecualian).",
                    checked = settings.aiBypassDirect,
                    testTag = "ai_switch_bypass_direct",
                    onCheckedChange = { settings.put(SettingsStore.KEY_AI_BYPASS_DIRECT, it) },
                )
                AiAuthoritySwitchRow(
                    title = "Otoritas Setelan Aplikasi",
                    subtitle = "Izinkan AI mengubah WakeLock, Mode, Tema, dan TTS via suara/teks.",
                    checked = settings.aiAuthAppSettings,
                    testTag = "ai_switch_auth_settings",
                    onCheckedChange = { settings.put(SettingsStore.KEY_AI_AUTH_APP_SETTINGS, it) },
                )
                AiAuthoritySwitchRow(
                    title = "Kendali Media & File Sistem",
                    subtitle = "Akses manajemen berkas, pembersihan duplikat, brankas, dan folder cloud.",
                    checked = settings.aiAuthMediaFs,
                    testTag = "ai_switch_auth_media",
                    onCheckedChange = { settings.put(SettingsStore.KEY_AI_AUTH_MEDIA_FS, it) },
                )

                // Akses cepat API Key & Pusat AI
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onFixApiKey)
                            .testTag("ai_full_apikey_btn"),
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainerHigh,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Key, null, tint = cs.primary, modifier = Modifier.size(18.dp))
                            Text("API Key Gemini", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenFullAiHub)
                            .testTag("ai_open_hub_button"),
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainerHigh,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Tune, null, tint = cs.primary, modifier = Modifier.size(18.dp))
                            Text("Pusat AI", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                if (state.auditLog.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "RIWAYAT AUDIT (${state.auditLog.size})",
                            color = cs.primary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                        )
                        TextButton(
                            onClick = onClearHistory,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_clear_audit_btn"),
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Bersihkan", fontSize = 12.sp)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.auditLog.take(6).forEach { entry ->
                            AiAuditLogRow(entry = entry, onReplay = { onQuickPrompt(entry.commandText) })
                        }
                    }
                }

                if (state.messages.isNotEmpty()) {
                    Text("PERCAKAPAN TERBARU", color = cs.onSurfaceVariant, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.messages.takeLast(5).forEach { msg ->
                            AiChatBubble(msg = msg, onOpenSearch = onOpenSearch, onOpenRoute = onOpenRoute)
                        }
                    }
                }
            }

            // Floating Pill Composer tersemat di bawah layar penuh
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.attachedMedia?.let { media ->
                    AiAttachedMediaChip(media = media, onRemove = onRemoveMedia)
                }
                GeminiFloatingPillBar(
                    value = state.inputDraft,
                    busy = state.busy,
                    hasAttachment = state.attachedMedia != null,
                    listening = voicePhase == AiVoicePhase.LISTENING,
                    liveActive = state.liveTalkActive,
                    placeholder = "Tulis atau ucapkan perintah Superuser…",
                    onValueChange = onDraftChange,
                    onPickMedia = onPickMedia,
                    onPickDocument = onPickDocument,
                    onMicClick = onMic,
                    onLiveClick = onToggleLive,
                    onSend = onSend,
                    testTag = "ai_full_command_input",
                )
            }
        }
    }
}

@Composable
internal fun AiAuditLogRow(entry: AiAuditLogEntry, onReplay: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val statusText = when (entry.status) {
        AiAuditStatus.SUCCESS -> "Berhasil"
        AiAuditStatus.DENIED -> "Ditolak"
        AiAuditStatus.CANCELLED -> "Dibatalkan"
        AiAuditStatus.UNDONE -> "Diurungkan"
    }
    val statusColor = when (entry.status) {
        AiAuditStatus.SUCCESS -> cs.primary
        AiAuditStatus.DENIED -> cs.error
        AiAuditStatus.CANCELLED -> cs.tertiary
        AiAuditStatus.UNDONE -> cs.secondary
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.timeLabel, color = cs.onSurfaceVariant, fontSize = 10.5.sp)
                    Text(statusText, color = statusColor, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "• ${entry.actionLabel}",
                        color = cs.onSurface,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(entry.summary, color = cs.onSurfaceVariant, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onReplay, modifier = Modifier.testTag("ai_audit_replay_${entry.id}")) {
                Icon(Icons.Rounded.Replay, "Ulangi perintah ${entry.commandText}", tint = cs.primary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
internal fun AiAuthoritySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onCheckedChange(!checked) }
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = cs.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                Text(subtitle, color = cs.onSurfaceVariant, fontSize = 11.5.sp, lineHeight = 15.5.sp)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
