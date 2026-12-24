package com.pocketnode.agent.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pocketnode.core.ui.components.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AViewerBg = Color(0xFF000000)
private val AViewerGlass = Color(0xCC111111)
private val AViewerGlassBorder = Color(0x2EFFFFFF)
private val AViewerAccent = Color(0xFFFFFFFF)
private val AViewerTextPrimary = Color(0xFFFFFFFF)
private val AViewerTextMuted = Color(0xFFB0B0B0)
private val AViewerScrimTop = Brush.verticalGradient(listOf(Color(0xD9000000), Color(0x66000000), Color.Transparent))
private val AViewerScrimBottom = Brush.verticalGradient(listOf(Color.Transparent, Color(0x88000000), Color(0xE6000000)))

private fun Context.findAgentActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun formatAgentDuration(ms: Long): String {
    val totalSec = ms.coerceAtLeast(0L) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun decodeSampledBitmap(file: File, maxDim: Int = 2048): Bitmap? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()
}

private fun openExternally(context: Context, file: File) {
    runCatching {
        val openUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(openUri, context.contentResolver.getType(openUri) ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open file"))
    }
}

@OptIn(UnstableApi::class)
@Composable
fun AgentMediaViewerDialog(file: File, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findAgentActivity() }
    val ext = file.name.substringAfterLast('.', "").lowercase(Locale.US)
    val isImage = ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif")
    val isVideo = ext in setOf("mp4", "mkv", "webm", "mov", "3gp", "m4v", "avi")
    val isAudio = ext in setOf("mp3", "wav", "flac", "m4a", "aac", "ogg", "opus")
    var showInfo by remember { mutableStateOf(false) }

    val view = LocalView.current
    DisposableEffect(Unit) {
        val orig = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (isVideo) {
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = orig
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AViewerBg),
        ) {
            when {
                isImage -> AgentImageViewer(
                    file = file,
                    showInfo = showInfo,
                    onToggleInfo = { showInfo = !showInfo },
                    onOpenExternal = { openExternally(context, file) },
                    onDismiss = onDismiss,
                )

                isVideo -> AgentVideoPlayer(
                    file = file,
                    activity = activity,
                    onToggleInfo = { showInfo = !showInfo },
                    onOpenExternal = { openExternally(context, file) },
                    onDismiss = onDismiss,
                )

                isAudio -> AgentAudioPlayer(
                    file = file,
                    onToggleInfo = { showInfo = !showInfo },
                    onOpenExternal = { openExternally(context, file) },
                    onDismiss = onDismiss,
                )

                else -> {
                    AgentViewerTopBar(
                        title = file.name,
                        subtitle = formatBytes(file.length()),
                        badgeText = null,
                        onDismiss = onDismiss,
                        onToggleInfo = { showInfo = !showInfo },
                        onOpenExternal = { openExternally(context, file) },
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    AgentMessageCard(
                        icon = Icons.Outlined.InsertDriveFile,
                        title = "Open in external app",
                        message = "This file type (${ext.uppercase(Locale.US).ifBlank { "FILE" }}) opens in your default viewer.",
                        actionLabel = "Open file",
                        onAction = { openExternally(context, file) },
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = showInfo,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240)) { it / 2 },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 2 },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                AgentFileInfoSheet(file = file, onClose = { showInfo = false })
            }
        }
    }
}

@Composable
private fun AgentImageViewer(
    file: File,
    showInfo: Boolean,
    onToggleInfo: () -> Unit,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    var chromeVisible by remember { mutableStateOf(true) }
    var loaded by remember(file.absolutePath) { mutableStateOf(false) }
    var bitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(file.absolutePath) {
        bitmap = withContext(Dispatchers.IO) { decodeSampledBitmap(file) }
        loaded = true
    }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var targetScale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var targetOffset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "agentImgZoom",
    )
    val offsetX by animateFloatAsState(
        targetValue = targetOffset.x,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "agentImgPanX",
    )
    val offsetY by animateFloatAsState(
        targetValue = targetOffset.y,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "agentImgPanY",
    )

    fun clampOffset(raw: Offset, s: Float): Offset {
        if (s <= 1.01f) return Offset.Zero
        val maxX = (containerSize.width * (s - 1f)) / 2f
        val maxY = (containerSize.height * (s - 1f)) / 2f
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    val extLabel = file.name.substringAfterLast('.', "").uppercase(Locale.US).ifBlank { "IMAGE" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .pointerInput(file.absolutePath) {
                detectTapGestures(
                    onTap = { chromeVisible = !chromeVisible },
                    onDoubleTap = { tap ->
                        if (targetScale > 1.2f) {
                            targetScale = 1f
                            targetOffset = Offset.Zero
                        } else {
                            val newScale = 2.6f
                            val desired = Offset(
                                (containerSize.width / 2f - tap.x) * (newScale - 1f) * 0.6f,
                                (containerSize.height / 2f - tap.y) * (newScale - 1f) * 0.6f,
                            )
                            targetScale = newScale
                            targetOffset = clampOffset(desired, newScale)
                        }
                    },
                )
            }
            .pointerInput(file.absolutePath) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (targetScale * zoom).coerceIn(1f, 5f)
                    val nextOffset = if (nextScale <= 1.01f) Offset.Zero else clampOffset(targetOffset + pan, nextScale)
                    targetScale = nextScale
                    targetOffset = nextOffset
                }
            },
    ) {
        when {
            !loaded -> {
                CircularProgressIndicator(
                    color = AViewerAccent,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.align(Alignment.Center).size(34.dp),
                )
            }
            bitmap == null -> {
                AgentMessageCard(
                    icon = Icons.Outlined.BrokenImage,
                    title = "Couldn't load image",
                    message = "Open it in your default gallery app instead.",
                    actionLabel = "Open in gallery",
                    onAction = onOpenExternal,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            }
            else -> {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = file.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        },
                )
            }
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            AgentViewerTopBar(
                title = file.name,
                subtitle = "${formatBytes(file.length())} • $extLabel",
                badgeText = if (targetScale > 1.05f) String.format(Locale.US, "%.1f×", targetScale) else null,
                onDismiss = onDismiss,
                onToggleInfo = onToggleInfo,
                onOpenExternal = onOpenExternal,
            )
        }

        AnimatedVisibility(
            visible = chromeVisible && !showInfo,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(28.dp))
                    .background(AViewerGlass)
                    .border(1.dp, AViewerGlassBorder, RoundedCornerShape(28.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AgentPillAction(Icons.Outlined.OpenInNew, "Open", onOpenExternal)
                AgentPillAction(
                    icon = if (targetScale > 1.2f) Icons.Outlined.ZoomOutMap else Icons.Outlined.ZoomIn,
                    label = if (targetScale > 1.2f) "Reset" else "Zoom",
                    onClick = {
                        if (targetScale > 1.2f) {
                            targetScale = 1f
                            targetOffset = Offset.Zero
                        } else {
                            targetScale = 2.5f
                        }
                    },
                )
                AgentPillAction(Icons.Outlined.Info, "Info", onToggleInfo)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AgentVideoPlayer(
    file: File,
    activity: Activity?,
    onToggleInfo: () -> Unit,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorMsg by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var isDraggingSeek by remember { mutableStateOf(false) }
    var dragSeekMs by remember { mutableLongStateOf(0L) }
    var isMuted by remember { mutableStateOf(false) }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var fillScreen by remember { mutableStateOf(false) }
    val speeds = remember { listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f) }
    var speedIndex by remember { mutableIntStateOf(1) }

    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var seekFeedbackRight by remember { mutableStateOf(true) }
    var seekFeedbackNonce by remember { mutableIntStateOf(0) }
    var interactionNonce by remember { mutableIntStateOf(0) }
    var containerWidth by remember { mutableIntStateOf(1) }

    val exoPlayer = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            playWhenReady = true
            prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                errorMsg = error.localizedMessage ?: "Unsupported video format"
                isBuffering = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isDraggingSeek) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                bufferedMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                val d = exoPlayer.duration
                if (d > 0) durationMs = d
            }
            delay(250L)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isDraggingSeek, interactionNonce) {
        if (controlsVisible && isPlaying && !isDraggingSeek && errorMsg == null) {
            delay(3200L)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekFeedbackNonce) {
        if (seekFeedback != null) {
            delay(650L)
            seekFeedback = null
        }
    }

    fun seekBy(deltaMs: Long) {
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, if (dur > 0) dur else Long.MAX_VALUE)
        exoPlayer.seekTo(target)
        positionMs = target
        seekFeedbackRight = deltaMs > 0
        seekFeedback = if (deltaMs > 0) "+10s" else "−10s"
        seekFeedbackNonce++
        interactionNonce++
    }

    fun togglePlayPause() {
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.seekTo(0L)
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.playWhenReady = !exoPlayer.playWhenReady
        }
        controlsVisible = true
        interactionNonce++
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerWidth = it.width.coerceAtLeast(1) }
            .pointerInput(file.absolutePath) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                        interactionNonce++
                    },
                    onDoubleTap = { tap ->
                        when {
                            tap.x < containerWidth * 0.42f -> seekBy(-10_000L)
                            tap.x > containerWidth * 0.58f -> seekBy(10_000L)
                            else -> togglePlayPause()
                        }
                    },
                )
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = if (fillScreen) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = if (fillScreen) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                else AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            modifier = Modifier.fillMaxSize(),
        )

        AnimatedVisibility(
            visible = seekFeedback != null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(if (seekFeedbackRight) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 36.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xAA000000))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Icon(
                    if (seekFeedbackRight) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
                Text(seekFeedback.orEmpty(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (errorMsg != null) {
            AgentMessageCard(
                icon = Icons.Outlined.ErrorOutline,
                title = "Couldn't play video",
                message = errorMsg.orEmpty(),
                actionLabel = "Open in external player",
                onAction = onOpenExternal,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }

        if (isBuffering && !controlsVisible && errorMsg == null) {
            CircularProgressIndicator(
                color = AViewerAccent,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(42.dp),
            )
        }

        AnimatedVisibility(
            visible = controlsVisible && errorMsg == null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                AgentViewerTopBar(
                    title = file.name,
                    subtitle = formatBytes(file.length()),
                    badgeText = "Local",
                    onDismiss = onDismiss,
                    onToggleInfo = { interactionNonce++; onToggleInfo() },
                    onOpenExternal = onOpenExternal,
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    IconButton(
                        onClick = { seekBy(-10_000L) },
                        modifier = Modifier.size(50.dp).clip(CircleShape).background(Color(0x66000000)),
                    ) {
                        Icon(Icons.Rounded.Replay10, contentDescription = "Back 10 seconds", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(AViewerAccent.copy(alpha = 0.92f))
                            .clickable { togglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isBuffering) {
                            CircularProgressIndicator(color = Color.Black, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                        } else {
                            Icon(
                                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.Black,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = { seekBy(10_000L) },
                        modifier = Modifier.size(50.dp).clip(CircleShape).background(Color(0x66000000)),
                    ) {
                        Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(AViewerScrimBottom)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 14.dp),
                ) {
                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val shownPos = if (isDraggingSeek) dragSeekMs else positionMs
                    val progress = (shownPos.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    val bufferedFraction = (bufferedMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0x3DFFFFFF)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(bufferedFraction)
                                    .background(Color(0x66FFFFFF)),
                            )
                        }
                        Slider(
                            value = progress,
                            onValueChange = { frac ->
                                isDraggingSeek = true
                                dragSeekMs = (frac * safeDuration).toLong()
                                interactionNonce++
                            },
                            onValueChangeFinished = {
                                exoPlayer.seekTo(dragSeekMs)
                                positionMs = dragSeekMs
                                isDraggingSeek = false
                                interactionNonce++
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = AViewerAccent,
                                inactiveTrackColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().height(28.dp),
                        )
                    }

                    Spacer(Modifier.height(2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${formatAgentDuration(shownPos)} / ${formatAgentDuration(durationMs)}",
                            color = AViewerTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            val speed = speeds[speedIndex]
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x33FFFFFF))
                                    .clickable {
                                        speedIndex = (speedIndex + 1) % speeds.size
                                        exoPlayer.playbackParameters = PlaybackParameters(speeds[speedIndex])
                                        interactionNonce++
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    if (speed == 1.0f) "1×" else "${speed}×",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            IconButton(
                                onClick = {
                                    isMuted = !isMuted
                                    exoPlayer.volume = if (isMuted) 0f else 1f
                                    interactionNonce++
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(
                                onClick = { fillScreen = !fillScreen; interactionNonce++ },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    if (fillScreen) Icons.Rounded.FitScreen else Icons.Rounded.AspectRatio,
                                    contentDescription = if (fillScreen) "Fit video" else "Fill screen",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    activity?.requestedOrientation = if (isLandscape) {
                                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    }
                                    interactionNonce++
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = if (isLandscape) "Exit fullscreen" else "Fullscreen",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentAudioPlayer(
    file: File,
    onToggleInfo: () -> Unit,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(true) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var isDraggingSeek by remember { mutableStateOf(false) }
    var dragSeekMs by remember { mutableLongStateOf(0L) }

    val exoPlayer = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            playWhenReady = true
            prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) durationMs = exoPlayer.duration.coerceAtLeast(0L)
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener); exoPlayer.release() }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isDraggingSeek) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val d = exoPlayer.duration
                if (d > 0) durationMs = d
            }
            delay(250L)
        }
    }

    Box(Modifier.fillMaxSize().background(AViewerBg)) {
        AgentViewerTopBar(
            title = file.name,
            subtitle = "${formatBytes(file.length())} • Audio",
            badgeText = "Local",
            onDismiss = onDismiss,
            onToggleInfo = onToggleInfo,
            onOpenExternal = onOpenExternal,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(160.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF222222), Color(0xFF0D0D0D)))
                    )
                    .border(1.dp, AViewerGlassBorder, RoundedCornerShape(32.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = AViewerAccent, modifier = Modifier.size(72.dp))
            }
            Spacer(Modifier.height(24.dp))
            Text(file.name, color = AViewerTextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(24.dp))
            val safeDur = durationMs.coerceAtLeast(1L)
            val shown = if (isDraggingSeek) dragSeekMs else positionMs
            Slider(
                value = (shown.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f),
                onValueChange = { isDraggingSeek = true; dragSeekMs = (it * safeDur).toLong() },
                onValueChangeFinished = { exoPlayer.seekTo(dragSeekMs); positionMs = dragSeekMs; isDraggingSeek = false },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AViewerAccent, inactiveTrackColor = Color(0x3DFFFFFF)),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatAgentDuration(shown), color = AViewerTextMuted, fontSize = 12.sp)
                Text(formatAgentDuration(durationMs), color = AViewerTextMuted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) },
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0x26FFFFFF)),
                ) { Icon(Icons.Rounded.Replay10, contentDescription = "Back 10s", tint = Color.White) }
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .clip(CircleShape)
                        .background(AViewerAccent)
                        .clickable { exoPlayer.playWhenReady = !exoPlayer.playWhenReady },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.Black,
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(
                    onClick = { exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L) },
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0x26FFFFFF)),
                ) { Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10s", tint = Color.White) }
            }
        }
    }
}

@Composable
private fun AgentViewerTopBar(
    title: String,
    subtitle: String,
    badgeText: String?,
    onDismiss: () -> Unit,
    onToggleInfo: () -> Unit,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(AViewerScrimTop)
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Close", tint = AViewerTextPrimary, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, color = AViewerTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(subtitle, color = AViewerTextMuted, fontSize = 11.sp, maxLines = 1)
                if (!badgeText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x2BFFFFFF))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(badgeText, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        IconButton(onClick = onToggleInfo) {
            Icon(Icons.Outlined.Info, contentDescription = "File info", tint = AViewerTextPrimary)
        }
        IconButton(onClick = onOpenExternal) {
            Icon(Icons.Outlined.OpenInNew, contentDescription = "Open externally", tint = AViewerTextPrimary)
        }
    }
}

@Composable
private fun AgentPillAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = AViewerTextPrimary, modifier = Modifier.size(18.dp))
        Text(label, color = AViewerTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun AgentMessageCard(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 360.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(AViewerGlass)
            .border(1.dp, AViewerGlassBorder, RoundedCornerShape(18.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0x26FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = AViewerTextPrimary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(title, color = AViewerTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(message, color = AViewerTextMuted, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(containerColor = AViewerAccent, contentColor = Color.Black),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp),
        ) { Text(actionLabel, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun AgentFileInfoSheet(file: File, onClose: () -> Unit) {
    val modified = remember(file.lastModified()) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(file.lastModified()))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(Color(0xF2111111))
            .border(1.dp, AViewerGlassBorder, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0x44FFFFFF)),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("File Details", color = AViewerTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close details", tint = AViewerTextMuted)
            }
        }
        Spacer(Modifier.height(10.dp))
        AgentInfoRow("Name", file.name)
        AgentInfoRow("Size", formatBytes(file.length()))
        AgentInfoRow("Path", file.absolutePath)
        AgentInfoRow("Modified", modified)
    }
}

@Composable
private fun AgentInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, color = AViewerTextMuted, fontSize = 13.sp, modifier = Modifier.width(80.dp))
        Text(value, color = AViewerTextPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
