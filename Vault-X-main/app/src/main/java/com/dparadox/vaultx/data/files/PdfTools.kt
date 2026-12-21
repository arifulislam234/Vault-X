package com.dparadox.vaultx.data.files

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * PDF tools (no viewer): images to PDF, merge PDFs, split a PDF by page range. Every result is a NEW file; the inputs are
 * only read. A result is written to a hidden ".part" file first and renamed when it is complete, so a cancelled or failed
 * run never leaves a broken PDF behind.
 *
 * Merge and split use PdfBox-Android (Apache 2.0), which keeps text and links; images to PDF uses the framework PdfDocument.
 */
object PdfTools {
    private var ready = false
    private fun init(ctx: Context) {
        if (!ready) { PDFBoxResourceLoader.init(ctx.applicationContext); ready = true }
    }

    /** Page count without loading the whole file; throws when the file is encrypted or damaged. */
    fun pageCount(f: File): Int = try {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { it.pageCount } }
    } catch (e: SecurityException) { throw IOException("${f.name} is password protected") }
      catch (e: IOException) { throw IOException("${f.name} cannot be read as a PDF") }

    private fun partFile(dir: File, finalName: String) = File(dir, ".$finalName.part")

    private fun finish(part: File, out: File): File {
        if (!part.renameTo(out)) { part.copyTo(out, overwrite = false); part.delete() }
        return out
    }

    /** Images → one PDF. [a4] = A4 pages with the picture fitted inside a margin; otherwise every page has the size of its picture. */
    suspend fun imagesToPdf(images: List<File>, a4: Boolean, outDir: File, name: String, onProgress: (Int, Int) -> Unit): File = withContext(Dispatchers.IO) {
        require(images.isNotEmpty()) { "No images" }
        val out = FileOps.unique(outDir, name)
        val part = partFile(outDir, out.name)
        val doc = PdfDocument()
        try {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            images.forEachIndexed { i, f ->
                coroutineContext.ensureActive()
                val bmp = MediaCompress.decodeScaled(f, 2400)
                try {
                    val landscape = bmp.width > bmp.height
                    val (pw, ph) = when {
                        a4 && landscape -> 842 to 595
                        a4 -> 595 to 842
                        else -> { val s = 842f / maxOf(bmp.width, bmp.height); (bmp.width * s).toInt().coerceAtLeast(1) to (bmp.height * s).toInt().coerceAtLeast(1) }
                    }
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
                    page.canvas.drawColor(Color.WHITE)
                    val margin = if (a4) 24f else 0f
                    val scale = minOf((pw - 2 * margin) / bmp.width, (ph - 2 * margin) / bmp.height)
                    val w = bmp.width * scale; val h = bmp.height * scale
                    val l = (pw - w) / 2f; val t = (ph - h) / 2f
                    page.canvas.drawBitmap(bmp, null, RectF(l, t, l + w, t + h), paint)
                    doc.finishPage(page)
                } finally { bmp.recycle() }
                onProgress(i + 1, images.size)
            }
            part.outputStream().buffered().use { doc.writeTo(it) }
            finish(part, out)
        } catch (e: Throwable) {
            part.delete(); throw e
        } finally { doc.close() }
    }

    /** Several PDFs → one, in the given order. */
    suspend fun merge(ctx: Context, files: List<File>, outDir: File, name: String, onProgress: (Int, Int) -> Unit): File = withContext(Dispatchers.IO) {
        require(files.size >= 2) { "Choose at least two PDFs" }
        init(ctx)
        val out = FileOps.unique(outDir, name)
        val part = partFile(outDir, out.name)
        val mem = MemoryUsageSetting.setupTempFileOnly()
        val dest = PDDocument(mem)
        val sources = ArrayList<PDDocument>()
        try {
            val merger = PDFMergerUtility()
            files.forEachIndexed { i, f ->
                coroutineContext.ensureActive()
                val src = try { PDDocument.load(f, mem) } catch (e: InvalidPasswordException) { throw IOException("${f.name} is password protected") }
                sources += src                      // must stay open until the merged file is saved
                merger.appendDocument(dest, src)
                onProgress(i + 1, files.size)
            }
            coroutineContext.ensureActive()
            dest.save(part)
            finish(part, out)
        } catch (e: Throwable) {
            part.delete(); throw e
        } finally {
            sources.forEach { runCatching { it.close() } }
            runCatching { dest.close() }
        }
    }

    /** "1-3, 5, 8-" → [1..3, 5..5, 8..total]; "-4" means 1-4. Pages start at 1. */
    fun parseRanges(text: String, total: Int): Result<List<IntRange>> = runCatching {
        val parts = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        require(parts.isNotEmpty()) { "Type the pages, for example 1-3, 5, 8-" }
        parts.map { p ->
            val r = if ('-' in p) {
                val a = p.substringBefore('-').trim(); val b = p.substringAfter('-').trim()
                (if (a.isEmpty()) 1 else a.toIntOrNull() ?: throw IllegalArgumentException("\"$p\" is not a page range")) ..
                    (if (b.isEmpty()) total else b.toIntOrNull() ?: throw IllegalArgumentException("\"$p\" is not a page range"))
            } else {
                val n = p.toIntOrNull() ?: throw IllegalArgumentException("\"$p\" is not a page number")
                n..n
            }
            require(r.first >= 1 && r.last <= total && r.first <= r.last) { "\"$p\" is outside 1-$total" }
            r
        }
    }

    /** Cuts [ranges] out of [src]. [separate] = one new PDF per range, otherwise all ranges together in one PDF. */
    suspend fun split(ctx: Context, src: File, ranges: List<IntRange>, separate: Boolean, outDir: File, onProgress: (Int, Int) -> Unit): List<File> = withContext(Dispatchers.IO) {
        init(ctx)
        val mem = MemoryUsageSetting.setupTempFileOnly()
        val base = src.nameWithoutExtension
        val groups = if (separate) ranges.map { listOf(it) } else listOf(ranges)
        val totalPages = ranges.sumOf { it.last - it.first + 1 }
        var done = 0
        val results = ArrayList<File>()
        val source = try { PDDocument.load(src, mem) } catch (e: InvalidPasswordException) { throw IOException("${src.name} is password protected") }
        try {
            for (g in groups) {
                coroutineContext.ensureActive()
                val label = if (separate) g.first().let { if (it.first == it.last) "p${it.first}" else "p${it.first}-${it.last}" } else "pages"
                val out = FileOps.unique(outDir, "${base}_$label.pdf")
                val part = partFile(outDir, out.name)
                val d = PDDocument(mem)
                try {
                    for (r in g) for (p in r) {
                        coroutineContext.ensureActive()
                        d.importPage(source.getPage(p - 1))
                        onProgress(++done, totalPages)
                    }
                    d.save(part)
                    results += finish(part, out)
                } catch (e: Throwable) {
                    part.delete(); throw e
                } finally { runCatching { d.close() } }
            }
        } finally { runCatching { source.close() } }
        results
    }
}
