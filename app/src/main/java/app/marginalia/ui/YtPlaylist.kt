package app.marginalia.ui

import app.marginalia.data.SavedVideo
import app.obsi.core.youtube.YouTubeAccount
import app.marginalia.data.libraryIds
import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.ui.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marginalia.data.ChannelVideo
import app.marginalia.data.PlaylistImport
import app.marginalia.data.YtPlaylist
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** A playlist's picture, with how many videos it has in the corner, like YouTube shows it. */
@Composable
fun PlaylistPicture(p: YtPlaylist, modifier: Modifier, small: Boolean = false) {
    Box(modifier) {
        AsyncImage(
            p.thumb.ifBlank { null }, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(if (small) 10.dp else 14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        Row(
            Modifier.align(Alignment.BottomEnd).padding(if (small) 4.dp else 6.dp).clip(RoundedCornerShape(6.dp))
                .background(Color(0xB3000000)).padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, Modifier.size(14.dp), tint = Color.White)
            if (p.count >= 0) Text(compactCount(p.count), style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}

/** One playlist in a list: picture on the left, name and size on the right. */
@Composable
fun PlaylistRow(p: YtPlaylist, showAuthor: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
        PlaylistPicture(p, Modifier.width(168.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val facts = listOfNotNull(p.author.takeIf { showAuthor && it.isNotBlank() }, p.count.takeIf { it >= 0 }?.let { videoCount(it.toInt()) })
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** YouTube playlists opened lately, as far as they had loaded. Only touched on the main thread. */
private object OpenPlaylists {
    class Page(val opened: PlaylistImport.Opened, val videos: List<ChannelVideo>, val next: PlaylistImport.Next?, val at: Long)

    private val pages = object : LinkedHashMap<String, Page>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Page>?) = size > 8
    }

    /** The playlist as it was. Older than a quarter of an hour counts only when [keepOld]: coming back to it. */
    fun get(id: String, keepOld: Boolean): Page? = pages[id]?.takeIf { keepOld || System.currentTimeMillis() - it.at < 15 * 60_000L }

    fun put(id: String, page: Page) { pages[id] = page }
}

/**
 * A YouTube playlist: its videos, Play all, Pick, and Save. Save makes it one of your own playlists,
 * so you can open it again later without YouTube.
 */
@Composable
fun YtPlaylistScreen(listId: String, onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val library by app.library.videos.collectAsState()
    val mine by app.playlists.all.collectAsState()
    // Back from a video in this playlist: what had loaded shows at once, at the same place, with no
    // spinner and no second trip to YouTube. A playlist opened fresh after a while is fetched again.
    var shownBefore by androidx.compose.runtime.saveable.rememberSaveable(listId) { mutableStateOf(false) }
    val cached = remember(listId) { OpenPlaylists.get(listId, keepOld = shownBefore) }
    var opened by remember(listId) { mutableStateOf(cached?.opened) }
    var videos by remember(listId) { mutableStateOf(cached?.videos.orEmpty()) }
    var next by remember(listId) { mutableStateOf(cached?.next) }
    var error by remember(listId) { mutableStateOf<String?>(null) }
    /** The error is one that signing in may fix: its button says Sign in instead of Try again. */
    var errorSignIn by remember(listId) { mutableStateOf(false) }
    // A new sign-in opens a playlist that failed once more: a private one is read as the account then.
    val signIns by app.account.signIns.collectAsState()
    var busy by remember(listId) { mutableStateOf(false) }
    var aboutOpen by remember(listId) { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<String?>(null) }
    var actionsMeta by remember { mutableStateOf<app.marginalia.data.VideoMeta?>(null) }
    var picked by remember(listId) { mutableStateOf<List<String>?>(null) }
    var saving by remember(listId) { mutableStateOf<List<app.marginalia.data.VideoMeta>?>(null) }
    var sort by androidx.compose.runtime.saveable.rememberSaveable(listId) { mutableStateOf("order") }
    var down by androidx.compose.runtime.saveable.rememberSaveable(listId) { mutableStateOf(false) }
    var filter by androidx.compose.runtime.saveable.rememberSaveable(listId) { mutableStateOf(WatchFilter.ALL) }
    var loading by remember(listId) { mutableStateOf(false) }
    /** Bumped by Try again, to open the playlist once more. */
    var attempt by remember(listId) { mutableStateOf(0) }
    /** The next page failed: the list keeps its place and offers Try again. */
    var moreFailed by remember(listId) { mutableStateOf(false) }
    var savingAll by remember(listId) { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = picked != null) { picked = null }
    fun toast(t: String) = android.widget.Toast.makeText(ctx, t, android.widget.Toast.LENGTH_SHORT).show()
    // A small "Added to queue" or "Playing next" with Undo.
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    QueueAddedHost(app.queue, snackbar)

    LaunchedEffect(listId, attempt, signIns) {
        if (opened != null) return@LaunchedEffect
        error = null
        val signedIn = app.account.signedIn
        runCatching { PlaylistImport.open(app.youtube, app.account, listId) }
            .onSuccess { opened = it; videos = it.videos; next = it.next }
            .onFailure { e ->
                // Started again (a new sign-in): the newer try says how it went.
                if (e is kotlinx.coroutines.CancellationException) throw e
                PlaylistImport.failure(signedIn, e).let { error = it.said; errorSignIn = it.signIn }
            }
    }
    // Every page that loads is kept for coming back.
    LaunchedEffect(opened, videos, next) {
        val o = opened ?: return@LaunchedEffect
        shownBefore = true
        OpenPlaylists.put(listId, OpenPlaylists.Page(o, videos, next, cached?.at ?: System.currentTimeMillis()))
    }
    actionsFor?.let { id -> VideoActionsSheet(id, pending = actionsMeta, onSelect = { picked = listOf(id) }, onDismiss = { actionsFor = null }) }
    val inLibrary = remember(library) { libraryIds(library) }
    val watched = remember(library) { library.filter { it.done }.map { it.meta.id }.toSet() }
    val shown = videos.arranged(PLAYLIST_SORTS, sort, down, filter, watched, inLibrary)
    val arrangedNow = filter != WatchFilter.ALL || sort != "order" || down

    fun loadMore() {
        val page = next ?: return
        if (loading || moreFailed) return
        loading = true
        scope.launch {
            runCatching { PlaylistImport.more(app.youtube, app.account, listId, page) }
                .onSuccess { m ->
                    val before = videos.size
                    videos = (videos + m.videos).distinctBy { it.meta.id }
                    // A YouTube Music mix repeats itself forever: a page with nothing new is the end.
                    next = m.next?.takeIf { videos.size > before }
                }
                // Offline: keep the place, so Try again carries on from it instead of the list quietly ending.
                .onFailure { moreFailed = true }
            loading = false
        }
    }
    // Sorting or filtering needs the whole playlist, so the rest loads at once.
    LaunchedEffect(arrangedNow, videos.size, loading) { if (arrangedNow && !loading) loadMore() }
    val saved = mine.any { it.id == "pl-$listId" }
    /** Saves the whole playlist as one of yours (again: brings it up to date). */
    fun saveAll() {
        if (savingAll) return
        savingAll = true
        scope.launch {
            val signedIn = app.account.signedIn
            runCatching { PlaylistImport.fetch(app.youtube, app.account, listId) }
                .onSuccess { app.savePlaylist(listId, it); toast(if (saved) "Updated your copy." else "Saved to your playlists.") }
                .onFailure { e -> toast(PlaylistImport.failure(signedIn, e).said) }
            savingAll = false
        }
    }

    /** Every video in the playlist, not just the pages loaded so far. */
    suspend fun everything(): List<app.marginalia.data.VideoMeta> =
        if (next == null) videos.map { it.meta } else PlaylistImport.fetch(app.youtube, app.account, listId).videos

    val pickToggle: (String) -> Unit = { id -> picked = (picked ?: emptyList()).let { p -> if (id in p) p - id else p + id } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 40.dp,
            ),
        ) {
            item("bar") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                }
            }
            val o = opened
            if (o == null) item("wait") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    if (error != null) EmptyState(
                        Icons.Rounded.CloudOff, "Could not open this playlist", error.orEmpty(),
                        action = if (errorSignIn) YouTubeAccount.SIGN_IN else "Try again",
                        onAction = { if (errorSignIn) app.account.openSignIn.value = true else { error = null; attempt++ } },
                    ) else LoadingIndicator()
                }
            } else {
                item("head") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AsyncImage(
                            o.thumb.ifBlank { videos.firstOrNull()?.meta?.thumb }, null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(18.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        )
                        Text(o.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (o.author.isNotBlank()) Text(
                            o.author,
                            if (o.authorUrl.isNotBlank()) Modifier.clip(RoundedCornerShape(8.dp)).clickable { nav.openChannel(o.authorUrl) }.padding(vertical = 2.dp) else Modifier,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            listOf("Playlist", if (o.count >= 0) videoCount(o.count.toInt()) else "").filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (o.description.isNotBlank()) Text(
                            o.description.trim(), Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { aboutOpen = !aboutOpen },
                            maxLines = if (aboutOpen) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item("save") {
                    GroupCard(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        if (saved) ListRow(
                            "Saved", subtitle = "In your playlists", icon = Icons.AutoMirrored.Rounded.PlaylistAddCheck,
                            value = if (savingAll) "Saving…" else null,
                            trailing = if (savingAll) null else ({ RowAction("Update", { saveAll() }) }),
                        ) else ListRow(
                            "Save playlist", icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            value = if (savingAll) "Saving…" else null, onClick = { saveAll() },
                        )
                    }
                }
                item("play") {
                    val toPlay = app.unwatched(shown.map { it.meta })
                    PlayAllRow(
                        if (shown.isEmpty()) null
                        else if (arrangedNow) "Play ${shown.size}"
                        else if (toPlay.size == shown.size || toPlay.isEmpty()) "Play all" else "Play ${toPlay.size} unwatched",
                        onPlay = {
                            // A sorted or filtered list plays just as it shows.
                            if (arrangedNow) app.playAll(shown.map { it.meta })?.let { nav.openVideo(it) }
                            else if (!busy) scope.launch {
                                busy = true
                                val all = runCatching { everything() }.getOrElse { videos.map { it.meta } }
                                busy = false
                                val left = app.unwatched(all)
                                app.playAll(left.ifEmpty { all })?.let { nav.openVideo(it) }
                            }
                        },
                    )
                }
                if (videos.isNotEmpty()) item("tools") {
                    VideoTools(
                        videos, watched, inLibrary, filter, { filter = it },
                        PLAYLIST_SORTS, sort, down, { s, d -> sort = s; down = d },
                    )
                }
                if (busy) item("busy") { Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                items(shown, key = { "yv" + it.meta.id }) { v ->
                    Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) { ChannelVideoRow(
                        v, showChannel = true, saved = v.meta.id in inLibrary,
                        onOptions = { actionsMeta = v.meta; actionsFor = v.meta.id },
                        // Hold opens the video's actions, like everywhere; Select in there starts picking several.
                        onLongClick = { if (picked != null) pickToggle(v.meta.id) else { actionsMeta = v.meta; actionsFor = v.meta.id } },
                        picked = picked?.let { v.meta.id in it },
                    ) { if (picked != null) pickToggle(v.meta.id) else nav.openVideo(v.meta.id) } }
                }
                if (shown.isEmpty() && next == null) item("none") {
                    Text(
                        if (videos.isEmpty()) "This playlist has no videos I can show." else "No video matches this filter.",
                        Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (next != null && moreFailed) item("more-failed") {
                    ListRow("Could not load the rest", subtitle = "Check your connection.", trailing = { RowAction("Try again", { moreFailed = false; loadMore() }) })
                } else if (next != null) {
                    item("more") {
                        LaunchedEffect(videos.size) { loadMore() }
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                }
            }
        }
        StatusBarScrim()
        val pickedMetas = { picked.orEmpty().mapNotNull { id -> videos.firstOrNull { it.meta.id == id }?.meta } }
        PickBar(
            picking = picked != null, count = picked?.size ?: 0,
            onCancel = { picked = null },
            onQueue = { app.queueAll(pickedMetas()); picked = null },
            onPlayNext = { app.queueAll(pickedMetas(), next = true); picked = null },
            onPlay = { val m = pickedMetas(); picked = null; app.playAll(m)?.let { nav.openVideo(it) } },
            modifier = Modifier.align(Alignment.TopCenter),
            onSelectAll = { picked = (picked.orEmpty() + shown.map { it.meta.id }).distinct() },
            onSave = { saving = pickedMetas() },
        )
        saving?.let { m -> SavePickedSheet(m, opened?.title.orEmpty(), onDismiss = { saving = null; picked = null }) }
        androidx.compose.material3.SnackbarHost(
            snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
        ) { ObsiSnackbar(it) }
    }
}
