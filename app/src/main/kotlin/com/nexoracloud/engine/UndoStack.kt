package com.nexoracloud.engine

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Stack undo sederhana untuk aksi file (move / delete ke trash meta).
 * Token dikembalikan lewat ActionOutcome.undoToken.
 */
class UndoStack(private val maxEntries: Int = 20) {

    data class Entry(
        val token: String,
        val type: TaskType,
        val files: List<MediaFile>,
        val fromFolder: String,
        val toFolder: String,
        val timestamp: Long = System.currentTimeMillis(),
        val note: String = "",
    )

    private val map = ConcurrentHashMap<String, Entry>()
    private val order = ArrayDeque<String>()

    fun push(type: TaskType, files: List<MediaFile>, from: String, to: String, note: String = ""): String {
        val token = UUID.randomUUID().toString().take(12)
        synchronized(order) {
            map[token] = Entry(token, type, files, from, to, note = note)
            order.addLast(token)
            while (order.size > maxEntries) {
                map.remove(order.removeFirst())
            }
        }
        return token
    }

    fun peek(token: String): Entry? = map[token]

    fun pop(token: String): Entry? = synchronized(order) {
        val e = map.remove(token) ?: return null
        order.remove(token)
        e
    }

    fun latest(): Entry? = synchronized(order) {
        order.lastOrNull()?.let { map[it] }
    }

    fun clear() {
        synchronized(order) {
            map.clear()
            order.clear()
        }
    }
}
