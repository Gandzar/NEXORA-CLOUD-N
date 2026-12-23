package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.nexoracloud.app.data.AppFeatureFlags
import com.nexoracloud.app.data.AppMode
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GalleryPrefsStore
import com.nexoracloud.app.data.OpenWithStore
import com.nexoracloud.app.data.SettingsCategory
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.automation.AutoOrganizer
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SelectionActionOrderDialog
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ShortcutNavigationBus
import com.nexoracloud.app.util.authenticate
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

internal fun categoryIcon(cat: SettingsCategory): ImageVector = when (cat) {
    SettingsCategory.MODE -> Icons.Rounded.Tune
    SettingsCategory.TAMPILAN -> Icons.Rounded.Palette
    SettingsCategory.GALERI -> Icons.Rounded.PhotoLibrary
    SettingsCategory.OTOMATISASI -> Icons.Rounded.AutoMode
    SettingsCategory.BUKA_DENGAN -> Icons.Rounded.OpenInNew
    SettingsCategory.KEAMANAN -> Icons.Rounded.Shield
    SettingsCategory.DEVELOPER -> Icons.Rounded.BugReport
}

@Composable
internal fun CategorySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String = "",
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = if (enabled) t.palette.text else t.palette.muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(subtitle, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onChange,
            modifier = if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier,
        )
    }
}

@Composable
internal fun CategoryNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String = "",
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .let { if (tag.isNotBlank()) it.testTag(tag) else it },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = t.accent, modifier = Modifier.size(21.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(subtitle, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = t.palette.muted)
    }
}

@Composable
internal fun AppModePickerCard(
    settings: SettingsStore,
    onRequestSantaiSetup: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val active = settings.appMode
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Mode Aplikasi", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                Text(
                    "Terpisah dari Mode Performa & mode tampilan galeri.",
                    color = t.palette.muted,
                    fontSize = 11.5.sp,
                )
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(t.accent.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(active.label, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
            }
        }

        AppMode.selectableModes.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { mode ->
                    val selected = active == mode
                    val shape = RoundedCornerShape(18.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 78.dp)
                            .clip(shape)
                            .background(if (selected) t.accent.copy(alpha = 0.15f) else t.palette.surface.copy(alpha = if (t.perf.glassEffects) 0.65f else 0.94f))
                            .border(if (selected) 2.dp else 1.dp, if (selected) t.accent else t.palette.muted.copy(alpha = 0.22f), shape)
                            .clickable {
                                if (mode == AppMode.SANTAI) {
                                    onRequestSantaiSetup()
                                } else if (active == AppMode.PRIVASI && settings.bool("app_lock")) {
                                    val act = ctx as? FragmentActivity
                                    if (act != null) {
                                        authenticate(act, "Keluar dari Mode Privasi") { ok, err ->
                                            if (ok) {
                                                settings.applyAppMode(mode)
                                                Toast.makeText(ctx, "Mode ${mode.label} aktif", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(ctx, err ?: "Verifikasi dibatalkan", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else {
                                        settings.applyAppMode(mode)
                                    }
                                } else {
                                    settings.applyAppMode(mode)
                                    Toast.makeText(ctx, "Mode ${mode.label} diterapkan", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(12.dp)
                            .testTag("app_mode_${mode.id}"),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                mode.label,
                                color = if (selected) t.accent else t.palette.text,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.5.sp,
                            )
                            Text(
                                mode.tagline,
                                color = t.palette.muted,
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                                maxLines = 3,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SantaiSetupDialog(
    settings: SettingsStore,
    onDismiss: () -> Unit,
    onConfirmed: (provider: String, prefix: String) -> Unit,
) {
    val t = Nx.tokens
    val options = remember {
        listOf(
            SettingsStore.PROVIDER_TELEGRAM to "Telegram",
            SettingsStore.PROVIDER_GDRIVE to "Google Drive",
            SettingsStore.PROVIDER_GITHUB to "GitHub",
            SettingsStore.PROVIDER_WEBDAV to "WebDAV",
            SettingsStore.PROVIDER_FTP to "FTP/SFTP",
            SettingsStore.PROVIDER_S3 to "S3/R2",
            SettingsStore.PROVIDER_DROPBOX to "Dropbox",
        )
    }
    var target by remember { mutableStateOf(settings.str("ab_target", SettingsStore.PROVIDER_TELEGRAM)) }
    var prefix by remember { mutableStateOf(settings.str("upload_prefix", "Cadangan")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Siapkan Mode Santai", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Pilih cloud tujuan & awalan folder sekali di awal. Semua tetap bisa diubah kapan saja di kategori Otomatisasi.",
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )
                Text("Cloud tujuan:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { (id, label) ->
                        val picked = target == id
                        Box(
                            Modifier
                                .heightIn(min = 38.dp)
                                .clip(CircleShape)
                                .background(if (picked) t.accent else t.palette.surface)
                                .border(1.dp, if (picked) t.accent else t.palette.muted.copy(alpha = 0.28f), CircleShape)
                                .clickable { target = id }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, color = if (picked) Color.White else t.palette.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                GlassField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = "Awalan folder cadangan",
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirmed(target, prefix.trim().ifEmpty { "Cadangan" }) }) {
                Text("Aktifkan Santai", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
    )
}

@Composable
internal fun SettingsCategoryCard(
    category: SettingsCategory,
    expanded: Boolean,
    query: String,
    settings: SettingsStore,
    onToggleExpand: () -> Unit,
    onResetCategory: () -> Unit,
    onRoute: (String) -> Unit,
    onFlagsChange: (AppFeatureFlags.() -> AppFeatureFlags) -> Unit,
    onRequestSantaiSetup: () -> Unit,
    ramHud: Boolean,
    onRamHudChange: (Boolean) -> Unit,
    floatingDebug: Boolean,
    onFloatingDebugChange: (Boolean) -> Unit,
    bgAntiKill: Boolean,
    onBgAntiKillChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val f = settings.appFlags
    val q = query.trim().lowercase()
    val forceExpand = q.isNotEmpty()

    fun matches(text: String): Boolean = q.isEmpty() || text.lowercase().contains(q)
    val categoryMatches = matches("${category.title} ${category.subtitle}") || when (category) {
        SettingsCategory.MODE -> matches("mode aplikasi ori santai lengkap privasi kustom performa lite standar ekstra premium")
        SettingsCategory.TAMPILAN -> matches("tema liquid glass ikon nama cosmic orbit label jam tab foto area kosong")
        SettingsCategory.GALERI -> matches("kelompok hari bulan tahun urut filter mode tampilan daftar grid ringkas mosaik cubit penggulir cepat posisi gulir mode pilih geser pratinjau urungkan")
        SettingsCategory.OTOMATISASI -> matches("unggah otomatis wifi cas folder rapikan apk dokumen beresin bagikan cepat widget quick settings notifikasi login backup kuota")
        SettingsCategory.BUKA_DENGAN -> matches("buka dengan gambar video musik arsip teks pdf info magic bytes aplikasi lain videoview mediaplayer exoplayer pemutar")
        SettingsCategory.KEAMANAN -> matches("kunci aplikasi biometrik flip to lock konfirmasi hapus permanen brankas aman ram only sesi cloud scope api")
        SettingsCategory.DEVELOPER -> matches("ram jvm hud debug melayang diagnostik monitor retry oauth baterai animasi kaca smart gallery ai")
    }
    if (!categoryMatches) return

    val showBody = expanded || forceExpand

    GlassSurface(
        Modifier
            .fillMaxWidth()
            .testTag("settings_cat_${category.id}"),
        shape = RoundedCornerShape(22.dp),
        strong = showBody,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(t.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(categoryIcon(category), null, tint = t.accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(category.title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    Text(category.subtitle, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 14.5.sp)
                }
                Icon(
                    if (showBody) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (showBody) "Tutup ${category.title}" else "Buka ${category.title}",
                    tint = t.palette.muted,
                )
            }

            AnimatedVisibility(visible = showBody) {
                Column(Modifier.padding(top = 6.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = t.palette.muted.copy(alpha = 0.16f))
                    when (category) {
                        SettingsCategory.MODE -> {
                            AppModePickerCard(settings = settings, onRequestSantaiSetup = onRequestSantaiSetup)
                            HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))
                            CategoryNavRow(
                                icon = Icons.Rounded.Speed,
                                title = "Mode Performa (${settings.performancePreset.label})",
                                subtitle = "Lite, Standar, Ekstra, Premium & 14 sakelar efek visual",
                                tag = "cat_mode_perf_btn",
                                onClick = { onRoute("performance") },
                            )
                        }
                        SettingsCategory.TAMPILAN -> {
                            CategoryNavRow(Icons.Rounded.Palette, "Tampilan & Nuansa", "8 tema Glass UI, Mode Jernih foto, ikon & kolom grid", "cat_view_appearance") { onRoute("appearance") }
                            CategoryNavRow(Icons.Rounded.AutoAwesome, "Cosmic Storage Orbit", "Geometri, partikel, cincin, blur & FPS menu radial", "cat_view_orbit") { onRoute("orbit_settings") }
                            CategorySwitchRow("Tampilkan label jam di grid", "Tampilkan stempel waktu HH:mm:ss pada foto/video", f.showTimeLabels, "flag_time_labels") {
                                onFlagsChange { copy(showTimeLabels = it) }
                            }
                            CategorySwitchRow("Buka Orbit dari tahan tab Foto", "Cara lama di bar navigasi bawah; matikan jika ingin khusus area kosong", f.orbitTabLongPressEnabled, "flag_orbit_tab_lp") {
                                onFlagsChange { copy(orbitTabLongPressEnabled = it) }
                            }
                            CategorySwitchRow("Buka Orbit dari tekan lama area kosong", "Tekan lama ruang kosong layar galeri (aktif di Mode Lengkap)", f.orbitEmptySpaceLongPress, "flag_orbit_empty_lp") {
                                onFlagsChange { copy(orbitEmptySpaceLongPress = it) }
                            }
                        }
                        SettingsCategory.GALERI -> {
                            CategorySwitchRow("Tampilkan bilah kontrol galeri", "Tampilkan opsi kelompok, urutkan, filter & tampilan di galeri", f.galleryControlsVisible, "flag_gal_controls") {
                                onFlagsChange { copy(galleryControlsVisible = it) }
                            }
                            CategorySwitchRow("Kelompokkan (hari / bulan / tahun)", "Aktifkan pilihan pengelompokan tanggal header", f.galleryGroupByEnabled, "flag_gal_group") {
                                onFlagsChange { copy(galleryGroupByEnabled = it) }
                            }
                            CategorySwitchRow("Urutkan & balik arah", "Tanggal & jam, nama, ukuran, dan jenis berkas", f.gallerySortEnabled, "flag_gal_sort") {
                                onFlagsChange { copy(gallerySortEnabled = it) }
                            }
                            CategorySwitchRow("Saring galeri", "Filter jenis, sumber, rentang tanggal, dan ukuran", f.galleryFilterEnabled, "flag_gal_filter") {
                                onFlagsChange { copy(galleryFilterEnabled = it) }
                            }
                            CategorySwitchRow("Mode tampilan (ori/daftar/grid/mosaik)", "Termasuk semi daftar-grid, ringkas & ingat per album", f.galleryViewModesEnabled, "flag_gal_view_modes") {
                                onFlagsChange { copy(galleryViewModesEnabled = it) }
                            }
                            CategorySwitchRow("Cubit untuk ubah kolom & penggulir cepat", "Gestur pinch 2–5 kolom dan fast scroller", f.galleryPinchColumnsEnabled && f.galleryFastScrollerEnabled, "flag_gal_pinch_fast") {
                                onFlagsChange { copy(galleryPinchColumnsEnabled = it, galleryFastScrollerEnabled = it) }
                            }
                            CategorySwitchRow("Ingat posisi gulir", "Kembali ke posisi terakhir saat berpindah album/tab", f.galleryRememberScrollEnabled, "flag_gal_scroll") {
                                onFlagsChange { copy(galleryRememberScrollEnabled = it) }
                            }
                            CategorySwitchRow("Mode pilih lanjut (geser & aksi kustom)", "Drag select, pratinjau tanpa batal pilihan & Urungkan", f.selectDragEnabled && f.selectBulkActionsEnabled, "flag_sel_advanced") {
                                onFlagsChange { copy(selectDragEnabled = it, selectPreviewKeepSelection = it, selectBulkActionsEnabled = it, selectUndoEnabled = it) }
                            }
                            CategorySwitchRow("Getar halus saat memilih", "Umpan balik haptik ringan pada interaksi pilih", f.selectHapticFeedback, "flag_sel_haptic") {
                                onFlagsChange { copy(selectHapticFeedback = it) }
                            }
                            var showSelCfg by remember { mutableStateOf(false) }
                            CategoryNavRow(
                                icon = Icons.Rounded.Tune,
                                title = "Atur Tombol & Urutan Aksi Pilih",
                                subtitle = "Pilih & urutkan Bagikan, Unggah, Pindah, Salin, Kompres, dll.",
                                tag = "cat_gal_sel_actions",
                            ) { showSelCfg = true }
                            CategoryNavRow(
                                icon = Icons.Rounded.RestartAlt,
                                title = "Reset Tampilan Per-Album & Posisi Gulir",
                                subtitle = "Hapus semua pengaturan tampilan khusus album dan riwayat gulir",
                                tag = "cat_gal_reset_album_prefs",
                            ) {
                                GalleryPrefsStore.resetAll(ctx)
                                Toast.makeText(ctx, "Preferensi tampilan galeri & gulir direset", Toast.LENGTH_SHORT).show()
                            }
                            if (showSelCfg) {
                                SelectionActionOrderDialog(
                                    initialOrder = GalleryPrefsStore.loadSelectionActionsOrder(ctx),
                                    initialEnabled = GalleryPrefsStore.loadEnabledSelectionActions(ctx),
                                    onDismiss = { showSelCfg = false },
                                    onSave = { ord, en ->
                                        GalleryPrefsStore.saveSelectionActions(ctx, ord, en)
                                        showSelCfg = false
                                        Toast.makeText(ctx, "Urutan tombol aksi disimpan", Toast.LENGTH_SHORT).show()
                                    },
                                )
                            }
                        }
                        SettingsCategory.OTOMATISASI -> {
                            CategorySwitchRow("Unggah otomatis per folder", "Berjalan di latar belakang; mati akan menghentikan antrean otomatis", f.autoUploadEnabled, "flag_auto_upload") {
                                onFlagsChange { copy(autoUploadEnabled = it) }
                            }
                            CategorySwitchRow("Hanya saat WiFi", "Batasi unggah otomatis di jaringan tanpa kuota seluler", f.autoUploadWifiOnly, "flag_auto_wifi", enabled = f.autoUploadEnabled) {
                                onFlagsChange { copy(autoUploadWifiOnly = it) }
                            }
                            CategorySwitchRow("Hanya saat diisi daya", "Tunggu perangkat tersambung pengisi daya", f.autoUploadChargingOnly, "flag_auto_charging", enabled = f.autoUploadEnabled) {
                                onFlagsChange { copy(autoUploadChargingOnly = it) }
                            }
                            CategorySwitchRow("Rapikan otomatis (APK/foto/dokumen)", "Kelompokkan berkas ke folder masing-masing", f.autoOrganizeEnabled, "flag_auto_org") {
                                onFlagsChange { copy(autoOrganizeEnabled = it) }
                            }
                            CategorySwitchRow("Tombol Beresin (duplikat, aman dihapus, sampah)", "Tampilkan ringkasan dulu sebelum membersihkan", f.cleanupBeresinEnabled, "flag_beresin") {
                                onFlagsChange { copy(cleanupBeresinEnabled = it) }
                            }
                            CategorySwitchRow("Bagikan sekali ketuk ke cloud favorit", "Aksi cepat menuju cloud pilihan Anda", f.quickShareFavEnabled, "flag_quick_fav") {
                                onFlagsChange { copy(quickShareFavEnabled = it) }
                            }
                            CategorySwitchRow("Notifikasi masalah (login/backup/kuota)", "Peringatan jika token kedaluwarsa, gagal backup, atau kuota penuh", f.issueNotificationsEnabled, "flag_issue_notif") {
                                onFlagsChange { copy(issueNotificationsEnabled = it) }
                            }
                            CategorySwitchRow("Widget & Quick Settings Tile", "Aktifkan pintasan layar utama dan panel cepat sistem", f.widgetEnabled && f.quickSettingsTileEnabled, "flag_widget_qs") {
                                onFlagsChange { copy(widgetEnabled = it, quickSettingsTileEnabled = it) }
                            }
                            CategoryNavRow(Icons.Rounded.AutoMode, "Pengaturan Auto-Backup & Folder", "Atur target cloud, jadwal jam, & folder", "cat_auto_backup") { onRoute("backup") }
                            val catScope = rememberCoroutineScope()
                            CategoryNavRow(Icons.Rounded.AutoAwesome, "Rapikan Downloads Sekarang", "Pindahkan APK, foto & dokumen ke subfolder Nexora", "cat_auto_org_now") {
                                catScope.launch {
                                    val res = AutoOrganizer.organizeDownloads(ctx, dryRun = false)
                                    Toast.makeText(
                                        ctx,
                                        if (res.totalFound == 0) "Downloads sudah rapi"
                                        else "Dirapikan ${res.totalMoved}/${res.totalFound} (APK ${res.apkCount}, Foto ${res.photoCount}, Dok ${res.docCount})",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                            CategoryNavRow(Icons.Rounded.RestartAlt, "Buka Ringkasan Beresin", "Periksa duplikat, aman dihapus & cache sebelum dibersihkan", "cat_auto_beresin_now") {
                                ShortcutNavigationBus.emit(ShortcutNavigationBus.ACTION_BERESIN)
                            }
                        }
                        SettingsCategory.BUKA_DENGAN -> {
                            CategorySwitchRow("Aktifkan menu Buka dengan", "Pilih penampil internal/eksternal dengan 'Selalu pakai ini'", f.openWithMenuEnabled, "flag_ow_menu") {
                                onFlagsChange { copy(openWithMenuEnabled = it) }
                            }
                            CategorySwitchRow("Pemutar bawaan Android (VideoView/MediaPlayer)", "Gunakan mesin ringan bawaan Android; nonaktif memakai ExoPlayer", f.playerUseNativeAndroid, "flag_player_native") {
                                onFlagsChange { copy(playerUseNativeAndroid = it) }
                            }
                            CategorySwitchRow("Izinkan cadangan ExoPlayer saat gagal", "Tawarkan tombol coba ExoPlayer bila format tak didukung", f.playerFallbackExoAllowed, "flag_player_fallback") {
                                onFlagsChange { copy(playerFallbackExoAllowed = it) }
                            }
                            CategorySwitchRow("Tampilkan opsi Gambar & Video/Musik", "Pilihan penampil foto, video, dan audio", f.openWithShowImage && f.openWithShowVideoAudio, "flag_ow_media") {
                                onFlagsChange { copy(openWithShowImage = it, openWithShowVideoAudio = it) }
                            }
                            CategorySwitchRow("Tampilkan opsi Arsip, Teks & PDF", "Termasuk arsip terpecah, teks/kode & PDF", f.openWithShowArchive && f.openWithShowText && f.openWithShowPdf, "flag_ow_docs") {
                                onFlagsChange { copy(openWithShowArchive = it, openWithShowText = it, openWithShowPdf = it) }
                            }
                            CategorySwitchRow("Tampilkan Info + Magic Bytes & Aplikasi lain", "Inspeksi keaslian berkas atau lempar ke aplikasi eksternal", f.openWithShowInfoMagic && f.openWithShowExternal, "flag_ow_extra") {
                                onFlagsChange { copy(openWithShowInfoMagic = it, openWithShowExternal = it) }
                            }
                            CategoryNavRow(Icons.Rounded.RestartAlt, "Reset Pilihan 'Selalu pakai ini'", "Tampilkan kembali menu Buka dengan untuk semua jenis berkas", "cat_ow_reset_defaults") {
                                OpenWithStore.clearAll(ctx)
                                Toast.makeText(ctx, "Pilihan bawaan Buka dengan direset", Toast.LENGTH_SHORT).show()
                            }
                        }
                        SettingsCategory.KEAMANAN -> {
                            var appLock by remember { mutableStateOf(settings.bool("app_lock")) }
                            var confirmDelete by remember { mutableStateOf(settings.bool("confirm_delete", true)) }
                            CategorySwitchRow("Kunci Aplikasi (Biometrik)", "Mematikan kunci wajib verifikasi sidik jari/wajah/layar", appLock, "cat_sec_lock") { want ->
                                val act = ctx as? FragmentActivity
                                if (act == null) {
                                    Toast.makeText(ctx, "Verifikasi tidak tersedia di konteks ini", Toast.LENGTH_SHORT).show()
                                } else {
                                    authenticate(act, if (want) "Aktifkan Kunci Aplikasi" else "Verifikasi untuk mematikan Kunci") { ok, err ->
                                        if (ok) {
                                            appLock = want
                                            settings.put("app_lock", want)
                                            if (!want) onFlagsChange { copy(privacyEnforceFlipToLock = false) }
                                        } else {
                                            Toast.makeText(ctx, err ?: "Verifikasi dibatalkan", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                            CategorySwitchRow("Konfirmasi hapus permanen", "Bawaan aktif untuk mencegah terhapus tidak sengaja", confirmDelete, "cat_sec_confirm_del") {
                                confirmDelete = it
                                settings.put("confirm_delete", it)
                            }
                            CategorySwitchRow("Utamakan sesi RAM-only", "Sesi cloud hanya di memori aktif (aktif di Mode Privasi)", f.privacyEnforceRamOnly, "flag_priv_ram") {
                                onFlagsChange { copy(privacyEnforceRamOnly = it) }
                            }
                            CategorySwitchRow("Paksa Flip-to-Lock saat kunci aktif", "Balik ponsel menghadap bawah untuk mengunci seketika", f.privacyEnforceFlipToLock, "flag_priv_flip") {
                                onFlagsChange { copy(privacyEnforceFlipToLock = it) }
                            }
                            CategoryNavRow(Icons.Rounded.Shield, "Privasi, Brankas Aman & Format Portabel", "Master PIN, sandi per partisi & XOR/ZIP", "cat_sec_privacy") { onRoute("privacy") }
                            CategoryNavRow(Icons.Rounded.Shield, "Kustomisasi Izin & Scope API", "Pilih modular scope OAuth Google & GitHub", "cat_sec_scopes") { onRoute("api_scopes") }
                        }
                        SettingsCategory.DEVELOPER -> {
                            var ramMonitor by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.DEBUG_RAM_MONITOR_ENABLED)) }
                            var smartAi by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING)) }
                            CategorySwitchRow("Mini HUD RAM / JVM Melayang", "Di mode Ori digeser ke bawah kolom cari agar tidak menutupi", ramHud, "settings_switch_ram_hud") {
                                onRamHudChange(it)
                                settings.setFeatureEnabled(FeatureSwitches.DEBUG_RAM_HUD, it)
                            }
                            CategorySwitchRow("Tombol Debug Melayang", "Akses cepat Debug Center yang bisa digeser", floatingDebug, "settings_switch_floating_debug") {
                                onFloatingDebugChange(it)
                                settings.setFeatureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON, it)
                            }
                            CategorySwitchRow("Pantau RAM Real-Time di Debug", "Matikan untuk menghentikan loop pemantauan memori", ramMonitor, "cat_dev_ram_mon") {
                                ramMonitor = it
                                settings.setFeatureEnabled(FeatureSwitches.DEBUG_RAM_MONITOR_ENABLED, it)
                            }
                            CategorySwitchRow("Transfer Latar Belakang Anti-Kill", "Foreground Service + WakeLock + WorkManager", bgAntiKill, "settings_switch_bg_antikill") {
                                onBgAntiKillChange(it)
                                settings.setFeatureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL, it)
                            }
                            CategorySwitchRow("Indeks Pintar AI Lokal (ML Kit)", "Matikan untuk menghentikan pekerja indeks di latar", smartAi, "cat_dev_smart_ai") {
                                smartAi = it
                                settings.setFeatureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING, it)
                                SmartGalleryIndexer.schedule(ctx, settings, immediate = it)
                            }
                            CategoryNavRow(Icons.Rounded.BugReport, "Debug & Diagnostik Center", "RAM/JVM detail, Tokeninfo, HTTP, TDLib & SHA-1", "cat_dev_debug") { onRoute("debug") }
                            CategoryNavRow(Icons.Rounded.Tune, "Semua Sakelar Sistem & Turbo Download", "Kontrol lanjutan retry, OAuth & unduhan paralel", "cat_dev_behavior") { onRoute("behavior") }
                        }
                    }

                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                        PrimaryButton(
                            text = "Reset ${category.title}",
                            onClick = onResetCategory,
                            tonal = true,
                            icon = Icons.Rounded.RestartAlt,
                            modifier = Modifier.testTag("settings_reset_cat_${category.id}"),
                        )
                    }
                }
            }
        }
    }
}
