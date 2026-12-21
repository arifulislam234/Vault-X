package com.dparadox.vaultx.ui

import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.dparadox.vaultx.VaultXApp
import com.dparadox.vaultx.ui.screens.PrivacyAgreeScreen
import com.dparadox.vaultx.ui.theme.LiquidGlassBackdrop
import com.dparadox.vaultx.ui.theme.UiStyle
import com.dparadox.vaultx.ui.theme.VaultXTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * File picker for other apps. Handles ACTION_GET_CONTENT and ACTION_OPEN_DOCUMENT and shows the normal Vault X
 * screens (home, folders, Images / Videos / Audio ...) instead of the system picker. Tapping a file hands it back as a
 * content:// URI (FileProvider) with read permission. A separate activity (not MainActivity, which is singleTask) so the
 * result always reaches the app that asked.
 */
class PickerActivity : AppCompatActivity() {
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

        val multiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(intent.type)
        val session = PickerSession(multiple, types, { deliver(it, multiple) }, { cancelPick() })

        setContent {
            val mode by sl.settings.theme.collectAsState("system")
            val liquidGlass by sl.settings.liquidGlass.collectAsState(true)
            val uiStyle by sl.settings.uiStyle.collectAsState("main")
            val style = UiStyle.fromKey(uiStyle)
            val glassOn = liquidGlass
            VaultXTheme(mode, liquidGlass, style) {
                LiquidGlassBackdrop(enabled = glassOn) {
                    Surface(Modifier.fillMaxSize(), color = if (glassOn) Color.Transparent else MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        val accepted by sl.settings.termsAccepted.collectAsState(null)
                        val scope = rememberCoroutineScope()
                        if (locked) LockScreen { authenticate() } else when (accepted) {
                            null -> {}
                            false -> PrivacyAgreeScreen(
                                onAgree = { scope.launch { sl.settings.setTermsAccepted(true) } },
                                onDecline = { cancelPick() }
                            )
                            else -> CompositionLocalProvider(LocalPicker provides session) { PermissionGate { AppRoot() } }
                        }
                    }
                }
            }
        }
    }

    private fun cancelPick() { setResult(RESULT_CANCELED); finish() }

    private fun deliver(files: List<File>, multiple: Boolean) {
        // Never hand another app a URI into Vault X's own private storage (tokens, vault keys).
        val privateRoot = filesDir.parentFile?.canonicalPath
        val picked = (if (multiple) files.take(500) else files.take(1)).filter { f ->
            val c = runCatching { f.canonicalPath }.getOrDefault(f.path)
            (privateRoot == null || (c != privateRoot && !c.startsWith(privateRoot + "/"))) &&
                !c.startsWith("/data/data/") && !c.startsWith("/data/user/")
        }
        val uris = runCatching { picked.map { FileProvider.getUriForFile(this, "$packageName.fileprovider", it) } }.getOrNull()
        if (uris.isNullOrEmpty()) {
            Toast.makeText(this, "Could not share this file", Toast.LENGTH_SHORT).show()
            return
        }
        val clip = ClipData.newUri(contentResolver, "Vault X", uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        val result = Intent().apply {
            data = uris.first()
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        setResult(RESULT_OK, result)
        finish()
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
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Vault X").setAllowedAuthenticators(allowed).build())
    }
}
