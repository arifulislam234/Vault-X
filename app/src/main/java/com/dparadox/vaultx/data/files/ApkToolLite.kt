package com.dparadox.vaultx.data.files

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** One entry group inside an APK (manifest, dex, assets, …) for the grouped listing. */
data class ApkEntryGroup(
    val key: String,
    val label: String,
    val count: Int,
    val bytes: Long,
    /** Entry names, capped at [ApkToolLite.GROUP_LIST_CAP]; [count] is always the true total. */
    val entries: List<String>
)

/** "Framework info" for one APK file: identity from PackageManager plus zip-level stats. */
data class ApkFrameworkInfo(
    val apk: File,
    val label: String,
    val pkg: String?,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    /** SHA-256 of the first signing certificate, colon-separated hex; null if unreadable. */
    val signatureSha256: String?,
    val apkSize: Long,
    val entryCount: Int,
    val fileCount: Int,
    val totalUncompressed: Long,
    val totalCompressed: Long,
    val dexFiles: List<String>,
    val hasResourcesArsc: Boolean,
    val hasManifest: Boolean,
    val nativeAbis: List<String>,
    val bundle: Boolean,
    val groups: List<ApkEntryGroup>,
    val notes: List<String>
)

/** Result of [ApkToolLite.decode]. Lists are capped for display; counts are exact. */
data class ApkDecodeReport(
    val apk: File,
    val outDir: File,
    val entryCount: Int,
    val extractedFiles: Int,
    val extractedBytes: Long,
    /** True when AndroidManifest.xml in [outDir] holds readable decoded text. */
    val manifestDecoded: Boolean,
    val manifestNote: String,
    val dexFiles: List<String>,
    val hasResourcesArsc: Boolean,
    val assetsCount: Int,
    val assets: List<String>,
    val nativeAbis: List<String>,
    val nativeLibCount: Int,
    val resCount: Int,
    val skippedCount: Int,
    val skipped: List<String>,
    val duplicateEntries: Int,
    val notes: List<String>
)

/** Result of [ApkToolLite.rebuild] / [ApkToolLite.rebuildAndSign]. */
data class ApkRebuildReport(
    val folder: File,
    val outApk: File,
    val fileCount: Int,
    val storedCount: Int,
    val deflatedCount: Int,
    val skippedSignatureEntries: Int,
    val skippedOther: List<String>,
    /** True when [outApk] was signed with the VaultX key (rebuildAndSign). */
    val signed: Boolean,
    val notes: List<String>
)

/**
 * apktool-style decode / rebuild for inspecting your OWN apps, own implementation.
 *
 * Honest scope — this is NOT apktool:
 * - Decode extracts the APK (it is a zip) and writes a readable decoded
 *   AndroidManifest.xml using the existing [ApkContents.decodeManifest] helper.
 *   The original binary manifest is kept beside it as AndroidManifest.binary.xml.
 * - res/*.xml files stay binary, resources.arsc is copied as-is, and classes*.dex
 *   are copied as-is by decode; real smali disassembly/assembly lives in
 *   [SmaliTools]. There is no resource recompiling.
 * - Rebuild repacks the folder into an APK (resources.arsc and .so files stored
 *   uncompressed and aligned, everything else deflated), drops the old signature
 *   entries, and puts the ORIGINAL binary manifest back — edits to the decoded
 *   manifest text are therefore NOT applied. Editing raw files (assets, native
 *   libs, dex) does carry through, because they are packed byte-for-byte.
 * - Signing reuses the public [ApkCloneSign.sign] with the persistent VaultX key.
 *   A rebuilt APK is signed by VaultX, not by the original developer: it cannot
 *   update the original install and will not pass the original app's signature
 *   checks. Nothing here bypasses any premium or signature protection.
 */
object ApkToolLite {

    /** Zip-bomb / runaway guards for decode and rebuild. */
    const val MAX_ENTRIES = 100_000
    const val MAX_ENTRY_BYTES = 1_500_000_000L
    const val MAX_TOTAL_BYTES = 3_000_000_000L
    const val GROUP_LIST_CAP = 200
    private const val LIST_CAP = 500
    private const val SKIPPED_CAP = 100

    /** Readable manifest written by decode (text). Rebuild never packs this text. */
    const val DECODED_MANIFEST = "AndroidManifest.xml"
    /** Original binary manifest preserved by decode; rebuild packs this one. */
    const val BINARY_MANIFEST = "AndroidManifest.binary.xml"
    /** Fallback name for the decoded text if [BINARY_MANIFEST] was already taken. */
    const val DECODED_MANIFEST_ALT = "AndroidManifest.decoded.xml"
    const val README_NAME = "README_VaultX.txt"

    private val DEX_RE = Regex("^classes\\d*\\.dex$")
    private val GROUP_ORDER = listOf(
        "manifest" to "AndroidManifest.xml",
        "dex" to "DEX (classes*.dex)",
        "arsc" to "resources.arsc",
        "res" to "res/",
        "assets" to "assets/",
        "lib" to "lib/ (native)",
        "metainf" to "META-INF/ (signatures)",
        "other" to "Other"
    )

    // ---- locations ----

    /** Download/VaultX_Decoded — same public-Download pattern as [ApkManager.backupDir]. */
    fun decodedRoot(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VaultX_Decoded")

    private fun decodeBaseName(apk: File): String =
        apk.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "app" }

    /** The plain Download/VaultX_Decoded/<name> folder if a previous decode left files there. */
    fun existingDecodeDir(apk: File): File? =
        File(decodedRoot(), decodeBaseName(apk)).takeIf { it.isDirectory && !it.listFiles().isNullOrEmpty() }

    /**
     * First free decode folder: Download/VaultX_Decoded/<name>, then "<name> (2)", …
     * An existing empty folder is reused; a non-empty one is never merged into.
     */
    fun suggestDecodeDir(apk: File): File {
        val root = decodedRoot()
        val base = decodeBaseName(apk)
        var candidate = File(root, base)
        var i = 2
        while (candidate.exists() && !candidate.listFiles().isNullOrEmpty()) {
            candidate = File(root, "$base ($i)")
            i++
        }
        return candidate
    }

    /** Where a rebuilt+signed APK goes: Download/VaultX_Decoded/<folder>_rebuilt.apk (unique). */
    fun suggestRebuiltApk(folder: File): File {
        val root = decodedRoot().apply { mkdirs() }
        val base = folder.name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "app" }
        return FileOps.unique(root, "${base}_rebuilt.apk")
    }

    // ---- classification ----

    private fun groupKey(name: String): String = when {
        name == "AndroidManifest.xml" -> "manifest"
        DEX_RE.matches(name) -> "dex"
        name == "resources.arsc" -> "arsc"
        name.startsWith("res/") -> "res"
        name.startsWith("assets/") -> "assets"
        name.startsWith("lib/") -> "lib"
        name.startsWith("META-INF/") -> "metainf"
        else -> "other"
    }

    private fun abiOf(name: String): String? {
        if (!name.startsWith("lib/")) return null
        val abi = name.removePrefix("lib/").substringBefore('/', "")
        return abi.ifBlank { null }
    }

    private fun isSignatureEntry(name: String): Boolean {
        val upper = name.uppercase()
        return upper.startsWith("META-INF/") &&
            (upper.endsWith(".SF") || upper.endsWith(".RSA") || upper.endsWith(".DSA") ||
                upper.endsWith(".EC") || upper == "META-INF/MANIFEST.MF")
    }

    // ---- framework info ----

    /**
     * Package/version/SDK/signature via PackageManager archive info (through the
     * existing [ApkTools.inspectFile] when [ctx] is given), plus entry counts,
     * sizes, native ABIs and the grouped entry listing read straight from the zip.
     * Throws if [apk] is not a readable zip at all.
     */
    suspend fun frameworkInfo(ctx: Context?, apk: File): ApkFrameworkInfo = withContext(Dispatchers.IO) {
        require(apk.isFile) { "APK file not found: ${apk.path}" }
        val notes = ArrayList<String>()
        val inspect = ctx?.let { ApkTools.inspectFile(it, apk) }
        if (ctx == null) notes += "No context given: package, version, SDK levels and signature were not read."
        if (inspect?.bundle == true) {
            notes += "This is a split-APK bundle: identity was read from its base APK, " +
                "while the entry listing below is the bundle container itself."
        }
        if (inspect != null && inspect.pkg == null) {
            notes += "PackageManager could not parse this file as an APK; zip-level info only."
        }

        var entryCount = 0
        var fileCount = 0
        var totalUncompressed = 0L
        var totalCompressed = 0L
        val dexFiles = ArrayList<String>()
        val abis = sortedSetOf<String>()
        var hasArsc = false
        var hasManifest = false
        val counts = HashMap<String, Int>()
        val bytes = HashMap<String, Long>()
        val names = HashMap<String, MutableList<String>>()

        ZipFile(apk).use { zip ->
            val e = zip.entries()
            while (e.hasMoreElements()) {
                val entry = e.nextElement()
                entryCount++
                if (entry.isDirectory) continue
                fileCount++
                val size = if (entry.size >= 0) entry.size else 0L
                totalUncompressed += size
                if (entry.compressedSize >= 0) totalCompressed += entry.compressedSize
                val name = entry.name
                if (DEX_RE.matches(name)) dexFiles += name
                if (name == "resources.arsc") hasArsc = true
                if (name == "AndroidManifest.xml") hasManifest = true
                abiOf(name)?.let { abis += it }
                val key = groupKey(name)
                counts[key] = (counts[key] ?: 0) + 1
                bytes[key] = (bytes[key] ?: 0L) + size
                val list = names.getOrPut(key) { ArrayList() }
                if (list.size < GROUP_LIST_CAP) list += name
            }
        }
        dexFiles.sort()
        if (!hasManifest) notes += "No AndroidManifest.xml entry — this may not be a standalone APK."
        if (dexFiles.isEmpty()) notes += "No classes*.dex at the APK root (resource-only or split APK?)."
        if (!hasArsc) notes += "No resources.arsc entry."

        ApkFrameworkInfo(
            apk = apk,
            label = inspect?.label ?: apk.nameWithoutExtension,
            pkg = inspect?.pkg,
            versionName = inspect?.versionName.orEmpty(),
            versionCode = inspect?.versionCode ?: 0L,
            minSdk = inspect?.minSdk ?: 0,
            targetSdk = inspect?.targetSdk ?: 0,
            signatureSha256 = inspect?.signatureSha256,
            apkSize = apk.length(),
            entryCount = entryCount,
            fileCount = fileCount,
            totalUncompressed = totalUncompressed,
            totalCompressed = totalCompressed,
            dexFiles = dexFiles,
            hasResourcesArsc = hasArsc,
            hasManifest = hasManifest,
            nativeAbis = abis.toList(),
            bundle = inspect?.bundle ?: false,
            groups = GROUP_ORDER.mapNotNull { (key, label) ->
                val c = counts[key] ?: return@mapNotNull null
                ApkEntryGroup(key, label, c, bytes[key] ?: 0L, names[key].orEmpty().sorted())
            },
            notes = notes
        )
    }

    // ---- decode ----

    /**
     * Extracts [apk] into [outDir] (which must be new or empty — an existing
     * non-empty folder is refused, never merged into). Zip-slip entries are
     * skipped and reported; entry-count and size caps stop zip bombs.
     * The decoded readable manifest lands in AndroidManifest.xml with the
     * original binary kept as AndroidManifest.binary.xml (see class docs).
     * Blocking — call on an IO dispatcher.
     */
    fun decode(apk: File, outDir: File, onProgress: (String) -> Unit = {}): Result<ApkDecodeReport> {
        return try {
            Result.success(decodeOrThrow(apk, outDir, onProgress))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun decodeOrThrow(apk: File, outDir: File, onProgress: (String) -> Unit): ApkDecodeReport {
        require(apk.isFile) { "APK file not found: ${apk.path}" }
        if (outDir.exists()) {
            require(outDir.isDirectory) { "Decode target exists and is not a folder: ${outDir.path}" }
            require(outDir.listFiles().isNullOrEmpty()) {
                "Decode folder is not empty, refusing to merge into it: ${outDir.path}"
            }
        }
        check(outDir.mkdirs() || outDir.isDirectory) { "Cannot create decode folder: ${outDir.path}" }
        val outCanonical = outDir.canonicalPath

        val notes = ArrayList<String>()
        val skipped = ArrayList<String>()
        var skippedCount = 0
        var entryCount = 0
        var extractedFiles = 0
        var extractedBytes = 0L
        var duplicateEntries = 0
        val seen = HashSet<String>()
        val dexFiles = ArrayList<String>()
        val assets = ArrayList<String>()
        var assetsCount = 0
        val abis = sortedSetOf<String>()
        var nativeLibCount = 0
        var resCount = 0
        var hasArsc = false
        var hasManifest = false

        onProgress("Reading ${apk.name}…")
        ZipFile(apk).use { zip ->
            // Declared sizes first: refuse early if the phone clearly cannot hold it.
            var declaredTotal = 0L
            var declaredCount = 0
            val scan = zip.entries()
            while (scan.hasMoreElements()) {
                val entry = scan.nextElement()
                declaredCount++
                if (!entry.isDirectory && entry.size > 0) declaredTotal += entry.size
            }
            require(declaredCount <= MAX_ENTRIES) {
                "Too many entries ($declaredCount > $MAX_ENTRIES); refusing to extract."
            }
            require(declaredTotal <= MAX_TOTAL_BYTES) {
                "Uncompressed size ${FileOps.formatSize(declaredTotal)} exceeds the " +
                    "${FileOps.formatSize(MAX_TOTAL_BYTES)} safety cap; refusing to extract."
            }
            val usable = outDir.usableSpace
            if (usable > 0 && declaredTotal > usable) {
                error(
                    "Not enough free space: APK expands to ${FileOps.formatSize(declaredTotal)} " +
                        "but only ${FileOps.formatSize(usable)} is free."
                )
            }

            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                entryCount++
                val rawName = entry.name
                // Treat backslashes as separators too, so "..\evil" cannot slip past.
                val name = rawName.replace('\\', '/').trimStart('/')
                if (name.isBlank()) {
                    skippedCount++
                    if (skipped.size < SKIPPED_CAP) skipped += rawName
                    continue
                }
                val target = File(outDir, name)
                val targetCanonical = target.canonicalPath
                val inside = targetCanonical == outCanonical ||
                    targetCanonical.startsWith(outCanonical + File.separator)
                if (!inside) {
                    skippedCount++
                    if (skipped.size < SKIPPED_CAP) skipped += rawName
                    continue
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }
                if (!seen.add(name)) duplicateEntries++
                target.parentFile?.mkdirs()
                var written = 0L
                try {
                    zip.getInputStream(entry).use { input ->
                        BufferedOutputStream(target.outputStream()).use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                written += n
                                require(written <= MAX_ENTRY_BYTES) {
                                    "Entry $name exceeds the ${FileOps.formatSize(MAX_ENTRY_BYTES)} per-file cap."
                                }
                                require(extractedBytes + written <= MAX_TOTAL_BYTES) {
                                    "Extracted data exceeds the ${FileOps.formatSize(MAX_TOTAL_BYTES)} safety cap."
                                }
                                output.write(buf, 0, n)
                            }
                        }
                    }
                } catch (e: Exception) {
                    target.delete()
                    throw e
                }
                extractedFiles++
                extractedBytes += written
                if (extractedFiles % 200 == 0) onProgress("Extracted $extractedFiles files…")

                when {
                    name == "AndroidManifest.xml" -> hasManifest = true
                    DEX_RE.matches(name) -> dexFiles += name
                    name == "resources.arsc" -> hasArsc = true
                    name.startsWith("assets/") -> {
                        assetsCount++
                        if (assets.size < LIST_CAP) assets += name
                    }
                    name.startsWith("lib/") -> {
                        abiOf(name)?.let { abis += it }
                        if (name.endsWith(".so", ignoreCase = true)) nativeLibCount++
                    }
                    name.startsWith("res/") -> resCount++
                }
            }
        }
        if (skippedCount > 0) {
            notes += "$skippedCount entr${if (skippedCount == 1) "y was" else "ies were"} skipped " +
                "because the path would escape the decode folder (zip-slip guard)."
        }
        if (duplicateEntries > 0) {
            notes += "$duplicateEntries duplicate entry name(s): the last copy won, as in most unzip tools."
        }

        // Readable manifest: decoded text takes the AndroidManifest.xml name,
        // the original binary is preserved for rebuild. If decoding fails, the
        // raw binary simply stays where it was extracted.
        onProgress("Decoding AndroidManifest.xml…")
        var manifestDecoded = false
        var manifestNote: String
        val extractedManifest = File(outDir, DECODED_MANIFEST)
        if (!hasManifest || !extractedManifest.isFile) {
            manifestNote = "No AndroidManifest.xml entry in this APK."
            notes += manifestNote
        } else {
            val decoded = ApkContents.decodeManifest(apk)
            val binaryBackup = File(outDir, BINARY_MANIFEST)
            when {
                decoded == null -> {
                    manifestNote = "AndroidManifest.xml could not be decoded; the raw binary was kept as-is."
                    notes += manifestNote
                }
                binaryBackup.exists() -> {
                    // Pathological APK that already contains our backup name:
                    // keep the binary manifest in place, decoded text beside it.
                    File(outDir, DECODED_MANIFEST_ALT).writeText(decoded, Charsets.UTF_8)
                    manifestDecoded = true
                    manifestNote = "Decoded manifest written to $DECODED_MANIFEST_ALT " +
                        "(this APK already contained a $BINARY_MANIFEST entry, so the binary " +
                        "manifest was left in place for rebuild)."
                    notes += manifestNote
                }
                else -> {
                    check(extractedManifest.renameTo(binaryBackup)) {
                        "Could not preserve the binary manifest as $BINARY_MANIFEST"
                    }
                    extractedManifest.writeText(decoded, Charsets.UTF_8)
                    manifestDecoded = true
                    manifestNote = "AndroidManifest.xml is readable decoded text; the original " +
                        "binary is $BINARY_MANIFEST and is what rebuild packs, so edits to " +
                        "the decoded text are NOT applied."
                    notes += manifestNote
                }
            }
        }

        dexFiles.sort()
        if (dexFiles.isEmpty()) notes += "No classes*.dex at the APK root."
        if (!hasArsc) notes += "No resources.arsc entry."
        notes += "res/*.xml files are still binary XML and resources.arsc is unmodified: " +
            "resources are not decompiled or recompiled (not full apktool)."
        notes += "classes*.dex are copied byte-for-byte; use the Smali screen to disassemble/edit/assemble."

        val readme = File(outDir, README_NAME)
        if (!readme.exists()) {
            readme.writeText(readmeText(apk), Charsets.UTF_8)
        } else {
            notes += "This APK already contained a $README_NAME; it was left untouched and " +
                "rebuild will skip it."
        }

        onProgress("Decode finished: $extractedFiles files")
        return ApkDecodeReport(
            apk = apk,
            outDir = outDir,
            entryCount = entryCount,
            extractedFiles = extractedFiles,
            extractedBytes = extractedBytes,
            manifestDecoded = manifestDecoded,
            manifestNote = manifestNote,
            dexFiles = dexFiles,
            hasResourcesArsc = hasArsc,
            assetsCount = assetsCount,
            assets = assets,
            nativeAbis = abis.toList(),
            nativeLibCount = nativeLibCount,
            resCount = resCount,
            skippedCount = skippedCount,
            skipped = skipped,
            duplicateEntries = duplicateEntries,
            notes = notes
        )
    }

    private fun readmeText(apk: File): String = """
        Decoded by VaultX ApkToolLite from ${apk.name}
        ================================================

        This is an apktool-STYLE extraction, not full apktool:
        - AndroidManifest.xml here is readable decoded text for inspection.
          The original binary manifest is AndroidManifest.binary.xml.
          Rebuild packs the BINARY manifest, so edits to the decoded
          text are NOT applied to a rebuilt APK.
        - res/*.xml files are still binary XML. resources.arsc is the
          original compiled table. Resources are not recompiled.
        - classes*.dex files are copied byte-for-byte here. Real smali
          disassembly/editing/assembly is in the Smali screen (Download/VaultX_Smali).
        - assets/, lib/ and other raw files ARE packed byte-for-byte on
          rebuild, so editing those does change the rebuilt APK.
        - Rebuild drops old META-INF signature entries and this README,
          stores resources.arsc and .so files uncompressed + aligned,
          and re-signs with the VaultX key. A rebuilt APK cannot update
          the original app install (different signing key).

        For inspecting your own apps.
    """.trimIndent() + "\n"

    // ---- rebuild ----

    /**
     * Repacks a decoded [folder] into an unsigned APK at [outApk].
     * resources.arsc and *.so entries are STORED uncompressed with their data
     * aligned (4 bytes for resources.arsc, 16 KiB for .so, so they stay
     * mmap-able); everything else is DEFLATED. Old signature entries, the
     * VaultX README and the manifest helper files are not packed; the entry
     * AndroidManifest.xml always gets binary-manifest bytes (see class docs).
     * The caller signs — see [rebuildAndSign]. Blocking, call on IO.
     */
    fun rebuild(folder: File, outApk: File, onProgress: (String) -> Unit = {}): Result<ApkRebuildReport> {
        return try {
            Result.success(rebuildOrThrow(folder, outApk, onProgress))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun isBinaryAxml(file: File): Boolean {
        if (!file.isFile || file.length() < 4) return false
        val head = ByteArray(4)
        file.inputStream().use { input ->
            var read = 0
            while (read < 4) {
                val n = input.read(head, read, 4 - read)
                if (n < 0) return false
                read += n
            }
        }
        // Binary Android XML magic: RES_XML_TYPE (0x0003) + header size 8, little-endian.
        return head[0] == 0x03.toByte() && head[1] == 0x00.toByte() &&
            head[2] == 0x08.toByte() && head[3] == 0x00.toByte()
    }

    private fun rebuildOrThrow(folder: File, outApk: File, onProgress: (String) -> Unit): ApkRebuildReport {
        require(folder.isDirectory) { "Decoded folder not found: ${folder.path}" }
        val folderCanonical = folder.canonicalPath
        val outCanonical = outApk.canonicalPath
        require(!outCanonical.startsWith(folderCanonical + File.separator)) {
            "Output APK must not be inside the folder being packed."
        }

        val notes = ArrayList<String>()
        val manifestText = File(folder, DECODED_MANIFEST)
        val manifestBinary = File(folder, BINARY_MANIFEST)
        val manifestSource: File = when {
            isBinaryAxml(manifestText) -> manifestText
            isBinaryAxml(manifestBinary) -> {
                notes += "Packed the original binary manifest ($BINARY_MANIFEST); " +
                    "edits to the decoded manifest text were not applied."
                manifestBinary
            }
            manifestText.isFile -> error(
                "AndroidManifest.xml in this folder is readable text and no binary " +
                    "$BINARY_MANIFEST was found. VaultX cannot recompile a text manifest " +
                    "into binary XML, so this folder cannot be rebuilt. Decode the APK " +
                    "again to restore the binary manifest."
            )
            else -> error("No AndroidManifest.xml in ${folder.path} — not a decoded APK folder.")
        }

        // Collect packable files: relative path -> file. Manifest first,
        // resources.arsc second (the order aapt-style tools emit), then A-Z.
        val pack = LinkedHashMap<String, File>()
        var skippedSignatureEntries = 0
        val skippedOther = ArrayList<String>()
        var totalBytes = 0L
        val allFiles = folder.walkTopDown().maxDepth(32).filter { it.isFile }.toList()
        require(allFiles.size <= MAX_ENTRIES) {
            "Folder has ${allFiles.size} files, over the $MAX_ENTRIES safety cap."
        }
        for (file in allFiles) {
            val rel = file.relativeTo(folder).path.replace(File.separatorChar, '/')
            when {
                rel == README_NAME || rel == BINARY_MANIFEST || rel == DECODED_MANIFEST_ALT ||
                    rel.startsWith("smali/") || rel.startsWith("smali_classes") -> {
                    if (skippedOther.size < SKIPPED_CAP) skippedOther += rel
                }
                isSignatureEntry(rel) -> skippedSignatureEntries++
                else -> {
                    pack[rel] = file
                    totalBytes += file.length()
                }
            }
        }
        // The manifest entry always carries binary bytes, whichever file held them.
        pack[DECODED_MANIFEST] = manifestSource
        require(totalBytes <= MAX_TOTAL_BYTES) {
            "Folder content ${FileOps.formatSize(totalBytes)} exceeds the " +
                "${FileOps.formatSize(MAX_TOTAL_BYTES)} safety cap."
        }
        val ordered = pack.entries.sortedWith(
            compareBy<Map.Entry<String, File>>(
                { entry ->
                    when (entry.key) {
                        DECODED_MANIFEST -> 0
                        "resources.arsc" -> 1
                        else -> 2
                    }
                },
                { it.key }
            )
        )
        if (ordered.none { DEX_RE.matches(it.key) }) {
            notes += "No classes*.dex packed (resource-only APK, or the dex was deleted)."
        }
        if (ordered.none { it.key == "resources.arsc" }) {
            notes += "No resources.arsc packed."
        }
        if (skippedSignatureEntries > 0) {
            notes += "Dropped $skippedSignatureEntries old signature entr" +
                (if (skippedSignatureEntries == 1) "y" else "ies") +
                " (META-INF); the rebuilt APK must be re-signed."
        }

        val parent = outApk.parentFile
        if (parent != null) check(parent.mkdirs() || parent.isDirectory) {
            "Cannot create output folder: ${parent.path}"
        }
        val tmp = File(parent, outApk.name + ".tmp-" + System.currentTimeMillis())
        var storedCount = 0
        var deflatedCount = 0
        try {
            onProgress("Packing ${ordered.size} files…")
            val counting = CountingOutputStream(BufferedOutputStream(tmp.outputStream(), 64 * 1024))
            ZipOutputStream(counting).use { zip ->
                zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                var done = 0
                for ((name, file) in ordered) {
                    val alignment = when {
                        name == "resources.arsc" -> 4
                        name.endsWith(".so", ignoreCase = true) -> 16 * 1024
                        else -> 0
                    }
                    val entry = ZipEntry(name)
                    if (file.lastModified() > 0) entry.time = file.lastModified()
                    if (alignment > 0) {
                        // STORED needs size + CRC up front.
                        val crc = CRC32()
                        BufferedInputStream(file.inputStream()).use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                crc.update(buf, 0, n)
                            }
                        }
                        entry.method = ZipEntry.STORED
                        entry.size = file.length()
                        entry.compressedSize = file.length()
                        entry.crc = crc.value
                        // Pad the local-header extra field so the entry DATA
                        // starts on the alignment boundary (zipalign-style).
                        // Flush first so the byte counter is exact: the
                        // previous entry is closed and fully written out.
                        zip.flush()
                        val nameBytes = name.toByteArray(Charsets.UTF_8).size
                        val headerBytes = 30L + nameBytes
                        val misalign = ((counting.count + headerBytes) % alignment).toInt()
                        if (misalign != 0) {
                            var extraTotal = alignment - misalign
                            if (extraTotal < 4) extraTotal += alignment
                            val extra = ByteArray(extraTotal)
                            // Extra-field id 0xd935 (alignment padding), little-endian.
                            extra[0] = 0x35
                            extra[1] = 0xD9.toByte()
                            val dataLen = extraTotal - 4
                            extra[2] = (dataLen and 0xFF).toByte()
                            extra[3] = ((dataLen shr 8) and 0xFF).toByte()
                            entry.extra = extra
                        }
                        storedCount++
                    } else {
                        entry.method = ZipEntry.DEFLATED
                        deflatedCount++
                    }
                    zip.putNextEntry(entry)
                    BufferedInputStream(file.inputStream()).use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            zip.write(buf, 0, n)
                        }
                    }
                    zip.closeEntry()
                    done++
                    if (done % 200 == 0) onProgress("Packed $done / ${ordered.size} files…")
                }
            }
            check(tmp.isFile && tmp.length() > 0) { "Rebuild produced an empty file." }
            // Sanity: the result must open as a zip with every entry present.
            ZipFile(tmp).use { zip ->
                var count = 0
                val e = zip.entries()
                while (e.hasMoreElements()) {
                    e.nextElement()
                    count++
                }
                check(count == ordered.size) { "Rebuilt APK is corrupt: $count of ${ordered.size} entries readable." }
            }
            if (outApk.exists()) outApk.delete()
            if (!tmp.renameTo(outApk)) {
                tmp.copyTo(outApk, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }

        notes += "resources.arsc and .so files stored uncompressed and aligned " +
            "(4 B / 16 KiB); other entries deflated."
        notes += "Resources were not recompiled: this is repack + sign, not full apktool. " +
            "Smali edits go through the Smali screen, which replaces the dex before rebuild."
        onProgress("Rebuild finished: ${outApk.name}")
        return ApkRebuildReport(
            folder = folder,
            outApk = outApk,
            fileCount = ordered.size,
            storedCount = storedCount,
            deflatedCount = deflatedCount,
            skippedSignatureEntries = skippedSignatureEntries,
            skippedOther = skippedOther,
            signed = false,
            notes = notes
        )
    }

    /**
     * [rebuild] plus signing with the existing public signer
     * ([ApkCloneSign.sign], V1+V2+V3, persistent VaultX key). The signed APK
     * lands at [outApk]; intermediates live in the app cache and are deleted.
     * The result is signed by VaultX, not the original developer.
     */
    suspend fun rebuildAndSign(
        ctx: Context,
        folder: File,
        outApk: File,
        onProgress: (String) -> Unit = {}
    ): Result<ApkRebuildReport> {
        val stamp = System.currentTimeMillis()
        val unsigned = File(ctx.cacheDir, "vaultx-rebuild-$stamp.apk")
        var signed: File? = null
        return try {
            val report = withContext(Dispatchers.IO) { rebuild(folder, unsigned, onProgress) }
                .getOrThrow()
            onProgress("Signing (V1+V2+V3) with the VaultX key…")
            val signedFile = ApkCloneSign.sign(
                ctx, unsigned, ApkCloneSign.Schemes(v1 = true, v2 = true, v3 = true)
            ) { onProgress(it) }
            signed = signedFile
            withContext(Dispatchers.IO) {
                val parent = outApk.parentFile
                if (parent != null) check(parent.mkdirs() || parent.isDirectory) {
                    "Cannot create output folder: ${parent.path}"
                }
                signedFile.copyTo(outApk, overwrite = true)
                check(outApk.isFile && outApk.length() > 0) { "Copying the signed APK failed." }
            }
            Result.success(
                report.copy(
                    outApk = outApk,
                    signed = true,
                    notes = report.notes + "Signed with the VaultX key (V1+V2+V3), not the " +
                        "original developer key: it cannot update the original install."
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            unsigned.delete()
            signed?.delete()
        }
    }

    /** Counts every byte written through it, for zipalign-style padding math. */
    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }
    }
}
