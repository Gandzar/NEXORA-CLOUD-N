package com.nexoracloud.app.data

import android.content.Context
import java.util.Locale

enum class OpenWithKind(val id: String, val label: String) {
    IMAGE("image", "Gambar"),
    VIDEO_AUDIO("video_audio", "Video / Musik"),
    ARCHIVE("archive", "Arsip (termasuk terpecah)"),
    TEXT("text", "Teks / Kode"),
    PDF("pdf", "PDF"),
    INFO_MAGIC("info_magic", "Info + Magic Bytes"),
    EXTERNAL("external", "Aplikasi lain"),
    ;
    companion object {
        fun fromId(id: String?): OpenWithKind? = entries.firstOrNull { it.id == id }
    }
}

enum class OpenWithCategory(val id: String, val label: String) {
    IMAGE("image", "Gambar"),
    VIDEO_AUDIO("video_audio", "Video / Musik"),
    ARCHIVE("archive", "Arsip"),
    TEXT("text", "Teks"),
    PDF("pdf", "PDF"),
    ;
}

/** Penyimpan preferensi "Selalu pakai ini" untuk menu Buka dengan. */
object OpenWithStore {
    private const val PREF_PREFIX = "ow_default_"

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("nexora_prefs", Context.MODE_PRIVATE)

    fun getDefault(ctx: Context, category: OpenWithCategory): OpenWithKind? {
        val raw = sp(ctx).getString("$PREF_PREFIX${category.id}", null) ?: return null
        return OpenWithKind.fromId(raw)
    }

    fun setDefault(ctx: Context, category: OpenWithCategory, kind: OpenWithKind) {
        sp(ctx).edit().putString("$PREF_PREFIX${category.id}", kind.id).apply()
    }

    fun clearAll(ctx: Context) {
        val p = sp(ctx)
        val e = p.edit()
        p.all.keys.filter { it.startsWith(PREF_PREFIX) }.forEach { e.remove(it) }
        e.apply()
    }

    fun isSplitArchiveName(name: String): Boolean {
        val low = name.lowercase(Locale.ROOT)
        return Regex("""\.\d{3}$""").containsMatchIn(low) ||
            Regex("""\.part\d+\.rar$""").containsMatchIn(low) ||
            Regex("""\.z\d{2}$""").containsMatchIn(low) ||
            Regex("""\.r\d{2}$""").containsMatchIn(low)
    }

    fun isArchiveName(name: String, mime: String = ""): Boolean {
        val low = name.lowercase(Locale.ROOT)
        val m = mime.lowercase(Locale.ROOT)
        return isSplitArchiveName(low) ||
            low.endsWith(".zip") || low.endsWith(".rar") || low.endsWith(".7z") ||
            low.endsWith(".tar") || low.endsWith(".gz") || low.endsWith(".tgz") ||
            low.endsWith(".bz2") || low.endsWith(".xz") || low.endsWith(".apk") ||
            m.contains("zip") || m.contains("archive") || m.contains("compressed") || m.contains("x-rar")
    }

    fun isPdfName(name: String, mime: String = ""): Boolean =
        name.lowercase(Locale.ROOT).endsWith(".pdf") || mime.equals("application/pdf", ignoreCase = true)

    fun isTextName(name: String, mime: String = ""): Boolean {
        val low = name.lowercase(Locale.ROOT)
        val m = mime.lowercase(Locale.ROOT)
        return m.startsWith("text/") || m.contains("json") || m.contains("xml") ||
            listOf(".txt", ".md", ".log", ".json", ".xml", ".csv", ".kt", ".java", ".py", ".js", ".ts", ".html", ".css", ".yml", ".yaml", ".ini", ".cfg", ".sh")
                .any { low.endsWith(it) }
    }

    fun classify(name: String, mime: String, isVideo: Boolean): OpenWithCategory = when {
        isPdfName(name, mime) -> OpenWithCategory.PDF
        isArchiveName(name, mime) -> OpenWithCategory.ARCHIVE
        isTextName(name, mime) -> OpenWithCategory.TEXT
        isVideo || mime.startsWith("video/", true) || mime.startsWith("audio/", true) -> OpenWithCategory.VIDEO_AUDIO
        else -> OpenWithCategory.IMAGE
    }
}
