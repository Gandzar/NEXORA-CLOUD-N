package com.nexoracloud.app.ui.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
 * Overlay utama Nexora AI:
 * - Mode Ringkas (Floating Pill bawah)
 * - Mode Medium (Gemini-style Dialog & Smart Exclusion)
 * - Mode Full (Pusat Otoritas AI & Audit)
 * - Mode Live (Kanvas gradien gelap layar penuh dengan gelombang suara)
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

    var showApiKeyDialog by remember { mutableStateOf(false) }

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

    fun openStoragePermissionSettings() {
        runCatching {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${ctx.packageName}"),
                )
            } else {
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${ctx.packageName}"),
                )
            }
            ctx.startActivity(intent)
        }.onFailure {
            Toast.makeText(ctx, "Buka Setelan Aplikasi → Izin Penyimpanan.", Toast.LENGTH_LONG).show()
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

    BackHandler(enabled = state.liveFullScreenOpen || state.mode == AiLiveDisplayMode.MEDIUM || state.mode == AiLiveDisplayMode.FULL) {
        when {
            state.liveFullScreenOpen -> controller.returnFromLiveCanvasToChat()
            state.mode == AiLiveDisplayMode.FULL -> controller.setMode(AiLiveDisplayMode.MEDIUM)
            state.mode == AiLiveDisplayMode.MEDIUM -> controller.setMode(AiLiveDisplayMode.COMPACT)
            else -> controller.setMode(AiLiveDisplayMode.HIDDEN)
        }
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = state.mode == AiLiveDisplayMode.COMPACT && showCompactPill && !state.liveFullScreenOpen,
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

        val expanded = (state.mode == AiLiveDisplayMode.MEDIUM || state.mode == AiLiveDisplayMode.FULL) && !state.liveFullScreenOpen
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x88000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { controller.setMode(AiLiveDisplayMode.COMPACT) },
                    ),
            )
        }

        AnimatedVisibility(
            visible = state.mode == AiLiveDisplayMode.MEDIUM && !state.liveFullScreenOpen,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically(spring(dampingRatio = 0.82f, stiffness = 320f)) { -it },
            exit = fadeOut() + slideOutVertically { -it },
        ) {
            NexoraAiMediumPanel(
                state = state,
                voicePhase = voicePhase,
                amplitude = amplitude,
                partialTranscript = partialTranscript,
                onMinimize = { controller.setMode(AiLiveDisplayMode.COMPACT) },
                onClose = { controller.setMode(AiLiveDisplayMode.HIDDEN) },
                onSwitchToFull = { controller.setMode(AiLiveDisplayMode.FULL) },
                onPickMedia = ::pickVisualMediaForAi,
                onPickDocument = ::pickDocumentOrAudioForAi,
                onRemoveMedia = { controller.attachMedia(null) },
                onQuickSuggestion = { controller.submitCommand(it, fromVoice = false) },
                onVoiceNote = {
                    if (voicePhase == AiVoicePhase.LISTENING) controller.stopVoiceNow()
                    else runWithMicPermission { controller.startSingleVoiceNote() }
                },
                onToggleLive = {
                    if (state.liveTalkActive || state.liveFullScreenOpen) controller.toggleLiveTalk()
                    else runWithMicPermission { controller.toggleLiveTalk() }
                },
                onDraftChange = controller::updateDraft,
                onSend = { controller.submitCommand(state.inputDraft, fromVoice = false) },
                onConfirmPending = controller::confirmPendingAction,
                onCancelPending = controller::cancelPendingAction,
                onConfirmSmartDelete = controller::confirmSmartDelete,
                onMoveProtectedToVault = controller::moveProtectedToVault,
                onCancelSmartDelete = controller::cancelSmartDelete,
                onGrantStoragePermission = ::openStoragePermissionSettings,
                onFixApiKey = { showApiKeyDialog = true },
                onSwitchLocalMode = controller::switchToLocalMode,
                onDismissErrorAction = controller::dismissErrorAction,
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
            visible = state.mode == AiLiveDisplayMode.FULL && !state.liveFullScreenOpen,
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
                onToggleLive = {
                    if (state.liveTalkActive || state.liveFullScreenOpen) controller.toggleLiveTalk()
                    else runWithMicPermission { controller.toggleLiveTalk() }
                },
                onQuickPrompt = { controller.submitCommand(it, fromVoice = false) },
                onConfirmPending = controller::confirmPendingAction,
                onCancelPending = controller::cancelPendingAction,
                onConfirmSmartDelete = controller::confirmSmartDelete,
                onMoveProtectedToVault = controller::moveProtectedToVault,
                onCancelSmartDelete = controller::cancelSmartDelete,
                onGrantStoragePermission = ::openStoragePermissionSettings,
                onFixApiKey = { showApiKeyDialog = true },
                onSwitchLocalMode = controller::switchToLocalMode,
                onDismissErrorAction = controller::dismissErrorAction,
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

        AnimatedVisibility(
            visible = state.liveFullScreenOpen,
            enter = fadeIn() + slideInVertically { it / 6 },
            exit = fadeOut() + slideOutVertically { it / 6 },
        ) {
            NexoraAiLiveCanvasMode(
                state = state,
                voicePhase = voicePhase,
                amplitude = amplitude,
                partialTranscript = partialTranscript,
                ttsEnabled = settings.aiVoiceTts,
                onToggleTts = { settings.put(SettingsStore.KEY_AI_VOICE_TTS, !settings.aiVoiceTts) },
                onToggleListen = {
                    if (voicePhase == AiVoicePhase.LISTENING) controller.stopVoiceNow()
                    else runWithMicPermission { controller.toggleLiveTalk() }
                },
                onReturnToChat = controller::returnFromLiveCanvasToChat,
                onClose = controller::stopVoiceNow,
            )
        }
    }

    if (showApiKeyDialog) {
        NexoraApiKeyDialog(
            settings = settings,
            onDismiss = { showApiKeyDialog = false },
            onSaved = { msg ->
                controller.dismissErrorAction()
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            },
        )
    }
}
