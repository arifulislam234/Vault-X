@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.ui.components.*
import com.dparadox.vaultx.ui.theme.VxColor
import com.dparadox.vaultx.ui.theme.VxSpace

private val privacySections: List<Pair<String, String>> = listOf(
    "Your files stay yours" to
        "Vault X is a file manager with share links, an optional Google Drive browser, an FTP server and an encrypted vault. It needs all-files access to show, move, copy, delete and search the files on your device. " +
        "The app has no server of its own, no account of its own, no ads and no analytics. The developer never receives your files or your usage.",
    "What leaves your device" to
        "Only what you choose. When you create a share link, the selected files are served from your phone through a tunnel service (for example Cloudflare, or an SSH tunnel provider). " +
        "Anyone who has the link can open those files until you stop sharing. " +
        "If you connect Google Drive, Vault X talks directly to Google with your own OAuth client; the tokens are stored encrypted on this phone. If you set up your own domain, Vault X calls the Cloudflare API with your API token to publish and remove the link addresses. " +
        "The FTP server (off by default) makes your files reachable on your local network with the username and password you set, and is not encrypted. " +
        "If the update check is on, Vault X asks GitHub for the list of Vault X releases; no files or personal data are sent.",
    "What is stored on your device" to
        "Settings, encrypted Google Drive sign-in tokens, share-link settings, favorites, recycle bin entries and vault entries are stored in the app's private storage. " +
        "Secret-vault files are encrypted on the device. If a crash happens, a crash report is saved locally and is only shown to you; it is shared only if you copy and send it yourself. " +
        "Database backups you export contain file names and local paths, and go only where you save or share the backup file yourself.",
    "Permissions" to
        "All-files access (manage your storage), network (Google Drive, sharing, FTP, update check), notifications (progress, music controls), foreground services (sharing, FTP, compression, music), biometric (optional app lock).",
    "Terms of use" to
        "Vault X is provided free of charge, as is, without warranty of any kind. You use it at your own risk. " +
        "You are responsible for the files you move, delete, upload or share, and for following the law and the terms of any service you connect (for example Google Drive). " +
        "Deleting, moving or backing up files can fail or be interrupted: keep your own copies of anything important. " +
        "If you clear the app's data or uninstall it, the vault keys and the local databases can be lost, and encrypted vault files cannot then be recovered. " +
        "Do not use Vault X to store or share content that is illegal or that you do not have the right to share. " +
        "The developer is not liable for lost data, lost access, or anything that happens through links you share.",
    "Changes" to
        "These terms may change with app updates. You can read them again any time in Settings → Help & about → Privacy policy & terms."
)

private data class PromiseItem(val icon: ImageVector, val colors: Pair<Color, Color>, val title: String, val body: String)

private val quickPromises = listOf(
    PromiseItem(Icons.Rounded.PhoneAndroid, VxColor.CatDocs, "Your files stay yours", "Vault X reads phone storage only to show and move your files. Nothing is sent to us."),
    PromiseItem(Icons.AutoMirrored.Rounded.Send, VxColor.CatFolders, "You choose what leaves", "Files leave only through a share link, Drive or FTP connection that you start yourself."),
    PromiseItem(Icons.Rounded.Link, VxColor.CatApks, "Links are served by your phone", "Shared files leave through your tunnel or Wi-Fi. Stop a link and it is gone."),
    PromiseItem(Icons.Rounded.Shield, VxColor.CatVideos, "No ads, no tracking", "No analytics, no ad IDs. Crash logs stay on the device unless you send them.")
)

@Composable
private fun PrivacyText(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        privacySections.forEach { (title, body) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Shown on first launch (and after the terms are reset). Nothing else in the app opens until the user agrees. */
@Composable
fun PrivacyAgreeScreen(onAgree: () -> Unit, onDecline: () -> Unit) {
    var showFull by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VxSpace.xl, vertical = VxSpace.lg),
            verticalArrangement = Arrangement.spacedBy(VxSpace.lg)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VxSpace.md)) {
                VxLogoMark(size = 48.dp)
                Column {
                    Text("Vault X", style = MaterialTheme.typography.titleLarge)
                    Text("Your Files. Your Cloud. Your Control.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Privacy & terms", style = MaterialTheme.typography.headlineMedium)
                Text("Four short promises before you start.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            VxCard(Modifier.fillMaxWidth(), padding = VxSpace.lg) {
                Column(verticalArrangement = Arrangement.spacedBy(VxSpace.lg)) {
                    quickPromises.forEach { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(VxSpace.md), verticalAlignment = Alignment.Top) {
                            VxBadge(icon = item.icon, lightColor = item.colors.first, baseColor = item.colors.second, size = 44.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall)
                                Text(item.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            TextButton(onClick = { showFull = !showFull }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(if (showFull) "Hide full privacy policy & terms" else "Read full privacy policy & terms")
            }

            if (showFull) {
                VxCard(Modifier.fillMaxWidth(), padding = VxSpace.lg) {
                    PrivacyText()
                }
            }
        }

        Column(
            Modifier.fillMaxWidth().padding(horizontal = VxSpace.xl, vertical = VxSpace.md),
            verticalArrangement = Arrangement.spacedBy(VxSpace.sm),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "By continuing you accept the privacy policy and terms of use. You can read them again in Settings → About.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            VxPrimaryButton(
                text = "I agree",
                icon = Icons.Rounded.Check,
                onClick = onAgree,
                modifier = Modifier.fillMaxWidth()
            )
            TextButton(onDecline, Modifier.fillMaxWidth()) {
                Text("Decline and exit", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Read-only copy reachable from Settings. */
@Composable
fun PrivacyScreen(nav: NavController) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text("Privacy & terms") },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(VxSpace.lg)) {
            VxCard(Modifier.fillMaxWidth()) {
                PrivacyText()
            }
            Spacer(Modifier.height(VxSpace.xxl))
        }
    }
}
