@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.navigation.NavController
import com.dparadox.vaultx.data.files.ArscParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val ARSC_LIST_CAP = 1000

/**
 * Resource Explorer for resources.arsc (or the resources.arsc inside an
 * .apk): search the global string pool, group strings by inferred kind
 * (color values with a swatch preview, paths, identifier-like names, format
 * strings, plain text), copy a value, and compare the string set against a
 * second .arsc/.apk.
 *
 * Honest limit (also shown on screen): the parser reads only the global
 * string pool. Resource ids, types, configurations and per-package pools
 * are not decoded, so grouping is inferred from the string shape, not from
 * the resource table. Read-only.
 */
@Composable
fun ArscViewerScreen(path: String, nav: NavController) {
    val file = remember(path) { File(path) }
    val isApk = remember(path) { path.substringAfterLast('.', "").lowercase() in setOf("apk", "apks", "xapk") }
    var query by rememberSaveable(path) { mutableStateOf("") }
    var group by rememberSaveable(path) { mutableStateOf("All") }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current

    var pickingCompare by remember { mutableStateOf(false) }
    var compareFile by remember(path) { mutableStateOf<File?>(null) }
    var comparePool by remember(path) { mutableStateOf<ArscParser.ArscStrings?>(null) }
    var compareError by remember(path) { mutableStateOf<String?>(null) }
    var compareBusy by remember { mutableStateOf(false) }
    var compareTab by rememberSaveable(path) { mutableStateOf("Only here") }

    val result by produceState<Result<ArscParser.ArscStrings>?>(null, path) {
        value = withContext(Dispatchers.IO) {
            if (isApk) ArscParser.parseFromApk(file) else ArscParser.parseFile(file)
        }
    }
    val pool = result?.getOrNull()
    val error = result?.exceptionOrNull()?.message

    fun loadCompare(other: File) {
        compareFile = other
        comparePool = null
        compareError = null
        compareBusy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                val ext = other.extension.lowercase()
                if (ext in setOf("apk", "apks", "xapk")) ArscParser.parseFromApk(other)
                else ArscParser.parseFile(other)
            }
            compareBusy = false
            r.onSuccess { comparePool = it }
                .onFailure { compareError = it.message ?: "Cannot read that file" }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack, Modifier.navigationBarsPadding().padding(12.dp)) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Resource Explorer • string pool",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                },
                actions = {
                    IconButton({ pickingCompare = true }, enabled = pool != null && !compareBusy) {
                        Icon(Icons.Rounded.Compare, "Compare with another arsc/apk")
                    }
                }
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            OutlinedTextField(
                query, { query = it },
                label = { Text("Search strings / names") }, singleLine = true,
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
                        "Limit: global string pool only — resource ids, types and values are not " +
                            "decoded, so groups below are inferred from each string's shape. " +
                            "Tap a row to copy it.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )

                    if (compareBusy) LinearProgressIndicator(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    compareError?.let {
                        Text(
                            "Compare failed: $it",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }

                    val other = comparePool
                    if (other != null && compareFile != null) {
                        // Compare view replaces the plain list until closed.
                        val mine = remember(pool) { pool.strings.toSet() }
                        val theirs = remember(other) { other.strings.toSet() }
                        val onlyHere = remember(mine, theirs) { (mine - theirs).sorted() }
                        val onlyThere = remember(mine, theirs) { (theirs - mine).sorted() }
                        val common = remember(mine, theirs) { mine.intersect(theirs).size }
                        val q = query.trim().lowercase()
                        Card(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Compared with ${compareFile!!.name}",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton({
                                        compareFile = null; comparePool = null; compareError = null
                                    }) { Icon(Icons.Rounded.Close, "Close comparison") }
                                }
                                Text(
                                    "${mine.size} unique here • ${theirs.size} unique there • " +
                                        "$common common • ${onlyHere.size} only here • " +
                                        "${onlyThere.size} only there",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    "String sets only (pool contents); equal strings with " +
                                        "different resource ids still count as common.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("Only here", "Only there").forEach { tab ->
                                FilterChip(compareTab == tab, { compareTab = tab },
                                    { Text("$tab (${if (tab == "Only here") onlyHere.size else onlyThere.size})") })
                            }
                        }
                        val shown = (if (compareTab == "Only here") onlyHere else onlyThere)
                            .filter { q.isEmpty() || it.lowercase().contains(q) }
                        Text(
                            if (shown.size > ARSC_LIST_CAP)
                                "${shown.size} matches — showing first $ARSC_LIST_CAP, refine the search"
                            else "${shown.size} matches",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(shown.take(ARSC_LIST_CAP), key = { it }) { s ->
                                ArscRow(s, null) {
                                    clipboard.setText(AnnotatedString(s))
                                    scope.launch { snack.showSnackbar("Copied") }
                                }
                                HorizontalDivider()
                            }
                        }
                    } else {
                        val groups = remember(pool) {
                            pool.strings.groupingBy { arscGroupOf(it) }.eachCount()
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            (listOf("All") + ARSC_GROUPS).forEach { g ->
                                val count = if (g == "All") pool.strings.size else groups[g] ?: 0
                                if (g == "All" || count > 0) {
                                    FilterChip(group == g, { group = g },
                                        { Text("$g ($count)") })
                                }
                            }
                        }
                        val q = query.trim().lowercase()
                        val list = remember(pool, q, group) {
                            pool.strings.withIndex().filter {
                                (group == "All" || arscGroupOf(it.value) == group) &&
                                    (q.isEmpty() || it.value.lowercase().contains(q))
                            }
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
                                ArscRow(s, i) {
                                    clipboard.setText(AnnotatedString(s))
                                    scope.launch { snack.showSnackbar("Copied") }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickingCompare) {
        InAppFilePicker(
            title = "Compare with arsc / apk",
            multi = false,
            onDismiss = { pickingCompare = false },
            extensions = setOf("arsc", "apk", "apks", "xapk")
        ) { picked ->
            pickingCompare = false
            picked.firstOrNull()?.let { loadCompare(it) }
        }
    }
}

private val ARSC_GROUPS = listOf("Colors", "Paths", "Names", "Format", "Text", "Empty")

private val COLOR_RE = Regex("^#(?:[0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
private val NAME_RE = Regex("^[a-z][a-z0-9_]*$")
private val FORMAT_RE = Regex("%(?:\\d+\\$)?[sdfoxeE%]")

/** Inferred kind of a pool string; the pool itself carries no type info. */
private fun arscGroupOf(s: String): String = when {
    s.isEmpty() -> "Empty"
    COLOR_RE.matches(s.trim()) -> "Colors"
    s.contains('/') && !s.contains(' ') -> "Paths"
    FORMAT_RE.containsMatchIn(s) -> "Format"
    NAME_RE.matches(s) -> "Names"
    else -> "Text"
}

/** Parses #RGB / #ARGB / #RRGGBB / #AARRGGBB into a preview color, or null. */
private fun arscColorOf(s: String): Color? {
    val t = s.trim()
    if (!COLOR_RE.matches(t)) return null
    val hex = t.drop(1)
    val argb = when (hex.length) {
        3 -> "FF" + hex.map { "$it$it" }.joinToString("")
        4 -> hex.map { "$it$it" }.joinToString("")
        6 -> "FF$hex"
        8 -> hex
        else -> return null
    }
    return runCatching { Color(argb.toLong(16).toInt()) }.getOrNull()
}

@Composable
private fun ArscRow(value: String, index: Int?, onCopy: () -> Unit) {
    val swatch = remember(value) { arscColorOf(value) }
    ListItem(
        modifier = Modifier.clickable { onCopy() },
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (index != null) {
                    Text("#$index", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(8.dp))
                }
                if (swatch != null) {
                    Box(
                        Modifier.size(28.dp)
                            .background(swatch, RoundedCornerShape(6.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(6.dp))
                    )
                }
            }
        },
        headlineContent = {
            SelectionContainer {
                Text(
                    value.ifEmpty { "(empty)" },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        trailingContent = { Icon(Icons.Rounded.ContentCopy, "Copy") }
    )
}
