package com.dparadox.vaultx.data.files

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** What the downgrade dialog shows before anything is installed. */
data class DowngradeInfo(
    val apk: File,
    val label: String,
    val pkg: String?,
    val apkVersionName: String,
    val apkVersionCode: Long,
    val installedVersionName: String?,
    val installedVersionCode: Long?,
    val system: Boolean,
    val splitInstalled: Boolean,
    val bundle: Boolean
) {
    val installed: Boolean get() = installedVersionCode != null
    val older: Boolean get() = installed && apkVersionCode < (installedVersionCode ?: 0L)
    val sameVersion: Boolean get() = installed && apkVersionCode == installedVersionCode
}

/**
 * Force-downgrade an installed app to an older APK, keeping its data.
 *
 * Android's normal installer refuses older versions; the shell can do it with
 * `pm install -d -r` (allow downgrade + replace, data kept). That needs a privileged
 * shell, so this runs through Shizuku (uid 2000) or Root, whichever is available.
 *
 * Hard limits, by Android's design (surfaced in the UI before confirming):
 *  - the APK must be signed with the same key as the installed app;
 *  - app data stays, but data written by the newer version can crash the older one;
 *  - system apps are harder: the shell may refuse, or only the updated copy rolls back;
 *  - a single APK cannot replace an app installed as splits (and vice versa).
 */
object ApkDowngrade {

    private val BUNDLE_EXTS = setOf("apks", "xapk", "apkm")

    private fun versionCodeOf(p: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()

    private fun archiveInfo(pm: PackageManager, f: File): PackageInfo? = runCatching {
        val p = if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(f.path, PackageManager.PackageInfoFlags.of(0L))
                else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(f.path, 0)
        p?.applicationInfo?.let { it.sourceDir = f.path; it.publicSourceDir = f.path }
        p
    }.getOrNull()

    private fun installedInfo(pm: PackageManager, pkg: String): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
        else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, 0)
    }.getOrNull()

    /** Reads the APK file and the installed app (if any) it would replace. */
    suspend fun inspect(ctx: Context, apk: File): DowngradeInfo = withContext(Dispatchers.IO) {
        val pm = ctx.packageManager
        val bundle = apk.extension.lowercase() in BUNDLE_EXTS
        val info = if (bundle) null else archiveInfo(pm, apk)
        val pkg = info?.packageName
        val installed = pkg?.let { installedInfo(pm, it) }
        val ai = installed?.applicationInfo
        DowngradeInfo(
            apk = apk,
            label = info?.applicationInfo?.let { runCatching { it.loadLabel(pm).toString() }.getOrNull() }
                ?: apk.nameWithoutExtension,
            pkg = pkg,
            apkVersionName = info?.versionName.orEmpty(),
            apkVersionCode = info?.let { versionCodeOf(it) } ?: 0L,
            installedVersionName = installed?.versionName,
            installedVersionCode = installed?.let { versionCodeOf(it) },
            system = ai != null &&
                (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0,
            splitInstalled = (ai?.splitSourceDirs?.isNotEmpty() == true),
            bundle = bundle
        )
    }

    /** "shizuku" / "root" when a privileged shell can be used right now, else null. */
    fun backend(): String? = when {
        PrivilegedAccess.mode == PrivilegedAccess.SHIZUKU &&
            PrivilegedAccess.shizukuRunning() && PrivilegedAccess.shizukuGranted() -> PrivilegedAccess.SHIZUKU
        PrivilegedAccess.mode == PrivilegedAccess.ROOT -> PrivilegedAccess.ROOT
        PrivilegedAccess.shizukuRunning() && PrivilegedAccess.shizukuGranted() -> PrivilegedAccess.SHIZUKU
        else -> null
    }

    /** Raw pm output without the Java stack trace, capped so the dialog stays readable. */
    private fun trimRaw(raw: String): String {
        val lines = raw.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("at ") && !it.startsWith("... ") }
            .distinct()
        val joined = lines.joinToString("\n")
        return if (joined.length <= 1500) joined
        else joined.take(1500).trimEnd() + "\n… (output trimmed)"
    }

    private fun friendlyError(raw: String): String {
        val r = raw.trim()
        val hint = when {
            r.contains("INSTALL_FAILED_VERSION_DOWNGRADE") ->
                "Android still refused the downgrade. This can happen for system apps or when the shell lacks permission."
            r.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || r.contains("signatures do not match") ->
                "Signature mismatch: this APK is not signed with the same key as the installed app, so it cannot replace it."
            r.contains("INSTALL_FAILED_MISSING_SPLIT") || r.contains("split") ->
                "Split APK problem: the installed app uses split APKs, a single APK cannot replace it."
            r.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") ->
                "Not enough free storage to install."
            r.contains("INSTALL_FAILED_INVALID_APK") || r.contains("INSTALL_PARSE_FAILED") ->
                "This file is not a valid APK for this phone."
            r.contains("INSTALL_FAILED_USER_RESTRICTED") || r.contains("not allowed") ->
                "The install was blocked by the system or a device policy."
            r.contains("avc:") || r.contains("Unable to open file") || r.contains("Can't open file") ->
                "Android could not read the APK file from storage (SELinux). Vault X stages the APK in /data/local/tmp before installing; if this still appears, check free space and try again."
            else -> "The downgrade failed. Details from Android are below."
        }
        return listOfNotNull(hint, trimRaw(r).ifBlank { null }).joinToString("\n\n")
    }

    /**
     * Runs the downgrade. Returns a result line on success; throws with a readable
     * message (raw `pm` output included) on failure. Data is kept (`-r` replace).
     */
    suspend fun downgrade(ctx: Context, info: DowngradeInfo, onProgress: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            require(!info.bundle) {
                "This is a split-APK bundle (.${info.apk.extension.lowercase()}). Downgrading from a bundle is not supported yet — use a single .apk file."
            }
            val pkg = info.pkg ?: error("Cannot read this APK file, so its package is unknown.")
            require(info.installed) { "$pkg is not installed, so there is nothing to downgrade. Use Install instead." }
            require(!info.splitInstalled) {
                "The installed app is split into several APKs. A single APK cannot replace it, so downgrading it this way is not supported."
            }
            require(info.apk.isFile) { "APK file not found: ${info.apk.path}" }

            onProgress("Checking Shizuku / Root…")
            val runMode = backend() ?: run {
                // Root is only probed last: asking `su` can pop a prompt, Shizuku never does.
                if (PrivilegedAccess.rootAvailable()) PrivilegedAccess.ROOT
                else error(
                    "No privileged shell available. Start Shizuku and grant Vault X permission " +
                        "(Settings → System file access), or enable Root there, then try again."
                )
            }

            // SELinux: system_server cannot read APKs from shared storage (fuse) —
            // real-device error: avc denied read, "Consider using a file under
            // /data/local/tmp/". So ALWAYS stage into /data/local/tmp via the
            // privileged shell first, then install from there.
            // If the APK lives in another app's private folder the shell cannot read
            // it either, so first copy it to Download/VaultX_APKs ourselves.
            val shared = info.apk.path.startsWith("/storage/emulated/") || info.apk.path.startsWith("/sdcard/")
            var staged: File? = null
            val sourceFile = if (shared) info.apk else {
                onProgress("Preparing APK\u2026")
                val dir = ApkManager.backupDir().apply { mkdirs() }
                File(dir, "vaultx-downgrade-tmp.apk").also { tmp ->
                    info.apk.inputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                    staged = tmp
                }
            }
            val safeName = pkg.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val tmpPath = "/data/local/tmp/vaultx_downgrade_$safeName.apk"

            try {
                onProgress("Staging APK\u2026")
                try {
                    PrivilegedAccess.execAs(
                        runMode,
                        "cp ${PrivilegedAccess.quote(sourceFile.path)} ${PrivilegedAccess.quote(tmpPath)}" +
                            " && chmod 644 ${PrivilegedAccess.quote(tmpPath)}",
                        timeoutMs = 120_000L
                    )
                } catch (e: Exception) {
                    error(
                        "Could not stage the APK in /data/local/tmp (needed so Android can read it). " +
                            "Check free space and that Shizuku/Root is still running, then try again.\n\n" +
                            trimRaw(e.message ?: "")
                    )
                }
                onProgress(
                    if (runMode == PrivilegedAccess.SHIZUKU) "Downgrading via Shizuku\u2026" else "Downgrading via Root\u2026"
                )
                val out = try {
                    PrivilegedAccess.execAs(
                        runMode,
                        "pm install -d -r --user 0 ${PrivilegedAccess.quote(tmpPath)}",
                        timeoutMs = 180_000L
                    )
                } catch (e: Exception) {
                    error(friendlyError(e.message ?: "Downgrade failed"))
                }
                if (!out.contains("Success", ignoreCase = true)) error(friendlyError(out))

                onProgress("Verifying\u2026")
                val now = installedInfo(ctx.packageManager, pkg)
                val nowCode = now?.let { versionCodeOf(it) }
                when {
                    nowCode == info.apkVersionCode ->
                        "Downgraded ${info.label} to v${info.apkVersionName.ifBlank { "?" }} (${info.apkVersionCode}). App data was kept."
                    nowCode != null ->
                        "Install reported success, but ${info.label} is now v${now.versionName.orEmpty()} ($nowCode), " +
                            "not v${info.apkVersionName.ifBlank { "?" }} (${info.apkVersionCode})."
                    else -> "Install reported success, but $pkg no longer appears installed."
                }
            } finally {
                runCatching {
                    PrivilegedAccess.execAs(runMode, "rm -f ${PrivilegedAccess.quote(tmpPath)}", timeoutMs = 30_000L)
                }
                staged?.let { runCatching { it.delete() } }
            }
        }
}
