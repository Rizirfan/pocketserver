package com.pocketnode.movies

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.util.Locale

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

fun openInExternalPlayer(context: Context, url: String, title: String, ext: String) {
    val mime = when (ext.lowercase()) {
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        else -> "video/mp4"
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(url), mime)
        putExtra("title", title)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(intent, "Open with (VLC / MX Player recommended)")
    runCatching { context.startActivity(chooser) }
        .onFailure {
            Toast.makeText(context, "No video player app found (install VLC or MX Player)", Toast.LENGTH_LONG).show()
        }
}

private data class TrackOption(
    val label: String,
    val selected: Boolean,
    val group: Tracks.Group?,
    val trackIndex: Int,
)

@OptIn(UnstableApi::class)
@Composable
fun CinemaPlayerScreen(
    movie: MovieItem,
    streamUrl: String,
    startPositionMs: Long,
    okHttpClient: OkHttpClient,
    onSaveProgress: (Long, Long) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current

    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(startPositionMs) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var isDragging by remember { mutableStateOf(false) }
    var dragPosMs by remember { mutableLongStateOf(0L) }
    var fillScreen by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }

    val speeds = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    var speedIdx by remember { mutableIntStateOf(1) }

    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }

    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var seekTick by remember { mutableIntStateOf(0) }

    // Switch to landscape & immersive fullscreen while watching movies.
    DisposableEffect(Unit) {
        val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = originalOrientation
        }
    }

    val exoPlayer = remember(streamUrl) {
        val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        // LAN-tuned buffer: fast 1s start, 15s min, 60s read-ahead, 10s back-buffer.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 60_000, 1_000, 2_000)
            .setBackBuffer(10_000, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(Uri.parse(streamUrl)))
                if (startPositionMs > 0L) seekTo(startPositionMs)
                playWhenReady = true
                prepare()
            }
    }

    fun refreshTracks() {
        val tracks = exoPlayer.currentTracks
        val audio = mutableListOf<TrackOption>()
        val subs = mutableListOf<TrackOption>()
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    val fmt = group.getTrackFormat(i)
                    val lang = fmt.language?.let { Locale.forLanguageTag(it).displayLanguage }?.ifBlank { null }
                    val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else null
                    val codec = fmt.sampleMimeType?.substringAfter("/")?.uppercase()
                    val label = listOfNotNull(fmt.label, lang, ch, codec).joinToString(" · ").ifBlank { "Track ${audio.size + 1}" }
                    audio += TrackOption(label, group.isTrackSelected(i), group, i)
                }
            } else if (group.type == C.TRACK_TYPE_TEXT) {
                for (i in 0 until group.length) {
                    val fmt = group.getTrackFormat(i)
                    val lang = fmt.language?.let { Locale.forLanguageTag(it).displayLanguage }?.ifBlank { null }
                    val label = listOfNotNull(fmt.label, lang).joinToString(" · ").ifBlank { "Subtitle ${subs.size + 1}" }
                    subs += TrackOption(label, group.isTrackSelected(i), group, i)
                }
            }
        }
        audioTracks = audio
        subtitleTracks = subs
    }

    DisposableEffect(exoPlayer) {
        var retried = false
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) retried = false
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    errorMessage = null
                    refreshTracks()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTracks()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!retried) {
                    retried = true
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    exoPlayer.prepare()
                    exoPlayer.seekTo(pos)
                    exoPlayer.playWhenReady = true
                    return
                }
                errorMessage = "Playback issue (${error.errorCodeName}). For DD5.1/AC3 MKV files, tap External Player (VLC)."
                isBuffering = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            onSaveProgress(exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Update position/buffer bar and save resume progress every 3s.
    LaunchedEffect(exoPlayer) {
        var ticks = 0
        while (true) {
            if (!isDragging) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                bufferedMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                val d = exoPlayer.duration
                if (d > 0) durationMs = d
            }
            if (++ticks % 12 == 0 && durationMs > 0L) {
                onSaveProgress(positionMs, durationMs)
            }
            delay(250L)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isDragging, interactionTick, showAudioDialog, showSubtitleDialog) {
        if (controlsVisible && isPlaying && !isDragging && !showAudioDialog && !showSubtitleDialog && errorMessage == null) {
            delay(3_200L)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekTick) {
        if (seekFeedback != null) {
            delay(650L)
            seekFeedback = null
        }
    }

    fun seekBy(deltaMs: Long) {
        val d = exoPlayer.duration.coerceAtLeast(0L)
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, if (d > 0L) d else Long.MAX_VALUE)
        exoPlayer.seekTo(target)
        positionMs = target
        seekFeedback = if (deltaMs > 0) "+10s" else "-10s"
        seekTick++
        interactionTick++
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                        interactionTick++
                    },
                    onDoubleTap = { offset ->
                        if (offset.x < size.width / 2f) seekBy(-10_000L) else seekBy(10_000L)
                    },
                )
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            update = { pv ->
                pv.resizeMode = if (fillScreen) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                else AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(44.dp),
            )
        }

        seekFeedback?.let { label ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xAA000000))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }

        errorMessage?.let { msg ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xEE111827))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.Warning, null, tint = Color(0xFFFBBF24), modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(10.dp))
                Text(msg, color = Color.White, fontSize = 13.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { openInExternalPlayer(context, streamUrl, movie.cleanTitle, movie.ext) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    ) {
                        Icon(Icons.Rounded.OpenInNew, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open in VLC", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = onClose) {
                        Text("Back", color = Color.White)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            movie.cleanTitle,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = listOfNotNull(movie.year?.toString(), movie.language, movie.badges.take(3).joinToString(" · ").ifBlank { null })
                            .joinToString(" • ")
                        if (meta.isNotBlank()) {
                            Text(meta, color = Color(0xFFCBD5E1), fontSize = 11.sp, maxLines = 1)
                        }
                    }
                    TextButton(onClick = { openInExternalPlayer(context, streamUrl, movie.cleanTitle, movie.ext) }) {
                        Icon(Icons.Rounded.OpenInNew, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("VLC", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Center playback controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { seekBy(-10_000L) },
                        modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0x66000000)),
                    ) {
                        Icon(Icons.Rounded.Replay10, "Back 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    IconButton(
                        onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            interactionTick++
                        },
                        modifier = Modifier.size(68.dp).clip(CircleShape).background(Color.White),
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "Play/Pause",
                            tint = Color.Black,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                    IconButton(
                        onClick = { seekBy(10_000L) },
                        modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0x66000000)),
                    ) {
                        Icon(Icons.Rounded.Forward10, "Forward 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }

                // Bottom scrubber + track selectors
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    val activePos = if (isDragging) dragPosMs else positionMs
                    val maxDur = durationMs.coerceAtLeast(1L)
                    Slider(
                        value = (activePos.toFloat() / maxDur.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { frac ->
                            isDragging = true
                            dragPosMs = (frac * maxDur).toLong()
                            interactionTick++
                        },
                        onValueChangeFinished = {
                            exoPlayer.seekTo(dragPosMs)
                            positionMs = dragPosMs
                            isDragging = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color(0x55FFFFFF),
                        ),
                        modifier = Modifier.fillMaxWidth().height(26.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${formatTime(activePos)} / ${formatTime(durationMs)}",
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                refreshTracks()
                                showAudioDialog = true
                            }) {
                                Icon(Icons.Rounded.Audiotrack, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Audio", color = Color.White, fontSize = 12.sp)
                            }
                            TextButton(onClick = {
                                refreshTracks()
                                showSubtitleDialog = true
                            }) {
                                Icon(Icons.Rounded.Subtitles, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Subs", color = Color.White, fontSize = 12.sp)
                            }
                            TextButton(onClick = {
                                speedIdx = (speedIdx + 1) % speeds.size
                                exoPlayer.playbackParameters = PlaybackParameters(speeds[speedIdx])
                                interactionTick++
                            }) {
                                Text("${speeds[speedIdx]}x", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            IconButton(onClick = {
                                fillScreen = !fillScreen
                                interactionTick++
                            }) {
                                Icon(
                                    if (fillScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    "Aspect",
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAudioDialog) {
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            containerColor = Color(0xFF141922),
            title = { Text("Audio Track", color = Color.White) },
            text = {
                if (audioTracks.isEmpty()) {
                    Text(
                        "No decodable audio tracks reported. For DD5.1/AC3 audio inside MKV, use Open in VLC.",
                        color = Color(0xFFB9C4D6),
                        fontSize = 13.sp,
                    )
                } else {
                    Column {
                        audioTracks.forEach { opt ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        opt.group?.let { g ->
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                .buildUpon()
                                                .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, opt.trackIndex))
                                                .build()
                                        }
                                        showAudioDialog = false
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = opt.selected, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(opt.label, color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { openInExternalPlayer(context, streamUrl, movie.cleanTitle, movie.ext) }) {
                    Text("Open in VLC", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAudioDialog = false }) {
                    Text("Close", color = Color(0xFFCBD5E1))
                }
            },
        )
    }

    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            containerColor = Color(0xFF141922),
            title = { Text("Subtitles", color = Color.White) },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                showSubtitleDialog = false
                            }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = subtitleTracks.none { it.selected }, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Off", color = Color.White, fontSize = 14.sp)
                    }
                    subtitleTracks.forEach { opt ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    opt.group?.let { g ->
                                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                            .buildUpon()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, opt.trackIndex))
                                            .build()
                                    }
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = opt.selected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(opt.label, color = Color.White, fontSize = 14.sp)
                        }
                    }
                    if (subtitleTracks.isEmpty()) {
                        Text(
                            "No embedded subtitles detected by ExoPlayer.",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp, start = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) {
                    Text("Close", color = Color.White)
                }
            },
        )
    }
}
