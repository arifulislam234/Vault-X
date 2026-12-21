@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.dparadox.vaultx.ui.screens

import com.dparadox.vaultx.ui.components.VxSwitch

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dparadox.vaultx.VaultXApp
import com.dparadox.vaultx.ui.components.MarinFace
import com.dparadox.vaultx.ui.components.MarinFaces
import com.dparadox.vaultx.ui.components.MarinToggle
import kotlinx.coroutines.launch

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    val alt = com.dparadox.vaultx.ui.theme.LocalUiStyle.current != com.dparadox.vaultx.ui.theme.UiStyle.MAIN
    if (alt) {
        Row(
            Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val (icon, rawTint) = sectionIcon(title)
            // Pastel tints read well on dark; deepen them on light appearances.
            val tint = if (com.dparadox.vaultx.ui.theme.LocalVxDark.current) rawTint
                else androidx.compose.ui.graphics.lerp(rawTint, Color.Black, 0.42f)
            if (com.dparadox.vaultx.ui.theme.LocalUiStyle.current == com.dparadox.vaultx.ui.theme.UiStyle.MARIN) {
                MarinFace(MarinFaces.forLabel(title), size = 40.dp)
            } else {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) { Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)) }
            }
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    } else {
        com.dparadox.vaultx.ui.components.VxSectionLabel(title)
    }
    com.dparadox.vaultx.ui.components.VxCard(Modifier.fillMaxWidth()) { Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }
}

private fun sectionIcon(title: String): Pair<androidx.compose.ui.graphics.vector.ImageVector, Color> = when {
    title.contains("Theme") || title.contains("UI") ->
        Icons.Rounded.Palette to Color(0xFFCDBDFF)
    title.contains("domain", true) || title.contains("Share") ->
        Icons.Rounded.Language to Color(0xFF8FE3C0)
    title.contains("Recycle") ->
        Icons.Rounded.Delete to Color(0xFFFFB4AB)
    title.contains("System") || title.contains("Security") ->
        Icons.Rounded.Shield to Color(0xFFF2B8D8)
    title.contains("picker", true) ->
        Icons.Rounded.FolderOpen to Color(0xFFFFE08F)
    title.contains("update", true) ->
        Icons.Rounded.SystemUpdate to Color(0xFF9FD8FF)
    else ->
        Icons.Rounded.Info to Color(0xFFB9B0CC)
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (com.dparadox.vaultx.ui.theme.LocalUiStyle.current == com.dparadox.vaultx.ui.theme.UiStyle.MARIN) {
            MarinFace(if (checked) MarinFaces.happy else MarinFaces.upset, size = 36.dp, grayscale = !checked)
            Spacer(Modifier.width(10.dp))
        }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (com.dparadox.vaultx.ui.theme.LocalUiStyle.current == com.dparadox.vaultx.ui.theme.UiStyle.MARIN) {
            MarinToggle(checked, onChange)
        } else {
            VxSwitch(checked, onChange)
        }
    }
}

@Composable
fun SettingsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val sl = remember { (ctx.applicationContext as VaultXApp).sl }
    val s = sl.settings
    val scope = rememberCoroutineScope()

    val theme by s.theme.collectAsState("system")
    val liquidGlass by s.liquidGlass.collectAsState(true)
    val uiStyleKey by s.uiStyle.collectAsState("main")
    val tunnelProto by s.tunnelProtocol.collectAsState("http2")
    val savedDomain by s.cfDomain.collectAsState("")
    val savedCfToken by s.cfTunnelToken.collectAsState("")
    val savedCfApi by s.cfApiToken.collectAsState("")
    var domainText by remember(savedDomain) { mutableStateOf(savedDomain) }
    var cfTokenText by remember(savedCfToken) { mutableStateOf(savedCfToken) }
    var cfApiText by remember(savedCfApi) { mutableStateOf(savedCfApi) }
    val savedCfPath by s.cfPath.collectAsState("")
    var cf by remember(savedCfPath) { mutableStateOf(savedCfPath) }
    val domainCfg = com.dparadox.vaultx.share.DomainConfig.parse(domainText, cfTokenText, cfApiText)
    val trashDays by s.trashDays.collectAsState(30)
    val lock by s.appLock.collectAsState(false)

    fun openUrl(u: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }
    val versionName = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty() }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Back") }
            Column {
                Text("Settings", style = MaterialTheme.typography.headlineSmall)
                Text("Appearance, sharing, security and storage", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Section("UI Style") {
            Text(
                "Choose the whole-app look. The app restarts after you pick a style, and every screen opens in the new UI. Light / Dark / AMOLED and Liquid Glass below work in every style. All features stay the same.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            com.dparadox.vaultx.ui.theme.UiStyle.values().forEach { style ->
                val selected = uiStyleKey == style.key
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        .clickable(enabled = !selected) {
                            scope.launch {
                                s.setUiStyle(style.key)
                                Toast.makeText(ctx, "Restarting in ${style.label}…", Toast.LENGTH_SHORT).show()
                                kotlinx.coroutines.delay(350)
                                ctx.findActivity()?.recreate()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = selected, onClick = null)
                    if (uiStyleKey == "marin" || style == com.dparadox.vaultx.ui.theme.UiStyle.MARIN) {
                        Spacer(Modifier.width(4.dp))
                        MarinFace(
                            MarinFaces.forLabel(style.label),
                            size = 40.dp,
                            grayscale = !selected
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(style.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            style.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected) Text("Current", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        Section("Theme") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("system" to "System", "light" to "Light", "dark" to "Dark", "amoled" to "AMOLED").forEach { (k, l) ->
                    FilterChip(theme == k, { scope.launch { s.setTheme(k) } }, { Text(l) })
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column {
                SwitchRow("Liquid Glass animation", liquidGlass) { scope.launch { s.setLiquidGlass(it) } }
                Text("Animated frosted glass surfaces and ambient light across the app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Section("Custom domain (Cloudflare)") {
            Text(
                "Optional. With a domain on Cloudflare, share links look like https://random.yourdomain.com and stay stable. " +
                    "Without it, “Free temporary” links (random trycloudflare.com address) are used. You choose per link when you create it.",
                style = MaterialTheme.typography.bodySmall
            )
            Text("One-time setup", style = MaterialTheme.typography.labelLarge)
            Text("1. Cloudflare dashboard → Zero Trust → Networks → Tunnels → Create a tunnel (Cloudflared). Copy the token (or the whole install command) into “Tunnel token” below. You do not need to install anything or add public hostnames; Vault X manages them.", style = MaterialTheme.typography.bodySmall)
            Text("2. Cloudflare DNS for your domain → add a record: Type CNAME, Name *, Target = the value shown below, Proxy status ON.", style = MaterialTheme.typography.bodySmall)
            Text("3. My Profile → API Tokens → Create Token → Custom: permission Account · Cloudflare Tunnel · Edit. Paste it into “API token”.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(domainText, { domainText = it }, label = { Text("Domain (example.com)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                cfTokenText, { cfTokenText = it }, label = { Text("Tunnel token") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                cfApiText, { cfApiText = it }, label = { Text("API token (Tunnel · Edit)") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
            )
            if (domainCfg != null) {
                Text("DNS record to add: CNAME  *  →  ${domainCfg.cnameTarget}  (proxied)", style = MaterialTheme.typography.bodySmall)
            } else if (domainText.isNotBlank() || cfTokenText.isNotBlank()) {
                Text("Fill in a valid domain, the tunnel token and the API token.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({
                    scope.launch {
                        s.setCfDomain(com.dparadox.vaultx.share.DomainConfig.cleanDomain(domainText))
                        s.setCfTunnelToken(com.dparadox.vaultx.share.DomainConfig.extractToken(cfTokenText) ?: cfTokenText)
                        s.setCfApiToken(cfApiText)
                        Toast.makeText(ctx, "Saved", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Save") }
                OutlinedButton({
                    val cfg = domainCfg
                    if (cfg == null) { Toast.makeText(ctx, "Fill in the domain and both tokens first", Toast.LENGTH_LONG).show() }
                    else scope.launch {
                        val r = runCatching { com.dparadox.vaultx.share.CloudflareApi.tunnelInfo(okhttp3.OkHttpClient(), cfg) }
                        Toast.makeText(ctx, r.fold({ "Tunnel found: $it" }, { e -> "Check failed: ${e.message}" }), Toast.LENGTH_LONG).show()
                    }
                }) { Text("Test") }
                if (savedDomain.isNotBlank()) {
                    TextButton({
                        scope.launch { s.setCfDomain(""); s.setCfTunnelToken(""); s.setCfApiToken("") }
                    }) { Text("Remove") }
                }
            }
        }

        Section("Share / Cloudflare") {
            Text("Tunnel protocol", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("http2", "quic", "auto").forEach { pr ->
                    FilterChip(tunnelProto == pr, { scope.launch { s.setTunnelProtocol(pr) } }, label = { Text(pr) })
                }
            }
            Text(
                "http2 is the safe default. quic is often faster and steadier on mobile networks; if new links stop opening, switch back to http2. Applies to links created after the change.",
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedTextField(cf, { cf = it }, label = { Text("cloudflared path (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Leave empty to use the binary bundled as libcloudflared.so (see README).") })
            OutlinedButton({ scope.launch { s.setCfPath(cf); Toast.makeText(ctx, "Saved", Toast.LENGTH_SHORT).show() } }) { Text("Save") }
        }

        Section("Recycle bin auto-cleanup") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(7 to "7 days", 15 to "15 days", 30 to "30 days", 0 to "Never").forEach { (d, l) ->
                    FilterChip(trashDays == d, { scope.launch { s.setTrashDays(d) } }, { Text(l) })
                }
            }
            OutlinedButton({ nav.navigate("trash") }) { Text("Open recycle bin") }
        }

        Section("System file access (Root / Shizuku)") {
            val priv by s.privMode.collectAsState("off")
            var privTick by remember { mutableIntStateOf(0) }
            val pa = com.dparadox.vaultx.data.files.PrivilegedAccess
            val status by produceState("Checking…", priv, privTick) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    when (priv) {
                        "root" -> if (pa.rootAvailable()) "Root: granted" else "Root: not available or denied. Grant Vault X in your root manager, then tap Check again."
                        "shizuku" -> when {
                            !pa.shizukuInstalled(ctx.packageManager, ctx.packageName) -> "Shizuku app is not installed."
                            !pa.shizukuRunning() -> "Shizuku is installed but not running. Start it (Wireless debugging or root), then tap Check again."
                            !pa.shizukuGranted() -> "Shizuku is running. Permission for Vault X is not granted yet — tap Grant."
                            else -> "Shizuku: granted"
                        }
                        else -> "Off — Android/data and Android/obb stay hidden, like in any normal app."
                    }
                }
            }
            Text(
                "Android 11+ hides Android/data and Android/obb from every normal app. With Root or Shizuku, Vault X can list, open, copy, " +
                    "rename and delete files there (a Android/data shortcut appears on the Files screen). Only turn this on if you know what you are changing.",
                style = MaterialTheme.typography.bodySmall
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(priv == "off", { scope.launch { s.setPrivMode("off") } }, { Text("Off") })
                FilterChip(priv == "root", {
                    scope.launch {
                        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { pa.rootAvailable() }
                        if (ok) { s.setPrivMode("root"); Toast.makeText(ctx, "Root access enabled", Toast.LENGTH_SHORT).show() }
                        else Toast.makeText(ctx, "Root is not available, or Vault X was denied", Toast.LENGTH_LONG).show()
                        privTick++
                    }
                }, { Text("Root") })
                FilterChip(priv == "shizuku", {
                    scope.launch {
                        s.setPrivMode("shizuku")
                        if (pa.shizukuRunning() && !pa.shizukuGranted()) pa.shizukuRequest()
                        privTick++
                    }
                }, { Text("Shizuku") })
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ privTick++ }) { Text("Check again") }
                if (priv == "shizuku") {
                    Button({
                        if (pa.shizukuRunning()) { pa.shizukuRequest(); scope.launch { kotlinx.coroutines.delay(1500); privTick++ } }
                        else {
                            val pkg = pa.shizukuPackage(ctx.packageManager, ctx.packageName)
                            val i = pkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
                            if (i != null) runCatching { ctx.startActivity(i) } else openUrl("https://shizuku.rikka.app/download/")
                        }
                    }) { Text(if (pa.shizukuRunning()) "Grant" else "Open Shizuku") }
                }
            }
        }

        Section("File picker for other apps") {
            val da = com.dparadox.vaultx.data.files.DocumentsAccess
            var docsOn by remember { mutableStateOf(da.isEnabled(ctx)) }
            SwitchRow("Show Vault X in other apps' file picker", docsOn) { docsOn = it; da.setEnabled(ctx, it) }
            Text(
                "When on, Vault X appears under \"Browse files in other apps\" in the Android file picker, so other apps can pick files " +
                    "from your internal storage through it. Read-only: they can open files but not change or delete them. " +
                    "Turn it off when you do not need it.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        Section("Security") {
            SwitchRow("App lock (biometric / device PIN)", lock) { scope.launch { s.setAppLock(it) } }
            OutlinedButton({ nav.navigate("vault") }) { Text("Open secret vault") }
            Text("Vault files use AES-256-GCM.", style = MaterialTheme.typography.bodySmall)
        }
        Section("App updates") { UpdatesControls(sl) }
        Section("Help & about") {
            Button({ nav.navigate("help") }, Modifier.fillMaxWidth()) { Text("How to use Vault X") }
            OutlinedButton({ nav.navigate("privacy") }, Modifier.fillMaxWidth()) { Text("Privacy policy & terms") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.dparadox.vaultx.ui.components.VxLogoMark(size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Vault X $versionName", style = MaterialTheme.typography.titleSmall)
                    Text("Developer: D.Paradox")
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}
