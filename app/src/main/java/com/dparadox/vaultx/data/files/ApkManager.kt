package com.dparadox.vaultx.data.files

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/** An app that is installed on this phone. [apkPaths] holds base.apk first, then the split APKs (if any). */
data class InstalledApp(
    val pkg: String, val label: String, val versionName: String, val versionCode: Long,
    val size: Long, val installTime: Long, val updateTime: Long, val system: Boolean, val apkPaths: List<String>,
    val enabled: Boolean = true
) {
    val split: Boolean get() = apkPaths.size > 1
}

/** An .apk file somewhere on the storage. Package info is read from the file itself; [pkg] is null for a broken file. */
data class ApkFile(
    val file: File, val pkg: String?, val label: String, val versionName: String, val versionCode: Long,
    val size: Long, val modified: Long, val installedVersion: String?
) {
    /** True for split-APK bundles (.apks/.apkm/.xapk) that can be merged into one APK. */
    val bundle: Boolean get() = file.extension.lowercase() in ApkSplitMerge.BUNDLE_EXTENSIONS
}

/**
 * Installed apps and APK files. Everything here only READS the originals: an extracted / backed up APK is always
 * written as a new file (a numbered name if the name is taken); the source is never changed.
 *
 * Seeing every installed app on Android 11+ needs the QUERY_ALL_PACKAGES permission, which Vault X declares.
 */
object ApkManager {
    const val APK_MIME = "application/vnd.android.package-archive"

    /** Where "Extract APK" puts its files. */
    fun backupDir(): File = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VaultX_APKs")

    private fun versionCodeOf(p: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()

    private fun pathsOf(ai: ApplicationInfo): List<String> = listOfNotNull(ai.sourceDir) + (ai.splitSourceDirs?.toList().orEmpty())

    suspend fun listInstalled(ctx: Context): List<InstalledApp> = withContext(Dispatchers.IO) {
        val pm = ctx.packageManager
        val infos = if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
                    else @Suppress("DEPRECATION") pm.getInstalledPackages(0)
        infos.mapNotNull { p ->
            val ai = p.applicationInfo ?: return@mapNotNull null
            val paths = pathsOf(ai)
            InstalledApp(
                pkg = p.packageName,
                label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(p.packageName),
                versionName = p.versionName.orEmpty(), versionCode = versionCodeOf(p),
                size = paths.sumOf { File(it).length() },
                installTime = p.firstInstallTime, updateTime = p.lastUpdateTime,
                system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0,
                apkPaths = paths,
                enabled = ai.enabled
            )
        }
    }

    fun iconOf(ctx: Context, pkg: String): Drawable? = runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()

    /** Finds .apk files on the shared storage (hidden folders and Android/data, Android/obb are skipped). */
    suspend fun scanApkFiles(ctx: Context, limit: Int = 3000): List<ApkFile> = withContext(Dispatchers.IO) {
        val root = Environment.getExternalStorageDirectory()
        val skip = setOf(File(root, "Android/data").path, File(root, "Android/obb").path)
        val found = ArrayList<File>()
        root.walkTopDown().onEnter { d -> !d.name.startsWith(".") && d.path !in skip }.forEach { f ->
            coroutineContext.ensureActive()
            if (found.size < limit && f.isFile &&
                (f.extension.equals("apk", true) || f.extension.lowercase() in ApkSplitMerge.BUNDLE_EXTENSIONS)) found += f
        }
        val pm = ctx.packageManager
        found.map { f ->
            val info = if (f.extension.lowercase() in ApkSplitMerge.BUNDLE_EXTENSIONS) {
                val base = extractBaseApk(ctx, f)
                try { base?.let { readArchive(pm, it) } } finally { base?.delete() }
            } else readArchive(pm, f)
            val installed = info?.packageName?.let { runCatching { pm.getPackageInfo(it, 0).versionName }.getOrNull() }
            ApkFile(
                f, info?.packageName,
                label = info?.applicationInfo?.let { runCatching { it.loadLabel(pm).toString() }.getOrNull() } ?: f.nameWithoutExtension,
                versionName = info?.versionName.orEmpty(), versionCode = info?.let { versionCodeOf(it) } ?: 0L,
                size = f.length(), modified = f.lastModified(), installedVersion = installed
            )
        }
    }

    private fun readArchive(pm: PackageManager, f: File): PackageInfo? = runCatching {
        val p = if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(f.path, PackageManager.PackageInfoFlags.of(0L))
                else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(f.path, 0)
        p?.applicationInfo?.let { it.sourceDir = f.path; it.publicSourceDir = f.path }
        p
    }.getOrNull()

    fun iconOfFile(ctx: Context, f: File): Drawable? = runCatching {
        if (f.extension.lowercase() in ApkSplitMerge.BUNDLE_EXTENSIONS) {
            val base = extractBaseApk(ctx, f)
            try { base?.let { readArchive(ctx.packageManager, it)?.applicationInfo?.loadIcon(ctx.packageManager) } }
            finally { base?.delete() }
        } else readArchive(ctx.packageManager, f)?.applicationInfo?.loadIcon(ctx.packageManager)
    }.getOrNull()

    /** Extracts base.apk (or the first non-split APK) from a bundle to a temp file so its label/icon can be read. */
    internal fun extractBaseApk(ctx: Context, bundle: File): File? = runCatching {
        ZipFile(bundle).use { zip ->
            val apks = zip.entries().toList().filter { !it.isDirectory && it.name.lowercase().endsWith(".apk") }
            val entry = apks.firstOrNull { File(it.name).name.lowercase() in setOf("base.apk", "master.apk") }
                ?: apks.firstOrNull { !File(it.name).name.lowercase().startsWith("split") }
                ?: apks.firstOrNull() ?: return null
            val dir = File(ctx.cacheDir, "bundle_peek").apply { mkdirs() }
            val out = File.createTempFile("base", ".apk", dir)
            zip.getInputStream(entry).use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            out
        }
    }.getOrNull()

    private fun safeName(s: String) = s.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "app" }

    /**
     * Copies the APK(s) of an installed app to [dir] as a NEW file: a plain .apk, or for an app that is split into several
     * APKs one .apks bundle (a zip of base.apk + the splits, which split-APK installers can read). Returns the new file.
     */
    suspend fun extract(app: InstalledApp, dir: File): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val base = "${safeName(app.label)}_${safeName(app.versionName.ifBlank { app.versionCode.toString() })}"
        if (!app.split) {
            val out = FileOps.unique(dir, "$base.apk")
            File(app.apkPaths.first()).inputStream().use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            out
        } else {
            val out = FileOps.unique(dir, "$base.apks")
            ZipOutputStream(out.outputStream().buffered()).use { z ->
                z.setLevel(Deflater.NO_COMPRESSION)   // APKs are already compressed
                app.apkPaths.forEach { p ->
                    coroutineContext.ensureActive()
                    z.putNextEntry(ZipEntry(File(p).name))
                    File(p).inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
            out
        }
    }

    /** A temporary copy in the cache that can be shared (the original in /data/app stays where it is). */
    suspend fun shareCopy(ctx: Context, app: InstalledApp): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "apk_share")
        dir.deleteRecursively(); dir.mkdirs()
        extract(app, dir)
    }

    private fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)

    fun share(ctx: Context, f: File) {
        val mime = if (f.extension.equals("apk", true)) APK_MIME else "application/octet-stream"
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri(ctx, f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Share APK").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** @return a message to show when installing could not start (for example the permission is missing), else null */
    fun install(ctx: Context, f: File): String? {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Allow Vault X to install apps, then tap Install again"
        }
        return runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, f), APK_MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            null
        }.getOrElse { it.message ?: "Cannot start the installer" }
    }

    fun uninstall(ctx: Context, pkg: String) {
        ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun appInfo(ctx: Context, pkg: String) {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
