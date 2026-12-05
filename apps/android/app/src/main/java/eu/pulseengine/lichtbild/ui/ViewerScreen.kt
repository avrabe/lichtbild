package eu.pulseengine.lichtbild.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.toShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.core.net.toUri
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
fun ViewerScreen(ctx: Ctx, source: String, start: Int, onBack: () -> Unit, addToAlbum: (Long) -> Unit) {
    val gallery = ctx.gallery
    val server = ctx.server
    val items = gallery.list(source)
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val pager = rememberPagerState(initialPage = start.coerceIn(0, items.size - 1)) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf<Item?>(null) }
    var playLive by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    // Light status bar icons on the black viewer, and the system bars hide
    // with the controls; both come back when leaving.
    val view = androidx.compose.ui.platform.LocalView.current
    val window = (view.context as? android.app.Activity)?.window
    val ctl = remember(window) { window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) } }
    DisposableEffect(ctl) {
        val was = ctl?.isAppearanceLightStatusBars
        ctl?.isAppearanceLightStatusBars = false
        ctl?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            ctl?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            if (was != null) ctl.isAppearanceLightStatusBars = was
        }
    }
    LaunchedEffect(chrome) {
        val bars = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        if (chrome) ctl?.show(bars) else ctl?.hide(bars)
    }
    // Near the end of a paged list, load the next page.
    if (Source.paged(source)) {
        LaunchedEffect(pager.currentPage) {
            if (pager.currentPage >= items.size - 10) gallery.more(source)
        }
    }
    LaunchedEffect(pager.currentPage) { playLive = false }
    var drag by remember { mutableFloatStateOf(0f) }
    val fade = (1f - kotlin.math.abs(drag) / 1200f).coerceIn(0.3f, 1f)

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = fade))) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().graphicsLayer { translationY = drag },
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
                else -> Photo(
                    server, item,
                    onTap = { chrome = !chrome },
                    onDrag = { drag = it },
                    onDismiss = onBack,
                    onLongPress = if (item.live != null) ({ playLive = true }) else null,
                )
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
                    containerColor = Color.Transparent,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                modifier = Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent))),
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
                    IconButton(onClick = { scope.launch { shareItems(context, server, listOf(item)) } }) {
                        Icon(Icons.Outlined.Share, "Share")
                    }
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
                    Box {
                        IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                        DropdownMenu(more, { more = false }) {
                            DropdownMenuItem({ Text("Add to album") }, { more = false; addToAlbum(item.id) },
                                leadingIcon = { Icon(Icons.Outlined.LibraryAdd, null) })
                            DropdownMenuItem({ Text("Save to this phone") }, { more = false; scope.launch { saveToPhone(context, server, item) } },
                                leadingIcon = { Icon(Icons.Outlined.Download, null) })
                            if (!item.isVideo) {
                                DropdownMenuItem({ Text("Set as wallpaper") }, { more = false; scope.launch { setAsWallpaper(context, server, item) } },
                                    leadingIcon = { Icon(Icons.Outlined.Wallpaper, null) })
                            }
                            DropdownMenuItem({ Text("Hide for me") }, {
                                more = false
                                gallery.hide(setOf(item.id))
                                if (items.isEmpty()) onBack()
                            }, leadingIcon = { Icon(Icons.Outlined.VisibilityOff, null) })
                        }
                    }
                }
            }
        }
    }
    info?.let { InfoSheet(ctx, it, onDismiss = { info = null }) }
}

/** A photo that zooms with two fingers or a double tap; swipes go to the pager unless zoomed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Photo(
    server: String,
    item: Item,
    onTap: () -> Unit,
    onDrag: (Float) -> Unit = {},
    onDismiss: () -> Unit = {},
    onLongPress: (() -> Unit)? = null,
) {
    var dy by remember { mutableFloatStateOf(0f) }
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
                    onLongPress = { onLongPress?.invoke() },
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
            .transformable(state, canPan = { scale > 1f })
            // Swipe down (or up) to close, while not zoomed in.
            .draggable(
                rememberDraggableState { d ->
                    dy += d
                    onDrag(dy)
                },
                Orientation.Vertical,
                enabled = scale == 1f,
                onDragStopped = {
                    if (kotlin.math.abs(dy) > 220f) onDismiss() else {
                        dy = 0f
                        onDrag(0f)
                    }
                },
            ),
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun InfoSheet(ctx: Ctx, item: Item, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as LichtbildApp
    val detail by produceState<Result<ItemDetail>?>(null, item.id) {
        value = runCatching { app.api()!!.item(item.id) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            val v = detail?.getOrNull()
            ListItem(
                overlineContent = { Text("Taken") },
                headlineContent = { Text(takenTitle(item.taken) + (v?.taken_offset?.let { "  (UTC$it)" } ?: "")) },
                supportingContent = { Text(dateSource(v?.date_source, item.date_estimated)) },
                leadingContent = { Icon(Icons.Outlined.CalendarMonth, null) },
                modifier = Modifier.clickableRow {
                    onDismiss()
                    val day = item.taken.take(10)
                    if (day.length == 10) ctx.list(dayTitle(day), Source.days(day, day))
                },
            )
            val d = detail
            when {
                d == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                d.isFailure -> ListItem(headlineContent = { Text(explain(d.exceptionOrNull()!!)) })
            }
            if (v != null) {
                if (v.lat != null && v.lon != null) {
                    ListItem(
                        overlineContent = { Text("Place") },
                        headlineContent = { Text(v.place?.let { (if (v.estimated_place) "About " else "Near ") + it } ?: "%.5f, %.5f".format(v.lat, v.lon)) },
                        supportingContent = { Text(if (v.estimated_place) "Estimated from pictures taken shortly before or after · open in maps" else "Open in maps") },
                        leadingContent = { Icon(Icons.Outlined.Place, null) },
                        modifier = Modifier.clickableRow {
                            val uri = "geo:${v.lat},${v.lon}?q=${v.lat},${v.lon}".toUri()
                            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
                        },
                    )
                }
                if (v.faces.isNotEmpty()) {
                    Section("People")
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(v.faces.size) { i ->
                            val f = v.faces[i]
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(80.dp).clickableRow {
                                    if (f.person != null) {
                                        onDismiss()
                                        ctx.list(f.name ?: "", Source.person(f.person))
                                    }
                                },
                            ) {
                                AsyncImage(mediaUrl(ctx.server, f.face), null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(64.dp).clip(androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape()))
                                Text(f.name ?: "Not named", style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                    color = if (f.name == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                if (v.things.isNotEmpty()) {
                    Section("In the picture")
                    androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (t in v.things) {
                            androidx.compose.material3.SuggestionChip(
                                onClick = { onDismiss(); ctx.list(t.name, Source.search(t.name)) },
                                label = { Text(if (t.count > 1) "${t.count} × ${t.name}" else t.name) },
                            )
                        }
                    }
                }
                if (v.text.isNotEmpty()) {
                    Section("Text in the picture")
                    Text(v.text.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
                }
                if (v.transcript.isNotEmpty()) {
                    Section("What was said")
                    for (p in v.transcript) {
                        ListItem(
                            overlineContent = { Text(duration((p.start * 1000).toLong())) },
                            headlineContent = { Text(p.text) },
                        )
                    }
                }
                if (v.camera.isNotEmpty()) {
                    Section("Camera")
                    for (c in v.camera) {
                        ListItem(overlineContent = { Text(c.label) }, headlineContent = { Text(c.value) })
                    }
                }
            }
            ListItem(
                overlineContent = { Text(if (item.isVideo) "Video" else "Photo") },
                headlineContent = {
                    Text(
                        buildString {
                            if (item.width > 0) append("${item.width} × ${item.height}")
                            if (item.width > 0 && !item.isVideo) append(" · %.1f MP".format(item.width * item.height / 1e6))
                            item.duration_ms?.let { append(" · ${duration(it)}") }
                        },
                    )
                },
                supportingContent = { Text("Library: ${item.library}" + if ((v?.copies ?: item.copies) > 1) " · ${v?.copies ?: item.copies} copies" else "") },
                leadingContent = { Icon(Icons.Outlined.Image, null) },
            )
        }
    }
}

/** How the date was found, in plain words. */
private fun dateSource(s: String?, estimated: Boolean): String = when (s) {
    "exif" -> "From the camera"
    "exif-other" -> "From the camera (not the moment it was taken)"
    "file-name" -> "Estimated from the file name"
    "file-time" -> "Estimated from the file's time"
    "video", "video-utc" -> "From the camera"
    else -> if (estimated) "Estimated" else ""
}
