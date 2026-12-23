package com.nexoracloud.app.ui.ai

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nexoracloud.app.ai.AiVoicePhase
import kotlin.math.PI
import kotlin.math.sin

val NexoraNeonCyan = Color(0xFF00E5FF)
val NexoraNeonBlue = Color(0xFF38BDF8)
val NexoraNeonLavender = Color(0xFFA855F7)
val NexoraNeonMagenta = Color(0xFFEC4899)
val NexoraDarkGlassSurface = Color(0xFF100E24)

/** Logo bintang AI Nexora bercahaya gradasi biru-cyan hingga ungu-lavender. */
@Composable
fun NexoraAiSparkleLogo(
    active: Boolean = false,
    size: Dp = 26.dp,
    modifier: Modifier = Modifier,
) {
    val inf = rememberInfiniteTransition(label = "ai_logo_glow")
    val pulse by inf.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )

    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f

            val auraRadius = (w * 0.50f) * if (active) pulse else 0.88f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NexoraNeonCyan.copy(alpha = if (active) 0.38f else 0.20f),
                        NexoraNeonLavender.copy(alpha = if (active) 0.24f else 0.12f),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = auraRadius,
                ),
                radius = auraRadius,
                center = Offset(cx, cy),
            )

            // Bintang 4-sisi utama (Sparkle)
            val rOuter = w * 0.40f
            val rInner = w * 0.12f
            val star = Path().apply {
                moveTo(cx, cy - rOuter)
                quadraticTo(cx + rInner * 0.2f, cy - rInner * 0.2f, cx + rOuter, cy)
                quadraticTo(cx + rInner * 0.2f, cy + rInner * 0.2f, cx, cy + rOuter)
                quadraticTo(cx - rInner * 0.2f, cy + rInner * 0.2f, cx - rOuter, cy)
                quadraticTo(cx - rInner * 0.2f, cy - rInner * 0.2f, cx, cy - rOuter)
                close()
            }
            drawPath(
                path = star,
                brush = Brush.linearGradient(
                    colors = listOf(NexoraNeonCyan, NexoraNeonBlue, NexoraNeonLavender, NexoraNeonMagenta),
                    start = Offset(0f, 0f),
                    end = Offset(w, h),
                ),
            )

            // Bintang kecil aksen kanan-atas
            val sx = cx + w * 0.26f
            val sy = cy - h * 0.26f
            val sr = w * 0.12f
            val mini = Path().apply {
                moveTo(sx, sy - sr)
                quadraticTo(sx, sy, sx + sr, sy)
                quadraticTo(sx, sy, sx, sy + sr)
                quadraticTo(sx, sy, sx - sr, sy)
                quadraticTo(sx, sy, sx, sy - sr)
                close()
            }
            drawPath(mini, color = NexoraNeonCyan)
        }
    }
}

/** Gelombang suara real-time neon cyan-magenta-ungu untuk Mode Medium & Live. */
@Composable
fun NexoraAiLiveWaveform(
    phase: AiVoicePhase,
    amplitude: Float,
    modifier: Modifier = Modifier,
) {
    val inf = rememberInfiniteTransition(label = "live_waveform")
    val shift by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing), RepeatMode.Restart),
        label = "phase_shift",
    )
    val smoothAmp by animateFloatAsState(
        targetValue = when (phase) {
            AiVoicePhase.LISTENING -> (0.30f + amplitude * 0.70f).coerceIn(0.22f, 1.0f)
            AiVoicePhase.SPEAKING -> 0.62f
            AiVoicePhase.PROCESSING -> 0.40f
            AiVoicePhase.IDLE -> 0.14f
        },
        animationSpec = tween(140),
        label = "smooth_amp",
    )

    Canvas(
        modifier
            .fillMaxWidth()
            .height(68.dp),
    ) {
        val w = size.width
        val h = size.height
        val midY = h / 2f

        // Garis tengah lembut
        drawLine(
            color = Color.White.copy(alpha = 0.08f),
            start = Offset(12f, midY),
            end = Offset(w - 12f, midY),
            strokeWidth = 1.5f,
        )

        val layers = listOf(
            Triple(1.0f, 1.0f, listOf(NexoraNeonCyan, NexoraNeonLavender, NexoraNeonMagenta)),
            Triple(0.76f, 1.45f, listOf(NexoraNeonLavender, NexoraNeonMagenta, NexoraNeonCyan)),
            Triple(0.52f, 2.05f, listOf(NexoraNeonBlue, NexoraNeonCyan, NexoraNeonLavender)),
        )

        layers.forEachIndexed { idx, (ampScale, freqMul, colors) ->
            val path = Path()
            val steps = 72
            val maxHeight = (h * 0.40f) * smoothAmp * ampScale
            for (s in 0..steps) {
                val t = s / steps.toFloat()
                val x = t * w
                // Envelope agar ujung kiri/kanan meruncing halus
                val envelope = sin(t * PI).toFloat()
                val wave = sin((t * 4.5f * freqMul * PI) + shift * (1f + idx * 0.35f)).toFloat()
                val y = midY + wave * maxHeight * envelope
                if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(colors),
                style = Stroke(
                    width = when (idx) {
                        0 -> 4.2f
                        1 -> 3.0f
                        else -> 2.0f
                    },
                    cap = StrokeCap.Round,
                ),
            )
        }
    }
}

/** Mini-waveform equalizer untuk Mode Ringkas (Floating Pill). */
@Composable
fun NexoraMiniWaveform(
    active: Boolean,
    amplitude: Float,
    modifier: Modifier = Modifier,
) {
    val inf = rememberInfiniteTransition(label = "mini_wave")
    val tick by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "mini_tick",
    )

    Canvas(modifier.size(width = 36.dp, height = 20.dp)) {
        val bars = 5
        val gap = size.width / (bars * 2f)
        val barW = gap * 1.15f
        val maxH = size.height * 0.9f
        val level = if (active) (0.45f + amplitude * 0.55f).coerceIn(0.35f, 1f) else 0.32f
        for (i in 0 until bars) {
            val wave = ((sin(tick + i * 0.9f) + 1f) * 0.5f)
            val bh = (maxH * (0.28f + 0.72f * wave * level)).coerceAtLeast(4f)
            val x = i * (barW + gap * 0.85f) + 2f
            val y = (size.height - bh) / 2f
            val c = when (i % 3) {
                0 -> NexoraNeonCyan
                1 -> NexoraNeonLavender
                else -> NexoraNeonMagenta
            }
            drawRoundRect(
                color = c,
                topLeft = Offset(x, y),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}
