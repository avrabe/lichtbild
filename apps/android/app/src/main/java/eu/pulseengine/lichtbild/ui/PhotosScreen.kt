package eu.pulseengine.lichtbild.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.pulseengine.lichtbild.data.mediaUrl
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A memory card: what it is, its picture, where it leads. */
data class Memory(val title: String, val subtitle: String, val cover: String?, val open: () -> Unit)

/** "6–14 Jul 2024" for a run of days. */
fun daysTitle(from: String, to: String): String = runCatching {
    val a = LocalDate.parse(from.take(10))
    val b = LocalDate.parse(to.take(10))
    val day = DateTimeFormatter.ofPattern("d", Locale.getDefault())
    val dm = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    val full = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    when {
        a == b -> b.format(full)
        a.year == b.year && a.month == b.month -> "${a.format(day)}–${b.format(full)}"
        a.year == b.year -> "${a.format(dm)} – ${b.format(full)}"
        else -> "${a.format(full)} – ${b.format(full)}"
    }
}.getOrDefault(from)

/** The memories to show on top of Photos and in Memories, newest kinds first. */
fun memories(ctx: Ctx): List<Memory> {
    val g = ctx.gallery
    val h = g.home.value ?: return emptyList()
    val out = mutableListOf<Memory>()
    for (b in h.birthdays) {
        out += Memory(
            "Happy birthday, ${b.name}",
            b.turns?.let { "Turns $it today" } ?: "Today",
            b.items.firstOrNull()?.thumb,
        ) { ctx.list("${b.name}'s birthday", Source.birthday(b.id)) }
    }
    if (h.on_this_day.isNotEmpty()) {
        val years = h.on_this_day.mapNotNull { it.taken.take(4).toIntOrNull() }.distinct().sorted()
        val now = LocalDate.now().year
        val ago = years.firstOrNull()?.let { now - it }
        out += Memory(
            "On this day",
            if (years.size > 1) "${years.size} years, back to ${years.first()}" else ago?.let { if (it == 1) "1 year ago" else "$it years ago" } ?: "",
            h.on_this_day.first().thumb,
        ) { ctx.list("On this day", Source.ON_THIS_DAY) }
    }
    for (t in g.trips.value.take(3)) {
        val title = t.places.take(2).joinToString(", ").ifEmpty { "A trip" }
        out += Memory(title, daysTitle(t.from, t.to), t.cover) {
            ctx.list(title, Source.days(t.from, t.to), daysTitle(t.from, t.to))
        }
    }
    for (e in g.events.value.take(3)) {
        val title = e.place ?: e.people.take(2).joinToString(" & ").ifEmpty { "A day to remember" }
        out += Memory(title, daysTitle(e.from, e.to), e.cover) {
            ctx.list(title, Source.days(e.from.take(10), e.to.take(10)), daysTitle(e.from, e.to))
        }
    }
    return out
}

/** Large rounded memory cards that scroll sideways (Material 3 carousel). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryCarousel(server: String, items: List<Memory>, height: Int = 220) {
    if (items.isEmpty()) return
    // One memory: a full-width card, not a narrow carousel slot.
    if (items.size == 1) {
        val m = items[0]
        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(height.dp).clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClickLabel = m.title, onClick = m.open)) {
            AsyncImage(m.cover?.let { mediaUrl(server, it) }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xB3000000))))
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                Text(m.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (m.subtitle.isNotEmpty()) Text(m.subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
            }
        }
        return
    }
    val state = rememberCarouselState { items.size }
    HorizontalMultiBrowseCarousel(
        state = state,
        preferredItemWidth = 200.dp,
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth().height(height.dp),
    ) { i ->
        val m = items[i]
        Box(
            Modifier.fillMaxSize()
                .maskClip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClickLabel = m.title, onClick = m.open),
        ) {
            AsyncImage(
                model = m.cover?.let { mediaUrl(server, it) },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // A scrim keeps the title readable on any picture.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xB3000000)),
                ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                Text(m.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                if (m.subtitle.isNotEmpty()) {
                    Text(m.subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PhotosScreen(ctx: Ctx, signOut: () -> Unit, switchServer: () -> Unit) {
    val g = ctx.gallery
    val items = g.list(Source.TIMELINE)
    LaunchedEffect(Unit) {
        if (items.isEmpty()) g.refresh(Source.TIMELINE)
        if (g.home.value == null) g.loadHome()
    }
    var menu by remember { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = scroll,
                title = { Text("lichtbild", style = MaterialTheme.typography.titleLargeEmphasized) },
                actions = {
                    IconButton(onClick = { ctx.nav.navigate(SearchRoute) }) { Icon(Icons.Outlined.Search, "Search") }
                    IconButton(onClick = { ctx.list("Videos", Source.VIDEOS) }) { Icon(Icons.Outlined.Videocam, "Videos") }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.AccountCircle, "Account") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Signed in as ${ctx.signed.server.user} on ${ctx.signed.server.name}") },
                            onClick = {},
                            enabled = false,
                        )
                        DropdownMenuItem(
                            text = { Text("Other server") },
                            leadingIcon = { Icon(Icons.Outlined.Dns, null) },
                            onClick = { menu = false; switchServer() },
                        )
                        DropdownMenuItem(
                            text = { Text("Sign out") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
                            onClick = { menu = false; signOut() },
                        )
                    }
                },
            )
        },
    ) { pad ->
        val loading = g.loading[Source.TIMELINE] == true
        PullToRefreshBox(
            isRefreshing = loading && items.isEmpty(),
            onRefresh = { g.refresh(Source.TIMELINE) },
            modifier = Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()),
        ) {
            val error = g.errors[Source.TIMELINE]
            if (items.isEmpty() && !loading) {
                Empty(error ?: "No photos yet. The server is still looking through the libraries.")
            } else {
                val mem = memories(ctx)
                PhotoGrid(
                    server = ctx.server,
                    items = items,
                    loading = loading,
                    onOpen = { ctx.open(Source.TIMELINE, it) },
                    columns = g.columns.intValue,
                    onColumns = { g.columns.intValue = it },
                    selected = g.selected.value,
                    onSelect = { g.toggle(it) },
                    onMore = { g.more(Source.TIMELINE) },
                    contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 96.dp),
                    header = if (mem.isEmpty()) null else {
                        {
                            Column(Modifier.padding(top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                MemoryCarousel(ctx.server, mem)
                            }
                        }
                    },
                )
            }
        }
    }
}
