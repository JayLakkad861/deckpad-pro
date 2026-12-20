package dev.deckpad.ui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.deckpad.data.library.Answer
import dev.deckpad.data.library.Bookmark
import dev.deckpad.data.library.Picked
import dev.deckpad.data.library.SiteInfo
import dev.deckpad.data.store.IconCache
import dev.deckpad.domain.AppSearch
import dev.deckpad.domain.Links
import dev.deckpad.ui.components.EmptyState
import dev.deckpad.ui.components.IconOrLetter
import dev.deckpad.ui.components.LetterIcon
import dev.deckpad.ui.components.PickRow
import dev.deckpad.ui.components.SearchField
import dev.deckpad.ui.components.SkeletonRows
import dev.deckpad.ui.deck.LocalIconCache
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A web address, with its name and icon found by the PC, or a bookmark from the PC's browsers. */
@Composable
fun WebsitePicker(current: String, onPick: (Picked) -> Unit, onDismiss: () -> Unit) {
    val deps = LocalPickerDeps.current
    val library = deps.library
    val focus = LocalFocusManager.current
    var url by remember { mutableStateOf(current.takeUnless { it == "https://" }.orEmpty()) }
    var site by remember { mutableStateOf<SiteInfo?>(null) }
    var looking by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var bookmarks by remember { mutableStateOf<Answer<List<Bookmark>>?>(null) }
    val link = Links.parse(url)

    LaunchedEffect(deps.connected) { if (deps.connected) bookmarks = library.bookmarks() }
    LaunchedEffect(link, deps.connected) {
        site = null
        looking = deps.connected && link != null && link.startsWith("http")
        if (!looking) return@LaunchedEffect
        delay(700)          // until the typing stops
        site = (library.site(link!!) as? Answer.Ok)?.value
        looking = false
    }

    fun use() {
        val to = link ?: return
        onPick(
            Picked(
                label = site?.label.orEmpty().ifEmpty { Links.shortName(to) },
                icon = site?.icon.orEmpty().ifEmpty { "mi:public" },
                action = buildJsonObject { put("type", "open_url"); put("url", to) },
            ),
        )
    }

    PickerFrame(
        title = "Choose a website", onBack = onDismiss, leftWidth = 320.dp,
        left = {
            val wrong = url.isNotBlank() && link == null
            OutlinedTextField(
                url, { url = it }, singleLine = true, label = { Text("Address") }, placeholder = { Text("github.com") }, isError = wrong,
                supportingText = { Text(if (wrong) "That isn't a web address yet" else "Links such as spotify: work too") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                shape = Radius.medium, modifier = Modifier.fillMaxWidth(),
            )
            if (link != null) SiteCard(link, site, looking, deps.connected)
            Button(onClick = ::use, enabled = link != null, modifier = Modifier.fillMaxWidth()) { Text("Use this website") }
        },
        right = {
            when (val b = bookmarks) {
                null -> if (deps.connected) SkeletonRows() else EmptyState(Icons.Filled.CloudOff, "Not connected to the PC",
                    "Bookmarks come from the PC's browsers. You can still type an address.")
                is Answer.Failed -> EmptyState(Icons.Filled.CloudOff, "No bookmarks", b.message)
                is Answer.Ok -> if (b.value.isEmpty()) {
                    EmptyState(Icons.Filled.Bookmarks, "No bookmarks found",
                        "The PC looks in Chrome, Edge, Brave, Vivaldi, Opera and Firefox.")
                } else {
                    val q = AppSearch.fold(query).trim()
                    val shown = remember(b, q) { search(b.value, q) }
                    SearchField(query, "Search ${b.value.size} bookmarks", Modifier.padding(Space.sm)) { query = it }
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = Space.sm)) {
                        items(shown, key = { it.url }) { m ->
                            val host = Links.shortName(m.url)
                            PickRow(
                                m.title, listOf(host, m.folder, m.browser).filter { it.isNotEmpty() }.joinToString(" · "),
                                selected = m.url == url, onClick = { url = m.url; focus.clearFocus() },
                                icon = { LetterIcon(host, 36.dp) },
                            )
                        }
                        if (shown.isEmpty()) item { Text("No bookmark matches.", Modifier.padding(Space.lg), color = Deck.colors.textMuted) }
                    }
                }
            }
        },
    )
}

private fun search(all: List<Bookmark>, q: String): List<Bookmark> =
    if (q.isEmpty()) all else all.map { it to maxOf(AppSearch.score(it.title, q), if (q in it.url.lowercase()) 50 else 0) }
        .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }

@Composable
private fun SiteCard(link: String, site: SiteInfo?, looking: Boolean, connected: Boolean) {
    val name = site?.label.orEmpty().ifEmpty { Links.shortName(link) }
    val image = site?.icon?.let(IconCache::imageName)?.let { LocalIconCache.current?.load(it) }
    Row(
        Modifier.fillMaxWidth().clip(Radius.medium).background(Deck.colors.surface2).padding(Space.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        IconOrLetter(image, name, 40.dp, looking)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            val state = when {
                looking -> "Looking for its name and icon…"
                image != null -> "Icon found"
                site?.reached == true -> "This site has no icon to use"
                site != null -> "The site didn't answer. You can still use it."
                !connected -> "PC offline, so no icon yet"
                else -> "You can use it"
            }
            Text(state, style = MaterialTheme.typography.labelMedium, color = Deck.colors.textMuted)
        }
    }
}
