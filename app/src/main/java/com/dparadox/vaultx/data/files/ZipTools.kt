package com.dparadox.vaultx.data.files

import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Read/modify ZIP archives without extracting everything. Paths inside a zip
 * use "/" and folders end with "/".
 *
 * Every rewrite (add / replace / delete / rename) is done by writing a new
 * archive to a temp file in the same folder, copying the original to a
 * ".bak" backup next to it, then atomically moving the temp over the
 * original. The original is never touched until the new archive is complete.
 *
 * Password archives: the bundled commons-compress library has no ZIP
 * encryption/decryption support, so encrypted entries can be detected but
 * not opened, created or rewritten. Rewrites refuse archives that contain
 * encrypted entries instead of corrupting them.
 */
object ZipTools {
    data class ZEntry(
        val name: String,
        val isDir: Boolean,
        val size: Long,
        val time: Long,
        val compressedSize: Long = -1L,
        val crc: Long = -1L,
        val method: Int = -1,
        val comment: String? = null
    )

    /** One row of the virtual folder view. [path] has no trailing slash. */
    data class Node(val path: String, val name: String, val isDir: Boolean, val size: Long, val time: Long)

    data class IntegrityReport(
        val entries: Int,
        val filesChecked: Int,
        val bytesChecked: Long,
        val encryptedEntries: Int,
        /** Human-readable failures, capped; empty means the archive is sound. */
        val failures: List<String>
    ) {
        val ok: Boolean get() = failures.isEmpty() && encryptedEntries == 0
    }

    private const val MAX_ENTRIES = 50_000
    private const val MAX_ADD_FILES = 1_000

    fun list(zip: File): List<ZEntry> = ZipFile(zip).use { z ->
        z.entries().toList().map {
            ZEntry(it.name, it.isDirectory, it.size, it.time, it.compressedSize, it.crc, it.method, it.comment)
        }
    }

    /** Direct children of [dir] ("" = zip root), folders first. Folders that only exist implicitly are included. */
    fun children(all: List<ZEntry>, dir: String): List<Node> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        val dirs = LinkedHashMap<String, Node>()
        val files = ArrayList<Node>()
        for (e in all) {
            if (!e.name.startsWith(prefix) || e.name == prefix) continue
            val rest = e.name.removePrefix(prefix)
            val slash = rest.indexOf('/')
            if (slash >= 0) {
                val n = rest.substring(0, slash)
                if (n.isNotEmpty()) dirs.putIfAbsent(n, Node(prefix + n, n, true, 0, e.time))
            } else if (!e.isDir) files += Node(prefix + rest, rest, false, e.size, e.time)
        }
        // A zip may contain duplicate names, or a file and a folder with the same path; the list needs unique keys.
        val seen = HashSet<String>()
        return (dirs.values.sortedBy { it.name.lowercase() } + files.sortedBy { it.name.lowercase() }).filter { seen.add(it.path) }
    }

    private fun matches(entry: String, sel: String) = entry == sel || entry == "$sel/" || entry.startsWith("$sel/")

    private fun safe(dest: File, rel: String): File {
        val t = File(dest, rel)
        val root = dest.canonicalPath
        require(t.canonicalPath == root || t.canonicalPath.startsWith(root + File.separator)) { "Unsafe path in archive" }
        return t
    }

    /**
     * Copies the selected files/folders out of the zip into [dest]. Each selected item keeps its own name
     * (renamed with " (1)" etc. if it already exists). Returns the number of files written.
     */
    fun extractSelected(zip: File, selected: Collection<String>, dest: File): Int {
        dest.mkdirs()
        var count = 0
        var written = 0L
        val cap = dest.usableSpace.coerceAtLeast(0L)
        val tops = selected.associateWith { sel -> FileOps.unique(dest, sel.substringAfterLast('/')).name }
        ZipFile(zip).use { z ->
            for (e in z.entries().toList()) {
                val sel = selected.firstOrNull { matches(e.name, it) } ?: continue
                val parent = sel.substringBeforeLast('/', "")
                val rel = (if (parent.isEmpty()) e.name else e.name.removePrefix("$parent/"))
                val newRel = tops[sel]!! + rel.removePrefix(sel.substringAfterLast('/'))
                val t = safe(dest, newRel)
                if (e.isDirectory) t.mkdirs() else {
                    require(count < 20_000) { "Archive has too many entries" }
                    t.parentFile?.mkdirs()
                    z.getInputStream(e).use { i ->
                        t.outputStream().use { o ->
                            val buf = ByteArray(65536)
                            while (true) {
                                val r = i.read(buf); if (r < 0) break
                                written += r
                                require(written <= cap) { "Archive expands beyond the free space on this device" }
                                o.write(buf, 0, r)
                            }
                        }
                    }
                    count++
                }
            }
        }
        return count
    }

    /**
     * Count of entries that use ZIP encryption, detected from the local file
     * headers via commons-compress (java.util.zip does not expose the flag).
     * Such entries cannot be read or created here: commons-compress has no
     * ZIP password support.
     */
    fun encryptedEntryCount(zip: File): Int {
        var count = 0
        var seen = 0
        ZipArchiveInputStream(FileInputStream(zip).buffered()).use { input ->
            while (true) {
                val e = input.nextZipEntry ?: break
                if (++seen > MAX_ENTRIES) break
                if (e.generalPurposeBit?.usesEncryption() == true) count++
            }
        }
        return count
    }

    /**
     * Reads every entry fully and verifies its CRC-32 against the value stored
     * in the archive. Streaming, so memory stays flat on big archives.
     */
    fun testIntegrity(zip: File): IntegrityReport {
        val failures = ArrayList<String>()
        var entries = 0
        var filesChecked = 0
        var bytesChecked = 0L
        val encrypted = runCatching { encryptedEntryCount(zip) }.getOrDefault(0)
        ZipFile(zip).use { z ->
            for (e in z.entries().toList()) {
                entries++
                if (entries > MAX_ENTRIES) {
                    failures += "Stopped after $MAX_ENTRIES entries (safety cap)."
                    break
                }
                if (e.isDirectory) continue
                try {
                    val crc = CRC32()
                    z.getInputStream(e).use { input ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val r = input.read(buf)
                            if (r < 0) break
                            crc.update(buf, 0, r)
                            bytesChecked += r
                        }
                    }
                    filesChecked++
                    if (e.crc != -1L && crc.value != e.crc && failures.size < 50) {
                        failures += "${e.name}: CRC mismatch (stored ${e.crc.toString(16)}, computed ${crc.value.toString(16)})"
                    }
                } catch (ex: Exception) {
                    if (failures.size < 50) failures += "${e.name}: ${ex.message ?: ex.javaClass.simpleName}"
                }
            }
        }
        if (encrypted > 0) {
            failures += "$encrypted entr${if (encrypted == 1) "y is" else "ies are"} password-encrypted; " +
                "the bundled library cannot decrypt ZIP passwords, so those entries were not verified."
        }
        return IntegrityReport(entries, filesChecked, bytesChecked, encrypted, failures)
    }

    /**
     * Core rewrite: copies kept entries (preserving time, comment, extra field
     * and STORED method where present), then applies [additions]
     * (entry name to source file). Writes to a temp file, backs the original
     * up to "<name>.bak", then atomically replaces it.
     */
    private fun rewrite(
        zip: File,
        drop: (String) -> Boolean,
        rename: (String) -> String?,
        additions: List<Pair<String, File>> = emptyList()
    ) {
        require(zip.isFile) { "Not a file: ${zip.name}" }
        require(encryptedEntryCount(zip) == 0) {
            "This archive has password-encrypted entries. The bundled library cannot " +
                "decrypt ZIP passwords, so the archive was left untouched."
        }
        val parent = zip.parentFile ?: File(".")
        val tmp = File(parent, zip.name + ".tmp-" + System.currentTimeMillis())
        try {
            ZipFile(zip).use { z ->
                ZipOutputStream(tmp.outputStream().buffered()).use { out ->
                    z.comment?.let { out.setComment(it) }
                    val seen = HashSet<String>()
                    for (e in z.entries().toList()) {
                        if (drop(e.name)) continue
                        val newName = rename(e.name) ?: e.name
                        require(seen.add(newName)) { "Duplicate name in zip: $newName" }
                        val ne = ZipEntry(newName)
                        ne.time = e.time
                        e.comment?.let { ne.comment = it }
                        e.extra?.let { ne.extra = it }
                        if (e.method == ZipEntry.STORED) {
                            ne.method = ZipEntry.STORED; ne.size = e.size; ne.compressedSize = e.size; ne.crc = e.crc
                        }
                        out.putNextEntry(ne)
                        if (!e.isDirectory) z.getInputStream(e).use { it.copyTo(out) }
                        out.closeEntry()
                    }
                    for ((name, source) in additions) {
                        require(seen.add(name)) { "\"${name.substringAfterLast('/')}\" already exists in the archive" }
                        val ne = ZipEntry(name)
                        ne.time = source.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
                        out.putNextEntry(ne)
                        source.inputStream().buffered().use { it.copyTo(out) }
                        out.closeEntry()
                    }
                }
            }
            // Backup first, then atomic replace. An older .bak is never
            // overwritten: it gets a timestamped sibling instead.
            var backup = File(parent, zip.name + ".bak")
            if (backup.exists()) {
                backup = File(parent, zip.name + "." + System.currentTimeMillis() + ".bak")
            }
            zip.copyTo(backup, overwrite = false)
            try {
                Files.move(tmp.toPath(), zip.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (ex: Exception) {
                // Some filesystems refuse ATOMIC_MOVE; fall back to plain replace.
                Files.move(tmp.toPath(), zip.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** Renames a file or folder inside the zip. [newName] is only the last part, no slashes. */
    fun rename(zip: File, path: String, newName: String) {
        require(newName.isNotBlank() && !newName.contains('/')) { "Invalid name" }
        val parent = path.substringBeforeLast('/', "")
        val newPath = if (parent.isEmpty()) newName else "$parent/$newName"
        val exists = list(zip).any { matches(it.name, newPath) }
        require(!exists) { "\"$newName\" already exists here" }
        rewrite(zip, { false }, rename = { name -> if (matches(name, path)) newPath + name.removePrefix(path) else null })
    }

    /** Removes the selected files/folders from the zip (backup .bak is kept). */
    fun remove(zip: File, selected: Collection<String>) {
        rewrite(zip, { name -> selected.any { matches(name, it) } }, rename = { null })
    }

    private fun checkEntryName(name: String) {
        require(name.isNotBlank() && !name.startsWith("/") && !name.contains('\\') &&
            name.split('/').none { it == ".." || it.isEmpty() }) { "Invalid entry name: $name" }
    }

    /**
     * Adds [files] into folder [destDir] inside the zip ("" = root). Folders
     * are added recursively, keeping their structure. When [replaceExisting]
     * is false an existing name aborts the whole operation before anything is
     * written; when true the old entry is replaced.
     */
    fun addFiles(zip: File, files: List<File>, destDir: String, replaceExisting: Boolean = false): Int {
        require(files.isNotEmpty()) { "No files to add" }
        val prefix = if (destDir.isEmpty()) "" else destDir.trim('/') + "/"
        val additions = ArrayList<Pair<String, File>>()
        for (f in files) {
            require(f.exists()) { "Not found: ${f.path}" }
            if (f.isDirectory) {
                val base = f.parentFile ?: f
                f.walkTopDown().filter { it.isFile }.forEach { child ->
                    additions += (prefix + child.relativeTo(base).path.replace(File.separatorChar, '/')) to child
                }
            } else {
                additions += (prefix + f.name) to f
            }
            require(additions.size <= MAX_ADD_FILES) { "Too many files to add at once (cap $MAX_ADD_FILES)" }
        }
        additions.forEach { checkEntryName(it.first) }
        require(additions.map { it.first }.toSet().size == additions.size) { "Two picked files have the same name" }
        val existing = list(zip).map { it.name }.toSet()
        val clash = additions.map { it.first }.filter { it in existing }
        require(replaceExisting || clash.isEmpty()) {
            "\"${clash.first().substringAfterLast('/')}\" already exists in the archive"
        }
        val dropNames = clash.toSet()
        rewrite(zip, { it in dropNames }, { null }, additions)
        return additions.size
    }

    /** Replaces the single entry [entryPath] with the contents of [source]. */
    fun replaceEntry(zip: File, entryPath: String, source: File) {
        require(source.isFile) { "Replacement is not a file: ${source.name}" }
        checkEntryName(entryPath)
        require(list(zip).any { it.name == entryPath && !it.isDir }) { "Entry not found: $entryPath" }
        rewrite(zip, { it == entryPath }, { null }, listOf(entryPath to source))
    }
}
