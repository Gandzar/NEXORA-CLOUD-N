package com.nexoracloud.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * Pengelompokan cerdas:
 * - by date (hari/minggu)
 * - by visual label (ML Kit)
 * - by face count / presence
 * - similar pairs (ukuran + aspek + label overlap)
 */
class SmartGroupEngine(
    private val search: VisualSearchEngine,
) {
    suspend fun groupByDate(files: List<MediaFile>, byWeek: Boolean = false): List<VisualGroup> =
        withContext(Dispatchers.Default) {
            val cal = Calendar.getInstance()
            files.groupBy { f ->
                cal.timeInMillis = f.modified * 1000
                if (byWeek) {
                    val week = cal.get(Calendar.WEEK_OF_YEAR)
                    val year = cal.get(Calendar.YEAR)
                    "$year-W$week"
                } else {
                    "%04d-%02d-%02d".format(
                        cal.get(Calendar.YEAR),
                        cal.get(Calendar.MONTH) + 1,
                        cal.get(Calendar.DAY_OF_MONTH)
                    )
                }
            }.entries
                .sortedByDescending { it.key }
                .mapIndexed { i, (key, list) ->
                    VisualGroup("date-$i", key, list.sortedByDescending { it.modified })
                }
        }

    suspend fun groupByVisualLabel(
        files: List<MediaFile>,
        onProgress: (EngineProgress) -> Unit = {},
    ): List<VisualGroup> = withContext(Dispatchers.IO) {
        val buckets = linkedMapOf<String, MutableList<MediaFile>>()
        val images = files.filter { it.isImage }
        images.forEachIndexed { idx, f ->
            ensureActive()
            onProgress(EngineProgress("Mengelompokkan visual", idx + 1, images.size, f.name))
            val index = search.index(f) ?: run {
                buckets.getOrPut("lainnya") { mutableListOf() }.add(f)
                return@forEachIndexed
            }
            val primary = index.labels.split(" ")
                .map { it.trim().lowercase() }
                .filter { it.length > 2 }
                .take(2)
                .joinToString(" ")
                .ifBlank { "tanpa-label" }
            buckets.getOrPut(primary) { mutableListOf() }.add(f)
        }
        search.flush()
        buckets.entries
            .sortedByDescending { it.value.size }
            .mapIndexed { i, (label, list) ->
                VisualGroup("vis-$i", label.replaceFirstChar { it.uppercase() }, list)
            }
    }

    suspend fun groupByFacePresence(files: List<MediaFile>): List<VisualGroup> =
        withContext(Dispatchers.IO) {
            val withFace = mutableListOf<MediaFile>()
            val noFace = mutableListOf<MediaFile>()
            for (f in files.filter { it.isImage }) {
                ensureActive()
                val i = search.index(f)
                if (i != null && i.faces > 0) withFace += f else noFace += f
            }
            search.flush()
            listOf(
                VisualGroup("face-yes", "Ada wajah (${withFace.size})", withFace),
                VisualGroup("face-no", "Tanpa wajah (${noFace.size})", noFace),
            ).filter { it.files.isNotEmpty() }
        }

    /** Pasangan mirip kasar: ukuran ±5% + overlap label. */
    suspend fun findSimilarPairs(
        files: List<MediaFile>,
        onProgress: (EngineProgress) -> Unit = {},
    ): List<VisualGroup> = withContext(Dispatchers.IO) {
        val images = files.filter { it.isImage }.sortedBy { it.size }
        val used = mutableSetOf<Long>()
        val groups = mutableListOf<VisualGroup>()
        for (i in images.indices) {
            ensureActive()
            onProgress(EngineProgress("Cari mirip", i + 1, images.size))
            val a = images[i]
            if (a.id in used) continue
            val peers = mutableListOf(a)
            val ia = search.index(a)
            for (j in i + 1 until images.size) {
                val b = images[j]
                if (b.id in used) continue
                if (b.size > a.size * 1.08) break
                if (kotlin.math.abs(b.size - a.size) > a.size * 0.05) continue
                val ib = search.index(b)
                val labelOverlap = if (ia != null && ib != null) {
                    val sa = ia.labels.lowercase().split(" ").toSet()
                    val sb = ib.labels.lowercase().split(" ").toSet()
                    sa.intersect(sb).size >= 1
                } else false
                if (labelOverlap || kotlin.math.abs(b.size - a.size) < 2048) {
                    peers += b
                    used += b.id
                }
            }
            if (peers.size > 1) {
                used += a.id
                groups += VisualGroup("sim-${groups.size}", "Mirip ${peers.size} file", peers)
            }
        }
        search.flush()
        groups
    }
}
