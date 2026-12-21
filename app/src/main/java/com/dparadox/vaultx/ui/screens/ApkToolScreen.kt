@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import android.util.Base64
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.data.files.ApkDecodeReport
import com.dparadox.vaultx.data.files.ApkEntryGroup
import com.dparadox.vaultx.data.files.ApkFrameworkInfo
import com.dparadox.vaultx.data.files.ApkRebuildReport
import com.dparadox.vaultx.data.files.ApkToolLite
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.ui.components.MarinFace
import com.dparadox.vaultx.ui.components.MarinFaces
import com.dparadox.vaultx.ui.theme.LocalUiStyle
import com.dparadox.vaultx.ui.theme.UiStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Same path encoding as Nav.enc in AppRoot, replicated inline for dex/arsc routes. */
private fun encPath(s: String): String = Base64.encodeToString(
    s.toByteArray(),
    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
)

/**
 * apktool-style inspection for your own apps: framework info, decode to a
 * folder, grouped entry listing, DEX / resources.arsc viewers, and
 * rebuild-from-folder + re-sign.
 *
 * Honest label, also shown on screen: repack + sign; not full apktool —
 * resources are not recompiled. Smali is real (baksmali/smali screen).
 * The decoded
 * manifest text is for reading; rebuild packs the original binary manifest.
 */
@Composable
fun ApkToolScreen(path: String, nav: NavController) {
    val apk = remember(path) { File(path) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }

    var reloadTick by remember { mutableIntStateOf(0) }
    val infoResult by produceState<Result<ApkFrameworkInfo>?>(null, path, reloadTick) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching { ApkToolLite.frameworkInfo(ctx, apk) }
        }
    }
    val info = infoResult?.getOrNull()
    val infoError = infoResult?.exceptionOrNull()?.message

    var busy by remember { mutableStateOf<String?>(null) } // "decode" / "rebuild"
    var progress by remember { mutableStateOf("") }
    var decodeReport by remember(path) { mutableStateOf<ApkDecodeReport?>(null) }
    var rebuildReport by remember(path) { mutableStateOf<ApkRebuildReport?>(null) }
    var expandedGroups by remember(path) { mutableStateOf<Set<String>>(emptySet()) }

    // Rebuild folder: the previous decode of this APK if there is one,
    // otherwise where the next decode would go. Editable by hand.
    var folderPath by rememberSaveable(path) {
        mutableStateOf(
            (ApkToolLite.existingDecodeDir(apk) ?: ApkToolLite.suggestDecodeDir(apk)).path
        )
    }
    // Where the next decode will land (refreshes after each decode).
    val decodeTarget = remember(path, decodeReport) { ApkToolLite.suggestDecodeDir(apk) }
    val folderExists = remember(folderPath, decodeReport, rebuildReport) {
        File(folderPath).isDirectory
    }

    fun decode() {
        scope.launch {
            busy = "decode"
            progress = "Starting decode…"
            val target = withContext(Dispatchers.IO) { ApkToolLite.suggestDecodeDir(apk) }
            val result = withContext(Dispatchers.IO) {
                ApkToolLite.decode(apk, target) { progress = it }
            }
            busy = null
            result.onSuccess { report ->
                decodeReport = report
                folderPath = report.outDir.path
                snack.showSnackbar("Decoded ${report.extractedFiles} files to ${report.outDir.path}")
            }.onFailure {
                snack.showSnackbar("Decode failed: ${it.message}")
            }
        }
    }

    fun rebuild() {
        val folder = File(folderPath.trim())
        scope.launch {
            busy = "rebuild"
            progress = "Starting rebuild…"
            val out = withContext(Dispatchers.IO) { ApkToolLite.suggestRebuiltApk(folder) }
            val result = ApkToolLite.rebuildAndSign(ctx, folder, out) { progress = it }
            busy = null
            result.onSuccess { report ->
                rebuildReport = report
                snack.showSnackbar("Rebuilt + signed: ${report.outApk.path}")
            }.onFailure {
                snack.showSnackbar("Rebuild failed: ${it.message}")
            }
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                snack,
                Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 12.dp)
            )
        },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (LocalUiStyle.current == UiStyle.MARIN) {
                            MarinFace(MarinFaces.cool, 36.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Column {
                            Text(apk.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "APK tool • decode / rebuild, own apps",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                },
                actions = {
                    IconButton({ reloadTick++ }, enabled = busy == null) {
                        Icon(Icons.Rounded.Refresh, "Reload framework info")
                    }
                }
            )
        }
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "honest") {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Info, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Repack + sign; not full apktool — resources are not recompiled. " +
                                "Smali is real: disassemble, edit, assemble, rebuild.\n" +
                                "Decode extracts the APK and writes a readable AndroidManifest.xml " +
                                "(original binary kept beside it). Rebuild packs that binary manifest, " +
                                "so edits to the decoded text are not applied; raw files such as " +
                                "assets and native libs are packed byte-for-byte. Rebuilt APKs are " +
                                "signed with the VaultX key and cannot update the original app.\n" +
                                "For inspecting your own apps.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (busy != null) {
                item(key = "busy") {
                    Column {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Text(
                            progress.ifBlank { "Working…" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "framework") {
                SectionTitle("Framework info")
                Spacer(Modifier.height(6.dp))
                when {
                    infoResult == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Reading APK…", style = MaterialTheme.typography.bodyMedium)
                    }
                    infoError != null -> Text(
                        "Could not read this file as an APK: $infoError",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    info != null -> FrameworkInfoCard(info)
                }
            }

            item(key = "actions") {
                SectionTitle("Decode & inspect")
                Spacer(Modifier.height(6.dp))
                Text(
                    "Decode target: ${decodeTarget.path}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { decode() },
                    enabled = busy == null && info != null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Unarchive, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Decode to folder")
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { nav.navigate("dex/" + encPath(path)) },
                        enabled = busy == null && info != null && info.dexFiles.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Code, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("DEX classes", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { nav.navigate("arsc/" + encPath(path)) },
                        enabled = busy == null && info != null && info.hasResourcesArsc,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Description, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resource strings", maxLines = 1)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { nav.navigate("smali/" + encPath(path)) },
                    enabled = busy == null && info != null && info.dexFiles.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Code, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Smali: disassemble / edit / assemble / rebuild", maxLines = 1)
                }
                if (info != null && info.dexFiles.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "No classes*.dex in this APK, so the DEX viewer is unavailable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (info != null && !info.hasResourcesArsc) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "No resources.arsc in this APK, so the resource-string viewer is unavailable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            decodeReport?.let { report ->
                item(key = "decode-report") {
                    SectionTitle("Decode result")
                    Spacer(Modifier.height(6.dp))
                    ReportCard(
                        lines = listOf(
                            "Folder: ${report.outDir.path}",
                            "Extracted ${report.extractedFiles} files " +
                                "(${FileOps.formatSize(report.extractedBytes)}) from ${report.entryCount} entries",
                            "DEX: ${if (report.dexFiles.isEmpty()) "none" else report.dexFiles.joinToString(", ")}",
                            "resources.arsc: ${if (report.hasResourcesArsc) "present" else "absent"}",
                            "assets/: ${report.assetsCount} files • res/: ${report.resCount} files",
                            "Native libs: ${report.nativeLibCount} .so" +
                                if (report.nativeAbis.isEmpty()) ""
                                else " (${report.nativeAbis.joinToString(", ")})"
                        ),
                        notes = report.notes,
                        extra = if (report.skipped.isNotEmpty())
                            "Skipped entries:\n" + report.skipped.joinToString("\n")
                        else null
                    )
                }
            }

            item(key = "rebuild") {
                SectionTitle("Rebuild from decoded folder + re-sign")
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = folderPath,
                    onValueChange = { folderPath = it },
                    label = { Text("Decoded folder") },
                    singleLine = false,
                    enabled = busy == null,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (folderExists) {
                        "Output goes to Download/VaultX_Decoded/<folder>_rebuilt.apk, " +
                            "signed V1+V2+V3 with the VaultX key."
                    } else {
                        "That folder does not exist yet — decode first, or fix the path."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { rebuild() },
                    enabled = busy == null && folderExists,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Handyman, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Rebuild + re-sign")
                }
            }

            rebuildReport?.let { report ->
                item(key = "rebuild-report") {
                    SectionTitle("Rebuild result")
                    Spacer(Modifier.height(6.dp))
                    ReportCard(
                        lines = listOf(
                            "APK: ${report.outApk.path}",
                            "Size: ${FileOps.formatSize(report.outApk.length())}",
                            "Packed ${report.fileCount} files " +
                                "(${report.storedCount} stored+aligned, ${report.deflatedCount} deflated)",
                            "Signed: ${if (report.signed) "yes, VaultX key V1+V2+V3" else "no"}"
                        ),
                        notes = report.notes,
                        extra = null
                    )
                }
            }

            if (info != null) {
                item(key = "entries-title") {
                    SectionTitle("Entries by group (${info.fileCount} files)")
                }
                items(info.groups, key = { "group-" + it.key }) { group ->
                    EntryGroupCard(
                        group = group,
                        expanded = group.key in expandedGroups,
                        onToggle = {
                            expandedGroups = if (group.key in expandedGroups) {
                                expandedGroups - group.key
                            } else {
                                expandedGroups + group.key
                            }
                        }
                    )
                }
            }

            item(key = "limits") {
                Text(
                    "Safety caps: at most ${ApkToolLite.MAX_ENTRIES} entries, " +
                        "${FileOps.formatSize(ApkToolLite.MAX_ENTRY_BYTES)} per file, " +
                        "${FileOps.formatSize(ApkToolLite.MAX_TOTAL_BYTES)} total. " +
                        "Paths that would escape the decode folder are skipped.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun InfoRow(label: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(128.dp)
        )
        SelectionContainer(Modifier.weight(1f)) {
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default
            )
        }
    }
}

@Composable
private fun FrameworkInfoCard(info: ApkFrameworkInfo) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Android, null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(info.label, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    Text(
                        info.pkg ?: "(package unreadable)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            InfoRow(
                "Version",
                if (info.versionName.isBlank() && info.versionCode == 0L) "unknown"
                else "${info.versionName.ifBlank { "?" }} (${info.versionCode})"
            )
            InfoRow(
                "SDK",
                "min ${if (info.minSdk > 0) info.minSdk.toString() else "?"} • " +
                    "target ${if (info.targetSdk > 0) info.targetSdk.toString() else "?"}"
            )
            InfoRow("APK size", FileOps.formatSize(info.apkSize))
            InfoRow(
                "Entries",
                "${info.entryCount} total • ${info.fileCount} files • " +
                    "${FileOps.formatSize(info.totalUncompressed)} uncompressed"
            )
            InfoRow(
                "DEX",
                if (info.dexFiles.isEmpty()) "none" else info.dexFiles.joinToString(", ")
            )
            InfoRow("resources.arsc", if (info.hasResourcesArsc) "present" else "absent")
            InfoRow(
                "Native ABIs",
                if (info.nativeAbis.isEmpty()) "none" else info.nativeAbis.joinToString(", ")
            )
            InfoRow("Signature SHA-256", info.signatureSha256 ?: "unreadable", mono = true)
            if (info.notes.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                info.notes.forEach { note ->
                    Text(
                        "• $note",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ReportCard(lines: List<String>, notes: List<String>, extra: String?) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.CheckCircle, null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Done", style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(6.dp))
            SelectionContainer {
                Column {
                    lines.forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                    if (notes.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        notes.forEach { note ->
                            Text(
                                "• $note",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (extra != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            extra,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryGroupCard(group: ApkEntryGroup, expanded: Boolean, onToggle: () -> Unit) {
    Card {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { onToggle() }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    when (group.key) {
                        "manifest" -> Icons.Rounded.Description
                        "dex" -> Icons.Rounded.Code
                        "lib" -> Icons.Rounded.Storage
                        "assets", "res" -> Icons.Rounded.FolderOpen
                        else -> Icons.Rounded.Category
                    },
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(group.label, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${group.count} files • ${FileOps.formatSize(group.bytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    if (expanded) "Collapse" else "Expand"
                )
            }
            if (expanded) {
                SelectionContainer {
                    Column(Modifier.padding(start = 42.dp, end = 12.dp, bottom = 12.dp)) {
                        group.entries.take(100).forEach { name ->
                            Text(
                                name,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        val shown = minOf(group.entries.size, 100)
                        if (group.count > shown) {
                            Text(
                                "… and ${group.count - shown} more",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
