package com.dparadox.vaultx.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dparadox.vaultx.VaultXApp
import com.dparadox.vaultx.ui.screens.EditorUriScreen
import com.dparadox.vaultx.ui.screens.PrivacyAgreeScreen
import com.dparadox.vaultx.ui.theme.LiquidGlassBackdrop
import com.dparadox.vaultx.ui.theme.UiStyle
import com.dparadox.vaultx.ui.theme.VaultXTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Text/code editor entry point for other apps ("Open with" chooser, ACTION_VIEW / ACTION_EDIT).
 * A separate exported activity (not singleTask MainActivity) so opening a file from another app
 * lands straight in the editor. Only the URI the user picked is read; saving writes back to that
 * same URI when the sender granted write access (see EditorUriScreen for the copy fallback).
 * App lock and the terms gate apply here exactly like in MainActivity/PickerActivity.
 */
class TextEditorActivity : AppCompatActivity() {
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
            Toast.makeText(this, "No file to open", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        takePersistableIfOffered(intent, uri)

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
                            null -> {}   // still reading the setting
                            false -> PrivacyAgreeScreen(
                                onAgree = { scope.launch { sl.settings.setTermsAccepted(true) } },
                                onDecline = { finish() }
                            )
                            else -> {
                                // imePadding: editor + status strip shrink above the keyboard
                                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().imePadding()) {
                                    EditorUriScreen(uri) { finish() }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Keep read/write access across restarts when the sender offered a persistable grant. */
    private fun takePersistableIfOffered(intent: Intent?, uri: Uri?) {
        if (intent == null || uri == null) return
        val offered = intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        if (offered == 0) return
        val rw = intent.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (rw != 0) runCatching { contentResolver.takePersistableUriPermission(uri, rw) }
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
