@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import android.util.Base64
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.data.files.ApkRebuildReport
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.SmaliAssembleReport
import com.dparadox.vaultx.data.files.SmaliDisassembleReport
import com.dparadox.vaultx.data.files.SmaliTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Same path encoding as Nav.enc in AppRoot, replicated inline. */
private fun encSmaliPath(s: String): String = Base64.encodeToString(
    s.toByteArray(),
    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
)

/**
 * Real smali flow (baksmali/smali libraries): pick a classes*.dex entry of
 * an APK (multi-dex listed as chips) or a plain .dex, disassemble to a
 * folder of .smali files, browse/search them, open in the VaultX text
 * editor, assemble back to a dex, and for an APK rebuild + re-sign with
 * the assembled dex replacing the original entry.
 *
 * Honest label, also shown on screen: for your own apps; the rebuilt APK
 * is signed with the VaultX key and cannot update the original install.
 */
@Composable
fun SmaliScreen(path: String, nav: NavController) {
    val source = remember(path) { File(path) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val isApk = remember(path) { SmaliTools.isApk(source) }

    var entry by rememberSaveable(path) { mutableStateOf<String?>(null) }
    var query by rememberSaveable(path) { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }
    var confirmDisassemble by remember { mutableStateOf(false) }
    var disReport by remember(path) { mutableStateOf<SmaliDisassembleReport?>(null) }
    var asmReport by remember(path) { mutableStateOf<SmaliAssembleReport?>(null) }
    var rebuildReport by remember(path) { mutableStateOf<ApkRebuildReport?>(null) }
    var lastError by remember(path) { mutableStateOf<String?>(null) }
    var showError by remember { mutableStateOf(false) }
    var navMode by rememberSaveable(path) { mutableStateOf("Files") }
    val clipboard = LocalClipboardManager.current

    val entries by produceState<List<String>?>(null, path) {
        value = withContext(Dispatchers.IO) { SmaliTools.dexEntries(source) }
    }
    LaunchedEffect(entries) {
        if (entry == null) entry = entries?.firstOrNull()
    }

    val workDir = remember(path, entry) { entry?.let { SmaliTools.workDir(source, it) } }
    val assembled = remember(path, entry) { entry?.let { SmaliTools.assembledDex(source, it) } }
    val existingCount by produceState(0, path, entry, refreshTick) {
        value = withContext(Dispatchers.IO) {
            workDir?.let { SmaliTools.countSmaliFiles(it) } ?: 0
        }
    }
    val assembledExists by produceState(false, path, entry, refreshTick) {
        value = withContext(Dispatchers.IO) { assembled?.let { it.isFile && it.length() > 0 } ?: false }
    }
    val listing by produceState<Pair<List<File>, Int>?>(null, path, entry, query, refreshTick) {
        value = null
        value = withContext(Dispatchers.IO) {
            val dir = workDir
            if (dir == null) emptyList<File>() to 0 else SmaliTools.listSmaliFiles(dir, query)
        }
    }

    // Method outline: scanned once per disassembly (caps keep 4 GB phones
    // safe), then filtered in memory by the search box.
    var methodIndex by remember(path, entry) {
        mutableStateOf<List<Pair<File, String>>?>(null)
    }
    LaunchedEffect(navMode, workDir, refreshTick) {
        if (navMode != "Methods") return@LaunchedEffect
        val dir = workDir ?: return@LaunchedEffect
        methodIndex = null
        methodIndex = withContext(Dispatchers.IO) { scanSmaliMethods(dir) }
    }

    fun disassemble() {
        val e = entry ?: return
        val dir = workDir ?: return
        scope.launch {
            busy = "disassemble"
            progress = "Starting baksmali…"
            val result = withContext(Dispatchers.IO) {
                SmaliTools.disassemble(source, e, dir) { progress = it }
            }
            busy = null
            result.onSuccess {
                disReport = it
                refreshTick++
                snack.showSnackbar("Disassembled ${it.fileCount} smali files")
            }.onFailure {
                lastError = "Disassemble failed:\n" + (it.message ?: it.javaClass.simpleName)
                snack.showSnackbar("Disassemble failed — tap View error for details")
            }
        }
    }

    fun assemble() {
        val dir = workDir ?: return
        val out = assembled ?: return
        scope.launch {
            busy = "assemble"
            progress = "Starting smali assembly…"
            val result = withContext(Dispatchers.IO) {
                SmaliTools.assemble(dir, out) { progress = it }
            }
            busy = null
            result.onSuccess {
                asmReport = it
                refreshTick++
                snack.showSnackbar("Assembled ${it.outDex.name}")
            }.onFailure {
                lastError = "Assemble failed:\n" + (it.message ?: it.javaClass.simpleName)
                snack.showSnackbar("Assemble failed — tap View error for details")
            }
        }
    }

    fun rebuildApk() {
        val e = entry ?: return
        val dex = assembled ?: return
        scope.launch {
            busy = "rebuild"
            progress = "Starting rebuild…"
            val result = withContext(Dispatchers.IO) {
                SmaliTools.rebuildApkWithDex(ctx, source, e, dex) { progress = it }
            }
            busy = null
            result.onSuccess {
                rebuildReport = it
                refreshTick++
                snack.showSnackbar("Rebuilt + signed: ${it.outApk.path}")
            }.onFailure {
                lastError = "Rebuild failed:\n" + (it.message ?: it.javaClass.simpleName)
                snack.showSnackbar("Rebuild failed — tap View error for details")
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
                    Column {
                        Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Smali • disassemble / edit / assemble, own apps",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Info, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Real smali (baksmali/smali libraries). For inspecting and editing " +
                            "your own apps. A rebuilt APK is signed with the VaultX key, not " +
                            "the original developer key, so it cannot update the original " +
                            "install. Multi-dex: one classes*.dex at a time; the others are " +
                            "packed unchanged.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            if (entries == null) {
                Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (entries!!.isEmpty()) {
                Text(
                    "No classes*.dex found in this file.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            } else {
                if (entries!!.size > 1) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        entries!!.forEach { e ->
                            FilterChip(entry == e, { entry = e }, { Text(e) })
                        }
                    }
                }
                Text(
                    "DEX entry: ${entry ?: "—"} • smali folder: ${workDir?.path ?: "—"}" +
                        if (existingCount > 0) " • $existingCount .smali files" else " • not disassembled yet",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            if (busy != null) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        progress.ifBlank { "Working…" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { if (existingCount > 0) confirmDisassemble = true else disassemble() },
                    enabled = busy == null && entry != null,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Code, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Disassemble", maxLines = 1)
                }
                Button(
                    onClick = { assemble() },
                    enabled = busy == null && existingCount > 0,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Build, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Assemble dex", maxLines = 1)
                }
            }
            if (isApk) {
                Button(
                    onClick = { rebuildApk() },
                    enabled = busy == null && assembledExists,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.Handyman, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rebuild APK with assembled dex + re-sign", maxLines = 1)
                }
                if (!assembledExists) {
                    Text(
                        "Assemble the smali first; then the rebuilt APK replaces ${entry ?: "classes.dex"} " +
                            "in the decoded folder and re-signs with the VaultX key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
            } else if (assembledExists && assembled != null) {
                Text(
                    "Assembled dex: ${assembled.path} (${FileOps.formatSize(assembled.length())})",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }

            disReport?.notes?.forEach { note ->
                Text(
                    "• $note",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }
            asmReport?.let {
                Text(
                    "Assembled: ${it.outDex.path} (${FileOps.formatSize(it.outDex.length())})",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }
            rebuildReport?.let {
                Text(
                    "Rebuilt APK: ${it.outApk.path} (${FileOps.formatSize(it.outApk.length())}, " +
                        "signed: ${if (it.signed) "VaultX key V1+V2+V3" else "no"})",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }

            lastError?.let { err ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            err.lineSequence().firstOrNull() ?: "Error",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        TextButton({ showError = true }) { Text("View error") }
                        IconButton({ lastError = null }) { Icon(Icons.Rounded.Close, "Dismiss") }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Files", "Classes", "Methods").forEach { mode ->
                    FilterChip(navMode == mode, { navMode = mode }, { Text(mode) })
                }
            }

            OutlinedTextField(
                query, { query = it },
                label = {
                    Text(when (navMode) {
                        "Classes" -> "Search classes"
                        "Methods" -> "Search methods"
                        else -> "Search smali (path or content)"
                    })
                }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (query.isNotEmpty()) ({
                    IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                }) else null,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )

            val list = listing?.first.orEmpty()
            val total = listing?.second ?: 0
            when (navMode) {
                "Classes" -> {
                    val q = query.trim().lowercase()
                    val classes = remember(list, workDir, q) {
                        list.map { f ->
                            val rel = workDir?.let { f.relativeTo(it).path } ?: f.name
                            f to rel.removeSuffix(".smali").replace('/', '.')
                        }.filter { q.isEmpty() || it.second.lowercase().contains(q) }
                    }
                    Text(
                        if (total == 0) "No .smali files — disassemble first."
                        else "${classes.size} class(es) shown" +
                            if (total > list.size) " (of $total files; refine the search)" else "",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(classes, key = { it.first.path }) { (f, className) ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    nav.navigate("editor/" + encSmaliPath(f.path))
                                },
                                headlineContent = {
                                    Text(className, fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                },
                                supportingContent = { Text(FileOps.formatSize(f.length())) },
                                trailingContent = { Icon(Icons.Rounded.Edit, "Edit") }
                            )
                            HorizontalDivider()
                        }
                    }
                }
                "Methods" -> {
                    val q = query.trim().lowercase()
                    val methods = remember(methodIndex, q) {
                        methodIndex.orEmpty().filter {
                            q.isEmpty() || it.second.lowercase().contains(q) ||
                                it.first.name.lowercase().contains(q)
                        }
                    }
                    Text(
                        when {
                            existingCount == 0 -> "No .smali files — disassemble first."
                            methodIndex == null -> "Scanning methods…"
                            else -> "${methods.size} method(s)" +
                                (if (methods.size > 1000) " — showing first 1000, refine the search" else "") +
                                ". Tap opens the class file in the editor (use Find there to jump to the method); copy button copies the signature."
                        },
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(methods.take(1000),
                            key = { it.first.path + "|" + it.second }) { (f, sig) ->
                            val rel = workDir?.let { f.relativeTo(it).path } ?: f.name
                            ListItem(
                                modifier = Modifier.clickable {
                                    nav.navigate("editor/" + encSmaliPath(f.path))
                                },
                                headlineContent = {
                                    Text(sig, fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                },
                                supportingContent = {
                                    Text(rel.removeSuffix(".smali").replace('/', '.'),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                trailingContent = {
                                    IconButton({
                                        clipboard.setText(AnnotatedString(sig))
                                        scope.launch { snack.showSnackbar("Method signature copied") }
                                    }) { Icon(Icons.Rounded.ContentCopy, "Copy signature") }
                                }
                            )
                            HorizontalDivider()
                        }
                    }
                }
                else -> {
                    Text(
                        when {
                            listing == null -> "Listing smali files…"
                            total == 0 -> "No .smali files — disassemble first."
                            total > list.size -> "$total matches — showing first ${list.size}, refine the search"
                            else -> "$total .smali files — tap to edit"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(list, key = { it.path }) { f ->
                            val rel = workDir?.let { f.relativeTo(it).path } ?: f.name
                            ListItem(
                                modifier = Modifier.clickable {
                                    nav.navigate("editor/" + encSmaliPath(f.path))
                                },
                                headlineContent = {
                                    Text(
                                        rel,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis
                                    )
                                },
                                supportingContent = { Text(FileOps.formatSize(f.length())) },
                                trailingContent = { Icon(Icons.Rounded.Edit, "Edit") }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (showError) {
        val err = lastError.orEmpty()
        AlertDialog(
            onDismissRequest = { showError = false },
            title = { Text("Error details") },
            text = {
                SelectionContainer {
                    Text(err, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton({
                    clipboard.setText(AnnotatedString(err))
                    showError = false
                    scope.launch { snack.showSnackbar("Error copied") }
                }) { Text("Copy") }
            },
            dismissButton = { TextButton({ showError = false }) { Text("Close") } }
        )
    }

    if (confirmDisassemble) {
        AlertDialog(
            onDismissRequest = { confirmDisassemble = false },
            title = { Text("Disassemble again?") },
            text = {
                Text(
                    "The existing $existingCount .smali files in ${workDir?.path} will be " +
                        "deleted and recreated from ${entry ?: "the dex"}. Edits you made " +
                        "there will be lost."
                )
            },
            confirmButton = {
                TextButton({
                    confirmDisassemble = false
                    disassemble()
                }) { Text("Disassemble") }
            },
            dismissButton = {
                TextButton({ confirmDisassemble = false }) { Text("Cancel") }
            }
        )
    }
}


/**
 * Scans .smali files for ".method" declarations (file to signature).
 * Capped for 4 GB phones: at most 3000 files, 1 MB read per file,
 * 20000 methods. Runs on the caller's IO dispatcher.
 */
private fun scanSmaliMethods(dir: File): List<Pair<File, String>> {
    if (!dir.isDirectory) return emptyList()
    val out = ArrayList<Pair<File, String>>()
    var files = 0
    dir.walkTopDown().filter { it.isFile && it.extension == "smali" }.take(3000).forEach { f ->
        if (files >= 3000 || out.size >= 20000) return@forEach
        files++
        runCatching {
            f.bufferedReader().useLines { lines ->
                var read = 0
                for (line in lines) {
                    read += line.length
                    if (read > 1_000_000 || out.size >= 20000) break
                    val t = line.trim()
                    if (t.startsWith(".method ")) {
                        out += f to t.removePrefix(".method ").trim()
                    }
                }
            }
        }
    }
    return out
}
