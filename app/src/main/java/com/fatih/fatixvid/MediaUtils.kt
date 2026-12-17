package com.fatih.fatixvid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object MediaUtils {

    suspend fun loadClip(context: Context, uri: Uri, id: Long): Clip? = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: return@withContext null
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) {
                val t = w
                w = h
                h = t
            }
            if (dur <= 0 || w <= 0 || h <= 0) null else Clip(id, uri, dur, w, h)
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }

    suspend fun loadThumbs(context: Context, uri: Uri, durationMs: Long): List<ImageBitmap> =
        withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            val out = mutableListOf<ImageBitmap>()
            try {
                r.setDataSource(context, uri)
                val count = (durationMs / 1000).toInt().coerceIn(1, 120)
                val step = durationMs / count
                for (i in 0 until count) {
                    ensureActive()
                    val bmp = r.getFrameAtTime(
                        (i * step + step / 2) * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    )
                    if (bmp != null) {
                        out += squareThumb(bmp).asImageBitmap()
                    } else if (out.isNotEmpty()) {
                        out += out.last()
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // abaikan: thumbnail hanya hiasan
            } finally {
                r.release()
            }
            out
        }

    private fun squareThumb(b: Bitmap): Bitmap {
        val s = minOf(b.width, b.height)
        val cropped = Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s)
        return Bitmap.createScaledBitmap(cropped, 128, 128, true)
    }

    fun displayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) return c.getString(0) ?: "Audio"
                }
        } catch (e: Exception) {
            // ignore
        }
        return uri.lastPathSegment ?: "Audio"
    }

    suspend fun audioDuration(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            r.release()
        }
    }

    suspend fun decodeImage(context: Context, uri: Uri, maxDim: Int): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            null
        }
    }
}
