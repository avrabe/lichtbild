package eu.pulseengine.lichtbild.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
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
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.Signed
import eu.pulseengine.lichtbild.data.AlbumRow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object PhotosRoute
@Serializable object MemoriesRoute
@Serializable object CollectionsRoute
@Serializable object SearchRoute
@Serializable object PeopleRoute
@Serializable object PlacesRoute
@Serializable object TripsRoute
@Serializable object EventsRoute

/** A titled grid of one list: favourites, an album, a person, days, ... */
@Serializable data class ListRoute(val title: String, val source: String, val subtitle: String = "")
@Serializable data class ViewerRoute(val source: String, val index: Int)

private data class Tab(val route: Any, val label: String, val on: ImageVector, val off: ImageVector)

private val tabs = listOf(
    Tab(PhotosRoute, "Photos", Icons.Filled.Photo, Icons.Outlined.Photo),
    Tab(MemoriesRoute, "Memories", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome),
    Tab(CollectionsRoute, "Collections", Icons.Filled.Collections, Icons.Outlined.Collections),
    Tab(SearchRoute, "Search", Icons.Filled.Search, Icons.Outlined.Search),
)

/** What every screen needs: the server, the lists, navigation. */
class Ctx(val signed: Signed, val gallery: Gallery, val nav: NavHostController) {
    val server get() = signed.server.url
    fun open(source: String, index: Int) = nav.navigate(ViewerRoute(source, index))
    fun list(title: String, source: String, subtitle: String = "") = nav.navigate(ListRoute(title, source, subtitle))
}

/** The signed-in app: a navigation bar on a phone, a rail on a tablet. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MainScreen(signed: Signed) {
    val gallery: Gallery = viewModel()
    val nav = rememberNavController()
    val app = LocalContext.current.applicationContext as LichtbildApp
    val scope = rememberCoroutineScope()
    val server = signed.server.url
    val ctx = remember(signed, nav) { Ctx(signed, gallery, nav) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(server, signed.server.user) { gallery.clear() }
    LaunchedEffect(gallery.signedOut.value) {
        if (gallery.signedOut.value) app.store.signOut(server)
    }
    val msg = gallery.message.value
    LaunchedEffect(msg) {
        val (text, undo) = msg ?: return@LaunchedEffect
        gallery.message.value = null
        val r = snackbar.showSnackbar(text, actionLabel = undo?.let { "Undo" }, duration = SnackbarDuration.Short)
        if (r == SnackbarResult.ActionPerformed) undo?.invoke()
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
    var picking by remember { mutableStateOf<Set<Long>?>(null) }

    val content: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            NavHost(nav, startDestination = PhotosRoute) {
                composable<PhotosRoute> { PhotosScreen(ctx, signOut, switchServer) }
                composable<MemoriesRoute> { MemoriesScreen(ctx) }
                composable<CollectionsRoute> { CollectionsScreen(ctx) }
                composable<SearchRoute> { SearchScreen(ctx) }
                composable<PeopleRoute> { PeopleScreen(ctx) }
                composable<PlacesRoute> { PlacesScreen(ctx) }
                composable<TripsRoute> { TripsScreen(ctx) }
                composable<EventsRoute> { EventsScreen(ctx) }
                composable<ListRoute> { e ->
                    val r = e.toRoute<ListRoute>()
                    ListScreen(ctx, r.title, r.source, r.subtitle)
                }
                composable<ViewerRoute> { e ->
                    val r = e.toRoute<ViewerRoute>()
                    ViewerScreen(ctx, r.source, r.index, onBack = { nav.popBackStack() }, addToAlbum = { picking = setOf(it) })
                }
            }
            if (!inViewer) {
                SelectionBar(ctx, modifier = Modifier.align(Alignment.BottomCenter), addToAlbum = { picking = it })
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (inViewer) 96.dp else 16.dp))
        }
    }
    picking?.let { ids ->
        AlbumPicker(gallery, onDismiss = { picking = null }) { album, name ->
            gallery.addToAlbum(album, name, ids)
            gallery.selected.value = emptySet()
            picking = null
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
                    onClick = { gallery.selected.value = emptySet(); go(t.route) },
                    icon = { Icon(if (selected) t.on else t.off, contentDescription = null) },
                    label = { Text(t.label) },
                )
            }
        },
    ) { content() }
}

/** While items are selected: a floating toolbar with what can be done with them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SelectionBar(ctx: Ctx, modifier: Modifier, addToAlbum: (Set<Long>) -> Unit) {
    val g = ctx.gallery
    val sel = g.selected.value
    if (sel.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { g.selected.value = emptySet() }
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier.navigationBarsPadding().padding(bottom = 16.dp),
        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
        leadingContent = {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                IconButton(onClick = { g.selected.value = emptySet() }) { Icon(Icons.Outlined.Close, "Stop selecting") }
                Text("${sel.size}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 8.dp))
            }
        },
    ) {
        IconButton(onClick = {
            val items = g.lists.values.flatten().distinctBy { it.id }.filter { it.id in sel }
            scope.launch { shareItems(context, ctx.server, items) }
        }) { Icon(Icons.Outlined.Share, "Share") }
        IconButton(onClick = { g.setFav(sel, true); g.selected.value = emptySet() }) {
            Icon(Icons.Outlined.FavoriteBorder, "Add to favourites")
        }
        IconButton(onClick = { addToAlbum(sel) }) { Icon(Icons.Outlined.LibraryAdd, "Add to album") }
        IconButton(onClick = { g.hide(sel); g.selected.value = emptySet() }) {
            Icon(Icons.Outlined.VisibilityOff, "Hide for me")
        }
    }
}

/** Choose one of the person's albums, or name a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumPicker(gallery: Gallery, onDismiss: () -> Unit, onPick: (AlbumRow?, String?) -> Unit) {
    LaunchedEffect(Unit) { gallery.loadAlbums() }
    var name by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text("Add to album", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(24.dp, 0.dp, 24.dp, 12.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    name, { name = it.take(80) },
                    label = { Text("New album") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { onPick(null, name.trim()) }, enabled = name.isNotBlank()) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Text("Create")
                }
            }
            val mine = gallery.albums.value.orEmpty().filter { it.mine }
            LazyColumn(Modifier.padding(top = 8.dp)) {
                items(mine, key = { it.id }) { a ->
                    ListItem(
                        headlineContent = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("${a.items} pictures") },
                        leadingContent = { Icon(Icons.Outlined.PhotoAlbum, null) },
                        modifier = Modifier.padding(horizontal = 8.dp).clickableRow { onPick(a, null) },
                    )
                }
            }
        }
    }
}

fun Modifier.clickableRow(onClick: () -> Unit): Modifier =
    this.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)

/** A back arrow for screens below a tab. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, nav: NavHostController, subtitle: String = "", actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = {
            Column {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotEmpty()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        },
        actions = { actions() },
    )
}

@Composable
fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
