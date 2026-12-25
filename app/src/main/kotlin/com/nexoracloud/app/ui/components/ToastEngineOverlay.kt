package com.nexoracloud.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.NexoraToast
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import com.nexoracloud.app.util.ToastPosition
import com.nexoracloud.app.util.ToastStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private fun toastAccent(kind: ToastKind, defaultAccent: Color): Color = when (kind) {
    ToastKind.SUCCESS -> Color(0xFF10B981)
    ToastKind.WARNING, ToastKind.DUPLICATE -> Color(0xFFF59E0B)
    ToastKind.ERROR -> Color(0xFFEF4444)
    ToastKind.TRANSFER -> Color(0xFF38BDF8)
    ToastKind.AI -> Color(0xFFA855F7)
    ToastKind.INFO -> defaultAccent
}

private fun toastIcon(kind: ToastKind): ImageVector = when (kind) {
    ToastKind.SUCCESS -> Icons.Rounded.CheckCircle
    ToastKind.WARNING -> Icons.Rounded.WarningAmber
    ToastKind.ERROR -> Icons.Rounded.ErrorOutline
    ToastKind.TRANSFER -> Icons.Rounded.SwapVert
    ToastKind.DUPLICATE -> Icons.Rounded.ContentCopy
    ToastKind.AI -> Icons.Rounded.AutoAwesome
    ToastKind.INFO -> Icons.Rounded.Info
}

/**
 * Lapisan overlay global Toast Engine (tampil di atas seluruh layar & modal):
 * - Dynamic Island (default): kapsul pegas interaktif dengan aksi cepat
 * - Liquid Bar: border bercahaya + gelombang fluida 60fps hemat GPU
 * - Classic Notif: kartu heads-up multi-baris bergaya SMS
 */
@Composable
fun ToastEngineOverlay(
    bottomNavInset: Dp = 0.dp,
    onNavigateRoute: (String) -> Unit = {},
) {
    val cfg by ToastEngine.config.collectAsState()
    val toast by ToastEngine.current.collectAsState()

    val isTop = cfg.position == ToastPosition.TOP
    Box(
        modifier = Modifier
            .fillMaxSize()
            .let {
                if (isTop) it.statusBarsPadding().padding(top = 8.dp, start = 12.dp, end = 12.dp)
                else it.navigationBarsPadding().padding(bottom = bottomNavInset + 12.dp, start = 12.dp, end = 12.dp)
            },
        contentAlignment = if (isTop) Alignment.TopCenter else Alignment.BottomCenter,
    ) {
        AnimatedContent(
            targetState = toast,
            transitionSpec = {
                val enter = slideInVertically(spring(dampingRatio = 0.72f, stiffness = 420f)) { h ->
                    if (isTop) -h else h
                } + fadeIn(tween(180)) + scaleIn(initialScale = 0.92f)
                val exit = slideOutVertically(tween(180)) { h ->
                    if (isTop) -h else h
                } + fadeOut(tween(140))
                enter togetherWith exit
            },
            label = "toast_engine_overlay",
        ) { active ->
            if (active != null && cfg.style != ToastStyle.NATIVE) {
                val swipeMod = Modifier.pointerInput(active.id, isTop) {
                    detectVerticalDragGestures { _, drag ->
                        if ((isTop && drag < -14f) || (!isTop && drag > 14f)) {
                            ToastEngine.dismiss()
                        }
                    }
                }
                when (cfg.style) {
                    ToastStyle.DYNAMIC_ISLAND -> DynamicIslandToastCard(active, swipeMod, onNavigateRoute)
                    ToastStyle.LIQUID_BAR -> LiquidBarToastCard(active, swipeMod, onNavigateRoute)
                    ToastStyle.CLASSIC_NOTIF -> ClassicNotifToastCard(active, swipeMod, onNavigateRoute)
                    ToastStyle.NATIVE -> Unit
                }
            }
        }
    }
}

@Composable
private fun DynamicIslandToastCard(
    toast: NexoraToast,
    swipeModifier: Modifier,
    onNavigateRoute: (String) -> Unit,
) {
    val t = Nx.tokens
    val accent = toastAccent(toast.kind, t.accent)
    val bg = if (t.isDark) Color(0xF2120E20) else Color(0xF519142B)

    Column(
        modifier = swipeModifier
            .widthIn(min = 240.dp, max = 500.dp)
            .shadow(14.dp, RoundedCornerShape(28.dp), ambientColor = accent.copy(alpha = 0.35f), spotColor = accent.copy(alpha = 0.35f))
            .clip(RoundedCornerShape(28.dp))
            .background(bg)
            .border(1.2.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(28.dp))
            .testTag("toast_dynamic_island")
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(toastIcon(toast.kind), contentDescription = toast.title, tint = accent, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f, fill = true), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    toast.title,
                    color = Color(0xFFF8F6FF),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (toast.message.isNotBlank()) {
                    Text(
                        toast.message,
                        color = Color(0xFFCBC4E2),
                        fontSize = 11.5.sp,
                        lineHeight = 14.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { ToastEngine.dismiss() }
                    .semantics { contentDescription = "Tutup notifikasi" }
                    .testTag("toast_dismiss_btn"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Tutup", tint = Color(0xFFABA3C4), modifier = Modifier.size(16.dp))
            }
        }
        toast.progress?.let { p ->
            LinearProgressIndicator(
                progress = { p.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.5.dp).clip(CircleShape),
                color = accent,
                trackColor = accent.copy(alpha = 0.2f),
            )
        }
        if (toast.actions.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                toast.actions.forEach { act ->
                    Box(
                        Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.22f))
                            .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
                            .clickable {
                                act.onClick()
                                act.routeTarget?.let { onNavigateRoute(it) }
                                ToastEngine.dismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag(act.tag.ifBlank { "toast_action_${act.label.lowercase(Locale.ROOT)}" }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(act.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiquidBarToastCard(
    toast: NexoraToast,
    swipeModifier: Modifier,
    onNavigateRoute: (String) -> Unit,
) {
    val t = Nx.tokens
    val accent = toastAccent(toast.kind, t.accent)
    val inf = rememberInfiniteTransition(label = "liquid_wave")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "wave_phase",
    )

    Box(
        modifier = swipeModifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .shadow(12.dp, RoundedCornerShape(22.dp), ambientColor = accent.copy(alpha = 0.4f), spotColor = accent.copy(alpha = 0.4f))
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        t.palette.surface.copy(alpha = 0.94f),
                        t.palette.surface.copy(alpha = 0.88f),
                    ),
                ),
            )
            .border(
                width = 1.6.dp,
                brush = Brush.horizontalGradient(
                    listOf(accent.copy(alpha = 0.85f), t.accent.copy(alpha = 0.45f), accent.copy(alpha = 0.9f)),
                ),
                shape = RoundedCornerShape(22.dp),
            )
            .testTag("toast_liquid_bar"),
    ) {
        // Lightweight 60fps fluid wave canvas behind content (stops automatically when dismissed)
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val baseY = h * 0.72f
            val amp = 8f
            val path = Path().apply {
                moveTo(0f, h)
                lineTo(0f, baseY)
                val step = 18f
                var x = 0f
                while (x <= w + step) {
                    val y = baseY + sin((x / w * 2.5f * PI + phase).toDouble()).toFloat() * amp
                    lineTo(x, y)
                    x += step
                }
                lineTo(w, h)
                close()
            }
            drawPath(path, color = accent.copy(alpha = 0.14f), style = Fill)
            drawCircle(
                color = accent.copy(alpha = 0.12f),
                radius = h * 0.9f,
                center = Offset(w * 0.12f + sin(phase.toDouble()).toFloat() * 14f, h * 0.35f),
            )
        }

        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(toastIcon(toast.kind), toast.title, tint = accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(toast.title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (toast.message.isNotBlank()) {
                        Text(toast.message, color = t.palette.muted, fontSize = 12.sp, lineHeight = 15.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { ToastEngine.dismiss() }
                        .testTag("toast_dismiss_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "Tutup", tint = t.palette.muted, modifier = Modifier.size(18.dp))
                }
            }
            toast.progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = accent,
                    trackColor = accent.copy(alpha = 0.18f),
                )
            }
            if (toast.actions.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    toast.actions.forEach { act ->
                        Box(
                            Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .clickable {
                                    act.onClick()
                                    act.routeTarget?.let { onNavigateRoute(it) }
                                    ToastEngine.dismiss()
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag(act.tag.ifBlank { "toast_action_${act.label.lowercase(Locale.ROOT)}" }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(act.label, color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassicNotifToastCard(
    toast: NexoraToast,
    swipeModifier: Modifier,
    onNavigateRoute: (String) -> Unit,
) {
    val t = Nx.tokens
    val accent = toastAccent(toast.kind, t.accent)
    val timeLabel = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(toast.timestampMs))

    GlassSurface(
        modifier = swipeModifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .testTag("toast_classic_notif"),
        shape = RoundedCornerShape(18.dp),
        strong = true,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(toastIcon(toast.kind), toast.title, tint = accent, modifier = Modifier.size(21.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            toast.title,
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(timeLabel, color = t.palette.muted, fontSize = 10.5.sp)
                    }
                    if (toast.message.isNotBlank()) {
                        Text(
                            toast.message,
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            toast.progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = accent,
                    trackColor = accent.copy(alpha = 0.18f),
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                toast.actions.forEach { act ->
                    Box(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.14f))
                            .clickable {
                                act.onClick()
                                act.routeTarget?.let { onNavigateRoute(it) }
                                ToastEngine.dismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag(act.tag.ifBlank { "toast_action_${act.label.lowercase(Locale.ROOT)}" }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(act.label, color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable { ToastEngine.dismiss() }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("toast_dismiss_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Tutup", color = t.palette.muted, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
            }
        }
    }
}
