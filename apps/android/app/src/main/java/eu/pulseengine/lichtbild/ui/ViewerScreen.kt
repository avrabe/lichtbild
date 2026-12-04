package eu.pulseengine.lichtbild.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MotionPhotosOn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.data.Item
import eu.pulseengine.lichtbild.data.ItemDetail
import eu.pulseengine.lichtbild.data.mediaUrl

/** Full-screen pictures of one list, swiped through. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ViewerScreen(server: String, gallery: Gallery, source: String, start: Int, onBack: () -> Unit) {
    val items = gallery.list(source)
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val pager = rememberPagerState(initialPage = start.coerceIn(0, items.size - 1)) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf<Item?>(null) }
    var playLive by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    // Light status bar icons on the black viewer; back to the theme's when leaving.
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? android.app.Activity)?.window
        val ctl = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val was = ctl?.isAppearanceLightStatusBars
        ctl?.isAppearanceLightStatusBars = false
        onDispose { if (was != null) ctl.isAppearanceLightStatusBars = was }
    }
    // Near the end of the timeline, load the next page.
    if (source == Source.TIMELINE) {
        LaunchedEffect(pager.currentPage) {
            if (pager.currentPage >= items.size - 10) gallery.moreTimeline()
        }
    }
    LaunchedEffect(pager.currentPage) { playLive = false }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            key = { items.getOrNull(it)?.id ?: it },
        ) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            val current = page == pager.currentPage
            when {
                item.isVideo -> Video(mediaUrl(server, item.full), current, onTap = { chrome = !chrome })
                playLive && current && item.live != null ->
                    Video(mediaUrl(server, item.live), true, loop = false, onTap = { playLive = false }) {
                        playLive = false
                    }
                else -> Photo(server, item, onTap = { chrome = !chrome })
            }
        }
        val item = items.getOrNull(pager.currentPage)
        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut()) {
            TopAppBar(
                title = {
                    Column {
                        Text(item?.let { takenTitle(it.taken) } ?: "", style = MaterialTheme.typography.titleMedium)
                        if (item?.date_estimated == true) {
                            Text("Date estimated", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0x66000000),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
            )
        }
        if (item != null) {
            AnimatedVisibility(
                chrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
            ) {
                HorizontalFloatingToolbar(expanded = true) {
                    IconToggleButton(
                        checked = item.fav,
                        onCheckedChange = { gallery.setFav(item, it) },
                    ) {
                        Icon(
                            if (item.fav) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = if (item.fav) "Not a favourite" else "Favourite",
                        )
                    }
                    if (item.live != null) {
                        IconToggleButton(checked = playLive, onCheckedChange = { playLive = it }) {
                            Icon(Icons.Outlined.MotionPhotosOn, contentDescription = "Play the Live Photo")
                        }
                    }
                    IconButton(onClick = { info = item }) { Icon(Icons.Outlined.Info, "Details") }
                }
            }
        }
    }
    info?.let { InfoSheet(it, onDismiss = { info = null }) }
}

/** A photo that zooms with two fingers or a double tap; swipes go to the pager unless zoomed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Photo(server: String, item: Item, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        offset = if (scale == 1f) Offset.Zero else offset + pan * scale
    }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .transformable(state, canPan = { scale > 1f }),
        contentAlignment = Alignment.Center,
    ) {
        SubcomposeAsyncImage(
            model = mediaUrl(server, item.full),
            contentDescription = takenTitle(item.taken),
            contentScale = ContentScale.Fit,
            loading = {
                // The thumbnail, sharp enough while the full picture loads.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = mediaUrl(server, item.thumb),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                    LoadingIndicator(Modifier.size(40.dp))
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

/** A video (or a Live Photo's clip) played with the app's token. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun Video(url: String, playing: Boolean, loop: Boolean = false, onTap: () -> Unit, onEnded: () -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as LichtbildApp
    val player = remember(url) {
        ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(app.mediaHttp)))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(url))
                repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                prepare()
            }
    }
    var isPlaying by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(p: Boolean) {
                isPlaying = p
            }
            override fun onPlayerError(error: PlaybackException) {
                failed = if (error.errorCode in 2000..2999) {
                    "The video can't be loaded. Check the connection to the server."
                } else {
                    "This phone can't play this video."
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) onEnded()
            }
        }
        player.addListener(l)
        // It may have failed before this listener was attached.
        player.playerError?.let { l.onPlayerError(it) }
        onDispose {
            player.removeListener(l)
            player.release()
        }
    }
    LaunchedEffect(playing) { player.playWhenReady = playing }
    Box(
        Modifier.fillMaxSize().pointerInput(url) { detectTapGestures(onTap = { onTap() }) },
        contentAlignment = Alignment.Center,
    ) {
        PlayerSurface(player = player, modifier = Modifier.fillMaxWidth())
        failed?.let {
            Text(it, color = Color.White, modifier = Modifier.padding(32.dp))
            return@Box
        }
        FilledIconButton(
            onClick = { if (player.isPlaying) player.pause() else player.play() },
            modifier = Modifier.size(64.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0x66000000)),
        ) {
            Icon(
                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InfoSheet(item: Item, onDismiss: () -> Unit) {
    val app = LocalContext.current.applicationContext as LichtbildApp
    val detail by produceState<Result<ItemDetail>?>(null, item.id) {
        value = runCatching { app.api()!!.item(item.id) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            ListItem(
                headlineContent = { Text(takenTitle(item.taken)) },
                supportingContent = { if (item.date_estimated) Text("Date estimated from the file") },
                overlineContent = { Text("Taken") },
            )
            val d = detail
            when {
                d == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
                d.isFailure -> ListItem(headlineContent = { Text(explain(d.exceptionOrNull()!!)) })
                else -> {
                    val v = d.getOrThrow()
                    if (v.place != null) {
                        ListItem(
                            overlineContent = { Text("Place") },
                            headlineContent = { Text(v.place) },
                            supportingContent = { if (v.estimated_place) Text("Estimated from nearby pictures") },
                        )
                    }
                }
            }
            ListItem(
                overlineContent = { Text(if (item.isVideo) "Video" else "Photo") },
                headlineContent = {
                    Text(
                        buildString {
                            if (item.width > 0) append("${item.width} × ${item.height}")
                            item.duration_ms?.let { append(" · ${duration(it)}") }
                        },
                    )
                },
                supportingContent = { Text("Library: ${item.library}") },
            )
            if (item.copies > 1) {
                ListItem(headlineContent = { Text("${item.copies} copies of this picture") })
            }
        }
    }
}
