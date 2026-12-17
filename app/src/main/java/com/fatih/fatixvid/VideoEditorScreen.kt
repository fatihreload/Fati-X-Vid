@file:OptIn(UnstableApi::class, ExperimentalMaterial3Api::class)

package com.fatih.fatixvid

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun fmt(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

@Composable
fun VideoEditorScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var settings by remember { mutableStateOf(EditSettings()) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    val player = remember { ExoPlayer.Builder(context).build() }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && durationMs == 0L) {
                    val d = player.duration
                    if (d > 0) {
                        durationMs = d
                        settings = settings.copy(trimStartMs = 0L, trimEndMs = d)
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            videoUri = uri
            settings = EditSettings()
            durationMs = 0L
            positionMs = 0L
        }
    }

    fun pickVideo() {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    LaunchedEffect(videoUri) {
        val uri = videoUri ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = false
    }

    LaunchedEffect(settings.speed) {
        player.playbackParameters = PlaybackParameters(settings.speed)
    }
    LaunchedEffect(settings.muted) {
        player.volume = if (settings.muted) 0f else 1f
    }
    LaunchedEffect(settings.rotation, settings.filter) {
        player.setVideoEffects(VideoExporter.visualEffects(settings))
    }

    // Menjaga pemutaran di dalam rentang potongan.
    LaunchedEffect(isPlaying, settings.trimStartMs, settings.trimEndMs) {
        while (isPlaying) {
            val pos = player.currentPosition
            positionMs = pos
            if (settings.trimEndMs > 0 && pos >= settings.trimEndMs) {
                player.pause()
                player.seekTo(settings.trimStartMs)
                positionMs = settings.trimStartMs
            }
            delay(100)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Fati-X Vid",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (videoUri != null) {
                    OutlinedButton(onClick = { pickVideo() }, enabled = !exporting) {
                        Text("Ganti Video")
                    }
                }
            }

            if (videoUri == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Editor video sederhana",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Potong, ubah kecepatan, putar, bisukan, dan beri filter.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(onClick = { pickVideo() }) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("Pilih Video")
                        }
                    }
                }
            } else {
                // Pratinjau
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${fmt(positionMs)} / ${fmt(durationMs)}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        enabled = !exporting && durationMs > 0,
                        onClick = {
                            if (isPlaying) {
                                player.pause()
                            } else {
                                val p = player.currentPosition
                                if (p < settings.trimStartMs || p >= settings.trimEndMs - 50) {
                                    player.seekTo(settings.trimStartMs)
                                }
                                player.play()
                            }
                        },
                    ) {
                        Text(if (isPlaying) "Jeda" else "Putar")
                    }
                }

                // Potong
                ToolCard("Potong (Trim)") {
                    if (durationMs > 0) {
                        RangeSlider(
                            value = settings.trimStartMs.toFloat()..settings.trimEndMs.toFloat(),
                            onValueChange = { r ->
                                val st = r.start.toLong()
                                val en = r.endInclusive.toLong()
                                if (en - st >= 500) {
                                    val startMoved = st != settings.trimStartMs
                                    settings = settings.copy(trimStartMs = st, trimEndMs = en)
                                    player.seekTo(if (startMoved) st else (en - 500).coerceAtLeast(st))
                                    positionMs = player.currentPosition
                                }
                            },
                            valueRange = 0f..durationMs.toFloat(),
                            enabled = !exporting,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Mulai ${fmt(settings.trimStartMs)}", fontSize = 13.sp)
                            Text(
                                "Durasi ${fmt(settings.trimEndMs - settings.trimStartMs)}",
                                fontSize = 13.sp,
                            )
                            Text("Selesai ${fmt(settings.trimEndMs)}", fontSize = 13.sp)
                        }
                    } else {
                        Text("Memuat video...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // Kecepatan
                ToolCard("Kecepatan") {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(0.5f, 0.75f, 1f, 1.5f, 2f, 3f).forEach { sp ->
                            FilterChip(
                                selected = settings.speed == sp,
                                enabled = !exporting,
                                onClick = { settings = settings.copy(speed = sp) },
                                label = { Text("${sp}x") },
                            )
                        }
                    }
                }

                // Filter
                ToolCard("Filter") {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VidFilter.values().forEach { f ->
                            FilterChip(
                                selected = settings.filter == f,
                                enabled = !exporting,
                                onClick = { settings = settings.copy(filter = f) },
                                label = { Text(f.label) },
                            )
                        }
                    }
                }

                // Putar & suara
                ToolCard("Putar & Suara") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OutlinedButton(
                            enabled = !exporting,
                            onClick = { settings = settings.copy(rotation = (settings.rotation + 90) % 360) },
                        ) {
                            Text("Putar 90° (${settings.rotation}°)")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Bisukan", modifier = Modifier.padding(end = 8.dp))
                            Switch(
                                checked = settings.muted,
                                enabled = !exporting,
                                onCheckedChange = { settings = settings.copy(muted = it) },
                            )
                        }
                    }
                }

                // Ekspor
                if (exporting) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Mengekspor... ${(progress * 100).toInt()}%",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    enabled = !exporting && durationMs > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    onClick = {
                        val uri = videoUri ?: return@Button
                        scope.launch {
                            exporting = true
                            progress = 0f
                            player.pause()
                            val result = VideoExporter.export(
                                context, uri, settings, durationMs,
                            ) { progress = it }
                            result.onSuccess { file ->
                                val saved = withContext(Dispatchers.IO) {
                                    VideoExporter.saveToGallery(context, file)
                                }
                                file.delete()
                                exporting = false
                                snackbar.showSnackbar(
                                    if (saved != null) "Tersimpan di Movies/Fati-X Vid"
                                    else "Gagal menyimpan ke galeri",
                                )
                            }.onFailure { e ->
                                exporting = false
                                snackbar.showSnackbar("Ekspor gagal: ${e.message ?: "kesalahan tidak diketahui"}")
                            }
                            exporting = false
                        }
                    },
                ) {
                    Text("Ekspor Video", color = Color.Black, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ToolCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}
