package app.marginalia.ui

import app.obsi.core.ui.*
import app.obsi.core.data.PlaylistTree

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.marginalia.data.ChannelVideo

/** Ways to order a channel's or a playlist's videos. A playlist adds its own order first. */
val VIDEO_SORTS = listOf(
    SortChoice("date", "Date"),
    SortChoice("views", "Views"),
    SortChoice("length", "Length"),
    SortChoice("title", "Name", firstDown = false),
)
val PLAYLIST_SORTS = listOf(SortChoice("order", "Playlist order", firstDown = false)) + VIDEO_SORTS

/** What the filter chip can show. */
enum class WatchFilter { ALL, UNWATCHED, WATCHED, LIBRARY }

/** The videos the filter keeps, in the order the sort gives. */
fun List<ChannelVideo>.arranged(
    sorts: List<SortChoice>, sort: String, down: Boolean, filter: WatchFilter,
    watched: Set<String>, inLibrary: Set<String>,
): List<ChannelVideo> {
    val kept = when (filter) {
        WatchFilter.ALL -> this
        WatchFilter.UNWATCHED -> filterNot { it.meta.id in watched }
        WatchFilter.WATCHED -> filter { it.meta.id in watched }
        WatchFilter.LIBRARY -> filter { it.meta.id in inLibrary }
    }
    val choice = sorts.firstOrNull { it.id == sort } ?: sorts.first()
    return kept.sortedFor(choice, down) { l ->
        when (choice.id) {
            "date" -> l.sortedByDescending { it.publishedMs }
            "views" -> l.sortedByDescending { it.views }
            "length" -> l.sortedByDescending { it.meta.durationSec }
            "title" -> l.sortedBy { it.meta.title.lowercase() }
            else -> l
        }
    }
}

/**
 * The filter chip and the sort chip above a list of videos. Pick the sort in use again to turn it round.
 * The counts are for the videos loaded so far.
 */
@Composable
fun VideoTools(
    videos: List<ChannelVideo>, watched: Set<String>, inLibrary: Set<String>,
    filter: WatchFilter, onFilter: (WatchFilter) -> Unit,
    sorts: List<SortChoice>, sort: String, down: Boolean, onSort: (String, Boolean) -> Unit,
) {
    val seen = videos.count { it.meta.id in watched }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        MenuChip(
            listOf(
                MenuChoice(WatchFilter.ALL.name, "All videos", videos.size),
                MenuChoice(WatchFilter.UNWATCHED.name, "Unwatched", videos.size - seen),
                MenuChoice(WatchFilter.WATCHED.name, "Watched", seen),
                MenuChoice(WatchFilter.LIBRARY.name, "In your library", videos.count { it.meta.id in inLibrary }),
            ),
            filter.name, { onFilter(WatchFilter.valueOf(it)) },
        )
        SortChip(sorts, sort, down, onSort)
    }
}

/**
 * Saves the picked videos to one of your playlists, or to a new one. [suggested] fills in the new
 * playlist's name, like the YouTube playlist or channel they came from.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SavePickedSheet(metas: List<app.marginalia.data.VideoMeta>, suggested: String, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val all by app.playlists.all.collectAsState()
    val mine = PlaylistTree.lists(all)
    var name by remember { mutableStateOf(suggested) }
    val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun done(pid: String, title: String) {
        app.addAllToPlaylist(pid, metas)
        android.widget.Toast.makeText(ctx, "Saved ${metas.size} to $title.", android.widget.Toast.LENGTH_SHORT).show()
        onDismiss()
    }
    SmoothSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        androidx.compose.foundation.layout.Column(
            Modifier.imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SheetHeader("Save ${metas.size} to a playlist")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    name, { name = it }, Modifier.weight(1f), singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                    placeholder = { Text("New playlist name") },
                )
                androidx.compose.material3.Button(
                    onClick = { val p = app.playlists.create(name.trim()); done(p.id, p.title) },
                    enabled = name.isNotBlank(), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                ) { Text("Create") }
            }
            if (mine.isNotEmpty()) androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(mine.size, key = { mine[it].id }) { i ->
                    val p = mine[i]
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(p.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                        supportingContent = { Text(listOf(videoCount(p.videoIds.size), PlaylistTree.where(all, p.id)).filter { it.isNotEmpty() }.joinToString(" · ")) },
                        leadingContent = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.PlaylistPlay, null) },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        modifier = Modifier.clickable { done(p.id, p.title) },
                    )
                }
            }
        }
    }
}
