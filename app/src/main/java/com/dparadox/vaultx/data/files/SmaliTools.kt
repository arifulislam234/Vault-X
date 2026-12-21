package com.dparadox.vaultx.data.files

import android.content.Context
import android.os.Environment
import com.android.tools.smali.baksmali.Baksmali
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.smali.Smali
import com.android.tools.smali.smali.SmaliOptions
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

data class SmaliDisassembleReport(
    val source: File,
    val dexEntry: String,
    val outDir: File,
    val fileCount: Int,
    val notes: List<String>
)

data class SmaliAssembleReport(
    val smaliDir: File,
    val outDex: File,
    val fileCount: Int,
    val notes: List<String>
)

/**
 * Real smali disassembly / assembly using the open-source smali + baksmali
 * libraries (com.android.tools.smali, Google's maintained fork of
 * JesusFreke's smali; BSD-3-Clause / Apache-2.0).
 *
 * Flow: APK or .dex -> baksmali -> folder of editable .smali files ->
 * edit in the VaultX text editor -> smali assemble -> classes*.dex ->
 * (for an APK) the dex is copied into the decoded folder and the existing
 * [ApkToolLite.rebuildAndSign] repacks + re-signs with the VaultX key.
 *
 * Honest limits: for inspecting/editing your own apps. A rebuilt APK is
 * signed with the VaultX key, not the original developer key, so it cannot
 * update the original install and will not pass the original app's
 * signature checks. Nothing here bypasses premium or signature protection.
 * Multi-dex APKs are handled one classes*.dex at a time (pick the entry);
 * the other dex files are packed unchanged.
 */
object SmaliTools {

    /** API level used for opcode tables; permissive for modern dex files. */
    private const val API_LEVEL = 34

    /** Parallel jobs kept low: disassembly is memory-hungry on a 4 GB phone. */
    private val jobs: Int
        get() = Runtime.getRuntime().availableProcessors().coerceIn(1, 2)

    private val DEX_RE = Regex("^classes\\d*\\.dex$")

    fun isApk(file: File): Boolean =
        file.extension.lowercase() in setOf("apk", "apks", "xapk")

    fun isDex(file: File): Boolean = file.extension.equals("dex", true)

    /** classes*.dex entries inside an APK, or the file itself for a .dex. */
    fun dexEntries(source: File): List<String> = when {
        isDex(source) -> listOf(source.name)
        isApk(source) -> DexParser.dexEntriesInApk(source)
        else -> emptyList()
    }

    /** Download/VaultX_Smali — visible, editable, same pattern as VaultX_Decoded. */
    fun smaliRoot(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VaultX_Smali")

    private fun safeName(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "app" }

    /**
     * Where the .smali tree for one dex entry lives:
     * Download/VaultX_Smali/<source>/<classes|classes2|…>/
     */
    fun workDir(source: File, dexEntry: String): File =
        File(File(smaliRoot(), safeName(source.nameWithoutExtension)), safeName(dexEntry.removeSuffix(".dex")))

    /** Where the assembled dex lands, beside the work folders. */
    fun assembledDex(source: File, dexEntry: String): File =
        File(File(smaliRoot(), safeName(source.nameWithoutExtension)), safeName(dexEntry))

    /** Existing .smali tree for this source/entry, if a previous disassembly left one. */
    fun existingWorkDir(source: File, dexEntry: String): File? =
        workDir(source, dexEntry).takeIf { dir ->
            dir.isDirectory && dir.walkTopDown().any { it.isFile && it.extension == "smali" }
        }

    fun countSmaliFiles(dir: File): Int =
        if (!dir.isDirectory) 0
        else dir.walkTopDown().count { it.isFile && it.extension == "smali" }

    /**
     * Lists .smali files under [dir], optionally filtered by [query] matching
     * the relative path or (for small files) the file content. Capped so a
     * huge app cannot freeze the UI; refine the search instead.
     */
    fun listSmaliFiles(dir: File, query: String, cap: Int = 1000): Pair<List<File>, Int> {
        if (!dir.isDirectory) return emptyList<File>() to 0
        val q = query.trim().lowercase()
        val all = dir.walkTopDown()
            .filter { it.isFile && it.extension == "smali" }
            .sortedBy { it.relativeTo(dir).path.lowercase() }
            .toList()
        if (q.isEmpty()) return all.take(cap) to all.size
        val matches = ArrayList<File>()
        for (f in all) {
            val rel = f.relativeTo(dir).path
            val hit = rel.lowercase().contains(q) ||
                (f.length() in 1..512_000 && runCatching {
                    f.readText(Charsets.UTF_8).lowercase().contains(q)
                }.getOrDefault(false))
            if (hit) matches += f
        }
        return matches.take(cap) to matches.size
    }

    /**
     * Baksmali one dex entry of [source] (APK entry or a plain .dex file)
     * into [outDir]. An existing tree in [outDir] is deleted first — but only
     * if [outDir] is inside [smaliRoot], so this can never wipe user folders.
     * Blocking — call on an IO dispatcher.
     */
    fun disassemble(
        source: File,
        dexEntry: String,
        outDir: File,
        onProgress: (String) -> Unit = {}
    ): Result<SmaliDisassembleReport> = runCatching {
        require(source.isFile) { "Source file not found: ${source.path}" }
        val rootCanonical = smaliRoot().canonicalPath
        val outCanonical = outDir.canonicalPath
        require(outCanonical.startsWith(rootCanonical + File.separator)) {
            "Smali output must stay inside ${smaliRoot().path}"
        }
        if (outDir.exists()) {
            onProgress("Removing previous smali output…")
            check(outDir.deleteRecursively()) { "Could not clear previous output: ${outDir.path}" }
        }
        check(outDir.mkdirs() || outDir.isDirectory) { "Cannot create folder: ${outDir.path}" }

        onProgress("Loading $dexEntry…")
        val opcodes = Opcodes.forApi(API_LEVEL)
        val dexFile = if (isDex(source)) {
            DexFileFactory.loadDexFile(source, opcodes)
        } else {
            require(DEX_RE.matches(dexEntry)) { "Not a dex entry name: $dexEntry" }
            DexFileFactory.loadDexEntry(source, dexEntry, true, opcodes)?.dexFile
                ?: error("$dexEntry not found inside ${source.name}")
        }

        onProgress("Disassembling to smali (this can take a while on big apps)…")
        val options = BaksmaliOptions().apply {
            apiLevel = API_LEVEL
            debugInfo = true
            localsDirective = true
            sequentialLabels = true
        }
        val ok = Baksmali.disassembleDexFile(dexFile, outDir, jobs, options)
        val count = countSmaliFiles(outDir)
        check(count > 0) { "Baksmali produced no .smali files (empty or unreadable dex?)." }
        val notes = ArrayList<String>()
        if (!ok) {
            notes += "Baksmali reported errors for some classes; the files that were " +
                "written are usable, but assembling them back may fail or lose those classes."
        }
        notes += "Edit .smali files, then Assemble. For your own apps; a rebuilt APK " +
            "is signed with the VaultX key and cannot update the original install."
        onProgress("Disassembled $count smali files")
        SmaliDisassembleReport(source, dexEntry, outDir, count, notes)
    }

    /**
     * Assemble a .smali folder back into a dex at [outDex].
     * Assembler errors are captured and included in the failure message.
     * Blocking — call on an IO dispatcher.
     */
    fun assemble(
        smaliDir: File,
        outDex: File,
        onProgress: (String) -> Unit = {}
    ): Result<SmaliAssembleReport> = runCatching {
        require(smaliDir.isDirectory) { "Smali folder not found: ${smaliDir.path}" }
        val count = countSmaliFiles(smaliDir)
        require(count > 0) { "No .smali files in ${smaliDir.path} — disassemble first." }
        outDex.parentFile?.let { check(it.mkdirs() || it.isDirectory) { "Cannot create ${it.path}" } }
        val tmp = File(outDex.parentFile, outDex.name + ".tmp-" + System.currentTimeMillis())
        onProgress("Assembling $count smali files…")
        val options = SmaliOptions().apply {
            apiLevel = API_LEVEL
            outputDexFile = tmp.path
            jobs = this@SmaliTools.jobs
            verboseErrors = true
        }
        // The assembler prints errors to stderr; capture them for the UI.
        val captured = ByteArrayOutputStream()
        val oldErr = System.err
        val ok = try {
            System.setErr(PrintStream(captured, true, "UTF-8"))
            Smali.assemble(options, listOf(smaliDir.path))
        } finally {
            System.setErr(oldErr)
        }
        val log = captured.toString("UTF-8").trim()
        if (!ok || !tmp.isFile || tmp.length() == 0L) {
            tmp.delete()
            error(
                "Smali assembly failed." +
                    if (log.isNotBlank()) "\n" + log.take(4000) else " Check the edited .smali files for syntax errors."
            )
        }
        if (outDex.exists()) outDex.delete()
        if (!tmp.renameTo(outDex)) {
            tmp.copyTo(outDex, overwrite = true)
            tmp.delete()
        }
        onProgress("Assembled ${outDex.name} (${FileOps.formatSize(outDex.length())})")
        SmaliAssembleReport(
            smaliDir, outDex, count,
            listOf(
                "Assembled from $count .smali files." +
                    if (log.isNotBlank()) " Assembler warnings:\n" + log.take(2000) else ""
            )
        )
    }

    /**
     * Full APK flow: take the assembled [dexFile], copy it into the decoded
     * folder of [apk] as [dexEntry] (decoding first if needed), then repack
     * + re-sign via [ApkToolLite.rebuildAndSign]. Other dex entries and all
     * other files are packed unchanged. The result is signed with the
     * VaultX key and cannot update the original install.
     */
    suspend fun rebuildApkWithDex(
        ctx: Context,
        apk: File,
        dexEntry: String,
        dexFile: File,
        onProgress: (String) -> Unit = {}
    ): Result<ApkRebuildReport> {
        return try {
            require(isApk(apk)) { "Not an APK: ${apk.name}" }
            require(DEX_RE.matches(dexEntry)) { "Not a dex entry name: $dexEntry" }
            require(dexFile.isFile && dexFile.length() > 0) {
                "Assembled dex not found — assemble the smali first."
            }
            val folder = ApkToolLite.existingDecodeDir(apk) ?: run {
                onProgress("Decoding APK first…")
                val target = ApkToolLite.suggestDecodeDir(apk)
                ApkToolLite.decode(apk, target, onProgress).getOrThrow()
                target
            }
            onProgress("Replacing $dexEntry in the decoded folder…")
            val dest = File(folder, dexEntry)
            dexFile.copyTo(dest, overwrite = true)
            check(dest.length() == dexFile.length()) { "Copying $dexEntry into the decoded folder failed." }
            val out = ApkToolLite.suggestRebuiltApk(folder)
            val report = ApkToolLite.rebuildAndSign(ctx, folder, out, onProgress).getOrThrow()
            Result.success(
                report.copy(
                    notes = report.notes + "$dexEntry was replaced with the assembled smali dex; " +
                        "other dex files were packed unchanged. Signed with the VaultX key — " +
                        "it cannot update the original install."
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
