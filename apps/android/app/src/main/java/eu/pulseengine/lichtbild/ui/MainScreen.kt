package eu.pulseengine.lichtbild.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import coil3.compose.AsyncImage
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.Signed
import eu.pulseengine.lichtbild.data.AlbumRow
import eu.pulseengine.lichtbild.data.PersonRow
import eu.pulseengine.lichtbild.data.mediaUrl
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object PhotosRoute
@Serializable object SearchRoute
@Serializable object PeopleRoute
@Serializable object CollectionsRoute
@Serializable object FavouritesRoute
@Serializable data class PersonRoute(val id: Long, val name: String)
@Serializable data class AlbumRoute(val id: Long, val name: String)
@Serializable data class ViewerRoute(val source: String, val index: Int)

private data class Tab(val route: Any, val label: String, val on: ImageVector, val off: ImageVector)

private val tabs = listOf(
    Tab(PhotosRoute, "Photos", Icons.Filled.Photo, Icons.Outlined.Photo),
    Tab(SearchRoute, "Search", Icons.Filled.Search, Icons.Outlined.Search),
    Tab(PeopleRoute, "People", Icons.Filled.People, Icons.Outlined.People),
    Tab(CollectionsRoute, "Collections", Icons.Filled.Collections, Icons.Outlined.Collections),
)

/** The signed-in app: tabs on a phone, a rail on a tablet. */
@Composable
fun MainScreen(signed: Signed) {
    val gallery: Gallery = viewModel()
    val nav = rememberNavController()
    val app = LocalContext.current.applicationContext as LichtbildApp
    val scope = rememberCoroutineScope()
    val server = signed.server.url
    LaunchedEffect(server, signed.server.user) { gallery.clear() }
    LaunchedEffect(gallery.signedOut.value) {
        if (gallery.signedOut.value) app.store.signOut(server)
    }
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val inViewer = dest?.route?.contains("ViewerRoute") == true
    fun go(route: Any) = nav.navigate(route) {
        popUpTo(PhotosRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    val signOut: () -> Unit = {
        scope.launch {
            runCatching { app.api()?.signOut() }
            app.store.signOut(server)
        }
    }
    val switchServer: () -> Unit = { scope.launch { app.store.open(null) } }

    val content: @Composable () -> Unit = {
        NavHost(nav, startDestination = PhotosRoute) {
            composable<PhotosRoute> {
                PhotosScreen(signed, gallery, open = { nav.navigate(ViewerRoute(Source.TIMELINE, it)) }, signOut, switchServer)
            }
            composable<SearchRoute> { SearchScreen(server, gallery, nav) }
            composable<PeopleRoute> { PeopleScreen(server, nav) }
            composable<CollectionsRoute> { CollectionsScreen(server, nav) }
            composable<FavouritesRoute> {
                ListScreen("Favourites", server, gallery, Source.FAVOURITES, nav)
            }
            composable<PersonRoute> { e ->
                val r = e.toRoute<PersonRoute>()
                ListScreen(r.name, server, gallery, Source.person(r.id), nav)
            }
            composable<AlbumRoute> { e ->
                val r = e.toRoute<AlbumRoute>()
                ListScreen(r.name, server, gallery, Source.album(r.id), nav)
            }
            composable<ViewerRoute> { e ->
                val r = e.toRoute<ViewerRoute>()
                ViewerScreen(server, gallery, r.source, r.index, onBack = { nav.popBackStack() })
            }
        }
    }
    if (inViewer) {
        content()
        return
    }
    NavigationSuiteScaffold(
        navigationSuiteItems = {
            tabs.forEach { t ->
                val selected = dest?.route?.contains(t.route::class.qualifiedName ?: "-") == true
                item(
                    selected = selected,
                    onClick = { go(t.route) },
                    icon = { Icon(if (selected) t.on else t.off, contentDescription = null) },
                    label = { Text(t.label) },
                )
            }
        },
    ) { content() }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PhotosScreen(
    signed: Signed,
    gallery: Gallery,
    open: (Int) -> Unit,
    signOut: () -> Unit,
    switchServer: () -> Unit,
) {
    val items = gallery.list(Source.TIMELINE)
    LaunchedEffect(Unit) { if (items.isEmpty()) gallery.refreshTimeline() }
    var menu by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(signed.server.name) },
                actions = {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Outlined.AccountCircle, contentDescription = "Account")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Signed in as ${signed.server.user}") },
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
        val loading = gallery.loading[Source.TIMELINE] == true
        PullToRefreshBox(
            isRefreshing = loading && items.isEmpty(),
            onRefresh = { gallery.refreshTimeline() },
            modifier = Modifier.padding(top = pad.calculateTopPadding()),
        ) {
            val error = gallery.errors[Source.TIMELINE]
            if (items.isEmpty() && !loading) {
                Empty(error ?: "No photos yet.")
            } else {
                PhotoGrid(
                    server = signed.server.url,
                    items = items,
                    loading = loading,
                    byMonth = true,
                    onOpen = open,
                    onMore = { gallery.moreTimeline() },
                    contentPadding = PaddingValues(bottom = pad.calculateBottomPadding()),
                )
            }
        }
    }
}

/** A titled list: favourites, an album, a person's photos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListScreen(title: String, server: String, gallery: Gallery, source: String, nav: NavHostController) {
    val items = gallery.list(source)
    LaunchedEffect(source) { gallery.load(source) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        },
    ) { pad ->
        val loading = gallery.loading[source] == true
        if (items.isEmpty() && !loading) {
            Box(Modifier.padding(pad)) { Empty(gallery.errors[source] ?: "Nothing here yet.") }
        } else {
            PhotoGrid(
                server = server,
                items = items,
                loading = loading && items.isEmpty(),
                byMonth = source != Source.FAVOURITES,
                onOpen = { nav.navigate(ViewerRoute(source, it)) },
                contentPadding = pad,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchScreen(server: String, gallery: Gallery, nav: NavHostController) {
    var query by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    val bar = rememberSearchBarState()
    Scaffold(
        topBar = {
            SearchBar(
                state = bar,
                inputField = {
                    SearchBarDefaults.InputField(
                        query = query,
                        onQueryChange = { query = it },
                        onSearch = {
                            asked = it.trim()
                            if (asked.isNotEmpty()) gallery.load(Source.search(asked))
                        },
                        expanded = false,
                        onExpandedChange = {},
                        placeholder = { Text("Search words, places, people, things") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    )
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        },
    ) { pad ->
        if (asked.isEmpty()) {
            Box(Modifier.padding(pad)) {
                Empty("Search what was said in videos, text in pictures, places, dates, names and what pictures show.")
            }
            return@Scaffold
        }
        val src = Source.search(asked)
        val hits = gallery.list(src)
        val looks = gallery.list(Source.looks(asked))
        val loading = gallery.loading[src] == true
        if (hits.isEmpty() && looks.isEmpty() && !loading) {
            Box(Modifier.padding(pad)) { Empty(gallery.errors[src] ?: "Nothing found for “$asked”.") }
            return@Scaffold
        }
        // Exact hits first; pictures that only look like the words below, as their own list.
        Column(Modifier.padding(pad)) {
            if (hits.isNotEmpty() || loading) {
                PhotoGrid(
                    server = server,
                    items = hits,
                    loading = loading,
                    byMonth = false,
                    onOpen = { nav.navigate(ViewerRoute(src, it)) },
                    modifier = Modifier.weight(if (looks.isEmpty()) 1f else 0.6f),
                )
            }
            if (looks.isNotEmpty()) {
                Text(
                    "Looks like “$asked”",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 8.dp),
                )
                PhotoGrid(
                    server = server,
                    items = looks,
                    loading = false,
                    byMonth = false,
                    onOpen = { nav.navigate(ViewerRoute(Source.looks(asked), it)) },
                    modifier = Modifier.weight(if (hits.isEmpty()) 1f else 0.4f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PeopleScreen(server: String, nav: NavHostController) {
    val app = LocalContext.current.applicationContext as LichtbildApp
    val people by produceState<Result<List<PersonRow>>?>(null, server) {
        value = runCatching { app.api()!!.people().people }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("People") }) }) { pad ->
        val p = people
        when {
            p == null -> Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { LoadingIndicator() }
            p.isFailure -> Box(Modifier.padding(pad)) { Empty(explain(p.exceptionOrNull()!!)) }
            p.getOrThrow().isEmpty() -> Box(Modifier.padding(pad)) {
                Empty("No named people yet. Name faces on the web, under People.")
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(112.dp),
                contentPadding = PaddingValues(16.dp, pad.calculateTopPadding() + 8.dp, 16.dp, 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(p.getOrThrow(), key = { it.id }) { person ->
                    Column(
                        Modifier.clickable { nav.navigate(PersonRoute(person.id, person.name)) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AsyncImage(
                            model = person.face?.let { mediaUrl(server, it) },
                            contentDescription = person.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(96.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                        )
                        Text(person.name, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        Text("${person.photos} photos", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CollectionsScreen(server: String, nav: NavHostController) {
    val app = LocalContext.current.applicationContext as LichtbildApp
    val albums by produceState<Result<List<AlbumRow>>?>(null, server) {
        value = runCatching { app.api()!!.albums().albums }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Collections") }) }) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(16.dp, pad.calculateTopPadding() + 8.dp, 16.dp, 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "fav") {
                Collection(
                    title = "Favourites",
                    subtitle = "",
                    cover = null,
                    icon = Icons.Filled.Favorite,
                    onClick = { nav.navigate(FavouritesRoute) },
                )
            }
            val a = albums
            when {
                a == null -> item { LoadingIndicator() }
                a.isFailure -> item { Text(explain(a.exceptionOrNull()!!)) }
                else -> items(a.getOrThrow(), key = { it.id }) { album ->
                    Collection(
                        title = album.name,
                        subtitle = buildString {
                            append("${album.items} pictures")
                            if (!album.mine) append(" · shared with you")
                            else if (album.shared) append(" · shared")
                        },
                        cover = album.cover?.let { mediaUrl(server, "thumb/$it") },
                        icon = Icons.Outlined.Collections,
                        onClick = { nav.navigate(AlbumRoute(album.id, album.name)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Collection(title: String, subtitle: String, cover: String?, icon: ImageVector, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) {
                AsyncImage(cover, title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(icon, null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp))
        if (subtitle.isNotEmpty()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
