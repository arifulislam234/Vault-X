@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.VaultXApp
import com.dparadox.vaultx.data.files.*
import com.dparadox.vaultx.ui.components.*
import com.dparadox.vaultx.ui.theme.VxColor
import com.dparadox.vaultx.ui.theme.VxSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun advDate(timeMs: Long): String =
    if (timeMs <= 0) "unknown" else
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(timeMs))

private fun storageRootAdv(): File = Environment.getExternalStorageDirectory()

private fun downloadAdv(): File =
    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

@Composable
private fun AdvHeader(title: String, subtitle: String, nav: NavController) {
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
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AdvCard(content: @Composable ColumnScope.() -> Unit) {
    VxCard(Modifier.fillMaxWidth(), padding = VxSpace.md, content = content)
}

@Composable
private fun NoteText(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun MessageText(message: String?) {
    if (!message.isNullOrBlank()) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BusyRow(busy: Boolean, progress: String) {
    if (busy) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(progress.ifBlank { "Working…" }, style = MaterialTheme.typography.bodyMedium)
        }
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else if (progress.isNotBlank()) {
        Text(progress, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ConfirmAdv(
    title: String, text: String, confirmLabel: String,
    onDismiss: () -> Unit, onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AdvField(
    label: String, value: String, onChange: (String) -> Unit,
    modifier: Modifier = Modifier, singleLine: Boolean = true, placeholder: String? = null
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = singleLine, modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange)
    }
}

@Composable
private fun PathRow(icon: ImageVector, title: String, subtitle: String, onClick: (() -> Unit)? = null) {
    VxListRow(icon, title, subtitle, tint = VxColor.Teal, onClick = onClick)
}

// ---------------------------------------------------------------------
// Feature 20: Batch operations
// ---------------------------------------------------------------------

private enum class BatchKind { RENAME, COPY, MOVE, EXTRACT, ANALYSIS }

private data class BatchJobSpec(
    val kind: BatchKind,
    val files: List<File>,
    val dest: File?,
    val plan: List<RenamePlanItem> = emptyList()
)

/**
 * Batch rename, copy, move, archive extract and APK analysis.
 * Jobs run one at a time through the app operation queue, report progress,
 * list every failure, and failed items can be retried. Copy, move and
 * extract never overwrite an existing name.
 */
@Composable
fun BatchScreen(nav: NavController) {
    val ctx = LocalContext.current
    val sl = remember { (ctx.applicationContext as VaultXApp).sl }
    val scope = rememberCoroutineScope()

    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var kind by remember { mutableStateOf(BatchKind.RENAME) }
    var prefix by remember { mutableStateOf("file-") }
    var startNumber by remember { mutableStateOf("1") }
    var digits by remember { mutableStateOf("3") }
    var includeOriginal by remember { mutableStateOf(false) }
    var recursiveFolder by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<List<RenamePlanItem>>(emptyList()) }
    var dest by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<BatchItemResult>>(emptyList()) }
    var apkInfos by remember { mutableStateOf<List<ApkBatchInfo>>(emptyList()) }
    var lastJob by remember { mutableStateOf<BatchJobSpec?>(null) }
    var batchOpId by remember { mutableStateOf<Long?>(null) }
    val queueOps by sl.queue.ops.collectAsState()
    var pickFiles by remember { mutableStateOf(false) }
    var pickFolder by remember { mutableStateOf(false) }
    var pickDest by remember { mutableStateOf(false) }
    var pendingJob by remember { mutableStateOf<BatchJobSpec?>(null) }

    val failures = results.filter { !it.ok }

    // If the queued job is cancelled in Activity before it starts, unlock the screen.
    LaunchedEffect(queueOps, batchOpId) {
        val op = queueOps.firstOrNull { it.id == batchOpId }
        if (busy && op?.status == OpStatus.CANCELLED) {
            busy = false
            progress = "Batch cancelled."
        }
    }

    fun addFiles(picked: List<File>) {
        val merged = (files + picked).distinctBy { it.absolutePath }
        if (merged.size > AdvancedTools.MAX_BATCH_FILES) {
            Toast.makeText(
                ctx, "Batch is capped at ${AdvancedTools.MAX_BATCH_FILES} files",
                Toast.LENGTH_LONG
            ).show()
        }
        files = merged.take(AdvancedTools.MAX_BATCH_FILES)
        preview = emptyList()
    }

    fun startJob(spec: BatchJobSpec) {
        if (busy || spec.files.isEmpty()) return
        busy = true
        results = emptyList()
        if (spec.kind == BatchKind.ANALYSIS) apkInfos = emptyList()
        progress = "Queued in the operation queue…"
        lastJob = spec
        val title = when (spec.kind) {
            BatchKind.RENAME -> "Batch rename ${spec.files.size} file(s)"
            BatchKind.COPY -> "Batch copy ${spec.files.size} file(s)"
            BatchKind.MOVE -> "Batch move ${spec.files.size} file(s)"
            BatchKind.EXTRACT -> "Batch extract ${spec.files.size} archive(s)"
            BatchKind.ANALYSIS -> "Batch APK analysis ${spec.files.size} file(s)"
        }
        batchOpId = sl.queue.enqueue(title, spec.files.firstOrNull()?.path.orEmpty()) { report ->
            fun onProgress(msg: String) {
                report(msg)
                scope.launch(Dispatchers.Main) { progress = msg }
            }
            try {
                val jobResults: List<BatchItemResult> = when (spec.kind) {
                    BatchKind.RENAME -> AdvancedTools.applyRename(spec.plan, ::onProgress)
                    BatchKind.COPY -> AdvancedTools.copyOrMove(
                        spec.files, spec.dest ?: downloadAdv(), move = false, onProgress = ::onProgress
                    )
                    BatchKind.MOVE -> AdvancedTools.copyOrMove(
                        spec.files, spec.dest ?: downloadAdv(), move = true, onProgress = ::onProgress
                    )
                    BatchKind.EXTRACT -> AdvancedTools.extractArchives(
                        spec.files, spec.dest ?: downloadAdv(), ::onProgress
                    )
                    BatchKind.ANALYSIS -> {
                        val infos = AdvancedTools.analyzeApks(ctx, spec.files, ::onProgress)
                        withContext(Dispatchers.Main) { apkInfos = infos }
                        infos.map { info ->
                            BatchItemResult(
                                info.file, info.error == null,
                                info.error ?: "${info.pkg} · v${info.versionName} (${info.versionCode})"
                            )
                        }
                    }
                }
                val okCount = jobResults.count { it.ok }
                val summary = "$okCount of ${jobResults.size} succeeded" +
                    if (jobResults.size > okCount) ", ${jobResults.size - okCount} failed (see list, retry is available)" else ""
                withContext(Dispatchers.Main) {
                    results = jobResults
                    progress = summary
                    busy = false
                    if (spec.kind == BatchKind.RENAME) preview = emptyList()
                }
                summary
            } catch (e: kotlinx.coroutines.CancellationException) {
                scope.launch(Dispatchers.Main) {
                    progress = "Batch cancelled."
                    busy = false
                }
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progress = Workspace.friendlyError(e)
                    busy = false
                }
                throw e
            }
        }
    }

    fun retryFailed() {
        val spec = lastJob ?: return
        val failedPaths = failures.map { it.file.absolutePath }.toSet()
        if (failedPaths.isEmpty()) return
        val retrySpec = spec.copy(
            files = spec.files.filter { it.absolutePath in failedPaths },
            plan = spec.plan.filter { it.file.absolutePath in failedPaths }
        )
        startJob(retrySpec)
    }

    Column(Modifier.fillMaxSize()) {
        AdvHeader("Batch operations", "Rename, copy, move, extract and analyse many files at once", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item {
                AdvCard {
                    VxSectionLabel("1. Choose files")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ pickFiles = true }, Modifier.weight(1f)) {
                            Icon(Icons.Rounded.InsertDriveFile, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Pick files")
                        }
                        OutlinedButton({ pickFolder = true }, Modifier.weight(1f)) {
                            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Pick folder")
                        }
                    }
                    ToggleRow("Include sub-folders when picking a folder", recursiveFolder) {
                        recursiveFolder = it
                    }
                    NoteText(
                        if (files.isEmpty()) "No files chosen yet. A batch holds up to " +
                            "${AdvancedTools.MAX_BATCH_FILES} files."
                        else "${files.size} file(s) chosen."
                    )
                    if (files.isNotEmpty()) {
                        TextButton({ files = emptyList(); preview = emptyList() }) { Text("Clear selection") }
                    }
                }
            }
            items(files.take(100), key = { it.absolutePath }) { file ->
                AdvCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium)
                            NoteText("${file.parentFile?.path.orEmpty()} · ${FileOps.formatSize(file.length())}")
                        }
                        IconButton({ files = files - file; preview = emptyList() }) {
                            Icon(Icons.Rounded.Close, "Remove from batch")
                        }
                    }
                }
            }
            if (files.size > 100) {
                item { NoteText("…and ${files.size - 100} more file(s) in the batch.") }
            }
            item {
                AdvCard {
                    VxSectionLabel("2. Operation")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val options = listOf(
                            BatchKind.RENAME to "Rename",
                            BatchKind.COPY to "Copy",
                            BatchKind.MOVE to "Move",
                            BatchKind.EXTRACT to "Extract archives",
                            BatchKind.ANALYSIS to "APK analysis"
                        )
                        items(options) { (value, label) ->
                            FilterChip(kind == value, { kind = value }, { Text(label) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    when (kind) {
                        BatchKind.RENAME -> {
                            AdvField("Prefix", prefix, { prefix = it; preview = emptyList() })
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    startNumber, { startNumber = it.filter(Char::isDigit); preview = emptyList() },
                                    label = { Text("Start number") }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    digits, { digits = it.filter(Char::isDigit); preview = emptyList() },
                                    label = { Text("Digits") }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            ToggleRow("Keep original name after the number", includeOriginal) {
                                includeOriginal = it; preview = emptyList()
                            }
                            NoteText("Example: prefix + 001 + extension. Existing names are never overwritten.")
                            OutlinedButton({
                                val chosen = files
                                scope.launch {
                                    preview = withContext(Dispatchers.IO) {
                                        AdvancedTools.planRename(
                                            chosen, prefix,
                                            startNumber.toIntOrNull() ?: 1,
                                            digits.toIntOrNull() ?: 3, includeOriginal
                                        )
                                    }
                                }
                            }, enabled = files.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth()) {
                                Text("Preview new names")
                            }
                        }
                        BatchKind.COPY, BatchKind.MOVE, BatchKind.EXTRACT -> {
                            NoteText(
                                when (kind) {
                                    BatchKind.COPY -> "Copies go to the destination folder. " +
                                        "A name that already exists gets a unique name; nothing is overwritten."
                                    BatchKind.MOVE -> "Files are moved to the destination folder after " +
                                        "confirmation. A name that already exists gets a unique name."
                                    else -> "Each archive (zip, 7z, tar, tar.gz, gz) is extracted into " +
                                        "its own new folder. Original archives are untouched."
                                }
                            )
                            OutlinedButton({ pickDest = true }, Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Destination: ${dest?.path ?: downloadAdv().path}")
                            }
                        }
                        BatchKind.ANALYSIS -> {
                            NoteText(
                                "Reads label, package, version and size of each chosen APK. " +
                                    "Files that are not readable APKs are listed as failures."
                            )
                        }
                    }
                }
            }
            if (kind == BatchKind.RENAME && preview.isNotEmpty()) {
                item { VxSectionLabel("Rename preview") }
                items(preview.take(100), key = { it.file.absolutePath }) { item ->
                    AdvCard {
                        Text("${item.file.name}  →  ${item.newName}", style = MaterialTheme.typography.bodyMedium)
                        item.problem?.let {
                            Text(it, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (preview.size > 100) {
                    item { NoteText("…and ${preview.size - 100} more planned rename(s).") }
                }
            }
            item {
                AdvCard {
                    VxSectionLabel("3. Run")
                    BusyRow(busy, progress)
                    Button({
                        when (kind) {
                            BatchKind.RENAME -> {
                                val chosen = files
                                scope.launch {
                                    val plan = if (preview.isNotEmpty()) preview else
                                        withContext(Dispatchers.IO) {
                                            AdvancedTools.planRename(
                                                chosen, prefix, startNumber.toIntOrNull() ?: 1,
                                                digits.toIntOrNull() ?: 3, includeOriginal
                                            )
                                        }
                                    preview = plan
                                    pendingJob = BatchJobSpec(BatchKind.RENAME, chosen, null, plan)
                                }
                            }
                            BatchKind.COPY -> startJob(BatchJobSpec(BatchKind.COPY, files, dest))
                            BatchKind.MOVE -> pendingJob = BatchJobSpec(BatchKind.MOVE, files, dest)
                            BatchKind.EXTRACT -> pendingJob = BatchJobSpec(BatchKind.EXTRACT, files, dest)
                            BatchKind.ANALYSIS -> startJob(BatchJobSpec(BatchKind.ANALYSIS, files, null))
                        }
                    }, enabled = files.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Run batch")
                    }
                    NoteText("Jobs run one at a time through the operation queue (see Activity).")
                }
            }
            if (apkInfos.isNotEmpty()) {
                item { VxSectionLabel("APK analysis") }
                items(apkInfos, key = { it.file.absolutePath }) { info ->
                    AdvCard {
                        Text(info.label, style = MaterialTheme.typography.titleSmall)
                        NoteText(
                            listOfNotNull(
                                info.pkg, info.versionName.takeIf { it.isNotBlank() }?.let { "v$it" },
                                if (info.versionCode > 0) "code ${info.versionCode}" else null,
                                FileOps.formatSize(info.size), info.file.name
                            ).joinToString(" · ")
                        )
                        info.error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (results.isNotEmpty()) {
                item {
                    VxSectionLabel("Results")
                    if (failures.isNotEmpty() && !busy) {
                        OutlinedButton({ retryFailed() }, Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry ${failures.size} failed item(s)")
                        }
                    }
                }
                items(results.take(200), key = { it.file.absolutePath + it.message }) { result ->
                    AdvCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (result.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                null,
                                tint = if (result.ok) VxColor.Teal else MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(result.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium)
                                NoteText(result.message)
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    if (pickFiles) {
        InAppFilePicker("Choose files for the batch", multi = true, onDismiss = { pickFiles = false }) { picked ->
            pickFiles = false
            addFiles(picked)
        }
    }
    if (pickFolder) {
        FolderPickerDialog(files.firstOrNull()?.parentFile ?: downloadAdv(), storageRootAdv(),
            { pickFolder = false }) { folder ->
            pickFolder = false
            scope.launch {
                val found = withContext(Dispatchers.IO) {
                    AdvancedTools.folderFiles(folder, recursiveFolder)
                }
                if (found.isEmpty()) {
                    Toast.makeText(ctx, "No files found in that folder", Toast.LENGTH_SHORT).show()
                } else addFiles(found)
            }
        }
    }
    if (pickDest) {
        FolderPickerDialog(dest ?: downloadAdv(), storageRootAdv(), { pickDest = false }) { folder ->
            pickDest = false
            dest = folder
        }
    }
    pendingJob?.let { spec ->
        val problems = spec.plan.count { it.problem != null }
        ConfirmAdv(
            title = when (spec.kind) {
                BatchKind.RENAME -> "Rename ${spec.files.size} file(s)?"
                BatchKind.MOVE -> "Move ${spec.files.size} file(s)?"
                else -> "Extract ${spec.files.size} archive(s)?"
            },
            text = when (spec.kind) {
                BatchKind.RENAME -> "Names change as shown in the preview. " +
                    if (problems > 0) "$problems file(s) have a problem and will be skipped with a reason. " else "" +
                    "No existing file is overwritten."
                BatchKind.MOVE -> "Files move to ${spec.dest?.path ?: downloadAdv().path}. " +
                    "Existing names get a unique name instead of being overwritten."
                else -> "Each archive extracts into a new folder in " +
                    "${spec.dest?.path ?: downloadAdv().path}. Originals stay untouched."
            },
            confirmLabel = "Run",
            onDismiss = { pendingJob = null },
            onConfirm = { pendingJob = null; startJob(spec) }
        )
    }
}

// ---------------------------------------------------------------------
// Feature 21: Certificate manager
// ---------------------------------------------------------------------

@Composable
private fun CertCard(cert: CertInfo, onCopy: (String, String) -> Unit) {
    AdvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Fingerprint, null, tint = VxColor.Teal)
            Spacer(Modifier.width(8.dp))
            Text(cert.alias, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            VxStatusPill(
                if (cert.validNow) "Valid now" else "Not valid now",
                if (cert.validNow) VxTone.Success else VxTone.Danger
            )
        }
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NoteText("Subject: ${cert.subject}")
                NoteText("Issuer: ${cert.issuer}")
                NoteText("Self-signed: ${if (cert.selfSigned) "yes" else "no"}")
                NoteText("Valid: ${advDate(cert.notBefore)} → ${advDate(cert.notAfter)}")
                NoteText("Serial: ${cert.serial}")
                NoteText("Signature: ${cert.signatureAlgorithm} · Key: ${cert.keyAlgorithm}")
                NoteText("SHA-256: ${cert.sha256}")
                NoteText("SHA-1: ${cert.sha1}")
                NoteText("MD5: ${cert.md5}")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ onCopy("SHA-256 fingerprint", cert.sha256) }) { Text("Copy SHA-256") }
            TextButton({ onCopy("SHA-1 fingerprint", cert.sha1) }) { Text("Copy SHA-1") }
        }
    }
}

/**
 * Certificate manager: VaultX signing keystore, user keystores and APK
 * signer certificates. Only public certificate details are shown; passwords
 * are masked, used once in memory, never stored or logged, and private keys
 * are never displayed.
 */
@Composable
fun CertManagerScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var vaultCerts by remember { mutableStateOf<List<CertInfo>>(emptyList()) }
    var vaultMessage by remember { mutableStateOf("Loading VaultX keystore…") }
    var keystoreFiles by remember { mutableStateOf<List<KeystoreFileInfo>>(emptyList()) }
    var selectedKeystore by remember { mutableStateOf<File?>(null) }
    var password by remember { mutableStateOf("") }
    var userCerts by remember { mutableStateOf<List<CertInfo>>(emptyList()) }
    var userMessage by remember { mutableStateOf<String?>(null) }
    var apkReport by remember { mutableStateOf<ApkCertReport?>(null) }
    var apkMessage by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pickKeystore by remember { mutableStateOf(false) }
    var pickApk by remember { mutableStateOf(false) }

    fun copy(label: String, value: String) {
        clipboard.setText(AnnotatedString(value))
        Toast.makeText(ctx, "$label copied", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) {
        busy = true
        try {
            val loaded = withContext(Dispatchers.IO) {
                val certs = runCatching { AdvancedTools.inspectVaultXKeystore(ctx) }
                val files = runCatching { AdvancedTools.listKeystoreFiles(ctx) }
                    .getOrDefault(emptyList())
                certs to files
            }
            loaded.first.onSuccess {
                vaultCerts = it
                vaultMessage = "VaultX signing keystore (private app storage). " +
                    "APKs signed or cloned here carry this certificate."
            }.onFailure { vaultMessage = Workspace.friendlyError(it) }
            keystoreFiles = loaded.second
        } finally {
            busy = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        AdvHeader("Certificate manager", "Keystore and APK signer certificates (public details only)", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item {
                AdvCard {
                    VxSectionLabel("VaultX signing keystore")
                    MessageText(vaultMessage)
                    NoteText("Passwords and private keys are never shown, copied or logged.")
                }
            }
            items(vaultCerts, key = { it.alias + it.sha256 }) { cert ->
                CertCard(cert, ::copy)
            }
            item {
                AdvCard {
                    VxSectionLabel("Keystore files in app storage")
                    if (keystoreFiles.isEmpty()) {
                        NoteText("None found besides the VaultX keystore above.")
                    } else {
                        NoteText("Tap a file, then enter its password below to inspect it.")
                    }
                    OutlinedButton({ pickKeystore = true }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Pick a keystore from storage")
                    }
                }
            }
            items(keystoreFiles, key = { it.file.absolutePath }) { info ->
                AdvCard {
                    PathRow(
                        Icons.Rounded.Lock, info.file.name,
                        "${FileOps.formatSize(info.size)} · ${advDate(info.modified)} · ${info.file.parentFile?.path.orEmpty()}"
                    ) { selectedKeystore = info.file; userCerts = emptyList(); userMessage = null }
                }
            }
            item {
                AdvCard {
                    VxSectionLabel("Inspect a keystore")
                    NoteText(
                        selectedKeystore?.let { "Selected: ${it.path}" }
                            ?: "Select a keystore above or pick one from storage."
                    )
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text("Keystore password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    NoteText(
                        "The password is masked, used once in memory to open the keystore, " +
                            "then cleared. It is never saved or logged."
                    )
                    Button({
                        val file = selectedKeystore ?: return@Button
                        val chars = password.toCharArray()
                        password = ""
                        busy = true
                        userMessage = "Opening keystore…"
                        scope.launch {
                            try {
                                userCerts = withContext(Dispatchers.IO) {
                                    AdvancedTools.inspectKeystore(file, chars)
                                }
                                userMessage = "Opened ${file.name}: ${userCerts.size} certificate(s)."
                            } catch (e: Exception) {
                                userCerts = emptyList()
                                userMessage = Workspace.friendlyError(e)
                            } finally {
                                busy = false
                            }
                        }
                    }, enabled = selectedKeystore != null && !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Inspect keystore")
                    }
                    MessageText(userMessage)
                }
            }
            items(userCerts, key = { it.alias + it.sha256 }) { cert ->
                CertCard(cert, ::copy)
            }
            item {
                AdvCard {
                    VxSectionLabel("APK signing certificate")
                    NoteText("Verifies the APK signature (V1/V2/V3) and lists signer certificates.")
                    Button({ pickApk = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Android, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Pick an APK")
                    }
                    MessageText(apkMessage)
                    apkReport?.let { report ->
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(report.status, style = MaterialTheme.typography.titleSmall)
                                NoteText(
                                    listOfNotNull(
                                        report.pkg,
                                        report.versionName.takeIf { it.isNotBlank() }?.let { "v$it" },
                                        "Schemes: ${report.schemes}", report.file.name
                                    ).joinToString(" · ")
                                )
                                report.issues.forEach { NoteText(it) }
                            }
                        }
                    }
                }
            }
            items(apkReport?.certs.orEmpty(), key = { it.alias + it.sha256 }) { cert ->
                CertCard(cert, ::copy)
            }
            item {
                if (busy) BusyRow(true, "Working…")
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (pickKeystore) {
        InAppFilePicker(
            "Choose a keystore", multi = false, onDismiss = { pickKeystore = false },
            extensions = setOf("p12", "pfx", "jks", "keystore", "bks")
        ) { picked ->
            pickKeystore = false
            selectedKeystore = picked.firstOrNull()
            userCerts = emptyList()
            userMessage = null
        }
    }
    if (pickApk) {
        InAppFilePicker(
            "Choose an APK", multi = false, onDismiss = { pickApk = false },
            extensions = setOf("apk")
        ) { picked ->
            pickApk = false
            val apk = picked.firstOrNull() ?: return@InAppFilePicker
            busy = true
            apkMessage = "Verifying ${apk.name}…"
            scope.launch {
                try {
                    apkReport = withContext(Dispatchers.IO) { AdvancedTools.inspectApkCert(ctx, apk) }
                    apkMessage = null
                } catch (e: Exception) {
                    apkReport = null
                    apkMessage = Workspace.friendlyError(e)
                } finally {
                    busy = false
                }
            }
        }
    }
}

// ---------------------------------------------------------------------
// Feature 22: SQLite explorer (read-only)
// ---------------------------------------------------------------------

@Composable
private fun SqlResultGrid(result: SqlResult) {
    AdvCard {
        Text(result.title, style = MaterialTheme.typography.titleSmall)
        NoteText(
            "${result.rows.size} row(s)" +
                if (result.truncated) " — more rows exist; raise the limit or page forward." else ""
        )
        if (result.columns.isEmpty()) {
            NoteText("No columns.")
        } else {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row {
                    result.columns.forEach { column ->
                        Text(
                            column, Modifier.width(150.dp).padding(4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                HorizontalDivider()
                result.rows.take(200).forEach { row ->
                    Row {
                        result.columns.indices.forEach { i ->
                            Text(
                                row.getOrNull(i) ?: "NULL",
                                Modifier.width(150.dp).padding(4.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace, maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (result.rows.size > 200) {
                    NoteText("Showing first 200 rows here; CSV export includes all ${result.rows.size}.")
                }
            }
        }
    }
}

/**
 * Read-only SQLite explorer. The database is copied to the app cache and
 * opened with OPEN_READONLY, so the original file is never modified.
 * Editing is intentionally not offered.
 */
@Composable
fun SqliteScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<File?>(null) }
    var copy by remember { mutableStateOf<File?>(null) }
    var tables by remember { mutableStateOf<List<SqlTable>>(emptyList()) }
    var selectedTable by remember { mutableStateOf<String?>(null) }
    var limit by remember { mutableStateOf(100) }
    var offset by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<SqlResult?>(null) }
    var query by remember { mutableStateOf("SELECT * FROM sqlite_master LIMIT 20") }
    var searchTerm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pickDb by remember { mutableStateOf(false) }

    DisposableEffect(copy) {
        val current = copy
        onDispose { if (current != null) AdvancedTools.deleteSqliteCopy(current) }
    }

    fun runIo(label: String, block: suspend () -> Unit) {
        busy = true
        message = label
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                message = Workspace.friendlyError(e)
            } finally {
                busy = false
            }
        }
    }

    fun browse(table: String, newOffset: Int) {
        val dbCopy = copy ?: return
        selectedTable = table
        offset = newOffset
        val pageLimit = limit
        runIo("Reading $table…") {
            val loaded = AdvancedTools.sqliteBrowse(dbCopy, table, pageLimit, newOffset)
            withContext(Dispatchers.Main) {
                result = loaded
                message = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AdvHeader("SQLite explorer", "Read-only tables, rows, SELECT queries and CSV export", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item {
                AdvCard {
                    VxSectionLabel("Database")
                    NoteText(
                        "Read-only: the file is copied to the app cache and opened read-only, " +
                            "so the original is never changed. Editing rows is not supported here."
                    )
                    Button({ pickDb = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Storage, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Pick a .db / .sqlite file")
                    }
                    source?.let {
                        NoteText("Open: ${it.path} (${FileOps.formatSize(it.length())})")
                    }
                    BusyRow(busy, message.orEmpty())
                }
            }
            if (tables.isNotEmpty()) {
                item { VxSectionLabel("Tables and views (${tables.size})") }
                items(tables, key = { it.name }) { table ->
                    AdvCard {
                        PathRow(
                            Icons.Rounded.ViewList, table.name,
                            "${table.type} · ${if (table.rowCount >= 0) "${table.rowCount} row(s)" else "row count unknown"} · " +
                                table.columns.joinToString(", ") {
                                    it.name + if (it.primaryKey) " (PK)" else ""
                                }.take(220)
                        ) { browse(table.name, 0) }
                    }
                }
                item {
                    AdvCard {
                        VxSectionLabel("Browse")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(50, 100, 500, 1000).forEach { value ->
                                FilterChip(limit == value, { limit = value }, { Text("$value rows") })
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                { selectedTable?.let { browse(it, (offset - limit).coerceAtLeast(0)) } },
                                enabled = selectedTable != null && offset > 0 && !busy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Previous page") }
                            OutlinedButton(
                                { selectedTable?.let { browse(it, offset + limit) } },
                                enabled = selectedTable != null && result?.truncated == true && !busy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Next page") }
                        }
                        NoteText(
                            selectedTable?.let { "Browsing $it from row ${offset + 1}." }
                                ?: "Tap a table above to browse its rows."
                        )
                    }
                }
                item {
                    AdvCard {
                        VxSectionLabel("Read-only SELECT query")
                        AdvField("SQL (SELECT only)", query, { query = it }, singleLine = false)
                        NoteText(
                            "One SELECT (or WITH … SELECT) statement. INSERT, UPDATE, DELETE, " +
                                "DROP and other writes are rejected, and the database copy is " +
                                "opened read-only as a second guard."
                        )
                        Button({
                            val dbCopy = copy ?: return@Button
                            val sql = query
                            runIo("Running query…") {
                                val loaded = AdvancedTools.sqliteQuery(dbCopy, sql, limit)
                                withContext(Dispatchers.Main) {
                                    result = loaded
                                    message = null
                                }
                            }
                        }, enabled = copy != null && !busy, modifier = Modifier.fillMaxWidth()) {
                            Text("Run SELECT")
                        }
                    }
                }
                item {
                    AdvCard {
                        VxSectionLabel("Search records")
                        AdvField("Search all tables", searchTerm, { searchTerm = it })
                        OutlinedButton({
                            val dbCopy = copy ?: return@OutlinedButton
                            val term = searchTerm
                            runIo("Searching records…") {
                                val loaded = AdvancedTools.sqliteSearch(dbCopy, term)
                                withContext(Dispatchers.Main) {
                                    result = loaded
                                    message = null
                                }
                            }
                        }, enabled = copy != null && searchTerm.isNotBlank() && !busy,
                            modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Search records")
                        }
                    }
                }
            }
            result?.let { current ->
                item {
                    SqlResultGrid(current)
                    Spacer(Modifier.height(8.dp))
                    Button({
                        runIo("Exporting CSV…") {
                            val file = AdvancedTools.exportCsv(
                                current,
                                (source?.nameWithoutExtension ?: "sqlite") + "-" + current.title
                            )
                            withContext(Dispatchers.Main) {
                                message = "CSV saved: ${file.path}"
                                Toast.makeText(ctx, "CSV saved to Download/VaultX_Exports", Toast.LENGTH_LONG).show()
                            }
                        }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Export this result to CSV")
                    }
                    NoteText("CSV goes to Download/VaultX_Exports and includes every row shown above.")
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    if (pickDb) {
        InAppFilePicker(
            "Choose a database", multi = false, onDismiss = { pickDb = false },
            extensions = setOf("db", "sqlite", "sqlite3", "db3")
        ) { picked ->
            pickDb = false
            val file = picked.firstOrNull() ?: return@InAppFilePicker
            source = file
            result = null
            selectedTable = null
            offset = 0
            runIo("Copying database to cache (original stays untouched)…") {
                val prepared = AdvancedTools.prepareSqliteCopy(ctx, file)
                val loadedTables = AdvancedTools.sqliteTables(prepared)
                withContext(Dispatchers.Main) {
                    copy = prepared
                    tables = loadedTables
                    message = if (loadedTables.isEmpty())
                        "Database opened, but it has no user tables or views."
                    else "Database opened read-only: ${loadedTables.size} table(s)/view(s)."
                }
            }
        }
    }
}

// ---------------------------------------------------------------------
// Feature 24: Git (read-only)
// ---------------------------------------------------------------------

@Composable
private fun GitPathSection(title: String, paths: List<String>) {
    if (paths.isEmpty()) return
    AdvCard {
        VxSectionLabel("$title (${paths.size})")
        paths.take(100).forEach { path ->
            Text(path, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        if (paths.size > 100) NoteText("…and ${paths.size - 100} more.")
    }
}

/**
 * Read-only Git viewer. Uses the device git binary when it really runs
 * (status, log, diff --stat); otherwise parses the .git folder directly.
 * There is deliberately no commit, push or pull button.
 */
@Composable
fun GitScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var folder by remember { mutableStateOf(downloadAdv()) }
    var report by remember { mutableStateOf<GitReport?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>("Choose a folder inside a Git repository, then inspect it.") }
    var pickFolder by remember { mutableStateOf(false) }

    fun inspect(target: File) {
        busy = true
        message = "Inspecting ${target.path}…"
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { AdvancedTools.gitReport(target) }
                report = loaded
                message = if (loaded == null)
                    "No Git repository found in ${target.path} or its parent folders. " +
                        "Pick the project folder that contains the .git folder."
                else null
            } catch (e: Exception) {
                report = null
                message = Workspace.friendlyError(e)
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AdvHeader("Git", "Read-only branch, history and working-tree status", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item {
                AdvCard {
                    VxSectionLabel("Repository folder")
                    NoteText("Folder: ${folder.path}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ pickFolder = true }, Modifier.weight(1f)) {
                            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Pick folder")
                        }
                        Button({ inspect(folder) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.AccountTree, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Inspect")
                        }
                    }
                    BusyRow(busy, message.orEmpty())
                    NoteText("Read-only: Vault X never commits, pushes, pulls or changes the repository.")
                }
            }
            report?.let { git ->
                item {
                    AdvCard {
                        VxSectionLabel("Repository")
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    if (git.detached) "Detached HEAD"
                                    else "Branch: ${git.branch ?: "unknown"}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                NoteText("Root: ${git.root.path}")
                                NoteText("HEAD: ${git.headSha ?: "no commits yet"}")
                                NoteText(
                                    "Git binary: " + (git.gitBinary
                                        ?: "not found on this device (parsed .git data is shown)")
                                )
                                git.remotes.forEach { (name, url) ->
                                    NoteText("Remote $name: $url")
                                }
                                git.notes.forEach { NoteText(it) }
                            }
                        }
                    }
                }
                if (git.statusText != null || git.diffStat != null) {
                    item {
                        AdvCard {
                            VxSectionLabel("Status and diff (git binary)")
                            SelectionContainer {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    git.statusText?.let {
                                        Text(it, fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    git.diffStat?.let {
                                        HorizontalDivider()
                                        Text(it, fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                item { GitPathSection("Modified files", git.modified) }
                item { GitPathSection("Deleted files", git.deleted) }
                item { GitPathSection("Untracked files", git.untracked) }
                if (git.modified.isEmpty() && git.deleted.isEmpty() && git.untracked.isEmpty()) {
                    item {
                        AdvCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = VxColor.Teal)
                                Spacer(Modifier.width(8.dp))
                                Text("Working tree looks clean.", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                item { VxSectionLabel("Commit history (${git.commits.size})") }
                if (git.commits.isEmpty()) {
                    item { AdvCard { NoteText("No commit history could be read.") } }
                }
                items(git.commits, key = { it.sha }) { commit ->
                    AdvCard {
                        Text(commit.message.ifBlank { "(no message)" },
                            style = MaterialTheme.typography.bodyMedium)
                        NoteText("${commit.sha.take(10)} · ${commit.author} · ${advDate(commit.timeMs)}")
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    if (pickFolder) {
        FolderPickerDialog(folder, storageRootAdv(), { pickFolder = false }) { picked ->
            pickFolder = false
            folder = picked
            inspect(picked)
        }
    }
}

// ---------------------------------------------------------------------
// Feature 25: Advanced search and duplicate finder
// ---------------------------------------------------------------------

private enum class DateFilter(val label: String) {
    ANY("Any date"), LAST_7("Last 7 days"), LAST_30("Last 30 days"), OLDER_30("Older than 30 days")
}

private fun hitKey(hit: SearchHit): String = hit.file.absolutePath + "|" + (hit.zipEntry ?: "")

/**
 * Advanced search by name, text content, extension, size and date, inside
 * zip archives too, plus a SHA-256 duplicate finder. Bulk copy and delete
 * act on the ticked results; delete always writes a zip backup first.
 */
@Composable
fun AdvancedSearchScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var root by remember { mutableStateOf(downloadAdv()) }
    var query by remember { mutableStateOf("") }
    var searchContent by remember { mutableStateOf(true) }
    var includeZip by remember { mutableStateOf(true) }
    var extensionsText by remember { mutableStateOf("") }
    var minMb by remember { mutableStateOf("") }
    var maxMb by remember { mutableStateOf("") }
    var dateFilter by remember { mutableStateOf(DateFilter.ANY) }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var pickRoot by remember { mutableStateOf(false) }
    var pickCopyDest by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val selectedHits = hits.filter { hitKey(it) in selected }
    val selectedFiles = selectedHits.filter { it.zipEntry == null }.map { it.file }
        .distinctBy { it.absolutePath }
    val selectedZipHits = selectedHits.filter { it.zipEntry != null }

    fun criteria(): SearchCriteria {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        return SearchCriteria(
            query = query,
            searchContent = searchContent,
            includeZip = includeZip,
            extensions = extensionsText.split(',', ' ')
                .map { it.trim().trimStart('.').lowercase() }.filter { it.isNotEmpty() }.toSet(),
            minBytes = minMb.toDoubleOrNull()?.let { (it * 1024 * 1024).toLong() },
            maxBytes = maxMb.toDoubleOrNull()?.let { (it * 1024 * 1024).toLong() },
            modifiedAfter = when (dateFilter) {
                DateFilter.LAST_7 -> now - 7 * day
                DateFilter.LAST_30 -> now - 30 * day
                else -> null
            },
            modifiedBefore = if (dateFilter == DateFilter.OLDER_30) now - 30 * day else null
        )
    }

    fun runSearch() {
        if (busy) return
        busy = true
        message = null
        progress = "Searching ${root.path}…"
        val searchRoot = root
        val searchCriteria = criteria()
        searchJob = scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    AdvancedTools.searchFiles(searchRoot, searchCriteria,
                        onProgress = { msg -> scope.launch(Dispatchers.Main) { progress = msg } },
                        isCancelled = { !isActive })
                }
                hits = outcome.hits
                selected = emptySet()
                progress = "${outcome.hits.size} result(s)"
                message = outcome.note
            } catch (e: Exception) {
                progress = ""
                message = if (e is kotlinx.coroutines.CancellationException) "Search cancelled."
                else Workspace.friendlyError(e)
            } finally {
                busy = false
                searchJob = null
            }
        }
    }

    fun runDuplicates() {
        if (busy) return
        busy = true
        message = null
        progress = "Scanning for duplicates in ${root.path}…"
        val searchRoot = root
        searchJob = scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    AdvancedTools.findDuplicates(searchRoot,
                        onProgress = { msg -> scope.launch(Dispatchers.Main) { progress = msg } },
                        isCancelled = { !isActive })
                }
                hits = outcome.groups.flatMap { group ->
                    group.files.mapIndexed { index, file ->
                        SearchHit(
                            file,
                            if (index == 0) "Duplicate (keep one)" else "Duplicate copy",
                            "${FileOps.formatSize(group.sizeEach)} each · ${group.files.size} copies · " +
                                "SHA-256 ${group.sha256.take(16)}… · ${AdvancedTools.metadataLine(file)}"
                        )
                    }
                }
                selected = emptySet()
                val wasted = outcome.groups.sumOf { it.sizeEach * (it.files.size - 1) }
                progress = "${outcome.groups.size} duplicate group(s)"
                message = "Scanned ${outcome.scanned} file(s), hashed ${outcome.hashed} same-size " +
                    "candidate(s) with SHA-256. Extra copies waste about " +
                    "${FileOps.formatSize(wasted)}. Nothing was deleted; use " +
                    "\"Select extra copies\" then review before deleting." +
                    if (outcome.truncated) " Stopped at a safety cap — search a smaller folder." else ""
            } catch (e: Exception) {
                progress = ""
                message = if (e is kotlinx.coroutines.CancellationException) "Duplicate scan cancelled."
                else Workspace.friendlyError(e)
            } finally {
                busy = false
                searchJob = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AdvHeader("Advanced search", "Name, content, filters, zip contents and duplicates", nav)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = VxSpace.screen, vertical = VxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
        ) {
            item {
                AdvCard {
                    VxSectionLabel("Search")
                    OutlinedButton({ pickRoot = true }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Folder: ${root.path}")
                    }
                    AdvField("Name or content contains", query, { query = it },
                        placeholder = "Leave empty to list files matching the filters")
                    ToggleRow("Search inside text files (size-capped)", searchContent) { searchContent = it }
                    ToggleRow("Search inside zip / APK archives", includeZip) { includeZip = it }
                    AdvField("Extensions (comma separated)", extensionsText, { extensionsText = it },
                        placeholder = "pdf, apk, txt")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            minMb, { minMb = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Min size MB") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            maxMb, { maxMb = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Max size MB") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(DateFilter.values().toList()) { value ->
                            FilterChip(dateFilter == value, { dateFilter = value }, { Text(value.label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ runSearch() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Search")
                        }
                        OutlinedButton({ runDuplicates() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Find duplicates")
                        }
                    }
                    if (busy) {
                        OutlinedButton({ searchJob?.cancel() }, Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Stop, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Cancel")
                        }
                    }
                    BusyRow(busy, progress)
                    MessageText(message)
                    NoteText(
                        "Caps for a 4 GB phone: ${AdvancedTools.MAX_SEARCH_VISITED} items visited, " +
                            "${AdvancedTools.MAX_SEARCH_RESULTS} results, content read up to " +
                            "${FileOps.formatSize(AdvancedTools.MAX_CONTENT_BYTES)} per text file."
                    )
                }
            }
            if (hits.isNotEmpty()) {
                item {
                    AdvCard {
                        VxSectionLabel("Results (${hits.size})")
                        NoteText("${selectedHits.size} selected · ${selectedFiles.size} file(s) · " +
                            "${selectedZipHits.size} zip entr(ies)")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton({ selected = hits.map { hitKey(it) }.toSet() }) {
                                Text("Select all")
                            }
                            TextButton({
                                selected = hits.filter { it.kind == "Duplicate copy" }
                                    .map { hitKey(it) }.toSet()
                            }) { Text("Select extra copies") }
                            TextButton({ selected = emptySet() }) { Text("Clear") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ pickCopyDest = true },
                                enabled = selectedFiles.isNotEmpty() && !busy,
                                modifier = Modifier.weight(1f)) {
                                Text("Copy selected")
                            }
                            OutlinedButton({ confirmDelete = true },
                                enabled = selectedFiles.isNotEmpty() && !busy,
                                modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp)); Text("Delete selected")
                            }
                        }
                        if (selectedZipHits.isNotEmpty()) {
                            OutlinedButton({
                                val zipHits = selectedZipHits
                                busy = true
                                progress = "Extracting selected zip entries…"
                                scope.launch {
                                    try {
                                        val summary = withContext(Dispatchers.IO) {
                                            val destRoot = File(downloadAdv(), "VaultX_Extracted")
                                                .apply { mkdirs() }
                                            var extracted = 0
                                            zipHits.groupBy { it.file.absolutePath }.forEach { (_, group) ->
                                                val archive = group.first().file
                                                val dest = FileOps.unique(
                                                    destRoot, archive.nameWithoutExtension + "-entries"
                                                ).apply { mkdirs() }
                                                extracted += ZipTools.extractSelected(
                                                    archive, group.mapNotNull { it.zipEntry }, dest
                                                )
                                            }
                                            "Extracted $extracted file(s) to Download/VaultX_Extracted"
                                        }
                                        progress = summary
                                        Toast.makeText(ctx, summary, Toast.LENGTH_LONG).show()
                                    } catch (e: Exception) {
                                        progress = Workspace.friendlyError(e)
                                    } finally {
                                        busy = false
                                    }
                                }
                            }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Unarchive, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Extract ${selectedZipHits.size} selected zip entr(ies)")
                            }
                            NoteText("Zip entries cannot be copied or deleted directly; extract them first.")
                        }
                    }
                }
                items(hits.take(300).withIndex().toList(),
                    key = { hitKey(it.value) + "#" + it.index }) { (_, hit) ->
                    AdvCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = hitKey(hit) in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + hitKey(hit)
                                    else selected - hitKey(hit)
                                }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    hit.zipEntry ?: hit.file.name,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                NoteText("${hit.kind} · ${hit.file.path}")
                                NoteText(hit.detail)
                                if (hit.zipEntry == null) NoteText(AdvancedTools.metadataLine(hit.file))
                            }
                        }
                    }
                }
                if (hits.size > 300) {
                    item { NoteText("Showing first 300 of ${hits.size} results.") }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    if (pickRoot) {
        FolderPickerDialog(root, storageRootAdv(), { pickRoot = false }) { picked ->
            pickRoot = false
            root = picked
        }
    }
    if (pickCopyDest) {
        FolderPickerDialog(downloadAdv(), storageRootAdv(), { pickCopyDest = false }) { dest ->
            pickCopyDest = false
            val toCopy = selectedFiles
            busy = true
            progress = "Copying ${toCopy.size} file(s)…"
            scope.launch {
                try {
                    val results = withContext(Dispatchers.IO) {
                        AdvancedTools.copyOrMove(toCopy, dest, move = false,
                            onProgress = { msg -> scope.launch(Dispatchers.Main) { progress = msg } })
                    }
                    val ok = results.count { it.ok }
                    progress = "Copied $ok of ${results.size} file(s) to ${dest.path}" +
                        if (ok < results.size) ". Failures: " +
                            results.filter { !it.ok }.joinToString { "${it.file.name} (${it.message})" }
                        else ""
                } catch (e: Exception) {
                    progress = Workspace.friendlyError(e)
                } finally {
                    busy = false
                }
            }
        }
    }
    if (confirmDelete) {
        ConfirmAdv(
            title = "Delete ${selectedFiles.size} file(s)?",
            text = "A zip backup is written to Download/VaultX_Backups first; if the backup " +
                "fails, nothing is deleted. After that the selected files are deleted. " +
                "For duplicates, make sure at least one copy stays unselected.",
            confirmLabel = "Back up and delete",
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                val toDelete = selectedFiles
                busy = true
                progress = "Backing up before deleting…"
                scope.launch {
                    try {
                        val (backup, results) = withContext(Dispatchers.IO) {
                            AdvancedTools.deleteWithBackup(toDelete,
                                onProgress = { msg -> scope.launch(Dispatchers.Main) { progress = msg } })
                        }
                        val deletedPaths = results.filter { it.ok }
                            .map { it.file.absolutePath }.toSet()
                        hits = hits.filter { it.file.absolutePath !in deletedPaths }
                        selected = emptySet()
                        val ok = results.count { it.ok }
                        progress = "Deleted $ok of ${results.size} file(s). Backup: ${backup.path}"
                    } catch (e: Exception) {
                        progress = Workspace.friendlyError(e)
                    } finally {
                        busy = false
                    }
                }
            }
        )
    }
}
