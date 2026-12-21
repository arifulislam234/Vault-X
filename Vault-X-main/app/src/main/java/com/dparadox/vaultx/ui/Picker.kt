package com.dparadox.vaultx.ui

import android.webkit.MimeTypeMap
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File

/**
 * Another app asked for a file (ACTION_GET_CONTENT / OPEN_DOCUMENT) and the user chose Vault X: the normal Vault X
 * screens run in "picker mode" (see PickerActivity). A tap on a file returns it to the other app.
 *
 * @param multiple the other app allows several files (EXTRA_ALLOW_MULTIPLE): taps select, then "Select" returns them
 * @param mimeTypes what the other app accepts (any image, application/pdf, ...); empty = everything
 */
class PickerSession(
    val multiple: Boolean,
    mimeTypes: List<String>,
    private val onResult: (List<File>) -> Unit,
    val cancel: () -> Unit
) {
    private val patterns = mimeTypes.map { it.lowercase().trim() }.filter { it.isNotEmpty() }
    private val any = patterns.isEmpty() || patterns.any { it == "*/*" || it == "*" }

    /** True when the other app can use this file (folders are always shown). */
    fun accepts(f: File): Boolean {
        if (any) return true
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: return false
        return patterns.any { p -> if (p.endsWith("/*")) mime.startsWith(p.dropLast(1)) else mime == p }
    }

    fun pick(files: List<File>) {
        if (files.isEmpty()) return
        onResult(if (multiple) files else files.take(1))
    }
}

/** Null in the normal app; set by PickerActivity. */
val LocalPicker = compositionLocalOf<PickerSession?> { null }

/** Bottom bar of picker mode while files are ticked: Cancel and Select (n). */
@Composable
fun PickerBar(count: Int, onSelect: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp, shadowElevation = 8.dp) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onCancel) { Text("Cancel") }
            Text("$count selected", style = MaterialTheme.typography.labelLarge)
            Button(onSelect, enabled = count > 0) { Text(if (count > 1) "Select $count" else "Select") }
        }
    }
}
