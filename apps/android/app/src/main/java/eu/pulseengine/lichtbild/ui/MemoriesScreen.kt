package eu.pulseengine.lichtbild.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

/** A section heading with an optional "See all". */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Section(title: String, inset: Boolean = true, trailing: (@Composable () -> Unit)? = null, more: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (inset) 16.dp else 0.dp, end = if (inset) 4.dp else 0.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.weight(1f))
        trailing?.invoke()
        if (more != null) {
            TextButton(onClick = more) {
                Text("See all")
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(start = 4.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MemoriesScreen(ctx: Ctx) {
    val g = ctx.gallery
    LaunchedEffect(Unit) {
        if (g.home.value == null) g.loadHome()
        if (g.list(Source.RECENT).isEmpty()) g.load(Source.RECENT)
    }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Memories") },
                subtitle = { Text("On this day, birthdays, trips and days to remember") },
                scrollBehavior = scroll,
            )
        },
    ) { pad ->
        val h = g.home.value
        if (h == null) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                g.homeError.value?.let { Empty(it) } ?: LoadingIndicator()
            }
            return@Scaffold
        }
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp)) {
            item(key = "carousel") {
                MemoryCarousel(ctx.server, memories(ctx), height = 260)
            }
            // On this day, one strip per year.
            val byYear = h.on_this_day.groupBy { it.taken.take(4) }.toSortedMap(compareByDescending { it })
            if (byYear.isNotEmpty()) {
                item(key = "otd") { Section("On this day") { ctx.list("On this day", Source.ON_THIS_DAY) } }
                val now = LocalDate.now().year
                for ((year, items) in byYear) {
                    item(key = "otd$year") {
                        val ago = year.toIntOrNull()?.let { now - it }
                        Text(
                            when (ago) { null -> year; 1 -> "1 year ago · $year"; else -> "$ago years ago · $year" },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp, top = 4.dp),
                        )
                        val all = g.list(Source.ON_THIS_DAY)
                        ThumbStrip(ctx.server, items) { i -> ctx.open(Source.ON_THIS_DAY, all.indexOf(items[i]).coerceAtLeast(0)) }
                    }
                }
            }
            if (g.trips.value.isNotEmpty()) {
                item(key = "trips") { Section("Trips") { ctx.nav.navigate(TripsRoute) } }
                item(key = "tripcards") {
                    MemoryCarousel(ctx.server, memories(ctx).filter { m -> g.trips.value.any { daysTitle(it.from, it.to) == m.subtitle } })
                }
            }
            if (g.events.value.isNotEmpty()) {
                item(key = "events") { Section("Days to remember") { ctx.nav.navigate(EventsRoute) } }
                items(g.events.value.take(4), key = { "ev" + it.from }) { e ->
                    val title = e.place ?: e.people.take(2).joinToString(" & ").ifEmpty { "A day to remember" }
                    WideCard(ctx.server, title, buildString {
                        append(daysTitle(e.from, e.to))
                        append(" · ${e.items} pictures")
                        if (e.people.isNotEmpty()) append(" · ${e.people.joinToString(", ")}")
                    }, e.cover) {
                        ctx.list(title, Source.days(e.from.take(10), e.to.take(10)), daysTitle(e.from, e.to))
                    }
                }
            }
            val recent = g.list(Source.RECENT)
            if (recent.isNotEmpty()) {
                item(key = "recent") { Section("Recently added") { ctx.list("Recently added", Source.RECENT) } }
                item(key = "recentstrip") { ThumbStrip(ctx.server, recent.take(20)) { ctx.open(Source.RECENT, it) } }
            }
            if (byYear.isEmpty() && h.birthdays.isEmpty() && g.trips.value.isEmpty() && g.events.value.isEmpty()) {
                item { Empty("No memories yet. They appear as the libraries fill: earlier years on today's date, birthdays, trips and busy days.") }
            }
        }
    }
}

/** A wide picture card with a title over a scrim. */
@Composable
fun WideCard(server: String, title: String, subtitle: String, cover: String?, onClick: () -> Unit) {
    Box(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().aspectRatio(2f)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = title, onClick = onClick),
    ) {
        AsyncImage(cover?.let { mediaUrl(server, it) }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xB3000000))))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsScreen(ctx: Ctx) {
    val g = ctx.gallery
    LaunchedEffect(Unit) { if (g.home.value == null) g.loadHome() }
    Scaffold(topBar = { BackBar("Trips", ctx.nav, "Days away from home") }) { pad ->
        if (g.trips.value.isEmpty()) {
            Box(Modifier.padding(pad)) { Empty("No trips yet. A trip is a run of days with pictures far from home.") }
            return@Scaffold
        }
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 24.dp)) {
            items(g.trips.value, key = { it.from }) { t ->
                val title = t.places.take(3).joinToString(", ").ifEmpty { "A trip" }
                WideCard(ctx.server, title, "${daysTitle(t.from, t.to)} · ${t.items} pictures", t.cover) {
                    ctx.list(title, Source.days(t.from, t.to), daysTitle(t.from, t.to))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsScreen(ctx: Ctx) {
    val g = ctx.gallery
    LaunchedEffect(Unit) { if (g.home.value == null) g.loadHome() }
    Scaffold(topBar = { BackBar("Days to remember", ctx.nav, "Many pictures at one time and place") }) { pad ->
        if (g.events.value.isEmpty()) {
            Box(Modifier.padding(pad)) { Empty("Nothing yet. A day to remember is a burst of pictures at one place.") }
            return@Scaffold
        }
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(g.events.value, key = { it.from }) { e ->
                val title = e.place ?: e.people.take(2).joinToString(" & ").ifEmpty { "A day to remember" }
                WideCard(ctx.server, title, "${daysTitle(e.from, e.to)} · ${e.items} pictures", e.cover) {
                    ctx.list(title, Source.days(e.from.take(10), e.to.take(10)), daysTitle(e.from, e.to))
                }
            }
        }
    }
}
