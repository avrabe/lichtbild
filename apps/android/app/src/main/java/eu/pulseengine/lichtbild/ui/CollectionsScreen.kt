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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.data.AlbumRow
import eu.pulseengine.lichtbild.data.CountryRow
import eu.pulseengine.lichtbild.data.PersonRow
import eu.pulseengine.lichtbild.data.mediaUrl

/** A flag for a two-letter country code, from regional indicator letters. */
fun flag(code: String): String =
    if (code.length == 2 && code.all { it in 'A'..'Z' }) code.map { Character.toChars(0x1F1E6 + (it - 'A')).concatToString() }.joinToString("") else ""

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CollectionsScreen(ctx: Ctx) {
    val g = ctx.gallery
    val app = LocalContext.current.applicationContext as LichtbildApp
    LaunchedEffect(Unit) { g.loadAlbums() }
    val people by produceState<List<PersonRow>?>(null, ctx.server) { value = runCatching { app.api()!!.people().people }.getOrDefault(emptyList()) }
    val countries by produceState<List<CountryRow>?>(null, ctx.server) {
        value = runCatching { app.api()!!.countries().countries }.getOrDefault(emptyList())
    }
    var creating by remember { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar(title = { Text("Collections") }, scrollBehavior = scroll) },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(16.dp, pad.calculateTopPadding() + 8.dp, 16.dp, pad.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Shortcut("Favourites", Icons.Outlined.FavoriteBorder, Modifier.weight(1f)) { ctx.list("Favourites", Source.FAVOURITES) }
                    Shortcut("Videos", Icons.Outlined.Videocam, Modifier.weight(1f)) { ctx.list("Videos", Source.VIDEOS) }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Shortcut("Recently added", Icons.Outlined.NewReleases, Modifier.weight(1f)) { ctx.list("Recently added", Source.RECENT) }
                    Shortcut("Hidden", Icons.Outlined.VisibilityOff, Modifier.weight(1f)) { ctx.list("Hidden for you", Source.HIDDEN) }
                }
            }
            val p = people
            if (!p.isNullOrEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Section("People", inset = false) { ctx.nav.navigate(PeopleRoute) } }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(p.take(20), key = { it.id }) { person -> PersonCircle(ctx, person, 80) }
                    }
                }
            }
            val c = countries
            if (!c.isNullOrEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Section("Places", inset = false) { ctx.nav.navigate(PlacesRoute) } }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(c.take(12), key = { it.code }) { country ->
                            Cover(ctx, "${flag(country.code)} ${country.name}", "${country.items} pictures", country.cover, Icons.Outlined.Public,
                                Modifier.width(150.dp)) { ctx.list(country.name, Source.search(country.name)) }
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Section("Albums", inset = false, trailing = {
                    IconButton(onClick = { creating = true }) { Icon(Icons.Outlined.Add, "New album") }
                })
            }
            val a = g.albums.value
            when {
                a == null -> item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                a.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("No albums yet. Select pictures in Photos and add them to a new album.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> items(a, key = { it.id }) { album -> AlbumTile(ctx, album) }
            }
        }
    }
    if (creating) {
        NameDialog("New album", "", onDismiss = { creating = false }) { name ->
            ctx.gallery.addToAlbum(null, name, emptySet())
            creating = false
        }
    }
}

@Composable
private fun Shortcut(title: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PersonCircle(ctx: Ctx, person: PersonRow, size: Int) {
    Column(
        Modifier.width((size + 16).dp).clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = person.name) { ctx.list(person.name, Source.person(person.id), "${person.photos} photos") },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AsyncImage(
            model = person.face?.let { mediaUrl(ctx.server, it) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size.dp).clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        Text(person.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun Cover(ctx: Ctx, title: String, subtitle: String, cover: String?, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) {
                AsyncImage(mediaUrl(ctx.server, cover), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(icon, null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        if (subtitle.isNotEmpty()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
    }
}

@Composable
private fun AlbumTile(ctx: Ctx, album: AlbumRow) {
    val subtitle = buildString {
        append("${album.items} pictures")
        if (!album.mine) append(" · shared with you") else if (album.shared) append(" · shared")
    }
    Cover(ctx, album.name, subtitle, album.cover?.let { "thumb/$it" }, Icons.Outlined.Add) {
        ctx.nav.navigate(ListRoute(album.name, Source.album(album.id), subtitle))
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(80) }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onDone(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PeopleScreen(ctx: Ctx) {
    val app = LocalContext.current.applicationContext as LichtbildApp
    val people by produceState<Result<List<PersonRow>>?>(null, ctx.server) { value = runCatching { app.api()!!.people().people } }
    Scaffold(topBar = { BackBar("People", ctx.nav) }) { pad ->
        val p = people
        when {
            p == null -> Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { LoadingIndicator() }
            p.isFailure -> Box(Modifier.padding(pad)) { Empty(explain(p.exceptionOrNull()!!)) }
            p.getOrThrow().isEmpty() -> Box(Modifier.padding(pad)) { Empty("No named people yet. Name faces in a photo's details.") }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(112.dp),
                contentPadding = PaddingValues(16.dp, pad.calculateTopPadding() + 8.dp, 16.dp, 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items(p.getOrThrow(), key = { it.id }) { PersonCircle(ctx, it, 96) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlacesScreen(ctx: Ctx) {
    val app = LocalContext.current.applicationContext as LichtbildApp
    val countries by produceState<Result<List<CountryRow>>?>(null, ctx.server) { value = runCatching { app.api()!!.countries().countries } }
    Scaffold(topBar = { BackBar("Places", ctx.nav, "Countries, by the nearest town of each picture") }) { pad ->
        val c = countries
        when {
            c == null -> Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { LoadingIndicator() }
            c.isFailure -> Box(Modifier.padding(pad)) { Empty(explain(c.exceptionOrNull()!!)) }
            c.getOrThrow().isEmpty() -> Box(Modifier.padding(pad)) { Empty("No places yet: no picture has a position.") }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(16.dp, pad.calculateTopPadding() + 8.dp, 16.dp, 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(c.getOrThrow(), key = { it.code }) { country ->
                    Cover(ctx, "${flag(country.code)} ${country.name}", "${country.items} pictures · ${country.days} days", country.cover,
                        Icons.Outlined.Public) { ctx.list(country.name, Source.search(country.name)) }
                }
            }
        }
    }
}

/** A titled grid of one list, with what can be done with it (an own album: rename, share, delete). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(ctx: Ctx, title: String, source: String, subtitle: String) {
    val g = ctx.gallery
    val items = g.list(source)
    LaunchedEffect(source) { g.load(source) }
    val albumId = source.takeIf { it.startsWith("album:") }?.substringAfter(':')?.toLongOrNull()
    val album = albumId?.let { id -> g.albums.value?.firstOrNull { it.id == id } }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var name by remember(title) { mutableStateOf(title) }
    Scaffold(
        topBar = {
            BackBar(name, ctx.nav, subtitle) {
                if (album?.mine == true) {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Album options") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Rename") }, { menu = false; renaming = true }, leadingIcon = { Icon(Icons.Outlined.Edit, null) })
                        DropdownMenuItem(
                            { Text(if (album.shared) "Stop sharing" else "Share with the household") },
                            { menu = false; g.shareAlbum(album.id, !album.shared) },
                            leadingIcon = { Icon(Icons.Outlined.Share, null) },
                        )
                        DropdownMenuItem({ Text("Delete album") }, { menu = false; deleting = true }, leadingIcon = { Icon(Icons.Outlined.Delete, null) })
                    }
                }
                if (source == Source.HIDDEN && g.selected.value.isNotEmpty()) {
                    TextButton(onClick = { g.unhide(g.selected.value); g.selected.value = emptySet() }) { Text("Show again") }
                }
                if (album?.mine == true && g.selected.value.isNotEmpty()) {
                    IconButton(onClick = { g.removeFromAlbum(album.id, g.selected.value); g.selected.value = emptySet() }) {
                        Icon(Icons.Outlined.RemoveCircleOutline, "Remove from album")
                    }
                }
            }
        },
    ) { pad ->
        val loading = g.loading[source] == true
        if (items.isEmpty() && !loading) {
            Box(Modifier.padding(pad)) {
                Empty(g.errors[source] ?: when (source) {
                    Source.HIDDEN -> "Nothing hidden. Pictures you hide disappear only for you."
                    Source.FAVOURITES -> "No favourites yet. Tap the heart on a picture."
                    else -> "Nothing here yet."
                })
            }
        } else {
            PhotoGrid(
                server = ctx.server,
                items = items,
                loading = loading && (items.isEmpty() || Source.paged(source)),
                onOpen = { ctx.open(source, it) },
                columns = g.columns.intValue.coerceAtMost(6),
                onColumns = { g.columns.intValue = it },
                grouping = if (source == Source.FAVOURITES || source.startsWith("search:")) Grouping.None else groupingFor(g.columns.intValue),
                selected = g.selected.value,
                onSelect = { g.toggle(it) },
                onMore = if (Source.paged(source)) ({ g.more(source) }) else null,
                contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 112.dp),
            )
        }
    }
    if (renaming && album != null) {
        NameDialog("Rename album", album.name, onDismiss = { renaming = false }) {
            g.renameAlbum(album.id, it)
            name = it
            renaming = false
        }
    }
    if (deleting && album != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete “${album.name}”?") },
            text = { Text("The album goes away. Its pictures stay in Photos.") },
            confirmButton = {
                TextButton(onClick = { g.deleteAlbum(album.id); deleting = false; ctx.nav.popBackStack() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}
