package app.marginalia.ui

import app.obsi.core.ui.PrivateListRow
import app.obsi.core.ui.notPrivatePlaylists
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marginalia.MarginaliaApp
import app.marginalia.data.SavedVideo
import app.obsi.core.ai.Ai
import app.obsi.core.ai.PlaylistSort
import app.obsi.core.data.Playlist
import app.obsi.core.data.PlaylistTree
import app.obsi.core.data.WATCH_LATER
import app.obsi.core.ui.ConfirmStep
import app.obsi.core.ui.DrawerMenu
import app.obsi.core.ui.GroupCard
import app.obsi.core.ui.ListRow
import app.obsi.core.ui.MenuDivider
import app.obsi.core.ui.MenuItem
import app.obsi.core.ui.PickItem
import app.obsi.core.ui.QuickPickPanel
import app.obsi.core.ui.SheetHeader
import app.obsi.core.ui.SheetPages
import app.obsi.core.ui.SmoothSheet
import app.obsi.core.ui.TextStep
import app.obsi.core.ui.videoCount
import app.obsi.core.ui.EmptyState

/**
 * Where you are among your playlists and what is open over them. Folders nest like folders on a computer;
 * the rules are in [PlaylistTree], so this only keeps what the screen shows.
 */
class PlaylistsUi(folderState: MutableState<String>) {
    /** The folder you are in. Empty: the top. */
    var folder by folderState
    /** The playlist or folder whose options sheet is open. */
    var optionsFor by mutableStateOf<String?>(null)
    var newFolder by mutableStateOf(false)
    var newPlaylist by mutableStateOf(false)
    var sorting by mutableStateOf(false)
    /** Null when not picking. Otherwise the playlists and folders picked, in the order picked. */
    var picked by mutableStateOf<List<String>?>(null)
    /** What the "Move to" picker is moving, when it is open on its own. */
    var moving by mutableStateOf<List<String>?>(null)

    fun pick(id: String) { picked = picked?.let { if (id in it) it - id else it + id } }

    /** Up one folder. False when already at the top. */
    fun up(all: List<Playlist>): Boolean {
        if (folder.isEmpty()) return false
        folder = all.firstOrNull { it.id == folder }?.let { PlaylistTree.parentOf(all, it) }.orEmpty()
        return true
    }
}

@Composable
fun rememberPlaylistsUi(): PlaylistsUi {
    val folder = rememberSaveable { mutableStateOf("") }
    return remember { PlaylistsUi(folder) }
}

/** Plays [ids] in order, or shuffled, not-watched ones first, and opens the first. */
fun playIds(app: MarginaliaApp, ids: List<String>, shuffle: Boolean = false): String? {
    val all = ids.mapNotNull { app.library.get(it)?.meta }
    val list = app.unwatched(all).ifEmpty { all }
    return app.playAll(if (shuffle) list.shuffled() else list)
}

/** The videos of [p] as they are shown: in its own order, or sorted the way it was set to. */
fun playlistVideos(p: Playlist, videos: List<SavedVideo>): List<SavedVideo> {
    val byId = videos.associateBy { it.meta.id }
    val inList = p.videoIds.mapNotNull { byId[it] }
    return when (p.sort) {
        "title" -> inList.sortedBy { it.meta.title.lowercase() }
        "channel" -> inList.sortedBy { it.meta.author.lowercase() }
        "length" -> inList.sortedBy { it.meta.durationSec }
        "unwatched" -> inList.sortedBy { it.done }
        else -> inList
    }
}

/**
 * Deletes a playlist. Videos you used or keep in another playlist move to the library, one still queued
 * stays for the queue, and the rest go.
 */
fun deletePlaylist(app: MarginaliaApp, p: Playlist) {
    if (p.folder) { app.playlists.deleteFolder(p.id); return }
    val others = app.playlists.all.value.filter { it.id != p.id }.flatMapTo(HashSet()) { it.videoIds }
    val queued = app.queue.ids.value.toSet()
    p.videoIds.forEach { id ->
        val v = app.library.get(id) ?: return@forEach
        when (whenPlaylistGoes(v, p.id, id in others, id in queued)) {
            PlaylistGone.Keep -> Unit
            PlaylistGone.ToLibrary -> app.library.edit(id) { it.copy(playlistId = "") }
            PlaylistGone.ToQueue -> app.library.edit(id) { it.copy(playlistId = SavedVideo.QUEUE_ONLY) }
            PlaylistGone.Remove -> app.removeVideo(id)
        }
    }
    app.playlists.remove(p.id)
}

/**
 * After videos were taken out of a playlist and Undo was not tapped: one that lived only in that playlist
 * goes the way it would if the playlist were deleted, so it does not linger unseen.
 */
fun tidyRemoved(app: MarginaliaApp, playlistId: String, ids: List<String>) {
    val lists = app.playlists.all.value
    val queued = app.queue.ids.value.toSet()
    ids.forEach { id ->
        val v = app.library.get(id) ?: return@forEach
        if (lists.any { it.id == playlistId && id in it.videoIds }) return@forEach
        val elsewhere = lists.any { it.id != playlistId && id in it.videoIds }
        when (whenPlaylistGoes(v, playlistId, elsewhere, id in queued)) {
            PlaylistGone.Keep -> Unit
            PlaylistGone.ToLibrary -> app.library.edit(id) { it.copy(playlistId = "") }
            PlaylistGone.ToQueue -> app.library.edit(id) { it.copy(playlistId = SavedVideo.QUEUE_ONLY) }
            PlaylistGone.Remove -> app.removeVideo(id)
        }
    }
}

/** The playlist's videos as plain lines, to share. */
private fun shareList(ctx: android.content.Context, app: MarginaliaApp, p: Playlist) {
    val all = app.playlists.all.value
    val lines = PlaylistTree.videoIds(all, p.id).mapNotNull { app.library.get(it) }
        .joinToString("\n") { "• ${it.meta.title} https://youtu.be/${it.meta.id}" }
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_SUBJECT, p.title)
        .putExtra(android.content.Intent.EXTRA_TEXT, p.title + "\n\n" + lines)
    ctx.startActivity(android.content.Intent.createChooser(send, null))
}

/**
 * The Playlists page: where you are, then the folders and playlists in it. Searching looks through every
 * folder. Tap a folder to go in, hold anything for its options.
 */
fun LazyListScope.playlistsPage(
    ui: PlaylistsUi,
    all: List<Playlist>,
    videos: List<SavedVideo>,
    query: String,
    sort: String,
    onSort: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onBack: () -> Unit,
) {
    val here = all.firstOrNull { it.id == ui.folder && it.folder }
    if (ui.folder.isNotEmpty() && here == null) ui.folder = ""
    val searching = query.isNotBlank()
    val nodes = if (searching) all.filter { matchesQuery(query, it.title) }
        else PlaylistTree.sorted(all, PlaylistTree.children(all, ui.folder), sort) { id -> videos.firstOrNull { it.meta.id == id }?.playedAt ?: 0L }
    item("plp-head") {
        PlaylistsHeader(ui, all, here, sort, onSort, onBack = { if (!ui.up(all)) onBack() })
    }
    if (nodes.isEmpty()) item("plp-empty") {
        when {
            searching -> Text("Nothing matches \"$query\".", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            here != null -> EmptyState(androidx.compose.material.icons.Icons.Rounded.Folder, "This folder is empty", "Hold a playlist and tap Move to put it here.")
            else -> EmptyState(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.PlaylistPlay, "No playlists yet", "Hold a video and tap Add to a playlist. Or paste a YouTube playlist link in Add.")
        }
    }
    items(nodes, key = { "plp" + it.id }) { p ->
        val picked = ui.picked
        NodeRow(
            p, all, videos,
            subtitle = if (searching) PlaylistTree.where(all, p.id).ifEmpty { null } else null,
            picked = picked?.let { p.id in it },
            onClick = {
                when {
                    picked != null -> ui.pick(p.id)
                    p.folder -> ui.folder = p.id
                    else -> onOpenPlaylist(p.id)
                }
            },
            onLongClick = { if (picked != null) ui.pick(p.id) else ui.optionsFor = p.id },
        )
    }
}

@Composable
private fun PlaylistsHeader(ui: PlaylistsUi, all: List<Playlist>, here: Playlist?, sort: String, onSort: (String) -> Unit, onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val aiReady by Ai.usable.collectAsState()
    var menu by remember { mutableStateOf(false) }
    val kids = PlaylistTree.children(all, ui.folder)
    val title = here?.title ?: "Playlists"
    val n = PlaylistTree.lists(all).size
    val subtitle = if (here == null) (if (n == 1) "1 playlist" else "$n playlists")
        else (listOf("Playlists") + PlaylistTree.path(all, here.id).map { it.title }).joinToString(" › ")
    var adding by remember { mutableStateOf(false) }
    SheetHeader(title, subtitle, onBack = onBack, modifier = Modifier.padding(end = 4.dp), trailing = {
        // New playlist and New folder live behind one +, so the page starts with your playlists, not buttons.
        Box {
            IconButton(onClick = { adding = true }) { Icon(Icons.Rounded.Add, "New playlist or folder") }
            DrawerMenu(expanded = adding, onDismissRequest = { adding = false }) {
                MenuItem(text = { Text("New playlist") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) }, onClick = { adding = false; ui.newPlaylist = true })
                MenuItem(text = { Text("New folder") }, leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) }, onClick = { adding = false; ui.newFolder = true })
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
            DrawerMenu(expanded = menu, onDismissRequest = { menu = false }) {
                fun go(block: () -> Unit) { menu = false; block() }
                if (kids.isNotEmpty()) MenuItem(text = { Text("Select") }, leadingIcon = { Icon(Icons.Rounded.Checklist, null) }, onClick = { go { ui.picked = emptyList() } })
                if (aiReady && kids.count { !it.folder && it.id != WATCH_LATER } >= 2) {
                    MenuItem(text = { Text("Sort with AI") }, leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) }, onClick = { go { ui.sorting = true } })
                }
                MenuDivider()
                PlaylistTree.ListSorts.forEach { (id, label) ->
                    MenuItem(
                        text = { Text(label) },
                        leadingIcon = { if (id == PlaylistTree.ListSorts.first().first) Icon(Icons.AutoMirrored.Rounded.Sort, null) else Spacer(Modifier.size(20.dp)) },
                        selected = sort == id,
                        onClick = { go { onSort(id) } },
                    )
                }
                if (here != null) {
                    MenuDivider()
                    val ids = PlaylistTree.videoIds(all, here.id)
                    if (ids.isNotEmpty()) {
                        MenuItem(text = { Text("Play all") }, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) }, onClick = { go { playIds(app, ids)?.let(nav.openVideo) } })
                        MenuItem(text = { Text("Shuffle") }, leadingIcon = { Icon(Icons.Rounded.Shuffle, null) }, onClick = { go { playIds(app, ids, shuffle = true)?.let(nav.openVideo) } })
                        MenuItem(text = { Text("Play all next") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null) }, onClick = {
                            go { app.queue.playNext(ids.filter { app.library.get(it) != null }) }
                        })
                        MenuItem(text = { Text("Add all to queue") }, leadingIcon = { Icon(Icons.Rounded.QueueMusic, null) }, onClick = {
                            go { app.queue.addToEnd(ids.filter { app.library.get(it) != null }) }
                        })
                    }
                    MenuItem(text = { Text("Folder options") }, leadingIcon = { Icon(Icons.Rounded.Tune, null) }, onClick = { go { ui.optionsFor = here.id } })
                }
            }
        }
    })
}

/** One playlist or folder in the list. A folder shows a folder tile and what is in it. */
@Composable
private fun NodeRow(p: Playlist, all: List<Playlist>, videos: List<SavedVideo>, subtitle: String?, picked: Boolean?, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistThumb(p, videos, Modifier.width(116.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(
                listOfNotNull(if (p.folder) PlaylistTree.countLabel(all, p.id) else videoCount(p.videoIds.size), subtitle).joinToString(" · "),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            picked == true -> Icon(Icons.Rounded.CheckCircle, "Picked", tint = MaterialTheme.colorScheme.primary)
            picked == false -> Icon(Icons.Rounded.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
            p.folder -> Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A name for a new playlist or folder: a small sheet with one line to type in. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NameDialog(title: String, placeholder: String, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    SmoothSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        TextStep(title, placeholder = placeholder, saveLabel = "Create", onBack = onDismiss, onSave = { onCreate(it) })
    }
}

/** Picks a folder to move [ids] into. Typing a name that is not there makes a new folder by that name. */
@Composable
fun MoveToFolderPanel(ids: List<String>, onBack: (() -> Unit)?, onDone: (String) -> Unit) {
    val app = LocalApp.current
    val all by app.playlists.all.collectAsState()
    val from = ids.mapNotNull { id -> all.firstOrNull { it.id == id } }
    val now = from.map { PlaylistTree.parentOf(all, it) }.distinct()
    // A private folder is not offered: its name would show.
    val targets = PlaylistTree.targets(all, ids).notPrivatePlaylists()
    val items = (if (now != listOf("")) listOf(PickItem("", "Top", "Not in a folder")) else emptyList()) +
        targets.filter { listOf(it.id) != now }.map { PickItem(it.id, it.title, PlaylistTree.where(all, it.id).ifEmpty { "At the top" }) }
    QuickPickPanel(
        title = if (from.size == 1) "Move ${from.first().title}" else "Move ${from.size}",
        items = items,
        selected = now.singleOrNull(),
        onPick = { pick ->
            val to = if (pick.id.isEmpty() || all.any { it.id == pick.id && it.folder }) pick.id
                else app.playlists.createFolder(pick.title, now.firstOrNull().orEmpty()).id
            app.playlists.move(ids, to)
            val name = all.firstOrNull { it.id == to }?.title ?: if (to.isEmpty()) "the top" else pick.title
            onDone(name)
        },
        placeholder = "Find a folder, or type a new one",
        empty = "No folders yet. Type a name to make one.",
        allowTyped = true,
        onBack = onBack,
    )
}

/** The Move picker on its own, for several picked playlists. */
@Composable
fun MoveToFolderSheet(ids: List<String>, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    SmoothSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)) {
        MoveToFolderPanel(ids, onBack = null) { name ->
            android.widget.Toast.makeText(ctx, "Moved to $name.", android.widget.Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }
}

/**
 * What you can do with one playlist or folder. [inside] is true when it was opened from inside the
 * playlist, where Open is not needed and picking videos is. [notice] shows a line with Undo on the screen
 * below; with it, Delete folder goes at once (nothing in it is deleted, so Undo puts it all back) instead of asking.
 */
@Composable
fun PlaylistOptionsSheet(
    id: String, ui: PlaylistsUi, inside: Boolean, onOpen: (String) -> Unit, onPickVideos: () -> Unit, onDismiss: () -> Unit,
    notice: ((String, () -> Unit) -> Unit)? = null,
) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val all by app.playlists.all.collectAsState()
    val videos by app.library.videos.collectAsState()
    val p = all.firstOrNull { it.id == id }
    if (p == null) { LaunchedEffect(Unit) { onDismiss() }; return }
    var step by remember { mutableStateOf<String?>(null) }
    // A step opened from More goes back to More.
    var parent by remember { mutableStateOf<String?>(null) }
    fun go(to: String) { parent = step; step = to }
    val back = { step = if (step == "more") null else parent.takeIf { it != step } }
    val scheme = MaterialTheme.colorScheme
    val ids = PlaylistTree.videoIds(all, p.id)
    val where = PlaylistTree.where(all, p.id)
    val settings by app.settings.state.collectAsState()
    // What sits beside it of its kind, for Move up and Move down. Only in your own order: a sort would undo it.
    val row = PlaylistTree.children(all, PlaylistTree.parentOf(all, p)).filter { it.folder == p.folder }
    val at = row.indexOfFirst { it.id == p.id }
    SmoothSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)) {
        SheetPages(step, onBack = back, depth = { when (it) { null -> 0; "more" -> 1; else -> 2 } }) { page ->
            when (page) {
                null -> Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SheetHeader(p.title, listOf(if (p.folder) PlaylistTree.countLabel(all, p.id) else videoCount(p.videoIds.size), where).filter { it.isNotEmpty() }.joinToString(" · "))
                    // The few things done most; everything else is under More, so this page reads at a glance.
                    GroupCard {
                        if (ids.isNotEmpty()) {
                            ListRow(Icons.Rounded.PlayArrow, "Play all") { playIds(app, ids)?.let(nav.openVideo); onDismiss() }
                            ListRow(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play all next") {
                                app.queue.playNext(ids.filter { app.library.get(it) != null })
                                onDismiss()
                            }
                            ListRow(Icons.Rounded.QueueMusic, "Add all to queue") {
                                app.queue.addToEnd(ids.filter { app.library.get(it) != null })
                                onDismiss()
                            }
                        }
                        ListRow(Icons.Rounded.MoreHoriz, "More") { go("more") }
                    }
                    if (p.id != WATCH_LATER) GroupCard {
                        ListRow(Icons.Rounded.Delete, if (p.folder) "Delete folder" else "Delete playlist", scheme.error) {
                            if (p.folder && notice != null) {
                                // Only the folder goes; what was in it moves up a level. Undo puts the folder back where it was, with the same things in it.
                                val before = all
                                val at = before.indexOfFirst { it.id == p.id }
                                val kids = before.filter { it.parent == p.id }.map { it.id }.toSet()
                                if (ui.folder == p.id) ui.folder = PlaylistTree.parentOf(all, p)
                                app.playlists.deleteFolder(p.id)
                                onDismiss()
                                notice("Deleted ${p.title}") {
                                    app.playlists.editAll { now ->
                                        val back = now.filter { it.id != p.id }.map { if (it.id in kids) it.copy(parent = p.id) else it }.toMutableList()
                                        back.add(at.coerceIn(0, back.size), p)
                                        back
                                    }
                                }
                            } else go("delete")
                        }
                    }
                }
                "more" -> Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 8.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SheetHeader("More", onBack = { step = null })
                    GroupCard(Modifier.padding(start = 12.dp)) {
                        if (!inside) ListRow(if (p.folder) Icons.Rounded.FolderOpen else Icons.Rounded.QueueMusic, "Open") {
                            if (p.folder) ui.folder = p.id else onOpen(p.id); onDismiss()
                        }
                        if (ids.isNotEmpty()) ListRow(Icons.Rounded.Shuffle, "Shuffle") { playIds(app, ids, shuffle = true)?.let(nav.openVideo); onDismiss() }
                        if (!p.folder && p.videoIds.isNotEmpty()) {
                            ListRow(Icons.AutoMirrored.Rounded.Sort, "Sort videos", subtitle = PlaylistTree.VideoSorts.firstOrNull { it.first == p.sort }?.second ?: "Your order") { go("sort") }
                            if (inside) ListRow(Icons.Rounded.Checklist, "Select videos") { onPickVideos(); onDismiss() }
                            ListRow(Icons.Rounded.Image, "Change cover", subtitle = if (p.cover.isEmpty()) "Now the first video" else "Now a video you picked") { go("cover") }
                        }
                        ListRow(Icons.Rounded.Edit, "Rename") { go("rename") }
                        ListRow(Icons.AutoMirrored.Rounded.DriveFileMove, "Move to a folder", subtitle = where.ifEmpty { "Now at the top" }) { go("move") }
                        // One thumb, no dragging: each tap moves it one place, and the sheet stays open for the next.
                        if (settings.playlistSort.isEmpty() && row.size > 1) {
                            if (at > 0) ListRow(Icons.Rounded.ArrowUpward, "Move up", subtitle = "${at + 1} of ${row.size}") { app.playlists.editAll { PlaylistTree.moveBy(it, p.id, -1) } }
                            if (at in 0 until row.size - 1) ListRow(Icons.Rounded.ArrowDownward, "Move down", subtitle = if (at > 0) null else "${at + 1} of ${row.size}") { app.playlists.editAll { PlaylistTree.moveBy(it, p.id, 1) } }
                        }
                        if (p.folder) ListRow(Icons.Rounded.CreateNewFolder, "New folder inside") {
                            ui.folder = p.id; ui.newFolder = true; onDismiss()
                        }
                        if (!p.folder) ListRow(Icons.Rounded.ContentCopy, "Duplicate") {
                            app.playlists.duplicate(p.id)
                            android.widget.Toast.makeText(ctx, "Made a copy.", android.widget.Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                        if (ids.isNotEmpty()) ListRow(Icons.Rounded.Share, "Share as a list") { shareList(ctx, app, p); onDismiss() }
                        if (p.id != WATCH_LATER) PrivateListRow("playlist", p.id) { onDismiss() }
                    }
                }
                "rename" -> TextStep("Rename", p.title, if (p.folder) "Folder name" else "Playlist name", onBack = back) { name ->
                    app.playlists.rename(p.id, name); onDismiss()
                }
                "move" -> MoveToFolderPanel(listOf(p.id), onBack = back) { name ->
                    android.widget.Toast.makeText(ctx, "Moved to $name.", android.widget.Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
                "sort" -> Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 8.dp, end = 20.dp, bottom = 20.dp)) {
                    SheetHeader("Sort videos", onBack = back)
                    PlaylistTree.VideoSorts.forEach { (sid, label) ->
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp).clip(RoundedCornerShape(14.dp))
                                .clickable { app.playlists.setSort(p.id, sid); onDismiss() }.padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            if (p.sort == sid) Icon(Icons.Rounded.Check, "On", tint = scheme.primary)
                        }
                    }
                }
                "cover" -> {
                    val list = playlistVideos(p, videos)
                    QuickPickPanel(
                        title = "Change cover",
                        items = (if (p.cover.isNotEmpty()) listOf(PickItem("", "The first video", "Follows the playlist's order")) else emptyList()) +
                            list.map { PickItem(it.meta.id, it.meta.title, it.meta.author) },
                        selected = p.cover,
                        onPick = { pick -> app.playlists.setCover(p.id, pick.id); onDismiss() },
                        placeholder = "Find a video",
                        onBack = back,
                    )
                }
                "delete" -> ConfirmStep(
                    if (p.folder) "Delete this folder?" else "Delete this playlist?",
                    if (p.folder) "The playlists and folders in it move to ${PlaylistTree.path(all, p.id).lastOrNull()?.title ?: "the top"}. None are deleted."
                    else "Videos you started, finished, marked or keep in another playlist stay in your library. The rest are removed.",
                    "Delete", "Keep", onBack = back,
                ) {
                    if (ui.folder == p.id) ui.folder = PlaylistTree.parentOf(all, p)
                    deletePlaylist(app, p)
                    onDismiss()
                }
                else -> LaunchedEffect(page) { step = null }
            }
        }
    }
}

/**
 * Sorts the playlists in one folder into folders. It shows the plan first; nothing moves until Apply.
 * [onApplied] gets the playlists as they were, for Undo, and how many moved.
 */
@Composable
fun SortIntoFoldersSheet(folder: String, onDismiss: () -> Unit, onApplied: (before: List<Playlist>, moved: Int) -> Unit) {
    val app = LocalApp.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val start = remember { app.playlists.all.value }
    val kids = remember { PlaylistTree.children(start, folder) }
    val lists = remember { kids.filter { !it.folder && it.id != WATCH_LATER } }
    var plan by remember { mutableStateOf<PlaylistSort.Plan?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        plan = PlaylistSort.ask(ctx, lists, kids.filter { it.folder }.map { it.title }) { id -> app.library.get(id)?.meta?.title }
        if (plan == null) failed = true
    }
    val scheme = MaterialTheme.colorScheme
    SmoothSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val ready = plan
            SheetHeader("Sort into folders", when {
                ready != null -> "${PlaylistSort.moved(ready)} of ${lists.size} playlists move. Nothing changes until you tap Apply."
                failed -> null
                else -> "Reading ${lists.size} playlists…"
            })
            when {
                ready != null -> {
                    val lines = PlaylistSort.preview(ready) { n -> lists.getOrNull(n - 1)?.title.orEmpty() }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                        items(lines.size) { i ->
                            val l = lines[i]
                            Row(Modifier.fillMaxWidth().padding(start = (l.depth * 22).dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(28.dp).clip(CircleShape).background(if (l.folder) scheme.secondaryContainer else scheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(if (l.folder) Icons.Rounded.Folder else Icons.Rounded.QueueMusic, null, Modifier.size(16.dp),
                                        tint = if (l.folder) scheme.onSecondaryContainer else scheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(l.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = if (l.folder) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                        Button(onClick = {
                            val before = app.playlists.all.value
                            val now = System.currentTimeMillis()
                            var n = 0
                            app.playlists.editAll { PlaylistSort.apply(it, folder, ready, lists, newId = { PlaylistTree.newFolderId(now, ++n) }, now = now) }
                            onApplied(before, PlaylistSort.moved(ready))
                            onDismiss()
                        }, modifier = Modifier.weight(1f)) { Text("Apply") }
                    }
                }
                failed -> {
                    Text("Could not sort them right now. Check your connection, then try again.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
                }
                else -> androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
            }
        }
    }
}
