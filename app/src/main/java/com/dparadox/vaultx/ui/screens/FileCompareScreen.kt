@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import android.os.Environment
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.data.files.FileOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

private const val COMPARE_TEXT_CAP = 2 * 1024 * 1024
private const val COMPARE_LCS_LINES = 2000
private const val COMPARE_DIFF_CAP = 2000
private const val FOLDER_ENTRY_CAP = 20_000
private const val FOLDER_HASH_CAP = 64L * 1024 * 1024

private data class CompareResult(
    val sizeA: Long,
    val sizeB: Long,
    val shaA: String,
    val shaB: String,
    /** -1 when the common part is identical. */
    val firstDiff: Long,
    val differingBytes: Long,
    val comparedBytes: Long,
    /** Diff lines ("- …" / "+ …" / "  …"), or null for binary/oversized files. */
    val lineDiff: List<String>?,
    val note: String?
) {
    val identical: Boolean get() = sizeA == sizeB && shaA == shaB
}

/**
 * Compare two files (MT Manager style): size, SHA-256, first differing offset,
 * differing-byte count for binary files, and a line diff for text files.
 * Read-only — neither file is touched.
 */
@Composable
fun FileCompareScreen(nav: NavController) {
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var fileA by remember { mutableStateOf<File?>(null) }
    var fileB by remember { mutableStateOf<File?>(null) }
    var picking by remember { mutableStateOf<Int?>(null) } // 0 = A, 1 = B
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CompareResult?>(null) }
    var folderMode by remember { mutableStateOf(false) }
    var folderResult by remember { mutableStateOf<FolderCompareResult?>(null) }
    var pickingFolder by remember { mutableStateOf<Int?>(null) }

    fun compare() {
        val a = fileA; val b = fileB
        if (a == null || b == null) return
        scope.launch {
            busy = true
            val r = withContext(Dispatchers.IO) {
                runCatching { if (folderMode) compareFolders(a, b) else compareFiles(a, b) }
            }
            busy = false
            r.onSuccess {
                if (it is FolderCompareResult) { folderResult = it; result = null }
                else { result = it as CompareResult; folderResult = null }
            }.onFailure { snack.showSnackbar("Compare failed: ${it.message}") }
        }
    }

    fun exportReport() {
        val text = when {
            folderResult != null -> folderReportText(fileA, fileB, folderResult!!)
            result != null -> fileReportText(fileA, fileB, result!!)
            else -> return
        }
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    val stamp = java.text.SimpleDateFormat(
                        "yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
                    var out = File(dir, "vaultx-compare-$stamp.txt")
                    var n = 1
                    while (out.exists()) {
                        out = File(dir, "vaultx-compare-$stamp-$n.txt"); n++
                    }
                    out.writeText(text)
                    out
                }
            }
            r.onSuccess { snack.showSnackbar("Report saved to ${it.path}") }
                .onFailure { snack.showSnackbar("Export failed: ${it.message}") }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack, Modifier.navigationBarsPadding().padding(12.dp)) },
        topBar = {
            TopAppBar(
                title = { Text(if (folderMode) "Compare folders" else "Compare files") },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!folderMode, {
                    folderMode = false; fileA = null; fileB = null
                    result = null; folderResult = null
                }, { Text("Files") })
                FilterChip(folderMode, {
                    folderMode = true; fileA = null; fileB = null
                    result = null; folderResult = null
                }, { Text("Folders (recursive)") })
            }
            Spacer(Modifier.height(8.dp))
            CompareSlot(if (folderMode) "Folder A" else "File A", fileA, folderMode) {
                if (folderMode) pickingFolder = 0 else picking = 0
            }
            Spacer(Modifier.height(8.dp))
            CompareSlot(if (folderMode) "Folder B" else "File B", fileB, folderMode) {
                if (folderMode) pickingFolder = 1 else picking = 1
            }
            Spacer(Modifier.height(12.dp))
            Button(
                { compare() },
                enabled = fileA != null && fileB != null && !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Comparing…" else "Compare") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            if (result != null || folderResult != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ exportReport() }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export report to Download (.txt)")
                }
            }
            folderResult?.let { r ->
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            if (r.added.isEmpty() && r.removed.isEmpty() && r.modified.isEmpty())
                                "Folders match" else "Folders differ",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (r.added.isEmpty() && r.removed.isEmpty() &&
                                r.modified.isEmpty()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${r.common} common file(s) • ${r.added.size} only in B (added) • " +
                                "${r.removed.size} only in A (removed) • " +
                                "${r.modified.size} modified • ${r.unhashed} same-size not hashed " +
                                "(over ${FOLDER_HASH_CAP / (1024 * 1024)} MB)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        r.note?.let {
                            Text(it, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                val rows = remember(r) {
                    r.added.map { "+ $it" } + r.removed.map { "- $it" } +
                        r.modified.map { "~ $it" }
                }
                if (rows.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Differences (+ only B / − only A / ~ modified)" +
                            if (rows.size > COMPARE_DIFF_CAP)
                                " — showing first $COMPARE_DIFF_CAP of ${rows.size}" else "",
                        style = MaterialTheme.typography.titleSmall
                    )
                    LazyColumn(Modifier.fillMaxSize().padding(vertical = 4.dp)) {
                        items(rows.take(COMPARE_DIFF_CAP)) { line ->
                            Text(
                                line,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    line.startsWith("- ") -> MaterialTheme.colorScheme.error
                                    line.startsWith("+ ") -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.tertiary
                                }
                            )
                        }
                    }
                }
            }

            result?.let { r ->
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            if (r.identical) "Files are identical" else "Files differ",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (r.identical) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(6.dp))
                        SelectionContainer {
                            Column {
                                Text("Size A: ${r.sizeA} bytes (${FileOps.formatSize(r.sizeA)})", style = MaterialTheme.typography.bodySmall)
                                Text("Size B: ${r.sizeB} bytes (${FileOps.formatSize(r.sizeB)})", style = MaterialTheme.typography.bodySmall)
                                Text("SHA-256 A: ${r.shaA}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                Text("SHA-256 B: ${r.shaB}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                if (!r.identical) {
                                    Text(
                                        if (r.firstDiff >= 0)
                                            "First difference at offset ${r.firstDiff} (0x${r.firstDiff.toString(16).uppercase()})"
                                        else "Common part is identical; one file is longer",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "${r.differingBytes} differing byte(s) in the first ${r.comparedBytes} compared bytes",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (r.comparedBytes > 0) Text(
                                        "Binary similarity of compared part: " +
                                            String.format(java.util.Locale.US, "%.2f%%",
                                                100.0 * (r.comparedBytes - r.differingBytes) /
                                                    r.comparedBytes),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                r.note?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                            }
                        }
                    }
                }
                r.lineDiff?.let { diff ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Line diff (− A / + B)" +
                            if (diff.size > COMPARE_DIFF_CAP) " — showing first $COMPARE_DIFF_CAP of ${diff.size} lines" else "",
                        style = MaterialTheme.typography.titleSmall
                    )
                    LazyColumn(Modifier.fillMaxSize().padding(vertical = 4.dp)) {
                        items(diff.take(COMPARE_DIFF_CAP)) { line ->
                            Text(
                                line,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    line.startsWith("- ") -> MaterialTheme.colorScheme.error
                                    line.startsWith("+ ") -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    pickingFolder?.let { slot ->
        val root = Environment.getExternalStorageDirectory()
        FolderPickerDialog(fileA?.parentFile ?: root, root, { pickingFolder = null }) { dir ->
            if (slot == 0) fileA = dir else fileB = dir
            folderResult = null
            pickingFolder = null
        }
    }
    picking?.let { slot ->
        InAppFilePicker(
            title = if (slot == 0) "Pick file A" else "Pick file B",
            multi = false,
            onDismiss = { picking = null }
        ) { picked ->
            picked.firstOrNull()?.let {
                if (slot == 0) fileA = it else fileB = it
                result = null
            }
            picking = null
        }
    }
}

@Composable
private fun CompareSlot(label: String, file: File?, isFolder: Boolean = false, onPick: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (isFolder) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile, null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(
                    file?.name ?: if (isFolder) "No folder picked" else "No file picked",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                file?.let {
                    Text(it.path, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Button(onPick) { Text("Pick") }
        }
    }
}

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun compareFiles(a: File, b: File): CompareResult {
    require(a.isFile) { "File A is not a regular file" }
    require(b.isFile) { "File B is not a regular file" }
    val sizeA = a.length()
    val sizeB = b.length()

    var firstDiff = -1L
    var differing = 0L
    var compared = 0L
    a.inputStream().buffered().use { inputA ->
        b.inputStream().buffered().use { inputB ->
            val bufA = ByteArray(64 * 1024)
            val bufB = ByteArray(64 * 1024)
            var offset = 0L
            while (true) {
                val nA = readFully(inputA, bufA)
                val nB = readFully(inputB, bufB)
                val n = minOf(nA, nB)
                for (i in 0 until n) {
                    if (bufA[i] != bufB[i]) {
                        if (firstDiff < 0) firstDiff = offset + i
                        differing++
                    }
                }
                compared += n
                offset += n
                if (nA < bufA.size || nB < bufB.size) break
            }
        }
    }

    var note: String? = null
    val lineDiff: List<String>? = when {
        sizeA > COMPARE_TEXT_CAP || sizeB > COMPARE_TEXT_CAP -> {
            note = "Line diff skipped: a file is over ${COMPARE_TEXT_CAP / (1024 * 1024)} MB."
            null
        }
        else -> {
            val bytesA = a.readBytes()
            val bytesB = b.readBytes()
            if (bytesA.any { it == 0.toByte() } || bytesB.any { it == 0.toByte() }) {
                note = "Binary files — byte comparison above, no line diff."
                null
            } else {
                diffLines(
                    String(bytesA, Charsets.UTF_8).lines(),
                    String(bytesB, Charsets.UTF_8).lines()
                )
            }
        }
    }

    return CompareResult(
        sizeA, sizeB, sha256(a), sha256(b),
        firstDiff, differing, compared, lineDiff, note
    )
}

private fun readFully(input: java.io.InputStream, buf: ByteArray): Int {
    var total = 0
    while (total < buf.size) {
        val n = input.read(buf, total, buf.size - total)
        if (n < 0) break
        total += n
    }
    return total
}

/** LCS line diff; falls back to common prefix/suffix for very large inputs. */
private fun diffLines(a: List<String>, b: List<String>): List<String> {
    if (a.size > COMPARE_LCS_LINES || b.size > COMPARE_LCS_LINES) {
        var prefix = 0
        while (prefix < minOf(a.size, b.size) && a[prefix] == b[prefix]) prefix++
        var suffix = 0
        while (suffix < minOf(a.size, b.size) - prefix &&
            a[a.size - 1 - suffix] == b[b.size - 1 - suffix]
        ) suffix++
        val out = ArrayList<String>()
        for (i in 0 until prefix) out += "  ${a[i]}"
        for (i in prefix until a.size - suffix) out += "- ${a[i]}"
        for (i in prefix until b.size - suffix) out += "+ ${b[i]}"
        for (i in a.size - suffix until a.size) out += "  ${a[i]}"
        return out
    }
    val dp = Array(a.size + 1) { IntArray(b.size + 1) }
    for (i in a.size - 1 downTo 0) {
        for (j in b.size - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
            else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
    }
    val out = ArrayList<String>()
    var i = 0
    var j = 0
    while (i < a.size && j < b.size) {
        when {
            a[i] == b[j] -> { out += "  ${a[i]}"; i++; j++ }
            dp[i + 1][j] >= dp[i][j + 1] -> { out += "- ${a[i]}"; i++ }
            else -> { out += "+ ${b[j]}"; j++ }
        }
    }
    while (i < a.size) { out += "- ${a[i]}"; i++ }
    while (j < b.size) { out += "+ ${b[j]}"; j++ }
    return out
}


private data class FolderCompareResult(
    /** Relative paths only in B. */
    val added: List<String>,
    /** Relative paths only in A. */
    val removed: List<String>,
    /** Relative paths in both whose size or SHA-256 differs. */
    val modified: List<String>,
    val common: Int,
    /** Same-size files too large to hash; counted as common, listed in note. */
    val unhashed: Int,
    val note: String?
)

/**
 * Recursive folder comparison by relative path. A file counts as modified
 * when its size differs, or (same size, up to the hash cap) its SHA-256
 * differs. Entry and hash caps keep this safe on a 4 GB phone; anything the
 * caps skip is said in the note, never silently treated as identical.
 */
private fun compareFolders(a: File, b: File): FolderCompareResult {
    require(a.isDirectory) { "Folder A is not a folder" }
    require(b.isDirectory) { "Folder B is not a folder" }
    fun scan(root: File): Map<String, File> {
        val map = LinkedHashMap<String, File>()
        root.walkTopDown().forEach { f ->
            if (f.isFile && map.size < FOLDER_ENTRY_CAP) {
                map[f.relativeTo(root).path] = f
            }
        }
        return map
    }
    val mapA = scan(a)
    val mapB = scan(b)
    val added = (mapB.keys - mapA.keys).sorted()
    val removed = (mapA.keys - mapB.keys).sorted()
    val modified = ArrayList<String>()
    var common = 0
    var unhashed = 0
    for (rel in mapA.keys.intersect(mapB.keys).sorted()) {
        val fa = mapA.getValue(rel)
        val fb = mapB.getValue(rel)
        when {
            fa.length() != fb.length() -> modified += rel
            fa.length() > FOLDER_HASH_CAP -> { unhashed++; common++ }
            sha256(fa) != sha256(fb) -> modified += rel
            else -> common++
        }
    }
    val notes = ArrayList<String>()
    if (mapA.size >= FOLDER_ENTRY_CAP || mapB.size >= FOLDER_ENTRY_CAP) {
        notes += "Entry cap ($FOLDER_ENTRY_CAP files per folder) reached; " +
            "files past the cap were not compared."
    }
    if (unhashed > 0) {
        notes += "$unhashed same-size file(s) over ${FOLDER_HASH_CAP / (1024 * 1024)} MB " +
            "were not hashed, so content differences there would not be seen."
    }
    return FolderCompareResult(
        added, removed, modified, common, unhashed,
        notes.joinToString(" ").ifEmpty { null }
    )
}

private fun fileReportText(a: File?, b: File?, r: CompareResult): String = buildString {
    appendLine("Vault X file comparison")
    appendLine("A: ${a?.path}")
    appendLine("B: ${b?.path}")
    appendLine(if (r.identical) "Result: identical" else "Result: differ")
    appendLine("Size A: ${r.sizeA} bytes")
    appendLine("Size B: ${r.sizeB} bytes")
    appendLine("SHA-256 A: ${r.shaA}")
    appendLine("SHA-256 B: ${r.shaB}")
    if (!r.identical) {
        appendLine(
            if (r.firstDiff >= 0) "First difference at offset ${r.firstDiff}"
            else "Common part identical; one file is longer"
        )
        appendLine("${r.differingBytes} differing byte(s) in ${r.comparedBytes} compared bytes")
    }
    r.note?.let { appendLine(it) }
    r.lineDiff?.let { diff ->
        appendLine()
        appendLine("Line diff (- A / + B):")
        diff.take(10000).forEach { appendLine(it) }
        if (diff.size > 10000) appendLine("... (${diff.size - 10000} more lines not exported)")
    }
}

private fun folderReportText(a: File?, b: File?, r: FolderCompareResult): String = buildString {
    appendLine("Vault X folder comparison (recursive)")
    appendLine("A: ${a?.path}")
    appendLine("B: ${b?.path}")
    appendLine("${r.common} common, ${r.added.size} only in B, " +
        "${r.removed.size} only in A, ${r.modified.size} modified, " +
        "${r.unhashed} same-size not hashed")
    r.note?.let { appendLine(it) }
    appendLine()
    appendLine("Only in B (added):")
    r.added.forEach { appendLine("+ $it") }
    appendLine()
    appendLine("Only in A (removed):")
    r.removed.forEach { appendLine("- $it") }
    appendLine()
    appendLine("Modified (size or SHA-256 differs):")
    r.modified.forEach { appendLine("~ $it") }
}
