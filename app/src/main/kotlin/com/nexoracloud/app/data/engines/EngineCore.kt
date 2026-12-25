package com.nexoracloud.app.data.engines

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Exception pembatalan kooperatif setara AbortError di TypeScript. */
class EngineAbortException(message: String = "Dibatalkan") : CancellationException(message)

/**
 * Port 1:1 dari `TaskControl` pada `src/core.ts`.
 * Mendukung jeda (pause), lanjut (resume), dan batal (abort) kooperatif di antara file maupun chunk.
 */
class TaskControl {
    private val _paused = AtomicBoolean(false)
    private val _aborted = AtomicBoolean(false)
    private val lock = Any()
    private var resumeGate: CompletableDeferred<Unit>? = null

    val paused: Boolean get() = _paused.get()
    val aborted: Boolean get() = _aborted.get()

    fun pause() {
        synchronized(lock) {
            if (_aborted.get()) return
            if (_paused.compareAndSet(false, true)) {
                resumeGate = CompletableDeferred()
            }
        }
    }

    fun resume() {
        val gate: CompletableDeferred<Unit>?
        synchronized(lock) {
            _paused.set(false)
            gate = resumeGate
            resumeGate = null
        }
        gate?.complete(Unit)
    }

    fun abort() {
        val gate: CompletableDeferred<Unit>?
        synchronized(lock) {
            _aborted.set(true)
            _paused.set(false)
            gate = resumeGate
            resumeGate = null
        }
        gate?.complete(Unit)
    }

    /** Dipanggil di antara file DAN di antara chunk. Melempar [EngineAbortException] bila dibatalkan. */
    suspend fun checkpoint() {
        currentCoroutineContext().ensureActive()
        while (_paused.get() && !_aborted.get()) {
            val gate = synchronized(lock) { resumeGate }
            if (gate == null) break
            gate.await()
            currentCoroutineContext().ensureActive()
        }
        if (_aborted.get()) throw EngineAbortException()
    }
}

fun Throwable.isEngineAbort(): Boolean = this is EngineAbortException || this is CancellationException

fun Throwable.shortMsg(): String = message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

/* ---------- Path helpers ---------- */

fun normalizePath(p: String): String {
    val out = ArrayList<String>()
    for (s in p.replace('\\', '/').split('/')) {
        if (s.isEmpty() || s == ".") continue
        if (s == ".." || s.contains('\u0000')) {
            throw IllegalArgumentException("Path tidak aman: $p")
        }
        out += s
    }
    return out.joinToString("/")
}

fun joinPath(vararg parts: String): String = normalizePath(parts.joinToString("/"))

fun baseName(p: String): String = p.substringAfterLast('/')

fun relativeTo(root: String, path: String): String? {
    val r = normalizePath(root)
    val p = normalizePath(path)
    if (r.isEmpty()) return p
    return if (p.startsWith("$r/")) p.substring(r.length + 1) else null
}

fun numbered(path: String, n: Int): String {
    val slash = path.lastIndexOf('/')
    val dot = path.lastIndexOf('.')
    return if (dot > slash + 1) {
        "${path.substring(0, dot)} ($n)${path.substring(dot)}"
    } else {
        "$path ($n)"
    }
}

/* ---------- SHA-256 inkremental (tanpa memuat file penuh ke memori) ---------- */

data class FileDigest(
    val sha256: String,
    val size: Long,
    val head: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FileDigest) return false
        return sha256 == other.sha256 && size == other.size && head.contentEquals(other.head)
    }

    override fun hashCode(): Int {
        var result = sha256.hashCode()
        result = 31 * result + size.hashCode()
        result = 31 * result + head.contentHashCode()
        return result
    }
}

fun ByteArray.toHexLower(): String {
    val chars = CharArray(size * 2)
    val digits = "0123456789abcdef"
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        chars[i * 2] = digits[v ushr 4]
        chars[i * 2 + 1] = digits[v and 0x0F]
    }
    return String(chars)
}

/** Membaca isi asli file (untuk cloud berarti mengunduh/streaming), menghitung hash, ukuran, dan header 16 byte. */
suspend fun digestFile(adapter: StorageAdapter, path: String, ctl: TaskControl): FileDigest {
    val md = MessageDigest.getInstance("SHA-256")
    val head = ByteArray(16)
    var headLen = 0
    var size = 0L
    ctl.checkpoint()
    adapter.openRead(path, null, ctl).collect { chunk ->
        ctl.checkpoint()
        if (headLen < 16 && chunk.isNotEmpty()) {
            val copyLen = minOf(16 - headLen, chunk.size)
            System.arraycopy(chunk, 0, head, headLen, copyLen)
            headLen += copyLen
        }
        size += chunk.size
        if (chunk.isNotEmpty()) md.update(chunk)
    }
    return FileDigest(
        sha256 = md.digest().toHexLower(),
        size = size,
        head = head.copyOf(headLen),
    )
}

suspend fun collectEntries(adapter: StorageAdapter, root: String, ctl: TaskControl): List<FileEntry> {
    val out = ArrayList<FileEntry>()
    ctl.checkpoint()
    adapter.list(root, ctl).collect { f ->
        ctl.checkpoint()
        out += f
    }
    return out
}

/** Antrean dengan konkurensi terbatas; satu file gagal tidak menghentikan yang lain. */
suspend fun <T> runQueue(
    items: List<T>,
    ctl: TaskControl,
    concurrency: Int = 2,
    onError: ((T, Throwable) -> Unit)? = null,
    onProgress: ((done: Int, total: Int) -> Unit)? = null,
    worker: suspend (T) -> Unit,
) {
    if (items.isEmpty()) return
    val n = concurrency.coerceIn(1, items.size)
    val sem = Semaphore(n)
    val done = AtomicInteger(0)
    coroutineScope {
        val jobs = items.map { item ->
            async {
                sem.withPermit {
                    ctl.checkpoint()
                    try {
                        worker(item)
                    } catch (t: Throwable) {
                        if (t.isEngineAbort() || ctl.aborted) throw EngineAbortException()
                        onError?.invoke(item, t)
                    }
                    val d = done.incrementAndGet()
                    onProgress?.invoke(d, items.size)
                }
            }
        }
        jobs.awaitAll()
    }
}
