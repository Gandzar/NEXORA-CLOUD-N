package com.nexoracloud.app.ai

import android.content.Context
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

internal object AiLocalCommandPlanner {

    private val whitespaceRegex = Regex("\\s+")
    private val excludeClauseRegex = Regex("(?i)\\b(?:kecuali|selain|exclude)\\s+(.+)$")
    private val excludePrefixRegex = Regex("(?i)^(yang\\s+ada|yang\\s+berisi|yang\\s+punya|foto\\s+|gambar\\s+)")
    private val faceNameRegex = Regex("(?i)(?:ini\\s+(?:namanya|adalah|foto)|namanya|kenalin\\s+ini|daftar(?:kan)?\\s+wajah)\\s+([\\p{L}0-9'\\- ]{2,30})")
    private val moveVaultCleanupRegex = Regex("(?i)pindahkan|pindah|amankan|ke brankas|ke vault|brankas|aman")
    private val simplePersonPhotoRegex = Regex("(?i)^(?:cari\\s+)?foto\\s+[\\p{L}]{2,20}$")
    private val folderTargetRegex = Regex("(?i)(?:di\\s+folder|di\\s+album|folder|album)\\s+([\\p{L}0-9_\\- ]{2,40})")

    suspend fun findLocalMediaMatches(ctx: Context, query: String, limit: Int): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val all = MediaRepository.load(ctx)
            val hidden = Graph.safeRegistry.hiddenLocalIds()
            val visible = all.filter { it.id !in hidden }
            val byId = visible.associateBy { it.id }

            val idxHits = runCatching { Graph.indexDb.search(query, limit = limit) }.getOrDefault(emptyList())
            val fromIndex = idxHits.mapNotNull { rec ->
                if (rec.itemKey.startsWith("local:", ignoreCase = true)) {
                    rec.itemKey.substringAfter(':').toLongOrNull()?.let { id -> byId[id] }
                } else null
            }
            if (fromIndex.isNotEmpty()) return@withContext fromIndex.distinctBy { it.id }.take(limit)

            val tokens = query.lowercase(Locale.ROOT).split(whitespaceRegex).filter { it.isNotBlank() }
            visible.filter { m ->
                val hay = "${m.name} ${m.bucket}".lowercase(Locale.ROOT)
                tokens.all { it in hay }
            }.take(limit)
        }

    suspend fun findLocalDuplicates(ctx: Context, folderFilter: String): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val hidden = Graph.safeRegistry.hiddenLocalIds()
            val all = MediaRepository.load(ctx).filter { it.id !in hidden }
            val filtered = if (folderFilter.isBlank()) {
                all
            } else {
                all.filter {
                    it.bucket.contains(folderFilter, ignoreCase = true) ||
                        it.name.contains(folderFilter, ignoreCase = true)
                }
            }
            val sizeGroups = filtered.filter { it.size > 0L }.groupBy { it.size }.values.filter { it.size > 1 }
            val dupes = ArrayList<MediaItem>()
            val db = Graph.indexDb
            for (group in sizeGroups) {
                val byHash = HashMap<String, MutableList<MediaItem>>()
                for (item in group) {
                    val cached = runCatching { db.getCachedSha256(item.id, item.size, item.dateMs) }.getOrNull()
                    val h = cached ?: sha256(ctx, item)?.also { computed ->
                        runCatching { db.saveSha256(item.id, item.size, item.dateMs, computed) }
                    } ?: continue
                    byHash.getOrPut(h) { ArrayList() }.add(item)
                }
                for (hashGroup in byHash.values) {
                    if (hashGroup.size > 1) {
                        val sorted = hashGroup.sortedBy { it.dateMs }
                        dupes.addAll(sorted.drop(1))
                    }
                }
            }
            dupes
        }

    private fun sha256(ctx: Context, m: MediaItem): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        ctx.contentResolver.openInputStream(m.uri)?.use { i ->
            val b = ByteArray(64 * 1024)
            while (true) {
                val n = i.read(b)
                if (n <= 0) break
                md.update(b, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun planLocalCommand(raw: String, ctx: Context): AiCommandPlan {
        val q = raw.trim()
        val low = q.lowercase(Locale.ROOT)
        val actions = ArrayList<AiCommandAction>()
        val reply: String

        val excludeMatch = excludeClauseRegex.find(q)
        val excludeClause = excludeMatch?.groupValues?.getOrNull(1)
            ?.replace(excludePrefixRegex, "")
            ?.trim()
            .orEmpty()
        val mainClause = if (excludeMatch != null) q.substring(0, excludeMatch.range.first).trim() else q
        val mainLow = mainClause.lowercase(Locale.ROOT)

        val faceNameMatch = faceNameRegex.find(q)

        when {
            faceNameMatch != null -> {
                val name = faceNameMatch.groupValues[1].trim()
                actions += AiCommandAction(
                    type = "register_face_identity",
                    target = "attached",
                    value = name,
                    label = "Daftarkan Wajah \"$name\"",
                    requiresConfirmation = false,
                    personName = name,
                    mergeSimilarFaces = true,
                )
                reply = "Siap mendaftarkan identitas wajah \"$name\" ke database lokal."
            }
            ("hapus" in mainLow || "bersih" in mainLow || "buang" in mainLow) && "duplikat" in mainLow -> {
                val folder = extractFolderTarget(mainClause)
                val suffix = if (folder.isNotBlank()) " di folder $folder" else ""
                val exclText = if (excludeClause.isNotBlank()) " (kecuali $excludeClause)" else ""
                actions += AiCommandAction(
                    type = "manage_duplicates",
                    target = folder,
                    value = "clean",
                    label = "Bersihkan Duplikat$suffix",
                    requiresConfirmation = true,
                    excludeQuery = excludeClause,
                )
                reply = "Memindai duplikat$suffix$exclText dengan perlindungan konten sensitif."
            }
            mainLow.startsWith("hapus ") || mainLow.startsWith("delete ") || mainLow.startsWith("buang ") -> {
                val target = mainClause.substringAfter(' ').trim()
                val mediaType = when {
                    "screenshot" in mainLow || "tangkapan layar" in mainLow -> "screenshot"
                    "video" in mainLow -> "video"
                    "foto" in mainLow || "gambar" in mainLow -> "photo"
                    else -> ""
                }
                val dateRange = when {
                    "hari ini" in mainLow -> "hari ini"
                    "kemarin" in mainLow -> "kemarin"
                    "minggu ini" in mainLow -> "minggu ini"
                    "bulan ini" in mainLow -> "bulan ini"
                    else -> ""
                }
                val exclNote = if (excludeClause.isNotBlank()) " (kecuali \"$excludeClause\")" else ""
                actions += AiCommandAction(
                    type = "delete_media",
                    target = target,
                    value = target,
                    label = "Hapus \"$target\"",
                    requiresConfirmation = true,
                    mediaType = mediaType,
                    dateRange = dateRange,
                    excludeQuery = excludeClause,
                    targetStorage = "local",
                )
                reply = "Memeriksa kandidat hapus \"$target\"$exclNote dengan pemindaian OCR sensitif offline."
            }
            ("pindah" in low || "amankan" in low) && ("brankas" in low || "vault" in low || "aman" in low) -> {
                val target = q
                    .replace(moveVaultCleanupRegex, "")
                    .trim()
                actions += AiCommandAction("move_or_copy_media", target, "vault", "Pindah ke Brankas", true)
                reply = "Menyiapkan pemindahan media \"$target\" ke Brankas Aman."
            }
            "buka album " in low || "lihat album " in low || "buka folder " in low -> {
                val folder = extractFolderTarget(q).ifBlank { q.substringAfterLast(' ').trim() }
                actions += AiCommandAction("OPEN_ALBUM", folder, folder, "Lihat Album $folder", false)
                reply = "Membuka media dari album \"$folder\"."
            }
            ("wake" in low || "bangun" in low || "cpu" in low) && ("nyala" in low || "aktif" in low || "on" in low) -> {
                actions += AiCommandAction("update_app_setting", "wakelock", "on", "Aktifkan WakeLock CPU", false)
                reply = "Mengaktifkan WakeLock CPU global."
            }
            ("wake" in low || "bangun" in low || "cpu" in low) && ("mati" in low || "nonaktif" in low || "off" in low) -> {
                actions += AiCommandAction("update_app_setting", "wakelock", "off", "Matikan WakeLock CPU", false)
                reply = "Mematikan WakeLock CPU global."
            }
            "layar" in low && ("media" in low || "pratinjau" in low || "foto" in low || "video" in low) -> {
                actions += AiCommandAction("update_app_setting", "keep_screen_on", "media", "Layar aktif saat media", false)
                reply = "Mengatur Layar Tetap Menyala saat pratinjau media."
            }
            "layar" in low && ("selalu" in low || "always" in low) -> {
                actions += AiCommandAction("update_app_setting", "keep_screen_on", "always", "Layar selalu aktif", false)
                reply = "Mengatur Layar Tetap Menyala di seluruh aplikasi."
            }
            "layar" in low && ("mati" in low || "off" in low) -> {
                actions += AiCommandAction("update_app_setting", "keep_screen_on", "off", "Matikan Keep Screen On", false)
                reply = "Mematikan fitur Layar Tetap Menyala."
            }
            "tema gelap" in low || "dark mode" in low -> {
                actions += AiCommandAction("update_app_setting", "dark_mode", "dark", "Aktifkan Tema Gelap", false)
                reply = "Mengaktifkan tema gelap Nexora Cloud."
            }
            "tema terang" in low || "light mode" in low -> {
                actions += AiCommandAction("update_app_setting", "dark_mode", "light", "Aktifkan Tema Terang", false)
                reply = "Mengaktifkan tema terang Nexora Cloud."
            }
            "mode santai" in low -> {
                actions += AiCommandAction("update_app_setting", "app_mode", "santai", "Mode Santai", false)
                reply = "Mengubah mode aplikasi ke Santai."
            }
            "mode privasi" in low -> {
                actions += AiCommandAction("update_app_setting", "app_mode", "privasi", "Mode Privasi", false)
                reply = "Mengubah mode aplikasi ke Privasi."
            }
            "mode lengkap" in low -> {
                actions += AiCommandAction("update_app_setting", "app_mode", "lengkap", "Mode Lengkap", false)
                reply = "Mengubah mode aplikasi ke Lengkap."
            }
            "indeks" in low || "index" in low || "scan wajah" in low -> {
                actions += AiCommandAction("trigger_local_indexing", "", "all", "Jalankan Indeks Lokal", false)
                reply = "Menjalankan indeks AI & klasterisasi wajah lokal sekarang."
            }
            "backup" in low || "cadang" in low -> {
                actions += AiCommandAction("RUN_AUTO_BACKUP", "", "", "Jalankan Auto-Backup", true)
                reply = "Siap menjalankan Auto-Backup di latar belakang."
            }
            "rapikan" in low || "download" in low -> {
                actions += AiCommandAction("ORGANIZE_DOWNLOADS", "", "", "Rapikan Downloads", true)
                reply = "Siap merapikan APK, foto, dan dokumen di folder Downloads."
            }
            "audit" in low || "kesehatan galeri" in low || "ringkas galeri" in low -> {
                actions += AiCommandAction("GALLERY_BRIEFING", "", "", "Audit Galeri Pintar", false)
                reply = "Menyiapkan ringkasan & audit kesehatan galeri Nexora."
            }
            "stat" in low || "jumlah" in low || "berapa" in low || "ringkas" in low || "ruang" in low -> {
                actions += AiCommandAction("get_storage_and_index_stats", "", "", "Tampilkan Statistik", false)
                reply = "Menampilkan statistik nyata indeks lokal, identitas wajah, dan ruang penyimpanan."
            }
            "grid" in low && ("setelan" in low || "menu" in low) -> {
                val on = !("mati" in low || "off" in low || "daftar" in low)
                actions += AiCommandAction("update_app_setting", "settings_grid", if (on) "on" else "off", "Ubah tata letak Setelan", false)
                reply = "Mengubah tata letak Setelan ke ${if (on) "Grid 2 kolom" else "Daftar"}."
            }
            low.startsWith("cari ") || low.startsWith("search ") || low.startsWith("temukan ") || low.startsWith("foto ") -> {
                val term = mainClause.substringAfter(' ').trim()
                val personGuess = if (simplePersonPhotoRegex.matches(mainClause)) {
                    mainClause.substringAfterLast(' ').trim()
                } else ""
                actions += AiCommandAction(
                    type = "search_media",
                    target = term,
                    value = term,
                    label = "Cari \"$term\"",
                    requiresConfirmation = false,
                    personName = personGuess,
                    excludeQuery = excludeClause,
                )
                reply = "Mencari \"$term\" secara hibrida (identitas wajah, OCR, objek, dan nama file)."
            }
            low.startsWith("buka ") || low.startsWith("open ") -> {
                val targetRaw = q.substringAfter(' ').trim().lowercase(Locale.ROOT)
                val mapped = when {
                    "transfer" in targetRaw -> "transfers"
                    "backup" in targetRaw || "cadang" in targetRaw -> "backup"
                    "duplikat" in targetRaw -> "duplicates"
                    "sampah" in targetRaw || "trash" in targetRaw -> "trash"
                    "storage" in targetRaw || "penyimpanan" in targetRaw -> "storage"
                    "debug" in targetRaw -> "debug"
                    "tampil" in targetRaw || "tema" in targetRaw -> "appearance"
                    "performa" in targetRaw -> "performance"
                    "orbit" in targetRaw -> "orbit_settings"
                    "setelan" in targetRaw || "setting" in targetRaw -> "settings"
                    else -> "ai_hub"
                }
                actions += AiCommandAction("OPEN_SCREEN", mapped, "", "Buka $mapped", false)
                reply = "Membuka halaman $mapped."
            }
            else -> {
                actions += AiCommandAction("search_media", "", q, "Cari \"$q\"", false, excludeQuery = excludeClause)
                reply = "Mencari \"$q\" di indeks lokal. Aktifkan mode Hibrida/Cloud Gemini untuk dialog penuh."
            }
        }
        return AiCommandPlan(reply = reply, modelUsed = "Parser Lokal (Offline)", actions = actions)
    }

    private fun extractFolderTarget(raw: String): String {
        val m = folderTargetRegex.find(raw)
        return m?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }
}
