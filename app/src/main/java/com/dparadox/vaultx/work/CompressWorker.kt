package com.dparadox.vaultx.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.dparadox.vaultx.data.files.FileOps
import com.dparadox.vaultx.data.files.ImageOpts
import com.dparadox.vaultx.data.files.MediaCompress
import com.dparadox.vaultx.data.files.VideoOpts
import java.io.File

/**
 * Compresses a list of images / videos one after the other in the background (foreground notification with progress and
 * a Cancel button). Originals are never changed; every result is a new file. Progress: i (index), n, pct, name.
 * Result: names, before, after (-1 = failed), outs, errors.
 */
class CompressWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(0, 1, 0, "")

    private fun foreground(i: Int, n: Int, pct: Int, name: String): ForegroundInfo {
        val cancel = WorkManager.getInstance(ctx).createCancelPendingIntent(id)
        val note = NotificationCompat.Builder(ctx, Notif.CH_TRANSFER)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Compressing ${minOf(i + 1, n)} of $n")
            .setContentText(if (name.isBlank()) "Preparing…" else "$name · $pct%")
            .setProgress(100, pct, name.isBlank())
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, "Cancel", cancel)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTE_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTE_ID, note)
    }

    override suspend fun doWork(): Result {
        val paths = inputData.getStringArray(K_PATHS) ?: return Result.failure()
        val img = ImageOpts(inputData.getInt(K_QUALITY, 75), inputData.getInt(K_MAX_EDGE, 0), inputData.getBoolean(K_WEBP, false))
        val vid = VideoOpts(inputData.getInt(K_SHORT, 0), inputData.getInt(K_BITRATE, 0))
        val n = paths.size
        val names = ArrayList<String>(); val before = ArrayList<Long>(); val after = ArrayList<Long>()
        val outs = ArrayList<String>(); val errors = ArrayList<String>()

        for ((i, p) in paths.withIndex()) {
            val src = File(p)
            names += src.name; before += src.length()
            var lastPct = -10
            suspend fun report(pct: Int) {
                if (pct - lastPct < 3 && pct < 100) return
                lastPct = pct
                setProgress(workDataOf(P_I to i, P_N to n, P_PCT to pct, P_NAME to src.name))
                runCatching { setForeground(foreground(i, n, pct, src.name)) }
            }
            report(0)
            try {
                val out = when {
                    MediaCompress.isImage(src) -> MediaCompress.compressImage(src, img).also { report(100) }
                    MediaCompress.isVideo(src) -> MediaCompress.compressVideo(ctx, src, vid) { pct -> report(pct) }
                    else -> throw IllegalArgumentException("Not an image or a video")
                }
                after += out.length(); outs += out.path; errors += ""
                MediaScannerConnection.scanFile(ctx, arrayOf(out.path), null, null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                after += -1L; outs += ""; errors += (e.message ?: e.javaClass.simpleName)
            }
        }

        val saved = before.indices.sumOf { if (after[it] >= 0) before[it] - after[it] else 0L }
        notifyDone(names.size, after.count { it >= 0 }, saved)
        return Result.success(
            Data.Builder()
                .putStringArray(R_NAMES, names.toTypedArray())
                .putLongArray(R_BEFORE, before.toLongArray())
                .putLongArray(R_AFTER, after.toLongArray())
                .putStringArray(R_OUTS, outs.toTypedArray())
                .putStringArray(R_ERRORS, errors.toTypedArray())
                .build()
        )
    }

    private fun notifyDone(total: Int, ok: Int, saved: Long) {
        runCatching {
            val text = if (ok == total) "$ok file${if (ok == 1) "" else "s"} compressed · saved ${FileOps.formatSize(maxOf(saved, 0))}"
                       else "$ok of $total compressed · saved ${FileOps.formatSize(maxOf(saved, 0))}"
            val n = NotificationCompat.Builder(ctx, Notif.CH_TRANSFER)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Compression finished").setContentText(text).setAutoCancel(true).build()
            NotificationManagerCompat.from(ctx).notify(NOTE_ID + 1, n)
        }
    }

    companion object {
        const val UNIQUE = "vaultx_compress"
        const val NOTE_ID = 1050
        const val K_PATHS = "paths"; const val K_QUALITY = "q"; const val K_MAX_EDGE = "max"; const val K_WEBP = "webp"
        const val K_SHORT = "short"; const val K_BITRATE = "bitrate"
        const val P_I = "i"; const val P_N = "n"; const val P_PCT = "pct"; const val P_NAME = "name"
        const val R_NAMES = "names"; const val R_BEFORE = "before"; const val R_AFTER = "after"; const val R_OUTS = "outs"; const val R_ERRORS = "errors"
    }
}
