package eu.pulseengine.lichtbild.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import eu.pulseengine.lichtbild.data.Item
import eu.pulseengine.lichtbild.data.mediaUrl
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** "July 2024" for "2024-07"; "Date unknown" when there is none. */
fun monthTitle(ym: String): String = runCatching {
    YearMonth.parse(ym).format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()))
}.getOrDefault("Date unknown")

/** "Sat, 6 Jul 2024" for "2024-07-06"; "Today" and "Yesterday" for those. */
fun dayTitle(day: String): String = runCatching {
    val d = LocalDate.parse(day)
    val today = LocalDate.now()
    when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy", Locale.getDefault()))
    }
}.getOrDefault("Date unknown")

/** "6 Jul 2024, 10:00" for "2024-07-06T10:00:00". */
fun takenTitle(taken: String): String = runCatching {
    java.time.LocalDateTime.parse(taken).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM))
}.getOrDefault("Date unknown")

fun duration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** How a grid groups its tiles under headings. */
enum class Grouping { None, Day, Month, Year }

/** The column counts a pinch steps through, and the heading that fits each. */
val DENSITIES = listOf(2, 3, 4, 6, 8)

fun groupingFor(columns: Int): Grouping = when {
    columns <= 4 -> Grouping.Day
    columns <= 6 -> Grouping.Month
    else -> Grouping.Year
}

private fun Item.groupKey(g: Grouping): String = when (g) {
    Grouping.None -> ""
    Grouping.Day -> taken.take(10)
    Grouping.Month -> month
    Grouping.Year -> taken.take(4)
}

private fun groupTitle(key: String, g: Grouping): String = when {
    key.isEmpty() -> "Date unknown"
    g == Grouping.Day -> dayTitle(key)
    g == Grouping.Month -> monthTitle(key)
    else -> key
}

/**
 * Tiles of `items` under day, month or year headings. Pinching changes the
 * number of columns (`onColumns`); a long press starts selecting
 * (`selected`, `onSelect`); `onMore` asks for the next page near the end.
 * A scrubber on the right edge shows the month while dragging.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PhotoGrid(
    server: String,
    items: List<Item>,
    loading: Boolean,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 4,
    onColumns: ((Int) -> Unit)? = null,
    grouping: Grouping = groupingFor(columns),
    selected: Set<Long> = emptySet(),
    onSelect: ((Item) -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    state: LazyGridState = rememberLazyGridState(),
    header: (@Composable () -> Unit)? = null,
    onMore: (() -> Unit)? = null,
) {
    if (onMore != null) {
        val nearEnd by remember(items) {
            derivedStateOf {
                val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                last >= state.layoutInfo.totalItemsCount - 40
            }
        }
        LaunchedEffect(nearEnd, items.size) { if (nearEnd && items.isNotEmpty()) onMore() }
    }
    val haptics = LocalHapticFeedback.current
    var pinch by remember { mutableFloatStateOf(1f) }
    val pinchScale by animateFloatAsState(pinch.coerceIn(0.85f, 1.15f), label = "pinch")
    // Where each item sits in the grid (headings take rows), for the scrubber.
    val rows = remember(items, grouping, header != null) {
        val pos = IntArray(items.size)
        var n = if (header != null) 1 else 0
        var key: String? = null
        items.forEachIndexed { i, it ->
            val k = it.groupKey(grouping)
            if (grouping != Grouping.None && k != key) {
                key = k
                n++
            }
            pos[i] = n++
        }
        pos
    }
    Box(
        modifier
            .fillMaxSize()
            .pointerInput(columns, onColumns) {
                if (onColumns == null) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var zoom = 1f
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            zoom *= event.calculateZoom()
                            pinch = zoom
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    val i = DENSITIES.indexOf(columns).coerceAtLeast(0)
                    val next = when {
                        zoom > 1.25f -> DENSITIES.getOrNull(i - 1)
                        zoom < 0.8f -> DENSITIES.getOrNull(i + 1)
                        else -> null
                    }
                    pinch = 1f
                    if (next != null) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onColumns(next)
                    }
                }
            },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            modifier = Modifier.fillMaxSize().scale(pinchScale),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            header?.let { h -> item(span = { GridItemSpan(maxLineSpan) }, key = "header", contentType = "header") { h() } }
            var key: String? = null
            items.forEachIndexed { i, it ->
                val k = it.groupKey(grouping)
                if (grouping != Grouping.None && k != key) {
                    key = k
                    val title = groupTitle(k, grouping)
                    item(span = { GridItemSpan(maxLineSpan) }, key = "g$k#$i", contentType = "heading") {
                        Heading(title, grouping)
                    }
                }
                item(key = it.id, contentType = "tile") {
                    Tile(
                        server = server,
                        item = it,
                        small = columns >= 6,
                        selecting = selected.isNotEmpty(),
                        selected = it.id in selected,
                        onClick = {
                            if (selected.isNotEmpty() && onSelect != null) onSelect(it) else onOpen(i)
                        },
                        onLongClick = onSelect?.let { sel ->
                            {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                sel(it)
                            }
                        },
                    )
                }
            }
            if (loading) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                }
            }
        }
        if (items.size > 60) Scrubber(items, rows, state, contentPadding)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Heading(title: String, grouping: Grouping) {
    val style = when (grouping) {
        Grouping.Day -> MaterialTheme.typography.titleMediumEmphasized
        else -> MaterialTheme.typography.headlineSmallEmphasized
    }
    Text(
        title,
        style = style,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = if (grouping == Grouping.Day) 20.dp else 28.dp, bottom = 10.dp),
    )
}

/**
 * The fast scroller: a handle on the right edge that follows the scroll and
 * can be dragged; while it moves, a bubble names the month.
 */
@Composable
private fun Scrubber(items: List<Item>, rows: IntArray, state: LazyGridState, pad: PaddingValues) {
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val first by remember(items) {
        derivedStateOf {
            val gi = state.firstVisibleItemIndex
            rows.indexOfFirst { it >= gi }.let { if (it < 0) items.lastIndex else it }
        }
    }
    val scrolling by remember { derivedStateOf { state.isScrollInProgress } }
    val frac = if (dragging) dragFrac else first.toFloat() / items.lastIndex.coerceAtLeast(1)
    val visible = dragging || scrolling
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 8.dp),
    ) {
        val track = maxHeight - 48.dp
        val y by animateDpAsState(track * frac, label = "thumb")
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopEnd)) {
            Box(Modifier.fillMaxHeight().width(120.dp)) {
                if (dragging) {
                    val label = items.getOrNull(first)?.let { monthTitle(it.month) } ?: ""
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.align(Alignment.TopEnd)
                            .offset { IntOffset(with(density) { -40.dp.roundToPx() }, with(density) { (track * frac).roundToPx() }) },
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                    }
                }
                Box(
                    Modifier.align(Alignment.TopEnd)
                        .offset { IntOffset(0, with(density) { y.roundToPx() }) }
                        .size(width = 28.dp, height = 48.dp)
                        .padding(end = 4.dp)
                        .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 8.dp, bottomEnd = 8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .semantics { contentDescription = "Scroll through the dates" }
                        .pointerInput(items) {
                            val trackPx = track.toPx()
                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragging = true
                                    dragFrac = frac
                                },
                                onDragEnd = { dragging = false },
                                onDragCancel = { dragging = false },
                            ) { change, dy ->
                                change.consume()
                                dragFrac = (dragFrac + dy / trackPx).coerceIn(0f, 1f)
                                val i = (dragFrac * items.lastIndex).roundToInt()
                                scope.launch { state.scrollToItem(rows[i]) }
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun Tile(
    server: String,
    item: Item,
    small: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val inset by animateDpAsState(if (selected) 10.dp else 0.dp, label = "inset")
    val corner by animateDpAsState(if (selected) 16.dp else if (small) 2.dp else 6.dp, label = "corner")
    Box(
        Modifier
            .aspectRatio(1f)
            .semantics {
                contentDescription = buildString {
                    append(if (item.isVideo) "Video, " else "Photo, ")
                    append(takenTitle(item.taken))
                    if (item.fav) append(", favourite")
                }
                if (selecting) stateDescription = if (selected) "Selected" else "Not selected"
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        AsyncImage(
            model = mediaUrl(server, item.thumb),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().padding(inset).clip(RoundedCornerShape(corner))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        if (!small) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(5.dp + inset),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (item.live != null) Badge("LIVE")
                if (item.isVideo) {
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x99000000))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(12.dp))
                        Text(duration(item.duration_ms ?: 0), color = Color.White, fontSize = 11.sp)
                    }
                }
            }
            if (item.fav) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(inset).size(32.dp)
                        .background(Brush.radialGradient(listOf(Color(0x66000000), Color.Transparent))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Favorite, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (selecting) {
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp)
                    .background(if (selected) Color.White else Color(0x33000000), CircleShape),
            )
        }
    }
}

@Composable
private fun Badge(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x99000000))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** A strip of rounded thumbnails, for memories and "looks like". */
@Composable
fun ThumbStrip(server: String, items: List<Item>, height: Int = 120, onOpen: (Int) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items.size, key = { items[it].id }) { i ->
            AsyncImage(
                model = mediaUrl(server, items[i].thumb),
                contentDescription = takenTitle(items[i].taken),
                contentScale = ContentScale.Crop,
                modifier = Modifier.height(height.dp).aspectRatio(0.8f).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .combinedClickable(onClick = { onOpen(i) }),
            )
        }
    }
}
