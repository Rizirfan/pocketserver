package com.pocketnode.client.ui

import android.graphics.Bitmap
import android.widget.VideoView
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.pocketnode.core.network.models.FileDto
import com.pocketnode.core.ui.components.FlatPanel
import com.pocketnode.core.ui.components.HairlineDivider
import com.pocketnode.core.ui.components.MetricRow
import com.pocketnode.core.ui.components.formatBytes
import com.pocketnode.core.ui.theme.PocketColors
import com.pocketnode.core.ui.theme.PocketGradients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.content.FileProvider
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewDialog(
    file: FileDto,
    localFile: File?,
    loading: Boolean,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    onNoExternalHandler: () -> Unit = {},
) {
    val context = LocalContext.current
    var showInfo by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    title = { Text(file.name, maxLines = 1, style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close")
                        }
                    },
                    actions = {
                        TextButton(onClick = { showInfo = !showInfo }) {
                            Text(if (showInfo) "Preview" else "Info")
                        }
                        IconButton(
                            onClick = {
                                val f = localFile
                                if (f != null && !ExternalFileOpener.open(context, f, ExternalFileOpener.effectiveMime(file))) {
                                    onNoExternalHandler()
                                }
                            },
                            enabled = localFile != null,
                        ) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = "Open in default app")
                        }
                        IconButton(onClick = onDownload) {
                            Icon(Icons.Outlined.Download, contentDescription = "Download")
                        }
                    },
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(PocketGradients.UserAppBackground)
                    .padding(padding)
                    .padding(16.dp),
            ) {
                if (showInfo) {
                    FlatPanel {
                        Text("File Information", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        MetricRow("Name", file.name)
                        HairlineDivider()
                        MetricRow("Size", formatBytes(file.sizeBytes))
                        HairlineDivider()
                        MetricRow("Type", file.mimeType)
                        HairlineDivider()
                        MetricRow("Storage", file.storageRoot)
                        HairlineDivider()
                        MetricRow("SHA-256", file.sha256.take(24) + "...")
                        HairlineDivider()
                        MetricRow("Updated", file.updatedAt)
                    }
                    return@Box
                }

                if (loading) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("Loading preview...", style = MaterialTheme.typography.bodySmall)
                    }
                    return@Box
                }
                if (localFile == null) {
                    FlatPanel(modifier = Modifier.align(Alignment.Center)) {
                        Text("Preview unavailable", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text("Could not load this file preview. Try download or open with an external app.", style = MaterialTheme.typography.bodySmall, color = PocketColors.TextSecondary)
                    }
                    return@Box
                }

                when {
                    ExternalFileOpener.isImage(file) -> {
                        var imageFailed by remember(file.id) { mutableStateOf(false) }
                        // Unrenderable images (e.g. HEIC) go straight to the default gallery.
                        LaunchedEffect(imageFailed) {
                            if (imageFailed &&
                                ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))
                            ) {
                                onDismiss()
                            }
                        }
                        if (imageFailed) {
                            FlatPanel(modifier = Modifier.align(Alignment.Center)) {
                                Text("Couldn't display this image here", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Opening in your default gallery app…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PocketColors.TextSecondary,
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        if (!ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                            onNoExternalHandler()
                                        }
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth().height(42.dp),
                                ) {
                                    Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Open in default app")
                                }
                            }
                        } else {
                            AsyncImage(
                                model = localFile,
                                contentDescription = file.name,
                                modifier = Modifier.fillMaxSize(),
                                onError = { imageFailed = true },
                            )
                        }
                    }
                    ExternalFileOpener.isPlayableVideo(file) -> {
                        val videoUri = remember(localFile.absolutePath) {
                            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localFile)
                        }
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    val frame = android.widget.FrameLayout(ctx)
                                    val videoView = VideoView(ctx)
                                    val controller = android.widget.MediaController(ctx)
                                    controller.setAnchorView(frame)
                                    videoView.setMediaController(controller)
                                    videoView.setVideoURI(videoUri)
                                    videoView.setOnPreparedListener { mp ->
                                        mp.isLooping = false
                                        videoView.start()
                                        controller.show(0)
                                    }
                                    videoView.setOnErrorListener { _, _, _ ->
                                        // Unsupported codec/container: hand off to the default player.
                                        if (ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                            onDismiss()
                                        }
                                        true
                                    }
                                    frame.addView(
                                        videoView,
                                        android.widget.FrameLayout.LayoutParams(
                                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                        ).apply { gravity = android.view.Gravity.CENTER },
                                    )
                                    frame
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .background(androidx.compose.ui.graphics.Color.Black),
                                onRelease = { frame ->
                                    (frame.getChildAt(0) as? VideoView)?.stopPlayback()
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Playing in PocketNode player",
                                style = MaterialTheme.typography.bodySmall,
                                color = PocketColors.TextMuted,
                            )
                        }
                    }
                    ExternalFileOpener.isPdf(file) -> {
                        PdfPagesView(
                            file = localFile,
                            onOpenExternal = {
                                if (!ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                    onNoExternalHandler()
                                }
                            },
                        )
                    }
                    else -> {
                        // Documents/audio/unsupported containers: open straight
                        // away in the default app (this panel only remains if
                        // no app can handle the file).
                        LaunchedEffect(localFile.absolutePath) {
                            if (ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                onDismiss()
                            }
                        }
                        FlatPanel(modifier = Modifier.align(Alignment.Center)) {
                            Text("Opening in default app…", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "This file type opens in your default viewer app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = PocketColors.TextSecondary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(file.name, style = MaterialTheme.typography.bodySmall, color = PocketColors.TextMuted)
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    if (!ExternalFileOpener.open(context, localFile, ExternalFileOpener.effectiveMime(file))) {
                                        onNoExternalHandler()
                                    }
                                },
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().height(42.dp),
                            ) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Open in default app")
                            }
                        }
                    }
                }
            }
        }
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
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Couldn't render this PDF here", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onOpenExternal,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth().height(42.dp),
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open in default app")
            }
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
                    .background(PocketColors.SurfaceWhite),
            )
        }
    }
}
