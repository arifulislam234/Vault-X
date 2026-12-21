@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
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
import com.dparadox.vaultx.VaultXApp
import com.dparadox.vaultx.data.db.OperationLog
import com.dparadox.vaultx.data.files.ApkContents
import com.dparadox.vaultx.data.files.ApkFrameworkInfo
import com.dparadox.vaultx.data.files.ApkToolLite
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.OpStatus
import com.dparadox.vaultx.data.files.VxProject
import com.dparadox.vaultx.data.files.Workspace
import com.dparadox.vaultx.ui.MainViewModel
import com.dparadox.vaultx.ui.Nav
import com.dparadox.vaultx.ui.components.*
import com.dparadox.vaultx.ui.openFile
import com.dparadox.vaultx.ui.theme.VxColor
import com.dparadox.vaultx.ui.theme.VxSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun fmtDate(t: Long): String =
    SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(t))

@Composable
private fun SubHeader(title: String, subtitle: String, nav: NavController) {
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
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RowCard(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    VxCard(Modifier.fillMaxWidth(), onClick = onClick, padding = VxSpace.xs) {
        VxListRow(icon, title, sub, tint = VxColor.Teal, onClick = onClick)
    }
}

/** Feature 4 entry + Feature 2/7/8/9/11/12 hub. All rows go to real screens. */
@Composable
fun OperationsCenterScreen(nav: NavController) {
    var picker by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        SubHeader("APK Operations Center", "Real operations on your own APKs", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item { VxSectionLabel("Inspect") }
            item { RowCard(Icons.Rounded.Handyman, "APK Workbench", "Overview, manifest, DEX, smali, build") { picker = "workbench" } }
            item { RowCard(Icons.Rounded.Android, "APK manager", "Installed apps, extract, install, clone, sign") { nav.navigate("apks") } }
            item { RowCard(Icons.Rounded.FolderOpen, "Browse APK contents", "Files inside an APK, extract entries") { picker = "contents" } }
            item { RowCard(Icons.Rounded.Compare, "Compare files / APKs", "Hash, first difference, line diff") { nav.navigate("compare") } }
            item { VxSectionLabel("Decode & Build") }
            item { RowCard(Icons.Rounded.Unarchive, "Decode / rebuild / re-sign", "apktool-style workflow for your own apps") { picker = "apktool" } }
            item { RowCard(Icons.Rounded.Code, "Smali disassemble / assemble", "Edit smali, rebuild DEX") { picker = "smali" } }
            item { RowCard(Icons.Rounded.DataObject, "DEX viewer", "Classes, methods, strings") { picker = "dex" } }
            item { VxSectionLabel("Workspace") }
            item { RowCard(Icons.Rounded.Workspaces, "Projects", "Recent projects, backup, continue working") { nav.navigate("projects") } }
            item { RowCard(Icons.Rounded.History, "Activity & operation queue", "Status, failures, cancel, retry") { nav.navigate("activity") } }
            item { RowCard(Icons.Rounded.Search, "Global search", "Files, folders, projects, tools, recents") { nav.navigate("globalsearch") } }
            item { RowCard(Icons.Rounded.Restore, "Recovery & backup", "Restore backups, interrupted operations") { nav.navigate("recovery") } }
            item { RowCard(Icons.Rounded.MonitorHeart, "Diagnostics", "Permissions, storage, memory, crash log") { nav.navigate("diagnostics") } }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
    picker?.let { mode ->
        InAppFilePicker(
            title = "Choose an APK",
            multi = false,
            onDismiss = { picker = null },
            extensions = if (mode == "dex") setOf("apk", "dex") else setOf("apk", "apks", "xapk", "apkm")
        ) { files ->
            picker = null
            val f = files.firstOrNull() ?: return@InAppFilePicker
            when (mode) {
                "workbench" -> nav.navigate("workbench/${Nav.enc(f.path)}")
                "contents" -> nav.navigate("apkcontents/${Nav.enc(f.path)}")
                "apktool" -> nav.navigate("apktool/${Nav.enc(f.path)}")
                "smali" -> nav.navigate("smali/${Nav.enc(f.path)}")
                "dex" -> nav.navigate("dex/${Nav.enc(f.path)}")
            }
        }
    }
}

/** Feature 2 — sectioned APK Workbench connecting the existing real screens. */
@Composable
fun ApkWorkbenchScreen(path: String, nav: NavController) {
    val apk = remember(path) { File(path) }
    val ctx = LocalContext.current
    val sl = remember { (ctx.applicationContext as VaultXApp).sl }
    var section by remember { mutableStateOf("Overview") }
    val sections = listOf("Overview", "Files", "Manifest", "Resources", "DEX", "Smali", "Assets", "Signatures", "Build", "History")

    val infoResult by produceState<Result<ApkFrameworkInfo>?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { ApkToolLite.frameworkInfo(ctx, apk) } }
    }
    val manifest by produceState<String?>(null, path, section) {
        if (section == "Manifest") {
            value = withContext(Dispatchers.IO) { runCatching { ApkContents.decodeManifest(apk) }.getOrNull() }
        }
    }
    val history by sl.db.opLogDao().all().collectAsState(emptyList())

    Column(Modifier.fillMaxSize()) {
        SubHeader("APK Workbench", apk.name, nav)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = VxSpace.screen),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sections.forEach { s ->
                FilterChip(selected = section == s, onClick = { section = s }, label = { Text(s) })
            }
        }
        Spacer(Modifier.height(VxSpace.sm))

        val info = infoResult?.getOrNull()
        when {
            infoResult == null -> VxLoadingState("Reading APK…")
            info == null -> Column(Modifier.padding(horizontal = VxSpace.screen)) {
                VxEmptyState(
                    Icons.Rounded.ErrorOutline, "Could not read this APK",
                    Workspace.friendlyError(infoResult!!.exceptionOrNull() ?: Exception("Unknown error")),
                    actionLabel = "Back", onAction = { nav.popBackStack() }
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
                verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
            ) {
                when (section) {
                    "Overview" -> {
                        item {
                            VxCard(Modifier.fillMaxWidth()) {
                                Text(info.label.ifBlank { apk.name }, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(6.dp))
                                InfoLine("Package", info.pkg ?: "Unknown")
                                InfoLine("Version", "${info.versionName} (${info.versionCode})")
                                InfoLine("SDK", "min ${info.minSdk} · target ${info.targetSdk}")
                                InfoLine("Size", FileOps.formatSize(info.apkSize))
                                InfoLine("Entries", "${info.entryCount} (${info.fileCount} files)")
                                InfoLine("DEX files", info.dexFiles.joinToString().ifBlank { "None" })
                                InfoLine("Native ABIs", info.nativeAbis.joinToString().ifBlank { "None" })
                                if (info.bundle) InfoLine("Type", "Split bundle")
                                info.notes.forEach { InfoLine("Note", it) }
                            }
                        }
                        item { RowCard(Icons.Rounded.Android, "Open in APK manager", "Install, clone, sign, details") { nav.navigate("apks") } }
                    }
                    "Files" -> {
                        items(info.groups, key = { it.key }) { g ->
                            VxCard(Modifier.fillMaxWidth()) {
                                Text(g.label, style = MaterialTheme.typography.titleSmall)
                                Text("${g.count} entries · ${FileOps.formatSize(g.bytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                g.entries.take(8).forEach {
                                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace)
                                }
                                if (g.count > 8) Text("…and ${g.count - 8} more in APK contents",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        item { RowCard(Icons.Rounded.FolderOpen, "Browse & extract entries", "Full APK contents browser") {
                            nav.navigate("apkcontents/${Nav.enc(apk.path)}")
                        } }
                    }
                    "Manifest" -> item {
                        if (manifest == null) VxLoadingState("Decoding manifest…")
                        else VxCard(Modifier.fillMaxWidth()) {
                            SelectionContainer {
                                Text(manifest!!.ifBlank { "Manifest could not be decoded." },
                                    style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                    "Resources" -> {
                        item {
                            VxCard(Modifier.fillMaxWidth()) {
                                InfoLine("resources.arsc", if (info.hasResourcesArsc) "Present" else "Not present")
                                info.groups.firstOrNull { it.key == "res" }?.let {
                                    InfoLine("res/ entries", "${it.count} · ${FileOps.formatSize(it.bytes)}")
                                }
                                Text("Resource strings can be viewed after decoding (the .arsc file is copied as-is; resources are not recompiled).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        val arsc = ApkToolLite.existingDecodeDir(apk)?.let { File(it, "resources.arsc") }
                        if (arsc != null && arsc.isFile) {
                            item { RowCard(Icons.Rounded.Translate, "View resource strings", "resources.arsc string table") {
                                nav.navigate("arsc/${Nav.enc(arsc.path)}")
                            } }
                        } else {
                            item { RowCard(Icons.Rounded.Unarchive, "Decode first", "Creates the decoded folder with resources.arsc") {
                                nav.navigate("apktool/${Nav.enc(apk.path)}")
                            } }
                        }
                    }
                    "DEX" -> {
                        if (info.dexFiles.isEmpty()) item {
                            VxEmptyState(Icons.Rounded.DataObject, "No DEX files", "This APK has no classes*.dex entries.")
                        }
                        items(info.dexFiles, key = { it }) { dex ->
                            val decoded = ApkToolLite.existingDecodeDir(apk)?.let { File(it, dex) }
                            RowCard(Icons.Rounded.DataObject, dex,
                                if (decoded?.isFile == true) "Classes, methods, strings" else "Decode first, or use Smali") {
                                if (decoded?.isFile == true) nav.navigate("dex/${Nav.enc(decoded.path)}")
                                else nav.navigate("smali/${Nav.enc(apk.path)}")
                            }
                        }
                    }
                    "Smali" -> item {
                        RowCard(Icons.Rounded.Code, "Smali disassemble / edit / assemble",
                            "Real baksmali/smali for your own apps") {
                            nav.navigate("smali/${Nav.enc(apk.path)}")
                        }
                    }
                    "Assets" -> {
                        val assets = info.groups.firstOrNull { it.key == "assets" }
                        if (assets == null || assets.count == 0) item {
                            VxEmptyState(Icons.Rounded.Inventory2, "No assets", "This APK has no assets/ entries.")
                        } else {
                            item {
                                VxCard(Modifier.fillMaxWidth()) {
                                    Text("${assets.count} asset entries · ${FileOps.formatSize(assets.bytes)}",
                                        style = MaterialTheme.typography.titleSmall)
                                    assets.entries.take(30).forEach {
                                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                            item { RowCard(Icons.Rounded.FolderOpen, "Extract assets", "APK contents browser") {
                                nav.navigate("apkcontents/${Nav.enc(apk.path)}")
                            } }
                        }
                    }
                    "Signatures" -> item {
                        VxCard(Modifier.fillMaxWidth()) {
                            Text("Signing certificate SHA-256", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            SelectionContainer {
                                Text(info.signatureSha256 ?: "Could not read a signing certificate.",
                                    style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text("A rebuilt APK is signed with the Vault X key, so it cannot update the original install.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    "Build" -> {
                        item { RowCard(Icons.Rounded.Unarchive, "Decode / rebuild / re-sign",
                            "Decoded folder, rebuild output, signing") {
                            nav.navigate("apktool/${Nav.enc(apk.path)}")
                        } }
                        item { RowCard(Icons.Rounded.Workspaces, "Projects & backups",
                            "Decoded/smali projects, backup and restore") { nav.navigate("projects") } }
                    }
                    "History" -> {
                        val mine = history.filter { it.path == apk.path || it.title.contains(apk.name) }
                        if (mine.isEmpty()) item {
                            VxEmptyState(Icons.Rounded.History, "No operations yet",
                                "Backups and queued operations for this APK will appear here.")
                        }
                        items(mine, key = { it.id }) { op -> OpLogRow(op) }
                    }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun OpLogRow(op: OperationLog) {
    VxCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when (op.status) {
                    "done" -> Icons.Rounded.CheckCircle
                    "failed" -> Icons.Rounded.ErrorOutline
                    "cancelled" -> Icons.Rounded.Cancel
                    else -> Icons.Rounded.Schedule
                },
                null,
                tint = when (op.status) {
                    "done" -> VxColor.Emerald
                    "failed" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(op.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${op.status} · ${fmtDate(op.at)}" + if (op.detail.isNotBlank()) " · ${op.detail}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Features 7 + 11 — projects, continue, backup (queued), restore. */
@Composable
fun ProjectsScreen(nav: NavController, main: MainViewModel) {
    val ctx = LocalContext.current
    val sl = remember { (ctx.applicationContext as VaultXApp).sl }
    var tick by remember { mutableIntStateOf(0) }
    val projects by produceState<List<VxProject>?>(null, tick) {
        value = withContext(Dispatchers.IO) { runCatching { Workspace.scanProjects() }.getOrDefault(emptyList()) }
    }
    var confirmDelete by remember { mutableStateOf<VxProject?>(null) }
    var restorePicker by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        SubHeader("Projects", "Decoded, smali and backup projects — originals stay separate", nav)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = VxSpace.screen),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton({ restorePicker = true }, Modifier.weight(1f)) {
                Icon(Icons.Rounded.Restore, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text("Restore backup")
            }
            OutlinedButton({ tick++ }) { Icon(Icons.Rounded.Refresh, "Refresh") }
        }
        Spacer(Modifier.height(VxSpace.sm))
        val list = projects
        when {
            list == null -> VxLoadingState("Scanning projects…")
            list.isEmpty() -> Column(Modifier.padding(horizontal = VxSpace.screen)) {
                VxEmptyState(Icons.Rounded.Workspaces, "No projects yet",
                    "Decode an APK or disassemble smali and the project will appear here.",
                    actionLabel = "APK Operations", onAction = { nav.navigate("operations") })
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
                verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
            ) {
                items(list, key = { it.dir.path }) { p ->
                    VxCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            VxIconTile(
                                when (p.kind) {
                                    "Smali" -> Icons.Rounded.Code
                                    "Backup" -> Icons.Rounded.Backup
                                    "Output" -> Icons.Rounded.Android
                                    else -> Icons.Rounded.Folder
                                }, VxColor.Teal
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.dir.name, style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${p.kind} · ${p.fileCount} files · ${FileOps.formatSize(p.sizeBytes)} · ${fmtDate(p.modifiedAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                if (p.originalApk != null) Text("Original APK kept separate: ${p.originalApk.name}",
                                    style = MaterialTheme.typography.bodySmall, color = VxColor.Emerald)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton({
                                if (p.dir.isDirectory) {
                                    main.pendingFilesAction = "path:" + p.dir.path
                                    main.tab = 0
                                    nav.popBackStack("main", false)
                                } else openFile(ctx, nav, p.dir)
                            }, Modifier.weight(1f)) { Text("Continue") }
                            if (p.dir.isDirectory) OutlinedButton({
                                sl.queue.enqueue("Backup ${p.dir.name}", p.dir.path) { report ->
                                    val zip = Workspace.backupProject(p.dir, report)
                                    tick++
                                    "Saved ${zip.name}"
                                }
                                Toast.makeText(ctx, "Backup queued — see Activity", Toast.LENGTH_SHORT).show()
                            }) { Text("Backup") }
                            if (p.kind == "Backup") OutlinedButton({
                                sl.queue.enqueue("Restore ${p.dir.name}", p.dir.path) { report ->
                                    val dest = Workspace.restoreBackup(p.dir, report)
                                    tick++
                                    "Restored to ${dest.name}"
                                }
                                Toast.makeText(ctx, "Restore queued — see Activity", Toast.LENGTH_SHORT).show()
                            }) { Text("Restore") }
                            IconButton({ confirmDelete = p }) {
                                Icon(Icons.Rounded.DeleteOutline, "Delete project")
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }
    if (restorePicker) {
        InAppFilePicker("Choose a backup ZIP", multi = false,
            onDismiss = { restorePicker = false }, extensions = setOf("zip")) { files ->
            restorePicker = false
            val f = files.firstOrNull() ?: return@InAppFilePicker
            sl.queue.enqueue("Restore ${f.name}", f.path) { report ->
                val dest = Workspace.restoreBackup(f, report)
                tick++
                "Restored to ${dest.name}"
            }
            Toast.makeText(ctx, "Restore queued — see Activity", Toast.LENGTH_SHORT).show()
        }
    }
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this project?") },
            text = { Text("${p.dir.name} will be deleted. The original APK (if any) is not touched. Back up first if you need it.") },
            confirmButton = {
                TextButton({
                    confirmDelete = null
                    sl.queue.enqueue("Delete ${p.dir.name}", p.dir.path) {
                        check(p.dir.deleteRecursively()) { "Could not delete everything" }
                        tick++
                        "Deleted"
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Cancel") } }
        )
    }
}

/** Features 8 + 10 — live queue with cancel/retry, plus persisted activity. */
@Composable
fun ActivityScreen(nav: NavController) {
    val ctx = LocalContext.current
    val sl = remember { (ctx.applicationContext as VaultXApp).sl }
    val ops by sl.queue.ops.collectAsState()
    val history by sl.db.opLogDao().all().collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        SubHeader("Activity", "Operation queue and history", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item { VxSectionLabel("Operation queue") }
            if (ops.isEmpty()) item {
                VxEmptyState(Icons.Rounded.Queue, "Queue is empty",
                    "Backups, restores and deletes run here one at a time, with cancel and retry.")
            }
            items(ops, key = { it.id }) { op ->
                VxCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(op.title, style = MaterialTheme.typography.titleSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(op.status.name.lowercase() + if (op.detail.isNotBlank()) " · ${op.detail}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                        }
                        when (op.status) {
                            OpStatus.QUEUED, OpStatus.RUNNING ->
                                TextButton({ sl.queue.cancel(op.id) }) { Text("Cancel") }
                            OpStatus.FAILED, OpStatus.CANCELLED ->
                                TextButton({ sl.queue.retry(op.id) }) { Text("Retry") }
                            OpStatus.DONE -> Icon(Icons.Rounded.CheckCircle, null, tint = VxColor.Emerald)
                        }
                    }
                    if (op.status == OpStatus.RUNNING) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
            if (ops.any { it.status == OpStatus.DONE || it.status == OpStatus.FAILED }) item {
                OutlinedButton({ sl.queue.clearFinished() }) { Text("Clear finished") }
            }
            item { VxSectionLabel("History") }
            if (history.isEmpty()) item {
                VxEmptyState(Icons.Rounded.History, "No history yet",
                    "Finished operations are saved here with their status.")
            }
            items(history, key = { it.id }) { op -> OpLogRow(op) }
            if (history.isNotEmpty()) item {
                OutlinedButton({ confirmClear = true }) { Text("Clear history") }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear history?") },
        text = { Text("Only the activity list is cleared. Files and projects are not touched.") },
        confirmButton = {
            TextButton({
                confirmClear = false
                scope.launch(Dispatchers.IO) { runCatching { sl.db.opLogDao().clear() } }
            }) { Text("Clear") }
        },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } }
    )
}

/** Feature 9 — unified search: tools, projects, recents, files/folders. */
@Composable
fun GlobalSearchScreen(nav: NavController, main: MainViewModel) {
    val ctx = LocalContext.current
    val sl = remember { (ctx.applicationContext as VaultXApp).sl }
    var query by remember { mutableStateOf("") }
    val recents by sl.db.favDao().recents().collectAsState(emptyList())
    val tools = remember {
        listOf(
            Triple("APK manager", "apks", Icons.Rounded.Android),
            Triple("APK Operations Center", "operations", Icons.Rounded.Handyman),
            Triple("Projects", "projects", Icons.Rounded.Workspaces),
            Triple("Activity & queue", "activity", Icons.Rounded.History),
            Triple("Recovery & backup", "recovery", Icons.Rounded.Restore),
            Triple("Diagnostics", "diagnostics", Icons.Rounded.MonitorHeart),
            Triple("Storage analyzer", "analyzer", Icons.Rounded.DonutLarge),
            Triple("Recycle bin", "trash", Icons.Rounded.DeleteOutline),
            Triple("Encrypted vault", "vault", Icons.Rounded.Lock),
            Triple("Cache cleaner", "cache", Icons.Rounded.CleaningServices),
            Triple("PDF tools", "pdftools", Icons.Rounded.PictureAsPdf),
            Triple("Media compressor", "compress", Icons.Rounded.Compress),
            Triple("FTP server", "ftp", Icons.Rounded.Dns),
            Triple("Google Drive", "drive", Icons.Rounded.CloudQueue),
            Triple("File compare", "compare", Icons.Rounded.Compare),
            Triple("Share console", "console", Icons.Rounded.Terminal),
            Triple("Settings", "settings", Icons.Rounded.Settings),
            Triple("Help & guides", "help", Icons.Rounded.HelpOutline)
        )
    }
    var results by remember { mutableStateOf<List<File>?>(null) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(query, recents) {
        if (query.trim().length < 2) { results = null; searching = false; return@LaunchedEffect }
        searching = true
        kotlinx.coroutines.delay(350)
        val recentFiles = recents.map { File(it.path) }.filter { it.exists() }
        results = withContext(Dispatchers.IO) {
            runCatching { Workspace.globalSearch(query, recentFiles) }.getOrDefault(emptyList())
        }
        searching = false
    }
    val toolHits = if (query.trim().length < 2) emptyList()
        else tools.filter { it.first.contains(query.trim(), ignoreCase = true) }

    Column(Modifier.fillMaxSize()) {
        SubHeader("Global search", "Files, folders, projects, tools, recents", nav)
        OutlinedTextField(
            query, { query = it }, singleLine = true,
            placeholder = { Text("Search everything…") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = VxSpace.screen)
        )
        Spacer(Modifier.height(VxSpace.sm))
        when {
            query.trim().length < 2 -> Column(Modifier.padding(horizontal = VxSpace.screen)) {
                VxEmptyState(Icons.Rounded.Search, "Type at least 2 letters",
                    "Search is bounded for speed on a small phone and reads names only, never file contents.")
            }
            searching && results == null -> VxLoadingState("Searching…")
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
                verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
            ) {
                if (toolHits.isNotEmpty()) {
                    item { VxSectionLabel("Tools") }
                    items(toolHits, key = { it.second }) { (label, route, icon) ->
                        RowCard(icon, label, "Open tool") { nav.navigate(route) }
                    }
                }
                item { VxSectionLabel("Files & folders") }
                val files = results.orEmpty()
                if (files.isEmpty() && !searching) item {
                    VxEmptyState(Icons.Rounded.SearchOff, "Nothing found",
                        "No file, folder or project name matches \"${query.trim()}\".")
                }
                items(files, key = { it.path }) { f ->
                    RowCard(
                        if (f.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                        f.name, f.path
                    ) {
                        if (f.isDirectory) {
                            main.pendingFilesAction = "path:" + f.path
                            main.tab = 0
                            nav.popBackStack("main", false)
                        } else openFile(ctx, nav, f)
                    }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }
}

/** Feature 11 — recovery leftovers + backup restore entry. */
@Composable
fun RecoveryScreen(nav: NavController) {
    val ctx = LocalContext.current
    val sl = remember { (ctx.applicationContext as VaultXApp).sl }
    var tick by remember { mutableIntStateOf(0) }
    val leftovers by produceState<List<File>?>(null, tick) {
        value = withContext(Dispatchers.IO) { runCatching { Workspace.recoveryLeftovers() }.getOrDefault(emptyList()) }
    }
    var confirmClean by remember { mutableStateOf<File?>(null) }

    Column(Modifier.fillMaxSize()) {
        SubHeader("Recovery & backup", "Interrupted operations and project backups", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item { RowCard(Icons.Rounded.Workspaces, "Projects & backups",
                "Back up a project or restore a backup ZIP") { nav.navigate("projects") } }
            item { RowCard(Icons.Rounded.History, "Activity & queue",
                "See failed operations and retry them") { nav.navigate("activity") } }
            item { VxSectionLabel("Interrupted operations") }
            val list = leftovers
            when {
                list == null -> item { VxLoadingState("Checking…") }
                list.isEmpty() -> item {
                    VxEmptyState(Icons.Rounded.CheckCircle, "Nothing interrupted",
                        "No partial (.part/.tmp) files were found in Vault X folders.")
                }
                else -> items(list, key = { it.path }) { f ->
                    VxCard(Modifier.fillMaxWidth()) {
                        Text(f.name, style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${FileOps.formatSize(f.length())} · ${fmtDate(f.lastModified())}\n${f.parent}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        Spacer(Modifier.height(6.dp))
                        Text("This is a partial file from an interrupted operation. Deleting it does not touch the original project.",
                            style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton({ confirmClean = f }) { Text("Delete partial file") }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
    confirmClean?.let { f ->
        AlertDialog(
            onDismissRequest = { confirmClean = null },
            title = { Text("Delete partial file?") },
            text = { Text("${f.name} (${FileOps.formatSize(f.length())}) will be deleted. Original files are not touched.") },
            confirmButton = {
                TextButton({
                    confirmClean = null
                    sl.queue.enqueue("Clean partial ${f.name}", f.path) {
                        check(f.delete()) { "Could not delete the partial file" }
                        tick++
                        "Deleted"
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton({ confirmClean = null }) { Text("Cancel") } }
        )
    }
}

/** Feature 12 — diagnostics with readable states, no sensitive data. */
@Composable
fun DiagnosticsScreen(nav: NavController) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val items by produceState<List<com.dparadox.vaultx.data.files.DiagItem>?>(null, tick) {
        value = withContext(Dispatchers.IO) { runCatching { Workspace.diagnostics(ctx) }.getOrDefault(emptyList()) }
    }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Diagnostics", "Permissions, storage, memory — no file contents", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            val list = items
            if (list == null) item { VxLoadingState("Checking…") }
            else items(list, key = { it.label }) { d ->
                VxCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (d.ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                            null,
                            tint = if (d.ok) VxColor.Emerald else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.label, style = MaterialTheme.typography.titleSmall)
                            Text(d.value, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ tick++ }, Modifier.weight(1f)) { Text("Check again") }
                    FilledTonalButton({ nav.navigate("recovery") }, Modifier.weight(1f)) { Text("Recovery") }
                }
            }
            item {
                VxCard(Modifier.fillMaxWidth()) {
                    Text("If something fails", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Invalid or corrupted APK/ZIP files are reported, not opened. " +
                        "Heavy work runs off the main thread and through the operation queue, " +
                        "where it can be cancelled or retried. Diagnostic logs never include file contents or tokens.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}
