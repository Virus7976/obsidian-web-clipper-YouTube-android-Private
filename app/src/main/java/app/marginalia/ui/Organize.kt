package app.marginalia.ui

import app.obsi.core.youtube.Rating
import app.obsi.core.ui.PrivateListRow
import app.obsi.core.lock.PrivateMarks
import app.obsi.core.ai.HighlightContext
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Hub
import app.obsi.core.ui.TagIdeasRow
import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import app.obsi.core.data.WATCH_LATER
import app.marginalia.data.VideoMeta
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import app.obsi.core.ui.DrawerMenu
import app.obsi.core.ui.MenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.obsi.core.data.AppSettings
import app.obsi.core.data.Playlist
import app.marginalia.data.SavedVideo
import app.obsi.core.obsidian.Sender
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.obsi.core.export.AnalyzeListRow
import app.obsi.core.export.rememberAnalyzeState

val LibrarySorts = listOf(
    "recent" to "Recent",
    "added" to "Date added",
    "title" to "Title",
    "author" to "Channel",
    "highlights" to "Most highlights",
)

fun List<SavedVideo>.sortedBy(sort: String, reversed: Boolean = false): List<SavedVideo> = when (sort) {
    "title" -> sortedBy { it.meta.title.lowercase() }
    "author" -> sortedWith(compareBy({ it.meta.author.lowercase() }, { it.meta.title.lowercase() }))
    "highlights" -> sortedByDescending { it.highlights.size }
    "added" -> sortedByDescending { it.addedAt }
    else -> this
}.let { if (reversed) it.reversed() else it }

val LibraryFilterSaver = androidx.compose.runtime.saveable.listSaver<LibraryFilter, String?>(
    { listOf(it.category, it.tag, if (it.offline) "1" else null) }, { LibraryFilter(it[0], it[1], it.getOrNull(2) == "1") },
)

/** A filter picked in the library: a category, a tag, or only the videos whose audio is on the phone. */
data class LibraryFilter(val category: String? = null, val tag: String? = null, val offline: Boolean = false) {
    /** [saved]: the videos whose audio is on the phone, for the Offline filter. */
    fun matches(v: SavedVideo, saved: Set<String> = emptySet()) =
        (category == null || v.category.equals(category, true)) && (tag == null || v.tags.any { it.equals(tag, true) }) &&
            (!offline || v.meta.id in saved)
    val active get() = category != null || tag != null || offline
}

/**
 * The two chips above the library, like every list: one narrows it (not done, offline, a category, a tag),
 * one orders it. Pick the sort in use again to turn it round.
 */
@Composable
fun LibraryControls(
    videos: List<SavedVideo>,
    sort: String,
    reversed: Boolean,
    onSort: (String) -> Unit,
    filter: LibraryFilter,
    onFilter: (LibraryFilter) -> Unit,
    hideDone: Boolean,
    onHideDone: (Boolean) -> Unit,
    /** The videos whose audio is on the phone. */
    saved: Set<String> = emptySet(),
) {
    val categories = videos.map { it.category }.filter { it.isNotBlank() }.groupingBy { it.lowercase() }.eachCount()
    val names = videos.map { it.category }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.sortedByDescending { categories[it.lowercase()] ?: 0 }
    val tagCounts = videos.flatMap { it.tags }.groupingBy { it.lowercase() }.eachCount()
    val tags = tagCounts.entries.sortedByDescending { it.value }.map { it.key }
    val choices = buildList {
        add(MenuChoice("all", "All videos", videos.size))
        // Only worth offering once something is done, or saved for offline.
        if (videos.any { it.done }) add(MenuChoice("notdone", "Not done", videos.count { !it.done }))
        if (videos.any { it.meta.id in saved }) add(MenuChoice("offline", "Offline", videos.count { it.meta.id in saved }))
        names.forEach { c -> add(MenuChoice("cat:" + c.lowercase(), c, categories[c.lowercase()])) }
        tags.forEach { t -> add(MenuChoice("tag:$t", "#$t", tagCounts[t])) }
    }
    val picked = when {
        filter.offline -> "offline"
        filter.category != null -> "cat:" + filter.category.lowercase()
        filter.tag != null -> "tag:" + filter.tag.lowercase()
        hideDone -> "notdone"
        else -> "all"
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        MenuChip(choices, picked, { id ->
            onHideDone(id == "notdone")
            onFilter(
                when {
                    id == "offline" -> LibraryFilter(offline = true)
                    id.startsWith("cat:") -> LibraryFilter(category = names.firstOrNull { "cat:" + it.lowercase() == id })
                    id.startsWith("tag:") -> LibraryFilter(tag = id.removePrefix("tag:"))
                    else -> LibraryFilter()
                },
            )
        })
        SortChip(LibrarySorts.map { (id, label) -> SortChoice(id, label) }, sort, !reversed, { s, _ -> onSort(s) })
    }
}

/** Everything you can do to one video, in one sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
/**
 * [pending] is a video that is not in the library yet, for example one from the feed. The sheet can
 * show it and act on it. It joins the library only when you choose something that needs it.
 */
fun VideoActionsSheet(
    videoId: String,
    inPlaylist: Boolean = false,
    pending: VideoMeta? = null,
    onHide: (() -> Unit)? = null,
    /** Starts picking several videos, with this one picked. Shown as a Select row when given. */
    onSelect: (() -> Unit)? = null,
    /** A step to open at ("pick", "export", "analyze", "remove"), for a hold menu row that goes deeper. Back goes to the first page. */
    startStep: String? = null,
    onDismiss: () -> Unit,
) {
    val app = LocalApp.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val videos by app.library.videos.collectAsState()
    val playlists by app.playlists.all.collectAsState()
    val saved by app.audio.saved.collectAsState()
    val progress by app.audio.progress.collectAsState()
    val failed by app.audio.failed.collectAsState()
    val queue by app.queue.ids.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val inLib = videos.any { it.meta.id == videoId }
    val v = videos.firstOrNull { it.meta.id == videoId }
        ?: pending?.takeIf { it.id == videoId }?.let { SavedVideo(meta = it) }
    if (v == null) { onDismiss(); return }
    val scope = rememberCoroutineScope()
    // Offline, a new video cannot be read: say so, rather than a tap that does nothing.
    fun unreachable() = android.widget.Toast.makeText(ctx, "Could not reach YouTube. Try again.", android.widget.Toast.LENGTH_SHORT).show()
    // Looking costs nothing. A choice that needs the video in the library puts it there first.
    fun act(block: () -> Unit) { if (inLib) block() else scope.launch { if (app.addToLibrary(videoId)) block() else unreachable() } }
    // Queue actions keep a new video for the queue only: it goes to the library once you watch or highlight it.
    fun queueAct(block: () -> Unit) { if (inLib) block() else scope.launch { if (app.holdForQueue(videoId)) block() else unreachable() } }
    val nav = LocalNav.current
    var step by remember(videoId) { mutableStateOf(startStep) }
    // A step opened from More goes back to More; one opened from the first page goes back there.
    var parent by remember(videoId) { mutableStateOf<String?>(null) }
    fun go(to: String) { parent = step; step = to }
    fun back() { step = if (step == "playlist") "pick" else if (step == "more") null else parent.takeIf { it != step } }

    val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = false)
    // A deeper step slides in inside this sheet, and gets the whole height.
    androidx.compose.runtime.LaunchedEffect(step) { if (step != null) runCatching { sheet.expand() } }
    SmoothSheet(onDismissRequest = onDismiss, sheetState = sheet) {
      SheetPages(step, onBack = { back() }, depth = { when (it) { null -> 0; "more" -> 1; "playlist" -> 3; else -> 2 } }) { page -> when (page) {
        null -> Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // header: what this video is
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    v.meta.thumb, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(104.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(16.dp)),
                )
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(v.meta.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(v.meta.author, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // What the row leaves out to stay short, as in ObsiRead: how often it was watched, and whether it went to the vault.
                    val also = RowLines.join(RowLines.times("Watched", v.reads), "Clipped".takeIf { v.clippedAt > 0 })
                    if (also.isNotEmpty()) Text(also, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // quick actions
            val isSaved = videoId in saved
            val busy = progress[videoId]
            val inQueue = videoId in queue
            // Like a music app: Play next and Add to queue side by side, then the one save you use most.
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val tile = Modifier.weight(1f).fillMaxHeight()
                ActionTile(Icons.AutoMirrored.Rounded.PlaylistPlay, QueueWords.next, false, tile) {
                    queueAct {
                        // Nothing playing: "next" is now. Otherwise it goes after what you already picked to play next.
                        if (app.player.state.value.videoId == null) { app.queue.remove(videoId); nav.openVideo(videoId) }
                        else app.queue.playNext(videoId)
                        onDismiss()
                    }
                }
                if (inQueue) ActionTile(Icons.Rounded.Close, QueueWords.remove, true, tile) { app.queue.remove(videoId); onDismiss() }
                else ActionTile(Icons.Rounded.QueueMusic, QueueWords.add, false, tile) { queueAct { app.queue.add(videoId); onDismiss() } }
                val later = playlists.firstOrNull { it.id == WATCH_LATER }?.videoIds?.contains(videoId) == true
                ActionTile(if (later) Icons.Rounded.CheckCircle else Icons.Rounded.WatchLater, if (later) "On the list" else "Watch later", later, tile) {
                    act {
                        if (later) app.playlists.removeVideo(WATCH_LATER, videoId)
                        else {
                            app.playlists.watchLater()
                            app.playlists.addVideo(WATCH_LATER, videoId)
                            android.widget.Toast.makeText(ctx, "Added to Watch later.", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            // The few things done most. Everything else is one tap away under More, so this page reads at a glance.
            // Where you stopped, so YouTube picks up at the same place.
            val at = if (app.player.state.value.videoId == videoId) app.player.state.value.positionSec else v.positionSec
            GroupCard {
                if (inLib) {
                    val inLists = PlaylistTree.lists(playlists).filter { videoId in it.videoIds }
                    // Where it is goes under the name, whole, as Move to a folder does in ObsiRead.
                    ListRow(
                        "Add to a playlist", icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        subtitle = RowLines.filedIn(inLists.map { it.title }, "playlists", "Not in a playlist"),
                        onClick = { go("pick") },
                    )
                } else ListRow(Icons.Rounded.Add, "Add to library") { act { } }
                RowDivider()
                ListRow(Icons.Rounded.CheckCircle, if (v.done) "Mark as not done" else "Mark as done", if (v.done) scheme.primary else scheme.onSurface) {
                    act { app.toggleDone(videoId); onDismiss() }
                }
                RowDivider()
                // Like, as on YouTube: it goes to your YouTube account and to Liked. The thumb fills when liked.
                val rated = rememberRating(videoId)
                ListRow(likeIcon(rated == Rating.LIKE), if (rated == Rating.LIKE) "Liked" else "Like", if (rated == Rating.LIKE) scheme.primary else scheme.onSurface) {
                    app.likes.toggleLike(v.meta)
                }
                if (onHide != null) {
                    RowDivider()
                    ListRow(Icons.Rounded.VisibilityOff, "Hide from feed") { onHide(); onDismiss() }
                }
                RowDivider()
                ListRow(Icons.Rounded.Share, "Share") { shareVideoLink(ctx, v.meta.title, videoId, at); onDismiss() }
                RowDivider()
                // The video, its sound, the transcript as a file and more, saved to the phone or sent.
                ListRow(Icons.Rounded.IosShare, "Save and share…", subtitle = "Video, sound, clips, transcript and more") { go("export") }
                // With AI set up: Analyze, as in the reader's ⋮.
                val analyze = rememberAnalyzeState("tube:$videoId", v.meta.title, available = inLib)
                if (analyze != null) {
                    RowDivider()
                    AnalyzeListRow(analyze, "tube:$videoId") { go("analyze") }
                }
                RowDivider()
                ListRow(Icons.Rounded.MoreHoriz, "More") { go("more") }
            }
            if (inLib) GroupCard {
                ListRow(Icons.Rounded.Delete, "Remove from ObsiTube", scheme.error) { go("remove") }
            }
        }
        // Everything else, in the same order in every Obsi app.
        "more" -> Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 8.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetHeader("More", onBack = { step = null })
            val isSaved = videoId in saved
            val busy = progress[videoId]
            val at = if (app.player.state.value.videoId == videoId) app.player.state.value.positionSec else v.positionSec
            GroupCard(Modifier.padding(start = 12.dp)) {
                if (onSelect != null) {
                    ListRow(Icons.Rounded.CheckCircle, "Select") { onSelect(); onDismiss() }
                    RowDivider()
                }
                // In the queue: move it without dragging. Play next and Remove are the tiles on the first page.
                val qAt = queue.indexOf(videoId)
                if (qAt > 0) {
                    ListRow(Icons.Rounded.ArrowUpward, "Move up in queue") { app.queue.moveUp(videoId) }
                    RowDivider()
                }
                if (qAt >= 0 && qAt < queue.size - 1) {
                    ListRow(Icons.Rounded.ArrowDownward, "Move to end of queue") { app.queue.moveToEnd(videoId) }
                    RowDivider()
                }
                if (v.highlights.any { it.text.isNotBlank() } && HighlightContext.allowed(ctx)) {
                    val cr = contextRow(v.meta.id)
                    ListRow(
                        cr.label, cr.note.takeIf { !cr.enabled || cr.label != "Make context" }, cr.icon,
                        titleColor = if (cr.enabled) androidx.compose.ui.graphics.Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                        subtitleColor = if (cr.enabled) androidx.compose.ui.graphics.Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        onClick = if (cr.enabled) ({ HighlightContext.makeNow(ctx, v.meta.id); onDismiss() }) else null,
                    )
                    RowDivider()
                }
                // A row you can only fail with is not offered. It shows up once there is a note to open.
                if (videoNote(app, v) != null) {
                    ListRow(Icons.Rounded.Description, "Open note") { if (openVideoNote(ctx, app, v)) onDismiss() }
                    RowDivider()
                }
                // Everything AI made or found for this one, to see or undo. Only when there is something.
                rememberAiDidFor("tube:$videoId")?.let { did ->
                    ListRow(Icons.Rounded.AutoAwesome, "What AI did for this", subtitle = did) { AnalysisUi.openAiDid(ctx, "tube:$videoId"); onDismiss() }
                    RowDivider()
                }
                // Category and tags: all the typing lives here, never on the first page.
                if (inLib) {
                    ListRow(Icons.Rounded.Edit, "Edit details") { go("details") }
                    RowDivider()
                }
                // Audio to keep on this phone. The row says how far it is.
                when {
                    busy != null -> ListRow(if (busy < 0f) "Saving audio…" else "Saving audio, ${(busy * 100).toInt()}%", icon = Icons.Rounded.Download)
                    isSaved -> ListRow(Icons.Rounded.DownloadDone, "Remove saved audio", subtitle = "${"%.0f".format(app.audio.sizeMb(videoId))} MB on this phone") {
                        app.audio.remove(videoId)
                        android.widget.Toast.makeText(ctx, "Removed the saved audio.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    videoId in failed -> ListRow(Icons.Rounded.ErrorOutline, "Save audio again", subtitle = "The last try failed") { act { app.audio.saveAsync(videoId, v.meta.title) } }
                    else -> ListRow(Icons.Rounded.Download, "Save audio for offline") { act { app.audio.saveAsync(videoId, v.meta.title) } }
                }
                RowDivider()
                // Dislike sits here, out of the way; Like is on the first page.
                val rated = rememberRating(videoId)
                ListRow(dislikeIcon(rated == Rating.DISLIKE), if (rated == Rating.DISLIKE) "Disliked" else "Dislike", if (rated == Rating.DISLIKE) scheme.primary else scheme.onSurface) {
                    app.likes.toggleDislike(v.meta)
                }
                RowDivider()
                ListRow(Icons.Rounded.Person, "Go to ${v.meta.uploader.ifBlank { "the channel" }}") { nav.openChannelOfVideo(videoId); onDismiss() }
                RowDivider()
                ListRow(Icons.Rounded.OpenInNew, "Open in YouTube") { openInYouTube(ctx, videoId, at); onDismiss() }
                RowDivider()
                ListRow(Icons.Rounded.ContentCopy, "Copy link") { copyVideoLink(ctx, videoId, at); onDismiss() }
                if (inLib) {
                    RowDivider()
                    ListRow(Icons.Rounded.PushPin, if (v.pinned) "Unpin" else "Pin to the top") { app.library.edit(videoId) { it.copy(pinned = !it.pinned) } }
                }
                // A video kept only for the queue can go to the library by hand too.
                if (inLib && (inPlaylist || !v.inLibrary)) {
                    RowDivider()
                    ListRow(Icons.Rounded.Add, "Move to library") { app.library.edit(videoId) { it.copy(playlistId = "") }; onDismiss() }
                }
                // Make private; on a private video (seen while Settings › Private is open), Make not private.
                if (inLib) {
                    RowDivider()
                    PrivateListRow("video", videoId) { onDismiss() }
                }
            }
        }
        "analyze" -> VideoAnalyzePanel(v, onBack = { back() })
        "export" -> VideoExportPanel(
            v, onBack = { back() },
            atSec = if (app.player.state.value.videoId == videoId) app.player.state.value.positionSec else v.positionSec,
        )
        "details" -> Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(start = 8.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetHeader("Edit details", onBack = { back() })
            CategoryTagsCard(v, videos)
        }
        "pick" -> PlaylistPickPanel(
            "Add to a playlist",
            onPick = { p -> if (videoId in p.videoIds) app.playlists.removeVideo(p.id, videoId) else app.playlists.addVideo(p.id, videoId) },
            onCreate = { name -> val p = app.playlists.create(name); app.playlists.addVideo(p.id, videoId); Usual.used(ctx, Usual.LIST, p.id) },
            onNew = { step = "playlist" },
            onBack = { back() },
            picked = { p -> videoId in p.videoIds },
        )
        "playlist" -> TextStep("New playlist", placeholder = "For example: Watch this week", saveLabel = "Create", onBack = { back() }) { name ->
            val p = app.playlists.create(name)
            app.playlists.addVideo(p.id, videoId)
            Usual.used(ctx, Usual.LIST, p.id)
            step = "pick"
        }
        "remove" -> ConfirmStep("Remove this video?", "Its highlights and saved audio are removed from this phone. Your Obsidian note stays.", "Remove", "Keep", onBack = { back() }) { app.removeVideo(videoId); onDismiss() }
        else -> androidx.compose.runtime.LaunchedEffect(page) { step = null }
      } }
    }

}

/**
 * What a hold on a library row opens: a menu growing out of the row ([LibraryHoldMenu]), in the same order as in
 * ObsiRead and ObsiLearn. Quick things are one tap, and "Add to" the playlist you used last is one tap with Undo
 * ([notice]). A deeper row opens the video's sheet at that step through [onSheet]; null opens its first page.
 *
 * [pending] is a video not kept yet (from the feed, a channel or search): its menu leaves out what needs a kept
 * video (Mark as done, Analyze, Save and share), and anything that keeps it does so first. [onHide] puts
 * "Hide from the feed" where Remove goes.
 */
@Composable
fun VideoHoldMenu(
    videoId: String,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onSheet: (String?) -> Unit,
    onSelect: (() -> Unit)?,
    notice: (String, () -> Unit) -> Unit,
    pending: VideoMeta? = null,
    onHide: (() -> Unit)? = null,
) {
    val app = LocalApp.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val videos by app.library.videos.collectAsState()
    val playlists by app.playlists.all.collectAsState()
    val kept = videos.firstOrNull { it.meta.id == videoId }
    val v = kept ?: pending?.takeIf { it.id == videoId }?.let { SavedVideo(meta = it) } ?: return
    fun unreachable() = android.widget.Toast.makeText(ctx, "Could not reach YouTube. Try again.", android.widget.Toast.LENGTH_SHORT).show()
    // A video not kept yet joins the library first (for a list), or the queue only (for Play next).
    fun keep(block: () -> Unit) { if (kept != null) block() else scope.launch { if (app.addToLibrary(videoId)) block() else unreachable() } }
    fun hold(block: () -> Unit) { if (kept != null) block() else scope.launch { if (app.holdForQueue(videoId)) block() else unreachable() } }
    // A private playlist is never named here, as in the playlist picker.
    val lists = PlaylistTree.lists(playlists.notPrivatePlaylists())
    val lastId = remember(expanded, playlists) { Usual.guess(ctx, Usual.LIST, lists.map { it.id }) }
    val last = lists.firstOrNull { it.id == lastId }?.takeIf { videoId !in it.videoIds }
    val analyze = rememberAnalyzeState("tube:$videoId", v.meta.title)
    LibraryHoldMenu(
        expanded, onDismiss,
        open = HoldItem("Play", Icons.Rounded.PlayArrow) { onOpen(videoId) },
        playNext = HoldItem(QueueWords.next, Icons.AutoMirrored.Rounded.PlaylistPlay) {
            hold {
                // Nothing playing: "next" is now.
                if (app.player.state.value.videoId == null) { app.queue.remove(videoId); onOpen(videoId) } else app.queue.playNext(videoId)
            }
        },
        addToLast = last?.let { p ->
            HoldItem("Add to ${p.title}", Icons.AutoMirrored.Rounded.PlaylistAdd) {
                keep {
                    app.playlists.addVideo(p.id, videoId)
                    Usual.used(ctx, Usual.LIST, p.id)
                    notice("Added to ${p.title}") { app.playlists.removeVideo(p.id, videoId) }
                }
            }
        },
        // The playlist step adds to the list only, so a video not kept yet is kept first.
        addTo = HoldItem(if (last != null) "Add to another playlist…" else "Add to a playlist…", Icons.AutoMirrored.Rounded.PlaylistAdd) { keep { onSheet("pick") } },
        done = if (kept == null) null else HoldItem(if (v.done) "Mark as not done" else "Mark as done", Icons.Rounded.CheckCircle) { app.toggleDone(videoId) },
        analyze = if (kept == null) null else analyze, analyzeKey = "tube:$videoId", onAnalyze = { onSheet("analyze") },
        saveShare = if (kept == null) null else HoldItem("Save and share…", Icons.Rounded.IosShare) { onSheet("export") },
        more = HoldItem("More…", Icons.Rounded.MoreHoriz) { onSheet(null) },
        remove = when {
            onHide != null -> HoldItem("Hide from the feed", Icons.Rounded.VisibilityOff) { onHide() }
            kept != null -> HoldItem("Remove", Icons.Rounded.Delete, danger = true) { onSheet("remove") }
            else -> null
        },
        onSelect = onSelect,
    )
}

/** Category and tags of one video, saved as you type. Lives in Edit details, so a hold menu never asks you to type. */
@Composable
private fun CategoryTagsCard(v: SavedVideo, videos: List<SavedVideo>) {
    val app = LocalApp.current
    val videoId = v.meta.id
    GroupCard(Modifier.padding(start = 12.dp)) {
        val everyCategory = remember(videos) { videos.map { it.category }.filter { it.isNotBlank() }.distinctBy { it.lowercase() } }
        var cat by remember(videoId) { mutableStateOf(v.category) }
        FieldBlock("Category") {
            // Saved when typing stops, not on every letter: each save rewrites the whole library.
            PillField(cat, { cat = it }, "For example: Learning")
            SaveWhenIdle(cat.trim(), v.category) { c -> app.library.editSoon(videoId) { x -> x.copy(category = c) } }
            val catSuggestions = suggestFor(everyCategory, cat)
            if (catSuggestions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(catSuggestions, key = { "sc$it" }) { c ->
                        FilterChip(selected = false, onClick = { cat = c; app.library.edit(videoId) { x -> x.copy(category = c) } }, label = { Text(c) })
                    }
                }
            }
        }
        RowDivider(16.dp)

        var newTag by remember(videoId) { mutableStateOf("") }
        fun addTag(raw: String) {
            val t = raw.trim().removePrefix("#").replace(' ', '-')
            if (t.isNotEmpty()) app.library.edit(videoId) { x -> x.copy(tags = (x.tags + t).distinctBy { it.lowercase() }) }
            newTag = ""
        }
        FieldBlock("Tags") {
            if (v.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                v.tags.forEach { t ->
                    InputChip(
                        selected = true, onClick = { app.library.edit(videoId) { x -> x.copy(tags = x.tags - t) } },
                        label = { Text("#$t") }, trailingIcon = { Icon(Icons.Rounded.Close, "Remove $t", Modifier.size(16.dp)) },
                    )
                }
            }
            PillField(
                newTag, { newTag = it }, "Add a tag", onDone = { addTag(newTag) },
                trailing = { if (newTag.isNotBlank()) IconButton(onClick = { addTag(newTag) }) { Icon(Icons.Rounded.Add, "Add tag") } },
            )
            val everyTag = remember(videos) { videos.flatMap { it.tags }.distinctBy { it.lowercase() } }
            val tagSuggestions = suggestFor(everyTag.filter { t -> v.tags.none { it.equals(t, true) } }, newTag.removePrefix("#"))
            if (tagSuggestions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tagSuggestions, key = { "st$it" }) { t ->
                        FilterChip(selected = false, onClick = { addTag(t) }, label = { Text("#$t") })
                    }
                }
            }
            // Auto (Settings › AI service): the ideas are added by themselves, with Undo.
            TagIdeasRow(
                v.meta.title, everyTag, v.tags, { addTag(it) },
                onAutoAdd = { more -> app.library.edit(videoId) { x -> x.copy(tags = (x.tags + more).distinctBy { it.lowercase() }) } },
                onUndo = { back -> app.library.edit(videoId) { x -> x.copy(tags = x.tags.filterNot { t -> back.any { it.equals(t, true) } }) } },
                // Tags added in the background (Settings › AI service) show here once, with Undo.
                itemId = videoId,
            )
        }
    }
}

@Composable
private fun RowDivider(start: androidx.compose.ui.unit.Dp = 50.dp) {
    androidx.compose.material3.HorizontalDivider(Modifier.padding(start = start), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

/** A titled block inside a [GroupCard]. */
@Composable
private fun FieldBlock(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** A slim one-line text field. The outlined field is 56dp tall, which is too big inside a panel. */
@Composable
internal fun PillField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    onDone: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.foundation.text.BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(scheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().height(44.dp).background(scheme.surfaceContainerHighest, RoundedCornerShape(14.dp)).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = scheme.outline)
                    inner()
                }
                trailing?.invoke()
            }
        },
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
}

/** One big, rounded button with an icon over a short label (up to two lines). Filled when it is switched on. */
@Composable
private fun ActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    busy: Float? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    androidx.compose.material3.Surface(
        onClick = {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick)
            onClick()
        },
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = if (active) scheme.primaryContainer else scheme.surfaceContainerHigh,
    ) {
        // A two-line label makes its row taller; every tile in the row fills that height and keeps its icon centred.
        Column(
            Modifier.fillMaxSize().padding(vertical = 14.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            val tint = if (active) scheme.onPrimaryContainer else scheme.onSurface
            if (busy != null) {
                if (busy >= 0f) androidx.compose.material3.CircularProgressIndicator(progress = { busy }, modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                else androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
            } else Icon(icon, null, Modifier.size(24.dp), tint = tint)
            Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/**
 * The three-dot button that opens the sheet. With [savingId], that video's audio being saved shows as a ring
 * round it, in place of a "Saving 45%" line in the row.
 */
@Composable
fun MoreButton(savingId: String? = null, onClick: () -> Unit) {
    if (savingId == null) {
        IconButton(onClick = onClick) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.outline) }
        return
    }
    val app = LocalApp.current
    // Each button reads only its own video, so one download does not redraw every row.
    val busy by remember(savingId) { app.audio.progress.map { it[savingId] }.distinctUntilChanged() }.collectAsState(app.audio.progress.value[savingId])
    val now = busy
    StateRing(
        visible = now != null, progress = now?.coerceAtLeast(0f),
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.semantics {
                if (now != null) stateDescription = if (now < 0f) "Saving audio" else "Saving audio, ${(now * 100).toInt()}%"
            },
        ) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.outline) }
    }
}

// ---------- playlists tab ----------

fun LazyListScope.playlistsTab(
    playlists: List<Playlist>,
    videos: List<SavedVideo>,
    openId: String?,
    onOpenPlaylist: (String?) -> Unit,
    onOpenVideo: (String) -> Unit,
    onMore: (String) -> Unit,
    onOptions: (String) -> Unit = {},
    /** Null when not picking videos. Otherwise the videos picked. */
    picked: Set<String>? = null,
    onPick: (String) -> Unit = {},
    /**
     * Puts a finished playlist away in the Archive folder. Set, a playlist whose every video is done ends with
     * one row offering the next playlist with something left, or this. Null (while searching): no row.
     */
    onArchive: ((String) -> Unit)? = null,
) {
    val open = playlists.firstOrNull { it.id == openId }
    if (open == null) {
        if (playlists.isEmpty()) {
            item("pl-empty") {
                EmptyState(Icons.AutoMirrored.Rounded.PlaylistPlay, "No playlists yet", "Hold a video and tap Add to a playlist. Or paste a YouTube playlist link in Add.")
            }
        }
        items(playlists, key = { "pl" + it.id }) { p -> PlaylistRow(p, videos) { onOpenPlaylist(p.id) } }
        return
    }
    item("pl-head") { PlaylistHeader(open, onBack = { onOpenPlaylist(null) }, onOptions = { onOptions(open.id) }) }
    val inList = playlistVideos(open, videos)
    if (inList.isEmpty()) item("plv-empty") {
        EmptyState(Icons.AutoMirrored.Rounded.PlaylistPlay, "This playlist is empty", "Hold a video and tap Add to a playlist. Or pick several, then Add to a playlist.")
    }
    items(inList, key = { "plv" + it.meta.id }) { v ->
        QueueRow(
            v, onClick = { if (picked != null) onPick(v.meta.id) else onOpenVideo(v.meta.id) },
            onLongClick = { if (picked != null) onPick(v.meta.id) else onMore(v.meta.id) },
            trailing = { if (picked == null) MoreButton(savingId = v.meta.id) { onMore(v.meta.id) } },
            picked = picked?.let { v.meta.id in it },
            savingOnTrailing = picked == null,
        )
    }
    // Every video done: one row at the foot offers what comes next, never a dialog.
    if (picked == null && onArchive != null && inList.isNotEmpty()) item("plv-finish") {
        val offer = remember(playlists, videos, open.id) {
            val kept = videos.associateBy { it.meta.id }
            // Lists already put away are not offered as next.
            val lists = PlaylistTree.lists(playlists).filter { it.id == open.id || PlaylistTree.archivedIn(playlists, it.id) == null }
            ListFinish.offer(
                lists.map { p -> ListFinish.Part(p.id, p.title, p.videoIds.filter { it in kept }) }, open.id, { kept[it]?.done == true },
                canArchive = open.id != WATCH_LATER && PlaylistTree.archivedIn(playlists, open.id) == null,
            )
        }
        if (offer != null) FinishRow(offer, inList.size, onClick = {
            when (offer) {
                is ListFinish.Offer.Next -> onOpenPlaylist(offer.id)
                ListFinish.Offer.Archive -> onArchive?.invoke(open.id)
            }
        })
    }
}

@Composable
private fun PlaylistRow(p: Playlist, videos: List<SavedVideo>, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistThumb(p, videos, Modifier.width(116.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            // How far through it you are, not just how big it is.
            val done = remember(p.videoIds, videos) { val ids = p.videoIds.toHashSet(); videos.count { it.meta.id in ids && it.done } }
            Text(
                videoCount(p.videoIds.size) + if (done > 0) " · $done done" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The first video's picture, even when that video is not in the library. An empty playlist gets a plain tile. */
@Composable
fun PlaylistThumb(p: Playlist, videos: List<SavedVideo>, modifier: Modifier = Modifier) {
    if (p.folder) {
        androidx.compose.foundation.layout.Box(
            modifier.androidxAspect().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Folder, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
        return
    }
    val chosen = p.cover.takeIf { it.isNotEmpty() && it in p.videoIds }
    val thumb = chosen?.let { id -> videos.firstOrNull { it.meta.id == id }?.meta?.thumb ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg" }
        ?: p.videoIds.firstNotNullOfOrNull { id -> videos.firstOrNull { it.meta.id == id } }?.meta?.thumb
        ?: p.videoIds.firstOrNull()?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
    val shape = RoundedCornerShape(16.dp)
    if (thumb != null) AsyncImage(
        model = thumb, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = modifier.androidxAspect().clip(shape),
    ) else androidx.compose.foundation.layout.Box(
        modifier.androidxAspect().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.QueueMusic, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun Modifier.androidxAspect(): Modifier = this.aspectRatio(16 / 9f)

/** Share of [ids] whose audio is on the phone, counting part of each one saving; null when none is saving. */
private fun playlistSaving(ids: List<String>, saving: Map<String, Float>, saved: Set<String>): Float? {
    if (ids.isEmpty() || ids.none { it in saving }) return null
    val have = ids.sumOf { id -> saving[id]?.coerceIn(0f, 1f)?.toDouble() ?: if (id in saved) 1.0 else 0.0 }
    return Math.round(have / ids.size * 100) / 100f
}

@Composable
private fun PlaylistHeader(p: Playlist, onBack: () -> Unit, onOptions: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val videos by app.library.videos.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val nav = LocalNav.current
    // How much of this playlist's audio is on the phone while any of it saves, in steps of 1%, so the header
    // does not redraw at every byte. Null when none of it is saving.
    val saved by remember(p.videoIds) {
        kotlinx.coroutines.flow.combine(app.audio.progress, app.audio.saved) { m, on -> playlistSaving(p.videoIds, m, on) }.distinctUntilChanged()
    }.collectAsState(playlistSaving(p.videoIds, app.audio.progress.value, app.audio.saved.value))
    val all by app.playlists.all.collectAsState()
    val where = PlaylistTree.where(all, p.id)
    SheetHeader(
        p.title, listOf(videoCount(p.videoIds.size), where).filter { it.isNotEmpty() }.joinToString(" · "),
        onBack = onBack, modifier = Modifier.padding(end = 4.dp),
        trailing = { IconButton(onClick = onOptions) { Icon(Icons.Rounded.MoreVert, "Playlist options") } },
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { app.playlists.setRemoveWhenWatched(p.id, !p.removeWhenWatched) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Remove videos as I watch them", style = MaterialTheme.typography.bodyLarge)
                Text("When one plays to the end, it leaves this playlist.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.Switch(checked = p.removeWhenWatched, onCheckedChange = { app.playlists.setRemoveWhenWatched(p.id, it) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                // Like every other Play all: what is not watched yet, in front of the queue, and the reader opens.
                val all = p.videoIds.mapNotNull { app.library.get(it)?.meta }
                app.playAll(app.unwatched(all).ifEmpty { all })?.let { nav.openVideo(it) }
            }, shapes = ButtonDefaults.shapes()) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Play all")
            }
            FilledTonalButton(onClick = {
                app.queue.playNext(p.videoIds.filter { app.library.get(it) != null })
            }, shapes = ButtonDefaults.shapes()) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(QueueWords.next)
            }
            FilledTonalButton(onClick = {
                app.queue.addToEnd(p.videoIds.filter { app.library.get(it) != null })
            }, shapes = ButtonDefaults.shapes()) {
                Icon(Icons.Rounded.QueueMusic, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(QueueWords.add)
            }
            // Saving fills the button itself; it cannot be tapped again until it is done.
            FillButton(onClick = {
                app.audio.saveAll(p.videoIds.mapNotNull { id -> app.library.get(id)?.let { id to it.meta.title } })
            }, working = saved != null, progress = saved, workingSaid = "Saving audio") {
                Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(if (saved != null) "Saving audio" else "Save audio")
            }
        }
    }
}

// ---------- queue tab ----------

fun LazyListScope.queueTab(
    queue: List<String>, videos: List<SavedVideo>, nowId: String?, onOpenVideo: (String) -> Unit, onClear: () -> Unit, onRemove: (String) -> Unit, onMore: (String) -> Unit,
    onShuffle: () -> Unit = {}, onSave: () -> Unit = {},
    /** Plays the first video waiting, now. */
    onPlay: () -> Unit = {},
    /** Moves a waiting video up to play next. With it, a row swipes right for Play next and left for Remove. */
    onPlayNext: ((String) -> Unit)? = null,
) {
    val now = nowId?.let { id -> videos.firstOrNull { it.meta.id == id } }
    if (now != null) {
        item("q-now") { GroupLabel("Playing now", Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)) }
        // No button of its own: saving shows as a ring on the picture's corner, not as "Saving 45%".
        item("q-now-row") { QueueRow(now, onClick = { onOpenVideo(now.meta.id) }, onLongClick = { onMore(now.meta.id) }, savingOnThumb = true) }
    }
    // Only what can be shown: an id no longer in the library has no row, and is not counted.
    val byId = videos.associateBy { it.meta.id }
    val rows = queue.mapNotNull { byId[it] }
    // An empty queue is only its empty state, as in ObsiRead: an "Up next" label over nothing says nothing.
    if (rows.isNotEmpty() || now != null) item("q-label") {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // How many, and how long they play together.
            val total = rows.sumOf { (it.meta.durationSec - it.positionSec.toInt()).coerceAtLeast(0) }.toDouble()
            GroupLabel(if (rows.isEmpty()) "Up next" else listOfNotNull("Up next", "${rows.size}", RowLines.length(total)).joinToString(" \u00b7 "), Modifier.weight(1f))
            // Nothing playing: one tap starts the queue.
            if (rows.isNotEmpty() && now == null) RowAction("Play", onPlay)
            if (rows.isNotEmpty()) {
                androidx.compose.foundation.layout.Box {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Queue options", tint = MaterialTheme.colorScheme.outline) }
                    DrawerMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (rows.size > 1) MenuItem(text = { Text("Shuffle") }, leadingIcon = { Icon(Icons.Rounded.Shuffle, null) }, onClick = { menu = false; onShuffle() })
                        MenuItem(text = { Text("Save as playlist") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) }, onClick = { menu = false; onSave() })
                        MenuItem(text = { Text("Clear the queue") }, leadingIcon = { Icon(Icons.Rounded.Close, null) }, onClick = { menu = false; onClear() })
                    }
                }
            }
        }
    }
    if (rows.isEmpty()) {
        item("q-empty") {
            EmptyState(
                androidx.compose.material.icons.Icons.Rounded.QueueMusic, "Nothing is waiting",
                "Hold a video and tap Play next. When a video ends, the next one starts.",
            )
        }
    }
    items(rows, key = { "q" + it.meta.id }) { v ->
        // Saving the audio shows as a ring round the row's own button (Remove), not as "Saving 45%".
        androidx.compose.foundation.layout.Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
            // Swipe right to play it next, left to take it off the queue. The X and the hold menu do the same.
            SwipeRow(
                start = onPlayNext?.let { go -> SwipeAction(QueueWords.next, Icons.AutoMirrored.Rounded.PlaylistPlay) { go(v.meta.id) } },
                end = SwipeAction("Remove", Icons.Rounded.Close) { onRemove(v.meta.id) },
            ) {
                QueueRow(v, onClick = { onOpenVideo(v.meta.id) }, onLongClick = { onMore(v.meta.id) }, savingOnTrailing = true, trailing = {
                    SavingRing(v.meta.id) {
                        IconButton(onClick = { onRemove(v.meta.id) }) { Icon(Icons.Rounded.Close, "Remove from queue", tint = MaterialTheme.colorScheme.outline) }
                    }
                })
            }
        }
    }
}

@Composable
fun QueueRow(
    v: SavedVideo, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}, picked: Boolean? = null,
    /** True when [trailing] shows saving as a ring ([MoreButton] with savingId, or [SavingRing]), so the row does not say "Saving" as well. */
    savingOnTrailing: Boolean = false,
    /** True for a row with no button of its own: saving shows as a small ring on the picture's corner. */
    savingOnThumb: Boolean = false,
) {
    val app = LocalApp.current
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            AsyncImage(
                model = v.meta.thumb, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.width(104.dp).androidxAspect().clip(RoundedCornerShape(Radius.thumb)),
            )
            if (savingOnThumb) ThumbSavingRing(v.meta.id, Modifier.align(Alignment.BottomEnd).padding(4.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(v.meta.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            // How long it plays (or how much is left), then who, so the queue's length reads at a glance.
            val time = if (v.done) null else RowLines.left(v.positionSec, v.meta.durationSec.toDouble()) ?: RowLines.length(v.meta.durationSec.toDouble())
            Text(
                RowLines.join(time, v.meta.author.takeIf { it.isNotBlank() }),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OfflineBadge(v.meta.id, showSaving = !savingOnTrailing && !savingOnThumb)
        }
        when (picked) {
            true -> Icon(Icons.Rounded.CheckCircle, "Picked", Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
            false -> Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.outline)
            null -> {}
        }
        trailing()
    }
}

/**
 * A row's own button with that video's audio being saved shown as a ring round it, in place of a "Saving 45%"
 * line in the row.
 */
@Composable
fun SavingRing(id: String, content: @Composable () -> Unit) {
    val app = LocalApp.current
    // Each ring reads only its own video, so one download does not redraw every row.
    val busy by remember(id) { app.audio.progress.map { it[id] }.distinctUntilChanged() }.collectAsState(app.audio.progress.value[id])
    val now = busy
    StateRing(
        visible = now != null, progress = now?.coerceAtLeast(0f),
        modifier = Modifier.semantics {
            if (now != null) stateDescription = if (now < 0f) "Saving audio" else "Saving audio, ${(now * 100).toInt()}%"
        },
    ) { content() }
}

/** For a row with no button: the audio being saved, as a small ring on a dark dot in the picture's corner. */
@Composable
private fun ThumbSavingRing(id: String, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val busy by remember(id) { app.audio.progress.map { it[id] }.distinctUntilChanged() }.collectAsState(app.audio.progress.value[id])
    val now = busy
    androidx.compose.animation.AnimatedVisibility(
        visible = now != null, modifier = modifier,
        enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(),
    ) {
        Box(
            Modifier.size(24.dp)
                .background(androidx.compose.ui.graphics.Color(0x99000000), androidx.compose.foundation.shape.CircleShape)
                .semantics { stateDescription = if ((now ?: -1f) < 0f) "Saving audio" else "Saving audio, ${((now ?: 0f) * 100).toInt()}%" },
            contentAlignment = Alignment.Center,
        ) {
            StateRing(visible = true, progress = now?.coerceAtLeast(0f), color = androidx.compose.ui.graphics.Color.White, diameter = 18.dp) {}
        }
    }
}

/** Used by the settings search and the home screen to describe the sort in words. */
fun AppSettings.sortLabel() = LibrarySorts.firstOrNull { it.first == librarySort }?.second ?: "Recent"

/** A small, plain mark on a video you finished. */
@Composable
fun DoneBadge() {
    val tone = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(14.dp), tint = tone)
        Text("Done", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium, color = tone)
    }
}

/**
 * A small, plain line that says where a video's audio stands: on the phone, saving, or failed.
 * [showSaving] false leaves saving out, for a row whose ⋮ shows it as a ring ([MoreButton] with savingId).
 */
@Composable
fun OfflineBadge(id: String, showSaving: Boolean = true) {
    val app = LocalApp.current
    // Each badge reads only its own video, so one download does not redraw every row.
    val isSaved by remember(id) { app.audio.saved.map { id in it }.distinctUntilChanged() }.collectAsState(id in app.audio.saved.value)
    val busy by remember(id) { app.audio.progress.map { it[id] }.distinctUntilChanged() }.collectAsState(app.audio.progress.value[id])
    val isFailed by remember(id) { app.audio.failed.map { id in it }.distinctUntilChanged() }.collectAsState(id in app.audio.failed.value)
    val scheme = MaterialTheme.colorScheme
    val (icon, text, color) = when {
        busy != null && !showSaving -> return
        busy != null -> Triple(Icons.Rounded.Download, if (busy!! < 0f) "Saving…" else "Saving ${(busy!! * 100).toInt()}%", scheme.primary)
        // On the phone is a fact, not news: quiet grey. Only saving and a failure get colour.
        isSaved -> Triple(Icons.Rounded.DownloadDone, "Offline", scheme.onSurfaceVariant)
        isFailed -> Triple(Icons.Rounded.ErrorOutline, "Save failed", scheme.error)
        else -> return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, Modifier.size(14.dp), tint = color)
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

/**
 * Opens the note for this video in Obsidian. Uses where the last clip went,
 * and falls back to finding the note by its source link in the vault index.
 * Returns false, after telling the user why, when there is nothing to open.
 */
private fun videoNote(application: app.marginalia.MarginaliaApp, v: SavedVideo): Pair<String, String>? {
    val s = application.settings.value
    val vault = v.noteVault.ifBlank { s.vault }
    if (v.notePath.isNotBlank() && vault.isNotBlank()) return vault to v.notePath
    val key = s.linkedVault(s.vault) ?: return null
    val ref = application.vaults.indexes.value[key]?.noteForSource(v.meta.url) ?: return null
    return key to ref.path
}

fun openVideoNote(ctx: android.content.Context, application: app.marginalia.MarginaliaApp, v: SavedVideo): Boolean {
    val found = videoNote(application, v)
    if (found == null) {
        android.widget.Toast.makeText(ctx, "No note yet. Clip this video first.", android.widget.Toast.LENGTH_SHORT).show()
        return false
    }
    val (vault, path) = found
    val ok = Sender.openNote(ctx, vault, path)
    if (!ok) android.widget.Toast.makeText(ctx, "Obsidian is not installed.", android.widget.Toast.LENGTH_SHORT).show()
    return ok
}


/** Fix a wrong word in the transcript, in a sheet. Empty takes the words out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditWordsDialog(words: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(words, androidx.compose.ui.text.TextRange(0, words.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    androidx.compose.runtime.LaunchedEffect(Unit) { sheet.awaitOpen(); runCatching { focus.requestFocus() } }
    SmoothSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetHeader("Fix the words", subtitle = "Leave it empty to take the words out")
            ObsiField(
                value = text, onValueChange = { text = it }, label = "Words",
                modifier = Modifier.focusRequester(focus), singleLine = false, maxLines = 4,
            )
            PillButton("Save", { onSave(text.text) }, enabled = text.text.trim() != words.trim())
        }
    }
}

/** What happens to a video when its playlist is deleted. */
enum class PlaylistGone { Keep, ToLibrary, ToQueue, Remove }

/**
 * A video lives only in an imported playlist until you use it. When that playlist goes, a video you used or
 * keep in another playlist moves to the library, one still queued stays for the queue, and the rest go.
 * A video that is in the library already is left alone.
 */
fun whenPlaylistGoes(v: SavedVideo, playlistId: String, inAnotherPlaylist: Boolean, queued: Boolean): PlaylistGone = when {
    v.playlistId != playlistId -> PlaylistGone.Keep
    v.used || inAnotherPlaylist -> PlaylistGone.ToLibrary
    queued -> PlaylistGone.ToQueue
    else -> PlaylistGone.Remove
}
