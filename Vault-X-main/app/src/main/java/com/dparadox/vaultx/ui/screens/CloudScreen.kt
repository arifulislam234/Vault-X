package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.ui.MainViewModel
import com.dparadox.vaultx.ui.components.VxBadge
import com.dparadox.vaultx.ui.components.VxCard
import com.dparadox.vaultx.ui.components.VxHeroCard
import com.dparadox.vaultx.ui.components.VxHeroGlassButton
import com.dparadox.vaultx.ui.components.VxHeroSolidButton
import com.dparadox.vaultx.ui.components.VxListRow
import com.dparadox.vaultx.ui.components.VxSectionLabel
import com.dparadox.vaultx.ui.components.VxTopAppBar
import com.dparadox.vaultx.ui.theme.VxColor
import com.dparadox.vaultx.ui.theme.VxOverline
import com.dparadox.vaultx.ui.theme.VxSpace
import com.dparadox.vaultx.ui.theme.heroForeground

/** Cloud tab: hub for Google Drive, the FTP server, share links and the secret vault. */
@Composable
fun CloudScreen(main: MainViewModel, nav: NavController) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        VxTopAppBar(onSettings = { nav.navigate("settings") })

        Column(
            Modifier.padding(horizontal = VxSpace.screen),
            verticalArrangement = Arrangement.spacedBy(VxSpace.md)
        ) {
            val heroFg = heroForeground()
            VxHeroCard {
                Text("CLOUD & NETWORK", style = VxOverline, color = heroFg.copy(alpha = 0.78f))
                Spacer(Modifier.height(4.dp))
                Text("Your files, everywhere", style = MaterialTheme.typography.headlineMedium, color = heroFg)
                Text(
                    "Browse Google Drive, serve files over FTP, or share a link from this phone",
                    style = MaterialTheme.typography.bodyMedium,
                    color = heroFg.copy(alpha = 0.78f)
                )
                Spacer(Modifier.height(VxSpace.lg))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.sm)) {
                    VxHeroSolidButton(
                        text = "Google Drive",
                        icon = Icons.Rounded.CloudQueue,
                        onClick = { nav.navigate("drive") },
                        modifier = Modifier.weight(1f)
                    )
                    VxHeroGlassButton(
                        text = "FTP server",
                        icon = Icons.Rounded.Dns,
                        onClick = { nav.navigate("ftp") },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            VxSectionLabel("Cloud services")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VxSpace.md)) {
                CloudTile(
                    Icons.Rounded.CloudQueue, VxColor.CatApks,
                    "Google Drive", "Browse & sync", Modifier.weight(1f)
                ) { nav.navigate("drive") }
                CloudTile(
                    Icons.Rounded.Dns, VxColor.CatDocs,
                    "FTP server", "Access from network", Modifier.weight(1f)
                ) { nav.navigate("ftp") }
            }

            VxSectionLabel("Sharing & privacy")
            VxCard(padding = VxSpace.xs) {
                VxListRow(
                    icon = Icons.Rounded.Link,
                    title = "Share links",
                    supporting = "Create and manage links served by this phone",
                    tint = VxColor.CatDownloads.second,
                    onClick = { main.tab = 2 }
                )
                VxListRow(
                    icon = Icons.Rounded.Lock,
                    title = "Secret vault",
                    supporting = "AES private files",
                    tint = VxColor.CatFolders.second,
                    onClick = { nav.navigate("vault") }
                )
            }

            Spacer(Modifier.height(120.dp))
        }
    }
}

@Composable
private fun CloudTile(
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
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
