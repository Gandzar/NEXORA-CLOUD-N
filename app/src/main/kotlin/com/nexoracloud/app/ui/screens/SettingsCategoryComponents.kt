package com.nexoracloud.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.SettingsCategory
import com.nexoracloud.app.ui.theme.Nx

internal data class SettingsNavItem(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val tag: String = "",
    val onClick: () -> Unit,
)

/** Jumlah kontrol/menu nyata di dalam setiap kategori utama Setelan untuk lencana (n). */
internal fun settingsCategoryItemCount(category: SettingsCategory): Int = when (category) {
    SettingsCategory.MODE -> 10         // Preset Mode + 3 sub-menu + Wake Lock & Layar
    SettingsCategory.TAMPILAN -> 6      // 4 sakelar + 2 sub-menu
    SettingsCategory.GALERI -> 11       // 9 sakelar + 2 aksi
    SettingsCategory.OTOMATISASI -> 24  // 8 sakelar + 15 sub-menu/aksi (termasuk Folder HP & Channel Pribadi) + kartu Sesi Cloud
    SettingsCategory.BUKA_DENGAN -> 11  // 10 sakelar + 1 aksi reset
    SettingsCategory.KEAMANAN -> 7      // 4 sakelar + 2 sub-menu + kartu Data & Konfigurasi
    SettingsCategory.DEVELOPER -> 9     // 5 sakelar + 4 sub-menu (termasuk Pusat AI & Wake Lock)
}

/** Pencarian kata kunci menyeluruh mencakup seluruh menu pindahan dari daftar bawah. */
internal fun categoryMatchesQuery(category: SettingsCategory, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    fun has(text: String) = text.lowercase().contains(q)
    return has("${category.title} ${category.subtitle}") || when (category) {
        SettingsCategory.MODE -> has(
            "mode aplikasi ori santai lengkap privasi kustom performa lite standar ekstra premium umum folder unggahan tujuan default perilaku sakelar fitur turbo download wake lock wakelock layar menyala keep screen on timeout cpu cas baterai",
        )
        SettingsCategory.TAMPILAN -> has(
            "tema liquid glass nuansa ikon nama aplikasi cosmic orbit label jam tab foto area kosong grid daftar tata letak kolom mode jernih",
        )
        SettingsCategory.GALERI -> has(
            "kelompok hari bulan tahun urut filter saring mode tampilan ori daftar grid semi ringkas mosaik cubit pinch penggulir cepat posisi gulir mode pilih geser drag pratinjau urungkan undo getar haptik aksi album",
        )
        SettingsCategory.OTOMATISASI -> has(
            "ai gemini ml kit perintah asisten hibrida wajah orang ktp sim paspor identitas dokumen nama file folder unggah otomatis wifi cas baterai folder hp perangkat device tag channel pribadi catatan rapikan apk foto dokumen downloads beresin bagikan cepat widget quick settings tile notifikasi login backup auto-backup enkripsi kuota telegram channel google drive oauth github webdav ftp s3 dropbox transfer antrean lanjutan bandwidth pembatas kecepatan cooling suhu keep-alive wifilock auto-retry scheduler jadwal checksum sha-256 riwayat unified scan sinkronisasi aman dihapus duplikat sampah pulihkan storage analitik memori cache tdlib sesi cloud",
        )
        SettingsCategory.BUKA_DENGAN -> has(
            "buka dengan gambar foto video musik audio arsip terpecah zip rar teks kode json xml pdf info magic bytes aplikasi lain eksternal videoview mediaplayer exoplayer pemutar selalu pakai ini",
        )
        SettingsCategory.KEAMANAN -> has(
            "kunci aplikasi biometrik sidik jari wajah flip to lock konfirmasi hapus permanen privasi brankas aman master pin sandi portabel xor zip ram only sesi cloud izin scope api oauth github simpan konfigurasi pulihkan json buang data reset lokal",
        )
        SettingsCategory.DEVELOPER -> has(
            "ai gemini firebase app check wake lock wakelock ram jvm hud debug melayang diagnostik center tokeninfo http tdlib sha-1 monitor retry oauth baterai anti-kill animasi kaca smart gallery ai ml kit riwayat aktivitas tentang aplikasi developer versi build gandzar",
        )
    }
}

@Composable
internal fun CategoryCountBadge(count: Int, highlighted: Boolean = false) {
    val t = Nx.tokens
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (highlighted) t.accent else t.accent.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "($count)",
            color = if (highlighted) Color.White else t.accent,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

/** Sakelar segmen Daftar / Grid 2 kolom di bagian atas layar Setelan. */
@Composable
internal fun SettingsLayoutToggle(
    gridMode: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(t.palette.surface.copy(alpha = if (t.perf.glassEffects) 0.72f else 0.96f))
            .border(1.dp, t.accent.copy(alpha = 0.22f), CircleShape)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        LayoutToggleSegment(
            label = "Daftar",
            icon = Icons.AutoMirrored.Rounded.ViewList,
            selected = !gridMode,
            tag = "settings_layout_list_btn",
            onClick = { onChange(false) },
        )
        LayoutToggleSegment(
            label = "Grid",
            icon = Icons.Rounded.GridView,
            selected = gridMode,
            tag = "settings_layout_grid_btn",
            onClick = { onChange(true) },
        )
    }
}

@Composable
private fun LayoutToggleSegment(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (selected) t.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) Color.White else t.palette.muted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            label,
            color = if (selected) Color.White else t.palette.text,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            maxLines = 1,
        )
    }
}

/** Kartu kategori kompak untuk tata letak Grid 2 kolom. */
@Composable
internal fun SettingsCategoryGridTile(
    category: SettingsCategory,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    val shape = RoundedCornerShape(22.dp)
    val count = settingsCategoryItemCount(category)
    Box(
        modifier
            .heightIn(min = 112.dp)
            .clip(shape)
            .background(
                if (expanded) t.accent.copy(alpha = 0.14f)
                else t.palette.surface.copy(alpha = if (t.perf.glassEffects) 0.72f else 0.96f),
            )
            .border(
                width = if (expanded) 2.dp else 1.dp,
                color = if (expanded) t.accent else t.palette.muted.copy(alpha = 0.2f),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(14.dp)
            .testTag("settings_cat_${category.id}"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (expanded) t.accent else t.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        categoryIcon(category),
                        contentDescription = null,
                        tint = if (expanded) Color.White else t.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                CategoryCountBadge(count = count, highlighted = expanded)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    category.title,
                    color = if (expanded) t.accent else t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    category.subtitle,
                    color = t.palette.muted,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Tampilkan daftar navigasi sub-menu sebagai baris penuh (Daftar) atau ubin 2 kolom seimbang (Grid). */
@Composable
internal fun CategoryNavItemsLayout(
    items: List<SettingsNavItem>,
    gridMode: Boolean,
) {
    if (items.isEmpty()) return
    if (!gridMode) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items.forEach { item ->
                CategoryNavRow(
                    icon = item.icon,
                    title = item.title,
                    subtitle = item.subtitle,
                    tag = item.tag,
                    onClick = item.onClick,
                )
            }
        }
        return
    }
    val t = Nx.tokens
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { item ->
                    val shape = RoundedCornerShape(16.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 82.dp)
                            .clip(shape)
                            .background(t.palette.surface.copy(alpha = if (t.perf.glassEffects) 0.62f else 0.94f))
                            .border(1.dp, t.palette.muted.copy(alpha = 0.16f), shape)
                            .clickable(onClick = item.onClick)
                            .padding(11.dp)
                            .let { if (item.tag.isNotBlank()) it.testTag(item.tag) else it },
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(t.accent.copy(alpha = 0.13f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(item.icon, null, tint = t.accent, modifier = Modifier.size(17.dp))
                            }
                            Text(
                                item.title,
                                color = t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                lineHeight = 15.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                item.subtitle,
                                color = t.palette.muted,
                                fontSize = 10.5.sp,
                                lineHeight = 13.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
