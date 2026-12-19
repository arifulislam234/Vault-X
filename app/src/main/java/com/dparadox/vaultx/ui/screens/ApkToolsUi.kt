package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dparadox.vaultx.data.files.ApkFile
import com.dparadox.vaultx.data.files.ApkInspect
import com.dparadox.vaultx.data.files.ApkManager
import com.dparadox.vaultx.data.files.ApkTools
import com.dparadox.vaultx.data.files.AppDetails
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.InstalledApp
import com.dparadox.vaultx.ui.components.MarinFace
import com.dparadox.vaultx.ui.components.MarinFaces
import com.dparadox.vaultx.ui.theme.LocalUiStyle
import com.dparadox.vaultx.ui.theme.UiStyle
import kotlinx.coroutines.launch
import java.io.File
import java.util.Date

/** Dialog title with a Marin face in Marin style (excited → happy / upset). */
@Composable
internal fun MarinTitle(text: String, state: Int) {   // 0 busy/ask, 1 ok, 2 error
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (LocalUiStyle.current == UiStyle.MARIN) {
            MarinFace(
                when (state) {
                    1 -> MarinFaces.happy
                    2 -> MarinFaces.upset
                    else -> MarinFaces.excited
                },
                size = 40.dp
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(text)
    }
}

/**
 * Generic confirm → progress → result dialog for a privileged action
 * (freeze, clear, batch uninstall, Shizuku install…).
 */
@Composable
internal fun PrivilegedActionDialog(
    title: String,
    body: String,
    confirmLabel: String,
    action: suspend ((String) -> Unit) -> String,
    onDismiss: () -> Unit,
    onDone: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        title = { MarinTitle(title, when { result != null -> 1; error != null -> 2; else -> 0 }) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when {
                    result != null -> Text(result!!)
                    progress != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text(progress!!, Modifier.padding(start = 16.dp))
                    }
                    else -> {
                        Text(body, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 10.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                result != null -> TextButton({ onDone(); onDismiss() }) { Text("Done") }
                progress != null -> {}
                else -> TextButton(onClick = {
                    error = null
                    progress = "Starting…"
                    scope.launch {
                        runCatching { action { progress = it } }
                            .onSuccess { result = it }
                            .onFailure { error = it.message ?: "Failed" }
                        progress = null
                    }
                }) { Text(confirmLabel) }
            }
        },
        dismissButton = {
            if (progress == null && result == null) TextButton(onDismiss) { Text("Cancel") }
        }
    )
}

/** Split bundle dialog: install splits directly (Shizuku), or merge first. Merge is the fallback on failure. */
@Composable
internal fun BundleInstallDialog(bundle: File, onDismiss: () -> Unit, onDone: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showMerge by remember { mutableStateOf(false) }

    if (showMerge) {
        MergeApkDialog(bundle) { showMerge = false; onDone(); onDismiss() }
        return
    }

    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        title = { MarinTitle("Split bundle", when { result != null -> 1; error != null -> 2; else -> 0 }) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when {
                    result != null -> Text(result!!)
                    progress != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text(progress!!, Modifier.padding(start = 16.dp))
                    }
                    else -> {
                        Text(
                            "${bundle.name} · ${FileOps.formatSize(bundle.length())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Install splits installs base.apk + its splits directly through " +
                                "Shizuku (or Root) through an install session — original signature kept, " +
                                "so it can update the installed app.\n\n" +
                                "Merge to APK makes one standalone APK signed with the VaultX key instead.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 10.dp))
                            Text(
                                "Split install failed — merging first often works instead.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                result != null -> TextButton({ onDone(); onDismiss() }) { Text("Done") }
                progress != null -> {}
                error != null -> TextButton({ showMerge = true }) { Text("Merge instead") }
                else -> TextButton(onClick = {
                    error = null
                    progress = "Starting…"
                    scope.launch {
                        runCatching { ApkTools.installBundle(ctx, bundle) { progress = it } }
                            .onSuccess { result = it }
                            .onFailure { error = it.message ?: "Split install failed" }
                        progress = null
                    }
                }) { Text("Install splits") }
            }
        },
        dismissButton = {
            when {
                result != null || progress != null -> {}
                else -> Row {
                    TextButton({ showMerge = true }) { Text("Merge to APK") }
                    TextButton(onDismiss) { Text("Cancel") }
                }
            }
        }
    )
}

/** Full details of an installed app: versions, SDK, signature, permissions, components. */
@Composable
internal fun AppDetailsDialog(app: InstalledApp, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var details by remember(app.pkg) { mutableStateOf<AppDetails?>(null) }
    var loaded by remember(app.pkg) { mutableStateOf(false) }
    LaunchedEffect(app.pkg) {
        details = ApkTools.appDetails(ctx, app.pkg)
        loaded = true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { MarinTitle(app.label, 0) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                val d = details
                when {
                    !loaded -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text("Reading app info…", Modifier.padding(start = 16.dp))
                    }
                    d == null -> Text("Could not read details for ${app.pkg}.")
                    else -> {
                        Text(
                            "${d.pkg}\n" +
                                "Version v${d.versionName.ifBlank { "?" }} (${d.versionCode}) · ${FileOps.formatSize(d.size)}" +
                                (if (d.split) " · split APKs" else "") +
                                (if (d.system) " · system app" else "") +
                                (if (!d.enabled) " · FROZEN" else "") + "\n" +
                                "Installed ${dateFmt.format(Date(d.installTime))}\n" +
                                "Updated ${dateFmt.format(Date(d.updateTime))}\n" +
                                "minSdk ${d.minSdk} · targetSdk ${d.targetSdk}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("Signature SHA-256", style = MaterialTheme.typography.titleSmall)
                        Text(
                            d.signatureSha256 ?: "unknown",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("Permissions (${d.permissions.size})", style = MaterialTheme.typography.titleSmall)
                        if (d.permissions.isEmpty()) Text("None", style = MaterialTheme.typography.bodySmall)
                        d.permissions.forEach { (name, granted) ->
                            Text(
                                "${if (granted) "✓" else "✗"} ${name.substringAfterLast('.')}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (granted) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.outline
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Activities ${d.activities.size} · Services ${d.services.size} · " +
                                "Receivers ${d.receivers.size} · Providers ${d.providers.size}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        listOf(
                            "Activities" to d.activities,
                            "Services" to d.services,
                            "Receivers" to d.receivers,
                            "Providers" to d.providers
                        ).forEach { (title, names) ->
                            if (names.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(title, style = MaterialTheme.typography.labelLarge)
                                names.forEach {
                                    Text(it, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ ApkManager.appInfo(ctx, app.pkg) }) { Text("System app info") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Close") } }
    )
}

/** Compare two APK/bundle files: version, size, package, permissions diff, signature. */
@Composable
internal fun CompareApkDialog(first: File, candidates: List<ApkFile>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var second by remember(first.path) { mutableStateOf<File?>(null) }
    var a by remember(first.path) { mutableStateOf<ApkInspect?>(null) }
    var b by remember(second?.path) { mutableStateOf<ApkInspect?>(null) }
    LaunchedEffect(first.path) { a = ApkTools.inspectFile(ctx, first) }
    LaunchedEffect(second?.path) { b = second?.let { ApkTools.inspectFile(ctx, it) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { MarinTitle("Compare APKs", 0) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                val ia = a
                val ib = b
                when {
                    ia == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text("Reading APK…", Modifier.padding(start = 16.dp))
                    }
                    second == null -> {
                        Text(
                            "First: ${ia.label} v${ia.versionName.ifBlank { "?" }} (${ia.versionCode})\n${first.name}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Pick the second APK to compare with:", style = MaterialTheme.typography.bodySmall)
                        val others = candidates.filter { it.file.path != first.path }
                        if (others.isEmpty()) Text(
                            "No other APK files were found on the storage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ) else LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(others, key = { it.file.path }, contentType = { "row" }) { c ->
                                ListItem(
                                    headlineContent = {
                                        Text("${c.label} v${c.versionName.ifBlank { "?" }} (${c.versionCode})",
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    supportingContent = {
                                        Text("${FileOps.formatSize(c.size)} · ${c.file.name}",
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    modifier = Modifier.clickable { second = c.file }
                                )
                            }
                        }
                    }
                    ib == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text("Reading second APK…", Modifier.padding(start = 16.dp))
                    }
                    else -> {
                        fun line(label: String, x: String, y: String) =
                            "$label\n  A: $x\n  B: $y" + if (x == y) "  (same)" else ""
                        Text(
                            "A: ${ia.file.name}\nB: ${ib.file.name}\n\n" +
                                line("App", ia.label, ib.label) + "\n" +
                                line("Package", ia.pkg ?: "?", ib.pkg ?: "?") + "\n" +
                                line("Version", "v${ia.versionName.ifBlank { "?" }} (${ia.versionCode})",
                                    "v${ib.versionName.ifBlank { "?" }} (${ib.versionCode})") + "\n" +
                                line("Size", FileOps.formatSize(ia.size), FileOps.formatSize(ib.size)) + "\n" +
                                line("minSdk / targetSdk", "${ia.minSdk} / ${ia.targetSdk}",
                                    "${ib.minSdk} / ${ib.targetSdk}") + "\n" +
                                line("Signature SHA-256",
                                    ia.signatureSha256?.take(23)?.plus("…") ?: "?",
                                    ib.signatureSha256?.take(23)?.plus("…") ?: "?") +
                                if (ia.signatureSha256 != null && ia.signatureSha256 == ib.signatureSha256)
                                    "\n  Signatures match — B can update A." else
                                    "\n  Signatures differ — B cannot update A.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(10.dp))
                        val onlyA = (ia.permissions - ib.permissions).sorted()
                        val onlyB = (ib.permissions - ia.permissions).sorted()
                        Text(
                            "Permissions: A has ${ia.permissions.size}, B has ${ib.permissions.size}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (onlyA.isEmpty() && onlyB.isEmpty())
                            Text("Same permission set.", style = MaterialTheme.typography.bodySmall)
                        onlyB.forEach {
                            Text("+ in B: ${it.substringAfterLast('.')}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                        onlyA.forEach {
                            Text("− only in A: ${it.substringAfterLast('.')}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            Row {
                if (second != null) TextButton({ second = null }) { Text("Pick again") }
                TextButton(onDismiss) { Text("Close") }
            }
        }
    )
}
