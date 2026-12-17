@file:OptIn(UnstableApi::class)

package com.fatih.fatixvid

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

enum class VidFilter(val label: String) {
    NORMAL("Normal"),
    BW("Hitam Putih"),
    BRIGHT("Terang"),
    CONTRAST("Kontras"),
}

data class EditSettings(
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val speed: Float = 1f,
    val rotation: Int = 0,
    val muted: Boolean = false,
    val filter: VidFilter = VidFilter.NORMAL,
)

object VideoExporter {

    /** Efek visual (rotasi + filter). Kecepatan ditambahkan hanya saat ekspor. */
    fun visualEffects(s: EditSettings): List<Effect> {
        val list = mutableListOf<Effect>()
        if (s.rotation != 0) {
            // setRotationDegrees berputar berlawanan arah jarum jam, jadi dibalik agar searah jarum jam.
            list += ScaleAndRotateTransformation.Builder()
                .setRotationDegrees(-s.rotation.toFloat())
                .build()
        }
        when (s.filter) {
            VidFilter.NORMAL -> Unit
            VidFilter.BW -> list += RgbFilter.createGrayscaleFilter()
            VidFilter.BRIGHT -> list += Brightness(0.2f)
            VidFilter.CONTRAST -> list += Contrast(0.4f)
        }
        return list
    }

    suspend fun export(
        context: Context,
        uri: Uri,
        s: EditSettings,
        durationMs: Long,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val outFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")

            val itemBuilder = MediaItem.Builder().setUri(uri)
            if (s.trimStartMs > 0L || (s.trimEndMs in 1 until durationMs)) {
                itemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(s.trimStartMs)
                        .setEndPositionMs(if (s.trimEndMs > 0) s.trimEndMs else durationMs)
                        .build()
                )
            }

            val videoEffects = mutableListOf<Effect>()
            val audioProcessors = mutableListOf<AudioProcessor>()
            if (s.speed != 1f) {
                videoEffects += SpeedChangeEffect(s.speed)
                audioProcessors += SonicAudioProcessor().apply {
                    setSpeed(s.speed)
                    setPitch(1f)
                }
            }
            videoEffects += visualEffects(s)

            val edited = EditedMediaItem.Builder(itemBuilder.build())
                .setRemoveAudio(s.muted)
                .setEffects(Effects(audioProcessors, videoEffects))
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

            transformer.start(edited, outFile.absolutePath)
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
