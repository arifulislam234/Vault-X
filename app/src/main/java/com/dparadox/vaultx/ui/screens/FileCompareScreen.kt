@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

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

    fun compare() {
        val a = fileA; val b = fileB
        if (a == null || b == null) return
        scope.launch {
            busy = true
            val r = withContext(Dispatchers.IO) { runCatching { compareFiles(a, b) } }
            busy = false
            r.onSuccess { result = it }
                .onFailure { snack.showSnackbar("Compare failed: ${it.message}") }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack, Modifier.navigationBarsPadding().padding(12.dp)) },
        topBar = {
            TopAppBar(
                title = { Text("Compare files") },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp)) {
            CompareSlot("File A", fileA) { picking = 0 }
            Spacer(Modifier.height(8.dp))
            CompareSlot("File B", fileB) { picking = 1 }
            Spacer(Modifier.height(12.dp))
            Button(
                { compare() },
                enabled = fileA != null && fileB != null && !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Comparing…" else "Compare") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))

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
private fun CompareSlot(label: String, file: File?, onPick: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.InsertDriveFile, null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(
                    file?.name ?: "No file picked",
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
