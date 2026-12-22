package com.nexoracloud.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.ui.theme.Palette

private fun DrawScope.blob(color: Color, cx: Float, cy: Float, r: Float, alpha: Float) {
    val center = Offset(cx, cy)
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), center = center, radius = r),
        radius = r,
        center = center,
    )
}

private fun DrawScope.drawMesh(p: Palette, accent: Color, a: Float, b: Float, c: Float) {
    val w = size.width
    val h = size.height
    blob(p.mesh1, w * (0.05f + 0.45f * a), h * (0.05f + 0.20f * b), w * 1.05f, 0.85f)
    blob(p.mesh2, w * (1.00f - 0.40f * b), h * (0.28f + 0.18f * c), w * 1.00f, 0.80f)
    blob(p.mesh3, w * (0.20f + 0.40f * c), h * (0.98f - 0.22f * a), w * 1.10f, 0.80f)
    blob(accent, w * (0.90f - 0.30f * a), h * (0.72f + 0.12f * b), w * 0.60f, 0.22f)
    drawRect(
        brush = Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.14f), Color.Transparent, Color.White.copy(alpha = 0.08f)),
            start = Offset(0f, 0f),
            end = Offset(w, h),
        ),
    )
}

/**
 * Latar "liquid": gumpalan warna yang bergerak pelan.
 * - Mode Premium + animasi latar ON: bergerak halus via infinite transition.
 * - Mode Standar / Ekstra (statis): di-cache via drawWithCache agar tidak dihitung ulang tiap recomposition.
 * - Mode Lite (glassEffects OFF): warna polos bersih tanpa overdraw radial gradient.
 */
@Composable
fun MeshBackground(modifier: Modifier = Modifier) {
    val t = Nx.tokens
    if (!t.perf.glassEffects && !t.perf.animatedMeshBg) {
        Box(modifier.fillMaxSize().background(t.palette.bg))
        return
    }
    val animate = t.animatedBg && t.perf.animatedMeshBg && t.motion != MotionLevel.OFF
    Box(modifier.fillMaxSize().background(t.palette.bg)) {
        if (animate) {
            val inf = rememberInfiniteTransition(label = "mesh")
            val a = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(23000, easing = LinearEasing), RepeatMode.Reverse), label = "a")
            val b = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(31000, easing = LinearEasing), RepeatMode.Reverse), label = "b")
            val c = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(41000, easing = LinearEasing), RepeatMode.Reverse), label = "c")
            Box(Modifier.fillMaxSize().drawBehind { drawMesh(t.palette, t.accent, a.value, b.value, c.value) })
        } else {
            val p = t.palette
            val accent = t.accent
            Box(
                Modifier.fillMaxSize().drawWithCache {
                    val w = size.width
                    val h = size.height
                    val c1 = Offset(w * 0.275f, h * 0.15f)
                    val r1 = w * 1.05f
                    val b1 = Brush.radialGradient(listOf(p.mesh1.copy(alpha = 0.85f), Color.Transparent), c1, r1)
                    val c2 = Offset(w * 0.80f, h * 0.37f)
                    val r2 = w * 1.00f
                    val b2 = Brush.radialGradient(listOf(p.mesh2.copy(alpha = 0.80f), Color.Transparent), c2, r2)
                    val c3 = Offset(w * 0.40f, h * 0.87f)
                    val r3 = w * 1.10f
                    val b3 = Brush.radialGradient(listOf(p.mesh3.copy(alpha = 0.80f), Color.Transparent), c3, r3)
                    val c4 = Offset(w * 0.75f, h * 0.78f)
                    val r4 = w * 0.60f
                    val b4 = Brush.radialGradient(listOf(accent.copy(alpha = 0.22f), Color.Transparent), c4, r4)
                    val sheen = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.14f), Color.Transparent, Color.White.copy(alpha = 0.08f)),
                        start = Offset.Zero,
                        end = Offset(w, h),
                    )
                    onDrawBehind {
                        drawCircle(b1, r1, c1)
                        drawCircle(b2, r2, c2)
                        drawCircle(b3, r3, c3)
                        drawCircle(b4, r4, c4)
                        drawRect(sheen)
                    }
                },
            )
        }
    }
}
