package eu.pulseengine.lichtbild.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import eu.pulseengine.lichtbild.data.Item
import eu.pulseengine.lichtbild.data.mediaUrl
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** "July 2024" for "2024-07"; "Date unknown" when there is none. */
fun monthTitle(ym: String): String = runCatching {
    YearMonth.parse(ym).format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()))
}.getOrDefault("Date unknown")

/** "6 Jul 2024, 10:00" for "2024-07-06T10:00:00". */
fun takenTitle(taken: String): String = runCatching {
    java.time.LocalDateTime.parse(taken).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM))
}.getOrDefault("Date unknown")

fun duration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Square tiles of `items`, with a heading per month when `byMonth`. Asks
 * for more with `onMore` when the end comes near.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PhotoGrid(
    server: String,
    items: List<Item>,
    loading: Boolean,
    byMonth: Boolean,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    state: LazyGridState = rememberLazyGridState(),
    header: (@Composable () -> Unit)? = null,
    onMore: (() -> Unit)? = null,
) {
    if (onMore != null) {
        val nearEnd by remember(items) {
            derivedStateOf {
                val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                last >= state.layoutInfo.totalItemsCount - 30
            }
        }
        LaunchedEffect(nearEnd, items.size) { if (nearEnd && items.isNotEmpty()) onMore() }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        state = state,
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        header?.let { h -> item(span = { GridItemSpan(maxLineSpan) }, key = "header") { h() } }
        var month: String? = null
        items.forEachIndexed { i, it ->
            if (byMonth && it.month != month) {
                month = it.month
                val title = monthTitle(it.month)
                item(span = { GridItemSpan(maxLineSpan) }, key = "m${it.month}#$i", contentType = "month") {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
                    )
                }
            }
            item(key = it.id, contentType = "tile") { Tile(server, it) { onOpen(i) } }
        }
        if (loading) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
            }
        }
    }
}

@Composable
private fun Tile(server: String, item: Item, onClick: () -> Unit) {
    Box(
        Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = mediaUrl(server, item.thumb),
            contentDescription = takenTitle(item.taken),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            Modifier.align(Alignment.TopEnd).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (item.live != null) Badge("LIVE")
            if (item.isVideo) {
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x99000000))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(12.dp))
                    Text(duration(item.duration_ms ?: 0), color = Color.White, fontSize = 11.sp)
                }
            }
        }
        if (item.fav) {
            Icon(
                Icons.Filled.Favorite,
                contentDescription = "Favourite",
                tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).size(16.dp),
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
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x99000000))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
