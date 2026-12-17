@file:OptIn(UnstableApi::class, ExperimentalMaterial3Api::class)

package com.fatih.fatixvid

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class ToolMenu { ROOT, EDIT, AUDIO, TEXT, OVERLAY, EFFECT, FILTER, RATIO }
enum class ToolPanel { SPEED, VOLUME, MUSICVOL, TEXTSTYLE, IMGSIZE, DURATION }

data class TextDialog(val editId: Long?, val initial: String)

private val TEXT_COLORS = listOf(
    Color.White, Color.Black, Color(0xFFFFEB3B), Color(0xFFF44336),
    Color(0xFF4CAF50), Color(0xFF2DE2F5), Color(0xFFFF4081),
)

@Composable
fun EditorScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val st = remember { EditorState() }
    val snackbar = remember { SnackbarHostState() }
    val scroll = rememberScrollState()
    val pxPerMs = with(density) { DP_PER_MS.dp.toPx() }

    val player = remember { ExoPlayer.Builder(context).build() }
    val musicPlayer = remember { ExoPlayer.Builder(context).build() }
    var isPlaying by remember { mutableStateOf(false) }
    var curIndex by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(ToolMenu.ROOT) }
    var panel by remember { mutableStateOf<ToolPanel?>(null) }
    var fullscreen by remember { mutableStateOf(false) }
    var textDialog by remember { mutableStateOf<TextDialog?>(null) }
    var showExport by remember { mutableStateOf(false) }
    var exportRes by remember { mutableIntStateOf(720) }
    var exporting by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var expectedScroll by remember { mutableIntStateOf(-1) }
    val thumbs = remember { mutableStateMapOf<String, List<ImageBitmap>>() }
    val images = remember { mutableStateMapOf<String, Bitmap>() }

    val project = st.project
    val total = project.totalMs

    // ---------- Fungsi bantu ----------
    fun seekTimeline(t: Long) {
        val p = st.project
        if (p.clips.isEmpty()) return
        val (idx, local) = p.locate(t)
        val c = p.clips[idx]
        val maxPos = (c.trimEndMs - c.trimStartMs - 1).coerceAtLeast(0L)
        player.seekTo(idx, (local * c.speed).toLong().coerceIn(0L, maxPos))
        curIndex = idx
        if (p.music != null) musicPlayer.seekTo(t)
    }

    fun applyClip(idx: Int) {
        val c = st.project.clips.getOrNull(idx) ?: return
        player.playbackParameters = PlaybackParameters(c.speed)
        player.volume = c.volume.coerceIn(0f, 1f)
        player.setVideoEffects(Exporter.clipVisualEffects(c))
    }

    fun pausePlayback() {
        player.pause()
        musicPlayer.pause()
    }

    fun togglePlay() {
        if (st.project.clips.isEmpty()) return
        if (isPlaying) {
            pausePlayback()
            return
        }
        if (st.timeMs >= st.project.totalMs - 50) {
            st.timeMs = 0L
            seekTimeline(0L)
        }
        player.play()
        if (st.project.music != null) {
            musicPlayer.seekTo(st.timeMs)
            musicPlayer.play()
        }
    }

    fun newOverlay(kind: OverlayKind, text: String = "", uri: Uri? = null): Overlay {
        val tot = st.project.totalMs
        val start = st.timeMs.coerceAtMost((tot - 500L).coerceAtLeast(0L))
        val dur = minOf(3000L, (tot - start).coerceAtLeast(500L))
        return Overlay(
            id = st.newId(), kind = kind, text = text, imageUri = uri,
            startMs = start, durationMs = dur,
            size = if (kind == OverlayKind.TEXT) 72f else 0.4f,
            y = if (kind == OverlayKind.TEXT) 0.6f else 0f,
        )
    }

    fun notify(msg: String) {
        scope.launch { snackbar.showSnackbar(msg) }
    }

    // ---------- Pemilih berkas ----------
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val loaded = uris.mapNotNull { u -> MediaUtils.loadClip(context, u, st.newId()) }
                if (loaded.isEmpty()) {
                    snackbar.showSnackbar("Video tidak dapat dibaca")
                } else {
                    st.edit { pr -> pr.copy(clips = pr.clips + loaded) }
                }
            }
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val d = MediaUtils.audioDuration(context, uri)
                if (d <= 0L) {
                    snackbar.showSnackbar("Audio tidak dapat dibaca")
                } else {
                    val name = MediaUtils.displayName(context, uri)
                    st.edit { pr -> pr.copy(music = MusicTrack(uri, name, d)) }
                }
            }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = MediaUtils.decodeImage(context, uri, 1024)
                if (bmp == null) {
                    snackbar.showSnackbar("Gambar tidak dapat dibaca")
                } else {
                    images[uri.toString()] = bmp
                    st.addOverlay(newOverlay(OverlayKind.IMAGE, uri = uri))
                }
            }
        }
    }

    fun pickVideo() = videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    fun pickAudio() = audioPicker.launch("audio/*")
    fun pickImage() {
        if (st.project.clips.isEmpty()) {
            notify("Tambahkan video terlebih dahulu")
            return
        }
        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun addText() {
        if (st.project.clips.isEmpty()) {
            notify("Tambahkan video terlebih dahulu")
            return
        }
        textDialog = TextDialog(null, "")
    }

    fun startExport() {
        showExport = false
        exporting = true
        progress = 0f
        pausePlayback()
        val snapshot = st.project
        val imgs = images.toMap()
        exportJob = scope.launch {
            try {
                val result = Exporter.export(context, snapshot, imgs, exportRes) { progress = it }
                result.onSuccess { file ->
                    val saved = withContext(Dispatchers.IO) { Exporter.saveToGallery(context, file) }
                    file.delete()
                    exporting = false
                    snackbar.showSnackbar(
                        if (saved != null) "Tersimpan di Movies/Fati-X Vid" else "Gagal menyimpan ke galeri"
                    )
                }.onFailure { e ->
                    exporting = false
                    if (e !is CancellationException) {
                        snackbar.showSnackbar("Ekspor gagal: ${e.message ?: "kesalahan tidak diketahui"}")
                    }
                }
            } finally {
                exporting = false
            }
        }
    }

    // ---------- Pemutar ----------
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                curIndex = player.currentMediaItemIndex
                applyClip(curIndex)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    musicPlayer.pause()
                    st.timeMs = st.project.totalMs
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            musicPlayer.release()
        }
    }

    // Daftar putar mengikuti klip (dengan jeda singkat agar geser trim tidak membebani pemutar)
    val playlistKey = project.clips.map { Triple(it.id, it.trimStartMs, it.trimEndMs) }
    LaunchedEffect(playlistKey) {
        delay(120)
        val clips = st.project.clips
        if (clips.isEmpty()) {
            player.clearMediaItems()
            st.timeMs = 0L
            return@LaunchedEffect
        }
        val items = clips.map { c ->
            MediaItem.Builder()
                .setUri(c.uri)
                .setMediaId(c.id.toString())
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.trimStartMs)
                        .setEndPositionMs(c.trimEndMs)
                        .build()
                )
                .build()
        }
        val (idx, local) = st.project.locate(st.timeMs)
        val c = clips[idx]
        val maxPos = (c.trimEndMs - c.trimStartMs - 1).coerceAtLeast(0L)
        player.setMediaItems(items, idx, (local * c.speed).toLong().coerceIn(0L, maxPos))
        player.prepare()
        curIndex = idx
        applyClip(idx)
    }

    LaunchedEffect(curIndex, project.clips.getOrNull(curIndex)) {
        applyClip(curIndex)
    }

    val musicUri = project.music?.uri
    LaunchedEffect(musicUri) {
        if (musicUri == null) {
            musicPlayer.clearMediaItems()
        } else {
            musicPlayer.setMediaItem(MediaItem.fromUri(musicUri))
            musicPlayer.prepare()
            musicPlayer.playWhenReady = false
            musicPlayer.seekTo(st.timeMs)
        }
    }
    LaunchedEffect(project.music?.volume) {
        musicPlayer.volume = (project.music?.volume ?: 1f).coerceIn(0f, 1f)
    }

    // Thumbnail & gambar
    val sourceKey = project.clips.map { it.uri }.distinct()
    LaunchedEffect(sourceKey) {
        for (u in sourceKey) {
            val k = u.toString()
            if (thumbs[k] == null) {
                val dur = st.project.clips.firstOrNull { it.uri == u }?.sourceMs ?: continue
                thumbs[k] = MediaUtils.loadThumbs(context, u, dur)
            }
        }
    }

    // Waktu berjalan saat memutar
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            val p = st.project
            val idx = player.currentMediaItemIndex
            val c = p.clips.getOrNull(idx)
            if (c != null) {
                curIndex = idx
                st.timeMs = (p.offsetOf(idx) + player.currentPosition / c.speed).toLong()
                    .coerceIn(0L, p.totalMs)
                val target = (st.timeMs * pxPerMs).roundToInt()
                expectedScroll = target
                scroll.scrollTo(target)
            }
            delay(33)
        }
    }

    // Sinkronkan scroll saat waktu berubah dari luar (split, undo, dll.)
    LaunchedEffect(pxPerMs) {
        snapshotFlow { st.timeMs }.collect { t ->
            if (!isPlaying && !scroll.isScrollInProgress) {
                val target = (t * pxPerMs).roundToInt()
                if (target != scroll.value) {
                    expectedScroll = target
                    scroll.scrollTo(target)
                }
            }
        }
    }

    // Geser timeline oleh pengguna -> pindahkan posisi putar
    LaunchedEffect(pxPerMs) {
        snapshotFlow { scroll.value }.collect { v ->
            if (v == expectedScroll) return@collect
            if (st.project.clips.isEmpty()) return@collect
            if (isPlaying) pausePlayback()
            val t = (v / pxPerMs).toLong().coerceIn(0L, st.project.totalMs)
            st.timeMs = t
            seekTimeline(t)
        }
    }

    val clipTarget = project.clips.firstOrNull { it.id == st.selectedClipId } ?: project.clips.getOrNull(curIndex)
    val selOv = project.overlays.firstOrNull { it.id == st.selectedOverlayId }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // ----- Bilah atas -----
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Fati-X Vid", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = project.clips.isNotEmpty() && !exporting,
                    onClick = { showExport = true },
                ) { Text("Ekspor") }
            }

            // ----- Pratinjau -----
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (project.clips.isEmpty()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Proyek baru", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Pilih satu atau beberapa video untuk mulai mengedit.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        Button(onClick = { pickVideo() }) { Text("+  Tambah video") }
                    }
                } else {
                    val original = project.ratio == Ratio.ORIGINAL
                    Box(
                        Modifier
                            .aspectRatio(project.aspect)
                            .background(Color.Black)
                            .clipToBounds()
                            .pointerInput(st.selectedOverlayId) {
                                val id = st.selectedOverlayId ?: return@pointerInput
                                detectDragGestures(
                                    onDragEnd = { st.endLive() },
                                    onDragCancel = { st.endLive() },
                                ) { change, drag ->
                                    change.consume()
                                    st.updateOverlay(id, live = true) {
                                        it.copy(
                                            x = (it.x + drag.x / size.width * 2f).coerceIn(-1f, 1f),
                                            y = (it.y + drag.y / size.height * 2f).coerceIn(-1f, 1f),
                                        )
                                    }
                                }
                            }
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    this.player = player
                                    useController = false
                                }
                            },
                            update = {
                                it.resizeMode = if (original) AspectRatioFrameLayout.RESIZE_MODE_FIT
                                else AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            },
                        )
                        Canvas(Modifier.fillMaxSize()) {
                            val w = size.width.toInt()
                            val h = size.height.toInt()
                            val t = st.timeMs
                            var selRect: android.graphics.RectF? = null
                            drawIntoCanvas { c ->
                                project.overlays.forEach { o ->
                                    if (t >= o.startMs && t < o.startMs + o.durationMs) {
                                        val r = drawOverlayItem(c.nativeCanvas, w, h, o, images)
                                        if (r != null && o.id == st.selectedOverlayId) selRect = r
                                    }
                                }
                            }
                            selRect?.let { r ->
                                drawRect(
                                    color = Color.White,
                                    topLeft = Offset(r.left, r.top),
                                    size = Size(r.width(), r.height()),
                                    style = Stroke(width = 2f),
                                )
                            }
                        }
                    }
                }
            }

            // ----- Kontrol pemutaran -----
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    GlyphButton("⛶") { fullscreen = !fullscreen }
                    TimeText(st, total)
                }
                GlyphButton(if (isPlaying) "❚❚" else "▶", enabled = project.clips.isNotEmpty(), size = 24.sp) { togglePlay() }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    GlyphButton("↶", enabled = st.canUndo) { pausePlayback(); st.undo() }
                    GlyphButton("↷", enabled = st.canRedo) { pausePlayback(); st.redo() }
                }
            }

            if (!fullscreen) {
                Timeline(
                    st = st,
                    scroll = scroll,
                    thumbs = thumbs,
                    onAddVideo = { pickVideo() },
                    onAddAudio = { pickAudio() },
                    onAddText = { addText() },
                    onAddImage = { pickImage() },
                    onToggleMute = {
                        st.edit { pr ->
                            val mute = pr.clips.any { it.volume > 0f }
                            pr.copy(clips = pr.clips.map { it.copy(volume = if (mute) 0f else 1f) })
                        }
                    },
                )

                // ----- Panel & toolbar -----
                when (menu) {
                    ToolMenu.FILTER -> PanelBox("Filter", onClose = { menu = ToolMenu.ROOT }) {
                        if (clipTarget == null) {
                            Hint("Tambahkan video terlebih dahulu")
                        } else {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VidFilter.values().forEach { f ->
                                    FilterChip(
                                        selected = clipTarget.filter == f,
                                        onClick = { st.updateClip(clipTarget.id) { it.copy(filter = f) } },
                                        label = { Text(f.label) },
                                    )
                                }
                            }
                            Hint("Berlaku untuk klip yang dipilih / di posisi kepala putar")
                        }
                    }

                    ToolMenu.EFFECT -> PanelBox("Efek - Penyesuaian", onClose = { menu = ToolMenu.ROOT }) {
                        if (clipTarget == null) {
                            Hint("Tambahkan video terlebih dahulu")
                        } else {
                            LabeledSlider("Kecerahan", "${(clipTarget.brightness * 100).roundToInt()}", clipTarget.brightness, -0.6f..0.6f,
                                { v -> st.updateClip(clipTarget.id, live = true) { it.copy(brightness = v) } }, { st.endLive() })
                            LabeledSlider("Kontras", "${(clipTarget.contrast * 100).roundToInt()}", clipTarget.contrast, -0.6f..0.6f,
                                { v -> st.updateClip(clipTarget.id, live = true) { it.copy(contrast = v) } }, { st.endLive() })
                            LabeledSlider("Saturasi", "${(clipTarget.saturation * 100).roundToInt()}", clipTarget.saturation, -1f..1f,
                                { v -> st.updateClip(clipTarget.id, live = true) { it.copy(saturation = v) } }, { st.endLive() })
                            TextButton(onClick = {
                                st.updateClip(clipTarget.id) { it.copy(brightness = 0f, contrast = 0f, saturation = 0f) }
                            }) { Text("Atur ulang") }
                        }
                    }

                    ToolMenu.RATIO -> PanelBox("Rasio", onClose = { menu = ToolMenu.ROOT }) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Ratio.values().forEach { r ->
                                FilterChip(
                                    selected = project.ratio == r,
                                    onClick = { st.setRatio(r) },
                                    label = { Text(r.label) },
                                )
                            }
                        }
                        Hint("Rasio berlaku untuk seluruh proyek")
                    }

                    else -> {
                        val pn = panel
                        if (pn != null) {
                            val title = when (pn) {
                                ToolPanel.SPEED -> "Kecepatan"
                                ToolPanel.VOLUME -> "Volume klip"
                                ToolPanel.MUSICVOL -> "Volume musik"
                                ToolPanel.TEXTSTYLE -> "Gaya teks"
                                ToolPanel.IMGSIZE -> "Ukuran gambar"
                                ToolPanel.DURATION -> "Durasi"
                            }
                            PanelBox(title, onClose = { panel = null }) {
                                when (pn) {
                                    ToolPanel.SPEED -> {
                                        if (clipTarget == null) Hint("Pilih klip") else
                                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f).forEach { s ->
                                                    FilterChip(
                                                        selected = clipTarget.speed == s,
                                                        onClick = { st.updateClip(clipTarget.id) { it.copy(speed = s) } },
                                                        label = { Text(fmtSpeed(s)) },
                                                    )
                                                }
                                            }
                                    }
                                    ToolPanel.VOLUME -> {
                                        if (clipTarget == null) Hint("Pilih klip") else
                                            LabeledSlider("Volume", "${(clipTarget.volume * 100).roundToInt()}%", clipTarget.volume, 0f..2f,
                                                { v -> st.updateClip(clipTarget.id, live = true) { it.copy(volume = v) } }, { st.endLive() })
                                    }
                                    ToolPanel.MUSICVOL -> {
                                        val m = project.music
                                        if (m == null) Hint("Belum ada musik") else
                                            LabeledSlider("Volume", "${(m.volume * 100).roundToInt()}%", m.volume, 0f..2f,
                                                { v -> st.updateMusic(live = true) { it.copy(volume = v) } }, { st.endLive() })
                                    }
                                    ToolPanel.TEXTSTYLE -> {
                                        if (selOv == null || selOv.kind != OverlayKind.TEXT) Hint("Pilih teks di lini masa") else {
                                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                TEXT_COLORS.forEach { col ->
                                                    Box(
                                                        Modifier
                                                            .size(30.dp)
                                                            .background(col, CircleShape)
                                                            .border(
                                                                if (selOv.color == col.toArgb()) 3.dp else 1.dp,
                                                                if (selOv.color == col.toArgb()) MaterialTheme.colorScheme.primary else Color.Gray,
                                                                CircleShape,
                                                            )
                                                            .clickable { st.updateOverlay(selOv.id) { it.copy(color = col.toArgb()) } }
                                                    )
                                                }
                                                Text("Tebal", fontSize = 13.sp)
                                                Switch(checked = selOv.bold, onCheckedChange = { b -> st.updateOverlay(selOv.id) { it.copy(bold = b) } })
                                            }
                                            LabeledSlider("Ukuran", "${selOv.size.roundToInt()}", selOv.size, 30f..200f,
                                                { v -> st.updateOverlay(selOv.id, live = true) { it.copy(size = v) } }, { st.endLive() })
                                        }
                                    }
                                    ToolPanel.IMGSIZE -> {
                                        if (selOv == null || selOv.kind != OverlayKind.IMAGE) Hint("Pilih gambar di lini masa") else
                                            LabeledSlider("Ukuran", "${(selOv.size * 100).roundToInt()}%", selOv.size, 0.05f..1f,
                                                { v -> st.updateOverlay(selOv.id, live = true) { it.copy(size = v) } }, { st.endLive() })
                                    }
                                    ToolPanel.DURATION -> {
                                        if (selOv == null) Hint("Pilih teks atau gambar di lini masa") else {
                                            val maxD = maxOf(600f, (total - selOv.startMs).toFloat())
                                            LabeledSlider("Durasi", "%.1f dtk".format(selOv.durationMs / 1000f), selOv.durationMs.toFloat(), 500f..maxD,
                                                { v -> st.updateOverlay(selOv.id, live = true) { it.copy(durationMs = v.toLong()) } }, { st.endLive() })
                                        }
                                    }
                                }
                            }
                        }
                        ToolbarRow {
                            when (menu) {
                                ToolMenu.ROOT -> {
                                    ToolItem("✂", "Edit") { menu = ToolMenu.EDIT }
                                    ToolItem("♪", "Audio") { menu = ToolMenu.AUDIO }
                                    ToolItem("T", "Teks") { menu = ToolMenu.TEXT }
                                    ToolItem("✦", "Efek") { menu = ToolMenu.EFFECT }
                                    ToolItem("▣", "Overlay") { menu = ToolMenu.OVERLAY }
                                    ToolItem("◐", "Filter") { menu = ToolMenu.FILTER }
                                    ToolItem("▭", "Rasio") { menu = ToolMenu.RATIO }
                                }
                                ToolMenu.EDIT -> {
                                    val has = clipTarget != null
                                    ToolItem("‹", "Kembali") { menu = ToolMenu.ROOT; panel = null }
                                    ToolItem("✂", "Bagi", has) {
                                        pausePlayback()
                                        if (!st.splitAtPlayhead()) notify("Posisi terlalu dekat dengan tepi klip")
                                    }
                                    ToolItem("⏩", "Kecepatan", has, panel == ToolPanel.SPEED) { panel = ToolPanel.SPEED }
                                    ToolItem("🔊", "Volume", has, panel == ToolPanel.VOLUME) { panel = ToolPanel.VOLUME }
                                    ToolItem("⟳", "Putar", has) { clipTarget?.let { c -> st.updateClip(c.id) { it.copy(rotation = (it.rotation + 90) % 360) } } }
                                    ToolItem("⇋", "Cermin", has) { clipTarget?.let { c -> st.updateClip(c.id) { it.copy(flipH = !it.flipH) } } }
                                    ToolItem("❐", "Duplikat", has) { clipTarget?.let { st.duplicateClip(it.id) } }
                                    ToolItem("✕", "Hapus", has) { clipTarget?.let { st.deleteClip(it.id) } }
                                }
                                ToolMenu.AUDIO -> {
                                    val hasMusic = project.music != null
                                    ToolItem("‹", "Kembali") { menu = ToolMenu.ROOT; panel = null }
                                    ToolItem("♪", "Musik") { pickAudio() }
                                    ToolItem("🔊", "Volume musik", hasMusic, panel == ToolPanel.MUSICVOL) { panel = ToolPanel.MUSICVOL }
                                    ToolItem("✕", "Hapus musik", hasMusic) { st.edit { it.copy(music = null) } }
                                    ToolItem("🔇", "Bisukan video", project.clips.isNotEmpty()) {
                                        st.edit { pr ->
                                            val mute = pr.clips.any { it.volume > 0f }
                                            pr.copy(clips = pr.clips.map { it.copy(volume = if (mute) 0f else 1f) })
                                        }
                                    }
                                }
                                ToolMenu.TEXT -> {
                                    val isText = selOv?.kind == OverlayKind.TEXT
                                    ToolItem("‹", "Kembali") { menu = ToolMenu.ROOT; panel = null }
                                    ToolItem("T", "Tambah teks") { addText() }
                                    ToolItem("✎", "Ubah", isText) { selOv?.let { textDialog = TextDialog(it.id, it.text) } }
                                    ToolItem("Aa", "Gaya", isText, panel == ToolPanel.TEXTSTYLE) { panel = ToolPanel.TEXTSTYLE }
                                    ToolItem("⏱", "Durasi", isText, panel == ToolPanel.DURATION) { panel = ToolPanel.DURATION }
                                    ToolItem("❐", "Duplikat", isText) { selOv?.let { st.duplicateOverlay(it.id) } }
                                    ToolItem("✕", "Hapus", isText) { selOv?.let { st.deleteOverlay(it.id) } }
                                }
                                ToolMenu.OVERLAY -> {
                                    val isImg = selOv?.kind == OverlayKind.IMAGE
                                    ToolItem("‹", "Kembali") { menu = ToolMenu.ROOT; panel = null }
                                    ToolItem("▣", "Tambah gambar") { pickImage() }
                                    ToolItem("⤡", "Ukuran", isImg, panel == ToolPanel.IMGSIZE) { panel = ToolPanel.IMGSIZE }
                                    ToolItem("⏱", "Durasi", isImg, panel == ToolPanel.DURATION) { panel = ToolPanel.DURATION }
                                    ToolItem("❐", "Duplikat", isImg) { selOv?.let { st.duplicateOverlay(it.id) } }
                                    ToolItem("✕", "Hapus", isImg) { selOv?.let { st.deleteOverlay(it.id) } }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------- Dialog ----------
    textDialog?.let { d ->
        var value by remember(d) { mutableStateOf(d.initial) }
        AlertDialog(
            onDismissRequest = { textDialog = null },
            title = { Text(if (d.editId == null) "Tambah teks" else "Ubah teks") },
            text = {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val txt = value.trim()
                    if (txt.isNotEmpty()) {
                        val editId = d.editId
                        if (editId == null) {
                            st.addOverlay(newOverlay(OverlayKind.TEXT, txt))
                        } else {
                            st.updateOverlay(editId) { it.copy(text = txt) }
                        }
                    }
                    textDialog = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { textDialog = null }) { Text("Batal") } },
        )
    }

    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("Ekspor video") },
            text = {
                Column {
                    Text("Resolusi (sisi terpendek)", fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(480, 720, 1080).forEach { r ->
                            FilterChip(selected = exportRes == r, onClick = { exportRes = r }, label = { Text("${r}p") })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Durasi ${fmtTime(total)}  -  ${project.ratio.label}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { startExport() }) { Text("Mulai") } },
            dismissButton = { TextButton(onClick = { showExport = false }) { Text("Batal") } },
        )
    }

    if (exporting) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Mengekspor...") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(progress * 100).toInt()}%")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    exportJob?.cancel()
                    exporting = false
                }) { Text("Batal") }
            },
        )
    }
}

// ---------------- Komponen kecil ----------------

@Composable
private fun TimeText(st: EditorState, total: Long) {
    Row {
        Text(fmtTime(st.timeMs), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(" / ${fmtTime(total)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GlyphButton(glyph: String, enabled: Boolean = true, size: TextUnit = 22.sp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, fontSize = size, color = if (enabled) Color.White else Color(0x55FFFFFF))
    }
}

@Composable
private fun ToolbarRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF161618))
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 6.dp),
        content = content,
    )
}

@Composable
private fun ToolItem(
    glyph: String,
    label: String,
    enabled: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = when {
        !enabled -> Color(0x55FFFFFF)
        active -> MaterialTheme.colorScheme.primary
        else -> Color.White
    }
    Column(
        Modifier
            .width(76.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(glyph, fontSize = 22.sp, color = tint)
        Text(label, fontSize = 12.sp, color = tint, maxLines = 1)
    }
}

@Composable
private fun PanelBox(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF1B1B1E))
            .padding(horizontal = 14.dp, vertical = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            GlyphButton("✓", onClick = onClose)
        }
        content()
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, fontSize = 12.sp, color = Color(0xFF9A9AA4), modifier = Modifier.padding(vertical = 4.dp))
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.width(78.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            onValueChangeFinished = onDone,
            modifier = Modifier.weight(1f),
        )
        Text(valueText, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
    }
}
