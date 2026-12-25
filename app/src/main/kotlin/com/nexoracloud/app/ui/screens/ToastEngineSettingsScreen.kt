package com.nexoracloud.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ToastAction
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import com.nexoracloud.app.util.ToastPosition
import com.nexoracloud.app.util.ToastStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToastEngineSettingsScreen(
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val cfg by ToastEngine.config.collectAsState()
    val listState = rememberLazyListState()

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PinnedScreenHeader(
            title = "Notifikasi & Toast Engine",
            onBack = onBack,
            scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6,
            actions = {
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.14f))
                        .clickable {
                            ToastEngine.resetConfig(ctx)
                            ToastEngine.show(
                                title = "Pengaturan Direset",
                                message = "Kembali ke Dynamic Island • Atas • 3.5 detik • Haptic 10ms",
                                kind = ToastKind.INFO,
                                ctx = ctx,
                            )
                        }
                        .padding(horizontal = 14.dp)
                        .testTag("toast_settings_reset_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.RestartAlt, "Reset pengaturan toast", tint = t.accent, modifier = Modifier.size(18.dp))
                        Text("Reset", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            },
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).clipToBounds(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "4 Gaya Visual, Posisi Layar, Durasi, Haptic 10ms & Native Fallback",
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            // Gaya Visual (4 Pilihan)
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Gaya Visual Overlay", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        ToastStyle.entries.forEach { st ->
                            val selected = cfg.style == st
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (selected) t.accent.copy(alpha = 0.14f) else t.palette.variant.copy(alpha = 0.5f))
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) t.accent else Color.Transparent,
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .clickable {
                                        ToastEngine.updateConfig(ctx) { copy(style = st) }
                                        ToastEngine.show(
                                            title = "Gaya: ${st.label}",
                                            message = st.subtitle,
                                            kind = ToastKind.SUCCESS,
                                            ctx = ctx,
                                        )
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("toast_style_${st.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsActive,
                                    contentDescription = st.label,
                                    tint = if (selected) t.accent else t.palette.muted,
                                    modifier = Modifier.size(22.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(st.label, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                    Text(st.subtitle, color = t.palette.muted, fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }
            }

            // Posisi Layar & Durasi
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Posisi Layar (Non-Native)", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ToastPosition.entries.forEach { pos ->
                                val selected = cfg.position == pos
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) t.accent else t.palette.variant.copy(alpha = 0.7f))
                                        .clickable {
                                            ToastEngine.updateConfig(ctx) { copy(position = pos) }
                                            ToastEngine.show(
                                                title = "Posisi: ${pos.label}",
                                                message = "Pratinjau overlay langsung",
                                                kind = ToastKind.INFO,
                                                ctx = ctx,
                                            )
                                        }
                                        .padding(horizontal = 12.dp)
                                        .testTag("toast_pos_${pos.id}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        pos.label,
                                        color = if (selected) Color.White else t.palette.text,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }

                        val secs = String.format(Locale.US, "%.1f", cfg.durationMs / 1000f)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Durasi Tampil", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                Text("$secs detik", color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                            }
                            Slider(
                                value = cfg.durationMs.toFloat(),
                                onValueChange = { ToastEngine.updateConfig(ctx) { copy(durationMs = it.toLong()) } },
                                valueRange = 1500f..8000f,
                                steps = 12,
                                modifier = Modifier.fillMaxWidth().testTag("toast_duration_slider"),
                            )
                        }
                    }
                }
            }

            // Haptic 10ms & Native Fallback
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Vibration, null, tint = t.accent, modifier = Modifier.size(22.dp).padding(end = 2.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text("Haptic Feedback 10ms", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                Text("Getaran mikro 10ms saat notifikasi penting muncul", color = t.palette.muted, fontSize = 11.5.sp)
                            }
                            Switch(
                                checked = cfg.hapticEnabled,
                                onCheckedChange = { ToastEngine.updateConfig(ctx) { copy(hapticEnabled = it) } },
                                modifier = Modifier.testTag("toast_haptic_switch"),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.NotificationsActive, null, tint = t.accent, modifier = Modifier.size(22.dp).padding(end = 2.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text("Native Fallback Latar Belakang", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                Text("Otomatis alihkan ke status bar Android saat app di latar belakang atau layar mati", color = t.palette.muted, fontSize = 11.5.sp)
                            }
                            Switch(
                                checked = cfg.nativeFallback,
                                onCheckedChange = { ToastEngine.updateConfig(ctx) { copy(nativeFallback = it) } },
                                modifier = Modifier.testTag("toast_native_fallback_switch"),
                            )
                        }
                    }
                }
            }

            // Uji Pratinjau Langsung
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Uji Pratinjau Langsung", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PrimaryButton(
                                text = "Transfer Aktif",
                                icon = Icons.Rounded.SwapVert,
                                onClick = {
                                    ToastEngine.show(
                                        title = "Mengunggah Backup_2026.mp4",
                                        message = "64% • 24.5 MB / 38.2 MB • Telegram Cloud",
                                        kind = ToastKind.TRANSFER,
                                        progress = 0.64f,
                                        actions = listOf(
                                            ToastAction("Jeda", "preview_pause"),
                                            ToastAction("Lihat", "preview_view", routeTarget = "transfers"),
                                            ToastAction("Batal", "preview_cancel"),
                                        ),
                                        ctx = ctx,
                                    )
                                },
                                modifier = Modifier.testTag("toast_preview_transfer"),
                            )
                            PrimaryButton(
                                text = "Duplikat",
                                icon = Icons.Rounded.ContentCopy,
                                tonal = true,
                                onClick = {
                                    ToastEngine.show(
                                        title = "Duplikat Cloud & Lokal Terdeteksi",
                                        message = "3 berkas sudah terverifikasi ada di kedua lokasi",
                                        kind = ToastKind.DUPLICATE,
                                        actions = listOf(ToastAction("Lihat", "preview_dup", routeTarget = "sync_scan")),
                                        ctx = ctx,
                                    )
                                },
                                modifier = Modifier.testTag("toast_preview_duplicate"),
                            )
                            PrimaryButton(
                                text = "Status Nexora AI",
                                icon = Icons.Rounded.AutoAwesome,
                                tonal = true,
                                onClick = {
                                    ToastEngine.show(
                                        title = "Nexora AI Cloud",
                                        message = "Analisis metadata & thumbnail selesai (arsip kamuflase dilewati)",
                                        kind = ToastKind.AI,
                                        ctx = ctx,
                                    )
                                },
                                modifier = Modifier.testTag("toast_preview_ai"),
                            )
                        }
                    }
                }
            }
        }
    }
}
