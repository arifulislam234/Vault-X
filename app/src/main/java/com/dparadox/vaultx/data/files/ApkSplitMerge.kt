package com.dparadox.vaultx.data.files

import android.content.Context
import android.os.Build
import com.reandroid.apk.ApkBundle
import com.reandroid.apk.ApkModule
import com.reandroid.archive.writer.ZipAligner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

data class MergeResult(
    val file: File,
    val mergedModules: Int,
    val skipped: List<String>,
    val obbIgnored: Int
)

/**
 * Split-APK bundle (.apks/.apkm/.xapk) -> one standalone APK.
 * Uses ARSCLib's ApkBundle.mergeModules() (the same engine APKEditor uses):
 * resource tables and manifests of base + splits are merged properly, then the
 * result is signed V1+V2+V3 with the persistent VaultX key.
 *
 * Honest limits: the merged APK has a different signature, so it cannot update
 * the original install and Play Integrity / signature checks will fail. Apps
 * that load dynamic feature modules at runtime may still misbehave. Splits for
 * other CPU architectures are skipped; .obb expansion files inside an .xapk
 * are NOT included.
 */
object ApkSplitMerge {

    val BUNDLE_EXTENSIONS = setOf("apks", "apkm", "xapk")

    fun isBundle(f: File): Boolean = f.isFile && f.extension.lowercase() in BUNDLE_EXTENSIONS

    private val ARCH_TOKENS = listOf(
        "arm64_v8a" to "arm64-v8a", "arm64-v8a" to "arm64-v8a",
        "armeabi_v7a" to "armeabi-v7a", "armeabi-v7a" to "armeabi-v7a",
        "x86_64" to "x86_64", "x86" to "x86"
    )

    private fun archOf(name: String): String? {
        val n = name.lowercase()
        // x86_64 must win over x86, so check longer tokens first
        return ARCH_TOKENS.sortedByDescending { it.first.length }
            .firstOrNull { n.contains(it.first) }?.second
    }

    suspend fun merge(ctx: Context, bundle: File, onProgress: (String) -> Unit): MergeResult =
        withContext(Dispatchers.IO) {
            require(bundle.isFile) { "Bundle file not found" }
            require(isBundle(bundle)) { "Not a split-APK bundle (.apks/.apkm/.xapk)" }

            val workDir = File(ctx.cacheDir, "merge-${System.currentTimeMillis()}").apply { mkdirs() }
            val modulesDir = File(workDir, "modules").apply { mkdirs() }
            var merged: ApkModule? = null
            var apkBundle: ApkBundle? = null
            try {
                onProgress("Reading bundle…")
                coroutineContext.ensureActive()
                val deviceAbis = Build.SUPPORTED_ABIS.toList()
                val skipped = ArrayList<String>()
                var obbIgnored = 0
                var apkCount = 0
                ZipFile(bundle).use { zip ->
                    val entries = zip.entries().toList()
                        .filter { !it.isDirectory }
                    obbIgnored = entries.count { it.name.lowercase().endsWith(".obb") }
                    val apkEntries = entries.filter { it.name.lowercase().endsWith(".apk") }
                    require(apkEntries.isNotEmpty()) {
                        "No APK files inside this bundle. It may be damaged or not a real .${bundle.extension.lowercase()} file."
                    }
                    for (entry in apkEntries) {
                        coroutineContext.ensureActive()
                        // flatten: only the file name, never a path from the zip
                        val name = File(entry.name).name
                        if (name.isBlank()) continue
                        val arch = archOf(name)
                        if (arch != null && arch !in deviceAbis) {
                            skipped += "$name (other CPU: $arch)"
                            continue
                        }
                        val out = FileOps.unique(modulesDir, name)
                        zip.getInputStream(entry).use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                        apkCount++
                    }
                }
                require(apkCount > 0) { "No APK for this device's CPU (${deviceAbis.joinToString()}) inside the bundle." }
                val moduleFiles = modulesDir.listFiles().orEmpty().filter { it.isFile }
                val hasBase = moduleFiles.any {
                    val n = it.name.lowercase()
                    n == "base.apk" || n == "master.apk" || !n.startsWith("split")
                }
                require(hasBase) { "No base.apk inside the bundle, so there is nothing to merge the splits into." }

                onProgress("Merging ${moduleFiles.size} APKs…")
                coroutineContext.ensureActive()
                val b = ApkBundle()
                apkBundle = b
                b.loadApkDirectory(modulesDir)
                val mod = b.mergeModules()
                merged = mod
                mod.setLoadDefaultFramework(false)
                val manifest = mod.androidManifest
                val minSdk = manifest?.let { runCatching { it.minSdkVersion }.getOrNull() }
                sanitizeManifest(mod)

                onProgress("Writing merged APK…")
                coroutineContext.ensureActive()
                ApkCloneSign.stripSignatureEntries(mod)
                mod.uncompressedFiles.addPath("resources.arsc")
                runCatching { mod.zipEntryMap.getInputSource("resources.arsc")?.isUncompressed = true }
                val unsigned = File(workDir, "unsigned.apk")
                val writer = mod.createApkFileWriter(unsigned)
                runCatching { writer.zipAligner?.setFileAlignment(ZipAligner.PREDICATE_NATIVE_LIBS, 16384) }
                writer.write()
                check(unsigned.isFile && unsigned.length() > 0) { "Writing the merged APK failed" }

                onProgress("Signing (V1+V2+V3)…")
                coroutineContext.ensureActive()
                val outDir = ApkManager.backupDir().apply { mkdirs() }
                val baseName = bundle.nameWithoutExtension
                    .replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "merged" }
                val out = FileOps.unique(outDir, "${baseName}_merged.apk")
                try {
                    ApkCloneSign.signFile(
                        ctx, unsigned, out,
                        ApkCloneSign.Schemes(v1 = true, v2 = true, v3 = true), minSdk
                    )
                } catch (e: Exception) {
                    out.delete()
                    throw e
                }
                MergeResult(out, moduleFiles.size, skipped, obbIgnored)
            } finally {
                runCatching { merged?.destroy() }
                runCatching { apkBundle?.modules?.forEach { runCatching { it.destroy() } } }
                workDir.deleteRecursively()
            }
        }

    /**
     * mergeModules() already sanitizes split attributes; this is a belt-and-braces
     * pass removing anything split-specific that survived, so Android does not
     * refuse the standalone APK for missing splits.
     */
    private fun sanitizeManifest(mod: ApkModule) {
        val manifest = runCatching { mod.androidManifest }.getOrNull() ?: return
        val root = runCatching { manifest.manifestElement }.getOrNull() ?: return
        val dropNames = setOf(
            "isSplitRequired", "split", "isFeatureSplit", "configForSplit",
            "requiredSplitTypes", "splitTypes", "isolatedSplits"
        )
        val dropIds = setOf(0x0101064e, 0x0101064f)
        val attrs = ArrayList<com.reandroid.arsc.chunk.xml.ResXmlAttribute>()
        val it = runCatching { root.getAttributes() }.getOrNull() ?: return
        while (it.hasNext()) runCatching { it.next() }.getOrNull()?.let { a -> attrs += a }
        attrs.filter { a ->
            runCatching { a.nameId }.getOrDefault(0) in dropIds ||
                runCatching { a.name }.getOrNull() in dropNames
        }.forEach { a -> runCatching { root.removeAttribute(a) } }
        runCatching { manifest.refresh() }
    }
}
