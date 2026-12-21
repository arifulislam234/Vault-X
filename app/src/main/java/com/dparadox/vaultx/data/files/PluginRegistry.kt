package com.dparadox.vaultx.data.files

import android.os.Build

//
// One built-in Vault X module (Feature 26).
//
// This registry describes internal modules only. There is no plugin file
// format, no marketplace and no way to load or run downloaded code: a future
// internal tool is added by shipping it inside the app and adding one entry
// here, with the permissions it uses declared up front.
//
data class VxModule(
    val id: String,
    val name: String,
    val description: String,
    //  Internal module version, bumped when the built-in module changes.
    val version: String,
    //  Android permissions this module actually uses, short names as in the manifest.
    val permissions: List<String>,
    //  Lowest Android API level the module supports.
    val minApi: Int,
    //  Highest Android API level the module is tested on, or null for no upper limit.
    val maxApi: Int?,
    val category: String,
    //  Existing navigation route for the module screen, or null when it has no single screen.
    val route: String?,
    //  Core modules are always on; the toggle is locked for them.
    val core: Boolean = false
) {
    fun isCompatible(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= minApi && (maxApi == null || sdkInt <= maxApi)

    fun compatibilityLabel(sdkInt: Int = Build.VERSION.SDK_INT): String {
        val range = if (maxApi == null) "API $minApi and above" else "API $minApi to $maxApi"
        return if (isCompatible(sdkInt)) "$range · compatible with this device (API $sdkInt)"
        else "$range · not compatible with this device (API $sdkInt)"
    }
}

//
// Safe internal module registry (Feature 26).
//
// Enable and disable state is persisted by WorkspacePrefs (disabled module ids).
// A disabled module is marked as disabled and cannot be opened from the module
// screen. Core modules cannot be disabled at all. Disabling a module here is a
// preference record: it does not remove navigation entries or block core file
// features elsewhere in the app, and the UI says so plainly.
//
object PluginRegistry {
    private const val STORAGE = "MANAGE_EXTERNAL_STORAGE"
    private const val INTERNET = "INTERNET"

    val modules: List<VxModule> = listOf(
        VxModule(
            id = "file_manager",
            name = "File manager",
            description = "Browse, copy, move, rename and delete files and folders.",
            version = "1.0",
            permissions = listOf(STORAGE),
            minApi = 26, maxApi = null,
            category = "Core", route = "main", core = true
        ),
        VxModule(
            id = "apk_workbench",
            name = "APK workbench",
            description = "Inspect your own APKs: overview, manifest, DEX, smali, signatures and build.",
            version = "1.0",
            permissions = listOf(STORAGE),
            minApi = 26, maxApi = null,
            category = "APK", route = "operations"
        ),
        VxModule(
            id = "apk_manager",
            name = "APK manager",
            description = "Installed apps, extract, install, clone and sign APKs.",
            version = "1.0",
            permissions = listOf(STORAGE, "QUERY_ALL_PACKAGES", "REQUEST_INSTALL_PACKAGES", "REQUEST_DELETE_PACKAGES"),
            minApi = 26, maxApi = null,
            category = "APK", route = "apks"
        ),
        VxModule(
            id = "archive_tools",
            name = "Archive tools",
            description = "Browse, test, extract and create ZIP and other archives.",
            version = "1.0",
            permissions = listOf(STORAGE),
            minApi = 26, maxApi = null,
            category = "Files", route = null
        ),
        VxModule(
            id = "pdf_tools",
            name = "PDF tools",
            description = "Merge, split and convert images to PDF.",
            version = "1.0",
            permissions = listOf(STORAGE),
            minApi = 26, maxApi = null,
            category = "Documents", route = "pdftools"
        ),
        VxModule(
            id = "media_compressor",
            name = "Media compressor",
            description = "Shrink photos and videos on the device.",
            version = "1.0",
            permissions = listOf(STORAGE),
            minApi = 26, maxApi = null,
            category = "Media", route = "compress"
        ),
        VxModule(
            id = "encrypted_vault",
            name = "Encrypted vault",
            description = "AES-encrypted private files, unlocked with biometric or device PIN.",
            version = "1.0",
            permissions = listOf(STORAGE, "USE_BIOMETRIC"),
            minApi = 26, maxApi = null,
            category = "Security", route = "vault"
        ),
        VxModule(
            id = "ftp_server",
            name = "FTP server",
            description = "Access this phone's files from your local network over FTP.",
            version = "1.0",
            permissions = listOf(STORAGE, INTERNET, "ACCESS_WIFI_STATE", "FOREGROUND_SERVICE"),
            minApi = 26, maxApi = null,
            category = "Network", route = "ftp"
        ),
        VxModule(
            id = "google_drive",
            name = "Google Drive",
            description = "Browse and sync your own Google Drive account.",
            version = "1.0",
            permissions = listOf(INTERNET, "ACCESS_NETWORK_STATE"),
            minApi = 26, maxApi = null,
            category = "Cloud", route = "drive"
        ),
        VxModule(
            id = "share_tunnel",
            name = "Share and tunnel",
            description = "Share files with a link through the built-in server and tunnel.",
            version = "1.0",
            permissions = listOf(STORAGE, INTERNET, "ACCESS_NETWORK_STATE", "FOREGROUND_SERVICE"),
            minApi = 26, maxApi = null,
            category = "Network", route = "console"
        ),
        VxModule(
            id = "cache_cleaner",
            name = "Cache cleaner",
            description = "Clear app caches with Root or Shizuku access.",
            version = "1.0",
            permissions = listOf(STORAGE, "QUERY_ALL_PACKAGES", "PACKAGE_USAGE_STATS"),
            minApi = 26, maxApi = null,
            category = "Files", route = "cache"
        ),
        VxModule(
            id = "storage_analyzer",
            name = "Storage analyzer",
            description = "Find the large files using your storage.",
            version = "1.0",
            permissions = listOf(STORAGE),
            minApi = 26, maxApi = null,
            category = "Files", route = "analyzer"
        ),
        VxModule(
            id = "projects_backup",
            name = "Projects and backup",
            description = "Decoded and smali projects, backups, recovery and diagnostics.",
            version = "1.0",
            permissions = listOf(STORAGE),
            minApi = 26, maxApi = null,
            category = "Workspace", route = "projects"
        ),
        VxModule(
            id = "media_player",
            name = "Media player",
            description = "Play music and videos from your library.",
            version = "1.0",
            permissions = listOf(STORAGE, "FOREGROUND_SERVICE_MEDIA_PLAYBACK"),
            minApi = 26, maxApi = null,
            category = "Media", route = "music"
        )
    )

    fun byId(id: String): VxModule? = modules.firstOrNull { it.id == id }

    //  True when the module is core or its id is not in the persisted disabled set.
    fun isEnabled(module: VxModule, disabledIds: Set<String>): Boolean =
        module.core || module.id !in disabledIds

    fun isEnabled(moduleId: String, disabledIds: Set<String>): Boolean {
        val module = byId(moduleId) ?: return false
        return isEnabled(module, disabledIds)
    }
}
