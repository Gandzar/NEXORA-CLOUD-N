package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.nexoracloud.app.ui.theme.Nx

private val DarkSheenBrush = Brush.linearGradient(
    listOf(Color.White.copy(alpha = 0.10f), Color.Transparent, Color.White.copy(alpha = 0.05f)),
)
private val LightSheenBrush = Brush.linearGradient(
    listOf(Color.White.copy(alpha = 0.50f), Color.Transparent, Color.White.copy(alpha = 0.22f)),
)
private val DarkEdgeBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.06f)),
)
private val LightEdgeBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.12f)),
)
private val DarkFlatBorder = Color.White.copy(alpha = 0.10f)
private val LightFlatBorder = Color.Black.copy(alpha = 0.08f)
private val ShadowAmbient = Color.Black.copy(alpha = 0.10f)
private val ShadowSpot = Color.Black.copy(alpha = 0.20f)

/**
 * Permukaan "kaca cair": warna surface tembus pandang + kilau diagonal + tepi terang.
 * Otomatis beralih ke permukaan datar ringan pada Mode Lite untuk mengurangi GPU overdraw & alokasi.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Nx.tokens.radius),
    strong: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val t = Nx.tokens
    val useGlassFx = t.perf.glassEffects
    val useShadow = useGlassFx && (t.perf.backgroundBlur || t.perf.themeColorAnimation)

    val base = if (!useGlassFx) {
        val solidBg = if (strong) t.palette.surface else t.palette.surface.copy(alpha = 0.96f)
        val borderColor = if (t.isDark) DarkFlatBorder else LightFlatBorder
        modifier
            .clip(shape)
            .background(solidBg)
            .border(1.dp, borderColor, shape)
    } else {
        val alpha = if (strong) (t.cardAlpha + 0.18f).coerceAtMost(0.96f) else t.cardAlpha
        val sheen = if (t.isDark) DarkSheenBrush else LightSheenBrush
        val edge = if (t.isDark) DarkEdgeBrush else LightEdgeBrush
        val withShadow = if (useShadow) {
            modifier.shadow(8.dp, shape, clip = false, ambientColor = ShadowAmbient, spotColor = ShadowSpot)
        } else {
            modifier
        }
        withShadow
            .clip(shape)
            .background(t.palette.surface.copy(alpha = alpha))
            .background(sheen)
            .border(1.dp, edge, shape)
    }

    Box(
        modifier = if (onClick != null) base.pressable(onClick = onClick) else base,
        content = content,
    )
}

/** Bentuk item dalam grup: ujung atas/bawah besar, sisi dalam kecil (gaya Foto Lavender). */
@Composable
fun groupShape(index: Int, count: Int): Shape {
    val big = Nx.tokens.radius
    val small = 8.dp
    val top = if (index == 0) big else small
    val bottom = if (index == count - 1) big else small
    return remember(big, top, bottom) {
        RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    }
}

val PillShape: Shape = CircleShape
