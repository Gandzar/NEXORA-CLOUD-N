package com.nexoracloud.app.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiVoicePhase
import com.nexoracloud.app.data.SettingsStore

/** Mode Full: Pusat Otoritas AI & Kendali (Superuser Mode) + Audit + Multimodal Attachment. */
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
    onQuickPrompt: (String) -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onUndo: () -> Unit,
    onClearHistory: () -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenRoute: (String) -> Unit,
    onOpenFullAiHub: () -> Unit,
) {
    val topBarPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val scroll = rememberScrollState()

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topBarPad + 6.dp, start = 10.dp, end = 10.dp, bottom = 10.dp)
            .navigationBarsPadding()
            .imePadding()
            .testTag("ai_full_superuser_overlay"),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(1.3.dp, AiGlassBorderBrush),
        shadowElevation = 20.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AiGlassBackdropBrush)
                .verticalScroll(scroll)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(listOf(NexoraNeonLavender.copy(alpha = 0.35f), NexoraNeonCyan.copy(alpha = 0.28f))),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AdminPanelSettings, "Superuser", tint = NexoraNeonCyan, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Pusat Otoritas AI & Kendali",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Superuser Mode / Otoritas Tertinggi",
                        color = NexoraNeonLavender,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                    )
                }
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onSwitchToMedium)
                        .testTag("ai_full_to_medium_btn"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x4026214D),
                    border = BorderStroke(1.dp, NexoraNeonCyan.copy(alpha = 0.45f)),
                ) {
                    Text(
                        text = "Dialog Live",
                        color = NexoraNeonCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
                IconButton(onClick = onMinimize, modifier = Modifier.testTag("ai_full_minimize_btn")) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Minimalkan", tint = Color.White, modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("ai_full_close_btn")) {
                    Icon(Icons.Rounded.Close, "Tutup", tint = Color(0xFFC4C2DE), modifier = Modifier.size(20.dp))
                }
            }

            state.attachedMedia?.let { media ->
                AiAttachedMediaChip(media = media, onRemove = onRemoveMedia)
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    AiCommandInputField(
                        value = state.inputDraft,
                        busy = state.busy,
                        hasAttachment = state.attachedMedia != null,
                        placeholder = "Tulis atau ucapkan perintah apa saja... (hapus, edit, pindahkan, atur setelan)",
                        onValueChange = onDraftChange,
                        onSend = onSend,
                        testTag = "ai_full_command_input",
                    )
                }
                Surface(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onPickMedia)
                        .testTag("ai_full_pick_photo_btn"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x661C1838),
                    border = BorderStroke(1.dp, NexoraNeonLavender.copy(alpha = 0.55f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.VideoLibrary, "Lampirkan video atau foto", tint = NexoraNeonLavender, modifier = Modifier.size(21.dp))
                    }
                }
                Surface(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onPickDocument)
                        .testTag("ai_full_pick_doc_btn"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x661C1838),
                    border = BorderStroke(1.dp, NexoraNeonCyan.copy(alpha = 0.55f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.AttachFile, "Lampirkan audio atau dokumen", tint = NexoraNeonCyan, modifier = Modifier.size(21.dp))
                    }
                }
                Surface(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onMic)
                        .testTag("ai_full_mic_btn"),
                    shape = RoundedCornerShape(16.dp),
                    color = if (voicePhase == AiVoicePhase.LISTENING) NexoraNeonMagenta else Color(0x661C1838),
                    border = BorderStroke(1.dp, NexoraNeonCyan.copy(alpha = 0.6f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (voicePhase == AiVoicePhase.LISTENING) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = "Ucapkan perintah Superuser",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            }

            if (partialTranscript.isNotBlank()) {
                Text("Mendengarkan: \"$partialTranscript\"", color = NexoraNeonCyan, fontSize = 12.sp)
            }

            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Audit dan ringkas galeri sekarang",
                    "Hapus foto duplikat di folder Kuta",
                    "Rapikan Downloads",
                    "Aktifkan WakeLock 60 menit",
                    "Cek statistik indeks",
                ).forEach { prompt ->
                    Surface(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onQuickPrompt(prompt) },
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0x45261F4B),
                        border = BorderStroke(1.dp, NexoraNeonLavender.copy(alpha = 0.35f)),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(prompt, color = Color(0xFFE9D5FF), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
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

            Text(
                text = "OTORITAS & KONFIRMASI TINDAKAN",
                color = NexoraNeonCyan,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.5.sp,
                letterSpacing = 0.6.sp,
            )

            AiAuthoritySwitchRow(
                title = "Konfirmasi Hapus & Edit",
                subtitle = "Selalu meminta konfirmasi sebelum menghapus atau mengubah media (foto, video, album).",
                checked = settings.aiConfirmSensitive,
                testTag = "ai_switch_confirm_sensitive",
                onCheckedChange = { settings.put(SettingsStore.KEY_AI_CONFIRM_SENSITIVE, it) },
            )
            AiAuthoritySwitchRow(
                title = "Bypass Perintah Langsung",
                subtitle = "Eksekusi perintah hapus/ubah tanpa pop-up konfirmasi tambahan jika diperintahkan eksplisit (tetap mendukung Undo).",
                checked = settings.aiBypassDirect,
                testTag = "ai_switch_bypass_direct",
                onCheckedChange = { settings.put(SettingsStore.KEY_AI_BYPASS_DIRECT, it) },
            )
            AiAuthoritySwitchRow(
                title = "Otoritas Setelan Aplikasi",
                subtitle = "Izinkan AI memodifikasi pengaturan internal aplikasi (WakeLock, Mode, Tema) via perintah suara/teks.",
                checked = settings.aiAuthAppSettings,
                testTag = "ai_switch_auth_settings",
                onCheckedChange = { settings.put(SettingsStore.KEY_AI_AUTH_APP_SETTINGS, it) },
            )
            AiAuthoritySwitchRow(
                title = "Kendali Media & File Sistem",
                subtitle = "Akses penuh untuk manajemen berkas, pembersihan duplikat, brankas, dan folder cloud.",
                checked = settings.aiAuthMediaFs,
                testTag = "ai_switch_auth_media",
                onCheckedChange = { settings.put(SettingsStore.KEY_AI_AUTH_MEDIA_FS, it) },
            )

            if (state.auditLog.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "RIWAYAT AUDIT EKSEKUSI AI (${state.auditLog.size})",
                        color = NexoraNeonCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                    )
                    TextButton(
                        onClick = onClearHistory,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_clear_audit_btn"),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, null, tint = Color(0xFFB4B4D0), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Bersihkan", color = Color(0xFFB4B4D0), fontSize = 11.5.sp)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.auditLog.take(6).forEach { entry ->
                        AiAuditLogRow(entry = entry, onReplay = { onQuickPrompt(entry.commandText) })
                    }
                }
            }

            if (state.messages.isNotEmpty()) {
                Text("LOG & RESPON TERBARU", color = Color(0xFFB4B4D0), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.messages.takeLast(4).forEach { msg ->
                        AiChatBubble(msg = msg, onOpenSearch = onOpenSearch, onOpenRoute = onOpenRoute)
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenFullAiHub)
                    .testTag("ai_open_hub_button"),
                shape = RoundedCornerShape(16.dp),
                color = Color(0x451D1B38),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.Tune, null, tint = NexoraNeonLavender, modifier = Modifier.size(20.dp))
                    Text("Buka Pengaturan AI Hibrida & Indeks ML Kit", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
internal fun AiAuditLogRow(entry: AiAuditLogEntry, onReplay: () -> Unit) {
    val badgeColor = when (entry.status) {
        AiAuditStatus.SUCCESS -> Color(0xFF10B981)
        AiAuditStatus.DENIED -> Color(0xFFEF4444)
        AiAuditStatus.CANCELLED -> Color(0xFFF59E0B)
        AiAuditStatus.UNDONE -> NexoraNeonCyan
    }
    val statusText = when (entry.status) {
        AiAuditStatus.SUCCESS -> "Berhasil"
        AiAuditStatus.DENIED -> "Ditolak"
        AiAuditStatus.CANCELLED -> "Dibatalkan"
        AiAuditStatus.UNDONE -> "Diurungkan"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color(0x4515132B),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.timeLabel, color = Color(0xFF9F9EC4), fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    Text(statusText, color = badgeColor, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    Text("• ${entry.actionLabel}", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(entry.summary, color = Color(0xFFD6D3EC), fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onReplay, modifier = Modifier.testTag("ai_audit_replay_${entry.id}")) {
                Icon(Icons.Rounded.Replay, "Ulangi perintah ${entry.commandText}", tint = NexoraNeonCyan, modifier = Modifier.size(18.dp))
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x55181432))
            .border(1.dp, if (checked) NexoraNeonLavender.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .minimumInteractiveComponentSize()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            Text(subtitle, color = Color(0xFFB4B4D0), fontSize = 11.5.sp, lineHeight = 15.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = NexoraNeonLavender,
                uncheckedThumbColor = Color(0xFF9CA3AF),
                uncheckedTrackColor = Color(0xFF272445),
            ),
        )
    }
}
