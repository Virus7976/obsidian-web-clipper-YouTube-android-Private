package app.marginalia.ui

import androidx.compose.foundation.layout.width
import app.obsi.core.ui.makePrivateNow
import app.obsi.core.lock.PrivateMarks
import app.obsi.core.lock.PrivateMark
import app.marginalia.data.SavedVideo
import app.marginalia.data.libraryIds
import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marginalia.data.ChannelSource
import app.marginalia.MarginaliaApp
import app.marginalia.data.ChannelVideo
import app.marginalia.data.YtPlaylist
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** What a Shorts, Live or Playlists tab has loaded so far. */
private class TabLoad(
    val videos: List<ChannelVideo> = emptyList(),
    val playlists: List<YtPlaylist> = emptyList(),
    val next: org.schabi.newpipe.extractor.Page? = null,
    val done: Boolean = false,
    val error: Boolean = false,
)

/** The Shorts, Live and Playlists tabs of channels opened lately. Only touched on the main thread. */
private val tabCache = object : LinkedHashMap<String, Map<String, TabLoad>>(8, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, TabLoad>>?) = size > 8
}

/**
 * A channel's page, laid out like YouTube's: banner, picture, name, Follow, then tabs for
 * Videos, Shorts, Live and Playlists. Tap a video to read it, or a playlist to open it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChannelScreen(url: String, onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // A small "Added to queue" or "Playing next" with Undo.
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    QueueAddedHost(app.queue, snackbar)
    val subs by app.subscriptions.all.collectAsState()
    val library by app.library.videos.collectAsState()
    // Back from a video on this channel: the page as it was, however long the video took. A channel
    // opened fresh after a quarter of an hour is fetched again.
    var shownBefore by rememberSaveable(url) { mutableStateOf(false) }
    val cached = remember(url) { app.channelPages[url]?.takeIf { shownBefore || System.currentTimeMillis() - it.at < 15 * 60_000L } }
    var opened by remember(url) { mutableStateOf(cached?.opened) }
    var videos by remember(url) { mutableStateOf(cached?.videos.orEmpty()) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var more by remember(url) { mutableStateOf(cached?.more ?: false) }
    var loadingMore by remember(url) { mutableStateOf(false) }
    var query by rememberSaveable(url) { mutableStateOf("") }
    var searchOpen by rememberSaveable(url) { mutableStateOf(false) }
    var aboutOpen by rememberSaveable(url) { mutableStateOf(false) }
    var tabIx by rememberSaveable(url) { mutableStateOf(0) }
    var sort by rememberSaveable(url) { mutableStateOf("date") }
    var down by rememberSaveable(url) { mutableStateOf(true) }
    var filter by rememberSaveable(url) { mutableStateOf(WatchFilter.ALL) }
    val tabLoads = remember(url) { mutableStateMapOf<String, TabLoad>().apply { if (cached != null) tabCache[url]?.let { putAll(it) } } }
    // Shorts, Live and Playlists keep what they loaded too. A tab that failed is asked again next time.
    androidx.compose.runtime.DisposableEffect(url) {
        onDispose { tabCache[url] = tabLoads.filterValues { !it.error }.toMap() }
    }
    var actionsFor by remember { mutableStateOf<String?>(null) }
    var actionsMeta by remember { mutableStateOf<app.marginalia.data.VideoMeta?>(null) }
    /** Null when not picking. Otherwise the videos picked so far, in the order picked. */
    var picked by remember(url) { mutableStateOf<List<String>?>(null) }
    var saving by remember(url) { mutableStateOf<List<app.marginalia.data.VideoMeta>?>(null) }
    /** Bumped by Try again, to open the channel once more. */
    var attempt by remember(url) { mutableStateOf(0) }
    /** The next page of videos failed: the list keeps its place and offers Try again. */
    var moreFailed by remember(url) { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = picked != null) { picked = null }

    LaunchedEffect(opened) { if (opened != null) shownBefore = true }
    LaunchedEffect(url, attempt) {
        if (cached != null || opened != null) return@LaunchedEffect
        runCatching { ChannelSource.open(app.youtube, url) }
            .onSuccess {
                opened = it; videos = it.videos; more = it.cursor.next != null
                app.channelPages[url] = MarginaliaApp.ChannelPage(it, videos, more, System.currentTimeMillis())
            }
            .onFailure { error = "Could not open that channel. Check your connection." }
    }

    var actionsStep by remember { mutableStateOf<String?>(null) }
    actionsFor?.let { id -> VideoActionsSheet(id, pending = actionsMeta, onSelect = { picked = listOf(id) }, startStep = actionsStep, onDismiss = { actionsFor = null; actionsStep = null }) }
    // A hold on a video row: the same menu as in the library, out of the row. One row's menu at a time.
    var holdId by remember { mutableStateOf<String?>(null) }
    var holdOpen by remember { mutableStateOf(false) }
    val queueOne: (String) -> Unit = { id ->
        scope.launch {
            if (app.holdForQueue(id)) app.queue.add(id)
            else android.widget.Toast.makeText(ctx, "Could not reach YouTube. Try again.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val inLibrary = remember(library) { libraryIds(library) }
    val watched = remember(library) { library.filter { it.done }.map { it.meta.id }.toSet() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val o = opened
    val tabs = o?.tabs.orEmpty()
    val tab = tabs.getOrNull(tabIx - 1)
    /** Videos from every tab, so picking works on any of them. */
    val allVideos = videos + tabLoads.values.flatMap { it.videos }

    fun loadTab(t: ChannelSource.Tab) {
        val o2 = opened ?: return
        val have = tabLoads[t.kind]
        scope.launch {
            runCatching { ChannelSource.tab(app.youtube, o2.channel, t, have?.next) }
                .onSuccess { p ->
                    tabLoads[t.kind] = TabLoad(
                        (have?.videos.orEmpty() + p.videos).distinctBy { it.meta.id },
                        (have?.playlists.orEmpty() + p.playlists).distinctBy { it.id },
                        p.next, done = p.next == null || (p.videos.isEmpty() && p.playlists.isEmpty()),
                    )
                }
                .onFailure { tabLoads[t.kind] = TabLoad(have?.videos.orEmpty(), have?.playlists.orEmpty(), null, done = true, error = true) }
        }
    }
    LaunchedEffect(tab?.kind) { if (tab != null && tabLoads[tab.kind] == null) loadTab(tab) }

    val pickToggle: (String) -> Unit = { id -> picked = (picked ?: emptyList()).let { p -> if (id in p) p - id else p + id } }
    val openOrPick: (String) -> Unit = { id -> if (picked != null) pickToggle(id) else nav.openVideo(id) }
    // Hold opens the video's actions, like everywhere; Select in there starts picking several.
    val holdOn: (ChannelVideo) -> Unit = { v -> if (picked != null) pickToggle(v.meta.id) else { actionsMeta = v.meta; actionsFor = v.meta.id } }
    // A row opens its menu out of itself; a Short tile, too small for that, keeps the sheet.
    val holdRow: (ChannelVideo) -> Unit = { v -> if (picked != null) pickToggle(v.meta.id) else { holdId = v.meta.id; holdOpen = true } }
    val holdMenu: @Composable (ChannelVideo) -> Unit = { v ->
        if (holdId == v.meta.id) VideoHoldMenu(
            v.meta.id, holdOpen, onDismiss = { holdOpen = false }, onOpen = { nav.openVideo(it) },
            onSheet = { step -> actionsMeta = v.meta; actionsStep = step; actionsFor = v.meta.id },
            onSelect = { picked = listOf(v.meta.id) },
            notice = { said, undo -> scope.undoNotice(snackbar, said, undo) },
            pending = v.meta,
        )
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 40.dp,
            ),
        ) {
            item("bar") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Spacer(Modifier.weight(1f))
                    if (o != null) IconButton(onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) query = ""
                        tabIx = 0
                    }) { Icon(Icons.Rounded.Search, "Search this channel") }
                }
            }
            if (o != null) {
                if (o.banner.isNotBlank()) item("banner") {
                    AsyncImage(
                        o.banner, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().aspectRatio(6.2f).clip(RoundedCornerShape(14.dp)),
                    )
                }
                item("head") {
                    val following = subs.any { it.url == o.channel.url }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(o.channel.avatar, 88)
                            Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        o.channel.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                    if (o.verified) Icon(
                                        Icons.Rounded.Verified, "Verified", Modifier.padding(start = 6.dp).size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (o.handle.isNotBlank()) Text(o.handle, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (o.subscribers > 0) Text(
                                    "${compactCount(o.subscribers)} subscribers",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (o.description.isNotBlank()) Text(
                            o.description.trim(),
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { aboutOpen = !aboutOpen },
                            maxLines = if (aboutOpen) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // One wide button, like YouTube's Subscribe.
                        if (following) PillButton("Following", { app.subscriptions.remove(o.channel.url); app.feed.forget(o.channel.url) }, tone = PillTone.Quiet)
                        else PillButton("Follow", { app.subscriptions.add(o.channel); app.feed.refresh(force = true) })
                        // A followed channel can be private: it leaves your channels and the feed.
                        val privateNow = PrivateMark.keyOf("channel", o.channel.url) in PrivateMarks.hidden.collectAsState().value
                        if (following && !privateNow) androidx.compose.material3.TextButton(onClick = { makePrivateNow(ctx, "channel", o.channel.url) }) {
                            Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Make private")
                        }
                    }
                }
                // The tabs stay at the top while the list scrolls under them.
                stickyHeader("tabs") {
                    SecondaryScrollableTabRow(
                        selectedTabIndex = tabIx, edgePadding = 8.dp,
                        containerColor = MaterialTheme.colorScheme.background,
                    ) {
                        (listOf("Videos") + tabs.map { it.label }).forEachIndexed { i, label ->
                            Tab(
                                selected = i == tabIx, onClick = { tabIx = i; if (i != 0) { searchOpen = false; query = "" } },
                                text = { Text(label, fontWeight = if (i == tabIx) FontWeight.SemiBold else FontWeight.Normal) },
                            )
                        }
                    }
                }
                if (tab == null) {
                    if (searchOpen) item("search") { SearchField(query, { query = it }, "Search this channel") }
                    val found = if (query.isBlank()) videos else videos.filter { matchesQuery(query, it.meta.title) }
                    val shown = found.arranged(VIDEO_SORTS, sort, down, filter, watched, inLibrary)
                    if (videos.isNotEmpty()) item("tools") {
                        VideoTools(
                            found, watched, inLibrary, filter, { filter = it },
                            VIDEO_SORTS, sort, down, { s, d -> sort = s; down = d },
                        )
                    }
                    val arrangedNow = filter != WatchFilter.ALL || sort != "date" || !down
                    if (arrangedNow && more) item("partial") {
                        Text(
                            "Sorted from the ${videos.size} videos loaded so far. More load as you scroll.",
                            Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (shown.isNotEmpty()) item("play") {
                        val toPlay = if (filter == WatchFilter.ALL) app.unwatched(shown.map { it.meta }) else shown.map { it.meta }
                        PlayAllRow(
                            if (toPlay.isEmpty()) null else if (toPlay.size == shown.size) "Play all" else "Play ${toPlay.size} unwatched",
                            onPlay = { app.playAll(toPlay)?.let { nav.openVideo(it) } },
                        )
                    }
                    if (query.isNotBlank() && more) item("searching") {
                        Text(
                            "Looking through the rest of the channel…", Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(shown, key = { "cv" + it.meta.id }) { v ->
                        Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) { ChannelVideoRow(
                            v, showChannel = false, saved = v.meta.id in inLibrary,
                            onOptions = { actionsMeta = v.meta; actionsFor = v.meta.id },
                            onQueue = { queueOne(v.meta.id) },
                            onLongClick = { holdRow(v) },
                            picked = picked?.let { v.meta.id in it },
                        ) { openOrPick(v.meta.id) }; holdMenu(v) }
                    }
                    if (shown.isEmpty() && !more) item("none") {
                        Text(if (found.isNotEmpty()) "No video matches this filter." else if (query.isBlank()) "No videos found on this channel." else "No video matches \"$query\".", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (more && moreFailed) item("more-failed") {
                        ListRow("Could not load the rest", subtitle = "Check your connection.", trailing = { RowAction("Try again", { moreFailed = false }) })
                    } else if (more) item("more") {
                        // Reaching the end of the list asks for the next page.
                        LaunchedEffect(videos.size) {
                            if (!loadingMore) {
                                loadingMore = true
                                runCatching { ChannelSource.more(app.youtube, o.channel, o.cursor) }
                                    .onSuccess { next ->
                                        videos = (videos + next).distinctBy { it.meta.id }
                                        more = o.cursor.next != null && next.isNotEmpty()
                                        app.channelPages[url]?.let { it.videos = videos; it.more = more }
                                    }
                                    // Offline: keep the place in the list, so Try again carries on from it.
                                    .onFailure { moreFailed = true }
                                loadingMore = false
                            }
                        }
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                } else {
                    val load = tabLoads[tab.kind]
                    when (tab.kind) {
                        org.schabi.newpipe.extractor.channel.tabs.ChannelTabs.PLAYLISTS ->
                            items(load?.playlists.orEmpty(), key = { "pl" + it.id }) { p -> PlaylistRow(p, showAuthor = false) { nav.openPlaylist(p.id) } }
                        org.schabi.newpipe.extractor.channel.tabs.ChannelTabs.SHORTS -> {
                            val rows = load?.videos.orEmpty().chunked(3)
                            items(rows.size, key = { "sr$it" }) { r ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rows[r].forEach { v ->
                                        ShortTile(v, Modifier.weight(1f), picked?.let { v.meta.id in it }, onLongClick = { holdOn(v) }) { openOrPick(v.meta.id) }
                                    }
                                    repeat(3 - rows[r].size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                        else -> {
                            val list = load?.videos.orEmpty()
                            if (list.isNotEmpty()) item("tplay") {
                                val toPlay = app.unwatched(list.map { it.meta })
                                PlayAllRow(
                                    if (toPlay.isEmpty()) null else if (toPlay.size == list.size) "Play all" else "Play ${toPlay.size} unwatched",
                                    onPlay = { app.playAll(toPlay)?.let { nav.openVideo(it) } },
                                )
                            }
                            items(list, key = { "tv" + it.meta.id }) { v ->
                                Box { ChannelVideoRow(
                                    v, showChannel = false, saved = v.meta.id in inLibrary,
                                    onOptions = { actionsMeta = v.meta; actionsFor = v.meta.id },
                                    onLongClick = { holdRow(v) },
                                    picked = picked?.let { v.meta.id in it },
                                ) { openOrPick(v.meta.id) }; holdMenu(v) }
                            }
                        }
                    }
                    when {
                        load == null || (!load.done && load.next != null) -> item("tmore") {
                            if (load != null) LaunchedEffect(load.videos.size + load.playlists.size) { loadTab(tab) }
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                        }
                        load.error && load.videos.isEmpty() && load.playlists.isEmpty() -> item("terr") {
                            EmptyState(
                                Icons.Rounded.CloudOff, "Could not load this tab", "Check your connection.",
                                action = "Try again", onAction = { tabLoads.remove(tab.kind); loadTab(tab) },
                            )
                        }
                        load.videos.isEmpty() && load.playlists.isEmpty() -> item("tnone") {
                            Text("This channel has nothing here yet. Try another tab.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else item("wait") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    if (error != null) EmptyState(
                        Icons.Rounded.CloudOff, "Could not open this channel", "Check your connection.",
                        action = "Try again", onAction = { error = null; attempt++ },
                    ) else LoadingIndicator()
                }
            }
        }
        StatusBarScrim()
        val pickedMetas = { picked.orEmpty().mapNotNull { id -> allVideos.firstOrNull { it.meta.id == id }?.meta } }
        PickBar(
            picking = picked != null, count = picked?.size ?: 0,
            onCancel = { picked = null },
            onQueue = { app.queueAll(pickedMetas()); picked = null },
            onPlayNext = { app.queueAll(pickedMetas(), next = true); picked = null },
            onPlay = { val m = pickedMetas(); picked = null; app.playAll(m)?.let { nav.openVideo(it) } },
            modifier = Modifier.align(Alignment.TopCenter),
            // Select all takes every video on the tab you are looking at.
            onSelectAll = {
                val here = if (tab == null) videos.arranged(VIDEO_SORTS, sort, down, filter, watched, inLibrary) else tabLoads[tab.kind]?.videos.orEmpty()
                picked = (picked.orEmpty() + here.map { it.meta.id }).distinct()
            },
            onSave = { saving = pickedMetas() },
        )
        saving?.let { m -> SavePickedSheet(m, o?.channel?.name.orEmpty(), onDismiss = { saving = null; picked = null }) }
        androidx.compose.material3.SnackbarHost(
            snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
        ) { ObsiSnackbar(it) }
    }
}

/** One Short as a tall picture with its name on it, three to a row like YouTube's Shorts tab. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ShortTile(v: ChannelVideo, modifier: Modifier, picked: Boolean?, onLongClick: () -> Unit, onClick: () -> Unit) {
    Box(
        modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(onLongClick = onLongClick, onClick = onClick),
    ) {
        // Shorts have a tall picture of their own. The wide one is the fallback.
        AsyncImage(
            "https://i.ytimg.com/vi/${v.meta.id}/oardefault.jpg", null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            error = coil3.compose.rememberAsyncImagePainter(v.meta.thumb),
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Text(v.meta.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
        if (picked != null) Box(
            Modifier.matchParentSize().background(if (picked) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else Color(0x33000000)),
            contentAlignment = Alignment.Center,
        ) { if (picked) Icon(Icons.Rounded.Check, "Picked", Modifier.size(28.dp), tint = Color.White) }
    }
}
