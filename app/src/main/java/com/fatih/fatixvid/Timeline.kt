package com.fatih.fatixvid

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

const val DP_PER_MS = 0.05f      // 50 dp per detik
const val PLAYHEAD_PAD = 24      // dp, posisi kepala putar dari tepi kiri area timeline
private val RULER_H = 20.dp
private val VIDEO_H = 52.dp
private val TRACK_H = 30.dp
private const val TILE_DP = 52f

val TIMELINE_HEIGHT = 196.dp

fun fmtTime(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(t / 60, t % 60)
}

@Composable
fun Timeline(
    st: EditorState,
    scroll: ScrollState,
    thumbs: Map<String, List<ImageBitmap>>,
    onAddVideo: () -> Unit,
    onAddAudio: () -> Unit,
    onAddText: () -> Unit,
    onAddImage: () -> Unit,
    onToggleMute: () -> Unit,
) {
    val density = LocalDensity.current
    var areaPx by remember { mutableIntStateOf(0) }
    val areaDp = with(density) { areaPx.toDp() }
    val p = st.project
    val totalDp = (p.totalMs * DP_PER_MS).dp
    val contentWidth = areaDp + totalDp
    val allMuted = p.clips.isNotEmpty() && p.clips.all { it.volume == 0f }
    val trackBg = Color(0xFF2A2A2E)

    Row(
        Modifier
            .fillMaxWidth()
            .height(TIMELINE_HEIGHT)
            .background(Color(0xFF121214))
    ) {
        // Kolom kiri: pintasan per trek
        Column(
            Modifier
                .width(78.dp)
                .fillMaxHeight()
                .padding(start = 8.dp, end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Spacer(Modifier.height(RULER_H))
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(VIDEO_H)
                    .clip(RoundedCornerShape(8.dp))
                    .background(trackBg)
                    .clickable(onClick = onToggleMute),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(if (allMuted) "🔇" else "🔊", fontSize = 16.sp)
                Text("Bisukan audio", fontSize = 9.sp, color = Color(0xFFD0D0D8), maxLines = 1)
            }
            SideIcon("♪", trackBg)
            SideIcon("T", trackBg)
            SideIcon("▣", trackBg)
        }

        // Area timeline
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .onSizeChanged { areaPx = it.width }
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .horizontalScroll(scroll)
            ) {
                Column(
                    Modifier.width(contentWidth),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Ruler(p.totalMs)
                    // Trek video
                    Row(
                        Modifier
                            .padding(start = PLAYHEAD_PAD.dp)
                            .height(VIDEO_H),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        p.clips.forEach { c ->
                            key(c.id) {
                                ClipBlock(
                                    c = c,
                                    selected = c.id == st.selectedClipId,
                                    thumbs = thumbs[c.uri.toString()],
                                    st = st,
                                )
                            }
                        }
                        Box(
                            Modifier
                                .padding(start = 8.dp)
                                .size(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .clickable(onClick = onAddVideo),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("+", color = Color.Black, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    // Trek audio
                    Box(
                        Modifier
                            .padding(start = PLAYHEAD_PAD.dp)
                            .height(TRACK_H)
                    ) {
                        val m = p.music
                        if (m == null) {
                            Box(
                                Modifier
                                    .width(maxOf(totalDp, 220.dp))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(trackBg)
                                    .clickable(onClick = onAddAudio),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text("+  Tambahkan audio", fontSize = 12.sp, color = Color(0xFFB8B8C0), modifier = Modifier.padding(start = 10.dp))
                            }
                        } else {
                            Box(
                                Modifier
                                    .width((minOf(m.durationMs, p.totalMs) * DP_PER_MS).dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF1E8E7E)),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(
                                    "♪ ${m.name}",
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                            }
                        }
                    }
                    OverlayRow(st, OverlayKind.TEXT, "+  Tambahkan teks", Color(0xFFB8860B), trackBg, onAddText)
                    OverlayRow(st, OverlayKind.IMAGE, "+  Tambahkan overlay", Color(0xFF7E57C2), trackBg, onAddImage)
                }
            }
            // Kepala putar
            Box(
                Modifier
                    .padding(start = PLAYHEAD_PAD.dp)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White)
            )
        }
    }
}

@Composable
private fun SideIcon(glyph: String, bg: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(TRACK_H)
            .clip(RoundedCornerShape(6.dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, fontSize = 14.sp, color = Color(0xFFB8B8C0), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Ruler(totalMs: Long) {
    val totalSec = (totalMs / 1000).toInt()
    val step = when {
        totalSec <= 600 -> 2
        totalSec <= 3600 -> 10
        else -> 60
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(RULER_H)
    ) {
        var s = 0
        while (s <= totalSec + step) {
            val x = PLAYHEAD_PAD.dp + (s * 1000f * DP_PER_MS).dp
            Text(
                fmtTime(s * 1000L),
                fontSize = 10.sp,
                color = Color(0xFF9A9AA4),
                modifier = Modifier.offset(x = x - 12.dp, y = 2.dp),
            )
            Box(
                Modifier
                    .offset(x = x + (step * 500f * DP_PER_MS).dp - 1.5.dp, y = 8.dp)
                    .size(3.dp)
                    .background(Color(0xFF5A5A64), CircleShape)
            )
            s += step
        }
    }
}

@Composable
private fun ClipBlock(c: Clip, selected: Boolean, thumbs: List<ImageBitmap>?, st: EditorState) {
    val density = LocalDensity.current
    val pxPerMs = with(density) { DP_PER_MS.dp.toPx() }
    val widthDp = (c.durationMs * DP_PER_MS).dp
    val cur by rememberUpdatedState(c)

    Box(
        Modifier
            .width(widthDp)
            .height(VIDEO_H)
            .padding(horizontal = 0.5.dp)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF2A2A2E))
                .clipToBounds()
                .pointerInput(c.id) {
                    detectTapGestures {
                        st.selectedOverlayId = null
                        st.selectedClipId = if (st.selectedClipId == c.id) null else c.id
                    }
                }
        ) {
            if (!thumbs.isNullOrEmpty()) {
                Row(
                    Modifier
                        .fillMaxHeight()
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                ) {
                    val tiles = ceil(widthDp.value / TILE_DP).toInt().coerceAtLeast(1)
                    for (i in 0 until tiles) {
                        val outMs = (i + 0.5f) * TILE_DP / DP_PER_MS
                        val srcMs = c.trimStartMs + outMs * c.speed
                        val idx = (srcMs / c.sourceMs.coerceAtLeast(1L) * thumbs.size).toInt()
                            .coerceIn(0, thumbs.lastIndex)
                        Image(
                            bitmap = thumbs[idx],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(TILE_DP.dp, VIDEO_H),
                        )
                    }
                }
            }
            if (c.speed != 1f || c.volume == 0f) {
                Text(
                    (if (c.speed != 1f) "${fmtSpeed(c.speed)} " else "") + (if (c.volume == 0f) "🔇" else ""),
                    fontSize = 10.sp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(3.dp)
                        .background(Color(0x99000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp),
                )
            }
        }
        if (selected) {
            Box(
                Modifier
                    .fillMaxSize()
                    .border(2.dp, Color.White, RoundedCornerShape(6.dp))
            )
            TrimHandle(
                align = Alignment.CenterStart,
                onDrag = { dx ->
                    val dMs = dx / pxPerMs * cur.speed
                    st.updateClip(cur.id, live = true) {
                        val minSrc = (300 * it.speed).toLong()
                        it.copy(trimStartMs = (it.trimStartMs + dMs).toLong().coerceIn(0L, it.trimEndMs - minSrc))
                    }
                },
                onEnd = { st.endLive() },
            )
            TrimHandle(
                align = Alignment.CenterEnd,
                onDrag = { dx ->
                    val dMs = dx / pxPerMs * cur.speed
                    st.updateClip(cur.id, live = true) {
                        val minSrc = (300 * it.speed).toLong()
                        it.copy(trimEndMs = (it.trimEndMs + dMs).toLong().coerceIn(it.trimStartMs + minSrc, it.sourceMs))
                    }
                },
                onEnd = { st.endLive() },
            )
        }
    }
}

@Composable
private fun BoxScope.TrimHandle(align: Alignment, onDrag: (Float) -> Unit, onEnd: () -> Unit) {
    val cb by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    Box(
        Modifier
            .align(align)
            .width(16.dp)
            .fillMaxHeight()
            .background(Color.White, RoundedCornerShape(5.dp))
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = { end() },
                    onDragCancel = { end() },
                ) { change, dx ->
                    change.consume()
                    cb(dx)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(2.dp)
                .height(18.dp)
                .background(Color(0xFF777777), RoundedCornerShape(1.dp))
        )
    }
}

@Composable
private fun OverlayRow(
    st: EditorState,
    kind: OverlayKind,
    placeholder: String,
    color: Color,
    trackBg: Color,
    onAdd: () -> Unit,
) {
    val items = st.project.overlays.filter { it.kind == kind }
    Box(
        Modifier
            .fillMaxWidth()
            .height(TRACK_H)
    ) {
        if (items.isEmpty()) {
            Box(
                Modifier
                    .padding(start = PLAYHEAD_PAD.dp)
                    .width(maxOf((st.project.totalMs * DP_PER_MS).dp, 220.dp))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(trackBg)
                    .clickable(onClick = onAdd),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(placeholder, fontSize = 12.sp, color = Color(0xFFB8B8C0), modifier = Modifier.padding(start = 10.dp))
            }
        } else {
            items.forEach { o -> key(o.id) { OverlayBar(o, color, st) } }
        }
    }
}

@Composable
private fun OverlayBar(o: Overlay, color: Color, st: EditorState) {
    val density = LocalDensity.current
    val pxPerMs = with(density) { DP_PER_MS.dp.toPx() }
    val selected = st.selectedOverlayId == o.id
    Box(
        Modifier
            .offset(x = PLAYHEAD_PAD.dp + (o.startMs * DP_PER_MS).dp)
            .width((o.durationMs * DP_PER_MS).dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(6.dp))
            .background(color)
            .then(if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier)
            .pointerInput(o.id) {
                detectTapGestures {
                    st.selectedClipId = null
                    st.selectedOverlayId = if (st.selectedOverlayId == o.id) null else o.id
                }
            }
            .pointerInput(o.id) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        st.selectedClipId = null
                        st.selectedOverlayId = o.id
                    },
                    onDragEnd = { st.endLive() },
                    onDragCancel = { st.endLive() },
                ) { change, dx ->
                    change.consume()
                    st.updateOverlay(o.id, live = true) {
                        val maxStart = (st.project.totalMs - it.durationMs).coerceAtLeast(0L)
                        it.copy(startMs = (it.startMs + dx / pxPerMs).toLong().coerceIn(0L, maxStart))
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            if (o.kind == OverlayKind.TEXT) "T  ${o.text}" else "▣  Gambar",
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

fun fmtSpeed(s: Float): String = if (s % 1f == 0f) "${s.toInt()}x" else "${s}x"
