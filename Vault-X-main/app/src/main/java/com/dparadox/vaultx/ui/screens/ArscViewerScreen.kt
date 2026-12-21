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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.data.files.ArscParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val ARSC_LIST_CAP = 1000

/**
 * Searchable view of the global string pool of resources.arsc (or of the
 * resources.arsc inside an .apk). String pool only — resource ids, values and
 * per-package pools are not decoded. Read-only.
 */
@Composable
fun ArscViewerScreen(path: String, nav: NavController) {
    val file = remember(path) { File(path) }
    val isApk = remember(path) { path.substringAfterLast('.', "").lowercase() in setOf("apk", "apks", "xapk") }
    var query by rememberSaveable(path) { mutableStateOf("") }

    val result by produceState<Result<ArscParser.ArscStrings>?>(null, path) {
        value = withContext(Dispatchers.IO) {
            if (isApk) ArscParser.parseFromApk(file) else ArscParser.parseFile(file)
        }
    }
    val pool = result?.getOrNull()
    val error = result?.exceptionOrNull()?.message

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "resources.arsc • string pool only",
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
            OutlinedTextField(
                query, { query = it },
                label = { Text("Search strings") }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (query.isNotEmpty()) ({
                    IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                }) else null,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
            when {
                result == null ->
                    Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                error != null ->
                    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                        Text("Cannot read resources.arsc:\n$error", style = MaterialTheme.typography.bodyMedium)
                    }
                pool != null -> {
                    Text(
                        "${pool.strings.size} strings • ${if (pool.utf8) "UTF-8" else "UTF-16"} pool" +
                            (if (pool.packageCount > 0) " • ${pool.packageCount} package(s) in file" else "") +
                            if (pool.truncated) " • (capped for safety)" else "",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    Text(
                        "String pool only: resource names/ids and values are not decoded here.",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    val q = query.trim().lowercase()
                    val list = remember(pool, q) {
                        pool.strings.withIndex()
                            .filter { q.isEmpty() || it.value.lowercase().contains(q) }
                    }
                    Text(
                        if (list.size > ARSC_LIST_CAP)
                            "${list.size} matches — showing first $ARSC_LIST_CAP, refine the search"
                        else "${list.size} matches",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(list.take(ARSC_LIST_CAP), key = { it.index }) { (i, s) ->
                            ListItem(
                                leadingContent = { Text("#$i", style = MaterialTheme.typography.labelSmall) },
                                headlineContent = {
                                    SelectionContainer {
                                        Text(
                                            s.ifEmpty { "(empty)" },
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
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
