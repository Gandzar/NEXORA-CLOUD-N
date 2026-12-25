package com.nexoracloud.engine

import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Memori jangka pendek agar perintah lanjutan natural bisa dipahami.
 * Contoh:
 *   User: "cari foto robot android"
 *   AI:   [menampilkan 12 foto]
 *   User: "hapus yang itu" / "pindahkan ke folder Robot" / "kecuali yang buram"
 */
class ContextMemory(private val maxTurns: Int = 12) {

    data class Turn(
        val command: String,
        val taskTypes: List<TaskType>,
        val fileIds: List<Long>,
        val folders: List<String>,
        val query: String = "",
        val timestamp: Long = System.currentTimeMillis(),
    )

    private val turns = ConcurrentLinkedDeque<Turn>()
    private var lastPreviewIds: List<Long> = emptyList()
    private var lastSearchQuery: String = ""

    fun record(command: String, queue: TaskQueue, preview: ActionPreview? = null) {
        val ids = preview?.files?.map { it.id } ?: lastPreviewIds
        turns.addLast(
            Turn(
                command = command,
                taskTypes = queue.tasks.map { it.type },
                fileIds = ids,
                folders = queue.tasks.mapNotNull { it.sourceFolder.ifBlank { null } ?: it.targetFolder.ifBlank { null } },
                query = queue.tasks.firstOrNull { it.query.isNotBlank() }?.query ?: lastSearchQuery,
            )
        )
        while (turns.size > maxTurns) turns.removeFirst()
        if (preview != null) lastPreviewIds = preview.files.map { it.id }
        queue.tasks.firstOrNull { it.query.isNotBlank() }?.let { lastSearchQuery = it.query }
    }

    fun recordPreview(preview: ActionPreview) {
        lastPreviewIds = preview.files.map { it.id }
    }

    /** Resolve referensi seperti "yang itu", "hasil tadi", "yang sama". */
    fun resolveReference(command: String): List<Long>? {
        val c = command.lowercase()
        val refs = listOf(
            "yang itu", "yang tadi", "hasil tadi", "yang barusan", "yang sama",
            "foto itu", "gambar itu", "file itu", "semuanya itu", "itu saja", "yang tersebut"
        )
        if (refs.any { c.contains(it) }) {
            return lastPreviewIds.ifEmpty { turns.lastOrNull()?.fileIds }
        }
        Regex("(?:hapus|pindah|ambil)\\s+(\\d+)\\s+(?:teratas|pertama|awal)").find(c)?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@let
            return lastPreviewIds.take(n)
        }
        return null
    }

    fun lastQuery(): String = lastSearchQuery.ifBlank {
        turns.toList().asReversed().firstOrNull { it.query.isNotBlank() }?.query.orEmpty()
    }

    fun lastFolders(): List<String> =
        turns.toList().asReversed().flatMap { it.folders }.distinct().take(5)

    fun clear() {
        turns.clear()
        lastPreviewIds = emptyList()
        lastSearchQuery = ""
    }

    fun recentSummary(): String {
        if (turns.isEmpty()) return "Belum ada konteks."
        val last = turns.last()
        return "Perintah terakhir: \"${last.command.take(60)}\" → ${last.fileIds.size} file, query=\"${last.query}\""
    }
}
