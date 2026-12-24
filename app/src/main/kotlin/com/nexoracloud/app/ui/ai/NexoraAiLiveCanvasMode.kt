package com.nexoracloud.app.ui.ai

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiVoicePhase

/**
 * Mode Live layar penuh dengan kanvas gradien gelap khas Gemini Live,
 * animasi gelombang suara responsif, transkrip langsung, dan kontrol suara ringkas.
 */
@Composable
internal fun NexoraAiLiveCanvasMode(
    state: NexoraAiLiveUiState,
    voicePhase: AiVoicePhase,
    amplitude: Float,
    partialTranscript: String,
    ttsEnabled: Boolean,
    onToggleTts: () -> Unit,
    onToggleListen: () -> Unit,
    onReturnToChat: () -> Unit,
    onClose: () -> Unit,
) {
    val topPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val inf = rememberInfiniteTransition(label = "live_canvas_orb")
    val pulse by inf.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            tween(1800, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "orb_pulse",
    )
    val orbScale = when (voicePhase) {
        AiVoicePhase.LISTENING -> (pulse + amplitude * 0.22f).coerceIn(0.9f, 1.35f)
        AiVoicePhase.SPEAKING -> pulse * 1.06f
        AiVoicePhase.PROCESSING -> 1.0f
        AiVoicePhase.IDLE -> 0.94f
    }

    val lastAiReply = state.messages.lastOrNull { !it.isUser }?.text.orEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF070A1A),
                        Color(0xFF0F1336),
                        Color(0xFF15103B),
                        Color(0xFF06070F),
                    ),
                ),
            )
            .navigationBarsPadding()
            .padding(top = topPad + 10.dp, start = 20.dp, end = 20.dp, bottom = 24.dp)
            .testTag("ai_live_canvas_mode"),
    ) {
        // Header satu baris rapi
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NexoraAiSparkleLogo(
                active = voicePhase != AiVoicePhase.IDLE || state.busy,
                size = 28.dp,
            )
            Text(
                text = "Nexora Live",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onToggleTts,
                modifier = Modifier.testTag("ai_live_canvas_tts_btn"),
            ) {
                Icon(
                    imageVector = if (ttsEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    contentDescription = if (ttsEnabled) "Matikan suara balasan" else "Aktifkan suara balasan",
                    tint = if (ttsEnabled) NexoraNeonCyan else Color(0xFF94A3B8),
                )
            }
            IconButton(
                onClick = onReturnToChat,
                modifier = Modifier.testTag("ai_live_canvas_chat_btn"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChatBubbleOutline,
                    contentDescription = "Kembali ke percakapan",
                    tint = Color.White,
                )
            }
        }

        // Area tengah: Orb bercahaya + gelombang suara + teks transkrip/balasan
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center)
                .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(
                modifier = Modifier.size(164.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(152.dp)
                        .scale(orbScale)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    NexoraNeonCyan.copy(alpha = 0.55f),
                                    NexoraNeonLavender.copy(alpha = 0.35f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .scale(orbScale * 0.96f)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    NexoraNeonBlue,
                                    NexoraNeonLavender,
                                    NexoraNeonMagenta,
                                ),
                            ),
                        )
                        .border(1.5.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.busy || voicePhase == AiVoicePhase.PROCESSING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(34.dp),
                            color = Color.White,
                            strokeWidth = 3.dp,
                        )
                    } else {
                        NexoraAiSparkleLogo(active = true, size = 44.dp)
                    }
                }
            }

            NexoraAiLiveWaveform(
                phase = voicePhase,
                amplitude = amplitude,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            )

            Text(
                text = when {
                    voicePhase == AiVoicePhase.LISTENING -> "Mendengarkan…"
                    voicePhase == AiVoicePhase.SPEAKING -> "Nexora AI berbicara…"
                    state.busy || voicePhase == AiVoicePhase.PROCESSING -> "Menjalankan perintah…"
                    else -> "Mode Live siap — ketuk mikrofon untuk bicara"
                },
                color = NexoraNeonCyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )

            if (partialTranscript.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "\"$partialTranscript\"",
                        color = Color.White,
                        fontSize = 16.sp,
                        lineHeight = 23.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            } else if (lastAiReply.isNotBlank()) {
                Text(
                    text = lastAiReply,
                    color = Color(0xFFE2E8F0),
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }

        // Kontrol bawah: Mic/Jeda + Tutup Live
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onToggleListen,
                shape = CircleShape,
                color = if (voicePhase == AiVoicePhase.LISTENING) NexoraNeonLavender else Color.White.copy(alpha = 0.14f),
                modifier = Modifier.size(64.dp).testTag("ai_live_canvas_mic_btn"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (voicePhase == AiVoicePhase.LISTENING) Icons.Rounded.Pause else Icons.Rounded.Mic,
                        contentDescription = if (voicePhase == AiVoicePhase.LISTENING) "Jeda mendengarkan" else "Mulai bicara",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Surface(
                onClick = onClose,
                shape = CircleShape,
                color = Color(0xFFDC2626),
                modifier = Modifier.size(64.dp).testTag("ai_live_canvas_end_btn"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Akhiri Mode Live",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
