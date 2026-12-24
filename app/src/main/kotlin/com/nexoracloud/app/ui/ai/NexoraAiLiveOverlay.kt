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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nexoracloud.app.ai.AiVoicePhase
import com.nexoracloud.app.data.SettingsStore

/**
 * Overlay utama Nexora AI Live:
 * - Mode Ringkas (Floating Pill bawah)
 * - Mode Medium (Gemini Live & Dialog Multimodal: Video, Audio, Dokumen, Foto)
 * - Mode Full ("Pusat Otoritas AI & Kendali / Superuser Mode")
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

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) controller.attachMedia(uri)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) controller.attachMedia(uri)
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

    fun pickVisualMediaForAi() {
        mediaPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
        )
    }

    fun pickDocumentOrAudioForAi() {
        documentPickerLauncher.launch(
            arrayOf("audio/*", "application/pdf", "text/*", "video/*", "image/*", "*/*"),
        )
    }

    BackHandler(enabled = state.mode == AiLiveDisplayMode.MEDIUM || state.mode == AiLiveDisplayMode.FULL) {
        when (state.mode) {
            AiLiveDisplayMode.FULL -> controller.setMode(AiLiveDisplayMode.MEDIUM)
            AiLiveDisplayMode.MEDIUM -> controller.setMode(AiLiveDisplayMode.COMPACT)
            else -> controller.setMode(AiLiveDisplayMode.HIDDEN)
        }
    }

    Box(Modifier.fillMaxSize()) {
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
                onPickMedia = ::pickVisualMediaForAi,
                onPickDocument = ::pickDocumentOrAudioForAi,
                onRemoveMedia = { controller.attachMedia(null) },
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
                onPickMedia = ::pickVisualMediaForAi,
                onPickDocument = ::pickDocumentOrAudioForAi,
                onRemoveMedia = { controller.attachMedia(null) },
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
