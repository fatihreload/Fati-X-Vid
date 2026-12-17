package com.fatih.fatixvid

import android.net.Uri

enum class VidFilter(val label: String) {
    NORMAL("Normal"),
    BW("Hitam Putih"),
    WARM("Hangat"),
    COOL("Dingin"),
    FADED("Pudar"),
    VIVID("Vivid"),
    SEPIA("Sepia"),
}

enum class Ratio(val label: String, val value: Float?) {
    ORIGINAL("Asli", null),
    R9_16("9:16", 9f / 16f),
    R16_9("16:9", 16f / 9f),
    R1_1("1:1", 1f),
    R4_5("4:5", 0.8f),
    R3_4("3:4", 0.75f),
}

data class Clip(
    val id: Long,
    val uri: Uri,
    val sourceMs: Long,
    val width: Int,
    val height: Int,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceMs,
    val speed: Float = 1f,
    val rotation: Int = 0,
    val flipH: Boolean = false,
    val volume: Float = 1f,
    val filter: VidFilter = VidFilter.NORMAL,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
) {
    val durationMs: Long get() = ((trimEndMs - trimStartMs) / speed).toLong().coerceAtLeast(1L)
    val displayAspect: Float
        get() = if (rotation % 180 == 0) width.toFloat() / height else height.toFloat() / width
}

enum class OverlayKind { TEXT, IMAGE }

/**
 * size: untuk TEXT = ukuran huruf pada lebar acuan 1080 px; untuk IMAGE = fraksi lebar frame.
 * x, y: pusat objek, -1..1 (y positif = ke bawah).
 */
data class Overlay(
    val id: Long,
    val kind: OverlayKind,
    val text: String = "",
    val imageUri: Uri? = null,
    val startMs: Long,
    val durationMs: Long,
    val color: Int = 0xFFFFFFFF.toInt(),
    val size: Float,
    val x: Float = 0f,
    val y: Float = 0f,
    val bold: Boolean = true,
)

data class MusicTrack(
    val uri: Uri,
    val name: String,
    val durationMs: Long,
    val volume: Float = 1f,
)

data class Project(
    val clips: List<Clip> = emptyList(),
    val overlays: List<Overlay> = emptyList(),
    val music: MusicTrack? = null,
    val ratio: Ratio = Ratio.ORIGINAL,
) {
    val totalMs: Long get() = clips.sumOf { it.durationMs }
    val aspect: Float get() = ratio.value ?: clips.firstOrNull()?.displayAspect ?: (16f / 9f)
}

fun Project.offsetOf(index: Int): Long = clips.take(index).sumOf { it.durationMs }

/** Mengembalikan (indeks klip, waktu lokal di klip dalam ms keluaran) untuk waktu timeline. */
fun Project.locate(timeMs: Long): Pair<Int, Long> {
    var acc = 0L
    for ((i, c) in clips.withIndex()) {
        if (timeMs < acc + c.durationMs || i == clips.lastIndex) {
            return i to (timeMs - acc).coerceIn(0L, c.durationMs)
        }
        acc += c.durationMs
    }
    return 0 to 0L
}
