package com.dparadox.vaultx.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import com.dparadox.vaultx.VaultXApp
import com.dparadox.vaultx.data.files.ApkInspect
import com.dparadox.vaultx.data.files.ApkManager
import com.dparadox.vaultx.data.files.ApkTools
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.ui.components.MarinFace
import com.dparadox.vaultx.ui.components.MarinFaces
import com.dparadox.vaultx.ui.screens.ApkContentsView
import com.dparadox.vaultx.ui.screens.BundleInstallDialog
import com.dparadox.vaultx.ui.screens.CloneApkDialog
import com.dparadox.vaultx.ui.screens.CloneSource
import com.dparadox.vaultx.ui.screens.DowngradeApkDialog
import com.dparadox.vaultx.ui.screens.MergeApkDialog
import com.dparadox.vaultx.ui.screens.PrivacyAgreeScreen
import com.dparadox.vaultx.ui.theme.LiquidGlassBackdrop
import com.dparadox.vaultx.ui.theme.LocalUiStyle
import com.dparadox.vaultx.ui.theme.UiStyle
import com.dparadox.vaultx.ui.theme.VaultXTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File

/**
 * VaultX Installer — powered by Shizuku.
 *
 * Registered in the manifest for .apk / .apks / .apkm / .xapk VIEW intents, so
 * Vault X appears in the system "Open with" chooser when an APK or split
 * bundle is opened from another app. Shows the app, then Install (Shizuku /
 * Root), system installer, Downgrade (when older), Merge (bundles), Clone.
 * content:// URIs are copied to the cache first; the original is never changed.
 * App lock and the terms gate apply exactly like in MainActivity.
 */
class InstallerActivity : AppCompatActivity() {
    private var locked by mutableStateOf(false)
    private var prompting = false
    private var lockEnabled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sl = (application as VaultXApp).sl
        lockEnabled = runBlocking { sl.settings.appLock.first() }
        locked = lockEnabled
        if (lockEnabled) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        lifecycleScope.launch { sl.settings.privMode.collect { com.dparadox.vaultx.data.files.PrivilegedAccess.mode = it } }
        lifecycleScope.launch { sl.settings.appLock.collect { lockEnabled = it; if (!it) locked = false } }

        val uri: Uri? = intent?.data
        if (uri == null) {
            Toast.makeText(this, "No APK file to install", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            val mode by sl.settings.theme.collectAsState("system")
            val liquidGlass by sl.settings.liquidGlass.collectAsState(true)
            val uiStyle by sl.settings.uiStyle.collectAsState("main")
            val style = UiStyle.fromKey(uiStyle)
            VaultXTheme(mode, liquidGlass, style) {
                LiquidGlassBackdrop(enabled = liquidGlass) {
                    Surface(
                        Modifier.fillMaxSize(),
                        color = if (liquidGlass) Color.Transparent else MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground
                    ) {
                        val accepted by sl.settings.termsAccepted.collectAsState(null)
                        val scope = rememberCoroutineScope()
                        if (locked) LockScreen { authenticate() } else when (accepted) {
                            null -> {}
                            false -> PrivacyAgreeScreen(
                                onAgree = { scope.launch { sl.settings.setTermsAccepted(true) } },
                                onDecline = { finish() }
                            )
                            else -> InstallerScreen(uri) { finish() }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() { super.onStop(); if (lockEnabled) locked = true }
    override fun onResume() { super.onResume(); if (locked && !prompting) authenticate() }

    private fun authenticate() {
        if (prompting) return
        val allowed = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(this, "No screen lock / biometric set up; app lock skipped", Toast.LENGTH_LONG).show()
            locked = false; return
        }
        prompting = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { prompting = false; locked = false }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { prompting = false }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Vault X").setAllowedAuthenticators(allowed).build()
        )
    }
}

/** Copies the incoming URI to a real file (cache) so pm / merge / clone can read it. */
private suspend fun materialize(ctx: android.content.Context, uri: Uri): File = withContext(Dispatchers.IO) {
    // Always copy into private cache first: a file on shared storage could be swapped
    // by another app between inspection and install (TOCTOU).
    var name = "installer.apk"
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
        }
    }
    if (name == "installer.apk") {
        uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.contains('.') }?.let { name = it }
    }
    val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_")
    val dir = File(ctx.cacheDir, "installer").apply { mkdirs() }
    val out = File(dir, java.util.UUID.randomUUID().toString().take(8) + "_" + safe)
    val input = ctx.contentResolver.openInputStream(uri) ?: error("Cannot open this file")
    input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
    check(out.isFile && out.length() > 0) { "The file could not be read" }
    out
}

@Composable
private fun InstallerScreen(uri: Uri, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember(uri) { mutableStateOf<File?>(null) }
    var info by remember(uri) { mutableStateOf<ApkInspect?>(null) }
    var installedCode by remember(uri) { mutableStateOf<Long?>(null) }
    var installedName by remember(uri) { mutableStateOf<String?>(null) }
    var loadError by remember(uri) { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showMerge by remember { mutableStateOf(false) }
    var showBundle by remember { mutableStateOf(false) }
    var showDowngrade by remember { mutableStateOf(false) }
    var showClone by remember { mutableStateOf(false) }
    var showContents by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        runCatching {
            val f = materialize(ctx, uri)
            file = f
            val i = ApkTools.inspectFile(ctx, f)
            info = i
            i.pkg?.let { pkg ->
                val pm = ctx.packageManager
                runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull()?.let { p ->
                    installedName = p.versionName
                    installedCode = if (android.os.Build.VERSION.SDK_INT >= 28) p.longVersionCode
                                    else @Suppress("DEPRECATION") p.versionCode.toLong()
                }
            }
        }.onFailure { loadError = it.message ?: "Could not read this file" }
    }

    val f = file
    val i = info
    val older = i != null && installedCode != null && i.versionCode < (installedCode ?: 0L)
    val backend = ApkTools.backendLabel()

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (LocalUiStyle.current == UiStyle.MARIN) {
                MarinFace(
                    when {
                        result != null -> MarinFaces.happy
                        error != null || loadError != null -> MarinFaces.upset
                        else -> MarinFaces.excited
                    },
                    size = 48.dp
                )
                Spacer(Modifier.width(12.dp))
            }
            Column {
                Text("VaultX Installer", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "powered by Shizuku",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(24.dp))

        when {
            loadError != null -> Text(loadError!!, color = MaterialTheme.colorScheme.error)
            f == null || i == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Reading APK…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                val icon by produceState<ImageBitmap?>(null, f.path) {
                    value = withContext(Dispatchers.IO) {
                        ApkManager.iconOfFile(ctx, f)?.toBitmap(160, 160)?.asImageBitmap()
                    }
                }
                val bmp = icon
                if (bmp != null) Image(bmp, null, Modifier.size(88.dp))
                else Icon(Icons.Rounded.Android, null, Modifier.size(88.dp),
                    tint = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(16.dp))
                Text(i.label, style = MaterialTheme.typography.titleLarge)
                Text(
                    (i.pkg ?: f.name) +
                        "\nv${i.versionName.ifBlank { "?" }} (${i.versionCode}) · ${FileOps.formatSize(i.size)}" +
                        (if (i.bundle) " · split bundle (.${f.extension.lowercase()})" else "") +
                        when {
                            installedCode == null -> "\nNot installed yet"
                            older -> "\nInstalled: v${installedName ?: "?"} ($installedCode) — this file is OLDER"
                            i.versionCode == installedCode -> "\nInstalled: same version (reinstall)"
                            else -> "\nInstalled: v${installedName ?: "?"} ($installedCode) — update available"
                        } +
                        "\n${f.name}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (backend == null && progress == null && result == null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Shizuku is not running or Vault X has no permission yet — " +
                            "start Shizuku for silent install, downgrade and split install. " +
                            "The system installer still works for a single APK.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(24.dp))

                when {
                    result != null -> {
                        Text(result!!)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onClose, Modifier.fillMaxWidth()) { Text("Done") }
                    }
                    progress != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text(progress!!, Modifier.padding(start = 16.dp))
                    }
                    else -> {
                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.heightIn(max = 220.dp)
                                    .verticalScroll(rememberScrollState()))
                            Spacer(Modifier.height(12.dp))
                        }
                        Button(
                            onClick = {
                                if (i.bundle) {
                                    showBundle = true
                                } else {
                                    error = null
                                    progress = "Starting…"
                                    scope.launch {
                                        runCatching { ApkTools.installSingle(f) { progress = it } }
                                            .onSuccess { result = it }
                                            .onFailure { error = it.message ?: "Install failed" }
                                        progress = null
                                    }
                                }
                            },
                            Modifier.fillMaxWidth()
                        ) {
                            Text(
                                when {
                                    i.bundle -> "Install splits (Shizuku)"
                                    installedCode == null -> "Install (Shizuku)"
                                    older -> "Install anyway (Shizuku)"
                                    else -> "Install / update (Shizuku)"
                                }
                            )
                        }
                        if (!i.bundle) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { ApkManager.install(ctx, f)?.let { error = it } },
                                Modifier.fillMaxWidth()
                            ) { Text("Install with system installer") }
                        }
                        if (older && !i.bundle) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton({ showDowngrade = true }, Modifier.fillMaxWidth()) {
                                Text("Downgrade (keep data)")
                            }
                        }
                        if (i.bundle) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton({ showMerge = true }, Modifier.fillMaxWidth()) {
                                Text("Merge to APK")
                            }
                        }
                        if (!i.bundle) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton({ showClone = true }, Modifier.fillMaxWidth()) {
                                Text("Clone app")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton({ showContents = true }, Modifier.fillMaxWidth()) {
                            Text("View APK contents")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onClose, Modifier.fillMaxWidth()) { Text("Cancel") }
                    }
                }
            }
        }
    }

    if (showContents && f != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showContents = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                ApkContentsView(f) { showContents = false }
            }
        }
    }
    if (showMerge && f != null) MergeApkDialog(f) { showMerge = false }
    if (showBundle && f != null) BundleInstallDialog(f, onDismiss = { showBundle = false }) {
        result = "Installed ${f.name}."
    }
    if (showDowngrade && f != null) DowngradeApkDialog(f, onDismiss = { showDowngrade = false }) {
        result = "Downgrade done."
    }
    if (showClone && f != null && i != null)
        CloneApkDialog(CloneSource(f, false, i.label, i.pkg)) { showClone = false }
}
