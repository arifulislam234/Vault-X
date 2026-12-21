@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

private const val HEX_PAGE = 4096
private const val HEX_ROW = 16

/**
 * Paged hex viewer/editor (MT Manager style). Reads only one 4 KB page at a
 * time via RandomAccessFile, so big files are fine. Editing is opt-in, patches
 * are kept in memory until Save, and Save only writes regular writable files —
 * it overwrites bytes in place, so the user is warned first.
 */
@Composable
fun HexViewerScreen(path: String, nav: NavController) {
    val file = remember(path) { File(path) }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }

    var fileSize by remember(path) { mutableLongStateOf(-1L) }
    var writable by remember(path) { mutableStateOf(false) }
    var pageStart by rememberSaveable(path) { mutableLongStateOf(0L) }
    var page by remember(path) { mutableStateOf<ByteArray?>(null) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    var reload by remember(path) { mutableIntStateOf(0) }

    var editMode by rememberSaveable(path) { mutableStateOf(false) }
    var edits by remember(path) { mutableStateOf<Map<Long, Byte>>(emptyMap()) }
    var patchAt by remember { mutableStateOf<Long?>(null) }
    var confirmSave by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    var jumpText by rememberSaveable(path) { mutableStateOf("") }
    var searchText by rememberSaveable(path) { mutableStateOf("") }
    var searchHex by rememberSaveable(path) { mutableStateOf(true) }
    var highlight by remember(path) { mutableLongStateOf(-1L) }
    var highlightLen by remember(path) { mutableIntStateOf(1) }
    var selStart by remember(path) { mutableLongStateOf(-1L) }
    var selEnd by remember(path) { mutableLongStateOf(-1L) }
    var backupBeforeSave by rememberSaveable(path) { mutableStateOf(true) }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(path, pageStart, reload) {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                require(file.isFile) { "Not a regular file" }
                val size = file.length()
                val start = pageStart.coerceIn(0L, maxOf(0L, size - 1))
                val len = minOf(HEX_PAGE.toLong(), size - start).toInt().coerceAtLeast(0)
                val buf = ByteArray(len)
                if (len > 0) RandomAccessFile(file, "r").use { raf ->
                    raf.seek(start)
                    raf.readFully(buf)
                }
                Triple(size, file.canWrite(), buf)
            }
        }
        r.onSuccess { (size, canWrite, buf) ->
            fileSize = size; writable = canWrite; page = buf; error = null
        }.onFailure { error = it.message ?: "Cannot read file" }
    }

    fun goto(offset: Long) {
        if (fileSize <= 0) return
        pageStart = (offset.coerceIn(0L, fileSize - 1) / HEX_PAGE) * HEX_PAGE
    }

    fun findNext() {
        val needle = if (searchHex) parseHexBytes(searchText) else searchText.toByteArray(Charsets.UTF_8)
        if (needle == null || needle.isEmpty()) {
            scope.launch { snack.showSnackbar(if (searchHex) "Enter hex bytes, e.g. 50 4B 03 04" else "Enter text to search") }
            return
        }
        scope.launch {
            busy = true
            val from = if (highlight >= 0) highlight + 1 else pageStart
            val found = withContext(Dispatchers.IO) {
                runCatching { searchInFile(file, needle, from) }.getOrNull()
                    ?: runCatching { searchInFile(file, needle, 0L) }.getOrNull()
            }
            busy = false
            if (found == null) snack.showSnackbar("Not found")
            else {
                highlight = found
                highlightLen = needle.size
                goto(found)
                snack.showSnackbar("Found at 0x${found.toString(16).uppercase()} ($found)")
            }
        }
    }

    fun save() {
        scope.launch {
            busy = true
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    require(file.isFile && file.canWrite()) { "File is not writable" }
                    if (backupBeforeSave) {
                        var backup = File(file.parentFile, file.name + ".bak")
                        if (backup.exists()) {
                            backup = File(file.parentFile,
                                file.name + "." + System.currentTimeMillis() + ".bak")
                        }
                        file.copyTo(backup, overwrite = false)
                    }
                    RandomAccessFile(file, "rw").use { raf ->
                        edits.forEach { (off, value) ->
                            require(off in 0 until raf.length()) { "Offset $off is outside the file" }
                            raf.seek(off)
                            raf.write(value.toInt())
                        }
                    }
                }
            }
            busy = false
            r.onSuccess {
                val n = edits.size
                edits = emptyMap()
                reload++
                snack.showSnackbar("Saved $n patched byte(s)")
            }.onFailure { snack.showSnackbar("Save failed: ${it.message}") }
        }
    }

    fun copyRange(asText: Boolean) {
        val start = minOf(selStart, selEnd)
        val end = maxOf(selStart, selEnd)
        if (selStart < 0 || end < start) {
            scope.launch { snack.showSnackbar("Tap a byte, then tap another byte to select a range") }
            return
        }
        val len = end - start + 1
        if (len > 64 * 1024) {
            scope.launch { snack.showSnackbar("Selection is $len bytes; copy is capped at 64 KB") }
            return
        }
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    val buf = ByteArray(len.toInt())
                    RandomAccessFile(file, "r").use { raf ->
                        raf.seek(start); raf.readFully(buf)
                    }
                    // Unsaved patches inside the range are what the user sees.
                    for ((off, v) in edits) {
                        if (off in start..end) buf[(off - start).toInt()] = v
                    }
                    buf
                }.getOrNull()
            }
            if (bytes == null) {
                snack.showSnackbar("Copy failed")
            } else {
                clipboard.setText(AnnotatedString(
                    if (asText) String(bytes, Charsets.UTF_8)
                    else bytes.joinToString(" ") { "%02X".format(it) }
                ))
                snack.showSnackbar("Copied $len byte(s) from 0x${start.toString(16).uppercase()}")
            }
        }
    }

    fun copyPage() {
        val bytes = page ?: return
        if (bytes.isEmpty()) return
        val shown = ByteArray(bytes.size) { i -> edits[pageStart + i] ?: bytes[i] }
        clipboard.setText(AnnotatedString(shown.joinToString(" ") { "%02X".format(it) }))
        scope.launch { snack.showSnackbar("Copied this page (${bytes.size} bytes) as hex") }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack, Modifier.navigationBarsPadding().padding(12.dp)) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (fileSize >= 0) "Hex viewer • $fileSize bytes" +
                                if (writable) "" else " • read-only"
                            else "Hex viewer",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                },
                actions = {
                    if (edits.isNotEmpty()) {
                        TextButton({ edits = emptyMap() }) { Text("Discard") }
                        Button({ confirmSave = true }, enabled = writable && !busy) { Text("Save (${edits.size})") }
                    }
                }
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            // Page navigation + jump
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton({ goto(pageStart - HEX_PAGE) }, enabled = pageStart > 0) {
                    Icon(Icons.Rounded.ChevronLeft, "Previous page")
                }
                Text(
                    "0x${pageStart.toString(16).uppercase()}",
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium
                )
                IconButton(
                    { goto(pageStart + HEX_PAGE) },
                    enabled = fileSize > 0 && pageStart + HEX_PAGE < fileSize
                ) { Icon(Icons.Rounded.ChevronRight, "Next page") }
                OutlinedTextField(
                    jumpText, { jumpText = it },
                    label = { Text("Offset (dec or 0x…)") }, singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button({
                    val off = parseOffset(jumpText)
                    if (off == null) scope.launch { snack.showSnackbar("Bad offset") }
                    else { highlight = off; highlightLen = 1; goto(off) }
                }) { Text("Go") }
            }

            // Search + edit toggle
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedTextField(
                    searchText, { searchText = it },
                    label = { Text(if (searchHex) "Hex bytes" else "Text") }, singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilterChip(searchHex, { searchHex = true }, { Text("Hex") })
                FilterChip(!searchHex, { searchHex = false }, { Text("Text") })
                Button({ findNext() }, enabled = !busy) { Text("Find") }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Edit mode", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = editMode,
                    onCheckedChange = { editMode = it },
                    enabled = writable
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Backup (.bak) before save", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f))
                Switch(checked = backupBeforeSave, onCheckedChange = { backupBeforeSave = it })
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    when {
                        selStart < 0 -> "Tap a byte to select; tap another for a range"
                        selEnd < 0 || selEnd == selStart ->
                            "Selected 0x${selStart.toString(16).uppercase()} ($selStart)"
                        else -> "Selected 0x${minOf(selStart, selEnd).toString(16).uppercase()}" +
                            "–0x${maxOf(selStart, selEnd).toString(16).uppercase()}" +
                            " (${kotlin.math.abs(selEnd - selStart) + 1} bytes)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton({ copyRange(asText = false) }, enabled = selStart >= 0) { Text("Copy hex") }
                TextButton({ copyRange(asText = true) }, enabled = selStart >= 0) { Text("Copy text") }
                TextButton({ copyPage() }, enabled = page?.isNotEmpty() == true) { Text("Copy page") }
                if (selStart >= 0) TextButton({ selStart = -1L; selEnd = -1L }) { Text("Clear") }
            }
            if (fileSize > 0) Text(
                "Showing 0x${pageStart.toString(16).uppercase()}–" +
                    "0x${(minOf(pageStart + HEX_PAGE, fileSize) - 1).toString(16).uppercase()} " +
                    "of $fileSize bytes",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            if (!writable && fileSize >= 0) Text(
                "This file is not writable, so patching is disabled.",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            if (editMode) Text(
                "Tap a byte to patch it. Changes are only written when you press Save.",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            when {
                error != null -> Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                    Text("Cannot open:\n$error", style = MaterialTheme.typography.bodyMedium)
                }
                page == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                page!!.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Empty file") }
                else -> {
                    val bytes = page!!
                    val rows = (bytes.size + HEX_ROW - 1) / HEX_ROW
                    val editedColor = MaterialTheme.colorScheme.errorContainer
                    val highlightColor = MaterialTheme.colorScheme.primaryContainer
                    Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                        LazyColumn(
                            Modifier.fillMaxHeight().width(560.dp),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            itemsIndexed(List(rows) { it }) { _, row ->
                                val rowOff = pageStart + row * HEX_ROW
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "%08X  ".format(rowOff),
                                        fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    for (col in 0 until HEX_ROW) {
                                        val idx = row * HEX_ROW + col
                                        val off = rowOff + col
                                        if (idx < bytes.size) {
                                            val value = edits[off] ?: bytes[idx]
                                            val inSelection = selStart >= 0 &&
                                                off in minOf(selStart, if (selEnd < 0) selStart else selEnd)..
                                                    maxOf(selStart, if (selEnd < 0) selStart else selEnd)
                                            val bg = when {
                                                off in edits -> editedColor
                                                inSelection -> MaterialTheme.colorScheme.tertiaryContainer
                                                highlight >= 0 && off in highlight until highlight + highlightLen -> highlightColor
                                                else -> Color.Transparent
                                            }
                                            Text(
                                                "%02X".format(value),
                                                fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                                modifier = Modifier
                                                    .background(bg)
                                                    .clickable {
                                                        if (editMode) {
                                                            selStart = off; selEnd = off; patchAt = off
                                                        } else if (selStart < 0 || (selEnd >= 0 && selEnd != selStart)) {
                                                            selStart = off; selEnd = off
                                                        } else {
                                                            selEnd = off
                                                        }
                                                    }
                                                    .padding(horizontal = 2.dp, vertical = 1.dp)
                                            )
                                        } else {
                                            Text("  ", fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                                modifier = Modifier.padding(horizontal = 2.dp, vertical = 1.dp))
                                        }
                                        if (col == 7) Text(" ", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                    }
                                    Text("  ", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                    val ascii = buildString {
                                        for (col in 0 until HEX_ROW) {
                                            val idx = row * HEX_ROW + col
                                            if (idx >= bytes.size) break
                                            val v = (edits[rowOff + col] ?: bytes[idx]).toInt() and 0xFF
                                            append(if (v in 32..126) v.toChar() else '.')
                                        }
                                    }
                                    Text(ascii, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    patchAt?.let { off ->
        var valueText by remember(off) { mutableStateOf("") }
        val current = page?.let { p ->
            val idx = (off - pageStart).toInt()
            if (idx in p.indices) edits[off] ?: p[idx] else null
        }
        AlertDialog(
            onDismissRequest = { patchAt = null },
            title = { Text("Patch byte at 0x${off.toString(16).uppercase()} ($off)") },
            text = {
                Column {
                    if (current != null) Text(
                        "Current value: %02X".format(current),
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        valueText,
                        { valueText = it.filter { ch -> ch.isDigit() || ch.lowercaseChar() in 'a'..'f' }.take(2) },
                        label = { Text("New hex value (00–FF)") }, singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton({
                    val v = valueText.toIntOrNull(16)
                    if (v != null && v in 0..255) {
                        edits = edits + (off to v.toByte())
                        patchAt = null
                    }
                }, enabled = valueText.isNotEmpty()) { Text("Patch") }
            },
            dismissButton = { TextButton({ patchAt = null }) { Text("Cancel") } }
        )
    }

    if (confirmSave) AlertDialog(
        onDismissRequest = { confirmSave = false },
        title = { Text("Overwrite ${file.name}?") },
        text = {
            Text(
                "${edits.size} byte(s) will be written back into the original file in place. " +
                    (if (backupBeforeSave)
                        "A backup of the current file is kept next to it as ${file.name}.bak first."
                    else
                        "Backup is OFF: there is no undo. Turn on \"Backup (.bak) before save\" if this file matters.")
            )
        },
        confirmButton = {
            TextButton({ confirmSave = false; save() }) { Text("Save") }
        },
        dismissButton = { TextButton({ confirmSave = false }) { Text("Cancel") } }
    )
}

private fun parseOffset(text: String): Long? {
    val t = text.trim()
    return when {
        t.startsWith("0x", ignoreCase = true) -> t.drop(2).toLongOrNull(16)
        t.endsWith("h", ignoreCase = true) -> t.dropLast(1).toLongOrNull(16)
        else -> t.toLongOrNull()
    }
}

private fun parseHexBytes(text: String): ByteArray? {
    val clean = text.replace(Regex("[\\s,;:_-]"), "")
    if (clean.isEmpty() || clean.length % 2 != 0) return null
    return runCatching {
        ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }.getOrNull()
}

/** Chunked scan from [from]; returns the offset of the first match, or null. */
private fun searchInFile(file: File, needle: ByteArray, from: Long): Long? {
    if (needle.isEmpty() || !file.isFile) return null
    RandomAccessFile(file, "r").use { raf ->
        val size = raf.length()
        if (from >= size) return null
        val chunk = 64 * 1024
        val buf = ByteArray(chunk + needle.size)
        var pos = maxOf(0L, from)
        var carry = 0 // overlap bytes kept from the previous chunk
        while (pos < size) {
            raf.seek(pos)
            val want = minOf(chunk.toLong(), size - pos).toInt()
            raf.readFully(buf, carry, want)
            val total = carry + want
            val limit = total - needle.size
            var i = 0
            while (i <= limit) {
                var match = true
                for (j in needle.indices) if (buf[i + j] != needle[j]) { match = false; break }
                if (match) return pos - carry + i
                i++
            }
            if (pos + want >= size) break
            carry = minOf(needle.size - 1, total)
            System.arraycopy(buf, total - carry, buf, 0, carry)
            pos += want
        }
        return null
    }
}
