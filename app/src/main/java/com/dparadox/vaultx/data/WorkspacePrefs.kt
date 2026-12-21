package com.dparadox.vaultx.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.wsStore by preferencesDataStore("vaultx_workspace")

//  Workspace experience mode (Feature 27). Mode never hides tools or navigation.
enum class WorkspaceMode(val key: String, val label: String, val summary: String) {
    BEGINNER(
        "beginner", "Beginner",
        "Guided tips and plain explanations. Every tool is still available."
    ),
    ADVANCED(
        "advanced", "Advanced",
        "Balanced detail for regular file and APK work. Every tool is still available."
    ),
    DEVELOPER(
        "developer", "Developer",
        "Extra technical detail such as full hashes and paths. Every tool is still available."
    );

    companion object {
        fun fromKey(key: String?): WorkspaceMode =
            values().firstOrNull { it.key == key } ?: BEGINNER
    }
}

//  A real Vault X tool that can be favourited or pinned as a shortcut. Route must exist in AppRoot.
data class ToolEntry(val route: String, val title: String, val subtitle: String)

//  Fixed catalog of real, already-routed tools (Feature 30). No placeholder entries.
object ToolCatalog {
    val tools: List<ToolEntry> = listOf(
        ToolEntry("apks", "APK manager", "Apps, extract, install, clone, sign"),
        ToolEntry("operations", "APK Operations Center", "Workbench, projects, queue"),
        ToolEntry("compare", "File compare", "Hash, first difference, line diff"),
        ToolEntry("analyzer", "Storage analyzer", "Find large files"),
        ToolEntry("trash", "Recycle bin", "Restore or clear deleted files"),
        ToolEntry("cache", "Cache cleaner", "All apps, Root or Shizuku"),
        ToolEntry("media", "Media library", "Videos, music, photos"),
        ToolEntry("music", "Music player", "Play your music library"),
        ToolEntry("console", "Share console", "Live server logs"),
        ToolEntry("pdftools", "PDF tools", "Merge, split, images to PDF"),
        ToolEntry("compress", "Media compressor", "Shrink photos and videos"),
        ToolEntry("ftp", "FTP server", "Access files from your network"),
        ToolEntry("drive", "Google Drive", "Browse and sync"),
        ToolEntry("vault", "Encrypted vault", "AES private files"),
        ToolEntry("projects", "Projects", "Backup and continue working"),
        ToolEntry("globalsearch", "Global search", "Files, tools, recents"),
        ToolEntry("activity", "Activity and queue", "Status, failures, cancel, retry"),
        ToolEntry("recovery", "Recovery and backup", "Interrupted operations"),
        ToolEntry("diagnostics", "Diagnostics", "Permissions, storage, memory"),
        ToolEntry("help", "Help and guides", "Set up sharing and cloud tools"),
        ToolEntry("privacy", "Privacy", "How Vault X handles your data"),
        ToolEntry("settings", "All settings", "Domain, sharing, storage")
    )

    fun byRoute(route: String): ToolEntry? = tools.firstOrNull { it.route == route }
}

//  Fixed, safe workflow step types (Feature 29). No arbitrary commands or scripts.
enum class WorkflowStepType(
    val key: String,
    val label: String,
    val description: String,
    val targetHint: String,
    val writesFiles: Boolean
) {
    HASH_FILE(
        "hash_file", "Hash file",
        "Compute the SHA-256 hash of a file. Read only.",
        "Path of the file to hash", false
    ),
    BACKUP_FILE(
        "backup_file", "Back up file (.bak)",
        "Copy a file to a new .bak file beside it. The original is not changed.",
        "Path of the file to back up", true
    ),
    TEST_ARCHIVE(
        "test_archive", "Test archive",
        "Read every entry of a ZIP or APK to check it is not corrupted. Read only.",
        "Path of the .zip or .apk to test", false
    ),
    EXTRACT_ARCHIVE(
        "extract_archive", "Extract archive",
        "Extract a ZIP or APK into a new folder beside it. Nothing is overwritten.",
        "Path of the .zip or .apk to extract", true
    ),
    ANALYZE_APK(
        "analyze_apk", "Analyze APK",
        "Read package, version, SDK levels and signing certificate of an APK. Read only.",
        "Path of the .apk to analyze", false
    ),
    COPY_TO_FOLDER(
        "copy_to_folder", "Copy to folder",
        "Copy a file into a destination folder. Target format: source path, then a vertical bar, then destination folder.",
        "Source path | destination folder", true
    );

    companion object {
        fun fromKey(key: String?): WorkflowStepType? = values().firstOrNull { it.key == key }
    }
}

data class WorkflowStep(val type: WorkflowStepType, val target: String)

data class SavedWorkflow(
    val id: String,
    val name: String,
    val steps: List<WorkflowStep>,
    val createdAt: Long
)

//  User-saved hash baseline for the suspicious-change check (Feature 28).
data class HashBaseline(
    val path: String,
    val sha256: String,
    val sizeBytes: Long,
    val savedAt: Long
)

//
// Persistence for Features 26-30, in its own DataStore file so the existing
// Settings store is untouched. Same Flow plus suspend setter pattern as Settings.
// Ordered lists (favourites, shortcuts, recents) are stored newline-joined;
// routes never contain newlines. Workflows and baselines are stored as JSON.
//
class WorkspacePrefs(private val ctx: Context) {
    private object K {
        val mode = stringPreferencesKey("workspace_mode")
        val detailedOutput = booleanPreferencesKey("detailed_output")
        val disabledModules = stringSetPreferencesKey("disabled_modules")
        val favorites = stringPreferencesKey("favorite_tools")
        val shortcuts = stringPreferencesKey("dashboard_shortcuts")
        val recents = stringPreferencesKey("recent_tools")
        val editorFontSize = intPreferencesKey("editor_font_size")
        val editorTheme = stringPreferencesKey("editor_theme")
        val editorTabSize = intPreferencesKey("editor_tab_size")
        val fileListLayout = stringPreferencesKey("file_list_layout")
        val showHidden = booleanPreferencesKey("show_hidden_files")
        val workflows = stringPreferencesKey("saved_workflows")
        val baselines = stringPreferencesKey("hash_baselines")
    }

    private fun <T> f(k: Preferences.Key<T>, d: T): Flow<T> = ctx.wsStore.data.map { it[k] ?: d }
    private suspend fun <T> p(k: Preferences.Key<T>, v: T) { ctx.wsStore.edit { it[k] = v } }

    private fun encodeList(list: List<String>): String = list.joinToString("\n")
    private fun decodeList(raw: String): List<String> =
        raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    // ---- Feature 27: workspace mode ----
    val mode: Flow<WorkspaceMode> = ctx.wsStore.data.map { WorkspaceMode.fromKey(it[K.mode]) }
    suspend fun setMode(v: WorkspaceMode) = p(K.mode, v.key)

    //  Developer detailed output (full hashes, paths, entry counts).
    val detailedOutput = f(K.detailedOutput, false)
    suspend fun setDetailedOutput(v: Boolean) = p(K.detailedOutput, v)

    // ---- Feature 26: internal module enable state (disabled ids; default all enabled) ----
    val disabledModules = f(K.disabledModules, emptySet<String>())
    suspend fun setModuleEnabled(moduleId: String, enabled: Boolean) {
        ctx.wsStore.edit { prefs ->
            val cur = prefs[K.disabledModules] ?: emptySet()
            prefs[K.disabledModules] = if (enabled) cur - moduleId else cur + moduleId
        }
    }

    // ---- Feature 30: favourites, dashboard shortcuts, recents (ordered tool routes) ----
    val favorites: Flow<List<String>> = ctx.wsStore.data.map { decodeList(it[K.favorites] ?: "") }
    suspend fun setFavorites(routes: List<String>) =
        p(K.favorites, encodeList(routes.filter { ToolCatalog.byRoute(it) != null }))

    suspend fun toggleFavorite(route: String) {
        val cur = favorites.first()
        setFavorites(if (route in cur) cur - route else cur + route)
    }

    val dashboardShortcuts: Flow<List<String>> =
        ctx.wsStore.data.map { decodeList(it[K.shortcuts] ?: "") }
    suspend fun setDashboardShortcuts(routes: List<String>) =
        p(K.shortcuts, encodeList(routes.filter { ToolCatalog.byRoute(it) != null }))

    suspend fun toggleDashboardShortcut(route: String) {
        val cur = dashboardShortcuts.first()
        setDashboardShortcuts(if (route in cur) cur - route else cur + route)
    }

    //  Most recently used tools first, capped at 10.
    val recentTools: Flow<List<String>> = ctx.wsStore.data.map { decodeList(it[K.recents] ?: "") }

    //
    // Record that a tool was opened. Any screen can call this when it navigates
    // to a tool, for example: scope.launch { WorkspacePrefs(ctx).recordRecentTool("apks") }
    // Unknown routes are ignored so recents can never point at a missing screen.
    //
    suspend fun recordRecentTool(route: String) {
        if (ToolCatalog.byRoute(route) == null) return
        val cur = recentTools.first()
        p(K.recents, encodeList((listOf(route) + cur).distinct().take(10)))
    }

    suspend fun clearRecentTools() = p(K.recents, "")

    // ---- Feature 30: editor preferences ----
    //  Editor font size in sp, 10 to 20 (same range as the current editor menu).
    val editorFontSize = f(K.editorFontSize, 13)
    suspend fun setEditorFontSize(v: Int) = p(K.editorFontSize, v.coerceIn(10, 20))

    //  Editor colour theme key: "system", "light", "dark" or "high_contrast".
    val editorTheme = f(K.editorTheme, "system")
    suspend fun setEditorTheme(v: String) =
        p(K.editorTheme, if (v in EDITOR_THEMES) v else "system")

    //  Editor tab width in spaces: 2, 4 or 8.
    val editorTabSize = f(K.editorTabSize, 4)
    suspend fun setEditorTabSize(v: Int) = p(K.editorTabSize, if (v in listOf(2, 4, 8)) v else 4)

    // ---- Feature 30: file-list display preferences ----
    //  File list layout key: "list" or "grid".
    val fileListLayout = f(K.fileListLayout, "list")
    suspend fun setFileListLayout(v: String) = p(K.fileListLayout, if (v == "grid") "grid" else "list")

    val showHiddenFiles = f(K.showHidden, false)
    suspend fun setShowHiddenFiles(v: Boolean) = p(K.showHidden, v)

    // ---- Feature 29: saved workflows (never auto-run) ----
    val workflows: Flow<List<SavedWorkflow>> =
        ctx.wsStore.data.map { parseWorkflows(it[K.workflows] ?: "") }

    //  Insert or replace by id. Returns the saved workflow with a stable id.
    suspend fun saveWorkflow(workflow: SavedWorkflow): SavedWorkflow {
        val saved = if (workflow.id.isBlank()) {
            workflow.copy(id = "wf_" + System.currentTimeMillis())
        } else workflow
        val cur = workflows.first().filter { it.id != saved.id }
        p(K.workflows, workflowsJson(cur + saved))
        return saved
    }

    suspend fun deleteWorkflow(id: String) {
        p(K.workflows, workflowsJson(workflows.first().filter { it.id != id }))
    }

    // ---- Feature 28: hash baselines ----
    val baselines: Flow<List<HashBaseline>> =
        ctx.wsStore.data.map { parseBaselines(it[K.baselines] ?: "") }

    suspend fun saveBaseline(baseline: HashBaseline) {
        val cur = baselines.first().filter { it.path != baseline.path }
        p(K.baselines, baselinesJson(cur + baseline))
    }

    suspend fun removeBaseline(path: String) {
        p(K.baselines, baselinesJson(baselines.first().filter { it.path != path }))
    }

    companion object {
        val EDITOR_THEMES = listOf("system", "light", "dark", "high_contrast")
    }
}

//  Convenience for other screens: record a recently used tool without holding a prefs instance.
suspend fun recordRecentTool(ctx: Context, route: String) {
    WorkspacePrefs(ctx.applicationContext).recordRecentTool(route)
}

private fun workflowsJson(list: List<SavedWorkflow>): String {
    val arr = org.json.JSONArray()
    list.forEach { wf ->
        val steps = org.json.JSONArray()
        wf.steps.forEach { s ->
            steps.put(org.json.JSONObject().put("type", s.type.key).put("target", s.target))
        }
        arr.put(
            org.json.JSONObject()
                .put("id", wf.id).put("name", wf.name)
                .put("createdAt", wf.createdAt).put("steps", steps)
        )
    }
    return arr.toString()
}

private fun parseWorkflows(json: String): List<SavedWorkflow> = runCatching {
    if (json.isBlank()) return emptyList()
    val arr = org.json.JSONArray(json)
    (0 until arr.length()).mapNotNull { i ->
        val o = arr.getJSONObject(i)
        val stepsArr = o.optJSONArray("steps") ?: org.json.JSONArray()
        val steps = (0 until stepsArr.length()).mapNotNull { j ->
            val so = stepsArr.getJSONObject(j)
            val type = WorkflowStepType.fromKey(so.optString("type")) ?: return@mapNotNull null
            WorkflowStep(type, so.optString("target"))
        }
        SavedWorkflow(
            id = o.optString("id"),
            name = o.optString("name").ifBlank { "Untitled workflow" },
            steps = steps,
            createdAt = o.optLong("createdAt")
        )
    }.filter { it.id.isNotBlank() }
}.getOrDefault(emptyList())

private fun baselinesJson(list: List<HashBaseline>): String {
    val arr = org.json.JSONArray()
    list.forEach { b ->
        arr.put(
            org.json.JSONObject()
                .put("path", b.path).put("sha256", b.sha256)
                .put("size", b.sizeBytes).put("savedAt", b.savedAt)
        )
    }
    return arr.toString()
}

private fun parseBaselines(json: String): List<HashBaseline> = runCatching {
    if (json.isBlank()) return emptyList()
    val arr = org.json.JSONArray(json)
    (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        HashBaseline(
            path = o.optString("path"),
            sha256 = o.optString("sha256"),
            sizeBytes = o.optLong("size"),
            savedAt = o.optLong("savedAt")
        )
    }.filter { it.path.isNotBlank() && it.sha256.isNotBlank() }
}.getOrDefault(emptyList())
