package eu.pulseengine.lichtbild.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.data.PersonRow
import eu.pulseengine.lichtbild.data.mediaUrl

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(ctx: Ctx) {
    val g = ctx.gallery
    val app = LocalContext.current.applicationContext as LichtbildApp
    var query by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    val recent = rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver(
        save = { it.toList() }, restore = { it.toMutableStateList() },
    )) { mutableStateListOf<String>() }
    val people by produceState<List<PersonRow>>(emptyList(), ctx.server) {
        value = runCatching { app.api()!!.people().people }.getOrDefault(emptyList())
    }
    val bar = rememberSearchBarState()
    fun search(q: String) {
        val t = q.trim()
        if (t.isEmpty()) return
        query = t
        asked = t
        recent.remove(t)
        recent.add(0, t)
        while (recent.size > 8) recent.removeAt(recent.lastIndex)
        g.load(Source.search(t))
    }
    Scaffold(
        topBar = {
            SearchBar(
                state = bar,
                inputField = {
                    SearchBarDefaults.InputField(
                        query = query,
                        onQueryChange = { query = it },
                        onSearch = { search(it) },
                        expanded = false,
                        onExpandedChange = {},
                        placeholder = { Text("Search your photos") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = ""; asked = "" }) { Icon(Icons.Outlined.Close, "Clear") }
                            }
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        },
    ) { pad ->
        if (asked.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).verticalScroll(rememberScrollState())) {
                if (people.isNotEmpty()) {
                    Section("People")
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (p in people.take(16)) {
                            AssistChip(
                                onClick = { ctx.list(p.name, Source.person(p.id), "${p.photos} photos") },
                                label = { Text(p.name) },
                                leadingIcon = {
                                    AsyncImage(p.face?.let { mediaUrl(ctx.server, it) }, null, contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(24.dp).clip(MaterialShapes.Circle.toShape()))
                                },
                            )
                        }
                    }
                }
                if (recent.isNotEmpty()) {
                    Section("Recent searches")
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (r in recent) {
                            SuggestionChip(onClick = { search(r) }, label = { Text(r) }, icon = { Icon(Icons.Outlined.History, null, Modifier.size(18.dp)) })
                        }
                    }
                }
                Section("Try")
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in listOf("Favourites", "beach", "snow", "dog", "birthday cake", "2024", "July")) {
                        SuggestionChip(onClick = { search(s) }, label = { Text(s) })
                    }
                }
                Text(
                    "Search finds words said in videos, text in pictures, places, dates and names, and pictures that look like what you describe.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp, 24.dp),
                )
            }
            return@Scaffold
        }
        val src = Source.search(asked)
        val hits = g.list(src)
        val looksSrc = Source.looks(asked)
        val looks = g.list(looksSrc)
        val loading = g.loading[src] == true
        if (hits.isEmpty() && looks.isEmpty() && !loading) {
            Box(Modifier.padding(pad)) { Empty(g.errors[src] ?: "Nothing found for “$asked”.") }
            return@Scaffold
        }
        PhotoGrid(
            server = ctx.server,
            items = hits,
            loading = loading,
            onOpen = { ctx.open(src, it) },
            columns = g.columns.intValue.coerceAtMost(6),
            onColumns = { g.columns.intValue = it },
            grouping = Grouping.None,
            selected = g.selected.value,
            onSelect = { g.toggle(it) },
            contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 112.dp),
            header = {
                Column {
                    if (looks.isNotEmpty()) {
                        Section("Looks like “$asked”")
                        ThumbStrip(ctx.server, looks, height = 140) { ctx.open(looksSrc, it) }
                    }
                    if (hits.isNotEmpty()) {
                        Section(if (hits.size == 1) "1 match" else "${hits.size} matches")
                    }
                }
            },
        )
    }
}
