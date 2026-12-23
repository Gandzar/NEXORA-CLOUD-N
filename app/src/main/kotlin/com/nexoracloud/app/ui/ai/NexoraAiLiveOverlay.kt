package com.nexoracloud.app.ui.ai

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.nexoracloud.app.ai.AiVoicePhase
import com.nexoracloud.app.data.SettingsStore

/**
 * Antarmuka lengkap overlay Nexora AI Live:
 * - Mode Medium (Gemini Live & Dialog AI meluncur dari atas + Photo Picker Vision Q&A)
 * - Mode Full ("Pusat Otoritas AI & Kendali / Superuser Mode" + Audit Eksekusi)
 * - Mode Ringkas (Floating Pill di layer bawah saat diminimalkan)
 */
@Composable
fun NexoraAiLiveOverlay(
    controller: NexoraAiLiveController,
    settings: SettingsStore,
    onOpenSearch: (String) -> Unit,
    onNavigateRoute: (String) -> Unit,
    onOpenFullAiHub: () -> Unit,
    bottomNavInsetPadding: PaddingValues,
    showCompactPill: Boolean = true,
) {
    val ctx = LocalContext.current
    val state by controller.ui.collectAsState()
    val voicePhase by controller.voicePhase.collectAsState()
    val amplitude by controller.voiceAmplitude.collectAsState()
    val partialTranscript by controller.partialTranscript.collectAsState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            controller.attachPhoto(uri)
        }
    }

    var pendingVoiceAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val audioPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingVoiceAction
        pendingVoiceAction = null
        if (granted) {
            action?.invoke()
        } else {
            Toast.makeText(
                ctx,
                "Izin mikrofon diperlukan untuk suara. Anda tetap dapat mengetik perintah.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    fun runWithMicPermission(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingVoiceAction = action
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun pickPhotoForAi() {
        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    BackHandler(enabled = state.mode == AiLiveDisplayMode.MEDIUM || state.mode == AiLiveDisplayMode.FULL) {
        when (state.mode) {
            AiLiveDisplayMode.FULL -> controller.setMode(AiLiveDisplayMode.MEDIUM)
            AiLiveDisplayMode.MEDIUM -> controller.setMode(AiLiveDisplayMode.COMPACT)
            else -> controller.setMode(AiLiveDisplayMode.HIDDEN)
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 1. Mode Ringkas (Floating Pill di bagian bawah galeri)
        AnimatedVisibility(
            visible = state.mode == AiLiveDisplayMode.COMPACT && showCompactPill,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = bottomNavInsetPadding.calculateBottomPadding() + 86.dp,
                ),
            enter = fadeIn() + slideInVertically(spring(dampingRatio = 0.78f, stiffness = 360f)) { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            NexoraAiLiveFloatingPill(
                state = state,
                voicePhase = voicePhase,
                amplitude = amplitude,
                onExpand = { controller.openFromTopBar() },
                onMicClick = {
                    if (voicePhase == AiVoicePhase.LISTENING) {
                        controller.stopVoiceNow()
                    } else {
                        runWithMicPermission {
                            controller.setMode(AiLiveDisplayMode.MEDIUM)
                            controller.startSingleVoiceNote()
                        }
                    }
                },
                onClose = { controller.setMode(AiLiveDisplayMode.HIDDEN) },
            )
        }

        // 2. Backdrop + Mode Medium / Mode Full meluncur dari atas
        val expanded = state.mode == AiLiveDisplayMode.MEDIUM || state.mode == AiLiveDisplayMode.FULL
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x99060512))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { controller.setMode(AiLiveDisplayMode.COMPACT) },
                    ),
            )
        }

        AnimatedVisibility(
            visible = state.mode == AiLiveDisplayMode.MEDIUM,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically(spring(dampingRatio = 0.82f, stiffness = 320f)) { -it },
            exit = fadeOut() + slideOutVertically { -it },
        ) {
            NexoraAiMediumPanel(
                state = state,
                settings = settings,
                voicePhase = voicePhase,
                amplitude = amplitude,
                partialTranscript = partialTranscript,
                onMinimize = { controller.setMode(AiLiveDisplayMode.COMPACT) },
                onClose = { controller.setMode(AiLiveDisplayMode.HIDDEN) },
                onSwitchToFull = { controller.setMode(AiLiveDisplayMode.FULL) },
                onToggleTts = { settings.put(SettingsStore.KEY_AI_VOICE_TTS, !settings.aiVoiceTts) },
                onPickPhoto = ::pickPhotoForAi,
                onRemovePhoto = { controller.attachPhoto(null) },
                onGalleryBriefing = { controller.submitCommand("Audit dan ringkas galeri sekarang", fromVoice = false) },
                onVoiceNote = {
                    if (voicePhase == AiVoicePhase.LISTENING) controller.stopVoiceNow()
                    else runWithMicPermission { controller.startSingleVoiceNote() }
                },
                onToggleLive = {
                    if (state.liveTalkActive) controller.toggleLiveTalk()
                    else runWithMicPermission { controller.toggleLiveTalk() }
                },
                onToggleType = { controller.toggleInlineComposer() },
                onDraftChange = controller::updateDraft,
                onSend = { controller.submitCommand(state.inputDraft, fromVoice = false) },
                onConfirmPending = controller::confirmPendingAction,
                onCancelPending = controller::cancelPendingAction,
                onUndo = controller::triggerUndo,
                onOpenSearch = { q ->
                    onOpenSearch(q)
                    controller.setMode(AiLiveDisplayMode.COMPACT)
                },
                onOpenRoute = { r ->
                    controller.setMode(AiLiveDisplayMode.COMPACT)
                    onNavigateRoute(r)
                },
            )
        }

        AnimatedVisibility(
            visible = state.mode == AiLiveDisplayMode.FULL,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically(spring(dampingRatio = 0.84f, stiffness = 310f)) { -it },
            exit = fadeOut() + slideOutVertically { -it },
        ) {
            NexoraAiFullSuperuserPanel(
                state = state,
                settings = settings,
                voicePhase = voicePhase,
                partialTranscript = partialTranscript,
                onSwitchToMedium = { controller.setMode(AiLiveDisplayMode.MEDIUM) },
                onMinimize = { controller.setMode(AiLiveDisplayMode.COMPACT) },
                onClose = { controller.setMode(AiLiveDisplayMode.HIDDEN) },
                onDraftChange = controller::updateDraft,
                onSend = { controller.submitCommand(state.inputDraft, fromVoice = false) },
                onPickPhoto = ::pickPhotoForAi,
                onRemovePhoto = { controller.attachPhoto(null) },
                onMic = {
                    if (voicePhase == AiVoicePhase.LISTENING) controller.stopVoiceNow()
                    else runWithMicPermission { controller.startSingleVoiceNote() }
                },
                onQuickPrompt = { controller.submitCommand(it, fromVoice = false) },
                onConfirmPending = controller::confirmPendingAction,
                onCancelPending = controller::cancelPendingAction,
                onUndo = controller::triggerUndo,
                onClearHistory = controller::clearConversation,
                onOpenSearch = { q ->
                    onOpenSearch(q)
                    controller.setMode(AiLiveDisplayMode.COMPACT)
                },
                onOpenRoute = { r ->
                    controller.setMode(AiLiveDisplayMode.COMPACT)
                    onNavigateRoute(r)
                },
                onOpenFullAiHub = {
                    controller.setMode(AiLiveDisplayMode.COMPACT)
                    onOpenFullAiHub()
                },
            )
        }
    }
}

@Composable
private fun NexoraAiMediumPanel(
    state: NexoraAiLiveUiState,
    settings: SettingsStore,
    voicePhase: AiVoicePhase,
    amplitude: Float,
    partialTranscript: String,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onSwitchToFull: () -> Unit,
    onToggleTts: () -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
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
            // Header Mode Medium
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                            state.busy -> "Memproses perintah…"
                            else -> "Dialog Cerdas & Vision Foto"
                        },
                        color = NexoraNeonCyan,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                IconButton(
                    onClick = onPickPhoto,
                    modifier = Modifier.testTag("ai_medium_pick_photo_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = "Pilih foto untuk ditanyakan ke AI",
                        tint = NexoraNeonLavender,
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

            // Gelombang Suara Real-Time Neon Cyan-Magenta-Ungu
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

            // Balon Dialog Kontekstual
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 215.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.messages.takeLast(14), key = { it.id }) { msg ->
                    AiChatBubble(
                        msg = msg,
                        onOpenSearch = onOpenSearch,
                        onOpenRoute = onOpenRoute,
                    )
                }
            }

            // Chip cepat Audit Galeri & Tanya Foto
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
                        .clickable(enabled = !state.busy, onClick = onPickPhoto)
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
                        Icon(Icons.Rounded.AddPhotoAlternate, null, tint = NexoraNeonLavender, modifier = Modifier.size(16.dp))
                        Text("Tanya Foto", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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

            state.attachedPhotoUri?.let { uri ->
                AiAttachedPhotoChip(uri = uri, onRemove = onRemovePhoto)
            }

            // Input teks opsional saat tombol Tulis ditekan atau ada foto terlampir
            AnimatedVisibility(visible = state.showInlineComposer || state.attachedPhotoUri != null) {
                AiCommandInputField(
                    value = state.inputDraft,
                    busy = state.busy,
                    hasAttachment = state.attachedPhotoUri != null,
                    placeholder = if (state.attachedPhotoUri != null) "Tanyakan apa saja tentang foto ini…" else "Tulis perintah suara/teks di sini…",
                    onValueChange = onDraftChange,
                    onSend = onSend,
                    testTag = "ai_medium_command_input",
                )
            }

            // Tombol Orb Mikrofon Bercahaya + 4 Tombol Cepat Bawah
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
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = Color.White,
                        )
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

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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

@Composable
private fun NexoraAiFullSuperuserPanel(
    state: NexoraAiLiveUiState,
    settings: SettingsStore,
    voicePhase: AiVoicePhase,
    partialTranscript: String,
    onSwitchToMedium: () -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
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
            // Header Superuser Mode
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
                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier.testTag("ai_full_minimize_btn"),
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Minimalkan", tint = Color.White, modifier = Modifier.size(24.dp))
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("ai_full_close_btn"),
                ) {
                    Icon(Icons.Rounded.Close, "Tutup", tint = Color(0xFFC4C2DE), modifier = Modifier.size(20.dp))
                }
            }

            state.attachedPhotoUri?.let { uri ->
                AiAttachedPhotoChip(uri = uri, onRemove = onRemovePhoto)
            }

            // Kolom Perintah Bebas Superuser + Foto + Mic
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    AiCommandInputField(
                        value = state.inputDraft,
                        busy = state.busy,
                        hasAttachment = state.attachedPhotoUri != null,
                        placeholder = "Tulis atau ucapkan perintah apa saja... (hapus, edit, pindahkan, atur setelan)",
                        onValueChange = onDraftChange,
                        onSend = onSend,
                        testTag = "ai_full_command_input",
                    )
                }
                Surface(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onPickPhoto)
                        .testTag("ai_full_pick_photo_btn"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x661C1838),
                    border = BorderStroke(1.dp, NexoraNeonLavender.copy(alpha = 0.55f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "Lampirkan foto untuk analisis AI",
                            tint = NexoraNeonLavender,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Surface(
                    modifier = Modifier
                        .size(52.dp)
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
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            if (partialTranscript.isNotBlank()) {
                Text(
                    text = "Mendengarkan: \"$partialTranscript\"",
                    color = NexoraNeonCyan,
                    fontSize = 12.sp,
                )
            }

            // Chip contoh perintah cepat Superuser
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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

            // Panel 4 Sakelar Otoritas yang Dikendalikan User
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

            // Riwayat Audit Eksekusi AI Real-Time + Bersihkan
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
                        AiAuditLogRow(
                            entry = entry,
                            onReplay = { onQuickPrompt(entry.commandText) },
                        )
                    }
                }
            }

            // Riwayat Singkat Respon
            if (state.messages.isNotEmpty()) {
                Text(
                    text = "LOG & RESPON TERBARU",
                    color = Color(0xFFB4B4D0),
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.messages.takeLast(4).forEach { msg ->
                        AiChatBubble(
                            msg = msg,
                            onOpenSearch = onOpenSearch,
                            onOpenRoute = onOpenRoute,
                        )
                    }
                }
            }

            // Tautan ke Pusat AI & Indeks Lengkap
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
                    Text(
                        text = "Buka Pengaturan AI Hibrida & Indeks ML Kit",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun AiCommandInputField(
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
        placeholder = {
            Text(placeholder, color = Color(0xFF9F9EC4), fontSize = 12.5.sp)
        },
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
private fun AiQuickActionChip(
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
        border = BorderStroke(
            width = 1.dp,
            color = if (active) NexoraNeonCyan else Color.White.copy(alpha = 0.12f),
        ),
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
