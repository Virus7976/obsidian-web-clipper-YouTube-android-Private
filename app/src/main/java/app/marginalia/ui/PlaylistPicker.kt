package app.marginalia.ui

import app.obsi.core.ui.notPrivatePlaylists
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.obsi.core.data.Omni
import app.obsi.core.data.Playlist
import app.obsi.core.data.PlaylistTree
import app.obsi.core.data.Usual
import app.obsi.core.ui.ListRow
import app.obsi.core.ui.SearchField
import app.obsi.core.ui.SheetHeader
import app.obsi.core.ui.Space
import app.obsi.core.ui.videoCount

/** Your playlists that match [query], best first: skipped letters are forgiven, every word must match. */
internal fun matchPlaylists(lists: List<Playlist>, query: String): List<Playlist> {
    val tokens = query.trim().split(' ').filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return lists
    return lists.mapNotNull { p ->
        var score = 0.0
        for (t in tokens) score += (Omni.fuzzy(p.title, t) ?: return@mapNotNull null).score
        p to score
    }.sortedByDescending { it.second }.map { it.first }
}

/**
 * Pick one of your playlists, Obsidian-style: type a few letters to find it. "New playlist" is always
 * first. With a name typed that no playlist has, it makes that one at once; with nothing typed it uses
 * [newName] when there is one, or calls [onNew] to ask for a name.
 * [picked] marks the playlists the thing is in already (a check at the end).
 */
@Composable
fun PlaylistPickPanel(
    title: String,
    onPick: (Playlist) -> Unit,
    onCreate: (String) -> Unit,
    onNew: () -> Unit,
    onBack: (() -> Unit)? = null,
    picked: (Playlist) -> Boolean = { false },
    newName: String = "",
) {
    val app = LocalApp.current
    // A private playlist is not offered: its name would show.
    val all = app.playlists.all.collectAsState().value.notPrivatePlaylists()
    var query by remember { mutableStateOf("") }
    // The playlist you add to most comes first, so the usual pick is the first row.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lists = remember(all) {
        val l = PlaylistTree.lists(all)
        val usual = Usual.guess(ctx, Usual.LIST, l.map { it.id })
        if (usual == null) l else l.sortedByDescending { it.id == usual }
    }
    val shown = remember(lists, query) { matchPlaylists(lists, query) }
    val typed = query.trim()
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding().navigationBarsPadding()) {
        SheetHeader(title, onBack = onBack)
        if (lists.size > 4 || typed.isNotEmpty()) SearchField(query, { query = it }, "Find a playlist")
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = Space.s, end = Space.s, bottom = Space.xl)) {
            item("new") {
                val name = typed.ifEmpty { newName.trim() }
                val exists = name.isNotEmpty() && lists.any { it.title.equals(name, true) }
                ListRow(
                    "New playlist",
                    subtitle = name.takeIf { it.isNotEmpty() && !exists },
                    icon = Icons.Rounded.Add,
                    titleColor = MaterialTheme.colorScheme.primary,
                    onClick = { if (name.isNotEmpty() && !exists) onCreate(name) else onNew() },
                )
            }
            if (shown.isEmpty() && typed.isNotEmpty()) item("none") {
                Text("No playlist is called that.", Modifier.padding(Space.l), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(shown, key = { "p" + it.id }) { p ->
                val inIt = picked(p)
                ListRow(
                    p.title,
                    subtitle = listOf(if (p.videoIds.isEmpty()) "Empty" else videoCount(p.videoIds.size), PlaylistTree.where(all, p.id))
                        .filter { it.isNotEmpty() }.joinToString(" · "),
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    onClick = { if (!picked(p)) Usual.used(ctx, Usual.LIST, p.id); onPick(p) },
                    trailing = if (inIt) ({ Icon(Icons.Rounded.Check, "In this playlist", Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.primary) }) else null,
                )
            }
        }
    }
}
