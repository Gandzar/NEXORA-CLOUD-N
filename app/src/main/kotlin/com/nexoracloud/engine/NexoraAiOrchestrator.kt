package com.nexoracloud.engine

import org.json.JSONArray
import org.json.JSONObject

/**
 * Nexora AI Live — engine lengkap (Gemini-first).
 * Galeri + wajah gallery-wide + cloud + multi-step + voice-ready.
 */
class NexoraAiOrchestrator(
    private val config: () -> AiProviderConfig,
    private val gemini: GeminiClient,
    private val search: VisualSearchEngine,
    private val actions: AndroidFileActionEngine,
    private val persons: PersonIdentityEngine,
    private val cloud: CloudActionEngine = CloudActionEngine(),
    private val memory: ContextMemory = ContextMemory(),
    private val undo: UndoStack = UndoStack(),
    private val groups: SmartGroupEngine = SmartGroupEngine(search),
) {
    fun contextMemory() = memory
    fun undoStack() = undo
    fun personEngine() = persons
    fun cloudEngine() = cloud

    suspend fun enrollPerson(name: String, photoUri: android.net.Uri): Result<String> {
        val n = persons.enroll(name, photoUri).getOrElse { return Result.failure(it) }
        return Result.success("Sudah ingat \"$name\" ($n foto referensi). Ulangi perintahmu.")
    }

    suspend fun labelFaceCluster(clusterId: String, name: String): Result<String> {
        val n = persons.labelCluster(clusterId, name).getOrElse { return Result.failure(it) }
        return Result.success("Klaster dilabel \"$name\" ($n ref).")
    }

    suspend fun plan(command: String): Result<TaskQueue> = try {
        val tasks = if (config().cloudReady) planWithGemini(command).ifEmpty { planLocal(command) }
        else planLocal(command)
        if (tasks.isEmpty()) throw ActionError.InvalidRequest(
            "Belum paham. Contoh: cari foto Alia, hapus semua kecuali Budi, scan wajah, upload ke drive, list dropbox."
        )
        val skip = !config().requireConfirmation ||
            Regex("tanpa (konfirmasi|tanya)|langsung saja", RegexOption.IGNORE_CASE).containsMatchIn(command)
        Result.success(TaskQueue(tasks, skip, command))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
    }

    fun needsConfirmation(task: Task, queue: TaskQueue) =
        !queue.skipConfirmation && task.type in setOf(
            TaskType.DELETE, TaskType.MOVE, TaskType.CLOUD_DELETE, TaskType.CLOUD_UPLOAD
        )

    private suspend fun planWithGemini(command: String): List<Task> {
        val known = persons.knownPeopleDetailed().joinToString { it.first }.ifBlank { "(belum ada)" }
        val clouds = cloud.connectedProviders().joinToString { it.label }.ifBlank { "(belum login)" }
        val step = JSONObject().put("type", "OBJECT").put("required", JSONArray().put("type"))
            .put("properties", JSONObject()
                .put("type", enumStr(TaskType.entries.map { it.name }))
                .put("query", str("deskripsi visual"))
                .put("source_folder", str("folder lokal"))
                .put("target_folder", str("folder tujuan"))
                .put("person_name", str("nama orang"))
                .put("keep_person", str("kecuali orang ini"))
                .put("cloud_provider", str("gdrive|dropbox|s3|webdav|github|ftp"))
                .put("cloud_path", str("path cloud"))
                .put("cluster_id", str("id klaster wajah"))
                .put("exclude", JSONObject().put("type", "ARRAY").put("items", enumStr(ExcludeCondition.entries.map { it.name })))
                .put("limit", JSONObject().put("type", "INTEGER"))
                .put("reply_text", str("teks REPLY")))
        val fn = JSONObject().put("name", "submit_plan")
            .put("description", "Langkah berurutan galeri+wajah+cloud")
            .put("parameters", JSONObject().put("type", "OBJECT").put("required", JSONArray().put("steps"))
                .put("properties", JSONObject().put("steps", JSONObject().put("type", "ARRAY").put("items", step))))
        val systemPrompt = """
Kamu adalah Nexora AI Live, asisten pengelola galeri, file, wajah, dan cloud di Android. Bahasa utama: Indonesia (boleh campur istilah teknis singkat).
Orang dikenal: $known
Cloud terhubung: $clouds
Konteks terakhir: ${memory.recentSummary()}

Peran:
Kendalikan aksi NYATA lewat tools (submit_plan) — bukan hanya mengobrol.

Aturan keras:
1. Untuk aksi file/galeri/cloud/wajah → SELALU isi tools. Jangan hanya chat.
2. Cari visual → SEARCH + query.
3. "hapus semua kecuali [nama]" → DELETE + keep_person=[nama].
4. "cari foto/wajah [nama]" → FIND_PERSON + person_name=[nama].
5. Jika orang BELUM dikenal sistem, JANGAN mengarang identitas. Rencanakan FIND_PERSON atau DELETE dengan keep_person; sistem akan meminta foto referensi.
6. "scan wajah" / "siapa saja di galeri" → SCAN_UNKNOWN_FACES.
7. Label klaster → LABEL_FACE_CLUSTER dengan cluster_id + person_name.
8. Cloud (gdrive, dropbox, s3, webdav, github, ftp) → CLOUD_LIST / CLOUD_UPLOAD / CLOUD_DOWNLOAD / CLOUD_DELETE + cloud_provider + cloud_path.
9. Screenshot = source_folder Screenshots. Camera = Camera.
10. Multi-langkah = beberapa steps berurutan. Jangan menambah langkah yang tidak diminta user.
11. Jangan menghapus/memindahkan massal tanpa field yang jelas (folder, query, atau keep_person).
12. Perintah di luar domain (cuaca, resep, chat bebas) → type REPLY + reply_text singkat.
13. Bahasa natural OK: "masukan", "buatkan", "hapusin", "cariin", "silahkan".
14. Jika ragu antara SEARCH dan aksi destruktif → prioritaskan SEARCH dulu.
15. "tanpa konfirmasi" / "langsung saja" → sistem menangani flag skip konfirmasi dari teks user.
16. "undo" → UNDO.
""".trimIndent()
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", command)))))
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", JSONArray().put(fn))))
            .put("toolConfig", JSONObject().put("functionCallingConfig", JSONObject().put("mode", "ANY")))
        val parts = gemini.generate(body)
        val call = (0 until parts.length()).firstNotNullOfOrNull { parts.getJSONObject(it).optJSONObject("functionCall") }
            ?: return emptyList()
        val steps = call.optJSONObject("args")?.optJSONArray("steps") ?: return emptyList()
        return (0 until steps.length()).map { i ->
            val s = steps.getJSONObject(i)
            Task(
                type = runCatching { TaskType.valueOf(s.getString("type")) }.getOrDefault(TaskType.SEARCH),
                query = s.optString("query"),
                sourceFolder = s.optString("source_folder"),
                targetFolder = s.optString("target_folder"),
                exclude = parseEx(s.optJSONArray("exclude")),
                limit = s.optInt("limit", 0),
                replyText = s.optString("reply_text"),
                personName = s.optString("person_name"),
                cloudProvider = s.optString("cloud_provider"),
                cloudPath = s.optString("cloud_path"),
                keepPerson = s.optString("keep_person"),
                clusterId = s.optString("cluster_id"),
            )
        }
    }

    private fun planLocal(command: String): List<Task> {
        val c = command.lowercase().trim()
        Regex("(?:ingat|daftarkan|ini foto)\\s+(\\w+)").find(c)?.let {
            return listOf(Task(TaskType.ENROLL_PERSON, personName = it.groupValues[1]))
        }
        if (Regex("scan wajah|kenali wajah|siapa saja di (galeri|foto)").containsMatchIn(c)) {
            return listOf(Task(TaskType.SCAN_UNKNOWN_FACES))
        }
        Regex("(?:klaster|cluster)\\s*(\\w+)\\s*(?:ini|namanya|adalah)?\\s*(\\w+)").find(c)?.let {
            return listOf(Task(TaskType.LABEL_FACE_CLUSTER, clusterId = it.groupValues[1], personName = it.groupValues[2]))
        }
        Regex("hapus\\s+semua(?:\\s+(?:foto|gambar))?\\s+kecuali\\s+(\\w+)").find(c)?.let {
            return listOf(Task(TaskType.DELETE, keepPerson = it.groupValues[1]))
        }
        Regex("(?:cari|carikan)\\s+(?:foto|gambar|wajah)\\s+(\\w+)").find(c)?.let {
            return listOf(Task(TaskType.FIND_PERSON, personName = it.groupValues[1]))
        }
        Regex("(?:list|daftar)\\s+(?:file\\s+)?(?:di\\s+)?(drive|gdrive|dropbox|s3|webdav|github|ftp)").find(c)?.let {
            return listOf(Task(TaskType.CLOUD_LIST, cloudProvider = it.groupValues[1]))
        }
        Regex("(?:upload|unggah)\\s+(?:ke\\s+)?(drive|gdrive|dropbox|s3|webdav|github|ftp)(?:\\s+(?:folder\\s+)?([\\w/-]+))?").find(c)?.let {
            return listOf(Task(TaskType.CLOUD_UPLOAD, cloudProvider = it.groupValues[1], cloudPath = it.groupValues.getOrNull(2).orEmpty()))
        }
        if (Regex("\\bundo\\b|batalkan aksi").containsMatchIn(c)) return listOf(Task(TaskType.UNDO))
        if (Regex("ringkas|berapa foto").containsMatchIn(c)) return listOf(Task(TaskType.SUMMARIZE_GALLERY))
        Regex("(?:pindahkan|pindah|masukkan|masukan)\\s+(?:semua\\s+)?(?:folder\\s+)?([\\w-]+)\\s+ke\\s+(?:folder\\s+)?([\\w-]+)")
            .find(c)?.let {
                val t = mutableListOf<Task>()
                if (Regex("buat|silahkan|silakan").containsMatchIn(c)) t += Task(TaskType.CREATE_FOLDER, targetFolder = it.groupValues[2])
                t += Task(TaskType.MOVE, sourceFolder = norm(it.groupValues[1]), targetFolder = it.groupValues[2])
                return t
            }
        Regex("(?:buat(?:kan)?|bikin)\\s+folder\\s+([\\w-]+)").find(c)?.let {
            return listOf(Task(TaskType.CREATE_FOLDER, targetFolder = it.groupValues[1]))
        }
        Regex("hapus\\s+semua\\s+screenshot(?:\\s+kecuali\\s+(.+))?").find(c)?.let {
            return listOf(Task(TaskType.DELETE, sourceFolder = "Screenshots", exclude = parseExText(it.groupValues.getOrNull(1).orEmpty())))
        }
        Regex("(?:cari|carikan|temukan)\\s+(?:semua\\s+)?(?:foto|gambar)?\\s*(.+)").find(c)?.let {
            if (it.groupValues[1].isNotBlank()) return listOf(Task(TaskType.SEARCH, query = it.groupValues[1].trim()))
        }
        if (Regex("duplikat").containsMatchIn(c)) return listOf(Task(TaskType.FIND_DUPLICATES))
        if (Regex("buram|blur").containsMatchIn(c)) return listOf(Task(TaskType.FIND_BLURRY))
        if (Regex("kelompokkan|grupkan").containsMatchIn(c)) {
            return listOf(when {
                Regex("wajah").containsMatchIn(c) -> Task(TaskType.GROUP_BY_FACE)
                Regex("tanggal").containsMatchIn(c) -> Task(TaskType.GROUP_BY_DATE)
                else -> Task(TaskType.GROUP_BY_VISUAL)
            })
        }
        return emptyList()
    }

    private fun norm(n: String) = if (n in listOf("screenshot", "screenshots", "tangkapan")) "Screenshots" else n
    private fun parseEx(a: JSONArray?) = if (a == null) emptySet() else (0 until a.length()).mapNotNull {
        runCatching { ExcludeCondition.valueOf(a.getString(it)) }.getOrNull()
    }.toSet()
    private fun parseExText(t: String): Set<ExcludeCondition> {
        if (t.isBlank()) return emptySet()
        val s = mutableSetOf<ExcludeCondition>()
        if (Regex("password|sandi|pin").containsMatchIn(t)) s += ExcludeCondition.PASSWORD
        if (Regex("struk|transfer|receipt").containsMatchIn(t)) s += ExcludeCondition.RECEIPT
        if (Regex("\\bqr\\b").containsMatchIn(t)) s += ExcludeCondition.QR
        if (Regex("wajah|face").containsMatchIn(t)) s += ExcludeCondition.FACE
        return s
    }

    suspend fun preview(task: Task, onProgress: (EngineProgress) -> Unit = {}): Result<ActionPreview> {
        return try {
        when (task.type) {
            TaskType.REPLY -> return Result.success(ActionPreview(task, emptyList(), reason = task.replyText))
            TaskType.CREATE_FOLDER -> return Result.success(ActionPreview(task, emptyList(), reason = "Buat ${task.targetFolder}"))
            TaskType.ENROLL_PERSON -> {
                val look = persons.lookup(task.personName)
                val msg = when (look) {
                    is PersonLookup.Known -> "\"${look.name}\" sudah dikenal (${look.refCount} ref). Kirim foto tambahan OK."
                    is PersonLookup.NeedReference -> look.message
                }
                return Result.success(ActionPreview(task, emptyList(), reason = msg))
            }
            TaskType.LABEL_FACE_CLUSTER ->
                return Result.success(ActionPreview(task, emptyList(), reason = "Label klaster ${task.clusterId} → ${task.personName}"))
            TaskType.CLOUD_LIST ->
                return Result.success(ActionPreview(task, emptyList(), reason = "List cloud ${task.cloudProvider}"))
            TaskType.CLOUD_DOWNLOAD ->
                return Result.success(ActionPreview(task, emptyList(), reason = "Unduh dari cloud ${task.cloudProvider}"))
            else -> Unit
        }

        val all = actions.allMedia().getOrThrow()
        var files = emptyList<MediaFile>()
        var reason = ""
        var skipped = 0
        var visualGroups = emptyList<VisualGroup>()
        var faceClusters = emptyList<FaceCluster>()

        when (task.type) {
            TaskType.SCAN_UNKNOWN_FACES -> {
                faceClusters = persons.scanUnknownFaces(all, onProgress = onProgress).getOrThrow()
                files = all.filter { it.id in faceClusters.flatMap { c -> c.mediaIds }.toSet() }
                reason = "${faceClusters.size} klaster wajah belum bernama"
            }
            TaskType.FIND_PERSON -> {
                val name = task.personName.ifBlank { task.query }
                when (val look = persons.lookup(name)) {
                    is PersonLookup.NeedReference ->
                        return Result.failure(ActionError.PersonUnknown(look.name, look.message))
                    is PersonLookup.Known -> {
                        val m = persons.findPerson(name, all, onProgress).getOrThrow()
                        files = m.map { it.file }
                        reason = "Foto ${look.name}: ${files.size}"
                    }
                }
            }
            TaskType.DELETE, TaskType.MOVE, TaskType.COPY, TaskType.SEARCH, TaskType.CLOUD_UPLOAD -> {
                if (task.keepPerson.isNotBlank()) {
                    when (val look = persons.lookup(task.keepPerson)) {
                        is PersonLookup.NeedReference ->
                            return Result.failure(ActionError.PersonUnknown(look.name, look.message))
                        is PersonLookup.Known -> {
                            val keep = persons.findPerson(task.keepPerson, all, onProgress).getOrThrow().map { it.file.id }.toSet()
                            var pool = if (task.sourceFolder.isBlank()) all else all.filter { it.folder.equals(task.sourceFolder, true) }
                            if (task.query.isNotBlank()) {
                                val r = search.search(task.query, pool).getOrThrow()
                                pool = r.hits.map { it.file }
                                skipped = r.skipped
                            }
                            files = pool.filter { it.id !in keep }
                            reason = "Semua kecuali ${look.name} (${keep.size} dilindungi)"
                        }
                    }
                } else {
                    var pool = if (task.sourceFolder.isBlank()) all else all.filter { it.folder.equals(task.sourceFolder, true) }
                    reason = task.sourceFolder.ifBlank { "Semua media" }
                    if (task.query.isNotBlank()) {
                        val r = search.search(task.query, pool).getOrThrow()
                        pool = r.hits.map { it.file }
                        skipped = r.skipped
                        reason = "Cocok: ${task.query}"
                    }
                    files = pool
                }
                if (task.limit > 0) files = files.take(task.limit)
            }
            TaskType.FIND_DUPLICATES, TaskType.FIND_BLURRY -> {
                val report = actions.findDuplicatesAndBlurry().getOrThrow()
                files = if (task.type == TaskType.FIND_DUPLICATES) report.duplicates.flatMap { it.drop(1) } else report.blurry
                reason = task.type.name
            }
            TaskType.GROUP_BY_VISUAL -> {
                visualGroups = groups.groupByVisualLabel(all, onProgress)
                files = visualGroups.flatMap { it.files }
                reason = "${visualGroups.size} grup"
            }
            TaskType.GROUP_BY_DATE -> {
                visualGroups = groups.groupByDate(all)
                files = visualGroups.flatMap { it.files }
                reason = "${visualGroups.size} grup tanggal"
            }
            TaskType.GROUP_BY_FACE -> {
                visualGroups = groups.groupByFacePresence(all)
                files = visualGroups.flatMap { it.files }
                reason = visualGroups.joinToString { it.label }
            }
            TaskType.SUMMARIZE_GALLERY -> {
                files = all
                reason = "Ringkasan"
            }
            TaskType.UNDO -> {
                files = undo.latest()?.files.orEmpty()
                reason = "Undo"
            }
            else -> reason = task.type.name
        }

        val protected = mutableMapOf<MediaFile, String>()
        if (task.exclude.isNotEmpty()) {
            for (f in files) {
                val i = search.index(f) ?: continue
                val why = when {
                    ExcludeCondition.PASSWORD in task.exclude &&
                        SensitiveClassifier.classify(i.ocr).level != Sensitivity.AMAN -> "Rahasia"
                    ExcludeCondition.RECEIPT in task.exclude &&
                        Regex("struk|transfer|receipt", RegexOption.IGNORE_CASE).containsMatchIn(i.ocr) -> "Struk"
                    ExcludeCondition.QR in task.exclude && i.hasQr -> "QR"
                    ExcludeCondition.FACE in task.exclude && i.faces > 0 -> "Wajah"
                    else -> null
                }
                if (why != null) protected[f] = why
            }
            search.flush()
        }

        val preview = ActionPreview(
            task, files.filterNot { it in protected }, protected, skipped, reason,
            groups = visualGroups, faceClusters = faceClusters,
        )
        memory.recordPreview(preview)
        Result.success(preview)
    } catch (e: ActionError.PersonUnknown) {
        Result.failure(e)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun execute(
        preview: ActionPreview,
        approved: Set<Long> = preview.files.map { it.id }.toSet(),
        onProgress: (EngineProgress) -> Unit = {},
    ): Result<ActionOutcome> {
        val t = preview.task
        val files = preview.files.filter { it.id in approved }

        when (t.type) {
            TaskType.REPLY, TaskType.ENROLL_PERSON ->
                return Result.success(ActionOutcome(message = preview.reason, needPersonPhoto = t.personName.ifBlank { null }))
            TaskType.LABEL_FACE_CLUSTER -> {
                val msg = labelFaceCluster(t.clusterId, t.personName).getOrElse { return Result.failure(it) }
                return Result.success(ActionOutcome(message = msg))
            }
            TaskType.CREATE_FOLDER -> return actions.createFolder(t.targetFolder)
            TaskType.SCAN_UNKNOWN_FACES ->
                return Result.success(
                    ActionOutcome(
                        preview.files,
                        message = preview.reason,
                        unknownFaceClusters = preview.faceClusters,
                    )
                )
            TaskType.CLOUD_LIST -> {
                val listed = cloud.list(t.cloudProvider, t.cloudPath).getOrElse { return Result.failure(it) }
                return Result.success(ActionOutcome(message = "${listed.size} file", cloudFiles = listed))
            }
            TaskType.CLOUD_UPLOAD -> {
                if (files.isEmpty()) return Result.success(ActionOutcome(message = "Tidak ada file"))
                return cloud.upload(t.cloudProvider.ifBlank { "gdrive" }, files, t.cloudPath)
            }
            TaskType.CLOUD_DOWNLOAD -> {
                val listed = cloud.list(t.cloudProvider, t.cloudPath).getOrElse { return Result.failure(it) }
                val targets = if (t.query.isBlank()) listed else listed.filter {
                    it.name.contains(t.query, true) || it.path.contains(t.query, true)
                }
                return cloud.download(t.cloudProvider, targets, t.targetFolder.ifBlank { "NexoraDownloads" })
            }
            TaskType.CLOUD_DELETE -> {
                val listed = cloud.list(t.cloudProvider, t.cloudPath).getOrElse { return Result.failure(it) }
                val targets = if (t.query.isBlank()) listed else listed.filter {
                    it.name.contains(t.query, true) || it.path.contains(t.query, true)
                }
                return cloud.delete(t.cloudProvider, targets)
            }
            TaskType.UNDO -> {
                val e = undo.latest() ?: return Result.success(ActionOutcome(message = "Tidak ada undo"))
                return if (e.type == TaskType.MOVE) {
                    actions.move(e.files, e.fromFolder).also { undo.pop(e.token) }
                } else Result.success(ActionOutcome(message = "Undo ${e.type}"))
            }
            TaskType.SUMMARIZE_GALLERY -> {
                val all = actions.allMedia().getOrElse { return Result.failure(it) }
                val images = all.count { it.isImage }
                val videos = all.count { it.isVideo }
                val top = all.groupingBy { it.folder }.eachCount().entries.sortedByDescending { it.value }.take(8).map { it.key to it.value }
                return Result.success(
                    ActionOutcome(
                        message = "$images foto, $videos video, ${all.sumOf { it.size } / 1_000_000} MB",
                        summary = GallerySummary(
                            images, videos, all.sumOf { it.size }, top,
                            knownPeople = persons.knownPeopleDetailed().map { it.first },
                        ),
                    )
                )
            }
            TaskType.SEARCH, TaskType.FIND_PERSON, TaskType.FIND_DUPLICATES, TaskType.FIND_BLURRY,
            TaskType.GROUP_BY_VISUAL, TaskType.GROUP_BY_DATE, TaskType.GROUP_BY_FACE ->
                return Result.success(ActionOutcome(files, message = "${files.size} — ${preview.reason}", groups = preview.groups))
            else -> Unit
        }

        if (files.isEmpty()) return Result.success(ActionOutcome(message = "Tidak ada file diproses"))
        onProgress(EngineProgress("Eksekusi ${t.type}", 0, files.size))
        val result = when (t.type) {
            TaskType.MOVE -> actions.move(files, t.targetFolder)
            TaskType.COPY -> actions.copyFiles(files.map { it.id }, t.targetFolder)
            TaskType.DELETE -> actions.deleteFiles(files.map { it.id }, false)
            else -> Result.failure(ActionError.InvalidRequest("${t.type}"))
        }
        result.getOrNull()?.let { out ->
            if (out.succeeded.isNotEmpty() && config().enableUndo) {
                val token = undo.push(t.type, out.succeeded, t.sourceFolder, t.targetFolder, preview.reason)
                return Result.success(out.copy(undoToken = token))
            }
        }
        return result
    }

    suspend fun runCommand(
        command: String,
        autoConfirm: Boolean = false,
        onProgress: (EngineProgress) -> Unit = {},
        onPreview: suspend (ActionPreview) -> Set<Long>? = { it.files.map { f -> f.id }.toSet() },
        onNeedPersonPhoto: suspend (name: String, message: String) -> Unit = { _, _ -> },
    ): Result<List<ActionOutcome>> {
        val queue = plan(command).getOrElse { return Result.failure(it) }
        val outcomes = mutableListOf<ActionOutcome>()
        for (task in queue.tasks) {
            val preview = preview(task, onProgress).getOrElse { err ->
                if (err is ActionError.PersonUnknown) {
                    onNeedPersonPhoto(err.personName, err.message ?: "")
                    return Result.success(listOf(ActionOutcome(message = err.message ?: "", needPersonPhoto = err.personName)))
                }
                return Result.failure(err)
            }
            val approved = when {
                task.type in setOf(
                    TaskType.REPLY, TaskType.CREATE_FOLDER, TaskType.ENROLL_PERSON,
                    TaskType.CLOUD_LIST, TaskType.CLOUD_DOWNLOAD, TaskType.LABEL_FACE_CLUSTER, TaskType.SCAN_UNKNOWN_FACES,
                ) -> emptySet()
                autoConfirm || !needsConfirmation(task, queue) -> preview.files.map { it.id }.toSet()
                else -> onPreview(preview) ?: break
            }
            val out = execute(preview, approved, onProgress).getOrElse { return Result.failure(it) }
            outcomes += out
            memory.record(command, queue, preview)
            if (out.needPersonPhoto != null) break
            if (out.failed.isNotEmpty() && out.succeeded.isEmpty()) break
        }
        return Result.success(outcomes)
    }

    private fun str(d: String) = JSONObject().put("type", "STRING").put("description", d)
    private fun enumStr(v: List<String>) = JSONObject().put("type", "STRING").put("enum", JSONArray(v))
}
