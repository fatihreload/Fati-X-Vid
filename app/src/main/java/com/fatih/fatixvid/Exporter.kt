@file:OptIn(UnstableApi::class)

package com.fatih.fatixvid

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Menggambar satu overlay (teks / gambar) ke canvas berukuran w x h.
 * Dipakai bersama oleh pratinjau dan ekspor supaya hasilnya sama.
 * Mengembalikan kotak pembatas objek (untuk garis seleksi di pratinjau).
 */
fun drawOverlayItem(canvas: Canvas, w: Int, h: Int, o: Overlay, images: Map<String, Bitmap>): RectF? {
    val cx = w * (1f + o.x) / 2f
    val cy = h * (1f + o.y) / 2f
    if (o.kind == OverlayKind.TEXT) {
        if (o.text.isBlank()) return null
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = o.color
            textSize = o.size * w / 1080f
            typeface = if (o.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            setShadowLayer(w / 360f, 0f, w / 540f, 0xAA000000.toInt())
        }
        val maxW = (w * 0.9f).toInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(o.text, 0, o.text.length, paint, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        var textW = 0f
        for (i in 0 until layout.lineCount) textW = maxOf(textW, layout.getLineWidth(i))
        canvas.save()
        canvas.translate(cx - maxW / 2f, cy - layout.height / 2f)
        layout.draw(canvas)
        canvas.restore()
        val pad = w / 90f
        return RectF(cx - textW / 2f - pad, cy - layout.height / 2f - pad, cx + textW / 2f + pad, cy + layout.height / 2f + pad)
    }
    val bm = images[o.imageUri.toString()] ?: return null
    val dw = w * o.size
    val dh = dw * bm.height / bm.width
    val rect = RectF(cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f)
    canvas.drawBitmap(bm, null, rect, Paint(Paint.FILTER_BITMAP_FLAG))
    return rect
}

/** Overlay satu frame penuh (w x h) yang menampilkan semua teks/gambar aktif pada waktu tertentu. */
private class TimelineOverlay(
    private val items: List<Overlay>,
    private val images: Map<String, Bitmap>,
    private val w: Int,
    private val h: Int,
) : BitmapOverlay() {
    private val blank: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private var cacheKey: List<Long> = emptyList()
    private var cacheBitmap: Bitmap = blank

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val t = presentationTimeUs / 1000L
        val active = items.filter { t >= it.startMs && t < it.startMs + it.durationMs }
        if (active.isEmpty()) return blank
        val key = active.map { it.id }
        if (key == cacheKey) return cacheBitmap
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        active.forEach { drawOverlayItem(canvas, w, h, it, images) }
        cacheKey = key
        cacheBitmap = bmp
        return bmp
    }
}

object Exporter {

    /** Efek visual satu klip (rotasi, cermin, filter, penyesuaian). Kecepatan ditambahkan hanya saat ekspor. */
    fun clipVisualEffects(c: Clip): List<Effect> {
        val l = mutableListOf<Effect>()
        if (c.rotation != 0 || c.flipH) {
            // setRotationDegrees berputar berlawanan arah jarum jam, jadi dibalik.
            l += ScaleAndRotateTransformation.Builder()
                .setRotationDegrees(-c.rotation.toFloat())
                .setScale(if (c.flipH) -1f else 1f, 1f)
                .build()
        }
        when (c.filter) {
            VidFilter.NORMAL -> Unit
            VidFilter.BW -> l += RgbFilter.createGrayscaleFilter()
            VidFilter.WARM -> l += RgbAdjustment.Builder().setRedScale(1.15f).setBlueScale(0.88f).build()
            VidFilter.COOL -> l += RgbAdjustment.Builder().setRedScale(0.88f).setBlueScale(1.15f).build()
            VidFilter.FADED -> {
                l += HslAdjustment.Builder().adjustSaturation(-40f).build()
                l += Contrast(-0.1f)
            }
            VidFilter.VIVID -> {
                l += HslAdjustment.Builder().adjustSaturation(45f).build()
                l += Contrast(0.1f)
            }
            VidFilter.SEPIA -> {
                l += RgbFilter.createGrayscaleFilter()
                l += RgbAdjustment.Builder().setRedScale(1.2f).setGreenScale(1.0f).setBlueScale(0.75f).build()
            }
        }
        if (c.brightness != 0f) l += Brightness(c.brightness)
        if (c.contrast != 0f) l += Contrast(c.contrast)
        if (c.saturation != 0f) l += HslAdjustment.Builder().adjustSaturation(c.saturation * 100f).build()
        return l
    }

    private fun volumeProcessor(v: Float): AudioProcessor = ChannelMixingAudioProcessor().apply {
        for (ch in 1..2) {
            putChannelMixingMatrix(ChannelMixingMatrix.create(ch, ch).scaleBy(v))
        }
    }

    suspend fun export(
        context: Context,
        p: Project,
        images: Map<String, Bitmap>,
        shortSide: Int,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val outFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
            val total = p.totalMs
            val allMuted = p.clips.all { it.volume == 0f }

            val items = p.clips.map { c ->
                val mediaItem = MediaItem.Builder()
                    .setUri(c.uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(c.trimStartMs)
                            .setEndPositionMs(c.trimEndMs)
                            .build()
                    )
                    .build()
                val videoEffects = mutableListOf<Effect>()
                val audio = mutableListOf<AudioProcessor>()
                if (c.speed != 1f) {
                    videoEffects += SpeedChangeEffect(c.speed)
                    audio += SonicAudioProcessor().apply {
                        setSpeed(c.speed)
                        setPitch(1f)
                    }
                }
                if (!allMuted && c.volume != 1f) audio += volumeProcessor(c.volume)
                videoEffects += clipVisualEffects(c)
                EditedMediaItem.Builder(mediaItem)
                    .setRemoveAudio(allMuted)
                    .setEffects(Effects(audio, videoEffects))
                    .build()
            }

            val sequences = mutableListOf(EditedMediaItemSequence(items))
            p.music?.let { m ->
                val musicItem = MediaItem.Builder()
                    .setUri(m.uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(0L)
                            .setEndPositionMs(minOf(m.durationMs, total))
                            .build()
                    )
                    .build()
                val edited = EditedMediaItem.Builder(musicItem)
                    .setEffects(Effects(if (m.volume != 1f) listOf(volumeProcessor(m.volume)) else emptyList(), emptyList()))
                    .build()
                sequences += EditedMediaItemSequence(listOf(edited))
            }

            // Ukuran keluaran
            val aspect = p.aspect
            var w: Int
            var h: Int
            if (aspect >= 1f) {
                h = shortSide
                w = Math.round(shortSide * aspect)
            } else {
                w = shortSide
                h = Math.round(shortSide / aspect)
            }
            w = (w / 2) * 2
            h = (h / 2) * 2

            val compEffects = mutableListOf<Effect>()
            compEffects += Presentation.createForWidthAndHeight(
                w, h,
                if (p.ratio == Ratio.ORIGINAL) Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
            )
            val ovItems = p.overlays.filter { it.durationMs > 0 }
            if (ovItems.isNotEmpty()) {
                compEffects += OverlayEffect(ImmutableList.of(TimelineOverlay(ovItems, images, w, h)))
            }

            val composition = Composition.Builder(sequences)
                .setEffects(Effects(emptyList(), compEffects))
                .build()

            val handler = Handler(Looper.getMainLooper())
            val holder = ProgressHolder()
            var finished = false

            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        finished = true
                        if (cont.isActive) cont.resume(Result.success(outFile))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        finished = true
                        outFile.delete()
                        if (cont.isActive) cont.resume(Result.failure(exportException))
                    }
                })
                .build()

            val poll = object : Runnable {
                override fun run() {
                    if (finished || !cont.isActive) return
                    val state = transformer.getProgress(holder)
                    if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                        onProgress((holder.progress / 100f).coerceIn(0f, 1f))
                    }
                    handler.postDelayed(this, 300)
                }
            }

            cont.invokeOnCancellation {
                handler.removeCallbacks(poll)
                handler.post { transformer.cancel() }
                outFile.delete()
            }

            transformer.start(composition, outFile.absolutePath)
            handler.post(poll)
        }
    }

    /** Menyalin hasil ke galeri: Movies/Fati-X Vid. */
    fun saveToGallery(context: Context, file: File): Uri? {
        val name = "FatiXVid_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Fati-X Vid")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val target = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(target)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(target, values, null, null)
            target
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            null
        }
    }
}
