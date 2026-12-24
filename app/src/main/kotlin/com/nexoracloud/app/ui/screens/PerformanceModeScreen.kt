package com.nexoracloud.app.ui.screens

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.DevicePerformanceDetector
import com.nexoracloud.app.data.PerformanceConfig
import com.nexoracloud.app.data.PerformancePreset
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.ThumbCache
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx

private fun presetIcon(preset: PerformancePreset): ImageVector = when (preset) {
    PerformancePreset.LITE -> Icons.Rounded.Bolt
    PerformancePreset.STANDARD -> Icons.Rounded.Balance
    PerformancePreset.EXTRA -> Icons.Rounded.AutoAwesome
    PerformancePreset.PREMIUM -> Icons.Rounded.WorkspacePremium
    PerformancePreset.CUSTOM -> Icons.Rounded.Tune
}

private fun presetColor(preset: PerformancePreset, fallback: Color): Color = when (preset) {
    PerformancePreset.LITE -> Color(0xFF10B981)
    PerformancePreset.STANDARD -> Color(0xFF3B82F6)
    PerformancePreset.EXTRA -> Color(0xFF8B5CF6)
    PerformancePreset.PREMIUM -> Color(0xFFF59E0B)
    PerformancePreset.CUSTOM -> fallback
}

@Composable
fun PerformanceModeScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val tier = remember(ctx) { DevicePerformanceDetector.detect(ctx) }
    val activePreset = settings.performancePreset
    val cfg = settings.performanceConfig
    val activeColor = presetColor(activePreset, t.accent)
    val blurSupported = Build.VERSION.SDK_INT >= 31
    val heavyOnLowRam = tier.recommended == PerformancePreset.LITE &&
        (cfg.animatedMeshBg || cfg.backgroundBlur || cfg.staggerAnimations)

    fun updateCfg(clearThumbs: Boolean = false, syncIndexer: Boolean = false, transform: PerformanceConfig.() -> PerformanceConfig) {
        val next = cfg.transform()
        settings.updatePerformanceConfig(next)
        if (clearThumbs) ThumbCache.clear()
        if (syncIndexer) SmartGalleryIndexer.schedule(ctx, settings)
    }

    val scrollState = rememberScrollState()
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth()) {
            PinnedScreenHeader("Mode Performa", onBack, scrolled = scrollState.value > 6)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .clipToBounds()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 14.dp)
                .padding(top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Kartu Ringkasan Perangkat & Status Aktif
            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, activeColor.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                    .testTag("perf_summary_card"),
                shape = RoundedCornerShape(24.dp),
                strong = true,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(activeColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = presetIcon(activePreset),
                                contentDescription = "Mode aktif ${activePreset.label}",
                                tint = activeColor,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Mode Aktif: ${activePreset.label}",
                                    color = t.palette.text,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.sp,
                                )
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(activeColor.copy(alpha = 0.16f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = if (activePreset == tier.recommended) "Optimal" else activePreset.label,
                                        color = activeColor,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp,
                                    )
                                }
                            }
                            Text(
                                text = activePreset.tagline,
                                color = t.palette.muted,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }

                    // Info spesifikasi HP
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(t.palette.variant.copy(alpha = 0.6f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Memory, "Info perangkat", tint = t.accent, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "RAM ${tier.totalRamGbLabel} • ${tier.cpuCores} Core • Android API ${tier.sdkInt}",
                                color = t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                            Text(
                                text = "Rekomendasi otomatis: ${tier.recommended.label} — ${tier.reason}",
                                color = t.palette.muted,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                            )
                        }
                    }

                    if (heavyOnLowRam) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.WarningAmber, "Peringatan performa", tint = Color(0xFFD97706), modifier = Modifier.size(18.dp))
                            Text(
                                text = "Beberapa efek berat aktif di perangkat RAM kecil. Jika terasa patah-patah, pilih preset Lite atau Standar.",
                                color = t.palette.text,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                            )
                        }
                    }

                    PrimaryButton(
                        text = "Terapkan Rekomendasi Otomatis (${tier.recommended.label})",
                        onClick = {
                            val chosen = settings.applyAutoRecommendedPerformance()
                            ThumbCache.clear()
                            SmartGalleryIndexer.schedule(ctx, settings)
                            Toast.makeText(ctx, "Mode Performa diatur ke ${chosen.label}", Toast.LENGTH_SHORT).show()
                        },
                        tonal = activePreset == tier.recommended,
                        icon = Icons.Rounded.AutoFixHigh,
                        modifier = Modifier.fillMaxWidth().testTag("perf_auto_recommend_btn"),
                    )
                }
            }

            // Pemilih 4 Preset (Grid 2x2)
            PerfSectionTitle("Preset Mode", "Pilih profil cepat sesuai kemampuan perangkat. Tidak ada fitur yang dihapus.")
            PerformancePreset.selectablePresets.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { preset ->
                        PresetTile(
                            preset = preset,
                            selected = activePreset == preset,
                            recommended = tier.recommended == preset,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                settings.applyPerformancePreset(preset)
                                ThumbCache.clear()
                                SmartGalleryIndexer.schedule(ctx, settings)
                                Toast.makeText(ctx, "Preset ${preset.label} diterapkan", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
            }

            // Switch Manual (Kustom)
            PerfSectionTitle(
                "Switch Manual (Kustom)",
                "Ubah efek tertentu secara terpisah. Mengubah sakelar akan memindahkan status ke Kustom.",
            )

            PerfGroupCard(icon = Icons.Rounded.Visibility, title = "Visual") {
                PerfSwitchRow(
                    title = "Latar cair beranimasi",
                    subtitle = "Gerakan gumpalan gradien di latar belakang. Matikan untuk hemat GPU & baterai.",
                    checked = cfg.animatedMeshBg,
                    tag = "perf_switch_mesh_bg",
                ) { updateCfg { copy(animatedMeshBg = it) } }

                PerfSwitchRow(
                    title = "Kilau, tepi gradien & bayangan kaca",
                    subtitle = "Efek kaca cair pada kartu & bilah. Matikan untuk tampilan datar super ringan.",
                    checked = cfg.glassEffects,
                    tag = "perf_switch_glass_fx",
                ) { updateCfg { copy(glassEffects = it) } }

                PerfSwitchRow(
                    title = "Efek blur latar belakang",
                    subtitle = if (blurSupported) "Blur lembut di belakang Cosmic Orbit & overlay (cukup berat di GPU)."
                    else "Perlu Android 12 (API 31+) — perangkat ini otomatis memakai peredupan ringan.",
                    checked = cfg.backgroundBlur && blurSupported,
                    enabled = blurSupported,
                    tag = "perf_switch_blur",
                ) { updateCfg { copy(backgroundBlur = it) } }
            }

            PerfGroupCard(icon = Icons.Rounded.Animation, title = "Animasi") {
                PerfSwitchRow(
                    title = "Transisi layar & dialog halus",
                    subtitle = "Animasi geser/fade saat pindah tab, pengaturan, dan membuka foto.",
                    checked = cfg.screenTransitions,
                    tag = "perf_switch_transitions",
                ) { updateCfg { copy(screenTransitions = it) } }

                PerfSwitchRow(
                    title = "Animasi muncul berurutan (stagger)",
                    subtitle = "Item galeri & daftar muncul satu per satu. Matikan agar scroll langsung instan.",
                    checked = cfg.staggerAnimations,
                    tag = "perf_switch_stagger",
                ) { updateCfg { copy(staggerAnimations = it) } }

                PerfSwitchRow(
                    title = "Efek tekan membal & spring navigasi",
                    subtitle = "Animasi pegas saat menekan kartu & menggeser indikator navigasi bawah.",
                    checked = cfg.springInteractions,
                    tag = "perf_switch_springs",
                ) { updateCfg { copy(springInteractions = it) } }

                PerfSwitchRow(
                    title = "Animasi warna saat ganti tema",
                    subtitle = "Transisi warna halus ketika beralih mode terang/gelap atau paket tema.",
                    checked = cfg.themeColorAnimation,
                    tag = "perf_switch_theme_color",
                ) { updateCfg { copy(themeColorAnimation = it) } }

                PerfSwitchRow(
                    title = "Fade-in & skala thumbnail",
                    subtitle = "Munculkan gambar mini galeri dengan efek fade halus saat selesai dimuat.",
                    checked = cfg.thumbFadeAnimation,
                    tag = "perf_switch_thumb_fade",
                ) { updateCfg { copy(thumbFadeAnimation = it) } }
            }

            PerfGroupCard(icon = Icons.Rounded.PermMedia, title = "Media") {
                PerfSwitchRow(
                    title = "Resolusi thumbnail grid tinggi",
                    subtitle = "Gunakan piksel thumbnail lebih tajam di grid (memakai lebih banyak RAM & cache).",
                    checked = cfg.highResGridThumbs,
                    tag = "perf_switch_high_res_thumbs",
                ) { updateCfg(clearThumbs = true) { copy(highResGridThumbs = it) } }

                PerfSwitchRow(
                    title = "Filter skala gambar tinggi",
                    subtitle = "Gunakan FilterQuality.High untuk hasil tajam; matikan agar render lebih cepat.",
                    checked = cfg.highFilterQuality,
                    tag = "perf_switch_high_filter",
                ) { updateCfg { copy(highFilterQuality = it) } }

                PerfSwitchRow(
                    title = "Inspeksi Magic Bytes saat scroll",
                    subtitle = "Periksa otomatis keaslian ekstensi file saat menggulir galeri lokal.",
                    checked = cfg.autoMagicBytesOnScroll,
                    tag = "perf_switch_magic_bytes",
                ) { updateCfg { copy(autoMagicBytesOnScroll = it) } }
            }

            PerfGroupCard(icon = Icons.Rounded.SettingsSuggest, title = "Proses Latar & Fitur Berat") {
                PerfSwitchRow(
                    title = "Indeks pintar galeri otomatis (AI)",
                    subtitle = "Deteksi objek & wajah offline di latar belakang via ML Kit.",
                    checked = cfg.autoSmartIndexing,
                    tag = "perf_switch_smart_index",
                ) { updateCfg(syncIndexer = true) { copy(autoSmartIndexing = it) } }

                PerfSwitchRow(
                    title = "Efek penuh Cosmic Storage Orbit",
                    subtitle = "Aktifkan partikel bintang, bloom & cincin rotasi penuh saat menahan tombol Foto.",
                    checked = cfg.cosmicOrbitFullFx,
                    tag = "perf_switch_orbit_fx",
                ) { updateCfg { copy(cosmicOrbitFullFx = it) } }

                PerfSwitchRow(
                    title = "Sensor akselerometer Flip-to-Lock",
                    subtitle = "Hanya mendengarkan sensor saat Kunci Aplikasi & Flip-to-Lock aktif.",
                    checked = cfg.flipToLockSensor,
                    tag = "perf_switch_flip_sensor",
                ) { updateCfg { copy(flipToLockSensor = it) } }
            }

            // Catatan optimasi permanen
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Row(
                    Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Speed, null, tint = t.accent, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Optimasi internal (cache pengaturan, memoization tanggal/jam, lazy loading grid, dan hemat alokasi grafis) selalu aktif di semua preset—termasuk Premium.",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun PerfSectionTitle(title: String, hint: String) {
    Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp)) {
        Text(title, color = Nx.tokens.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(hint, color = Nx.tokens.palette.muted, fontSize = 11.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun PresetTile(
    preset: PerformancePreset,
    selected: Boolean,
    recommended: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    val color = presetColor(preset, t.accent)
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .heightIn(min = 104.dp)
            .clip(shape)
            .background(
                if (selected) color.copy(alpha = 0.14f)
                else t.palette.surface.copy(alpha = if (t.perf.glassEffects) 0.72f else 0.96f),
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) color else t.palette.muted.copy(alpha = 0.22f),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(14.dp)
            .testTag("perf_preset_${preset.id}")
            .semantics { contentDescription = "Preset performa ${preset.label}${if (selected) ", aktif" else ""}" },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(color.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(presetIcon(preset), null, tint = color, modifier = Modifier.size(20.dp))
                }
                if (selected) {
                    Icon(Icons.Rounded.CheckCircle, "Dipilih", tint = color, modifier = Modifier.size(20.dp))
                } else if (recommended) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(t.accent.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text("Rekomendasi", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 9.5.sp)
                    }
                }
            }
            Text(
                text = preset.label,
                color = t.palette.text,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
            )
            Text(
                text = preset.tagline,
                color = t.palette.muted,
                fontSize = 11.sp,
                lineHeight = 14.5.sp,
            )
        }
    }
}

@Composable
private fun PerfGroupCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit,
) {
    val t = Nx.tokens
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, null, tint = t.accent, modifier = Modifier.size(20.dp))
                Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
            }
            content()
        }
    }
}

@Composable
private fun PerfSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                color = if (enabled) t.palette.text else t.palette.muted,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp,
            )
            Text(
                text = subtitle,
                color = t.palette.muted,
                fontSize = 11.sp,
                lineHeight = 14.5.sp,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
        )
    }
}
