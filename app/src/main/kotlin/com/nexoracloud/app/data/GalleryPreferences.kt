package com.nexoracloud.app.data

import android.content.Context
import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

enum class GalleryGroupMode(val id: String, val label: String) {
    DAY("day", "Hari"),
    MONTH("month", "Bulan"),
    YEAR("year", "Tahun"),
    ;
    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: DAY
    }
}

enum class GallerySortMode(val id: String, val label: String) {
    DATE("date", "Tanggal & Jam"),
    NAME("name", "Nama"),
    SIZE("size", "Ukuran"),
    TYPE("type", "Jenis"),
    ;
    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: DATE
    }
}

enum class GalleryViewMode(val id: String, val label: String) {
    ORI("ori", "Ori"),
    LIST("list", "Daftar"),
    GRID("grid", "Grid"),
    SEMI("semi", "Semi"),
    COMPACT("compact", "Ringkas"),
    MOSAIC("mosaic", "Mosaik"),
    ;
    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: ORI
    }
}

enum class GalleryTypeFilter(val id: String, val label: String) {
    ALL("all", "Semua"),
    PHOTO("photo", "Foto"),
    VIDEO("video", "Video"),
    ;
    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: ALL
    }
}

enum class GalleryDateRangeFilter(val id: String, val label: String) {
    ALL("all", "Semua waktu"),
    WEEK("week", "7 hari"),
    MONTH("month", "30 hari"),
    YEAR("year", "Tahun ini"),
    ;
    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: ALL
    }
}

enum class GallerySizeFilter(val id: String, val label: String) {
    ALL("all", "Semua ukuran"),
    SMALL("small", "< 2 MB"),
    MEDIUM("medium", "2–20 MB"),
    LARGE("large", "> 20 MB"),
    ;
    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: ALL
    }
}

enum class SelectionActionId(val id: String, val label: String) {
    OPEN_WITH("open_with", "Buka dengan"),
    SHARE("share", "Bagikan"),
    UPLOAD("upload", "Unggah"),
    MOVE("move", "Pindah"),
    COPY("copy", "Salin"),
    RENAME("rename", "Ganti nama"),
    TO_CHANNEL("to_channel", "Ke Channel"),
    COMPRESS("compress", "Kompres"),
    SAFE("safe", "Ke Aman"),
    INFO("info", "Info"),
    DELETE("delete", "Hapus"),
    ;
    companion object {
        val defaultOrder = listOf(OPEN_WITH, SAFE, UPLOAD, TO_CHANNEL, SHARE, MOVE, COPY, RENAME, COMPRESS, INFO, DELETE)
        fun fromId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

@Immutable
data class GalleryDisplayPrefs(
    val groupMode: GalleryGroupMode = GalleryGroupMode.DAY,
    val sortMode: GallerySortMode = GallerySortMode.DATE,
    val sortReversed: Boolean = false,
    val viewMode: GalleryViewMode = GalleryViewMode.ORI,
    val typeFilter: GalleryTypeFilter = GalleryTypeFilter.ALL,
    val dateFilter: GalleryDateRangeFilter = GalleryDateRangeFilter.ALL,
    val sizeFilter: GallerySizeFilter = GallerySizeFilter.ALL,
)

/** Penyimpan preferensi tampilan galeri (global & per-album), posisi gulir, serta urutan aksi Mode Pilih. */
object GalleryPrefsStore {
    private const val PREFS_NAME = "nexora_gallery_prefs"

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadPrefs(ctx: Context, albumKey: String? = null): GalleryDisplayPrefs {
        val p = sp(ctx)
        val suffix = if (!albumKey.isNullOrBlank() && p.getBoolean("album_custom_$albumKey", false)) "_a_$albumKey" else ""
        return GalleryDisplayPrefs(
            groupMode = GalleryGroupMode.fromId(p.getString("group$suffix", p.getString("group", GalleryGroupMode.DAY.id))),
            sortMode = GallerySortMode.fromId(p.getString("sort$suffix", p.getString("sort", GallerySortMode.DATE.id))),
            sortReversed = p.getBoolean("rev$suffix", p.getBoolean("rev", false)),
            viewMode = GalleryViewMode.fromId(p.getString("view$suffix", p.getString("view", GalleryViewMode.ORI.id))),
            typeFilter = GalleryTypeFilter.fromId(p.getString("type$suffix", GalleryTypeFilter.ALL.id)),
            dateFilter = GalleryDateRangeFilter.fromId(p.getString("date$suffix", GalleryDateRangeFilter.ALL.id)),
            sizeFilter = GallerySizeFilter.fromId(p.getString("size$suffix", GallerySizeFilter.ALL.id)),
        )
    }

    fun hasAlbumOverride(ctx: Context, albumKey: String): Boolean =
        sp(ctx).getBoolean("album_custom_$albumKey", false)

    fun savePrefs(ctx: Context, prefs: GalleryDisplayPrefs, albumKey: String? = null) {
        val e = sp(ctx).edit()
        val suffix = if (!albumKey.isNullOrBlank()) {
            e.putBoolean("album_custom_$albumKey", true)
            "_a_$albumKey"
        } else ""
        e.putString("group$suffix", prefs.groupMode.id)
            .putString("sort$suffix", prefs.sortMode.id)
            .putBoolean("rev$suffix", prefs.sortReversed)
            .putString("view$suffix", prefs.viewMode.id)
            .putString("type$suffix", prefs.typeFilter.id)
            .putString("date$suffix", prefs.dateFilter.id)
            .putString("size$suffix", prefs.sizeFilter.id)
            .apply()
    }

    fun clearAlbumOverride(ctx: Context, albumKey: String) {
        val suffix = "_a_$albumKey"
        sp(ctx).edit()
            .remove("album_custom_$albumKey")
            .remove("group$suffix").remove("sort$suffix").remove("rev$suffix")
            .remove("view$suffix").remove("type$suffix").remove("date$suffix").remove("size$suffix")
            .apply()
    }

    fun saveScrollPosition(ctx: Context, key: String, index: Int, offset: Int) {
        sp(ctx).edit()
            .putInt("scroll_idx_$key", index)
            .putInt("scroll_off_$key", offset)
            .apply()
    }

    fun loadScrollPosition(ctx: Context, key: String): Pair<Int, Int> {
        val p = sp(ctx)
        return p.getInt("scroll_idx_$key", 0) to p.getInt("scroll_off_$key", 0)
    }

    fun loadSelectionActionsOrder(ctx: Context): List<SelectionActionId> {
        val raw = sp(ctx).getString("sel_actions_order", null).orEmpty()
        if (raw.isBlank()) return SelectionActionId.defaultOrder
        val parsed = raw.split(",").mapNotNull { SelectionActionId.fromId(it.trim()) }
        val missing = SelectionActionId.defaultOrder.filter { it !in parsed }
        return parsed + missing
    }

    fun loadEnabledSelectionActions(ctx: Context): Set<SelectionActionId> {
        val p = sp(ctx)
        val raw = p.getString("sel_actions_enabled", null) ?: return SelectionActionId.entries.toSet()
        val parsed = if (raw.isBlank()) mutableSetOf()
        else raw.split(",").mapNotNullTo(mutableSetOf()) { SelectionActionId.fromId(it.trim()) }
        if (!p.getBoolean("sel_migrated_ow_v1", false)) {
            parsed.add(SelectionActionId.OPEN_WITH)
            p.edit()
                .putString("sel_actions_enabled", parsed.joinToString(",") { it.id })
                .putBoolean("sel_migrated_ow_v1", true)
                .apply()
        }
        if (!p.getBoolean("sel_migrated_ch_v1", false)) {
            parsed.add(SelectionActionId.TO_CHANNEL)
            p.edit()
                .putString("sel_actions_enabled", parsed.joinToString(",") { it.id })
                .putBoolean("sel_migrated_ch_v1", true)
                .apply()
        }
        return parsed
    }

    fun saveSelectionActions(ctx: Context, order: List<SelectionActionId>, enabled: Set<SelectionActionId>) {
        sp(ctx).edit()
            .putString("sel_actions_order", order.joinToString(",") { it.id })
            .putString("sel_actions_enabled", enabled.joinToString(",") { it.id })
            .putBoolean("sel_migrated_ow_v1", true)
            .putBoolean("sel_migrated_ch_v1", true)
            .apply()
    }

    fun resetAll(ctx: Context) {
        sp(ctx).edit().clear().apply()
    }
}

/** Terapkan filter dan pengurutan galeri lokal secara efisien tanpa mengubah list asli. */
fun applyGalleryTransforms(
    items: List<MediaItem>,
    prefs: GalleryDisplayPrefs,
): List<MediaItem> {
    if (items.isEmpty()) return items
    val isDefault = prefs.typeFilter == GalleryTypeFilter.ALL &&
        prefs.dateFilter == GalleryDateRangeFilter.ALL &&
        prefs.sizeFilter == GallerySizeFilter.ALL &&
        prefs.sortMode == GallerySortMode.DATE &&
        !prefs.sortReversed
    if (isDefault) return items

    val nowMs = System.currentTimeMillis()
    val minDateMs = when (prefs.dateFilter) {
        GalleryDateRangeFilter.ALL -> 0L
        GalleryDateRangeFilter.WEEK -> nowMs - 7L * 86_400_000L
        GalleryDateRangeFilter.MONTH -> nowMs - 30L * 86_400_000L
        GalleryDateRangeFilter.YEAR -> {
            val z = ZoneId.systemDefault()
            LocalDate.now(z).withDayOfYear(1).atStartOfDay(z).toInstant().toEpochMilli()
        }
    }

    val filtered = items.filter { m ->
        val okType = when (prefs.typeFilter) {
            GalleryTypeFilter.ALL -> true
            GalleryTypeFilter.PHOTO -> !m.isVideo
            GalleryTypeFilter.VIDEO -> m.isVideo
        }
        val okDate = minDateMs == 0L || m.dateMs >= minDateMs
        val okSize = when (prefs.sizeFilter) {
            GallerySizeFilter.ALL -> true
            GallerySizeFilter.SMALL -> m.size < 2L * 1024 * 1024
            GallerySizeFilter.MEDIUM -> m.size in (2L * 1024 * 1024)..(20L * 1024 * 1024)
            GallerySizeFilter.LARGE -> m.size > 20L * 1024 * 1024
        }
        okType && okDate && okSize
    }

    val sorted = when (prefs.sortMode) {
        GallerySortMode.DATE -> if (prefs.sortReversed) filtered.sortedBy { it.dateMs } else filtered.sortedByDescending { it.dateMs }
        GallerySortMode.NAME -> {
            val cmp = compareBy<MediaItem> { it.name.lowercase(Locale.ROOT) }
            filtered.sortedWith(if (prefs.sortReversed) cmp.reversed() else cmp)
        }
        GallerySortMode.SIZE -> if (prefs.sortReversed) filtered.sortedBy { it.size } else filtered.sortedByDescending { it.size }
        GallerySortMode.TYPE -> {
            val cmp = compareBy<MediaItem>({ it.isVideo }, { it.mime.lowercase(Locale.ROOT) }, { -it.dateMs })
            filtered.sortedWith(if (prefs.sortReversed) cmp.reversed() else cmp)
        }
    }
    return sorted
}

fun formatGroupHeaderLabel(ms: Long, mode: GalleryGroupMode, today: LocalDate, yesterday: LocalDate): String {
    if (ms <= 0L) return "Tanggal tidak diketahui"
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (mode) {
        GalleryGroupMode.DAY -> when (d) {
            today -> "Hari ini"
            yesterday -> "Kemarin"
            else -> formatDayLabelOnly(d)
        }
        GalleryGroupMode.MONTH -> formatMonthLabelOnly(d)
        GalleryGroupMode.YEAR -> d.year.toString()
    }
}

private val idLoc = Locale("id")
private val dayFmt = java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", idLoc)
private val monthFmt = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", idLoc)
private fun formatDayLabelOnly(d: LocalDate): String = d.format(dayFmt)
private fun formatMonthLabelOnly(d: LocalDate): String = d.format(monthFmt)
