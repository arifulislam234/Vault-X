@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.data.HashBaseline
import com.dparadox.vaultx.data.SavedWorkflow
import com.dparadox.vaultx.data.ToolCatalog
import com.dparadox.vaultx.data.WorkflowStep
import com.dparadox.vaultx.data.WorkflowStepType
import com.dparadox.vaultx.data.WorkspaceMode
import com.dparadox.vaultx.data.WorkspacePrefs
import com.dparadox.vaultx.data.files.ApkToolLite
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.PluginRegistry
import com.dparadox.vaultx.data.files.Workspace
import com.dparadox.vaultx.ui.components.*
import com.dparadox.vaultx.ui.theme.VxColor
import com.dparadox.vaultx.ui.theme.VxSpace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

// Features 26-30 screens. Parent integrates routes; each screen takes only nav.
// All file work runs on Dispatchers.IO. No screen runs anything automatically.

@Composable
private fun WsHeader(title: String, subtitle: String, nav: NavController) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding()
            .padding(start = 4.dp, end = VxSpace.screen, top = VxSpace.sm, bottom = VxSpace.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton({ nav.popBackStack() }) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WsNote(icon: ImageVector, title: String, body: String) {
    VxCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = VxColor.Teal, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun WsInfoLine(label: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(118.dp)
        )
        Text(
            value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
            fontFamily = if (mono) FontFamily.Monospace else null
        )
    }
}

private fun wsDate(t: Long): String =
    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(t))

//  Feature 26 - safe internal module registry. No downloaded code, no marketplace.
@Composable
fun PluginScreen(nav: NavController) {
    val ctx = LocalContext.current
    val prefs = remember { WorkspacePrefs(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    val disabled by prefs.disabledModules.collectAsState(emptySet())

    Column(Modifier.fillMaxSize()) {
        WsHeader("Modules", "Built-in Vault X modules only", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item {
                WsNote(
                    Icons.Rounded.Shield, "Internal modules only",
                    "These are parts of Vault X itself, listed so you can see what each one does, " +
                        "which permissions it uses and whether it fits this device. There is no plugin " +
                        "marketplace and Vault X never downloads or runs outside code. Turning a module " +
                        "off saves your choice and stops it opening from this screen; it does not remove " +
                        "navigation entries or block core file features elsewhere. Core modules stay on."
                )
            }
            items(PluginRegistry.modules, key = { it.id }) { module ->
                val enabled = PluginRegistry.isEnabled(module, disabled)
                VxCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        VxIconTile(Icons.Rounded.Extension, VxColor.Teal, size = 42.dp)
                        Spacer(Modifier.width(VxSpace.md))
                        Column(Modifier.weight(1f)) {
                            Text(module.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${module.category} · version ${module.version}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (module.core) {
                            VxStatusPill("Core · always on", VxTone.Info)
                        } else {
                            VxSwitch(enabled) { v ->
                                scope.launch { prefs.setModuleEnabled(module.id, v) }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(module.description, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    WsInfoLine("Permissions", module.permissions.joinToString(", "))
                    WsInfoLine("Compatibility", module.compatibilityLabel())
                    if (!enabled) {
                        Spacer(Modifier.height(6.dp))
                        VxStatusPill("Disabled by you", VxTone.Warning)
                    }
                    val route = module.route
                    if (route != null) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                scope.launch { prefs.recordRecentTool(route) }
                                nav.navigate(route)
                            },
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (enabled) "Open ${module.name}" else "Disabled - turn it on to open from here")
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

//  Feature 27 - workspace modes. Mode changes guidance and detail, never access.
@Composable
fun WorkspaceModeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val prefs = remember { WorkspacePrefs(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    val mode by prefs.mode.collectAsState(WorkspaceMode.BEGINNER)
    val detailed by prefs.detailedOutput.collectAsState(false)

    Column(Modifier.fillMaxSize()) {
        WsHeader("Workspace mode", "How much guidance and detail you see", nav)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            WsNote(
                Icons.Rounded.Workspaces, "All tools stay available in every mode",
                "Mode only changes guidance and how much technical detail is shown. It never hides " +
                    "tools, removes navigation or locks a feature. You can switch mode at any time " +
                    "and nothing you saved is lost."
            )
            WorkspaceMode.values().forEach { candidate ->
                val selected = candidate == mode
                VxCard(Modifier.fillMaxWidth(), onClick = { scope.launch { prefs.setMode(candidate) } }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected, onClick = { scope.launch { prefs.setMode(candidate) } })
                        Spacer(Modifier.width(4.dp))
                        Column(Modifier.weight(1f)) {
                            Text(candidate.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                candidate.summary, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selected) VxStatusPill("Current", VxTone.Success)
                    }
                    if (candidate == WorkspaceMode.BEGINNER) {
                        Spacer(Modifier.height(8.dp))
                        Text("Guided tips in Beginner mode", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        listOf(
                            "Start with Files to browse, then Tools for APK, PDF and media work.",
                            "Before changing a file, make a .bak backup in the Security Center.",
                            "A hash is a fingerprint: if it changes, the file changed.",
                            "Workflows never run by themselves; you always press Run and confirm.",
                            "If a screen looks technical, its Back button always returns safely."
                        ).forEach { tip ->
                            Row(Modifier.padding(vertical = 2.dp)) {
                                Icon(Icons.Rounded.Lightbulb, null, tint = VxColor.Teal, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(tip, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    if (candidate == WorkspaceMode.DEVELOPER) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Detailed output", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Show full hashes, paths and entry counts where a screen supports it. " +
                                        "Currently " + if (detailed) "on." else "off.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            VxSwitch(detailed) { v -> scope.launch { prefs.setDetailedOutput(v) } }
                        }
                    }
                }
            }
            VxCard(Modifier.fillMaxWidth()) {
                WsInfoLine("Current mode", mode.label)
                WsInfoLine("Detailed output", if (detailed) "On" else "Off")
                Text(
                    "Your choice is saved on this device and applies the next time a screen " +
                        "reads it. Switching mode does not restart or close anything.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

// ---- Feature 28 helpers (all called on Dispatchers.IO) ----

private data class FileReport(
    val file: File,
    val sha256: String,
    val sha1: String,
    val md5: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val readable: Boolean,
    val writable: Boolean,
    val executable: Boolean,
    val owner: String?,
    val certSha256: String?,
    val archiveResult: String?
)

private fun hexOf(digest: ByteArray): String = digest.joinToString("") { "%02x".format(it) }

private fun hashFile(file: File): Triple<String, String, String> {
    val sha256 = MessageDigest.getInstance("SHA-256")
    val sha1 = MessageDigest.getInstance("SHA-1")
    val md5 = MessageDigest.getInstance("MD5")
    file.inputStream().buffered().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            sha256.update(buf, 0, read)
            sha1.update(buf, 0, read)
            md5.update(buf, 0, read)
        }
    }
    return Triple(hexOf(sha256.digest()), hexOf(sha1.digest()), hexOf(md5.digest()))
}

private fun sha256Only(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            md.update(buf, 0, read)
        }
    }
    return hexOf(md.digest())
}

private fun isZipLike(file: File): Boolean =
    file.extension.lowercase() in setOf("zip", "apk", "apks", "xapk", "apkm", "jar")

//  Reads every entry to the end so CRC errors surface. Returns a plain result sentence.
private fun testArchive(file: File): String {
    if (!isZipLike(file)) return "Not a ZIP or APK, so there is no archive integrity test for this file type."
    var entries = 0
    var bytes = 0L
    ZipFile(file).use { zip ->
        val all = zip.entries()
        while (all.hasMoreElements()) {
            val entry = all.nextElement()
            entries++
            require(entries <= 20_000) { "Archive has too many entries to test safely" }
            if (entry.isDirectory) continue
            zip.getInputStream(entry).buffered().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    bytes += read
                }
            }
        }
    }
    return "OK: $entries entries read fully (${FileOps.formatSize(bytes)} uncompressed), no corruption found."
}

private fun apkCertSha256(ctx: Context, file: File): String? {
    if (!file.extension.equals("apk", true)) return null
    val pm = ctx.packageManager
    val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= 28) {
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        info?.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
    } else {
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES)
        @Suppress("DEPRECATION")
        info?.signatures?.firstOrNull()?.toByteArray()
    }
    if (certBytes == null) return "No signing certificate could be read from this APK."
    val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
    return digest.joinToString(":") { "%02X".format(it) }
}

private fun fileOwner(file: File): String? = runCatching {
    java.nio.file.Files.getOwner(file.toPath())?.name
}.getOrNull()

private fun inspectFile(ctx: Context, file: File): FileReport {
    require(file.isFile) { "That path is not a file" }
    val (sha256, sha1, md5) = hashFile(file)
    return FileReport(
        file = file,
        sha256 = sha256, sha1 = sha1, md5 = md5,
        sizeBytes = file.length(),
        modifiedAt = file.lastModified(),
        readable = file.canRead(),
        writable = file.canWrite(),
        executable = file.canExecute(),
        owner = fileOwner(file),
        certSha256 = runCatching { apkCertSha256(ctx, file) }.getOrNull(),
        archiveResult = runCatching { testArchive(file) }
            .getOrElse { "Archive test failed: ${Workspace.friendlyError(it)}" }
    )
}

//  Copy beside the original as name.bak, never overwriting an existing backup.
private fun makeBak(file: File): File {
    require(file.isFile) { "That path is not a file" }
    val parent = file.parentFile ?: throw IllegalStateException("File has no parent folder")
    val out = FileOps.unique(parent, file.name + ".bak")
    file.inputStream().buffered().use { input ->
        out.outputStream().buffered().use { output -> input.copyTo(output) }
    }
    return out
}

//  Feature 28 - Security and Integrity Center.
@Composable
fun SecurityCenterScreen(nav: NavController) {
    val ctx = LocalContext.current
    val prefs = remember { WorkspacePrefs(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    val baselines by prefs.baselines.collectAsState(emptyList())
    var picker by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<FileReport?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var confirmBak by remember { mutableStateOf(false) }

    fun inspect(file: File) {
        busy = true; error = null; notice = null
        scope.launch {
            try {
                report = withContext(Dispatchers.IO) { inspectFile(ctx, file) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Workspace.friendlyError(e)
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        WsHeader("Security Center", "Hashes, integrity and change checks", nav)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            WsNote(
                Icons.Rounded.Security, "What this screen can and cannot prove",
                "A hash proves whether a file is identical to a known copy. It does not prove a " +
                    "file is safe or dangerous. A changed hash is a warning to investigate, not a " +
                    "confirmed threat: normal updates and edits also change hashes."
            )
            VxPrimaryButton(
                text = if (report == null) "Pick a file to inspect" else "Pick another file",
                icon = Icons.Rounded.FolderOpen,
                onClick = { picker = true },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
            if (busy) VxLoadingState("Reading and hashing the file…")
            error?.let {
                VxEmptyState(Icons.Rounded.ErrorOutline, "Could not inspect that file", it, tone = VxTone.Danger)
            }
            notice?.let {
                VxCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = VxColor.Emerald)
                        Spacer(Modifier.width(10.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                }
            }

            val r = report
            if (r != null && !busy) {
                val baseline = baselines.firstOrNull { it.path == r.file.path }
                VxCard(Modifier.fillMaxWidth()) {
                    Text(r.file.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    WsInfoLine("Path", r.file.path, mono = true)
                    WsInfoLine("Size", "${FileOps.formatSize(r.sizeBytes)} (${r.sizeBytes} bytes)")
                    WsInfoLine("Modified", wsDate(r.modifiedAt))
                    WsInfoLine(
                        "Permissions",
                        "read ${if (r.readable) "yes" else "no"} · write ${if (r.writable) "yes" else "no"} · " +
                            "execute ${if (r.executable) "yes" else "no"}"
                    )
                    WsInfoLine("Owner", r.owner ?: "Not available for this file")
                }
                VxCard(Modifier.fillMaxWidth()) {
                    Text("Hashes", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    SelectionContainer {
                        Column {
                            WsInfoLine("SHA-256", r.sha256, mono = true)
                            WsInfoLine("SHA-1", r.sha1, mono = true)
                            WsInfoLine("MD5", r.md5, mono = true)
                        }
                    }
                    Text(
                        "SHA-256 is the one to compare. SHA-1 and MD5 are shown only for matching " +
                            "older published values; both are too weak to trust on their own.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (r.certSha256 != null) {
                    VxCard(Modifier.fillMaxWidth()) {
                        Text("APK signing certificate SHA-256", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        SelectionContainer {
                            Text(r.certSha256, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                        Text(
                            "Compare this with the fingerprint from the app's real developer. A different " +
                                "fingerprint means a different signer, so it cannot update the original install.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                VxCard(Modifier.fillMaxWidth()) {
                    Text("Archive integrity", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(r.archiveResult ?: "Not tested.", style = MaterialTheme.typography.bodySmall)
                }
                VxCard(Modifier.fillMaxWidth()) {
                    Text("Suspicious-change check", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    when {
                        baseline == null -> Text(
                            "No baseline saved for this file yet. Save one now while you trust this copy; " +
                                "later checks compare against it.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        baseline.sha256 == r.sha256 && baseline.sizeBytes == r.sizeBytes -> {
                            VxStatusPill("Unchanged since baseline", VxTone.Success)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "This file is byte-for-byte the copy you saved on ${wsDate(baseline.savedAt)}.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        else -> {
                            VxStatusPill("Warning: file changed", VxTone.Warning)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "This file no longer matches the baseline you saved on ${wsDate(baseline.savedAt)} " +
                                    "(size then ${FileOps.formatSize(baseline.sizeBytes)}, now ${FileOps.formatSize(r.sizeBytes)}). " +
                                    "That is a warning, not proof of a threat: an update, a rebuild or your own edit " +
                                    "would also change it. If you did not expect any change, get a fresh copy from " +
                                    "the original source and compare again before using it.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    prefs.saveBaseline(
                                        HashBaseline(r.file.path, r.sha256, r.sizeBytes, System.currentTimeMillis())
                                    )
                                    notice = "Baseline saved for ${r.file.name}. Future checks compare against this copy."
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (baseline == null) "Save baseline" else "Replace baseline") }
                        OutlinedButton(onClick = { inspect(r.file) }, modifier = Modifier.weight(1f)) {
                            Text("Recheck file")
                        }
                    }
                    if (baseline != null) {
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = {
                            scope.launch {
                                prefs.removeBaseline(r.file.path)
                                notice = "Baseline removed for ${r.file.name}."
                            }
                        }) { Text("Remove saved baseline") }
                    }
                }
                VxCard(Modifier.fillMaxWidth()) {
                    Text("Back up before you modify", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Before editing, rebuilding or re-signing, keep an untouched copy. This creates " +
                            "${r.file.name}.bak beside the original and never overwrites an older backup.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { confirmBak = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Backup, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Create .bak backup copy")
                    }
                }
            }

            if (baselines.isNotEmpty()) {
                VxSectionLabel("Saved baselines")
                VxCard(Modifier.fillMaxWidth(), padding = VxSpace.xs) {
                    baselines.forEach { b ->
                        VxListRow(
                            icon = Icons.Rounded.Fingerprint,
                            title = File(b.path).name,
                            supporting = "Saved ${wsDate(b.savedAt)} · ${FileOps.formatSize(b.sizeBytes)}",
                            tint = VxColor.Teal,
                            onClick = { inspect(File(b.path)) }
                        )
                    }
                }
                Text(
                    "Tap a baseline to re-inspect that file and compare it with the saved copy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (picker) {
        InAppFilePicker(
            title = "Choose a file to inspect",
            multi = false,
            onDismiss = { picker = false }
        ) { files ->
            picker = false
            files.firstOrNull()?.let { inspect(it) }
        }
    }

    val current = report
    if (confirmBak && current != null) {
        AlertDialog(
            onDismissRequest = { confirmBak = false },
            title = { Text("Create backup copy?") },
            text = {
                Text(
                    "A copy named ${current.file.name}.bak will be created beside the original. " +
                        "The original file is not changed and an existing backup is never overwritten."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmBak = false
                    busy = true
                    scope.launch {
                        try {
                            val out = withContext(Dispatchers.IO) { makeBak(current.file) }
                            notice = "Backup saved as ${out.name} in the same folder."
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = Workspace.friendlyError(e)
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Create backup") }
            },
            dismissButton = { TextButton(onClick = { confirmBak = false }) { Text("Cancel") } }
        )
    }
}

// ---- Feature 29: workflow runner (fixed safe steps only) ----

//  Runs one step on the IO dispatcher. Returns a short result sentence.
private suspend fun runWorkflowStep(ctx: Context, step: WorkflowStep): String {
    return when (step.type) {
        WorkflowStepType.HASH_FILE -> {
            val file = File(step.target.trim())
            require(file.isFile) { "File not found: ${step.target}" }
            "SHA-256 ${sha256Only(file)} (${FileOps.formatSize(file.length())})"
        }
        WorkflowStepType.BACKUP_FILE -> {
            val file = File(step.target.trim())
            val out = makeBak(file)
            "Backup saved as ${out.name}"
        }
        WorkflowStepType.TEST_ARCHIVE -> {
            val file = File(step.target.trim())
            require(file.isFile) { "File not found: ${step.target}" }
            testArchive(file)
        }
        WorkflowStepType.EXTRACT_ARCHIVE -> {
            val file = File(step.target.trim())
            require(file.isFile) { "File not found: ${step.target}" }
            val parent = file.parentFile ?: throw IllegalStateException("Archive has no parent folder")
            val base = file.nameWithoutExtension.ifBlank { "extracted" }
            var dest = File(parent, base + "_extracted")
            var n = 2
            while (dest.exists()) { dest = File(parent, base + "_extracted ($n)"); n++ }
            dest.mkdirs()
            if (file.extension.equals("zip", true)) FileOps.extract(file, dest)
            else extractZipLike(file, dest)
            "Extracted to ${dest.name}"
        }
        WorkflowStepType.ANALYZE_APK -> {
            val file = File(step.target.trim())
            require(file.isFile) { "File not found: ${step.target}" }
            val info = ApkToolLite.frameworkInfo(ctx, file)
            buildString {
                append(info.label.ifBlank { file.name })
                append(" · ").append(info.pkg ?: "package unknown")
                append(" · version ").append(info.versionName)
                append(" · min SDK ").append(info.minSdk)
                append(" · target SDK ").append(info.targetSdk)
                append(" · ").append(info.entryCount).append(" entries")
            }
        }
        WorkflowStepType.COPY_TO_FOLDER -> {
            val parts = step.target.split("|", limit = 2).map { it.trim() }
            require(parts.size == 2 && parts.all { it.isNotEmpty() }) {
                "Copy step target must be: source path, vertical bar, destination folder"
            }
            val src = File(parts[0])
            val destDir = File(parts[1])
            require(src.isFile) { "Source file not found: ${parts[0]}" }
            require(destDir.isDirectory) { "Destination is not a folder: ${parts[1]}" }
            val out = FileOps.unique(destDir, src.name)
            FileOps.copyTo(src, out)
            "Copied to ${out.path}"
        }
    }
}

//  Zip-slip-safe extraction for APK-like archives, which FileOps.extract does not accept.
private fun extractZipLike(archive: File, dest: File) {
    val root = dest.canonicalPath
    var entries = 0
    var written = 0L
    val cap = dest.usableSpace.coerceAtLeast(0L)
    ZipFile(archive).use { zip ->
        val all = zip.entries()
        while (all.hasMoreElements()) {
            val entry = all.nextElement()
            require(++entries <= 20_000) { "Archive has too many entries" }
            val target = File(dest, entry.name)
            require(target.canonicalPath == root || target.canonicalPath.startsWith(root + File.separator)) {
                "Unsafe path in archive"
            }
            if (entry.isDirectory) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).buffered().use { input ->
                    target.outputStream().buffered().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            written += read
                            require(written <= cap) { "Archive expands beyond the free space on this device" }
                            output.write(buf, 0, read)
                        }
                    }
                }
            }
        }
    }
}

//  Feature 29 - workflow automation. Explicit run only, never automatic.
@Composable
fun WorkflowScreen(nav: NavController) {
    val ctx = LocalContext.current
    val prefs = remember { WorkspacePrefs(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    val saved by prefs.workflows.collectAsState(emptyList())

    var name by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf<List<WorkflowStep>>(emptyList()) }
    var stepType by remember { mutableStateOf(WorkflowStepType.HASH_FILE) }
    var stepTarget by remember { mutableStateOf("") }
    var pickerForTarget by remember { mutableStateOf(false) }
    var confirmRun by remember { mutableStateOf<SavedWorkflow?>(null) }
    var confirmDelete by remember { mutableStateOf<SavedWorkflow?>(null) }
    var runTitle by remember { mutableStateOf<String?>(null) }
    var runStates by remember { mutableStateOf<List<String>>(emptyList()) }
    var runResults by remember { mutableStateOf<List<String>>(emptyList()) }
    var runJob by remember { mutableStateOf<Job?>(null) }
    val running = runJob?.isActive == true

    fun startRun(workflow: SavedWorkflow) {
        runTitle = workflow.name
        runStates = workflow.steps.map { "Waiting" }
        runResults = workflow.steps.map { "" }
        runJob = scope.launch {
            try {
            var failed = false
            for ((index, step) in workflow.steps.withIndex()) {
                if (failed) {
                    runStates = runStates.toMutableList().also { it[index] = "Skipped" }
                    continue
                }
                try {
                    coroutineContext.ensureActive()
                } catch (e: CancellationException) {
                    runStates = runStates.mapIndexed { i, s ->
                        if (i >= index && (s == "Waiting" || s == "Running")) "Cancelled" else s
                    }
                    return@launch
                }
                runStates = runStates.toMutableList().also { it[index] = "Running" }
                try {
                    val result = withContext(Dispatchers.IO) { runWorkflowStep(ctx, step) }
                    runResults = runResults.toMutableList().also { it[index] = result }
                    runStates = runStates.toMutableList().also { it[index] = "Done" }
                } catch (e: CancellationException) {
                    runStates = runStates.mapIndexed { i, s ->
                        if (i >= index && (s == "Waiting" || s == "Running")) "Cancelled" else s
                    }
                    return@launch
                } catch (e: Exception) {
                    runResults = runResults.toMutableList()
                        .also { it[index] = Workspace.friendlyError(e) }
                    runStates = runStates.toMutableList().also { it[index] = "Failed" }
                    failed = true
                }
            }
            } finally {
                runJob = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        WsHeader("Workflows", "Saved steps that run only when you say so", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item {
                WsNote(
                    Icons.Rounded.AccountTree, "Safe steps, explicit runs",
                    "A workflow is an ordered list of fixed safe steps: hash, back up, test, extract, " +
                        "analyze or copy. There are no scripts and no shell commands. A workflow never " +
                        "runs by itself, on a schedule or when the app opens. It runs only when you tap " +
                        "Run and confirm, you can cancel between steps, and steps that write files are " +
                        "listed in the confirmation first."
                )
            }

            item { VxSectionLabel("Build a workflow") }
            item {
                VxCard(Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Workflow name") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Step type", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    WorkflowStepType.values().forEach { type ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = stepType == type,
                                onClick = { stepType = type }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    type.label + if (type.writesFiles) " · writes files" else " · read only",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (stepType == type) {
                                    Text(
                                        type.description, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = stepTarget, onValueChange = { stepTarget = it },
                        label = { Text(stepType.targetHint) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                        OutlinedButton(onClick = { pickerForTarget = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pick file")
                        }
                        OutlinedButton(
                            onClick = {
                                val target = stepTarget.trim()
                                if (target.isEmpty()) {
                                    Toast.makeText(ctx, "Enter or pick a target path first", Toast.LENGTH_SHORT).show()
                                } else {
                                    steps = steps + WorkflowStep(stepType, target)
                                    stepTarget = ""
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Add step")
                        }
                    }
                    if (stepType == WorkflowStepType.COPY_TO_FOLDER) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "For copy, pick the source file, then add a vertical bar and the destination " +
                                "folder path after it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (steps.isEmpty()) {
                item {
                    VxEmptyState(
                        Icons.Rounded.PlaylistAdd, "No steps yet",
                        "Choose a step type, pick its target file and tap Add step. Steps run in the order shown."
                    )
                }
            } else {
                item { VxSectionLabel("Steps in order (${steps.size})") }
                items(steps.indices.toList(), key = { it }) { index ->
                    val step = steps[index]
                    VxCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${index + 1}. ${step.type.label}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    step.target, style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        steps = steps.toMutableList().also {
                                            val tmp = it[index - 1]; it[index - 1] = it[index]; it[index] = tmp
                                        }
                                    }
                                },
                                enabled = index > 0
                            ) { Icon(Icons.Rounded.ArrowUpward, "Move step up") }
                            IconButton(
                                onClick = {
                                    if (index < steps.lastIndex) {
                                        steps = steps.toMutableList().also {
                                            val tmp = it[index + 1]; it[index + 1] = it[index]; it[index] = tmp
                                        }
                                    }
                                },
                                enabled = index < steps.lastIndex
                            ) { Icon(Icons.Rounded.ArrowDownward, "Move step down") }
                            IconButton(onClick = { steps = steps.filterIndexed { i, _ -> i != index } }) {
                                Icon(Icons.Rounded.Delete, "Remove step")
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                        VxPrimaryButton(
                            text = if (editingId.isBlank()) "Save workflow" else "Save changes",
                            icon = Icons.Rounded.Save,
                            onClick = {
                                if (name.isBlank()) {
                                    Toast.makeText(ctx, "Give the workflow a name first", Toast.LENGTH_SHORT).show()
                                } else {
                                    scope.launch {
                                        val savedWf = prefs.saveWorkflow(
                                            SavedWorkflow(
                                                id = editingId,
                                                name = name.trim(),
                                                steps = steps,
                                                createdAt = System.currentTimeMillis()
                                            )
                                        )
                                        editingId = savedWf.id
                                        Toast.makeText(ctx, "Workflow saved", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                name = ""; editingId = ""; steps = emptyList(); stepTarget = ""
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                        ) { Text("New workflow") }
                    }
                }
            }

            if (runTitle != null) {
                item { VxSectionLabel("Run: ${runTitle}") }
                items(runStates.indices.toList(), key = { "run_$it" }) { index ->
                    val state = runStates[index]
                    VxCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                when (state) {
                                    "Done" -> Icons.Rounded.CheckCircle
                                    "Failed" -> Icons.Rounded.ErrorOutline
                                    "Running" -> Icons.Rounded.Sync
                                    "Cancelled", "Skipped" -> Icons.Rounded.Cancel
                                    else -> Icons.Rounded.Schedule
                                },
                                null,
                                tint = when (state) {
                                    "Done" -> VxColor.Emerald
                                    "Failed" -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Step ${index + 1} · $state", style = MaterialTheme.typography.titleSmall)
                                val result = runResults.getOrNull(index).orEmpty()
                                if (result.isNotBlank()) {
                                    SelectionContainer {
                                        Text(result, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                            if (state == "Running") CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
                if (running) {
                    item {
                      Column(verticalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                        OutlinedButton(
                            onClick = { runJob?.cancel() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Stop, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Cancel after the current step")
                        }
                        Text(
                            "Cancelling takes effect between steps. A step already reading or writing " +
                                "finishes its current file operation first, so nothing is left half-copied " +
                                "by the cancel itself.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                      }
                    }
                }
            }

            item { VxSectionLabel("Saved workflows") }
            if (saved.isEmpty()) {
                item {
                    VxEmptyState(
                        Icons.Rounded.AccountTree, "No saved workflows",
                        "Build one above and save it. Saved workflows stay on this device and never run on their own."
                    )
                }
            } else {
                items(saved, key = { it.id }) { workflow ->
                    VxCard(Modifier.fillMaxWidth()) {
                        Text(workflow.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${workflow.steps.size} step(s) · saved ${wsDate(workflow.createdAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        workflow.steps.forEachIndexed { i, step ->
                            Text(
                                "${i + 1}. ${step.type.label} - ${step.target}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                            OutlinedButton(
                                onClick = { confirmRun = workflow },
                                enabled = !running && workflow.steps.isNotEmpty(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Run")
                            }
                            OutlinedButton(
                                onClick = {
                                    name = workflow.name
                                    editingId = workflow.id
                                    steps = workflow.steps
                                    Toast.makeText(ctx, "Loaded into the builder above", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Load") }
                            OutlinedButton(
                                onClick = { confirmDelete = workflow },
                                modifier = Modifier.weight(1f)
                            ) { Text("Delete") }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    if (pickerForTarget) {
        InAppFilePicker(
            title = "Choose the step target file",
            multi = false,
            onDismiss = { pickerForTarget = false }
        ) { files ->
            pickerForTarget = false
            files.firstOrNull()?.let { picked ->
                stepTarget = if (stepType == WorkflowStepType.COPY_TO_FOLDER && stepTarget.contains("|")) {
                    picked.path + " | " + stepTarget.substringAfter("|").trim()
                } else picked.path
            }
        }
    }

    confirmRun?.let { workflow ->
        val writing = workflow.steps.filter { it.type.writesFiles }
        AlertDialog(
            onDismissRequest = { confirmRun = null },
            title = { Text("Run \"${workflow.name}\"?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "This runs ${workflow.steps.size} step(s) now, in order. Nothing runs again " +
                            "afterwards unless you tap Run again."
                    )
                    if (writing.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("These steps write new files (nothing is overwritten or deleted):")
                        writing.forEach { step ->
                            Text("• ${step.type.label} - ${step.target}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRun = null
                    startRun(workflow)
                }) { Text("Run now") }
            },
            dismissButton = { TextButton(onClick = { confirmRun = null }) { Text("Cancel") } }
        )
    }

    confirmDelete?.let { workflow ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete \"${workflow.name}\"?") },
            text = { Text("The saved step list is removed. Files the workflow created earlier are not touched.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch { prefs.deleteWorkflow(workflow.id) }
                    if (editingId == workflow.id) editingId = ""
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } }
        )
    }
}

//  Feature 30 - customization: favourites, shortcuts, recents, editor and file-list prefs.
@Composable
fun CustomizeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val prefs = remember { WorkspacePrefs(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    val favorites by prefs.favorites.collectAsState(emptyList())
    val shortcuts by prefs.dashboardShortcuts.collectAsState(emptyList())
    val recents by prefs.recentTools.collectAsState(emptyList())
    val fontSize by prefs.editorFontSize.collectAsState(13)
    val editorTheme by prefs.editorTheme.collectAsState("system")
    val tabSize by prefs.editorTabSize.collectAsState(4)
    val layout by prefs.fileListLayout.collectAsState("list")
    val showHidden by prefs.showHiddenFiles.collectAsState(false)

    fun openTool(route: String) {
        scope.launch { prefs.recordRecentTool(route) }
        nav.navigate(route)
    }

    Column(Modifier.fillMaxSize()) {
        WsHeader("Customize", "Favourites, shortcuts and display choices", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item {
                WsNote(
                    Icons.Rounded.Tune, "Saved on this device",
                    "Every choice on this screen is saved immediately and shown with its current value. " +
                        "Favourites and shortcuts store the real tool screens you pick below."
                )
            }

            item { VxSectionLabel("Favourite tools (${favorites.size} selected)") }
            item {
              Column(verticalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                VxCard(Modifier.fillMaxWidth(), padding = VxSpace.xs) {
                    ToolCatalog.tools.forEach { tool ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = VxSpace.md, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = tool.route in favorites,
                                onCheckedChange = { scope.launch { prefs.toggleFavorite(tool.route) } }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(tool.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    tool.subtitle, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { openTool(tool.route) }) {
                                Icon(Icons.Rounded.OpenInNew, "Open ${tool.title}")
                            }
                        }
                    }
                }
                Text(
                    "Ticked tools are your favourites, in the order you ticked them. The open button " +
                        "goes straight to that tool and records it under Recently used.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }

            item { VxSectionLabel("Dashboard shortcuts (${shortcuts.size} selected)") }
            item {
              Column(verticalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                VxCard(Modifier.fillMaxWidth(), padding = VxSpace.xs) {
                    ToolCatalog.tools.forEach { tool ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = VxSpace.md, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = tool.route in shortcuts,
                                onCheckedChange = { scope.launch { prefs.toggleDashboardShortcut(tool.route) } }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(tool.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    tool.subtitle, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (tool.route in shortcuts) {
                                VxStatusPill("Shortcut ${shortcuts.indexOf(tool.route) + 1}", VxTone.Info)
                            }
                        }
                    }
                }
                Text(
                    "This saved selection is the dashboard shortcut set, in tick order. It is stored " +
                        "ready for the dashboard shortcuts row; changing it here updates the saved set at once.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }

            item { VxSectionLabel("Recently used tools") }
            if (recents.isEmpty()) {
                item {
                    VxEmptyState(
                        Icons.Rounded.History, "Nothing recorded yet",
                        "Open a tool from Favourites above, or from the Modules screen, and it will appear here, newest first."
                    )
                }
            } else {
                item {
                  Column(verticalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                    VxCard(Modifier.fillMaxWidth(), padding = VxSpace.xs) {
                        recents.forEach { route ->
                            val tool = ToolCatalog.byRoute(route)
                            if (tool != null) {
                                VxListRow(
                                    icon = Icons.Rounded.History,
                                    title = tool.title,
                                    supporting = tool.subtitle,
                                    tint = VxColor.Teal,
                                    onClick = { openTool(route) }
                                )
                            }
                        }
                    }
                    TextButton(onClick = { scope.launch { prefs.clearRecentTools() } }) {
                        Text("Clear recently used")
                    }
                  }
                }
            }

            item { VxSectionLabel("Editor preferences") }
            item {
                VxCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Font size", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Current: $fontSize sp (range 10 to 20)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { scope.launch { prefs.setEditorFontSize(fontSize - 1) } },
                            enabled = fontSize > 10
                        ) { Icon(Icons.Rounded.Remove, "Smaller editor font") }
                        Text("$fontSize", style = MaterialTheme.typography.titleMedium)
                        IconButton(
                            onClick = { scope.launch { prefs.setEditorFontSize(fontSize + 1) } },
                            enabled = fontSize < 20
                        ) { Icon(Icons.Rounded.Add, "Larger editor font") }
                    }
                    Slider(
                        value = fontSize.toFloat(),
                        onValueChange = { scope.launch { prefs.setEditorFontSize(it.toInt()) } },
                        valueRange = 10f..20f,
                        steps = 9
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Editor theme", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    val themeOpts = listOf(
                        "system" to "System", "light" to "Light",
                        "dark" to "Dark", "high_contrast" to "High contrast"
                    )
                    VxSegmentedPill(
                        options = themeOpts.map { it.second },
                        selectedIndex = themeOpts.indexOfFirst { it.first == editorTheme }.coerceAtLeast(0),
                        onSelect = { i -> scope.launch { prefs.setEditorTheme(themeOpts[i].first) } }
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Tab size", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    val tabOpts = listOf(2, 4, 8)
                    VxSegmentedPill(
                        options = tabOpts.map { "$it spaces" },
                        selectedIndex = tabOpts.indexOf(tabSize).coerceAtLeast(0),
                        onSelect = { i -> scope.launch { prefs.setEditorTabSize(tabOpts[i]) } }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "These values are saved as your editor preferences. The text editor reads its " +
                            "own in-session font size today, so a file already open keeps its current size " +
                            "until the editor is wired to these saved values.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item { VxSectionLabel("File list display") }
            item {
                VxCard(Modifier.fillMaxWidth()) {
                    Text("Layout", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    val layoutOpts = listOf("list" to "List", "grid" to "Grid")
                    VxSegmentedPill(
                        options = layoutOpts.map { it.second },
                        selectedIndex = layoutOpts.indexOfFirst { it.first == layout }.coerceAtLeast(0),
                        onSelect = { i -> scope.launch { prefs.setFileListLayout(layoutOpts[i].first) } }
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Show hidden files", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Files and folders whose names start with a dot. Currently " +
                                    if (showHidden) "shown." else "hidden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        VxSwitch(showHidden) { v -> scope.launch { prefs.setShowHiddenFiles(v) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Layout and hidden-file choices are saved here as your file-list preference. " +
                            "The Files screen also has its own show-hidden toggle for the current " +
                            "session, so check both if hidden files do not appear as expected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                VxCard(Modifier.fillMaxWidth()) {
                    Text("Current values", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    WsInfoLine("Favourites", if (favorites.isEmpty()) "None" else favorites.joinToString { ToolCatalog.byRoute(it)?.title ?: it })
                    WsInfoLine("Shortcuts", if (shortcuts.isEmpty()) "None" else shortcuts.joinToString { ToolCatalog.byRoute(it)?.title ?: it })
                    WsInfoLine("Editor", "$fontSize sp · $editorTheme · tab $tabSize")
                    WsInfoLine("File list", "$layout · hidden ${if (showHidden) "shown" else "hidden"}")
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}
