package com.dparadox.vaultx.data.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** [quality] 30..95, [maxEdge] longest side in pixels (0 = keep the size), [webp] = WebP instead of JPEG. */
data class ImageOpts(val quality: Int, val maxEdge: Int, val webp: Boolean)

/** [shortEdge] 1080 / 720 / 480 / 360 (0 = keep the size), [bitrate] in bit/s (0 = automatic). */
data class VideoOpts(val shortEdge: Int, val bitrate: Int)

/**
 * Compresses images and videos into NEW files next to the original (name_compressed.jpg / .webp / .mp4). The original is
 * never touched. Images use the framework encoder; videos use Media3 Transformer (H.264 + AAC in an MP4).
 */
object MediaCompress {
    val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif")
    val VIDEO_EXT = setOf("mp4", "mkv", "mov", "webm", "3gp", "m4v")

    fun isImage(f: File) = f.extension.lowercase() in IMAGE_EXT
    fun isVideo(f: File) = f.extension.lowercase() in VIDEO_EXT

    private fun orientationDegrees(f: File): Int = runCatching {
        when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    /** Decodes [src] no bigger than [maxEdge] on its longest side (0 = full size) and turns it upright using its EXIF tag. */
    fun decodeScaled(src: File, maxEdge: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Cannot read ${src.name}")
        val long = maxOf(bounds.outWidth, bounds.outHeight)
        val target = if (maxEdge > 0 && long > maxEdge) maxEdge else long
        var sample = 1
        while (long / (sample * 2) >= target) sample *= 2
        var bmp = try {
            BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (e: OutOfMemoryError) { throw IOException("${src.name} is too large for the memory of this phone") }
            ?: throw IOException("Cannot decode ${src.name}")
        val curLong = maxOf(bmp.width, bmp.height)
        if (curLong > target) {
            val s = target.toFloat() / curLong
            val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * s).roundToInt().coerceAtLeast(1), (bmp.height * s).roundToInt().coerceAtLeast(1), true)
            if (scaled !== bmp) { bmp.recycle(); bmp = scaled }
        }
        val rot = orientationDegrees(src)
        if (rot != 0) {
            val turned = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
            if (turned !== bmp) { bmp.recycle(); bmp = turned }
        }
        return bmp
    }

    /** Writes a smaller copy of an image and returns the new file. The EXIF data (location, camera) is not copied. */
    fun compressImage(src: File, o: ImageOpts): File {
        var bmp = decodeScaled(src, o.maxEdge)
        try {
            if (!o.webp && bmp.hasAlpha()) {   // JPEG has no transparency: put the picture on white
                val flat = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
                bmp.recycle(); bmp = flat
            }
            val format = when {
                !o.webp -> Bitmap.CompressFormat.JPEG
                Build.VERSION.SDK_INT >= 30 -> Bitmap.CompressFormat.WEBP_LOSSY
                else -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            }
            val out = FileOps.unique(src.parentFile ?: throw IOException("No folder"), "${src.nameWithoutExtension}_compressed.${if (o.webp) "webp" else "jpg"}")
            try {
                out.outputStream().buffered().use { bmp.compress(format, o.quality.coerceIn(10, 100), it) }
            } catch (e: Exception) { out.delete(); throw e }
            return out
        } finally { bmp.recycle() }
    }

    private class Probe(val w: Int, val h: Int, val bitrate: Int)

    private fun probe(src: File): Probe {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(src.path)
            fun num(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
            val rot = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            val w = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            return if (rot == 90 || rot == 270) Probe(h, w, num(MediaMetadataRetriever.METADATA_KEY_BITRATE))
                   else Probe(w, h, num(MediaMetadataRetriever.METADATA_KEY_BITRATE))
        } finally { runCatching { r.release() } }
    }

    /**
     * Re-encodes a video with Media3 Transformer. Must be called from a coroutine; the work itself runs on the main
     * looper because Transformer needs one. [onProgress] gets 0..100. Cancelling the coroutine cancels the export and
     * deletes the half-written file.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun compressVideo(ctx: Context, src: File, o: VideoOpts, onProgress: suspend (Int) -> Unit): File {
        val info = probe(src)
        val dir = src.parentFile ?: throw IOException("No folder")
        val out = FileOps.unique(dir, "${src.nameWithoutExtension}_compressed.mp4")

        // size: the short edge is limited, never enlarged
        val short = minOf(info.w, info.h)
        val newHeight: Int? = if (o.shortEdge > 0 && short > o.shortEdge && short > 0) {
            var h = (info.h * (o.shortEdge.toFloat() / short)).roundToInt()
            if (h % 2 == 1) h++
            h
        } else null
        // bit rate: automatic = a sensible value for the output size, never higher than 80% of the original
        val effShort = if (newHeight != null) o.shortEdge else short
        val base = when { effShort >= 1000 -> 5_000_000; effShort >= 700 -> 2_800_000; effShort >= 450 -> 1_400_000; else -> 800_000 }
        val auto = if (info.bitrate > 0) minOf(base, (info.bitrate * 0.8).toInt()).coerceAtLeast(400_000) else base
        val bitrate = if (o.bitrate > 0) o.bitrate else auto

        try {
            withContext(Dispatchers.Main) {
                val done = CompletableDeferred<Unit>()
                val transformer = Transformer.Builder(ctx)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(
                        DefaultEncoderFactory.Builder(ctx)
                            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                            .build()
                    )
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) { done.complete(Unit) }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            done.completeExceptionally(IOException(exportException.message ?: "Video export failed", exportException))
                        }
                    })
                    .build()
                val effects = if (newHeight != null) Effects(emptyList(), listOf(Presentation.createForHeight(newHeight))) else Effects.EMPTY
                val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(src))).setEffects(effects).build()
                transformer.start(item, out.path)
                coroutineScope {
                    val holder = ProgressHolder()
                    val poll = launch {
                        while (isActive) {
                            if (transformer.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) onProgress(holder.progress)
                            delay(500)
                        }
                    }
                    try { done.await() } catch (e: CancellationException) { transformer.cancel(); throw e } finally { poll.cancel() }
                }
            }
            return out
        } catch (e: Throwable) {
            out.delete()
            throw e
        }
    }
}
