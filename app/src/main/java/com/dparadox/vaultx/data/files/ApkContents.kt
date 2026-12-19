package com.dparadox.vaultx.data.files

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import java.io.File
import java.util.zip.ZipFile

/**
 * Read-only peek inside an APK (MT Manager style): the APK is a zip, so entries
 * are listed/read with java.util.zip; only the binary AndroidManifest.xml needs
 * decoding, done with the ARSCLib already bundled for Clone/Sign. No new library.
 */
object ApkContents {

    /** Raw bytes of one entry, capped at [maxBytes] so a huge entry cannot OOM the viewer. */
    fun readEntry(apk: File, path: String, maxBytes: Int): ByteArray {
        ZipFile(apk).use { z ->
            val e = z.getEntry(path) ?: error("Not found inside APK: $path")
            require(!e.isDirectory) { "That is a folder" }
            z.getInputStream(e).use { input ->
                val buf = ByteArray(maxBytes)
                var total = 0
                while (total < maxBytes) {
                    val n = input.read(buf, total, maxBytes - total)
                    if (n < 0) break
                    total += n
                }
                return buf.copyOf(total)
            }
        }
    }

    fun entrySize(apk: File, path: String): Long =
        ZipFile(apk).use { it.getEntry(path)?.size ?: -1L }

    /** Decoded, human-readable AndroidManifest.xml, or null if it cannot be decoded. */
    fun decodeManifest(apk: File): String? = runCatching {
        val mod = ApkModule.loadApkFile(apk)
        try {
            mod.setLoadDefaultFramework(false)
            val manifest = mod.androidManifest ?: return null
            renderManifest(manifest)
        } finally {
            runCatching { mod.destroy() }
        }
    }.getOrNull()

    private fun elements(manifest: AndroidManifestBlock): List<ResXmlElement> {
        val out = ArrayList<ResXmlElement>()
        val it = runCatching { manifest.recursiveElements() }.getOrNull() ?: return out
        while (it.hasNext()) runCatching { it.next() }.getOrNull()?.let { e -> out += e }
        return out
    }

    private fun attrs(element: ResXmlElement): List<ResXmlAttribute> {
        val out = ArrayList<ResXmlAttribute>()
        val it = runCatching { element.getAttributes() }.getOrNull() ?: return out
        while (it.hasNext()) runCatching { it.next() }.getOrNull()?.let { a -> out += a }
        return out
    }

    private fun depth(element: ResXmlElement): Int {
        var d = 0
        var cur: ResXmlElement? = runCatching { element.parentElement }.getOrNull()
        while (cur != null && d < 32) {
            d++
            val c = cur ?: break
            cur = runCatching { c.parentElement }.getOrNull()
        }
        return d
    }

    private fun attrValue(attr: ResXmlAttribute): String {
        val type = runCatching { attr.valueType }.getOrNull()
        if (type == ValueType.STRING) {
            runCatching { attr.valueAsString }.getOrNull()?.let { return it }
        }
        // References/booleans/ints: valueAsString may still render something useful.
        val rendered = runCatching { attr.valueAsString }.getOrNull()
        if (!rendered.isNullOrBlank()) return rendered
        return type?.name ?: "?"
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun renderManifest(manifest: AndroidManifestBlock): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        sb.append("<!-- Decoded from binary AndroidManifest.xml by VaultX (read-only) -->\n")
        for (element in elements(manifest)) {
            val name = runCatching { element.name }.getOrNull() ?: continue
            val indent = "    ".repeat(depth(element))
            val a = attrs(element)
            if (a.isEmpty()) {
                sb.append(indent).append('<').append(name).append(" />\n")
            } else {
                sb.append(indent).append('<').append(name)
                for (attr in a) {
                    val an = runCatching { attr.name }.getOrNull() ?: continue
                    sb.append("\n").append(indent).append("    ")
                        .append("android:").append(an).append("=\"")
                        .append(esc(attrValue(attr))).append('"')
                }
                sb.append(" />\n")
            }
        }
        return sb.toString()
    }
}
