package com.dparadox.vaultx.data.files

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.dparadox.vaultx.CrashLog
import com.dparadox.vaultx.data.db.OpLogDao
import com.dparadox.vaultx.data.db.OperationLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** A Vault X project folder (decoded APK, smali tree, backup, rebuilt output). */
data class VxProject(
    val dir: File,
    val kind: String, // Decoded / Smali / Backup / Output
    val modifiedAt: Long,
    val sizeBytes: Long,
    val fileCount: Int,
    val originalApk: File?
)

data class DiagItem(val label: String, val value: String, val ok: Boolean)

/**
 * Project management, backup/recovery, global search and diagnostics
 * (Features 7, 9, 11, 12). Everything is bounded so a 4 GB phone stays
 * responsive, and original APK files are never modified or deleted here.
 */
object Workspace {
    private fun downloadDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    fun projectsRoot(): File = File(downloadDir(), "VaultX_Projects")
    fun backupsRoot(): File = File(downloadDir(), "VaultX_Backups")

    private fun boundedStats(dir: File, cap: Int = 4000): Pair<Long, Int> {
        var bytes = 0L; var count = 0
        val stack = ArrayDeque<File>(); stack.add(dir)
        while (stack.isNotEmpty() && count < cap) {
            val f = stack.removeLast()
            val kids = runCatching { f.listFiles() }.getOrNull() ?: continue
            for (k in kids) {
                if (count >= cap) break
                if (k.isDirectory) stack.add(k) else { count++; bytes += k.length() }
            }
        }
        return bytes to count
    }

    /** Recent projects from the known Vault X folders, newest first. */
    fun scanProjects(limit: Int = 60): List<VxProject> {
        val out = mutableListOf<VxProject>()
        val roots = listOf(
            File(downloadDir(), "VaultX_Decoded") to "Decoded",
            File(downloadDir(), "VaultX_Smali") to "Smali",
            projectsRoot() to "Project",
            backupsRoot() to "Backup"
        )
        for ((root, kind) in roots) {
            val kids = runCatching { root.listFiles() }.getOrNull() ?: continue
            for (k in kids) {
                if (k.isDirectory) {
                    val (bytes, count) = boundedStats(k)
                    // Original APK is kept separate: look for a sibling <name>.apk, never inside the project.
                    val sibling = File(downloadDir(), k.name + ".apk").takeIf { it.isFile }
                    out += VxProject(k, kind, k.lastModified(), bytes, count, sibling)
                } else if (kind == "Backup" && k.extension.equals("zip", true)) {
                    out += VxProject(k, kind, k.lastModified(), k.length(), 1, null)
                }
            }
        }
        // Rebuilt outputs beside decoded projects.
        runCatching { File(downloadDir(), "VaultX_Decoded").listFiles() }.getOrNull()
            ?.filter { it.isFile && it.extension.equals("apk", true) }
            ?.forEach { out += VxProject(it, "Output", it.lastModified(), it.length(), 1, null) }
        return out.sortedByDescending { it.modifiedAt }.take(limit)
    }

    /** Zip a project folder into Download/VaultX_Backups. Returns the zip file. */
    fun backupProject(project: File, onProgress: (String) -> Unit = {}): File {
        require(project.isDirectory) { "Project folder not found" }
        val root = backupsRoot().apply { mkdirs() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        val out = FileOps.unique(root, "${project.name}-backup-$stamp.zip")
        val tmp = File(root, out.name + ".part")
        var entries = 0
        try {
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                val stack = ArrayDeque<File>(); stack.add(project)
                while (stack.isNotEmpty()) {
                    val dir = stack.removeLast()
                    val kids = dir.listFiles() ?: continue
                    for (k in kids) {
                        if (k.isDirectory) { stack.add(k); continue }
                        require(++entries <= 20_000) { "Project has too many files to back up" }
                        val rel = k.relativeTo(project).path.replace(File.separatorChar, '/')
                        zip.putNextEntry(ZipEntry(rel))
                        k.inputStream().buffered().use { it.copyTo(zip) }
                        zip.closeEntry()
                        if (entries % 200 == 0) onProgress("Backed up $entries files…")
                    }
                }
            }
            check(tmp.renameTo(out)) { "Could not finish the backup file" }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        onProgress("Backup saved: ${out.name}")
        return out
    }

    /** Restore a backup zip into a NEW folder (never overwrites an existing project). Zip-slip safe. */
    fun restoreBackup(zip: File, onProgress: (String) -> Unit = {}): File {
        require(zip.isFile) { "Backup file not found" }
        val base = zip.nameWithoutExtension.removeSuffix("-backup").substringBefore("-backup")
        val destRoot = projectsRoot().apply { mkdirs() }
        var dest = File(destRoot, base.ifBlank { "Restored project" })
        var n = 2
        while (dest.exists()) { dest = File(destRoot, "${base.ifBlank { "Restored project" }} ($n)"); n++ }
        dest.mkdirs()
        val canonicalRoot = dest.canonicalFile
        var entries = 0; var total = 0L
        try {
            ZipFile(zip).use { z ->
                val en = z.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    require(++entries <= 20_000) { "Backup has too many entries" }
                    val target = File(dest, e.name).canonicalFile
                    require(target.path.startsWith(canonicalRoot.path + File.separator)) {
                        "Backup contains an unsafe path and was not restored"
                    }
                    if (e.isDirectory) { target.mkdirs(); continue }
                    target.parentFile?.mkdirs()
                    z.getInputStream(e).buffered().use { input ->
                        target.outputStream().buffered().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                total += read
                                require(total <= 3_000_000_000L) { "Backup is too large to restore" }
                                output.write(buf, 0, read)
                            }
                        }
                    }
                    if (entries % 200 == 0) onProgress("Restored $entries files…")
                }
            }
        } catch (e: Exception) {
            // Keep the partial folder for inspection but say so honestly via the thrown message.
            throw IllegalStateException("Restore stopped (${e.message ?: "error"}). Partial folder kept at ${dest.path}")
        }
        onProgress("Restored to ${dest.name}")
        return dest
    }

    /** Interrupted-operation leftovers (.part/.tmp) in Vault X folders, for recovery. */
    fun recoveryLeftovers(): List<File> {
        val roots = listOf(backupsRoot(), File(downloadDir(), "VaultX_Decoded"), projectsRoot())
        val out = mutableListOf<File>()
        for (root in roots) {
            runCatching { root.listFiles() }.getOrNull()
                ?.filter { it.isFile && (it.name.endsWith(".part") || it.name.endsWith(".tmp")) }
                ?.let { out += it }
        }
        return out.sortedByDescending { it.lastModified() }
    }

    /** Bounded global search over storage, projects and recents. Name match only, no content read. */
    fun globalSearch(query: String, recents: List<File>, limit: Int = 120): List<File> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        val seen = linkedSetOf<String>()
        val out = mutableListOf<File>()
        fun add(f: File) { if (seen.add(f.path) && out.size < limit) out += f }
        recents.filter { it.name.lowercase().contains(q) }.forEach(::add)
        scanProjects(40).map { it.dir }.filter { it.name.lowercase().contains(q) }.forEach(::add)
        val root = Environment.getExternalStorageDirectory()
        // Breadth-first, depth and visit caps keep this fast on a small phone.
        val queue = ArrayDeque<Pair<File, Int>>(); queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && out.size < limit && visited < 6000) {
            val (dir, depth) = queue.removeFirst()
            val kids = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (k in kids) {
                visited++
                if (k.name.lowercase().contains(q)) add(k)
                if (k.isDirectory && depth < 4 && !k.name.startsWith(".")) queue.add(k to depth + 1)
                if (out.size >= limit || visited >= 6000) break
            }
        }
        return out
    }

    /** Readable diagnostics; no file contents, tokens or paths beyond Vault X folders. */
    fun diagnostics(ctx: Context): List<DiagItem> {
        val items = mutableListOf<DiagItem>()
        val allFiles = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else true
        items += DiagItem("All-files access", if (allFiles) "Granted" else "Not granted — file tools are limited", allFiles)
        val stat = runCatching { StatFs(Environment.getExternalStorageDirectory().path) }.getOrNull()
        if (stat != null) {
            val free = stat.availableBytes
            items += DiagItem("Free storage", FileOps.formatSize(free), free > 200L * 1024 * 1024)
        }
        val rt = Runtime.getRuntime()
        items += DiagItem(
            "App memory",
            "${FileOps.formatSize(rt.totalMemory() - rt.freeMemory())} used of ${FileOps.formatSize(rt.maxMemory())}",
            true
        )
        items += DiagItem("Android", "API ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})", true)
        for ((label, dir) in listOf(
            "Decoded projects" to File(downloadDir(), "VaultX_Decoded"),
            "Smali projects" to File(downloadDir(), "VaultX_Smali"),
            "Backups" to backupsRoot()
        )) {
            val exists = dir.isDirectory
            items += DiagItem(label, if (exists) "Folder ready" else "Not created yet", true)
        }
        val leftovers = recoveryLeftovers()
        items += DiagItem(
            "Interrupted operations",
            if (leftovers.isEmpty()) "None found" else "${leftovers.size} partial file(s) — see Recovery",
            leftovers.isEmpty()
        )
        val crash = runCatching { CrashLog.read(ctx) }.getOrNull()
        items += DiagItem("Last crash log", if (crash.isNullOrBlank()) "None recorded" else "Recorded (secrets redacted)", crash.isNullOrBlank())
        return items
    }

    /** Friendly message for common failures; never echoes file contents. */
    fun friendlyError(e: Throwable): String = when {
        e is CancellationException -> "Cancelled"
        e is SecurityException -> "Permission denied. Check All-files access in Settings."
        e is java.util.zip.ZipException -> "This file is not a valid APK/ZIP archive, or it is corrupted."
        e is java.io.FileNotFoundException -> "File not found — it may have been moved or deleted."
        e is java.io.IOException && (e.message?.contains("No space", true) == true) ->
            "Not enough free storage for this operation."
        else -> e.message?.take(300)?.ifBlank { null } ?: "Operation failed"
    }
}

enum class OpStatus { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

data class QueuedOp(
    val id: Long,
    val title: String,
    val status: OpStatus,
    val detail: String = "",
    val path: String = ""
)

/**
 * Real sequential operation queue (Feature 10): jobs run one at a time on IO,
 * can be cancelled while queued/running, and failed jobs can be retried.
 * Finished jobs are persisted to the operation log (Feature 8).
 */
class OperationQueue(
    private val scope: CoroutineScope,
    private val dao: OpLogDao
) {
    private val _ops = MutableStateFlow<List<QueuedOp>>(emptyList())
    val ops: StateFlow<List<QueuedOp>> = _ops.asStateFlow()
    private val jobs = mutableMapOf<Long, Job>()
    private val actions = mutableMapOf<Long, suspend (report: (String) -> Unit) -> String>()
    private var nextId = 1L
    private var running = false

    fun enqueue(title: String, path: String = "", action: suspend (report: (String) -> Unit) -> String): Long {
        val id = nextId++
        actions[id] = action
        _ops.update { it + QueuedOp(id, title, OpStatus.QUEUED, path = path) }
        pump()
        return id
    }

    fun cancel(id: Long) {
        jobs[id]?.cancel()
        _ops.update { list ->
            list.map { if (it.id == id && (it.status == OpStatus.QUEUED || it.status == OpStatus.RUNNING))
                it.copy(status = OpStatus.CANCELLED, detail = "Cancelled") else it }
        }
        persist(id)
        pump()
    }

    fun retry(id: Long) {
        val op = _ops.value.firstOrNull { it.id == id } ?: return
        if (op.status != OpStatus.FAILED && op.status != OpStatus.CANCELLED) return
        _ops.update { list -> list.map { if (it.id == id) it.copy(status = OpStatus.QUEUED, detail = "") else it } }
        pump()
    }

    fun clearFinished() {
        _ops.update { list -> list.filter { it.status == OpStatus.QUEUED || it.status == OpStatus.RUNNING } }
    }

    private fun persist(id: Long) {
        val op = _ops.value.firstOrNull { it.id == id } ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                dao.insert(OperationLog(kind = "queue", title = op.title, detail = op.detail.take(300),
                    status = op.status.name.lowercase(), path = op.path, at = System.currentTimeMillis()))
                dao.prune()
            }
        }
    }

    private fun pump() {
        if (running) return
        val next = _ops.value.firstOrNull { it.status == OpStatus.QUEUED } ?: return
        running = true
        _ops.update { list -> list.map { if (it.id == next.id) it.copy(status = OpStatus.RUNNING) else it } }
        val action = actions[next.id]
        jobs[next.id] = scope.launch(Dispatchers.IO) {
            try {
                val result = action?.invoke { msg ->
                    _ops.update { list -> list.map { if (it.id == next.id) it.copy(detail = msg) else it } }
                } ?: "Done"
                _ops.update { list -> list.map { if (it.id == next.id) it.copy(status = OpStatus.DONE, detail = result) else it } }
            } catch (e: CancellationException) {
                _ops.update { list -> list.map { if (it.id == next.id) it.copy(status = OpStatus.CANCELLED, detail = "Cancelled") else it } }
            } catch (e: Exception) {
                _ops.update { list -> list.map { if (it.id == next.id) it.copy(status = OpStatus.FAILED, detail = Workspace.friendlyError(e)) else it } }
            } finally {
                running = false
                persist(next.id)
                withContext(Dispatchers.Main) { pump() }
            }
        }
    }
}
