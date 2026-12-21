package com.dparadox.vaultx.data.files

import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Environment
import com.android.apksig.ApkVerifier
import com.dparadox.vaultx.security.Crypto
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** One item of a batch or bulk operation. [output] is the file that was created or moved to. */
data class BatchItemResult(val file: File, val ok: Boolean, val message: String, val output: File? = null)

/** Planned new name for one file. [problem] is set when the rename must not run as planned. */
data class RenamePlanItem(val file: File, val newName: String, val problem: String?)

/** Batch APK analysis row (Feature 20). */
data class ApkBatchInfo(
    val file: File, val label: String, val pkg: String?, val versionName: String,
    val versionCode: Long, val size: Long, val error: String?
)

/** Public certificate details only. Never carries a password or a private key. */
data class CertInfo(
    val alias: String, val subject: String, val issuer: String, val serial: String,
    val notBefore: Long, val notAfter: Long, val signatureAlgorithm: String, val keyAlgorithm: String,
    val sha256: String, val sha1: String, val md5: String, val selfSigned: Boolean, val validNow: Boolean
)

/** APK signing report (Feature 21): verification result plus signer certificates. */
data class ApkCertReport(
    val file: File, val pkg: String?, val versionName: String, val verified: Boolean?,
    val schemes: String, val certs: List<CertInfo>, val status: String, val issues: List<String>
)

data class KeystoreFileInfo(val file: File, val size: Long, val modified: Long)

data class SqlColumn(val name: String, val type: String, val primaryKey: Boolean)

data class SqlTable(val name: String, val type: String, val columns: List<SqlColumn>, val rowCount: Long)

/** Bounded query result. Cells are display text; blobs are described, never dumped raw. */
data class SqlResult(
    val title: String, val columns: List<String>,
    val rows: List<List<String?>>, val truncated: Boolean
)

data class GitCommit(val sha: String, val author: String, val timeMs: Long, val message: String)

/** Read-only Git report (Feature 24). [notes] states every limit honestly. */
data class GitReport(
    val root: File, val gitDir: File, val branch: String?, val headSha: String?, val detached: Boolean,
    val commits: List<GitCommit>, val remotes: List<Pair<String, String>>,
    val modified: List<String>, val untracked: List<String>, val deleted: List<String>,
    val gitBinary: String?, val statusText: String?, val diffStat: String?, val notes: List<String>
)

data class SearchCriteria(
    val query: String, val searchContent: Boolean, val includeZip: Boolean,
    val extensions: Set<String>, val minBytes: Long?, val maxBytes: Long?,
    val modifiedAfter: Long?, val modifiedBefore: Long?
)

/** One advanced-search hit. [zipEntry] is set when the hit lives inside an archive. */
data class SearchHit(val file: File, val kind: String, val detail: String, val zipEntry: String? = null)

data class SearchOutcome(val hits: List<SearchHit>, val visited: Int, val truncated: Boolean, val note: String)

data class DuplicateGroup(val sha256: String, val sizeEach: Long, val files: List<File>)

data class DuplicateOutcome(
    val groups: List<DuplicateGroup>, val scanned: Int, val hashed: Int, val truncated: Boolean
)

/**
 * Logic for Features 20-25 (batch, certificates, SQLite, Git, advanced search).
 * Every function here blocks and must be called off the main thread. Work is
 * capped so a 4 GB phone stays responsive, destructive work is backed up
 * first, and nothing here ever returns a password or a private key.
 */
object AdvancedTools {

    const val MAX_BATCH_FILES = 500
    const val MAX_SEARCH_VISITED = 20_000
    const val MAX_SEARCH_RESULTS = 500
    const val MAX_CONTENT_BYTES = 2L * 1024 * 1024
    const val MAX_ZIP_ENTRY_BYTES = 512L * 1024
    const val MAX_SQL_ROWS = 1000
    const val MAX_SQLITE_BYTES = 1024L * 1024 * 1024
    const val MAX_HASH_FILES = 3000
    const val MAX_GIT_ENTRIES = 5000

    private val textExtensions = setOf(
        "txt", "md", "xml", "json", "html", "htm", "css", "js", "ts", "kt", "java", "py", "sh",
        "csv", "log", "ini", "conf", "yaml", "yml", "properties", "gradle", "pro", "smali", "srt", "vtt"
    )
    private val zipExtensions = setOf("zip", "apk", "jar", "aab", "apks", "xapk", "apkm")
    private val keystoreExtensions = setOf("p12", "pfx", "jks", "keystore", "bks")

    fun downloadDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    fun exportsDir(): File = File(downloadDir(), "VaultX_Exports").apply { mkdirs() }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw CancellationException("Cancelled")
    }

    // ------------------------------------------------------------------
    // Feature 20: batch operations
    // ------------------------------------------------------------------

    /** Files inside [folder] (optionally recursive), name-sorted and capped. */
    fun folderFiles(folder: File, recursive: Boolean, cap: Int = MAX_BATCH_FILES): List<File> {
        val out = mutableListOf<File>()
        val stack = ArrayDeque<File>()
        stack.add(folder)
        var visited = 0
        while (stack.isNotEmpty() && out.size < cap && visited < MAX_SEARCH_VISITED) {
            val dir = stack.removeLast()
            val kids = runCatching { dir.listFiles() }.getOrNull().orEmpty()
                .sortedBy { it.name.lowercase() }
            for (k in kids) {
                visited++
                if (k.isDirectory) {
                    if (recursive && !k.name.startsWith(".")) stack.add(k)
                } else if (out.size < cap) out += k
            }
        }
        return out.sortedBy { it.path.lowercase() }
    }

    private fun sanitizeNamePart(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()

    /**
     * Rename preview: prefix + padded number (+ original base name when asked) + extension.
     * Collisions with existing files outside the batch, and duplicates inside the
     * batch, are reported as problems instead of being silently overwritten.
     */
    fun planRename(
        files: List<File>, prefix: String, start: Int, digits: Int, includeOriginal: Boolean
    ): List<RenamePlanItem> {
        val cleanPrefix = sanitizeNamePart(prefix)
        val sourcePaths = files.map { it.absolutePath.lowercase() }.toSet()
        val planned = files.mapIndexed { i, f ->
            val number = (start + i).toString().padStart(digits.coerceIn(1, 8), '0')
            val ext = f.extension.let { if (it.isEmpty()) "" else ".$it" }
            val base = if (includeOriginal) "_" + sanitizeNamePart(f.nameWithoutExtension) else ""
            val newName = sanitizeNamePart(cleanPrefix + number + base) + ext
            f to newName
        }
        val counts = planned.groupingBy { it.second.lowercase() }.eachCount()
        return planned.map { (f, newName) ->
            val target = File(f.parentFile, newName)
            val problem = when {
                newName.isBlank() || newName == "." || newName == ".." -> "New name is empty"
                newName == f.name -> "Name does not change"
                (counts[newName.lowercase()] ?: 0) > 1 -> "Two files would get this name"
                target.exists() && target.absolutePath.lowercase() !in sourcePaths ->
                    "A file with this name already exists here"
                else -> null
            }
            RenamePlanItem(f, newName, problem)
        }
    }

    /**
     * Applies a rename plan in two phases (temporary names first) so files can
     * swap names inside the batch without clobbering each other. A failure
     * rolls that one file back to its original name when possible.
     */
    fun applyRename(
        plan: List<RenamePlanItem>,
        onProgress: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): List<BatchItemResult> {
        val stamp = System.currentTimeMillis()
        val temps = HashMap<String, File>()
        val phase1Failed = HashMap<String, String>()
        try {
        plan.forEachIndexed { i, item ->
            checkCancelled(isCancelled)
            if (item.problem != null) return@forEachIndexed
            onProgress("Renaming ${i + 1} of ${plan.size}: ${item.file.name}")
            val parent = item.file.parentFile
            if (parent == null) {
                phase1Failed[item.file.path] = "No parent folder"
                return@forEachIndexed
            }
            var tmp = File(parent, ".vaultx-rename-$stamp-$i.tmp")
            var n = 1
            while (tmp.exists()) { tmp = File(parent, ".vaultx-rename-$stamp-$i-${n++}.tmp") }
            if (item.file.renameTo(tmp)) temps[item.file.path] = tmp
            else phase1Failed[item.file.path] = "Could not rename (permission or file in use)"
        }
        } catch (e: CancellationException) {
            // Never strand files under temporary names when the job is cancelled.
            for (item in plan) {
                val tmp = temps[item.file.path] ?: continue
                if (!item.file.exists()) tmp.renameTo(item.file)
            }
            throw e
        }
        return plan.map { item ->
            when {
                item.problem != null -> BatchItemResult(item.file, false, item.problem)
                phase1Failed.containsKey(item.file.path) ->
                    BatchItemResult(item.file, false, phase1Failed[item.file.path] ?: "Rename failed")
                else -> {
                    val tmp = temps[item.file.path]
                    val target = File(item.file.parentFile, item.newName)
                    when {
                        tmp == null -> BatchItemResult(item.file, false, "Rename failed")
                        target.exists() -> {
                            tmp.renameTo(item.file)
                            BatchItemResult(item.file, false, "Target name appeared during rename; original kept")
                        }
                        tmp.renameTo(target) -> BatchItemResult(item.file, true, "Renamed to ${item.newName}", target)
                        else -> {
                            tmp.renameTo(item.file)
                            BatchItemResult(item.file, false, "Could not finish rename; original kept")
                        }
                    }
                }
            }
        }
    }

    /** Batch copy or move. Existing names are never overwritten; a unique name is used instead. */
    fun copyOrMove(
        files: List<File>, destDir: File, move: Boolean,
        onProgress: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): List<BatchItemResult> {
        destDir.mkdirs()
        val destCanon = runCatching { destDir.canonicalPath }.getOrDefault(destDir.absolutePath)
        return files.mapIndexed { i, f ->
            checkCancelled(isCancelled)
            onProgress("${if (move) "Moving" else "Copying"} ${i + 1} of ${files.size}: ${f.name}")
            try {
                require(f.exists()) { "File no longer exists" }
                val parentCanon = f.parentFile?.let { runCatching { it.canonicalPath }.getOrNull() }
                require(!(move && parentCanon == destCanon)) { "Already in this folder" }
                val target = FileOps.unique(destDir, f.name)
                if (move) FileOps.moveTo(f, target) else FileOps.copyTo(f, target)
                BatchItemResult(f, true, "${if (move) "Moved" else "Copied"} to ${target.name}", target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BatchItemResult(f, false, Workspace.friendlyError(e))
            }
        }
    }

    /**
     * Extracts each archive into its own new folder under [destDir], so an
     * extract can never overwrite existing files. A failed extract removes
     * only the partial folder this call created.
     */
    fun extractArchives(
        files: List<File>, destDir: File,
        onProgress: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): List<BatchItemResult> {
        destDir.mkdirs()
        return files.mapIndexed { i, f ->
            checkCancelled(isCancelled)
            onProgress("Extracting ${i + 1} of ${files.size}: ${f.name}")
            if (!FileOps.isArchive(f)) {
                return@mapIndexed BatchItemResult(f, false, "Not a supported archive (zip, 7z, tar, tar.gz, gz)")
            }
            val outDir = FileOps.unique(destDir, f.nameWithoutExtension.ifBlank { "extracted" })
            try {
                outDir.mkdirs()
                FileOps.extract(f, outDir)
                val count = outDir.walkTopDown().count { it.isFile }
                BatchItemResult(f, true, "Extracted $count file(s) to ${outDir.name}", outDir)
            } catch (e: CancellationException) {
                outDir.deleteRecursively()
                throw e
            } catch (e: Exception) {
                outDir.deleteRecursively()
                BatchItemResult(f, false, Workspace.friendlyError(e))
            }
        }
    }

    /** Sequential APK analysis: label, package, version and size for each file. */
    suspend fun analyzeApks(
        ctx: Context, files: List<File>, onProgress: (String) -> Unit = {}
    ): List<ApkBatchInfo> = files.mapIndexed { i, f ->
        onProgress("Analysing ${i + 1} of ${files.size}: ${f.name}")
        try {
            val info = ApkTools.inspectFile(ctx, f)
            ApkBatchInfo(
                file = f, label = info.label, pkg = info.pkg, versionName = info.versionName,
                versionCode = info.versionCode, size = info.size,
                error = if (info.pkg == null) "Not a readable APK" else null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApkBatchInfo(f, f.nameWithoutExtension, null, "", 0L, f.length(), Workspace.friendlyError(e))
        }
    }

    /**
     * Zips [files] (folders recursively) into Download/VaultX_Backups.
     * Used before every destructive bulk action; entry names are made unique
     * so two files with the same name both survive in the backup.
     */
    fun backupToZip(files: List<File>, label: String, onProgress: (String) -> Unit = {}): File {
        require(files.isNotEmpty()) { "Nothing to back up" }
        val root = Workspace.backupsRoot().apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val safeLabel = sanitizeNamePart(label).replace(' ', '-').ifBlank { "batch" }
        val out = FileOps.unique(root, "$safeLabel-backup-$stamp.zip")
        val tmp = File(root, out.name + ".part")
        val usedNames = HashMap<String, Int>()
        fun uniqueEntry(name: String): String {
            val count = (usedNames[name.lowercase()] ?: 0) + 1
            usedNames[name.lowercase()] = count
            if (count == 1) return name
            val dot = name.lastIndexOf('.')
            return if (dot > 0) name.substring(0, dot) + " ($count)" + name.substring(dot)
            else "$name ($count)"
        }
        var entries = 0
        try {
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                for (top in files) {
                    val stack = ArrayDeque<Pair<File, String>>()
                    stack.add(top to top.name)
                    while (stack.isNotEmpty()) {
                        val (f, rel) = stack.removeLast()
                        if (f.isDirectory) {
                            val kids = runCatching { f.listFiles() }.getOrNull().orEmpty()
                            for (k in kids) stack.add(k to rel + "/" + k.name)
                        } else if (f.isFile) {
                            require(++entries <= 20_000) { "Too many files to back up" }
                            zip.putNextEntry(ZipEntry(uniqueEntry(rel)))
                            f.inputStream().buffered().use { it.copyTo(zip) }
                            zip.closeEntry()
                            if (entries % 200 == 0) onProgress("Backing up $entries files…")
                        }
                    }
                }
            }
            require(entries > 0) { "Nothing readable to back up" }
            check(tmp.renameTo(out)) { "Could not finish the backup file" }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        onProgress("Backup saved: ${out.name}")
        return out
    }

    /**
     * Deletes [files] only after a zip backup succeeded. If the backup fails,
     * nothing is deleted and the exception says why.
     */
    fun deleteWithBackup(
        files: List<File>,
        onProgress: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): Pair<File, List<BatchItemResult>> {
        val existing = files.filter { it.exists() }
        require(existing.isNotEmpty()) { "Nothing to delete" }
        onProgress("Backing up ${existing.size} item(s) before deleting…")
        val backup = backupToZip(existing, "delete", onProgress)
        val results = existing.mapIndexed { i, f ->
            checkCancelled(isCancelled)
            onProgress("Deleting ${i + 1} of ${existing.size}: ${f.name}")
            val ok = runCatching { f.deleteRecursively() || !f.exists() }.getOrDefault(false)
            BatchItemResult(
                f, ok,
                if (ok) "Deleted (backup: ${backup.name})" else "Could not delete; backup kept at ${backup.name}"
            )
        }
        return backup to results
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fingerprint(bytes: ByteArray, algorithm: String): String =
        MessageDigest.getInstance(algorithm).digest(bytes)
            .joinToString(":") { "%02X".format(it) }

    private fun certInfo(alias: String, cert: X509Certificate): CertInfo {
        val encoded = cert.encoded
        val selfSigned = cert.subjectX500Principal == cert.issuerX500Principal &&
            runCatching { cert.verify(cert.publicKey); true }.getOrDefault(false)
        return CertInfo(
            alias = alias,
            subject = cert.subjectX500Principal.name,
            issuer = cert.issuerX500Principal.name,
            serial = cert.serialNumber.toString(16).uppercase().chunked(2).joinToString(":"),
            notBefore = cert.notBefore.time,
            notAfter = cert.notAfter.time,
            signatureAlgorithm = cert.sigAlgName,
            keyAlgorithm = cert.publicKey?.algorithm ?: "unknown",
            sha256 = fingerprint(encoded, "SHA-256"),
            sha1 = fingerprint(encoded, "SHA-1"),
            md5 = fingerprint(encoded, "MD5"),
            selfSigned = selfSigned,
            validNow = runCatching { cert.checkValidity(); true }.getOrDefault(false)
        )
    }

    // ------------------------------------------------------------------
    // Feature 21: certificate manager (public details only)
    // ------------------------------------------------------------------

    fun vaultxKeystoreFile(ctx: Context): File = File(ctx.filesDir, "vaultx-signing.p12")

    /**
     * Certificates inside the persistent VaultX signing keystore. The stored
     * password is read only to open the keystore in memory; it is never
     * returned, shown or logged, and private keys are never read here.
     */
    fun inspectVaultXKeystore(ctx: Context): List<CertInfo> {
        val ksFile = vaultxKeystoreFile(ctx)
        require(ksFile.isFile) {
            "VaultX signing keystore is not created yet. Sign or clone an APK once and it will appear here."
        }
        val prefs = ctx.getSharedPreferences("vaultx_signing", Context.MODE_PRIVATE)
        val stored = prefs.getString("pw", null)
            ?: error("VaultX signing key is not set up yet. Sign or clone an APK once first.")
        val password = runCatching { Crypto.decryptString(stored) }.getOrDefault(stored)
        val chars = password.toCharArray()
        try {
            return readKeystoreCerts(ksFile, chars, listOf("PKCS12"))
        } finally {
            chars.fill('\u0000')
        }
    }

    /**
     * Certificates inside a user keystore. [password] is wiped before this
     * returns and is never persisted or logged.
     */
    fun inspectKeystore(file: File, password: CharArray): List<CertInfo> {
        try {
            require(file.isFile) { "Keystore file not found" }
            return readKeystoreCerts(file, password, listOf("PKCS12", "BKS", "JKS"))
        } finally {
            password.fill('\u0000')
        }
    }

    private fun readKeystoreCerts(file: File, password: CharArray, types: List<String>): List<CertInfo> {
        var lastError: Exception? = null
        for (type in types) {
            try {
                val ks = KeyStore.getInstance(type)
                file.inputStream().buffered().use { ks.load(it, password) }
                val aliases = ks.aliases().toList().sorted()
                val certs = aliases.mapNotNull { alias ->
                    val cert = runCatching { ks.getCertificate(alias) }.getOrNull() as? X509Certificate
                        ?: return@mapNotNull null
                    val kind = if (runCatching { ks.isKeyEntry(alias) }.getOrDefault(false))
                        "key entry" else "trusted certificate"
                    certInfo("$alias ($kind)", cert)
                }
                require(certs.isNotEmpty()) { "Keystore opened but contains no X.509 certificates" }
                return certs
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException(
            "Could not open this keystore. The password may be wrong, or the format is not " +
                "PKCS12/BKS/JKS. (${lastError?.message?.take(120) ?: "unknown error"})"
        )
    }

    /** Keystore-looking files in app storage only (private files and app external files). */
    fun listKeystoreFiles(ctx: Context): List<KeystoreFileInfo> {
        val roots = listOfNotNull(ctx.filesDir, ctx.getExternalFilesDir(null))
        val out = mutableListOf<KeystoreFileInfo>()
        for (root in roots) {
            val stack = ArrayDeque<Pair<File, Int>>()
            stack.add(root to 0)
            var visited = 0
            while (stack.isNotEmpty() && visited < 4000 && out.size < 100) {
                val (dir, depth) = stack.removeLast()
                val kids = runCatching { dir.listFiles() }.getOrNull().orEmpty()
                for (k in kids) {
                    visited++
                    when {
                        k.isDirectory && depth < 3 -> stack.add(k to depth + 1)
                        k.isFile && (k.extension.lowercase() in keystoreExtensions ||
                            k.name == "vaultx-signing.p12") ->
                            out += KeystoreFileInfo(k, k.length(), k.lastModified())
                    }
                }
            }
        }
        return out.distinctBy { it.file.absolutePath }.sortedByDescending { it.modified }
    }

    /**
     * Verifies an APK signature with apksig (V1/V2/V3 status) and lists the
     * signer certificates. Falls back to PackageManager details when the
     * verifier itself cannot run, and says so in the report.
     */
    fun inspectApkCert(ctx: Context, apk: File): ApkCertReport {
        require(apk.isFile) { "APK file not found" }
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= 33)
                pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
            else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(apk.path, flags)
        }.getOrNull()

        var verified: Boolean? = null
        var schemes = "unknown"
        var certs: List<CertInfo> = emptyList()
        val issues = mutableListOf<String>()
        try {
            val result = ApkVerifier.Builder(apk).build().verify()
            verified = result.isVerified
            val used = listOfNotNull(
                if (result.isVerifiedUsingV1Scheme) "V1" else null,
                if (result.isVerifiedUsingV2Scheme) "V2" else null,
                if (result.isVerifiedUsingV3Scheme) "V3" else null
            )
            schemes = if (used.isEmpty()) "none verified" else used.joinToString("+")
            certs = result.signerCertificates.mapIndexed { i, cert ->
                certInfo("signer ${i + 1}", cert)
            }
            issues += result.errors.map { "Error: $it" }
            issues += result.warnings.map { "Warning: $it" }
        } catch (e: Exception) {
            issues += "Signature verifier could not run (${e.message?.take(160) ?: "error"}); " +
                "showing PackageManager certificate details only."
        }
        if (certs.isEmpty() && info != null) {
            val rawCerts: List<ByteArray> = if (Build.VERSION.SDK_INT >= 28) {
                info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }.orEmpty()
            } else {
                @Suppress("DEPRECATION") info.signatures?.map { it.toByteArray() }.orEmpty()
            }
            val factory = CertificateFactory.getInstance("X.509")
            certs = rawCerts.mapIndexedNotNull { i, bytes ->
                val cert = runCatching {
                    factory.generateCertificate(ByteArrayInputStream(bytes)) as? X509Certificate
                }.getOrNull() ?: return@mapIndexedNotNull null
                certInfo("signer ${i + 1}", cert)
            }
            if (certs.isNotEmpty() && verified == null) schemes = "present (not verified here)"
        }
        val status = when {
            certs.isEmpty() -> "Unsigned or unreadable: no signer certificate found"
            verified == true -> "Signed and verified ($schemes)"
            verified == false -> "Signature present but verification FAILED ($schemes)"
            else -> "Signed; verification status unknown"
        }
        return ApkCertReport(
            file = apk, pkg = info?.packageName, versionName = info?.versionName.orEmpty(),
            verified = verified, schemes = schemes, certs = certs, status = status,
            issues = issues.take(12)
        )
    }

    // ------------------------------------------------------------------
    // Feature 22: SQLite explorer (read-only)
    // ------------------------------------------------------------------

    /**
     * Copies the database (plus -wal and -shm sidecars when present) into the
     * app cache. The original file is never opened, so it cannot be modified.
     */
    fun prepareSqliteCopy(ctx: Context, source: File): File {
        require(source.isFile) { "Database file not found" }
        require(source.length() in 1..MAX_SQLITE_BYTES) {
            "Database is empty or larger than ${FileOps.formatSize(MAX_SQLITE_BYTES)}"
        }
        val dir = File(ctx.cacheDir, "sqlite-explore").apply { mkdirs() }
        runCatching { dir.listFiles()?.forEach { it.delete() } }
        val copy = File(dir, "explore-" + source.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        source.inputStream().buffered().use { input ->
            copy.outputStream().buffered().use { output -> input.copyTo(output) }
        }
        for (suffix in listOf("-wal", "-shm")) {
            val sidecar = File(source.path + suffix)
            if (sidecar.isFile) {
                runCatching {
                    sidecar.inputStream().buffered().use { input ->
                        File(copy.path + suffix).outputStream().buffered().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        }
        return copy
    }

    fun deleteSqliteCopy(copy: File) {
        runCatching { copy.delete() }
        runCatching { File(copy.path + "-wal").delete() }
        runCatching { File(copy.path + "-shm").delete() }
        runCatching { File(copy.path + "-journal").delete() }
    }

    private fun openReadOnly(copy: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY)

    private fun quoteIdent(name: String): String = "\"" + name.replace("\"", "\"\"") + "\""

    private fun cursorCell(cursor: Cursor, index: Int): String? = when {
        cursor.isNull(index) -> null
        cursor.getType(index) == Cursor.FIELD_TYPE_BLOB ->
            "<blob ${runCatching { cursor.getBlob(index).size }.getOrDefault(0)} bytes>"
        else -> cursor.getString(index)?.let {
            if (it.length > 1000) it.take(1000) + "… (truncated)" else it
        }
    }

    private fun cursorToResult(title: String, cursor: Cursor, limit: Int): SqlResult {
        val columns = cursor.columnNames.toList()
        val rows = mutableListOf<List<String?>>()
        var truncated = false
        while (cursor.moveToNext()) {
            if (rows.size >= limit) { truncated = true; break }
            rows += columns.indices.map { cursorCell(cursor, it) }
        }
        return SqlResult(title, columns, rows, truncated)
    }

    /** Tables and views with columns and row counts, from the read-only copy. */
    fun sqliteTables(copy: File): List<SqlTable> {
        val db = openReadOnly(copy)
        try {
            val names = mutableListOf<Pair<String, String>>()
            db.rawQuery(
                "SELECT name, type FROM sqlite_master WHERE type IN ('table','view') " +
                    "AND name NOT LIKE 'sqlite_%' ORDER BY name LIMIT 200", null
            ).use { c ->
                while (c.moveToNext()) names += c.getString(0) to c.getString(1)
            }
            return names.map { (name, type) ->
                val columns = mutableListOf<SqlColumn>()
                runCatching {
                    db.rawQuery("PRAGMA table_info(${quoteIdent(name)})", null).use { c ->
                        val nameIdx = c.getColumnIndex("name")
                        val typeIdx = c.getColumnIndex("type")
                        val pkIdx = c.getColumnIndex("pk")
                        while (c.moveToNext()) {
                            columns += SqlColumn(
                                c.getString(nameIdx) ?: "?",
                                c.getString(typeIdx).orEmpty(),
                                pkIdx >= 0 && c.getInt(pkIdx) > 0
                            )
                        }
                    }
                }
                val count = runCatching {
                    db.rawQuery("SELECT COUNT(*) FROM ${quoteIdent(name)}", null).use { c ->
                        if (c.moveToFirst()) c.getLong(0) else -1L
                    }
                }.getOrDefault(-1L)
                SqlTable(name, type, columns, count)
            }
        } finally {
            db.close()
        }
    }

    /** One page of rows from [table]. The table must exist in the database. */
    fun sqliteBrowse(copy: File, table: String, limit: Int, offset: Int): SqlResult {
        val safeLimit = limit.coerceIn(1, MAX_SQL_ROWS)
        val db = openReadOnly(copy)
        try {
            val exists = db.rawQuery(
                "SELECT COUNT(*) FROM sqlite_master WHERE name = ? AND type IN ('table','view')",
                arrayOf(table)
            ).use { c -> c.moveToFirst() && c.getLong(0) > 0 }
            require(exists) { "Table not found: $table" }
            db.rawQuery(
                "SELECT * FROM ${quoteIdent(table)} LIMIT ? OFFSET ?",
                arrayOf((safeLimit + 1).toString(), offset.coerceAtLeast(0).toString())
            ).use { cursor ->
                return cursorToResult("$table (from row ${offset + 1})", cursor, safeLimit)
            }
        } finally {
            db.close()
        }
    }

    /**
     * Validates a user query as a single read-only SELECT (or WITH ... SELECT).
     * String literals are removed before keyword checks so searching for the
     * word delete inside quotes still works.
     */
    fun validateSelect(rawSql: String): String {
        var sql = rawSql.trim()
        require(sql.isNotEmpty()) { "Write a SELECT query first" }
        if (sql.endsWith(";")) sql = sql.dropLast(1).trim()
        require(!sql.contains(';')) { "Only one statement is allowed" }
        val withoutLiterals = sql.replace(Regex("'([^']|'')*'"), "''")
        val firstWord = withoutLiterals.trimStart().takeWhile { it.isLetter() }.uppercase(Locale.US)
        require(firstWord == "SELECT" || firstWord == "WITH") {
            "Read-only explorer: only SELECT queries are allowed"
        }
        if (firstWord == "WITH") {
            require(Regex("\\bSELECT\\b", RegexOption.IGNORE_CASE).containsMatchIn(withoutLiterals)) {
                "WITH must end in a SELECT"
            }
        }
        val banned = Regex(
            "\\b(INSERT|UPDATE|DELETE|DROP|ALTER|CREATE|VACUUM|ATTACH|DETACH|" +
                "PRAGMA|REINDEX|TRUNCATE|GRANT)\\b",
            RegexOption.IGNORE_CASE
        )
        require(!banned.containsMatchIn(withoutLiterals)) {
            "Read-only explorer: that keyword is not allowed in a query here"
        }
        return sql
    }

    /** Runs a validated SELECT against the read-only copy, capped at [limit] rows. */
    fun sqliteQuery(copy: File, rawSql: String, limit: Int = 500): SqlResult {
        val sql = validateSelect(rawSql)
        val safeLimit = limit.coerceIn(1, MAX_SQL_ROWS)
        val db = openReadOnly(copy)
        try {
            db.rawQuery(sql, null).use { cursor ->
                return cursorToResult("Query result", cursor, safeLimit)
            }
        } finally {
            db.close()
        }
    }

    /** Searches every table for [term] in any column (CAST to text, LIKE match). */
    fun sqliteSearch(copy: File, term: String, perTable: Int = 20): SqlResult {
        val q = term.trim()
        require(q.isNotEmpty()) { "Type something to search for" }
        val pattern = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val tables = sqliteTables(copy)
        val db = openReadOnly(copy)
        try {
            val rows = mutableListOf<List<String?>>()
            var truncated = false
            for (table in tables) {
                if (rows.size >= 200) { truncated = true; break }
                if (table.columns.isEmpty()) continue
                val where = table.columns.joinToString(" OR ") {
                    "CAST(${quoteIdent(it.name)} AS TEXT) LIKE ? ESCAPE '\\'"
                }
                val args = Array(table.columns.size + 1) { i ->
                    if (i < table.columns.size) pattern else perTable.coerceIn(1, 100).toString()
                }
                runCatching {
                    db.rawQuery(
                        "SELECT * FROM ${quoteIdent(table.name)} WHERE $where LIMIT ?", args
                    ).use { cursor ->
                        val cols = cursor.columnNames.toList()
                        while (cursor.moveToNext()) {
                            if (rows.size >= 200) { truncated = true; break }
                            val summary = cols.indices.joinToString(" · ") { i ->
                                "${cols[i]}=${cursorCell(cursor, i) ?: "NULL"}"
                            }.take(600)
                            rows += listOf(table.name, summary)
                        }
                    }
                }
            }
            return SqlResult("Search: $q", listOf("Table", "Matching row"), rows, truncated)
        } finally {
            db.close()
        }
    }

    /** Writes a result as CSV into Download/VaultX_Exports. Returns the file. */
    fun exportCsv(result: SqlResult, baseName: String): File {
        val dir = exportsDir()
        val safe = sanitizeNamePart(baseName).replace(' ', '-').ifBlank { "export" }
        val out = FileOps.unique(dir, "$safe.csv")
        fun cell(value: String?): String {
            val text = value ?: ""
            return if (text.any { it == ',' || it == '"' || it == '\n' || it == '\r' })
                "\"" + text.replace("\"", "\"\"") + "\"" else text
        }
        out.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write("\uFEFF")
            writer.write(result.columns.joinToString(",") { cell(it) })
            writer.write("\n")
            for (row in result.rows) {
                writer.write(row.joinToString(",") { cell(it) })
                writer.write("\n")
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // Feature 24: Git (read-only; real git binary when available)
    // ------------------------------------------------------------------

    /** Finds the repository root at or above [start], or null when there is none. */
    fun findGitRoot(start: File): File? {
        var cur: File? = if (start.isDirectory) start else start.parentFile
        var depth = 0
        while (cur != null && depth < 12) {
            if (cur.name == ".git" && cur.isDirectory) return cur.parentFile
            if (File(cur, ".git").exists()) return cur
            cur = cur.parentFile
            depth++
        }
        return null
    }

    private fun resolveGitDir(root: File): File? {
        val dot = File(root, ".git")
        if (dot.isDirectory) return dot
        if (dot.isFile) {
            val text = runCatching { dot.readText().trim() }.getOrNull() ?: return null
            if (text.startsWith("gitdir:")) {
                val path = text.removePrefix("gitdir:").trim()
                val target = if (File(path).isAbsolute) File(path) else File(root, path)
                return runCatching { target.canonicalFile }.getOrDefault(target)
            }
        }
        return null
    }

    private fun runProcess(
        args: List<String>, dir: File, timeoutMs: Long = 15_000, capChars: Int = 65_536
    ): Pair<Int, String> {
        val process = ProcessBuilder(args)
            .directory(dir)
            .redirectErrorStream(true)
            .apply {
                environment()["GIT_TERMINAL_PROMPT"] = "0"
                environment()["HOME"] = dir.path
            }
            .start()
        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader().use { br ->
                    val buf = CharArray(4096)
                    while (true) {
                        val read = br.read(buf)
                        if (read < 0) break
                        synchronized(output) {
                            if (output.length < capChars) {
                                output.append(buf, 0, minOf(read, capChars - output.length))
                            }
                        }
                    }
                }
            }
        }
        reader.isDaemon = true
        reader.start()
        val finished = process.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroy()
            if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly()
            throw IllegalStateException("Command timed out")
        }
        reader.join(2000)
        return process.exitValue() to synchronized(output) { output.toString() }
    }

    /** Path of a usable git binary on this device, or null. */
    fun gitBinary(): String? {
        val candidates = listOf(
            "/system/bin/git", "/system/xbin/git",
            "/data/data/com.termux/files/usr/bin/git"
        )
        candidates.firstOrNull { File(it).canExecute() }?.let { return it }
        return runCatching {
            val (code, out) = runProcess(
                listOf("sh", "-c", "command -v git"), downloadDir(), timeoutMs = 5000
            )
            out.trim().lines().firstOrNull()?.trim()?.takeIf { code == 0 && it.isNotEmpty() }
        }.getOrNull()
    }

    private fun resolveRef(gitDir: File, ref: String): String? {
        val refFile = File(gitDir, ref)
        if (refFile.isFile) {
            val text = runCatching { refFile.readText().trim() }.getOrNull()
            if (!text.isNullOrBlank()) {
                return if (text.startsWith("ref:")) resolveRef(gitDir, text.removePrefix("ref:").trim())
                else text
            }
        }
        val packed = File(gitDir, "packed-refs")
        if (packed.isFile) {
            runCatching {
                packed.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (line.startsWith("#") || line.startsWith("^")) continue
                        val parts = line.trim().split(Regex("\\s+"), limit = 2)
                        if (parts.size == 2 && parts[1] == ref) return parts[0]
                    }
                }
            }
        }
        return null
    }

    private fun parseReflog(gitDir: File, branch: String?): List<GitCommit> {
        val candidates = listOfNotNull(
            File(gitDir, "logs/HEAD"),
            branch?.let { File(gitDir, "logs/refs/heads/$it") }
        )
        val logFile = candidates.firstOrNull { it.isFile } ?: return emptyList()
        val lineRegex = Regex(
            "^([0-9a-fA-F]{40}) ([0-9a-fA-F]{40}) (.*?) <[^>]*> (\\d+) [+-]\\d{4}\\t(.*)$"
        )
        val commits = mutableListOf<GitCommit>()
        runCatching {
            logFile.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val match = lineRegex.find(line) ?: continue
                    val newSha = match.groupValues[2]
                    if (newSha.all { it == '0' }) continue
                    commits += GitCommit(
                        sha = newSha,
                        author = match.groupValues[3].trim(),
                        timeMs = (match.groupValues[4].toLongOrNull() ?: 0L) * 1000,
                        message = match.groupValues[5].trim()
                    )
                }
            }
        }
        return commits.asReversed().distinctBy { it.sha }.take(50)
    }

    private fun parseRemotes(gitDir: File): List<Pair<String, String>> {
        val config = File(gitDir, "config")
        if (!config.isFile) return emptyList()
        val remotes = mutableListOf<Pair<String, String>>()
        var current: String? = null
        runCatching {
            config.bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim()
                    val section = Regex("^\\[remote \"(.+)\"\\]$").find(line)
                    when {
                        section != null -> current = section.groupValues[1]
                        line.startsWith("[") -> current = null
                        current != null && line.startsWith("url") -> {
                            val url = line.substringAfter('=', "").trim()
                            if (url.isNotEmpty()) remotes += current!! to url
                        }
                    }
                }
            }
        }
        return remotes.take(20)
    }

    private data class GitIndexEntry(val path: String, val shaHex: String, val mode: Int)

    /**
     * Parses the git index (versions 2, 3 and 4, SHA-1 repositories).
     * Returns null when the index is missing or in an unsupported format.
     */
    private fun parseGitIndex(gitDir: File): List<GitIndexEntry>? {
        val indexFile = File(gitDir, "index")
        if (!indexFile.isFile || indexFile.length() > 64L * 1024 * 1024) return null
        val bytes = runCatching { indexFile.readBytes() }.getOrNull() ?: return null
        if (bytes.size < 12) return null
        fun u32(offset: Int): Long =
            ((bytes[offset].toLong() and 0xFF) shl 24) or
                ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
                ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
                (bytes[offset + 3].toLong() and 0xFF)
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "DIRC") return null
        val version = u32(4).toInt()
        val count = u32(8).toInt()
        if (version !in 2..4 || count < 0 || count > MAX_GIT_ENTRIES * 4) return null
        val entries = mutableListOf<GitIndexEntry>()
        var offset = 12
        var previousPath = ""
        try {
            repeat(count) {
                val entryStart = offset
                if (offset + 62 > bytes.size) return null
                val mode = u32(offset + 24).toInt()
                val sha = bytes.copyOfRange(offset + 40, offset + 60)
                    .joinToString("") { "%02x".format(it) }
                val flags = ((bytes[offset + 60].toInt() and 0xFF) shl 8) or
                    (bytes[offset + 61].toInt() and 0xFF)
                offset += 62
                val extended = flags and 0x4000 != 0
                if (extended) offset += 2
                val nameLength = flags and 0x0FFF
                val path: String
                if (version == 4) {
                    // Variable-width integer (pack-format encoding): bytes to drop
                    // from the end of the previous path.
                    var stripByte = bytes[offset++].toInt() and 0xFF
                    var strip = stripByte and 0x7F
                    while (stripByte and 0x80 != 0) {
                        stripByte = bytes[offset++].toInt() and 0xFF
                        strip = ((strip + 1) shl 7) + (stripByte and 0x7F)
                    }
                    val end = bytes.indexOf(0, offset)
                    if (end < 0) return null
                    val suffix = String(bytes, offset, end - offset, Charsets.UTF_8)
                    offset = end + 1
                    path = previousPath.dropLast(strip.coerceAtMost(previousPath.length)) + suffix
                } else {
                    val end = if (nameLength < 0x0FFF) offset + nameLength
                    else bytes.indexOf(0, offset)
                    if (end < 0 || end > bytes.size) return null
                    path = String(bytes, offset, end - offset, Charsets.UTF_8)
                    val entryLength = (end - entryStart) + 1
                    val padded = ((entryLength + 7) / 8) * 8
                    offset = entryStart + padded
                }
                previousPath = path
                if (path.isNotEmpty()) entries += GitIndexEntry(path, sha, mode)
            }
        } catch (e: Exception) {
            return null
        }
        return entries
    }

    private fun ByteArray.indexOf(value: Byte, from: Int): Int {
        for (i in from until size) if (this[i] == value) return i
        return -1
    }

    /** Git blob hash of a working-tree file, streamed so large files stay safe. */
    private fun gitBlobSha(file: File): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update("blob ${file.length()}\u0000".toByteArray(Charsets.US_ASCII))
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Read-only repository report. Uses the device git binary when it really
     * runs; otherwise parses HEAD, refs, reflog, config and the index.
     * Modified files are detected by comparing each tracked file's git blob
     * hash with the index, which is exact. Staged-versus-HEAD diffs and diff
     * text need the git binary and are reported as a limit without it.
     * Returns null when no repository is found at or above [start].
     */
    fun gitReport(start: File): GitReport? {
        val root = findGitRoot(start) ?: return null
        val gitDir = resolveGitDir(root) ?: return null
        val notes = mutableListOf<String>()

        val headText = runCatching { File(gitDir, "HEAD").readText().trim() }.getOrNull().orEmpty()
        var branch: String? = null
        var headSha: String? = null
        var detached = false
        if (headText.startsWith("ref:")) {
            val ref = headText.removePrefix("ref:").trim()
            branch = ref.removePrefix("refs/heads/")
            headSha = resolveRef(gitDir, ref)
            if (headSha == null) notes += "Branch $branch has no commits yet (unborn HEAD)."
        } else if (headText.isNotEmpty()) {
            detached = true
            headSha = headText
            notes += "Detached HEAD: not on any branch."
        }

        val binary = gitBinary()
        var statusText: String? = null
        var diffStat: String? = null
        var commits: List<GitCommit> = emptyList()
        var modified: List<String> = emptyList()
        var untracked: List<String> = emptyList()
        var deleted: List<String> = emptyList()
        var usedBinary = false

        if (binary != null) {
            try {
                val (statusCode, statusOut) = runProcess(
                    listOf(binary, "-C", root.path, "status", "--porcelain=v1", "-b"), root
                )
                require(statusCode == 0) { statusOut.take(200) }
                statusText = statusOut.trim().ifBlank { "(clean)" }
                val (logCode, logOut) = runProcess(
                    listOf(
                        binary, "-C", root.path, "log", "-n", "50",
                        "--pretty=format:%H%x09%an%x09%at%x09%s"
                    ), root
                )
                if (logCode == 0) {
                    commits = logOut.lines().filter { it.isNotBlank() }.mapNotNull { line ->
                        val parts = line.split("\t", limit = 4)
                        if (parts.size < 4) null else GitCommit(
                            parts[0], parts[1],
                            (parts[2].toLongOrNull() ?: 0L) * 1000, parts[3]
                        )
                    }
                }
                val (diffCode, diffOut) = runProcess(
                    listOf(binary, "-C", root.path, "diff", "--stat"), root
                )
                if (diffCode == 0) diffStat = diffOut.trim().ifBlank { "(no unstaged changes)" }
                val porcelain = statusOut.lines().filter { it.length > 3 && !it.startsWith("##") }
                fun codes(line: String) = line.substring(0, 2)
                modified = porcelain.filter { line ->
                    codes(line) != "??" && codes(line).any { it in "MARC" }
                }.map { it.substring(3).trim() }
                deleted = porcelain.filter { codes(it).contains('D') }
                    .map { it.substring(3).trim() }
                untracked = porcelain.filter { codes(it) == "??" }
                    .map { it.substring(3).trim() }
                usedBinary = true
                notes += "Status, log and diff come from the git binary at $binary."
            } catch (e: Exception) {
                notes += "A git binary was found at $binary but it could not run here " +
                    "(${e.message?.take(140) ?: "error"}). Showing parsed .git data instead."
            }
        }
        if (!usedBinary) {
            if (binary == null) {
                notes += "No git binary found on this device, so status and diff text are " +
                    "not available. Branch, history and file changes below are parsed " +
                    "directly from the .git folder. Commit, push and pull are not supported."
            }
            commits = parseReflog(gitDir, branch)
            if (commits.isEmpty()) {
                notes += "No reflog found, so commit history cannot be listed without git."
            } else {
                notes += "History comes from the reflog (local HEAD movements), newest first."
            }
            val index = parseGitIndex(gitDir)
            if (index == null) {
                notes += "Git index missing or unsupported, so modified and untracked " +
                    "files cannot be detected without the git binary."
            } else {
                val tracked = index.map { it.path }.toSet()
                val mod = mutableListOf<String>()
                val del = mutableListOf<String>()
                var skippedLarge = 0
                var checked = 0
                for (entry in index) {
                    if (checked >= MAX_GIT_ENTRIES) {
                        notes += "Only the first $MAX_GIT_ENTRIES tracked files were checked."
                        break
                    }
                    checked++
                    val file = File(root, entry.path)
                    val typeBits = entry.mode and 0xF000
                    when {
                        !file.exists() -> del += entry.path
                        typeBits == 0xE000 -> Unit // submodule pointer, not hashed here
                        file.isDirectory -> Unit
                        file.length() > 100L * 1024 * 1024 -> skippedLarge++
                        runCatching { gitBlobSha(file) }.getOrNull() != entry.shaHex ->
                            mod += entry.path
                    }
                }
                if (skippedLarge > 0) {
                    notes += "$skippedLarge tracked file(s) over 100 MB were not hashed."
                }
                modified = mod
                deleted = del
                val un = mutableListOf<String>()
                var visited = 0
                val stack = ArrayDeque<File>()
                stack.add(root)
                while (stack.isNotEmpty() && visited < MAX_SEARCH_VISITED && un.size < 200) {
                    val dir = stack.removeLast()
                    val kids = runCatching { dir.listFiles() }.getOrNull().orEmpty()
                    for (k in kids) {
                        visited++
                        if (k.name == ".git" && k.isDirectory) continue
                        if (k.isDirectory) {
                            stack.add(k)
                        } else {
                            val rel = k.relativeTo(root).path.replace(File.separatorChar, '/')
                            if (rel !in tracked) un += rel
                            if (un.size >= 200) break
                        }
                    }
                }
                untracked = un.sorted()
                if (un.size >= 200) notes += "Untracked list stopped at 200 files."
                notes += "Modified means the file content hash differs from the git index. " +
                    "Staged changes versus HEAD are not shown without the git binary."
            }
        }

        return GitReport(
            root = root, gitDir = gitDir, branch = branch, headSha = headSha, detached = detached,
            commits = commits, remotes = parseRemotes(gitDir),
            modified = modified.take(500), untracked = untracked.take(500),
            deleted = deleted.take(500),
            gitBinary = binary, statusText = statusText, diffStat = diffStat, notes = notes
        )
    }

    // ------------------------------------------------------------------
    // Feature 25: advanced search and duplicate finder
    // ------------------------------------------------------------------

    fun metadataLine(file: File): String {
        val date = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
            .format(Date(file.lastModified()))
        val ext = file.extension.lowercase().ifBlank { "no extension" }
        return "${FileOps.formatSize(file.length())} · $date · $ext · ${FileOps.mime(file)}"
    }

    private fun snippetAround(text: String, query: String): String {
        val index = text.indexOf(query, ignoreCase = true)
        if (index < 0) return ""
        val lineStart = text.lastIndexOf('\n', index).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', index).let { if (it < 0) text.length else it }
        return text.substring(lineStart, lineEnd).trim().take(220)
    }

    private fun readTextCapped(file: File, cap: Long): String? {
        if (file.length() !in 1..cap) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.any { it.toInt() == 0 }) return null
        return String(bytes, Charsets.UTF_8)
    }

    /**
     * Bounded recursive search by name and (optionally) text content, with
     * extension, size and date filters, plus entry-name and text-content
     * search inside zip-like archives. The .git folder and the VaultX trash
     * are skipped. Caps are reported in the outcome note.
     */
    fun searchFiles(
        root: File, criteria: SearchCriteria,
        onProgress: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): SearchOutcome {
        require(root.isDirectory) { "Search folder not found" }
        val query = criteria.query.trim()
        val hits = mutableListOf<SearchHit>()
        var visited = 0
        var archivesOpened = 0
        var truncated = false
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root to 0)
        while (queue.isNotEmpty()) {
            checkCancelled(isCancelled)
            if (hits.size >= MAX_SEARCH_RESULTS || visited >= MAX_SEARCH_VISITED) {
                truncated = true
                break
            }
            val (dir, depth) = queue.removeFirst()
            val kids = runCatching { dir.listFiles() }.getOrNull().orEmpty()
            for (file in kids) {
                checkCancelled(isCancelled)
                visited++
                if (visited % 500 == 0) onProgress("Searched $visited items, ${hits.size} hit(s)…")
                if (file.isDirectory) {
                    if (depth < 12 && file.name != ".git" && file.name != ".VaultXTrash") {
                        queue.add(file to depth + 1)
                    }
                    continue
                }
                if (!file.isFile) continue
                val ext = file.extension.lowercase()
                if (criteria.extensions.isNotEmpty() && ext !in criteria.extensions) continue
                val size = file.length()
                if (criteria.minBytes != null && size < criteria.minBytes) continue
                if (criteria.maxBytes != null && size > criteria.maxBytes) continue
                val modified = file.lastModified()
                if (criteria.modifiedAfter != null && modified < criteria.modifiedAfter) continue
                if (criteria.modifiedBefore != null && modified > criteria.modifiedBefore) continue

                val nameMatch = query.isEmpty() || file.name.contains(query, ignoreCase = true)
                if (nameMatch) {
                    hits += SearchHit(file, if (query.isEmpty()) "File" else "Name match", metadataLine(file))
                } else if (criteria.searchContent && query.isNotEmpty() &&
                    (ext in textExtensions || size <= 512 * 1024)
                ) {
                    val text = readTextCapped(file, MAX_CONTENT_BYTES)
                    if (text != null && text.contains(query, ignoreCase = true)) {
                        hits += SearchHit(file, "Content match", snippetAround(text, query))
                    }
                }
                if (hits.size >= MAX_SEARCH_RESULTS) { truncated = true; break }

                if (criteria.includeZip && query.isNotEmpty() && ext in zipExtensions &&
                    archivesOpened < 100
                ) {
                    archivesOpened++
                    runCatching {
                        ZipFile(file).use { zip ->
                            var entries = 0
                            val enumeration = zip.entries()
                            while (enumeration.hasMoreElements() && entries < 2000 &&
                                hits.size < MAX_SEARCH_RESULTS
                            ) {
                                checkCancelled(isCancelled)
                                val entry = enumeration.nextElement()
                                entries++
                                if (entry.isDirectory) continue
                                if (entry.name.contains(query, ignoreCase = true)) {
                                    hits += SearchHit(
                                        file, "Zip entry",
                                        "${FileOps.formatSize(entry.size.coerceAtLeast(0))} inside ${file.name}",
                                        zipEntry = entry.name
                                    )
                                } else if (criteria.searchContent &&
                                    entry.name.substringAfterLast('.', "").lowercase() in textExtensions &&
                                    entry.size in 1..MAX_ZIP_ENTRY_BYTES
                                ) {
                                    val text = runCatching {
                                        zip.getInputStream(entry).buffered().use { input ->
                                            val cap = (MAX_ZIP_ENTRY_BYTES + 1).toInt()
                                            val buffer = ByteArray(cap)
                                            var total = 0
                                            while (total < cap) {
                                                val read = input.read(buffer, total, cap - total)
                                                if (read < 0) break
                                                total += read
                                            }
                                            if (total > MAX_ZIP_ENTRY_BYTES) null
                                            else {
                                                val bytes = buffer.copyOf(total)
                                                if (bytes.any { it.toInt() == 0 }) null
                                                else String(bytes, Charsets.UTF_8)
                                            }
                                        }
                                    }.getOrNull()
                                    if (text != null && text.contains(query, ignoreCase = true)) {
                                        hits += SearchHit(
                                            file, "Zip content", snippetAround(text, query),
                                            zipEntry = entry.name
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (hits.size >= MAX_SEARCH_RESULTS) { truncated = true; break }
            }
        }
        val note = buildString {
            append("Visited $visited item(s)")
            if (archivesOpened > 0) append(", opened $archivesOpened archive(s)")
            append(". Skipped .git and VaultX trash.")
            if (truncated) {
                append(" Stopped at the safety cap ($MAX_SEARCH_RESULTS results or " +
                    "$MAX_SEARCH_VISITED visited) — narrow the folder or filters.")
            }
            if (criteria.searchContent) {
                append(" Content search reads text files up to " +
                    "${FileOps.formatSize(MAX_CONTENT_BYTES)}.")
            }
        }
        return SearchOutcome(hits, visited, truncated, note)
    }

    /**
     * Duplicate finder: groups by size first, then hashes only same-size
     * candidates with SHA-256. Nothing is deleted here.
     */
    fun findDuplicates(
        root: File,
        onProgress: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): DuplicateOutcome {
        require(root.isDirectory) { "Folder not found" }
        val bySize = HashMap<Long, MutableList<File>>()
        var scanned = 0
        var truncated = false
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            checkCancelled(isCancelled)
            if (scanned >= MAX_SEARCH_VISITED) { truncated = true; break }
            val dir = stack.removeLast()
            val kids = runCatching { dir.listFiles() }.getOrNull().orEmpty()
            for (file in kids) {
                if (file.isDirectory) {
                    if (file.name != ".git" && file.name != ".VaultXTrash") stack.add(file)
                } else if (file.isFile && file.length() > 0) {
                    scanned++
                    bySize.getOrPut(file.length()) { mutableListOf() } += file
                    if (scanned % 1000 == 0) onProgress("Scanned $scanned files…")
                }
            }
        }
        val candidates = bySize.entries.filter { it.value.size > 1 }
            .sortedByDescending { it.key }
        val groups = mutableListOf<DuplicateGroup>()
        var hashed = 0
        for ((size, files) in candidates) {
            checkCancelled(isCancelled)
            if (hashed >= MAX_HASH_FILES) { truncated = true; break }
            val byHash = HashMap<String, MutableList<File>>()
            for (file in files) {
                checkCancelled(isCancelled)
                if (hashed >= MAX_HASH_FILES) { truncated = true; break }
                hashed++
                if (hashed % 100 == 0) onProgress("Hashing $hashed candidate file(s)…")
                val hash = runCatching { sha256Hex(file) }.getOrNull() ?: continue
                byHash.getOrPut(hash) { mutableListOf() } += file
            }
            for ((hash, dupes) in byHash) {
                if (dupes.size > 1) {
                    groups += DuplicateGroup(hash, size, dupes.sortedBy { it.path.lowercase() })
                }
            }
        }
        val sorted = groups.sortedByDescending { it.sizeEach * (it.files.size - 1) }.take(200)
        return DuplicateOutcome(sorted, scanned, hashed, truncated || groups.size > 200)
    }
}
