@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import com.dparadox.vaultx.data.files.ApkFile
import com.dparadox.vaultx.data.files.ApkManager
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.InstalledApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

@Composable
private fun AppIcon(key: Any, load: () -> android.graphics.drawable.Drawable?) {
    val icon by produceState<ImageBitmap?>(null, key) {
        value = withContext(Dispatchers.IO) { load()?.toBitmap(96, 96)?.asImageBitmap() }
    }
    val bmp = icon
    if (bmp != null) Image(bmp, null, Modifier.size(44.dp))
    else Icon(Icons.Rounded.Android, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.outline)
}

/** Tools → APK manager: installed apps and the APK files on the storage. */
@Composable
fun ApkManagerScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf("name") }          // name | size | date
    var sortMenu by remember { mutableStateOf(false) }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var installed by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var files by remember { mutableStateOf<List<ApkFile>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmUninstall by remember { mutableStateOf<InstalledApp?>(null) }
    var cloneSource by remember { mutableStateOf<CloneSource?>(null) }
    var signTarget by remember { mutableStateOf<java.io.File?>(null) }
    val snack = remember { SnackbarHostState() }

    // also refreshes the list after coming back from the uninstall / install screen
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { installed = ApkManager.listInstalled(ctx) } }
    LaunchedEffect(tab) { if (tab == 1 && files == null) files = ApkManager.scanApkFiles(ctx) }

    fun say(msg: String) { scope.launch { snack.showSnackbar(msg) } }

    val q = query.trim()
    val apps = installed.orEmpty()
        .filter { (showSystem || !it.system) && (q.isEmpty() || it.label.contains(q, true) || it.pkg.contains(q, true)) }
        .let { l ->
            when (sort) {
                "size" -> l.sortedByDescending { it.size }
                "date" -> l.sortedByDescending { it.installTime }
                else -> l.sortedBy { it.label.lowercase() }
            }
        }
    val apks = files.orEmpty()
        .filter { q.isEmpty() || it.label.contains(q, true) || it.file.name.contains(q, true) }
        .let { l ->
            when (sort) {
                "size" -> l.sortedByDescending { it.size }
                "date" -> l.sortedByDescending { it.modified }
                else -> l.sortedBy { it.label.lowercase() }
            }
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search") }, modifier = Modifier.fillMaxWidth())
                    else Text("APK manager")
                },
                navigationIcon = { IconButton({ if (searching) { searching = false; query = "" } else nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") } },
                actions = {
                    IconButton({ searching = !searching; if (!searching) query = "" }) { Icon(Icons.Rounded.Search, "Search") }
                    Box {
                        IconButton({ sortMenu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Sort") }
                        DropdownMenu(sortMenu, { sortMenu = false }) {
                            listOf("name" to "Name", "size" to "Size", "date" to if (tab == 0) "Install date" else "Modified").forEach { (k, label) ->
                                DropdownMenuItem(text = { Text(if (sort == k) "✓ $label" else label) }, onClick = { sort = k; sortMenu = false })
                            }
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            TabRow(tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Installed (${apps.size})") })
                Tab(tab == 1, { tab = 1 }, text = { Text("APK files" + if (files != null) " (${apks.size})" else "") })
            }
            if (tab == 0) FilterChip(showSystem, { showSystem = !showSystem }, label = { Text("Show system apps") }, modifier = Modifier.padding(12.dp, 8.dp))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (tab == 0) {
                when {
                    installed == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    apps.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("No apps found", color = MaterialTheme.colorScheme.outline) }
                    else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(apps, key = { it.pkg }) { a ->
                            var menu by remember { mutableStateOf(false) }
                            ListItem(
                                leadingContent = { AppIcon(a.pkg) { ApkManager.iconOf(ctx, a.pkg) } },
                                headlineContent = { Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Text(
                                        "v${a.versionName.ifBlank { "?" }} (${a.versionCode}) · ${FileOps.formatSize(a.size)}${if (a.split) " · split" else ""}\n" +
                                            "Installed ${dateFmt.format(Date(a.installTime))}\n${a.pkg}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                trailingContent = {
                                    Box {
                                        IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Actions") }
                                        DropdownMenu(menu, { menu = false }) {
                                            DropdownMenuItem(text = { Text("App info") }, onClick = { menu = false; ApkManager.appInfo(ctx, a.pkg) })
                                            DropdownMenuItem(text = { Text(if (a.split) "Extract APKs (.apks bundle)" else "Extract APK") }, onClick = {
                                                menu = false; busy = true
                                                scope.launch {
                                                    runCatching { ApkManager.extract(a, ApkManager.backupDir()) }
                                                        .onSuccess { say("Saved ${it.name} in Download/VaultX_APKs") }
                                                        .onFailure { say("Failed: ${it.message}") }
                                                    busy = false
                                                }
                                            })
                                            DropdownMenuItem(text = { Text("Share APK") }, onClick = {
                                                menu = false; busy = true
                                                scope.launch {
                                                    runCatching { ApkManager.shareCopy(ctx, a) }
                                                        .onSuccess { ApkManager.share(ctx, it) }
                                                        .onFailure { say("Failed: ${it.message}") }
                                                    busy = false
                                                }
                                            })
                                            DropdownMenuItem(text = { Text("Clone app") }, onClick = {
                                                menu = false
                                                cloneSource = CloneSource(java.io.File(a.apkPaths.first()), a.split, a.label, a.pkg)
                                            })
                                            if (!a.system) DropdownMenuItem(text = { Text("Uninstall", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; confirmUninstall = a })
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            } else {
                when {
                    files == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(); Spacer(Modifier.height(8.dp)); Text("Looking for APK files…", color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    apks.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("No APK files found", color = MaterialTheme.colorScheme.outline) }
                    else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(apks, key = { it.file.path }) { a ->
                            var menu by remember { mutableStateOf(false) }
                            ListItem(
                                leadingContent = { AppIcon(a.file.path) { ApkManager.iconOfFile(ctx, a.file) } },
                                headlineContent = { Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Text(
                                        (if (a.pkg != null) "v${a.versionName.ifBlank { "?" }} (${a.versionCode}) · " else "Unreadable APK · ") +
                                            "${FileOps.formatSize(a.size)} · ${dateFmt.format(Date(a.modified))}\n" +
                                            (a.installedVersion?.let { "Installed: v$it\n" } ?: "") + a.file.parent,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                trailingContent = {
                                    Box {
                                        IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Actions") }
                                        DropdownMenu(menu, { menu = false }) {
                                            if (a.pkg != null) DropdownMenuItem(text = { Text(if (a.installedVersion != null) "Install / update" else "Install") }, onClick = {
                                                menu = false
                                                ApkManager.install(ctx, a.file)?.let { say(it) }
                                            })
                                            DropdownMenuItem(text = { Text("Clone app") }, onClick = {
                                                menu = false
                                                cloneSource = CloneSource(a.file, false, a.label, a.pkg)
                                            })
                                            DropdownMenuItem(text = { Text("Sign APK") }, onClick = { menu = false; signTarget = a.file })
                                            DropdownMenuItem(text = { Text("Share APK") }, onClick = { menu = false; runCatching { ApkManager.share(ctx, a.file) }.onFailure { say("Failed: ${it.message}") } })
                                            if (a.installedVersion != null && a.pkg != null) DropdownMenuItem(text = { Text("App info") }, onClick = { menu = false; ApkManager.appInfo(ctx, a.pkg) })
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    cloneSource?.let { src -> CloneApkDialog(src) { cloneSource = null } }
    signTarget?.let { f -> SignApkDialog(f) { signTarget = null } }

    confirmUninstall?.let { a ->
        AlertDialog(
            onDismissRequest = { confirmUninstall = null },
            title = { Text("Uninstall ${a.label}?") },
            text = { Text("Android will ask you to confirm. The app and its data are removed from this phone.") },
            confirmButton = { TextButton({ confirmUninstall = null; ApkManager.uninstall(ctx, a.pkg) }) { Text("Uninstall") } },
            dismissButton = { TextButton({ confirmUninstall = null }) { Text("Cancel") } }
        )
    }
}
