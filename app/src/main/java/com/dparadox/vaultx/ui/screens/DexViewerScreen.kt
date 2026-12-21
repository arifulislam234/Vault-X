@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.data.files.DexParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val DEX_LIST_CAP = 1000

/**
 * DEX class browser (MT Manager style): classes, strings and methods
 * of a .dex file, or of a classes*.dex entry inside an .apk. The Smali
 * button opens the real baksmali/smali flow (disassemble, edit, assemble).
 */
@Composable
fun DexViewerScreen(path: String, nav: NavController) {
    val file = remember(path) { File(path) }
    val isApk = remember(path) { path.substringAfterLast('.', "").lowercase() in setOf("apk", "apks", "xapk") }
    var query by rememberSaveable(path) { mutableStateOf("") }
    var tab by rememberSaveable(path) { mutableIntStateOf(0) }
    var entry by rememberSaveable(path) { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<DexParser.DexClass?>(null) }

    val entries by produceState<List<String>?>(null, path) {
        value = if (!isApk) emptyList()
        else withContext(Dispatchers.IO) { DexParser.dexEntriesInApk(file) }
    }
    LaunchedEffect(entries) {
        if (entry == null) entry = entries?.firstOrNull()
    }

    val result by produceState<Result<DexParser.DexFile>?>(null, path, entry, entries) {
        value = null
        value = withContext(Dispatchers.IO) {
            when {
                !isApk -> DexParser.parseFile(file)
                entries.isNullOrEmpty() -> Result.failure(IllegalStateException("No classes*.dex inside this APK"))
                entry == null -> null
                else -> DexParser.parseFromApk(file, entry!!)
            }
        }
    }
    val dex = result?.getOrNull()
    val error = result?.exceptionOrNull()?.message

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "DEX viewer • class browser + smali",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                },
                actions = {
                    TextButton({
                        val enc = android.util.Base64.encodeToString(
                            path.toByteArray(),
                            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or
                                android.util.Base64.NO_PADDING
                        )
                        nav.navigate("smali/" + enc)
                    }) {
                        Icon(Icons.Rounded.Code, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Smali")
                    }
                }
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (isApk && (entries?.size ?: 0) > 1) {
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

            OutlinedTextField(
                query, { query = it },
                label = { Text("Search") }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (query.isNotEmpty()) ({
                    IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                }) else null,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )

            when {
                entries == null || result == null ->
                    Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                error != null ->
                    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                        Text("Cannot read DEX:\n$error", style = MaterialTheme.typography.bodyMedium)
                    }
                dex != null -> {
                    Text(
                        "DEX ${dex.version} • ${dex.classes.size} classes • ${dex.strings.size} strings • " +
                            "${dex.methodIdCount} method ids • ${dex.fieldIdCount} field ids" +
                            if (dex.truncated) " • (capped for safety)" else "",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    TabRow(selectedTabIndex = tab) {
                        listOf("Classes", "Strings", "Methods").forEachIndexed { i, label ->
                            Tab(tab == i, { tab = i }, text = { Text(label) })
                        }
                    }
                    val q = query.trim().lowercase()
                    when (tab) {
                        0 -> {
                            val list = remember(dex, q) {
                                dex.classes.filter { q.isEmpty() || it.descriptor.lowercase().contains(q) }
                            }
                            DexCountNote(list.size)
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(list.take(DEX_LIST_CAP), key = { it.descriptor }) { c ->
                                    ListItem(
                                        modifier = Modifier.clickable { detail = c },
                                        headlineContent = {
                                            Text(DexParser.prettyType(c.descriptor), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        },
                                        supportingContent = {
                                            Text(
                                                "${c.methods.size} methods • ${c.fields.size} fields" +
                                                    (c.superclass?.let { " • extends ${DexParser.prettyType(it)}" } ?: ""),
                                                maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                    HorizontalDivider()
                                }
                            }
                        }
                        1 -> {
                            val list = remember(dex, q) {
                                dex.strings.withIndex()
                                    .filter { q.isEmpty() || it.value.lowercase().contains(q) }
                            }
                            DexCountNote(list.size)
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(list.take(DEX_LIST_CAP), key = { it.index }) { (i, s) ->
                                    ListItem(
                                        leadingContent = { Text("#$i", style = MaterialTheme.typography.labelSmall) },
                                        headlineContent = {
                                            SelectionContainer {
                                                Text(s, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    )
                                    HorizontalDivider()
                                }
                            }
                        }
                        else -> {
                            val list = remember(dex, q) {
                                dex.allMethods().filter {
                                    q.isEmpty() || it.second.name.lowercase().contains(q) ||
                                        it.first.lowercase().contains(q)
                                }
                            }
                            DexCountNote(list.size)
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(list.take(DEX_LIST_CAP)) { (owner, m) ->
                                    ListItem(
                                        headlineContent = {
                                            Text(
                                                "${m.name}${m.proto}",
                                                fontFamily = FontFamily.Monospace,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        supportingContent = {
                                            Text(
                                                DexParser.prettyType(owner) +
                                                    if (m.isDirect) " • direct" else " • virtual",
                                                maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    detail?.let { c ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(DexParser.prettyType(c.descriptor), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SelectionContainer {
                        Column {
                            Text("Descriptor: ${c.descriptor}", style = MaterialTheme.typography.bodySmall)
                            DexParser.accessString(c.accessFlags).takeIf { it.isNotEmpty() }?.let {
                                Text("Access: $it", style = MaterialTheme.typography.bodySmall)
                            }
                            c.superclass?.let {
                                Text("Superclass: ${DexParser.prettyType(it)}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (c.interfaces.isNotEmpty()) Text(
                                "Interfaces: ${c.interfaces.joinToString(", ") { DexParser.prettyType(it) }}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            c.sourceFile?.let {
                                Text("Source file: $it", style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Fields (${c.fields.size})", style = MaterialTheme.typography.titleSmall)
                            if (c.fields.isEmpty()) Text("None", style = MaterialTheme.typography.bodySmall)
                            c.fields.take(DEX_LIST_CAP).forEach { f ->
                                Text(
                                    "${DexParser.accessString(f.accessFlags)} ${DexParser.prettyType(f.type)} ${f.name}".trim(),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Methods (${c.methods.size})", style = MaterialTheme.typography.titleSmall)
                            if (c.methods.isEmpty()) Text("None", style = MaterialTheme.typography.bodySmall)
                            c.methods.take(DEX_LIST_CAP).forEach { m ->
                                Text(
                                    "${DexParser.accessString(m.accessFlags)} ${m.name}${m.proto}".trim() +
                                        if (m.codeOffset == 0) "  (no code)" else "",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Class browser only here — use the Smali button for real bytecode.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton({ detail = null }) { Text("Close") } }
        )
    }
}

@Composable
private fun DexCountNote(total: Int) {
    Text(
        if (total > DEX_LIST_CAP) "$total matches — showing first $DEX_LIST_CAP, refine the search"
        else "$total matches",
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
    )
}
