@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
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
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.MediaCompress
import com.dparadox.vaultx.work.CompressWorker
import java.io.File

private val MAX_EDGES = listOf(0 to "Original", 3840 to "3840 px", 2560 to "2560 px", 1920 to "1920 px", 1280 to "1280 px", 1024 to "1024 px")
private val VIDEO_SIZES = listOf(0 to "Original", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p")
private val BITRATES = listOf(0 to "Auto", 4_000_000 to "4 Mbps", 2_000_000 to "2 Mbps", 1_000_000 to "1 Mbps", 500_000 to "0.5 Mbps")

private fun pctText(before: Long, after: Long) =
    if (before <= 0) "" else { val d = ((before - after) * 100.0 / before).toInt(); if (d >= 0) "−$d%" else "+${-d}%" }

/** Tools → Media compressor: pick photos / videos, choose the options, compress in the background into new files. */
@Composable
fun CompressScreen(nav: NavController) {
    val ctx = LocalContext.current
    val wm = remember { WorkManager.getInstance(ctx.applicationContext) }
    var picked by remember { mutableStateOf(listOf<File>()) }
    var showPicker by remember { mutableStateOf(false) }
    var quality by rememberSaveable { mutableFloatStateOf(75f) }
    var maxEdge by rememberSaveable { mutableIntStateOf(2560) }
    var webp by rememberSaveable { mutableStateOf(false) }
    var vidSize by rememberSaveable { mutableIntStateOf(720) }
    var bitrate by rememberSaveable { mutableIntStateOf(0) }

    val infos by wm.getWorkInfosForUniqueWorkFlow(CompressWorker.UNIQUE).collectAsState(emptyList())
    val info = infos.firstOrNull()
    val running = info != null && (info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED)
    val finished = info != null && info.state.isFinished

    val hasImages = picked.any { MediaCompress.isImage(it) }
    val hasVideos = picked.any { MediaCompress.isVideo(it) }
    val ext = MediaCompress.IMAGE_EXT + MediaCompress.VIDEO_EXT

    Scaffold(topBar = {
        TopAppBar(title = { Text("Media compressor") }, navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (running) item {
                val p = info!!.progress
                val i = p.getInt(CompressWorker.P_I, 0); val n = p.getInt(CompressWorker.P_N, 1); val pct = p.getInt(CompressWorker.P_PCT, 0)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Compressing ${minOf(i + 1, n)} of $n", style = MaterialTheme.typography.titleSmall)
                        Text(p.getString(CompressWorker.P_NAME).orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { ((i + pct / 100f) / n).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Text("$pct% of this file · you can leave this screen, it keeps running", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        OutlinedButton({ wm.cancelUniqueWork(CompressWorker.UNIQUE) }) { Text("Cancel") }
                    }
                }
            }

            if (finished) item {
                val out = info!!.outputData
                val names = out.getStringArray(CompressWorker.R_NAMES)
                val before = out.getLongArray(CompressWorker.R_BEFORE)
                val after = out.getLongArray(CompressWorker.R_AFTER)
                val errors = out.getStringArray(CompressWorker.R_ERRORS)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (info.state == WorkInfo.State.SUCCEEDED && names != null && before != null && after != null) {
                            val tb = before.indices.filter { after[it] >= 0 }.sumOf { before[it] }
                            val ta = after.filter { it >= 0 }.sum()
                            Text("Done", style = MaterialTheme.typography.titleSmall)
                            Text("Before ${FileOps.formatSize(tb)}  →  After ${FileOps.formatSize(ta)}  (${pctText(tb, ta)})", style = MaterialTheme.typography.bodyMedium)
                            names.indices.forEach { k ->
                                if (after[k] >= 0) Text("${names[k]}: ${FileOps.formatSize(before[k])} → ${FileOps.formatSize(after[k])} ${pctText(before[k], after[k])}", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                else Text("${names[k]}: failed (${errors?.getOrNull(k).orEmpty()})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            Text("The new files are next to the originals (name_compressed).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        } else Text(if (info.state == WorkInfo.State.CANCELLED) "Cancelled. The originals were not changed." else "Compression failed.", style = MaterialTheme.typography.titleSmall)
                        TextButton({ wm.pruneWork() }) { Text("Clear") }
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (picked.isEmpty()) "No files chosen" else "${picked.size} file${if (picked.size == 1) "" else "s"} · ${FileOps.formatSize(picked.sumOf { it.length() })}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Button({ showPicker = true }, enabled = !running) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(4.dp)); Text("Add") }
                }
            }
            items(picked, key = { it.path }, contentType = { "row" }) { f ->
                ListItem(
                    headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${FileOps.formatSize(f.length())} · ${if (MediaCompress.isVideo(f)) "video" else "photo"}") },
                    trailingContent = { IconButton({ picked = picked - f }, enabled = !running) { Icon(Icons.Rounded.Close, "Remove") } }
                )
            }

            if (hasImages) item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Photos", style = MaterialTheme.typography.titleSmall)
                        Text("Quality ${quality.toInt()}", style = MaterialTheme.typography.labelLarge)
                        Slider(quality, { quality = it }, valueRange = 30f..95f)
                        Text("Longest side", style = MaterialTheme.typography.labelLarge)
                        ChipRow(MAX_EDGES, maxEdge) { maxEdge = it }
                        Text("Format", style = MaterialTheme.typography.labelLarge)
                        ChipRow(listOf(0 to "JPEG", 1 to "WebP"), if (webp) 1 else 0) { webp = it == 1 }
                    }
                }
            }
            if (hasVideos) item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Videos (MP4, H.264)", style = MaterialTheme.typography.titleSmall)
                        Text("Resolution (short side)", style = MaterialTheme.typography.labelLarge)
                        ChipRow(VIDEO_SIZES, vidSize) { vidSize = it }
                        Text("Bit rate", style = MaterialTheme.typography.labelLarge)
                        ChipRow(BITRATES, bitrate) { bitrate = it }
                        Text("A video is never enlarged. Compressing a long video takes a while; it keeps running in the background.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
            item {
                Button(
                    {
                        val req = OneTimeWorkRequestBuilder<CompressWorker>()
                            .setInputData(workDataOf(
                                CompressWorker.K_PATHS to picked.map { it.path }.toTypedArray(),
                                CompressWorker.K_QUALITY to quality.toInt(), CompressWorker.K_MAX_EDGE to maxEdge, CompressWorker.K_WEBP to webp,
                                CompressWorker.K_SHORT to vidSize, CompressWorker.K_BITRATE to bitrate
                            ))
                            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()
                        wm.enqueueUniqueWork(CompressWorker.UNIQUE, ExistingWorkPolicy.REPLACE, req)
                        picked = emptyList()
                    },
                    Modifier.fillMaxWidth(), enabled = picked.isNotEmpty() && !running
                ) { Text("Compress") }
            }
        }
    }

    if (showPicker) InAppFilePicker("Choose photos and videos", multi = true, onDismiss = { showPicker = false }, extensions = ext) { files ->
        showPicker = false
        picked = (picked + files.filter { it.isFile && it.extension.lowercase() in ext }).distinctBy { it.path }
    }
}

@Composable
private fun ChipRow(options: List<Pair<Int, String>>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options) { (v, label) -> FilterChip(selected == v, { onPick(v) }, label = { Text(label) }) }
        }
    }
}
