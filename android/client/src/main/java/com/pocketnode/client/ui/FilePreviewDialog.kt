package com.pocketnode.client.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.pocketnode.core.network.models.FileDto
import com.pocketnode.core.ui.components.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.Locale

private val ViewerBg = Color(0xFF000000)
private val ViewerGlass = Color(0xCC111111)
private val ViewerGlassBorder = Color(0x2EFFFFFF)
private val ViewerAccent = Color(0xFFFFFFFF)
private val ViewerTextPrimary = Color(0xFFFFFFFF)
private val ViewerTextMuted = Color(0xFFB0B0B0)
private val ViewerScrimTop = Brush.verticalGradient(listOf(Color(0xD9000000), Color(0x66000000), Color.Transparent))
private val ViewerScrimBottom = Brush.verticalGradient(listOf(Color.Transparent, Color(0x88000000), Color(0xE6000000)))

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

@OptIn(UnstableApi::class)
@Composable
fun FilePreviewDialog(
    file: FileDto,
    localFile: File?,
    loading: Boolean,
    mediaUrl: String,
    imageLoader: ImageLoader,
    okHttpClient: OkHttpClient,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    onNoExternalHandler: () -> Unit = {},
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var showInfo by remember { mutableStateOf(false) }

    val isImage = ExternalFileOpener.isImage(file)
    val isVideo = ExternalFileOpener.isPlayableVideo(file)
    val isPdf = ExternalFileOpener.isPdf(file)

    // Restore orientation and system bars on dismiss.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (isVideo) {
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = originalOrientation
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
                .background(ViewerBg),
        ) {
            when {
                isImage -> {
                    ModernImageViewer(
                        file = file,
                        localFile = localFile,
                        mediaUrl = mediaUrl,
                        imageLoader = imageLoader,
                        showInfo = showInfo,
                        onToggleInfo = { showInfo = !showInfo },
                        onOpenExternal = {
                            val f = localFile
                            if (f != null && !ExternalFileOpener.open(context, f, ExternalFileOpener.effectiveMime(file))) {
                                onNoExternalHandler()
                            } else if (f == null) {
                                onDownload()
                            }
                        },
                        onDownload = onDownload,
                        onDismiss = onDismiss,
                    )
                }

                isVideo -> {
                    ModernVideoPlayer(
                        file = file,
                        localFile = localFile,
                        mediaUrl = mediaUrl,
                        okHttpClient = okHttpClient,
                        activity = activity,
                        onToggleInfo = { showInfo = !showInfo },
                        onOpenExternal = {
                            val f = localFile
                            if (f != null && !ExternalFileOpener.open(context, f, ExternalFileOpener.effectiveMime(file))) {
                                onNoExternalHandler()
                            } else if (f == null) {
                                onDownload()
                            }
                        },
                        onDownload = onDownload,
                        onDismiss = onDismiss,
                    )
                }

                loading -> {
                    ViewerTopBar(
                        title = file.name,
                        subtitle = formatBytes(file.sizeBytes),
                        badgeText = null,
                        showOpenExternal = false,
                        onDismiss = onDismiss,
                        onToggleInfo = { showInfo = !showInfo },
                        onOpenExternal = {},
                        onDownload = onDownload,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = ViewerAccent, strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Loading preview…",
                            color = ViewerTextMuted,
                            fontSize = 13.sp,
                        )
                    }
                }

                localFile == null -> {
                    ViewerTopBar(
                        title = file.name,
                        subtitle = formatBytes(file.sizeBytes),
                        badgeText = null,
                        showOpenExternal = false,
                        onDismiss = onDismiss,
                        onToggleInfo = { showInfo = !showInfo },
                        onOpenExternal = {},
                        onDownload = onDownload,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    DarkMessageCard(
                        icon = Icons.Outlined.BrokenImage,
                        title = "Preview unavailable",
                        message = "Could not load this file preview. Try downloading it to open offline.",
                        actionLabel = "Download file",
                        onAction = onDownload,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                }

                isPdf -> {
                    Column(Modifier.fillMaxSize()) {
                        ViewerTopBar(
                            title = file.name,
                            subtitle = "${formatBytes(file.sizeBytes)} • PDF",
                            badgeText = null,
                            showOpenExternal = true,
                            onDismiss = onDismiss,
                            onToggleInfo = { showInfo = !showInfo },
                            onOpenExternal = {
                                if (!ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                    onNoExternalHandler()
                                }
                            },
                            onDownload = onDownload,
                        )
                        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                            PdfPagesView(
                                file = localFile,
                                onOpenExternal = {
                                    if (!ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                        onNoExternalHandler()
                                    }
                                },
                            )
                        }
                    }
                }

                else -> {
                    LaunchedEffect(localFile.absolutePath) {
                        if (ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                            onDismiss()
                        }
                    }
                    ViewerTopBar(
                        title = file.name,
                        subtitle = formatBytes(file.sizeBytes),
                        badgeText = null,
                        showOpenExternal = true,
                        onDismiss = onDismiss,
                        onToggleInfo = { showInfo = !showInfo },
                        onOpenExternal = {
                            if (!ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                onNoExternalHandler()
                            }
                        },
                        onDownload = onDownload,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    DarkMessageCard(
                        icon = Icons.Outlined.OpenInNew,
                        title = "Opening in default app…",
                        message = file.name,
                        actionLabel = "Open in default app",
                        onAction = {
                            if (!ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                onNoExternalHandler()
                            }
                        },
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                }
            }

            // Sleek dark translucent Info overlay sheet (works across image, video, PDF).
            AnimatedVisibility(
                visible = showInfo,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240)) { it / 2 },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 2 },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                FileInfoSheet(
                    file = file,
                    isLocal = localFile != null,
                    onClose = { showInfo = false },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Modern Image Viewer (pinch-to-zoom, pan, double-tap zoom, auto chrome)
// ---------------------------------------------------------------------------

@Composable
private fun ModernImageViewer(
    file: FileDto,
    localFile: File?,
    mediaUrl: String,
    imageLoader: ImageLoader,
    showInfo: Boolean,
    onToggleInfo: () -> Unit,
    onOpenExternal: () -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var chromeVisible by remember { mutableStateOf(true) }
    var imageFailed by remember(file.id) { mutableStateOf(false) }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var targetScale by remember(file.id) { mutableFloatStateOf(1f) }
    var targetOffset by remember(file.id) { mutableStateOf(Offset.Zero) }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "imgZoom",
    )
    val offsetX by animateFloatAsState(
        targetValue = targetOffset.x,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "imgPanX",
    )
    val offsetY by animateFloatAsState(
        targetValue = targetOffset.y,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "imgPanY",
    )

    fun clampOffset(raw: Offset, s: Float): Offset {
        if (s <= 1.01f) return Offset.Zero
        val maxX = (containerSize.width * (s - 1f)) / 2f
        val maxY = (containerSize.height * (s - 1f)) / 2f
        return Offset(
            raw.x.coerceIn(-maxX, maxX),
            raw.y.coerceIn(-maxY, maxY),
        )
    }

    val extLabel = file.name.substringAfterLast('.', "").uppercase(Locale.US).ifBlank { "IMAGE" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .pointerInput(file.id) {
                detectTapGestures(
                    onTap = { chromeVisible = !chromeVisible },
                    onDoubleTap = { tap ->
                        if (targetScale > 1.2f) {
                            targetScale = 1f
                            targetOffset = Offset.Zero
                        } else {
                            val newScale = 2.6f
                            val cx = containerSize.width / 2f
                            val cy = containerSize.height / 2f
                            val desired = Offset(
                                (cx - tap.x) * (newScale - 1f) * 0.6f,
                                (cy - tap.y) * (newScale - 1f) * 0.6f,
                            )
                            targetScale = newScale
                            targetOffset = clampOffset(desired, newScale)
                        }
                    },
                )
            }
            .pointerInput(file.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (targetScale * zoom).coerceIn(1f, 5f)
                    val nextOffset = if (nextScale <= 1.01f) {
                        Offset.Zero
                    } else {
                        clampOffset(targetOffset + pan, nextScale)
                    }
                    targetScale = nextScale
                    targetOffset = nextOffset
                }
            },
    ) {
        if (imageFailed) {
            DarkMessageCard(
                icon = Icons.Outlined.BrokenImage,
                title = "Couldn't load image",
                message = "Try downloading it or opening it in your gallery app.",
                actionLabel = if (localFile != null) "Open in gallery" else "Download image",
                onAction = onOpenExternal,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        } else {
            val req = remember(file.id, mediaUrl, localFile?.absolutePath) {
                ImageRequest.Builder(context)
                    .data(localFile ?: mediaUrl)
                    .diskCacheKey("img_${file.id}_${file.sha256}")
                    .memoryCacheKey("img_${file.id}_${file.sha256}")
                    .crossfade(220)
                    .build()
            }
            SubcomposeAsyncImage(
                model = req,
                imageLoader = imageLoader,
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
                loading = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = ViewerAccent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(34.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                file.name,
                                color = ViewerTextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 32.dp),
                            )
                        }
                    }
                },
                onError = { imageFailed = true },
            )
        }

        // Top overlay bar
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ViewerTopBar(
                title = file.name,
                subtitle = "${formatBytes(file.sizeBytes)} • $extLabel",
                badgeText = if (targetScale > 1.05f) String.format(Locale.US, "%.1f×", targetScale) else null,
                showOpenExternal = localFile != null,
                onDismiss = onDismiss,
                onToggleInfo = onToggleInfo,
                onOpenExternal = onOpenExternal,
                onDownload = onDownload,
            )
        }

        // Bottom floating pill actions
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
                    .background(ViewerGlass)
                    .border(1.dp, ViewerGlassBorder, RoundedCornerShape(28.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ViewerPillAction(
                    icon = Icons.Outlined.Download,
                    label = "Save",
                    onClick = onDownload,
                )
                ViewerPillAction(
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
                ViewerPillAction(
                    icon = Icons.Outlined.Info,
                    label = "Info",
                    onClick = onToggleInfo,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Modern Video Player (ExoPlayer + custom Compose overlay + gestures)
// ---------------------------------------------------------------------------

@OptIn(UnstableApi::class)
@Composable
private fun ModernVideoPlayer(
    file: FileDto,
    localFile: File?,
    mediaUrl: String,
    okHttpClient: OkHttpClient,
    activity: Activity?,
    onToggleInfo: () -> Unit,
    onOpenExternal: () -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var streamError by remember(file.id) { mutableStateOf<String?>(null) }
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

    // Double-tap seek visual feedback
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var seekFeedbackRight by remember { mutableStateOf(true) }
    var seekFeedbackNonce by remember { mutableIntStateOf(0) }
    var interactionNonce by remember { mutableIntStateOf(0) }
    var containerWidth by remember { mutableIntStateOf(1) }

    val exoPlayer = remember(file.id, mediaUrl, localFile?.absolutePath) {
        val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        // Fast start (1s) + generous read-ahead (60s) + back-buffer (10s) for
        // smooth, stall-free LAN video & movie playback.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 2_000,
            )
            .setBackBuffer(/* backBufferDurationMs = */ 10_000, /* retainBackBufferFromKeyframe = */ true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                val uri = localFile?.let { android.net.Uri.fromFile(it) }
                    ?: android.net.Uri.parse(mediaUrl)
                setMediaItem(MediaItem.fromUri(uri))
                playWhenReady = true
                prepare()
            }
    }

    DisposableEffect(exoPlayer) {
        var retriedOnce = false
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) retriedOnce = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    streamError = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!retriedOnce && localFile == null) {
                    retriedOnce = true
                    val resumeAt = exoPlayer.currentPosition.coerceAtLeast(0L)
                    exoPlayer.prepare()
                    exoPlayer.seekTo(resumeAt)
                    exoPlayer.playWhenReady = true
                    return
                }
                streamError = error.localizedMessage ?: "Playback failed"
                isBuffering = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Smooth playback position ticker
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

    // Auto-hide controls after 3.2s when playing
    LaunchedEffect(controlsVisible, isPlaying, isDraggingSeek, interactionNonce) {
        if (controlsVisible && isPlaying && !isDraggingSeek && streamError == null) {
            delay(3200L)
            controlsVisible = false
        }
    }

    // Clear double-tap seek indicator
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
            .pointerInput(file.id) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                        interactionNonce++
                    },
                    onDoubleTap = { tap ->
                        if (tap.x < containerWidth * 0.42f) {
                            seekBy(-10_000L)
                        } else if (tap.x > containerWidth * 0.58f) {
                            seekBy(10_000L)
                        } else {
                            togglePlayPause()
                        }
                    },
                )
            },
    ) {
        // Video surface (no default ExoPlayer chrome!)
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

        // Double-tap seek feedback pill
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
                Text(
                    seekFeedback.orEmpty(),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Error card
        if (streamError != null) {
            DarkMessageCard(
                icon = Icons.Outlined.ErrorOutline,
                title = "Couldn't stream video",
                message = streamError.orEmpty(),
                actionLabel = "Download video",
                onAction = onDownload,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }

        // Center buffering spinner when controls are hidden
        if (isBuffering && !controlsVisible && streamError == null) {
            CircularProgressIndicator(
                color = ViewerAccent,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(42.dp),
            )
        }

        // Full overlay controls (top bar + center transport + bottom seekbar)
        AnimatedVisibility(
            visible = controlsVisible && streamError == null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top scrim & header
                ViewerTopBar(
                    title = file.name,
                    subtitle = formatBytes(file.sizeBytes),
                    badgeText = if (localFile != null) "Local" else "Streaming",
                    showOpenExternal = localFile != null,
                    onDismiss = onDismiss,
                    onToggleInfo = {
                        interactionNonce++
                        onToggleInfo()
                    },
                    onOpenExternal = onOpenExternal,
                    onDownload = onDownload,
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                // Center transport controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    IconButton(
                        onClick = { seekBy(-10_000L) },
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color(0x66000000)),
                    ) {
                        Icon(
                            Icons.Rounded.Replay10,
                            contentDescription = "Back 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(ViewerAccent.copy(alpha = 0.92f))
                            .clickable { togglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isBuffering) {
                            CircularProgressIndicator(
                                color = Color.Black,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(30.dp),
                            )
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
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color(0x66000000)),
                    ) {
                        Icon(
                            Icons.Rounded.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                // Bottom scrim & seek bar + quick controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(ViewerScrimBottom)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 14.dp),
                ) {
                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val shownPos = if (isDraggingSeek) dragSeekMs else positionMs
                    val progress = (shownPos.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    val bufferedFraction = (bufferedMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        // Subtle buffered track behind slider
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
                                activeTrackColor = ViewerAccent,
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
                        // Timestamp
                        Text(
                            "${formatDurationMs(shownPos)} / ${formatDurationMs(durationMs)}",
                            color = ViewerTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )

                        // Speed / Mute / Fit / Fullscreen
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            // Playback speed chip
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
                                onClick = {
                                    fillScreen = !fillScreen
                                    interactionNonce++
                                },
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

// ---------------------------------------------------------------------------
// Shared Viewer Chrome Components
// ---------------------------------------------------------------------------

@Composable
private fun ViewerTopBar(
    title: String,
    subtitle: String,
    badgeText: String?,
    showOpenExternal: Boolean,
    onDismiss: () -> Unit,
    onToggleInfo: () -> Unit,
    onOpenExternal: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ViewerScrimTop)
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onDismiss) {
            Icon(
                Icons.Rounded.ArrowBackIosNew,
                contentDescription = "Close",
                tint = ViewerTextPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp),
        ) {
            Text(
                title,
                color = ViewerTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    subtitle,
                    color = ViewerTextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
                if (!badgeText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x2BFFFFFF))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            badgeText,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        IconButton(onClick = onToggleInfo) {
            Icon(Icons.Outlined.Info, contentDescription = "File info", tint = ViewerTextPrimary)
        }
        if (showOpenExternal) {
            IconButton(onClick = onOpenExternal) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = "Open in default app", tint = ViewerTextPrimary)
            }
        }
        IconButton(onClick = onDownload) {
            Icon(Icons.Outlined.Download, contentDescription = "Download", tint = ViewerTextPrimary)
        }
    }
}

@Composable
private fun ViewerPillAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = ViewerTextPrimary, modifier = Modifier.size(18.dp))
        Text(label, color = ViewerTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun DarkMessageCard(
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
            .background(ViewerGlass)
            .border(1.dp, ViewerGlassBorder, RoundedCornerShape(18.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color(0x26FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = ViewerTextPrimary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(title, color = ViewerTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(message, color = ViewerTextMuted, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(containerColor = ViewerAccent, contentColor = Color.Black),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp),
        ) {
            Text(actionLabel, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FileInfoSheet(
    file: FileDto,
    isLocal: Boolean,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(Color(0xF2111111))
            .border(1.dp, ViewerGlassBorder, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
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
            Text("File Details", color = ViewerTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close details", tint = ViewerTextMuted)
            }
        }
        Spacer(Modifier.height(10.dp))
        InfoRow("Name", file.name)
        InfoRow("Size", formatBytes(file.sizeBytes))
        InfoRow("Type", file.mimeType)
        InfoRow("Source", if (isLocal) "Local cache" else "PocketNode server (streaming)")
        InfoRow("Storage", file.storageRoot)
        InfoRow("SHA-256", file.sha256.take(24) + "…")
        InfoRow("Updated", file.updatedAt)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, color = ViewerTextMuted, fontSize = 13.sp, modifier = Modifier.width(86.dp))
        Text(
            value,
            color = ViewerTextPrimary,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PdfPagesView(file: File, onOpenExternal: () -> Unit = {}) {
    var pages by remember(file.absolutePath) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var loaded by remember(file.absolutePath) { mutableStateOf(false) }
    LaunchedEffect(file.absolutePath) {
        pages = withContext(Dispatchers.IO) {
            val result = mutableListOf<Bitmap>()
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val count = renderer.pageCount.coerceAtMost(15)
                        for (i in 0 until count) {
                            renderer.openPage(i).use { page ->
                                val bmp = Bitmap.createBitmap(
                                    (page.width * 2).coerceAtMost(1600),
                                    (page.height * 2).coerceAtMost(2200),
                                    Bitmap.Config.ARGB_8888,
                                )
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                result.add(bmp)
                            }
                        }
                    }
                }
            }
            result
        }
        loaded = true
    }

    if (loaded && pages.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            DarkMessageCard(
                icon = Icons.Outlined.PictureAsPdf,
                title = "Couldn't render PDF",
                message = "Open it with your default PDF reader instead.",
                actionLabel = "Open in default app",
                onAction = onOpenExternal,
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        pages.forEachIndexed { index, bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Page ${index + 1}",
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White),
            )
        }
    }
}
