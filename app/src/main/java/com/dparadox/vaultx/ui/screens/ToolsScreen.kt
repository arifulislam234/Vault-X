package com.dparadox.vaultx.ui.screens

import com.dparadox.vaultx.ui.components.VxSwitch

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.VaultXApp
import com.dparadox.vaultx.ui.components.*
import com.dparadox.vaultx.ui.theme.VxColor
import com.dparadox.vaultx.ui.theme.heroForeground
import com.dparadox.vaultx.ui.theme.VxOverline
import com.dparadox.vaultx.ui.theme.VxSpace
import kotlinx.coroutines.launch

/**
 * Tools tab as a Tools Hub: every existing utility kept exactly once
 * (plus the hero Analyze / Recycle bin shortcuts), grouped by purpose —
 * APK, file, code, archive/media, cloud & share, security, project tools.
 */
@Composable
fun ToolsScreen(nav: NavController, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val s = remember { (ctx.applicationContext as VaultXApp).sl.settings }
    val scope = rememberCoroutineScope()
    val lock by s.appLock.collectAsState(false)
    val theme by s.theme.collectAsState("system")
    val themeOpts = listOf("system" to "System", "light" to "Light", "dark" to "Dark", "amoled" to "AMOLED")
    val themeIdx = themeOpts.indexOfFirst { it.first == theme }.coerceAtLeast(0)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        VxTopAppBar(onSettings = onOpenSettings)

        Column(Modifier.padding(horizontal = VxSpace.screen), verticalArrangement = Arrangement.spacedBy(VxSpace.md)) {
            val heroFg = heroForeground()
            VxHeroCard {
                Text("TOOLS HUB", style = VxOverline, color = heroFg.copy(alpha = 0.78f))
                Spacer(Modifier.height(4.dp))
                Text("Every tool, organized", style = MaterialTheme.typography.headlineMedium, color = heroFg)
                Text(
                    "APK workbench, file tools, projects and security — grouped by purpose",
                    style = MaterialTheme.typography.bodyMedium,
                    color = heroFg.copy(alpha = 0.78f)
                )
                Spacer(Modifier.height(VxSpace.lg))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                    VxHeroSolidButton(
                        text = "Analyze",
                        icon = Icons.Rounded.DonutLarge,
                        onClick = { nav.navigate("analyzer") },
                        modifier = Modifier.weight(1f)
                    )
                    VxHeroGlassButton(
                        text = "Recycle bin",
                        icon = Icons.Rounded.DeleteOutline,
                        onClick = { nav.navigate("trash") },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            VxSectionLabel("APK Tools")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.md)) {
                ToolTile(Icons.Rounded.Android, VxColor.CatApks, "APK manager", "Apps, extract, install", Modifier.weight(1f)) { nav.navigate("apks") }
                ToolTile(Icons.Rounded.Handyman, VxColor.CatApks, "APK Operations", "Workbench, projects, queue", Modifier.weight(1f)) { nav.navigate("operations") }
            }
            VxCard(padding = VxSpace.xs) {
                VxListRow(Icons.Rounded.Compare, "File compare", "Hash, first difference, line diff", tint = VxColor.CatDocs.second, onClick = { nav.navigate("compare") })
            }

            VxSectionLabel("File Tools")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.md)) {
                ToolTile(Icons.Rounded.DonutLarge, VxColor.CatVideos, "Storage analyzer", "Find large files", Modifier.weight(1f)) { nav.navigate("analyzer") }
                ToolTile(Icons.Rounded.DeleteOutline, VxColor.CatImages, "Recycle bin", "Restore or clear", Modifier.weight(1f)) { nav.navigate("trash") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.md)) {
                ToolTile(Icons.Rounded.CleaningServices, VxColor.CatApks, "Cache cleaner", "All apps · Root / Shizuku", Modifier.weight(1f)) { nav.navigate("cache") }
                ToolTile(Icons.Rounded.PermMedia, VxColor.CatAudio, "Media library", "Videos, music, photos", Modifier.weight(1f)) { nav.navigate("media") }
            }

            VxCard(padding = VxSpace.xs) {
                VxListRow(Icons.Rounded.Queue, "Batch processing", "Rename, copy, extract, analyze", tint = VxColor.CatDownloads.second, onClick = { nav.navigate("batch") })
                VxListRow(Icons.Rounded.Search, "Advanced search", "Content, duplicates, archives", tint = VxColor.CatDocs.second, onClick = { nav.navigate("advancedsearch") })
            }

            VxSectionLabel("Code Tools")
            VxCard(padding = VxSpace.xs) {
                VxListRow(Icons.Rounded.Terminal, "Terminal / console", "Commands, history, server logs", tint = VxColor.CatDownloads.second, onClick = { nav.navigate("console") })
            }

            VxCard(padding = VxSpace.xs) {
                VxListRow(Icons.Rounded.Storage, "SQLite explorer", "Tables, read-only queries, CSV", tint = VxColor.CatDocs.second, onClick = { nav.navigate("sqlite") })
                VxListRow(Icons.Rounded.AccountTree, "Git projects", "Status, history, changes", tint = VxColor.CatFolders.second, onClick = { nav.navigate("git") })
            }

            VxSectionLabel("Archive & Media")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.md)) {
                ToolTile(Icons.Rounded.PictureAsPdf, VxColor.CatDocs, "PDF tools", "Merge, split, images to PDF", Modifier.weight(1f)) { nav.navigate("pdftools") }
                ToolTile(Icons.Rounded.Compress, VxColor.CatVideos, "Media compressor", "Shrink photos and videos", Modifier.weight(1f)) { nav.navigate("compress") }
            }

            VxSectionLabel("Cloud & Share")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.md)) {
                ToolTile(Icons.Rounded.Dns, VxColor.CatDocs, "FTP server", "Access from network", Modifier.weight(1f)) { nav.navigate("ftp") }
                ToolTile(Icons.Rounded.CloudQueue, VxColor.CatApks, "Google Drive", "Browse & sync", Modifier.weight(1f)) { nav.navigate("drive") }
            }

            VxSectionLabel("Security")
            VxCard(padding = VxSpace.xs) {
                VxListRow(
                    icon = Icons.Rounded.Lock,
                    title = "Encrypted vault",
                    supporting = "AES private files",
                    tint = VxColor.CatFolders.second,
                    onClick = { nav.navigate("vault") }
                )
                VxListRow(
                    icon = Icons.Rounded.Fingerprint,
                    title = "App lock",
                    supporting = if (lock) "On · biometric or device PIN" else "Off",
                    tint = VxColor.CatImages.second,
                    onClick = { scope.launch { s.setAppLock(!lock) } },
                    trailing = { VxSwitch(lock, { v -> scope.launch { s.setAppLock(v) } }) }
                )
            }

            VxCard(padding = VxSpace.xs) {
                VxListRow(Icons.Rounded.Shield, "Security & integrity", "Hashes, certificates, baselines", tint = VxColor.CatFolders.second, onClick = { nav.navigate("securitycenter") })
                VxListRow(Icons.Rounded.Lock, "Signing & certificates", "Keystore and APK fingerprints", tint = VxColor.CatImages.second, onClick = { nav.navigate("certmanager") })
            }

            VxSectionLabel("Appearance")
            VxCard {
                Text("Theme", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(VxSpace.sm))
                VxSegmentedPill(
                    options = themeOpts.map { it.second },
                    selectedIndex = themeIdx,
                    onSelect = { i -> scope.launch { s.setTheme(themeOpts[i].first) } }
                )
            }

            VxSectionLabel("Workspace")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.md)) {
                ToolTile(Icons.Rounded.Workspaces, VxColor.CatFolders, "Projects", "Backup & continue", Modifier.weight(1f)) { nav.navigate("projects") }
                ToolTile(Icons.Rounded.Search, VxColor.CatDocs, "Global search", "Files, tools, recents", Modifier.weight(1f)) { nav.navigate("globalsearch") }
            }
            VxCard(padding = VxSpace.xs) {
                VxListRow(Icons.Rounded.History, "Activity & queue", "Status, failures, cancel, retry", tint = VxColor.CatDownloads.second, onClick = { nav.navigate("activity") })
                VxListRow(Icons.Rounded.Restore, "Recovery & backup", "Interrupted operations", tint = VxColor.CatFolders.second, onClick = { nav.navigate("recovery") })
                VxListRow(Icons.Rounded.MonitorHeart, "Diagnostics", "Permissions, storage, memory", tint = VxColor.CatImages.second, onClick = { nav.navigate("diagnostics") })
            }

            VxCard(padding = VxSpace.xs) {
                VxListRow(Icons.Rounded.Extension, "Plugins & modules", "Built-in modules, permissions", tint = VxColor.CatApks.second, onClick = { nav.navigate("plugins") })
                VxListRow(Icons.Rounded.Category, "Workspace mode", "Beginner, Advanced, Developer", tint = VxColor.CatFolders.second, onClick = { nav.navigate("workspacemode") })
                VxListRow(Icons.Rounded.Repeat, "Workflow automation", "Saved steps, run with confirm", tint = VxColor.CatDownloads.second, onClick = { nav.navigate("workflows") })
                VxListRow(Icons.Rounded.Tune, "Customize workspace", "Favorites, shortcuts, editor", tint = VxColor.CatDocs.second, onClick = { nav.navigate("customize") })
            }

            VxSectionLabel("More")
            VxCard(padding = VxSpace.xs) {
                VxListRow(Icons.AutoMirrored.Rounded.HelpOutline, "Help & guides", "Set up sharing and cloud tools", tint = VxColor.CatAudio.second, onClick = { nav.navigate("help") })
                VxListRow(Icons.Rounded.Tune, "All settings", "Domain, sharing, storage", tint = VxColor.Primary, onClick = onOpenSettings)
            }

            Spacer(Modifier.height(120.dp))
        }
    }
}

@Composable
private fun ToolTile(
    icon: ImageVector,
    colors: Pair<Color, Color>,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    VxCard(modifier = modifier, onClick = onClick, padding = VxSpace.lg) {
        VxBadge(icon = icon, lightColor = colors.first, baseColor = colors.second, size = 46.dp)
        Spacer(Modifier.height(VxSpace.md))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
