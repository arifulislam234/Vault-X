package com.dparadox.vaultx.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Base64
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dparadox.vaultx.VaultXApp
import com.dparadox.vaultx.data.files.FileKind
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.ui.components.LocalOpenDrawer
import com.dparadox.vaultx.ui.components.MarinFace
import com.dparadox.vaultx.ui.components.MarinFaces
import com.dparadox.vaultx.ui.components.MarinHeroImage
import com.dparadox.vaultx.ui.components.VxLogoMark
import com.dparadox.vaultx.ui.screens.*
import kotlinx.coroutines.launch
import com.dparadox.vaultx.ui.theme.*
import java.io.File

/** UI state that survives process death (Android may kill the app while it is in the background). */
class MainViewModel(private val state: SavedStateHandle) : ViewModel() {
    private val _tab = mutableIntStateOf(state.get<Int>("tab") ?: 0)
    private val _media = mutableIntStateOf(state.get<Int>("mediaTab") ?: 0)
    private val _draft = mutableStateOf<List<String>?>(state.get<ArrayList<String>>("draft"))

    var tab: Int
        get() = _tab.intValue
        set(v) { _tab.intValue = v; state["tab"] = v }
    var mediaTab: Int
        get() = _media.intValue
        set(v) { _media.intValue = v; state["mediaTab"] = v }
    /** Set by a screen (Files while items are selected) to hide the floating bottom bar completely. */
    var forceHideNav by mutableStateOf(false)
    /** True while the floating bottom bar is on screen (screens use it to keep buttons clear of the bar). */
    var navShown by mutableStateOf(true)
    /** Bar hidden because the list was scrolled down; screens call showNav() when their content changes (new folder, ...). */
    var navScrolledAway by mutableStateOf(false)
    var shareDraft: List<String>?
        get() = _draft.value
        set(v) { _draft.value = v; state["draft"] = v?.let { ArrayList(it) } }
    /**
     * One-shot action for the Files tab, set by the Purple/Cyan drawer (which lives outside FilesScreen):
     * "dashboard", "recents", "search", "add", "places" or "path:<absolute path>".
     * FilesScreen consumes it and resets it to null, so the same action can be sent again.
     */
    var pendingFilesAction by mutableStateOf<String?>(null)
}

object Nav {
    private const val F = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    fun enc(s: String): String = Base64.encodeToString(s.toByteArray(), F)
    fun dec(s: String?): String = String(Base64.decode(s.orEmpty(), F))
}

fun externalOpen(ctx: Context, f: File) {
    try {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, FileOps.mime(f))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "No app can open this file", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(ctx, e.message ?: "Cannot open", Toast.LENGTH_SHORT).show()
    }
}

/** Always shows the system "Open with" list (every browser for .html, every player for .mkv / .mp4, ...). */
fun openWithChooser(ctx: Context, f: File) {
    try {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, FileOps.mime(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(view, "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "No app can open this file", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(ctx, e.message ?: "Cannot open", Toast.LENGTH_SHORT).show()
    }
}

/**
 * @param queue the whole list the file was picked from (library "All" / folder view). Images, videos and music then
 * continue through all of it; without it only the files of the same folder are used.
 */
fun openFile(ctx: Context, nav: NavController, f: File, queue: List<File>? = null) {
    val kind = FileOps.kind(f)
    ViewerQueue.files = if (queue != null && kind in setOf(FileKind.IMAGE, FileKind.VIDEO, FileKind.AUDIO)) queue.filter { FileOps.kind(it) == kind } else emptyList()
    if (f.extension.equals("zip", true)) { nav.navigate("zip/${Nav.enc(f.path)}"); return }
    if (f.extension.equals("dex", true)) { nav.navigate("dex/${Nav.enc(f.path)}"); return }
    if (f.name.equals("resources.arsc", true)) { nav.navigate("arsc/${Nav.enc(f.path)}"); return }
    // HTML: always show the system "Open with" pop-up (browser, HTML viewer, text editor ...)
    if (f.extension.lowercase() in setOf("html", "htm", "xhtml")) { openWithChooser(ctx, f); return }
    if (FileOps.kind(f) == FileKind.AUDIO) {
        val sl = (ctx.applicationContext as VaultXApp).sl
        val list = ViewerQueue.listFor(f.path) ?: FileOps.siblings(f, FileKind.AUDIO)
        sl.music.play(list, list.indexOfFirst { it.path == f.path }.coerceAtLeast(0))
        nav.navigate("music")
        return
    }
    val route = when (FileOps.kind(f)) {
        FileKind.IMAGE -> "image"; FileKind.VIDEO -> "player"
        FileKind.PDF -> "pdf"; FileKind.TEXT -> "editor"; else -> null
    }
    if (route != null) nav.navigate("$route/${Nav.enc(f.path)}") else externalOpen(ctx, f)
}

@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val main: MainViewModel = viewModel()
    val arg = listOf(navArgument("p") { type = NavType.StringType })
    // imePadding: the screen shrinks above the keyboard, so text and fields are never hidden behind it
    NavHost(nav, "main", modifier = Modifier.imePadding()) {
        composable("main") { MainScaffold(nav, main) }
        composable("settings") { SettingsScreen(nav) }
        composable("image/{p}", arg) { ImageScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("player/{p}", arg) { PlayerScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("pdf/{p}", arg) { PdfScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("editor/{p}", arg) { EditorScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("trash") { TrashScreen(nav) }
        composable("vault") { VaultScreen(nav) }
        composable("analyzer") { AnalyzerScreen(nav) }
        composable("console") { ConsoleScreen(nav, main) }
        composable("music") { MusicScreen(nav) }
        composable("help") { HelpScreen(nav) }
        composable("privacy") { PrivacyScreen(nav) }
        composable("ftp") { FtpScreen(nav) }
        composable("drive") { DriveScreen(nav) }
        composable("newlink") { NewLinkScreen(nav, main) }
        composable("media") { MediaScreen(nav, main) }
        composable("zip/{p}", arg) { ZipBrowserScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("library/{p}", arg) { LibraryScreen(Nav.dec(it.arguments?.getString("p")), nav, main) }
        composable("cache") { CacheCleanerScreen(nav) }
        composable("apks") { ApkManagerScreen(nav) }
        composable("apkcontents/{p}", arg) { ApkContentsScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("pdftools") { PdfToolsScreen(nav) }
        composable("compress") { CompressScreen(nav) }
        composable("dex/{p}", arg) { DexViewerScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("hex/{p}", arg) { HexViewerScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("compare") { FileCompareScreen(nav) }
        composable("arsc/{p}", arg) { ArscViewerScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("apktool/{p}", arg) { ApkToolScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("smali/{p}", arg) { SmaliScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("operations") { OperationsCenterScreen(nav) }
        composable("workbench/{p}", arg) { ApkWorkbenchScreen(Nav.dec(it.arguments?.getString("p")), nav) }
        composable("projects") { ProjectsScreen(nav, main) }
        composable("activity") { ActivityScreen(nav) }
        composable("globalsearch") { GlobalSearchScreen(nav, main) }
        composable("recovery") { RecoveryScreen(nav) }
        composable("diagnostics") { DiagnosticsScreen(nav) }
        composable("batch") { BatchScreen(nav) }
        composable("certmanager") { CertManagerScreen(nav) }
        composable("sqlite") { SqliteScreen(nav) }
        composable("git") { GitScreen(nav) }
        composable("advancedsearch") { AdvancedSearchScreen(nav) }
        composable("plugins") { PluginScreen(nav) }
        composable("workspacemode") { WorkspaceModeScreen(nav) }
        composable("securitycenter") { SecurityCenterScreen(nav) }
        composable("workflows") { WorkflowScreen(nav) }
        composable("customize") { CustomizeScreen(nav) }
    }
}

private data class NavTab(val label: String, val selectedIcon: ImageVector, val unselectedIcon: ImageVector)

@Composable
fun MainScaffold(nav: NavController, main: MainViewModel) {
    val tabs = listOf(
        NavTab("Files", Icons.Rounded.Folder, Icons.Outlined.Folder),
        NavTab("Cloud", Icons.Rounded.Cloud, Icons.Outlined.Cloud),
        NavTab("Share", Icons.Rounded.Share, Icons.Outlined.Share),
        NavTab("Tools", Icons.Rounded.Handyman, Icons.Outlined.Handyman)
    )
    // Picker mode (another app asked for a file): Files tab only, no bottom bar, Back cancels
    val picker = LocalPicker.current
    val tab = if (picker != null) 0 else main.tab.coerceIn(0, tabs.lastIndex)

    if (picker == null) AutoUpdateCheck()

    // Back on the home screen never closes the app straight away: buzz + ask first (no accidental close).
    // Declared before the tab screens so their own BackHandlers (folder up, clear selection) take priority.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var confirmExit by remember { mutableStateOf(false) }
    BackHandler(enabled = !confirmExit) { if (picker != null) picker.cancel() else { Feedback.exit(ctx); confirmExit = true } }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("Exit Vault X?") },
        text = { Text("Do you really want to exit?") },
        confirmButton = { TextButton({ confirmExit = false; Feedback.exit(ctx); ctx.findActivity()?.finish() }) { Text("Yes") } },
        dismissButton = { TextButton({ confirmExit = false }) { Text("Cancel") } }
    )

    // Scrolling content down hides the floating bar, scrolling back up (or reaching the top) shows it again.
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -6f) main.navScrolledAway = true
                else if (available.y > 6f) main.navScrolledAway = false
                return Offset.Zero
            }
        }
    }
    // a different tab always starts with the bar visible
    LaunchedEffect(tab) { main.navScrolledAway = false }
    // derivedStateOf: IME inset changes every animation frame; only the
    // boolean flip may recompose, not every intermediate inset value.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imeInsets = WindowInsets.ime
    val keyboardUp by remember(density, imeInsets) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }
    val barVisible = picker == null && !main.navScrolledAway && !main.forceHideNav && !keyboardUp
    SideEffect { main.navShown = barVisible }

    val style = LocalUiStyle.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Drawer actions: switch to the Files tab AND tell FilesScreen what to do there
    // (open a folder, recents, search, ...). Only switching the tab was the old bug:
    // when Files was already open, tapping Home/Download/etc. visibly did nothing.
    fun drawerFiles(action: String) {
        main.pendingFilesAction = action
        main.tab = 0
        scope.launch { drawerState.close() }
    }
    fun drawerRoute(route: String) {
        // navigate only after the drawer has closed, so the two animations don't fight
        scope.launch { drawerState.close(); nav.navigate(route) }
    }

    if (picker == null) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                HomeSidebar(
                    subtitle = when (style) {
                        UiStyle.DUAL_PANE -> "Dual-Pane"; UiStyle.MARIN -> "Marin"
                        UiStyle.CYAN_PRO -> "Cyan Pro"; UiStyle.PURPLE_DARK -> "Purple Dark"
                        else -> "File Manager · Apk Tool · MT-Manager"
                    },
                    tab = tab,
                    onFiles = { drawerFiles(it) },
                    onRoute = { drawerRoute(it) },
                    onTab = { t -> main.tab = t; scope.launch { drawerState.close() } }
                )
            }
        ) {
            CompositionLocalProvider(LocalOpenDrawer provides { scope.launch { drawerState.open() } }) {
                MainScaffoldContent(tab, connection, barVisible, tabs, nav, main)
            }
        }
        // Declared after Body so it wins over the screens' own back handlers:
        // back with the drawer open only closes the drawer (MP Manager order).
        BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    } else {
        MainScaffoldContent(tab, connection, barVisible, tabs, nav, main)
    }
}

@Composable
private fun MainScaffoldContent(
    tab: Int,
    connection: NestedScrollConnection,
    barVisible: Boolean,
    tabs: List<NavTab>,
    nav: NavController,
    main: MainViewModel
) {
    Box(Modifier.fillMaxSize()) {
        // Active screen fills behind the floating bottom bar
        Box(Modifier.fillMaxSize().nestedScroll(connection)) {
            when (tab) {
                0 -> FilesScreen(nav, main)
                1 -> CloudScreen(main, nav)
                2 -> ShareScreen(main, nav)
                else -> ToolsScreen(nav) { nav.navigate("settings") }
            }
        }

        // Floating MiniPlayer + Floating Liquid Glass Bottom Nav
        AnimatedVisibility(
            visible = barVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = VxSpace.lg, vertical = VxSpace.md),
                verticalArrangement = Arrangement.spacedBy(VxSpace.sm)
            ) {
                MiniPlayer(nav)
                VxFloatingBottomBar(
                    tabs = tabs,
                    selectedIndex = tab,
                    onSelect = { i -> if (main.tab != i) main.tab = i }
                )
            }
        }
    }
}


@Composable
private fun SidebarTitle(text: String) {
    Spacer(Modifier.height(18.dp))
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.ExtraBold)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun SidebarItem(icon: ImageVector, label: String, selected: Boolean = false, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(label, maxLines = 1) },
        icon = { Icon(icon, null) },
        selected = selected,
        onClick = onClick
    )
}

/**
 * Home sidebar (all UI styles): three titles grouping every function.
 * File Manager = file operations and places; Apk Tool = decode, rebuild,
 * sign, smali, DEX, manifest and resources; MT-Manager = dual-pane, hex,
 * editor, archive, compare and APK browsing tools. Bottom navigation is
 * unchanged; this drawer is an addition on top of it.
 */
@Composable
private fun HomeSidebar(
    subtitle: String,
    tab: Int,
    onFiles: (String) -> Unit,
    onRoute: (String) -> Unit,
    onTab: (Int) -> Unit
) {
    val root = android.os.Environment.getExternalStorageDirectory().path
    val stat = remember {
        runCatching {
            val sf = android.os.StatFs(root)
            sf.totalBytes to sf.availableBytes
        }.getOrDefault(0L to 0L)
    }
    val used = if (stat.first > 0) ((stat.first - stat.second).toFloat() / stat.first).coerceIn(0f, 1f) else 0f
    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.width(310.dp)
    ) {
        Column(
            Modifier.fillMaxHeight().verticalScrollCompat().padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (LocalUiStyle.current == UiStyle.MARIN) {
                MarinHeroImage(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(24.dp)))
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (LocalUiStyle.current == UiStyle.MARIN) MarinFace(MarinFaces.love, size = 48.dp) else VxLogoMark(size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Vault X", style = MaterialTheme.typography.titleLarge)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                }
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { used },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            Text(
                "Internal storage · " + FileOps.formatSize(stat.second) + " free of " + FileOps.formatSize(stat.first),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SidebarTitle("File Manager")
            SidebarItem(Icons.Rounded.Home, "Dashboard", tab == 0) { onFiles("dashboard") }
            SidebarItem(Icons.Rounded.Storage, "Phone storage") { onFiles("path:" + root) }
            SidebarItem(Icons.Rounded.Download, "Download") { onFiles("path:" + root + "/Download") }
            SidebarItem(Icons.Rounded.Description, "Documents") { onFiles("path:" + root + "/Documents") }
            SidebarItem(Icons.Rounded.History, "Recents") { onFiles("recents") }
            SidebarItem(Icons.Rounded.Search, "Search files") { onFiles("search") }
            SidebarItem(Icons.Rounded.Add, "New file / folder") { onFiles("add") }
            SidebarItem(Icons.Rounded.Bookmark, "Saved places") { onFiles("places") }
            SidebarItem(Icons.Rounded.Queue, "Batch processing") { onRoute("batch") }
            SidebarItem(Icons.Rounded.Search, "Advanced search & duplicates") { onRoute("advancedsearch") }
            SidebarItem(Icons.Rounded.DonutLarge, "Storage analyzer") { onRoute("analyzer") }
            SidebarItem(Icons.Rounded.DeleteOutline, "Recycle bin") { onRoute("trash") }
            SidebarItem(Icons.Rounded.PermMedia, "Media library") { onRoute("media") }
            SidebarItem(Icons.Rounded.Workspaces, "Projects") { onRoute("projects") }
            SidebarItem(Icons.Rounded.Search, "Global search") { onRoute("globalsearch") }
            SidebarItem(Icons.Rounded.History, "Activity & queue") { onRoute("activity") }
            SidebarItem(Icons.Rounded.Restore, "Recovery & backup") { onRoute("recovery") }
            SidebarItem(Icons.Rounded.Cloud, "Cloud") { onTab(1) }
            SidebarItem(Icons.Rounded.Share, "Share") { onTab(2) }

            SidebarTitle("Apk Tool")
            SidebarItem(Icons.Rounded.Android, "APK manager") { onRoute("apks") }
            SidebarItem(Icons.Rounded.Handyman, "APK Operations") { onRoute("operations") }
            SidebarItem(Icons.Rounded.Build, "Decode / rebuild / sign") { onRoute("operations") }
            SidebarItem(Icons.Rounded.Code, "Smali & DEX workbench") { onRoute("operations") }
            SidebarItem(Icons.Rounded.Description, "Manifest & resources") { onRoute("operations") }
            SidebarItem(Icons.Rounded.Shield, "Signing & certificates") { onRoute("certmanager") }
            SidebarItem(Icons.Rounded.Shield, "Security & integrity") { onRoute("securitycenter") }
            SidebarItem(Icons.Rounded.Repeat, "Workflow automation") { onRoute("workflows") }

            SidebarTitle("MT-Manager")
            SidebarItem(Icons.Rounded.GridView, "Dual-pane workspace") { onFiles("dashboard") }
            SidebarItem(Icons.Rounded.FolderZip, "Archive manager") { onFiles("path:" + root + "/Download") }
            SidebarItem(Icons.Rounded.DataObject, "Hex editor") { onRoute("advancedsearch") }
            SidebarItem(Icons.Rounded.Edit, "Text & XML editor") { onFiles("search") }
            SidebarItem(Icons.Rounded.Compare, "File & folder compare") { onRoute("compare") }
            SidebarItem(Icons.Rounded.Inventory, "APK contents browser") { onRoute("apks") }
            SidebarItem(Icons.Rounded.Terminal, "Terminal / console") { onRoute("console") }
            SidebarItem(Icons.Rounded.Storage, "SQLite explorer") { onRoute("sqlite") }
            SidebarItem(Icons.Rounded.AccountTree, "Git projects") { onRoute("git") }
            SidebarItem(Icons.Rounded.Extension, "Plugins & modules") { onRoute("plugins") }
            SidebarItem(Icons.Rounded.Category, "Workspace mode") { onRoute("workspacemode") }
            SidebarItem(Icons.Rounded.Tune, "Customize workspace") { onRoute("customize") }
            SidebarItem(Icons.Rounded.CleaningServices, "Cache cleaner") { onRoute("cache") }
            SidebarItem(Icons.Rounded.PictureAsPdf, "PDF tools") { onRoute("pdftools") }
            SidebarItem(Icons.Rounded.Compress, "Media compressor") { onRoute("compress") }
            SidebarItem(Icons.Rounded.Dns, "FTP server") { onRoute("ftp") }
            SidebarItem(Icons.Rounded.CloudQueue, "Google Drive") { onRoute("drive") }
            SidebarItem(Icons.Rounded.Lock, "Encrypted vault") { onRoute("vault") }
            SidebarItem(Icons.Rounded.MonitorHeart, "Diagnostics") { onRoute("diagnostics") }

            Spacer(Modifier.height(18.dp))
            SidebarItem(Icons.Rounded.Settings, "Settings") { onRoute("settings") }
            SidebarItem(Icons.Rounded.HelpOutline, "Help & guides") { onRoute("help") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PurpleDrawer(subtitle: String, tab: Int, onFiles: (String) -> Unit, onSettings: () -> Unit) {
    val stat = remember {
        runCatching {
            val sf = android.os.StatFs(android.os.Environment.getExternalStorageDirectory().path)
            sf.totalBytes to sf.availableBytes
        }.getOrDefault(0L to 0L)
    }
    val used = if (stat.first > 0) ((stat.first - stat.second).toFloat() / stat.first).coerceIn(0f, 1f) else 0f
    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.width(300.dp)
    ) {
        Column(
            Modifier.fillMaxHeight().verticalScrollCompat().padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (LocalUiStyle.current == UiStyle.MARIN) {
                MarinHeroImage(
                    Modifier.fillMaxWidth().height(150.dp)
                        .clip(RoundedCornerShape(24.dp))
                )
                Spacer(Modifier.height(14.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (LocalUiStyle.current == UiStyle.MARIN) {
                    MarinFace(MarinFaces.love, size = 48.dp)
                } else {
                    VxLogoMark(size = 44.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Vault X", style = MaterialTheme.typography.titleLarge)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(16.dp))
            NavigationDrawerItem(
                label = { Text("Files") },
                icon = { Icon(Icons.Rounded.Folder, null) },
                selected = tab == 0,
                onClick = { onFiles("dashboard") }
            )
            NavigationDrawerItem(
                label = { Text("Home") },
                icon = { Icon(Icons.Rounded.Home, null) },
                selected = false,
                onClick = { onFiles("path:" + android.os.Environment.getExternalStorageDirectory().path) }
            )
            NavigationDrawerItem(
                label = { Text("Recents") },
                icon = { Icon(Icons.Rounded.History, null) },
                selected = false,
                onClick = { onFiles("recents") }
            )
            NavigationDrawerItem(
                label = { Text("Settings") },
                icon = { Icon(Icons.Rounded.Settings, null) },
                selected = false,
                onClick = onSettings
            )
            Spacer(Modifier.height(14.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Star, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Favorites", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onFiles("path:" + android.os.Environment.getExternalStorageDirectory().path + "/Download") }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Download, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp)); Text("Download", style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onFiles("path:" + android.os.Environment.getExternalStorageDirectory().path + "/Documents") }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp)); Text("Documents", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("Devices", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text("Internal storage", style = MaterialTheme.typography.bodyLarge)
            Text(
                "${FileOps.formatSize(stat.first - stat.second)} / ${FileOps.formatSize(stat.first)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { used },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
        }
    }
}


@Composable
private fun CyanDrawer(onFiles: (String) -> Unit, onNetwork: () -> Unit, onSettings: () -> Unit, onClose: () -> Unit) {
    val stat = remember {
        runCatching {
            val sf = android.os.StatFs(android.os.Environment.getExternalStorageDirectory().path)
            sf.totalBytes to sf.availableBytes
        }.getOrDefault(0L to 0L)
    }
    val used = if (stat.first > 0) ((stat.first - stat.second).toFloat() / stat.first).coerceIn(0f, 1f) else 0f
    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.width(310.dp)
    ) {
        Column(
            Modifier.fillMaxHeight().verticalScrollCompat().padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        VxLogoMark(size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Vault X", style = MaterialTheme.typography.titleLarge)
                            Text("Cyan Pro  ›", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { used },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                    Text(
                        "${FileOps.formatSize(stat.second)} free of ${FileOps.formatSize(stat.first)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CyanQuickAction(Icons.Rounded.Search, "Find files", Modifier.weight(1f)) { onFiles("search") }
                CyanQuickAction(Icons.Rounded.Add, "Add", Modifier.weight(1f)) { onFiles("add") }
                CyanQuickAction(Icons.Rounded.Home, "Start folder", Modifier.weight(1f)) { onFiles("path:" + android.os.Environment.getExternalStorageDirectory().path) }
            }
            Spacer(Modifier.height(18.dp))
            Text("PLACES", style = VxOverline, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CyanPlace(Icons.Rounded.Storage, "Phone storage", "/storage/emulated/0") { onFiles("path:" + android.os.Environment.getExternalStorageDirectory().path) }
            CyanPlace(Icons.Rounded.Shield, "Whole device", "From the top folder, /") { onFiles("path:/") }
            CyanPlace(Icons.Rounded.Language, "Network", "Share and cloud tools") { onNetwork() }
            Spacer(Modifier.height(14.dp))
            Text("SAVED PLACES", style = VxOverline, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CyanPlace(Icons.Rounded.Bookmark, "Download", "/storage/emulated/0/Download") { onFiles("path:" + android.os.Environment.getExternalStorageDirectory().path + "/Download") }
            CyanPlace(Icons.Rounded.Edit, "Manage saved places", "Favorites") { onFiles("places") }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CyanQuickAction(Icons.Rounded.Settings, "Settings", Modifier.weight(1f), onSettings)
                CyanQuickAction(Icons.Rounded.Close, "Close", Modifier.weight(1f), onClose)
            }
        }
    }
}

@Composable
private fun CyanQuickAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.height(76.dp)
    ) {
        Column(
            Modifier.fillMaxSize().padding(8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun CyanPlace(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier =
    this.then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))

@Composable
private fun VxFloatingBottomBar(
    tabs: List<NavTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val style = LocalUiStyle.current
    val alt = style != UiStyle.MAIN
    val barShape = RoundedCornerShape(when (style) {
        UiStyle.DUAL_PANE -> 12.dp
        UiStyle.CYAN_PRO -> 18.dp
        UiStyle.PURPLE_DARK -> 24.dp
        UiStyle.MARIN -> 30.dp
        UiStyle.MAIN -> VxRadius.Hero
    })
    val pillShape = RoundedCornerShape(when (style) {
        UiStyle.DUAL_PANE -> 10.dp
        UiStyle.CYAN_PRO -> 14.dp
        UiStyle.PURPLE_DARK -> 18.dp
        UiStyle.MARIN -> 24.dp
        UiStyle.MAIN -> VxRadius.Tile
    })
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .then(if (alt) Modifier else Modifier.shadow(16.dp, barShape, ambientColor = Color(0x301B2A5C), spotColor = Color(0x301B2A5C)))
            .liquidGlassSurface(shape = barShape, elevated = true)
            .padding(VxSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VxSpace.xs)
    ) {
        tabs.forEachIndexed { index, item ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(if (selected) 1.9f else 1f)
                    .fillMaxHeight()
                    .animateContentSize(spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium))
                    .clip(pillShape)
                    .then(
                        if (selected) Modifier.background(
                            Brush.linearGradient(
                                when (style) {
                                    UiStyle.DUAL_PANE -> listOf(Color(0xFF8FBCFF), Color(0xFF2F6BDB))
                                    UiStyle.CYAN_PRO -> listOf(Color(0xFF38E1FF), Color(0xFF0FB5D8))
                                    UiStyle.PURPLE_DARK -> listOf(Color(0xFFD8CCFF), Color(0xFFB79CFF))
                                    UiStyle.MARIN -> listOf(Color(0xFFFF8FB6), Color(0xFFE91E7A))
                                    UiStyle.MAIN -> listOf(VxColor.PrimaryGlow, VxColor.Primary)
                                }
                            )
                        ) else Modifier
                    )
                    .clickable { onSelect(index) }
                    .semantics {
                        this.selected = selected
                        contentDescription = item.label
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = VxSpace.sm)
                ) {
                    if (style == UiStyle.MARIN) {
                        MarinFace(
                            res = when {
                                !selected -> MarinFaces.sleepy
                                index == 0 -> MarinFaces.happy
                                index == 1 -> MarinFaces.love
                                index == 2 -> MarinFaces.wink
                                else -> MarinFaces.excited
                            },
                            size = if (selected) 34.dp else 30.dp,
                            grayscale = !selected
                        )
                    } else Icon(
                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = item.label,
                        tint = if (selected) (when (style) {
                            UiStyle.DUAL_PANE -> Color.White
                            UiStyle.CYAN_PRO -> Color(0xFF032630)
                            UiStyle.PURPLE_DARK -> Color(0xFF2B1B4D)
                            UiStyle.MARIN -> Color.White
                            UiStyle.MAIN -> Color.White
                        }) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                    if (selected) {
                        Spacer(Modifier.width(VxSpace.sm))
                        Text(
                            item.label,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                            color = when (style) {
                                UiStyle.DUAL_PANE -> Color.White
                            UiStyle.CYAN_PRO -> Color(0xFF032630)
                                UiStyle.PURPLE_DARK -> Color(0xFF2B1B4D)
                                UiStyle.MARIN -> Color.White
                            UiStyle.MAIN -> Color.White
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
