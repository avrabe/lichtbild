package eu.pulseengine.lichtbild.ui

import android.app.Application
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.data.ApiError
import eu.pulseengine.lichtbild.data.Item
import eu.pulseengine.lichtbild.data.Next
import kotlinx.coroutines.launch

/** Which list a grid and the viewer show. */
object Source {
    const val TIMELINE = "timeline"
    const val FAVOURITES = "favourites"
    fun album(id: Long) = "album:$id"
    fun person(id: Long) = "person:$id"
    fun search(q: String) = "search:$q"
    fun looks(q: String) = "looks:$q"
}

/**
 * The lists the screens show, kept for the activity, so the viewer pages
 * through exactly the list the grid shows and both see a favourite change.
 */
class Gallery(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<LichtbildApp>()

    val lists = mutableStateMapOf<String, SnapshotStateList<Item>>()
    val loading = mutableStateMapOf<String, Boolean>()
    val errors = mutableStateMapOf<String, String?>()
    private var next: Next? = null
    private var timelineDone = false

    /** Set when the server ended the sign-in; the app goes back to the server list. */
    val signedOut = mutableStateOf(false)

    fun list(source: String): SnapshotStateList<Item> = lists.getOrPut(source) { mutableStateListOf() }

    private fun fail(source: String, e: Exception) {
        if (e is ApiError.SignedOut) signedOut.value = true
        errors[source] = explain(e)
    }

    /** The first page of the timeline, or again from the top. */
    fun refreshTimeline() {
        next = null
        timelineDone = false
        list(Source.TIMELINE).clear()
        moreTimeline()
    }

    /** The next page of the timeline, if there is one and none is loading. */
    fun moreTimeline() {
        val src = Source.TIMELINE
        if (loading[src] == true || timelineDone) return
        val api = app.api() ?: return
        loading[src] = true
        errors[src] = null
        viewModelScope.launch {
            try {
                val page = api.timeline(next)
                list(src).addAll(page.items)
                next = page.next
                timelineDone = page.next == null
            } catch (e: Exception) {
                fail(src, e)
            } finally {
                loading[src] = false
            }
        }
    }

    /** Load a whole list (favourites, an album, a person, a search). */
    fun load(source: String) {
        val api = app.api() ?: return
        loading[source] = true
        errors[source] = null
        viewModelScope.launch {
            try {
                val items = when {
                    source == Source.FAVOURITES -> api.favourites().items
                    source.startsWith("album:") -> api.albumItems(source.substringAfter(':').toLong()).items
                    source.startsWith("person:") -> api.personItems(source.substringAfter(':').toLong()).items
                    source.startsWith("search:") -> {
                        val q = source.substringAfter(':')
                        val found = api.search(q)
                        list(Source.looks(q)).apply { clear(); addAll(found.looks) }
                        found.items
                    }
                    else -> emptyList()
                }
                list(source).apply { clear(); addAll(items) }
            } catch (e: Exception) {
                fail(source, e)
            } finally {
                loading[source] = false
            }
        }
    }

    /** Mark or unmark a favourite, everywhere the item is listed. */
    fun setFav(item: Item, fav: Boolean) {
        val api = app.api() ?: return
        fun apply(f: Boolean) {
            for (l in lists.values) {
                val i = l.indexOfFirst { it.id == item.id }
                if (i >= 0) l[i] = l[i].copy(fav = f)
            }
        }
        apply(fav)
        viewModelScope.launch {
            try {
                api.setFav(item.id, fav)
                if (lists.containsKey(Source.FAVOURITES)) load(Source.FAVOURITES)
            } catch (e: Exception) {
                apply(!fav)
                fail(Source.TIMELINE, e)
            }
        }
    }

    /** Forget everything (another server or person). */
    fun clear() {
        lists.clear()
        loading.clear()
        errors.clear()
        next = null
        timelineDone = false
        signedOut.value = false
    }
}
