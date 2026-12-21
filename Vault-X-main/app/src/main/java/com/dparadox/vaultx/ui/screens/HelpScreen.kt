@file:OptIn(ExperimentalMaterial3Api::class)

package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.navigation.NavController

private val sections: List<Pair<String, String>> = listOf(
    "Getting started" to """
• On first launch allow "All files access" (a file manager needs it) and notifications.
• Bottom tabs: Files, Cloud (Drive and FTP), Share and Tools (analyzer, recycle bin, media library, APK manager, vault, cache cleaner). Settings opens from the gear on the Files home screen.
• Optional: Settings → Security → App lock asks for fingerprint / PIN / pattern every time you open the app.
""",
    "Files" to """
• The home screen shows storage, quick access (Images, Videos, Audio), categories (APK, Documents and your own shortcuts via Add), favorites and recent files.
• Tap a folder to open it, long-press an item to select. Select several items to Copy, Cut, Delete, Share link, Compress or use More (Select all, Send via other apps, Rename, Properties, Favorite, Extract).
• Top bar: search, list/grid view, sort and show hidden files. Use + to create a folder or file, and Paste to place copied items.
• Thumbnails: photos and videos show a preview, APK files show the app icon, music shows its cover, PDF shows page 1.
• Delete moves items to the Recycle bin (Settings sets auto-clean). Restore or delete forever from the bin.
• Archives: Compress creates ZIP, 7Z or TAR.GZ. Tap an archive → Extract here (ZIP, 7Z, TAR, TAR.GZ, GZ). RAR is not supported.
""",
    "Photos, videos, music, PDF, text" to """
• Images: swipe left/right for the next image in the folder, pinch or double-tap to zoom, tap to hide the bars.
• Videos: previous / next play the other videos in the same folder; the gear menu has speed and subtitles. Playback resumes where you stopped.
• Music: opens a player with cover art; a mini bar above the tabs keeps control while you browse, and music continues in the background (stop it from the bar or the notification).
• PDF: scroll, night mode, go to page. Text/code: edit, find & replace, save.
""",
    "Google Drive" to """
• Drive (Files home screen → Drive, or Tools): sign in through your browser with your own Google OAuth client — the app shows the steps to create one, and no Google Play services are needed.
• Browse your Drive folders, open and edit files, download them to this phone, upload files from this phone, create folders, rename, and move items to the Drive trash or restore them.
• Several Google accounts can be connected; switch between them in Drive. Sign-in tokens are stored encrypted on this phone.
""",
    "FTP (access from network)" to """
• Tools → FTP server (Access from network) starts an FTP server on this phone. Connect from a computer or another app on the same Wi-Fi with the address, username and password shown.
• Options: random password, custom port, show hidden files, and read-only (no upload, delete or rename).
• FTP is not encrypted: use it only on a network you trust (home Wi-Fi or your own hotspot) and stop the service when you are done.
""",
    "Share files (public link)" to """
1. Share tab → New link (or select files in Files and tap the share icon).
2. Turn "Public tunnel" on for a link that works from anywhere, or off for your Wi-Fi only.
3. Optional protection: password only, or username + password. Visitors see a sign-in page. Three wrong tries disable the link.
4. Choose the expiry (10 minutes to 4 hours, or custom), then pick files and folders inside Vault X. Tap a folder to open it, use the checkbox to select. The selected names are shown, selected rows are highlighted.
5. Tap Create. The card shows the local and public URL, time left, traffic, who is online, pause/resume, logs (export to a file) and delete.
• Tunnel: cloudflared is tried first; if the phone cannot resolve DNS, the app automatically uses an SSH tunnel (localhost.run, then serveo.net). Free serveo links show a browser warning page first (tap Continue).
• Keep links alive in the background: allow unrestricted battery use when the Share tab asks. On Realme / Oppo / Xiaomi also enable Auto-start and Background activity in App settings. Links reconnect automatically after a network drop (the URL may change).
• Tunnel console (Share tab): a mini terminal for testing. Choose files with "Share files…" and the button shows their names; "Go live with selection" creates a real link.
""",
    "Tools" to """
• Cache cleaner (Tools): with Root or Shizuku on, it shows the total cache of all apps, cleans them in the background and lists how much each app had and how much was freed.
• Storage analyzer: largest files and folders, duplicates, empty folders, junk. Delete moves to the bin.
• Secret vault: import files, they are encrypted (AES-256-GCM) in the app's private storage. Open or export them later. Delete the originals yourself.
• Themes: Material You, light, dark, AMOLED.
""",
    "Troubleshooting" to """
• Screens reset after returning from the background: update to the latest build; the app now restores your tab and folder.
• Share link works on Wi-Fi but not publicly: look at the status on the link card, or run SSH live in the Tunnel console and copy the log.
• Drive sign-in does not finish: check the OAuth client details you entered, then try again — the browser must be allowed to open the vaultx://drive link back into the app.
• FTP will not connect: both devices must be on the same Wi-Fi (or the phone hotspot), the service must be running, and the port, username and password must match exactly.
""",
    "About" to """
Developer: D.Paradox
Source & updates: github.com/paradox1905006/Vault-X
Vault X is free and open source (GPL-3.0), with no ads and no tracking.
"""
)

@Composable
fun HelpScreen(nav: NavController) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("How to use Vault X") },
            navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, "Back") } })
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(sections) { (title, body) ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Text(body.trim(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
