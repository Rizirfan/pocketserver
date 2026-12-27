package com.pocketnode.movies

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.pocketnode.core.ui.components.formatBytes
import com.pocketnode.core.ui.theme.PockAppVariant
import com.pocketnode.core.ui.theme.PockLogo
import kotlin.math.abs

private val CinemaBg = Color(0xFF09090B) // POCK surfaceDark
private val CinemaSurface = Color(0xFF161616)
private val CinemaSurfaceAlt = Color(0xFF222222)
private val CinemaBorder = Color(0xFF2C2C2C)
private val CinemaPrimary = Color(0xFFFFFFFF)
private val CinemaOnPrimary = Color(0xFF000000)
private val CinemaText = Color(0xFFFFFFFF)
private val CinemaMuted = Color(0xFFB3B3B3)

private val posterGradients = listOf(
    listOf(Color(0xFF262626), Color(0xFF0D0D0D)),
    listOf(Color(0xFF1F242D), Color(0xFF0A0A0A)),
    listOf(Color(0xFF27272A), Color(0xFF09090B)),
    listOf(Color(0xFF1C1917), Color(0xFF0A0A0A)),
    listOf(Color(0xFF23272F), Color(0xFF0B0B0D)),
)

private fun posterBrush(key: String): Brush {
    val idx = abs(key.hashCode()) % posterGradients.size
    return Brush.linearGradient(posterGradients[idx])
}

@Composable
fun MoviesAppScreen(vm: MoviesViewModel) {
    val state by vm.ui.collectAsState()
    val context = LocalContext.current
    var showSearch by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }

    val playing = state.playingMovie
    if (playing != null) {
        CinemaPlayerScreen(
            movie = playing,
            streamUrl = playing.streamUrl(state.serverUrl),
            startPositionMs = state.startPositionMs,
            okHttpClient = vm.okHttpClient,
            onSaveProgress = { pos, dur -> vm.saveProgress(playing.name, pos, dur) },
            onClose = vm::closePlayer,
        )
        return
    }

    Scaffold(
        containerColor = CinemaBg,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CinemaBg.copy(alpha = 0.96f))
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PockLogo(variant = PockAppVariant.MOVIE, size = 38.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "POCK",
                            color = CinemaText,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (state.serverOnline) Color(0xFF22C55E) else Color(0xFFEF4444)),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                when {
                                    state.discovering -> "Scanning Wi-Fi…"
                                    state.serverOnline -> "Pock Reel · ${state.movies.size} ready"
                                    else -> "Offline · tap server icon"
                                },
                                color = CinemaMuted,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Rounded.Search, "Search", tint = CinemaText)
                    }
                    IconButton(onClick = { vm.refresh(autoDiscoverIfFailed = true) }) {
                        Icon(Icons.Rounded.Refresh, "Refresh", tint = CinemaText)
                    }
                    IconButton(onClick = { showServerDialog = true }) {
                        Icon(Icons.Rounded.Dns, "Server", tint = CinemaText)
                    }
                }

                AnimatedVisibility(visible = showSearch) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = vm::updateSearch,
                        placeholder = { Text("Search title, language, 1080P, DD 5.1…", color = CinemaMuted, fontSize = 13.sp) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = CinemaMuted) },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { vm.updateSearch("") }) {
                                    Icon(Icons.Rounded.Close, "Clear", tint = CinemaMuted)
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = CinemaText,
                            unfocusedTextColor = CinemaText,
                            focusedBorderColor = CinemaPrimary,
                            unfocusedBorderColor = CinemaBorder,
                            focusedContainerColor = CinemaSurface,
                            unfocusedContainerColor = CinemaSurface,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        },
    ) { padding ->
        val filtered = state.filteredMovies
        val featured = if (state.searchQuery.isBlank()) state.movies.firstOrNull() else null
        val continueList = if (state.searchQuery.isBlank()) state.continueWatching else emptyList()

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (state.loading && state.movies.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 80.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = CinemaPrimary)
                            Spacer(Modifier.height(14.dp))
                            Text("Connecting to Pock Agent…", color = CinemaMuted, fontSize = 13.sp)
                        }
                    }
                }
            } else if (state.movies.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CinemaSurface)
                            .border(1.dp, CinemaBorder, RoundedCornerShape(14.dp))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Rounded.Movie, null, tint = CinemaText, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (state.serverOnline) "No movies found yet" else "Server unreachable",
                            color = CinemaText,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            state.errorMessage
                                ?: "Add .mkv, .mp4, or .mov files to /sdcard/PocketNode/Movies on your server phone.",
                            color = CinemaMuted,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { vm.discoverAndConnect() },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                            ) {
                                Icon(Icons.Rounded.WifiFind, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Find Server", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { showServerDialog = true },
                                border = androidx.compose.foundation.BorderStroke(1.dp, CinemaBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaText),
                            ) {
                                Text("Set IP")
                            }
                        }
                    }
                }
            } else {
                // Hero Banner (Netflix style)
                if (featured != null) {
                    item {
                        HeroMovieCard(
                            movie = featured,
                            thumbUrl = featured.thumbUrl(state.serverUrl),
                            progress = state.progressMap[featured.name],
                            onPlay = { vm.playMovie(featured, restart = false) },
                            onInfo = { vm.openDetails(featured) },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }

                // Continue Watching rail
                if (continueList.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Continue Watching", "${continueList.size} in progress")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(continueList, key = { "cw_${it.name}" }) { movie ->
                                    PosterCard(
                                        movie = movie,
                                        thumbUrl = movie.thumbUrl(state.serverUrl),
                                        progress = state.progressMap[movie.name],
                                        onClick = { vm.playMovie(movie, restart = false) },
                                        modifier = Modifier.width(148.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Recently Added horizontal rail
                if (state.searchQuery.isBlank() && state.movies.size > 1) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Recently Added", "${state.movies.size} movies")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(state.movies.take(12), key = { "recent_${it.name}" }) { movie ->
                                    PosterCard(
                                        movie = movie,
                                        thumbUrl = movie.thumbUrl(state.serverUrl),
                                        progress = state.progressMap[movie.name],
                                        onClick = { vm.openDetails(movie) },
                                        modifier = Modifier.width(142.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // All Movies 2-column grid
                item {
                    SectionTitle(
                        if (state.searchQuery.isBlank()) "All Movies" else "Search Results",
                        "${filtered.size} found",
                    )
                }
                val rows = filtered.chunked(2)
                items(rows) { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        row.forEach { movie ->
                            PosterCard(
                                movie = movie,
                                thumbUrl = movie.thumbUrl(state.serverUrl),
                                progress = state.progressMap[movie.name],
                                onClick = { vm.openDetails(movie) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (row.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    // Movie Details Sheet
    state.selectedMovie?.let { movie ->
        val progress = state.progressMap[movie.name]
        AlertDialog(
            onDismissRequest = { vm.openDetails(null) },
            containerColor = CinemaSurface,
            shape = RoundedCornerShape(16.dp),
            title = {
                Column {
                    Text(movie.cleanTitle, color = CinemaText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    val sub = listOfNotNull(movie.year?.toString(), movie.language, formatBytes(movie.sizeBytes)).joinToString(" • ")
                    Text(sub, color = CinemaMuted, fontSize = 12.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        movie.badges.take(5).forEach { badge ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(CinemaSurfaceAlt)
                                    .border(1.dp, CinemaBorder, RoundedCornerShape(5.dp))
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                            ) {
                                Text(badge, color = CinemaText, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (progress != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { progress.fraction },
                                color = CinemaPrimary,
                                trackColor = CinemaBorder,
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            )
                            Text("${(progress.fraction * 100).toInt()}% watched", color = CinemaMuted, fontSize = 11.sp)
                        }
                    }
                    Text(movie.name, color = CinemaMuted, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(
                        "Tip: For DD 5.1 (AC3) audio inside MKV files, use 'Open in VLC' if your device's built-in decoder plays silently.",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.playMovie(movie, restart = false) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black)
                            Spacer(Modifier.width(6.dp))
                            Text(if (progress != null) "Resume Movie" else "Play Movie", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                        if (progress != null) {
                            OutlinedButton(
                                onClick = { vm.playMovie(movie, restart = true) },
                                border = androidx.compose.foundation.BorderStroke(1.dp, CinemaBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaText),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Start Over")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                openInExternalPlayer(
                                    context,
                                    movie.streamUrl(state.serverUrl),
                                    movie.cleanTitle,
                                    movie.ext,
                                )
                            },
                            border = androidx.compose.foundation.BorderStroke(1.dp, CinemaBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaText),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open in VLC / External Player")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { vm.openDetails(null) }) {
                    Text("Close", color = CinemaMuted)
                }
            },
        )
    }

    // Server Connection Dialog
    if (showServerDialog) {
        var inputUrl by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            containerColor = CinemaSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text("Pock Agent Server", color = CinemaText) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Enter the Pock Agent LAN address (same Wi-Fi). No login required for Movies.",
                        color = CinemaMuted,
                        fontSize = 12.sp,
                    )
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it },
                        singleLine = true,
                        label = { Text("Server URL", color = CinemaMuted) },
                        placeholder = { Text("http://192.168.0.5:8443", color = CinemaMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = CinemaText,
                            unfocusedTextColor = CinemaText,
                            focusedBorderColor = CinemaPrimary,
                            unfocusedBorderColor = CinemaBorder,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = {
                            showServerDialog = false
                            vm.discoverAndConnect()
                        },
                        border = androidx.compose.foundation.BorderStroke(1.dp, CinemaBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaText),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.WifiFind, null, tint = CinemaText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Auto-Discover on Wi-Fi")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.setServerUrl(inputUrl)
                        showServerDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                ) {
                    Text("Connect", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showServerDialog = false }) {
                    Text("Cancel", color = CinemaMuted)
                }
            },
        )
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(title, color = CinemaText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = CinemaMuted, fontSize = 12.sp)
    }
}

@Composable
private fun HeroMovieCard(
    movie: MovieItem,
    thumbUrl: String,
    progress: MovieProgress?,
    onPlay: () -> Unit,
    onInfo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(230.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(posterBrush(movie.name))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
            .clickable(onClick = onInfo),
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(thumbUrl)
                .crossfade(true)
                .build(),
            contentDescription = movie.cleanTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0x22000000), Color(0xCC000000)))),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x33FFFFFF))
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text("FEATURED MOVIE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            }
            Text(
                movie.cleanTitle,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                movie.year?.toString(),
                movie.language,
                formatBytes(movie.sizeBytes),
                movie.badges.take(3).joinToString(" · ").ifBlank { null },
            ).joinToString(" • ")
            Text(meta, color = Color(0xFFE2E8F0), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    color = Color.White,
                    trackColor = Color(0x44FFFFFF),
                    modifier = Modifier.fillMaxWidth(0.75f).height(3.dp).clip(CircleShape),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onPlay,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (progress != null) "Resume" else "Play", color = Color.Black, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onInfo,
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x66FFFFFF)),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0x33000000), contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Info, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Details", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PosterCard(
    movie: MovieItem,
    thumbUrl: String,
    progress: MovieProgress?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(CinemaSurface)
            .border(1.dp, CinemaBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 2.65f)
                .background(posterBrush(movie.name)),
        ) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(thumbUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = movie.cleanTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0x44000000), Color.Transparent, Color(0xCC000000)))),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.TopStart),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    movie.badges.take(2).forEach { badge ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0x99000000))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        ) {
                            Text(badge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text(
                    movie.cleanTitle,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 19.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    color = CinemaPrimary,
                    trackColor = Color(0x55FFFFFF),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                movie.cleanTitle,
                color = CinemaText,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(movie.year?.toString(), formatBytes(movie.sizeBytes)).joinToString(" · ")
            Text(sub, color = CinemaMuted, fontSize = 11.sp, maxLines = 1)
        }
    }
}
