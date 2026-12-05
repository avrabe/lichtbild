package eu.pulseengine.lichtbild.ui

import android.app.Application
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.data.AlbumRow
import eu.pulseengine.lichtbild.data.ApiError
import eu.pulseengine.lichtbild.data.HomeFeed
import eu.pulseengine.lichtbild.data.Item
import eu.pulseengine.lichtbild.data.Next
import kotlinx.coroutines.launch

/** Which list a grid and the viewer show. */
object Source {
    const val TIMELINE = "timeline"
    const val VIDEOS = "videos"
    const val FAVOURITES = "favourites"
    const val RECENT = "recent"
    const val HIDDEN = "hidden"
    const val ON_THIS_DAY = "onthisday"
    fun album(id: Long) = "album:$id"
    fun person(id: Long) = "person:$id"
    fun search(q: String) = "search:$q"
    fun looks(q: String) = "looks:$q"
    fun days(from: String, to: String) = "days:$from:$to"
    fun birthday(id: Long) = "birthday:$id"

    /** Lists that page through the timeline. */
    fun paged(s: String) = s == TIMELINE || s == VIDEOS
}

/**
 * The lists the screens show, kept for the activity, so the viewer pages
 * through exactly the list the grid shows and every list sees a change.
 */
class Gallery(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<LichtbildApp>()

    val lists = mutableStateMapOf<String, SnapshotStateList<Item>>()
    val loading = mutableStateMapOf<String, Boolean>()
    val errors = mutableStateMapOf<String, String?>()
    private val next = mutableMapOf<String, Next?>()
    private val done = mutableMapOf<String, Boolean>()

    /** The home page: library cards, on this day, birthdays. */
    val home = mutableStateOf<HomeFeed?>(null)
    val homeError = mutableStateOf<String?>(null)

    val trips = mutableStateOf<List<eu.pulseengine.lichtbild.data.TripRow>>(emptyList())
    val events = mutableStateOf<List<eu.pulseengine.lichtbild.data.EventRow>>(emptyList())

    /** The person's albums, for the album picker and Collections. */
    val albums = mutableStateOf<List<AlbumRow>?>(null)

    /** Columns of the photo grid; pinching changes it. */
    val columns = mutableIntStateOf(4)

    /** The items selected in the grid; empty when not selecting. */
    val selected = mutableStateOf<Set<Long>>(emptySet())

    /** A short message for the snackbar, with an undo when it can be undone. */
    val message = mutableStateOf<Pair<String, (() -> Unit)?>?>(null)

    /** Set when the server ended the sign-in; the app goes back to the server list. */
    val signedOut = mutableStateOf(false)

    fun list(source: String): SnapshotStateList<Item> = lists.getOrPut(source) { mutableStateListOf() }

    private fun fail(source: String?, e: Exception) {
        if (e is ApiError.SignedOut) signedOut.value = true
        val text = explain(e)
        if (source != null) errors[source] = text else message.value = text to null
    }

    /** The first page of a paged list, or again from the top. */
    fun refresh(source: String = Source.TIMELINE) {
        next[source] = null
        done[source] = false
        list(source).clear()
        more(source)
        if (source == Source.TIMELINE) loadHome()
    }

    /** The next page of a paged list, if there is one and none is loading. */
    fun more(source: String = Source.TIMELINE) {
        if (loading[source] == true || done[source] == true) return
        val api = app.api() ?: return
        loading[source] = true
        errors[source] = null
        viewModelScope.launch {
            try {
                val page = api.timeline(next[source], if (source == Source.VIDEOS) "video" else null)
                list(source).addAll(page.items)
                next[source] = page.next
                done[source] = page.next == null
            } catch (e: Exception) {
                fail(source, e)
            } finally {
                loading[source] = false
            }
        }
    }

    fun loadHome() {
        val api = app.api() ?: return
        viewModelScope.launch {
            try {
                val h = api.home()
                home.value = h
                homeError.value = null
                list(Source.ON_THIS_DAY).apply { clear(); addAll(h.on_this_day) }
                for (b in h.birthdays) list(Source.birthday(b.id)).apply { clear(); addAll(b.items) }
                trips.value = runCatching { api.trips().trips }.getOrDefault(emptyList())
                events.value = runCatching { api.events().events }.getOrDefault(emptyList())
            } catch (e: Exception) {
                if (e is ApiError.SignedOut) signedOut.value = true
                homeError.value = explain(e)
            }
        }
    }

    fun loadAlbums() {
        val api = app.api() ?: return
        viewModelScope.launch {
            try {
                albums.value = api.albums().albums
            } catch (e: Exception) {
                fail(null, e)
            }
        }
    }

    /** Load a whole list (favourites, an album, a person, a search, days). */
    fun load(source: String) {
        if (Source.paged(source)) {
            if (list(source).isEmpty()) refresh(source)
            return
        }
        val api = app.api() ?: return
        loading[source] = true
        errors[source] = null
        viewModelScope.launch {
            try {
                val items = when {
                    source == Source.FAVOURITES -> api.favourites().items
                    source == Source.RECENT -> api.recent().groups.flatMap { it.items }
                    source == Source.HIDDEN -> api.hidden().items
                    source == Source.ON_THIS_DAY -> api.home().on_this_day
                    source.startsWith("album:") -> api.albumItems(source.substringAfter(':').toLong()).items
                    source.startsWith("person:") -> api.personItems(source.substringAfter(':').toLong()).items
                    source.startsWith("days:") -> {
                        val (from, to) = source.removePrefix("days:").split(':', limit = 2)
                        api.days(from = from, to = to).items
                    }
                    source.startsWith("search:") -> {
                        val q = source.substringAfter(':')
                        val found = api.search(q)
                        list(Source.looks(q)).apply { clear(); addAll(found.looks) }
                        found.items
                    }
                    else -> return@launch
                }
                list(source).apply { clear(); addAll(items) }
            } catch (e: Exception) {
                fail(source, e)
            } finally {
                loading[source] = false
            }
        }
    }

    private fun update(ids: Set<Long>, change: (Item) -> Item) {
        for (l in lists.values) {
            for (i in l.indices) if (l[i].id in ids) l[i] = change(l[i])
        }
    }

    /** Mark or unmark a favourite, everywhere the item is listed. */
    fun setFav(item: Item, fav: Boolean) = setFav(setOf(item.id), fav)

    fun setFav(ids: Set<Long>, fav: Boolean) {
        val api = app.api() ?: return
        val before = lists.values.flatten().filter { it.id in ids }.associate { it.id to it.fav }
        update(ids) { it.copy(fav = fav) }
        viewModelScope.launch {
            try {
                if (ids.size == 1) api.setFav(ids.first(), fav) else api.setFavMany(ids.toList(), fav)
                if (lists.containsKey(Source.FAVOURITES)) load(Source.FAVOURITES)
            } catch (e: Exception) {
                update(ids) { it.copy(fav = before[it.id] ?: it.fav) }
                fail(null, e)
            }
        }
    }

    /** Hide for this person: out of every list, with an undo. */
    fun hide(ids: Set<Long>) {
        val api = app.api() ?: return
        val removed = lists.mapValues { (_, l) -> l.withIndex().filter { it.value.id in ids } }
        for (l in lists.values) l.removeAll { it.id in ids }
        viewModelScope.launch {
            try {
                if (ids.size == 1) api.setHidden(ids.first(), true) else api.setHiddenMany(ids.toList(), true)
                val n = ids.size
                message.value = (if (n == 1) "Hidden for you" else "$n hidden for you") to { unhide(ids, removed) }
            } catch (e: Exception) {
                restore(removed)
                fail(null, e)
            }
        }
    }

    private fun restore(removed: Map<String, List<IndexedValue<Item>>>) {
        for ((src, items) in removed) {
            val l = list(src)
            for (iv in items) l.add(iv.index.coerceAtMost(l.size), iv.value)
        }
    }

    private fun unhide(ids: Set<Long>, removed: Map<String, List<IndexedValue<Item>>>) {
        val api = app.api() ?: return
        restore(removed)
        list(Source.HIDDEN).removeAll { it.id in ids }
        viewModelScope.launch {
            try {
                if (ids.size == 1) api.setHidden(ids.first(), false) else api.setHiddenMany(ids.toList(), false)
            } catch (e: Exception) {
                fail(null, e)
            }
        }
    }

    /** Show hidden items again (from the Hidden list). */
    fun unhide(ids: Set<Long>) {
        val api = app.api() ?: return
        list(Source.HIDDEN).removeAll { it.id in ids }
        viewModelScope.launch {
            try {
                if (ids.size == 1) api.setHidden(ids.first(), false) else api.setHiddenMany(ids.toList(), false)
                message.value = (if (ids.size == 1) "Shown again" else "${ids.size} shown again") to null
                refresh(Source.TIMELINE)
            } catch (e: Exception) {
                fail(null, e)
            }
        }
    }

    /** Put items into an album, or into a new one when `album` is null. */
    fun addToAlbum(album: AlbumRow?, newName: String?, ids: Set<Long>) {
        val api = app.api() ?: return
        viewModelScope.launch {
            try {
                val name = if (album != null) {
                    api.addToAlbum(album.id, ids.toList())
                    album.name
                } else {
                    api.newAlbum(newName!!, ids.toList())
                    newName
                }
                message.value = "Added to $name" to null
                loadAlbums()
                album?.let { lists.remove(Source.album(it.id)) }
            } catch (e: Exception) {
                fail(null, e)
            }
        }
    }

    fun removeFromAlbum(album: Long, ids: Set<Long>) {
        val api = app.api() ?: return
        list(Source.album(album)).removeAll { it.id in ids }
        viewModelScope.launch {
            try {
                api.removeFromAlbum(album, ids.toList())
                loadAlbums()
            } catch (e: Exception) {
                load(Source.album(album))
                fail(null, e)
            }
        }
    }

    fun renameAlbum(album: Long, name: String) = albumChange { it.changeAlbum(album, name = name) }

    fun shareAlbum(album: Long, shared: Boolean) = albumChange { it.changeAlbum(album, shared = shared) }

    fun deleteAlbum(album: Long) = albumChange { it.deleteAlbum(album) }

    private fun albumChange(f: suspend (eu.pulseengine.lichtbild.data.Api) -> Unit) {
        val api = app.api() ?: return
        viewModelScope.launch {
            try {
                f(api)
                loadAlbums()
            } catch (e: Exception) {
                fail(null, e)
            }
        }
    }

    fun toggle(item: Item) {
        val s = selected.value
        selected.value = if (item.id in s) s - item.id else s + item.id
    }

    /** Forget everything (another server or person). */
    fun clear() {
        lists.clear()
        loading.clear()
        errors.clear()
        next.clear()
        done.clear()
        home.value = null
        albums.value = null
        selected.value = emptySet()
        signedOut.value = false
    }
}
