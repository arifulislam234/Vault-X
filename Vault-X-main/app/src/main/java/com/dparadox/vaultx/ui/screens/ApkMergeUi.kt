package com.dparadox.vaultx.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dparadox.vaultx.data.files.ApkManager
import com.dparadox.vaultx.data.files.ApkSplitMerge
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.MergeResult
import com.dparadox.vaultx.ui.components.MarinFace
import com.dparadox.vaultx.ui.components.MarinFaces
import com.dparadox.vaultx.ui.theme.LocalUiStyle
import com.dparadox.vaultx.ui.theme.UiStyle
import kotlinx.coroutines.launch
import java.io.File

/**
 * Merge dialog: split-APK bundle (.apks/.apkm/.xapk) -> one signed standalone APK.
 * Warnings first, progress, then Install / Share / Done.
 */
@Composable
internal fun MergeApkDialog(bundle: File, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<MergeResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (LocalUiStyle.current == UiStyle.MARIN) {
                    MarinFace(
                        when {
                            result != null -> MarinFaces.happy
                            error != null -> MarinFaces.upset
                            else -> MarinFaces.excited
                        },
                        size = 40.dp
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text("Merge to APK")
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when {
                    result != null -> {
                        val r = result!!
                        Text("Merged APK ready: ${r.file.name}")
                        Text(
                            "Saved in Download/VaultX_APKs · ${FileOps.formatSize(r.file.length())} · " +
                                "${r.mergedModules} APKs merged" +
                                (if (r.skipped.isNotEmpty()) "\nSkipped: ${r.skipped.joinToString()}" else "") +
                                (if (r.obbIgnored > 0) "\nNote: ${r.obbIgnored} .obb file(s) inside the bundle were not included; " +
                                    "the app may need them separately." else "") +
                                "\n\nIt is signed with the VaultX key, so it installs as a new app — " +
                                "not as an update over the original. Some apps check their signature or " +
                                "Play Integrity and may refuse to run merged.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    progress != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text(progress!!, Modifier.padding(start = 16.dp))
                    }
                    else -> {
                        Text(
                            "${bundle.name} · ${FileOps.formatSize(bundle.length())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Merges base.apk and its splits into one standalone APK, signed V1+V2+V3 " +
                                "with the VaultX key. Splits for other CPU types are skipped.\n\n" +
                                "• It cannot update the original install (different signature); " +
                                "uninstall the original first if Android refuses.\n" +
                                "• Apps that check their signature or Play Integrity may not run.\n" +
                                "• .obb files inside an .xapk are not included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                result != null -> TextButton({
                    ApkManager.install(ctx, result!!.file)
                    onDismiss()
                }) { Text("Install") }
                progress != null -> {}
                else -> TextButton(
                    onClick = {
                        error = null
                        progress = "Starting…"
                        scope.launch {
                            runCatching {
                                ApkSplitMerge.merge(ctx, bundle) { progress = it }
                            }.onSuccess { result = it }
                                .onFailure { error = it.message ?: "Merge failed" }
                            progress = null
                        }
                    }
                ) { Text("Merge") }
            }
        },
        dismissButton = {
            when {
                result != null -> Row {
                    TextButton({ runCatching { ApkManager.share(ctx, result!!.file) }; onDismiss() }) { Text("Share") }
                    TextButton(onDismiss) { Text("Done") }
                }
                progress != null -> {}
                else -> TextButton(onDismiss) { Text("Cancel") }
            }
        }
    )
}
