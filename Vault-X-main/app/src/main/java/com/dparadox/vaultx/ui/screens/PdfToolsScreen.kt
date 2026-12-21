@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.MediaCompress
import com.dparadox.vaultx.data.files.PdfTools
import com.dparadox.vaultx.ui.openFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Tools → PDF tools: images to PDF, merge PDFs, split a PDF by page range. */
@Composable
fun PdfToolsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var images by remember { mutableStateOf(listOf<File>()) }
    var pdfs by remember { mutableStateOf(listOf<File>()) }
    var splitSrc by remember { mutableStateOf<File?>(null) }
    var splitPages by remember { mutableIntStateOf(0) }
    var rangeText by rememberSaveable { mutableStateOf("") }
    var separate by rememberSaveable { mutableStateOf(true) }
    var a4 by rememberSaveable { mutableStateOf(true) }
    var picker by remember { mutableStateOf<String?>(null) }       // "images" | "pdfs" | "split"
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var resultFile by remember { mutableStateOf<File?>(null) }
    val busy = job?.isActive == true

    fun run(block: suspend () -> File?) {
        message = null; resultFile = null; progress = 0 to 1
        job = scope.launch {
            try {
                val f = block()
                resultFile = f
                message = message ?: f?.let { "Saved ${it.name} in ${it.parent}" }
            } catch (e: CancellationException) {
                message = "Cancelled. Nothing was written."
            } catch (e: Exception) {
                message = "Failed: ${e.message ?: e.javaClass.simpleName}"
            } finally { progress = null }
        }
    }
    fun onProg(d: Int, t: Int) { progress = d to t }

    fun move(list: List<File>, i: Int, to: Int): List<File> =
        list.toMutableList().also { val x = it.removeAt(i); it.add(to, x) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("PDF tools") }, navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            TabRow(tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Images → PDF") })
                Tab(tab == 1, { tab = 1 }, text = { Text("Merge") })
                Tab(tab == 2, { tab = 2 }, text = { Text("Split") })
            }
            progress?.let { (d, t) ->
                Column(Modifier.padding(16.dp, 12.dp)) {
                    LinearProgressIndicator(progress = { if (t > 0) d.toFloat() / t else 0f }, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$d of $t", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ job?.cancel() }) { Text("Cancel") }
                    }
                }
            }
            message?.let {
                Row(Modifier.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (it.startsWith("Failed")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    resultFile?.let { f -> TextButton({ openFile(ctx, nav, f) }) { Text("Open") } }
                }
            }

            @Composable
            fun FileList(list: List<File>, onChange: (List<File>) -> Unit, reorder: Boolean) {
                LazyColumn(Modifier.weight(1f, fill = true), contentPadding = PaddingValues(bottom = 8.dp)) {
                    itemsIndexed(list, key = { _, f -> f.path }) { i, f ->
                        ListItem(
                            leadingContent = { Text("${i + 1}", style = MaterialTheme.typography.titleSmall) },
                            headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(FileOps.formatSize(f.length())) },
                            trailingContent = {
                                Row {
                                    if (reorder) {
                                        IconButton({ onChange(move(list, i, i - 1)) }, enabled = i > 0 && !busy) { Icon(Icons.Rounded.ArrowUpward, "Up") }
                                        IconButton({ onChange(move(list, i, i + 1)) }, enabled = i < list.lastIndex && !busy) { Icon(Icons.Rounded.ArrowDownward, "Down") }
                                    }
                                    IconButton({ onChange(list - f) }, enabled = !busy) { Icon(Icons.Rounded.Close, "Remove") }
                                }
                            }
                        )
                    }
                }
            }

            when (tab) {
                0 -> Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (images.isEmpty()) "No pictures chosen" else "${images.size} picture${if (images.size == 1) "" else "s"}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Button({ picker = "images" }, enabled = !busy) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(4.dp)); Text("Add") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                        FilterChip(a4, { a4 = true }, label = { Text("A4 pages") })
                        FilterChip(!a4, { a4 = false }, label = { Text("Page = picture size") })
                    }
                    FileList(images, { images = it }, reorder = true)
                    Button(
                        {
                            val list = images
                            run { PdfTools.imagesToPdf(list, a4, list.first().parentFile!!, "images.pdf", ::onProg) }
                        },
                        Modifier.fillMaxWidth().padding(bottom = 16.dp), enabled = images.isNotEmpty() && !busy
                    ) { Text("Create PDF") }
                }
                1 -> Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (pdfs.isEmpty()) "No PDFs chosen" else "${pdfs.size} PDFs · ${FileOps.formatSize(pdfs.sumOf { it.length() })}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Button({ picker = "pdfs" }, enabled = !busy) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(4.dp)); Text("Add") }
                    }
                    Text("Merged in the order shown. Use the arrows to change it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(vertical = 6.dp))
                    FileList(pdfs, { pdfs = it }, reorder = true)
                    Button(
                        {
                            val list = pdfs
                            run { PdfTools.merge(ctx, list, list.first().parentFile!!, "merged.pdf", ::onProg) }
                        },
                        Modifier.fillMaxWidth().padding(bottom = 16.dp), enabled = pdfs.size >= 2 && !busy
                    ) { Text("Merge") }
                }
                else -> Column(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(splitSrc?.name ?: "No PDF chosen", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            splitSrc?.let { Text("$splitPages pages · ${FileOps.formatSize(it.length())}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline) }
                        }
                        Button({ picker = "split" }, enabled = !busy) { Text(if (splitSrc == null) "Choose" else "Change") }
                    }
                    OutlinedTextField(
                        rangeText, { rangeText = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = splitSrc != null && !busy,
                        label = { Text("Pages, for example 1-3, 5, 8-") }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(separate, { separate = true }, label = { Text("One file per range") })
                        FilterChip(!separate, { separate = false }, label = { Text("All in one file") })
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        {
                            val src = splitSrc!!
                            PdfTools.parseRanges(rangeText, splitPages)
                                .onSuccess { r -> run { PdfTools.split(ctx, src, r, separate, src.parentFile!!, ::onProg).let { l -> l.firstOrNull().also { if (l.size > 1) message = "Saved ${l.size} files in ${src.parent}" } } } }
                                .onFailure { message = "Failed: ${it.message}" }
                        },
                        Modifier.fillMaxWidth().padding(bottom = 16.dp), enabled = splitSrc != null && rangeText.isNotBlank() && !busy
                    ) { Text("Split") }
                }
            }
        }
    }

    when (picker) {
        "images" -> InAppFilePicker("Choose pictures", multi = true, onDismiss = { picker = null }, extensions = MediaCompress.IMAGE_EXT) { files ->
            picker = null; images = (images + files.filter { it.isFile }).distinctBy { it.path }
        }
        "pdfs" -> InAppFilePicker("Choose PDFs", multi = true, onDismiss = { picker = null }, extensions = setOf("pdf")) { files ->
            picker = null; pdfs = (pdfs + files.filter { it.isFile }).distinctBy { it.path }
        }
        "split" -> InAppFilePicker("Choose a PDF", multi = false, onDismiss = { picker = null }, extensions = setOf("pdf")) { files ->
            picker = null
            val f = files.firstOrNull { it.isFile } ?: return@InAppFilePicker
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { PdfTools.pageCount(f) } }
                    .onSuccess { splitSrc = f; splitPages = it; rangeText = ""; message = null }
                    .onFailure { message = "Failed: ${it.message}" }
            }
        }
    }
}
