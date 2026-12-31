package app.marginalia.ui

import app.marginalia.data.LikedList
import app.obsi.core.export.AnalysesHomeRow
import app.obsi.core.phone.Haptics
import app.obsi.core.ui.PrivateMovies
import app.obsi.core.ui.notPrivatePlaylists
import app.obsi.core.ui.notPrivate
import app.obsi.core.movie.Movies as ObsiMovies
import app.obsi.core.movie.MovieMarker
import app.obsi.core.movie.ReelLibrary
import androidx.compose.material.icons.rounded.Movie
import app.obsi.core.widget.WidgetActions

import app.obsi.core.ui.rememberOtherHits
import app.obsi.core.ui.rememberOthersDue
import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Add
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.obsi.core.data.Playlist
import app.obsi.core.data.PlaylistTree
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.TaskAlt
import app.marginalia.data.ChannelSource
import app.marginalia.data.PlaylistImport
import app.marginalia.data.SavedVideo
import app.marginalia.data.watchedTimes
import app.marginalia.data.VideoMeta
import app.marginalia.data.YouTube
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import app.obsi.core.lock.PrivateMark
import app.obsi.core.lock.PrivateMarks
import app.obsi.core.lock.PrivateLock

@Composable
fun HomeScreen(
    incoming: String?,
    onConsumed: () -> Unit,
    onOpen: (String) -> Unit,
    onSettings: () -> Unit,
) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by app.settings.state.collectAsState()
    // Private videos, playlists and channels show only in Settings › Private.
    val videos = app.library.videos.collectAsState().value.notPrivate("video") { it.meta.id }
    val libraryRead by app.library.loaded.collectAsState()
    val playedAtById = remember(videos) { videos.associate { it.meta.id to it.playedAt } }
    val movieList by ObsiMovies.store(ctx).movies.collectAsState()
    // Films kept in Reel: with any, the Movies row shows even before you mark a quote.
    val reelTitles by ReelLibrary.titles.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { ReelLibrary.load(ctx) }
    // Only which video plays. The position changes five times a second and must not redraw this list.
    val nowId by remember { app.player.state.map { it.videoId }.distinctUntilChanged() }.collectAsState(app.player.state.value.videoId)
    // Which videos have their audio on the phone, for the Offline filter.
    val savedAudio by app.audio.saved.collectAsState()

    var addOpen by remember { mutableStateOf(false) }
    /** The Add button, so the add sheet grows out of it. */
    val addOrigin = rememberSheetOrigin()
    var searchOpen by remember { mutableStateOf(false) }
    /** Words search opens with: the last search, after a hold on the search button. */
    var searchStart by remember { mutableStateOf("") }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var actionsMeta by remember { mutableStateOf<VideoMeta?>(null) }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var feedFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("all") }
    /** Null when not picking. Otherwise the feed videos picked so far, in the order picked. */
    var feedPicked by remember { mutableStateOf<List<String>?>(null) }
    var addInitial by remember { mutableStateOf<String?>(null) }
    val subs = app.subscriptions.all.collectAsState().value.notPrivate("channel") { it.url }
    val feedAll by app.feed.state.collectAsState()
    val feedItems = feedAll.items.notPrivate("channel") { it.channelUrl }.notPrivate("video") { it.meta.id }
    val feed = remember(feedAll, feedItems) { if (feedItems === feedAll.items) feedAll else feedAll.copy(items = feedItems) }
    val feedBusy by app.feed.busy.collectAsState()
    val feedFailed by app.feed.failed.collectAsState()
    val nav = LocalNav.current

    var tabRequest by remember { mutableStateOf<String?>(null) }
    var actionsFor by remember { mutableStateOf<String?>(null) }
    var actionsInPlaylist by remember { mutableStateOf(false) }
    /** The options sheet came from the feed, so it can hide the video there. */
    var actionsFromFeed by remember { mutableStateOf(false) }
    val plUi = rememberPlaylistsUi()
    /** Null when not picking videos inside the open playlist. Otherwise the videos picked. */
    var plVideosPicked by remember { mutableStateOf<List<String>?>(null) }
    /** Null when not picking library videos. Otherwise the videos picked. */
    var libPicked by remember { mutableStateOf<List<String>?>(null) }
    var openPlaylist by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var feedSaving by remember { mutableStateOf<List<app.marginalia.data.VideoMeta>?>(null) }
    // Picked videos waiting for a tag or a category to add to all of them, or for Remove to be said yes to.
    var tagPicked by remember { mutableStateOf<List<String>?>(null) }
    var categoryPicked by remember { mutableStateOf<List<String>?>(null) }
    var removePicked by remember { mutableStateOf<List<String>?>(null) }
    var filter by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = LibraryFilterSaver) { mutableStateOf(LibraryFilter()) }
    val playlists = app.playlists.all.collectAsState().value.notPrivatePlaylists()
    val queue by app.queue.ids.collectAsState()
    val reviewCards by app.reviews.cards.collectAsState()
    val othersDue = rememberOthersDue()
    val vocabWords by remember { Vocabulary.get(app) }.words.collectAsState()
    // Counted off the main thread: it reads every highlight, and the library changes often.
    val ownDue by produceState(0, videos, reviewCards, vocabWords, settings.reviewNewPerDay, settings.reviewMaxPerDay) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { app.reviews.todayCount(videos, vocabWords, settings.reviewNewPerDay, settings.reviewMaxPerDay) }.getOrDefault(value)
        }
    }
    val dueCount = ownDue + othersDue

    // The Continue widget's Add and Search buttons.
    val widgetAsk by WidgetActions.asked.collectAsState()
    LaunchedEffect(widgetAsk) {
        when (widgetAsk) {
            WidgetActions.ADD -> { addInitial = null; addOpen = true }
            WidgetActions.SEARCH -> searchOpen = true
            else -> return@LaunchedEffect
        }
        WidgetActions.asked.value = null
    }

    // A playlist link that came from the YouTube app opens the Add pop-up with it filled in.
    LaunchedEffect(incoming) {
        if (incoming != null) {
            addInitial = incoming
            addOpen = true
            onConsumed()
        }
    }

    val visibleTabs = visibleHomeTabs(settings)
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(visibleTabs.first()) }
    if (tab !in visibleTabs || tab == "review") tab = visibleTabs.first { it != "review" }
    tabRequest?.let { if (it in visibleTabs) tab = it; tabRequest = null }
    val showLibrary = tab == "library" || visibleTabs.size == 1
    val showFeed = tab == "feed"
    val showQueue = tab == "queue"
    LaunchedEffect(tab, subs.size) { if (tab == "feed") app.feed.refresh() }
    OnChanged(tab) { query = ""; page = null; feedPicked = null; plUi.picked = null; plVideosPicked = null; libPicked = null }
    OnChanged(openPlaylist.orEmpty()) { plVideosPicked = null }
    androidx.activity.compose.BackHandler(enabled = query.isNotEmpty() || page != null || openPlaylist != null || feedPicked != null || plUi.picked != null || plVideosPicked != null || libPicked != null) {
        when {
            feedPicked != null -> feedPicked = null
            libPicked != null -> libPicked = null
            plVideosPicked != null -> plVideosPicked = null
            plUi.picked != null -> plUi.picked = null
            query.isNotEmpty() -> query = ""
            openPlaylist != null -> openPlaylist = null
            page == "playlists" && plUi.up(playlists) -> Unit
            else -> page = null
        }
    }
    // A new search starts at the top, where the search box is, not wherever the list was scrolled to.
    // Going back to a tab puts you where you were in it, like the tabs in Apple's apps.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // "Remove animations": going back to the top jumps instead of gliding.
    val still = reduceMotion()
    val tabPlaces = androidx.compose.runtime.saveable.rememberSaveable(saver = TabPlaces.Saver) { TabPlaces() }
    var placeKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("$tab|$query") }
    LaunchedEffect(tab, query) {
        val oldTab = placeKey.substringBefore('|')
        val oldQuery = placeKey.substringAfter('|')
        // Back from another screen with the same tab and search: the list keeps its own saved place.
        if (oldTab == tab && oldQuery == query) return@LaunchedEffect
        placeKey = "$tab|$query"
        val back = tabPlaces[tab]
        if (oldTab != tab && query.isEmpty() && back != null) listState.scrollToItem(back.first, back.second)
        else listState.scrollToItem(0)
    }
    LaunchedEffect(tab) {
        val here = tab
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (i, o) ->
                // A page over the tab (Playlists) keeps its own place, for coming back to it out of a playlist.
                if (query.isEmpty() && openPlaylist == null) { if (page == null) tabPlaces[here] = i to o else tabPlaces["page:$page"] = i to o }
            }
    }
    // Each playlist keeps its own place: open it again and you are where you left it; back out and the library
    // is where it was. Kept with the tabs' places, under "pl:" and the playlist's id.
    var playlistPlaceKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(openPlaylist.orEmpty()) }
    LaunchedEffect(openPlaylist) {
        val now = openPlaylist.orEmpty()
        if (playlistPlaceKey != now) {
            playlistPlaceKey = now
            if (query.isEmpty()) {
                val back = when {
                    now.isNotEmpty() -> tabPlaces["pl:$now"]
                    page != null -> tabPlaces["page:$page"]
                    else -> tabPlaces[tab]
                }
                listState.scrollToItem(back?.first ?: 0, back?.second ?: 0)
            }
        }
        if (now.isEmpty()) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (i, o) -> if (query.isEmpty() && openPlaylist == now) tabPlaces["pl:$now"] = i to o }
    }
    var refreshing by remember { mutableStateOf(false) }
    val pullState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    // Every way of marking a video lands here, so each one can be undone the same way.
    fun toggleDone(id: String) { app.toggleDone(id) }
    // While search is open its own notice line offers the Undo: this one is under the sheet.
    DoneUndoHost(snackbar, on = !searchOpen)
    // A hold on a library row: a menu out of that row (VideoHoldMenu). One row's menu at a time.
    var holdId by remember { mutableStateOf<String?>(null) }
    var holdOpen by remember { mutableStateOf(false) }
    var actionsStep by remember { mutableStateOf<String?>(null) }
    // The same video can be in two lists at once (Pick up and the library), so the key carries the list too.
    // A hold opens the video's full sheet at once, the same as ⋮: a small menu in front of it only added a step,
    // and its closing could eat the first tap on the sheet.
    fun holdIn(@Suppress("UNUSED_PARAMETER") list: String): (String) -> Unit = { actionsInPlaylist = false; actionsStep = null; actionsFor = it }
    val holdMenu: @Composable (String, String) -> Unit = { list, id ->
        if (holdId == list + ":" + id) VideoHoldMenu(
            id, holdOpen, onDismiss = { holdOpen = false }, onOpen = onOpen,
            onSheet = { step -> actionsInPlaylist = false; actionsStep = step; actionsFor = id },
            onSelect = if (openPlaylist == null && videos.any { it.meta.id == id && it.inLibrary }) ({ page = "videos"; libPicked = listOf(id) }) else null,
            notice = { said, undo -> scope.undoNotice(snackbar, said, undo) },
        )
    }
    /** Hides a feed video, with Undo. From its menu or a swipe. */
    fun hideFromFeed(id: String) {
        app.feed.hide(id)
        scope.undoNotice(snackbar, "Hidden from the feed") { app.feed.unhide(id) }
    }
    // A small "Added to queue" or "Playing next" with Undo, from anywhere on this screen.
    QueueAddedHost(app.queue, snackbar)
    // "You were signed out of YouTube", the offer to send likes saved while signed out: with Sign in or Send.
    AccountNotices(snackbar)
    val likesNow by app.likes.state.collectAsState()
    val likedCount = remember(likesNow) { LikedList.liked(likesNow.items).size }
    val signedIn = app.account.state.collectAsState().value.signedIn

    Box(Modifier.fillMaxSize()) {
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                settings.vaultFolders.keys.forEach { app.vaults.refresh(it, force = true) }
                app.updates.check()
                app.feed.refresh(force = true)
                scope.launch { kotlinx.coroutines.delay(900); refreshing = false }
            },
            state = pullState,
            indicator = { PixelIndicator(pullState, refreshing, settings.pixelChar) },
        ) {
        // Changing tab: the new page fades in and slides a little from the side of the tab you came from.
        val tabIndex = visibleTabs.indexOf(tab).coerceAtLeast(0)
        // The new page starts hidden in the very frame the tab changes, so the old value never flashes it in.
        val lastTab = remember { intArrayOf(tabIndex) }
        val tabWay = remember(tabIndex) { if (tabIndex >= lastTab[0]) 1 else -1 }
        val tabIn = remember(tabIndex) { androidx.compose.animation.core.Animatable(if (tabIndex == lastTab[0]) 1f else 0f) }
        LaunchedEffect(tabIndex) {
            lastTab[0] = tabIndex
            tabIn.animateTo(1f, androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.9f, 0.1f, 1f)))
        }
        // Worked out again only when what they come from changes, not on every redraw of the screen. A big
        // library made each redraw (a tap, a scroll past a header) filter and sort every video again.
        val libraryVideos = remember(videos) { videos.filter { it.playlistId.isEmpty() } }
        val videoById = remember(videos) { videos.associateBy { it.meta.id } }
        // What is playing now is in the bar at the bottom already.
        val resumeAll = remember(libraryVideos, nowId) {
            libraryVideos.filter { !it.done && it.positionSec > 5 && it.resumeSec > 0.0 && it.meta.id != nowId }.sortedByDescending { maxOf(it.playedAt, it.updatedAt) }
        }
        val pinned = remember(libraryVideos) { libraryVideos.filter { it.pinned } }
        val shownAll = remember(libraryVideos, query, filter, savedAudio, settings.hideDone, settings.librarySort, settings.librarySortReversed, page) {
            val everything = query.isNotBlank() || filter.active
            val allVideos = page == "videos"
            libraryVideos.filter { (everything || allVideos || !it.pinned) && (!settings.hideDone || !it.done) && filter.matches(it, savedAudio) && it.matchesQuery(query) }.sortedBy(settings.librarySort, settings.librarySortReversed)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = tabIn.value
                translationX = (1f - tabIn.value) * tabWay * 28.dp.toPx()
            },
            state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp,
                bottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding() + if (visibleTabs.size > 1) 160.dp else if (nowId != null) 140.dp else 100.dp,
            ),
        ) {
            // The page's name, large, like a title in Apple's apps. The tabs that change it are at the bottom.
            // An inner page (Playlists, one playlist, Pinned) has its own title row, so this one steps aside:
            // two titles stacked on top of each other look cluttered.
            val innerPage = showLibrary && (page != null || (openPlaylist != null && playlists.any { it.id == openPlaylist }))
            if (!innerPage) item("head") {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (visibleTabs.size > 1) HomeTabs.getValue(tab.takeIf { it in visibleTabs } ?: visibleTabs.first()) else "ObsiTube",
                        // Double tap the page's name to glide back to the top, like tapping the tab you are on.
                        Modifier.weight(1f).doubleTapTo("Back to the top") { scope.launch { listState.glideToTop(still) } },
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                        maxLines = 1,
                    )
                    // Small round buttons, like Apple's. Search sits by the tabs when there are tabs.
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(end = 12.dp)) {
                        // Hold Add to paste and go: a link on the clipboard opens straight away. Nothing to paste: the plain Add.
                        Box(Modifier.sheetOrigin(addOrigin)) {
                            RoundButton(Icons.Rounded.Add, "Add a video", onLongClickLabel = "Paste and go", onLongClick = {
                                addInitial = readClip(ctx)?.takeIf { ChannelSource.firstUrl(it) != null }
                                addOpen = true
                            }) { addInitial = null; addOpen = true }
                        }
                        if (visibleTabs.size <= 1) RoundButton(Icons.Rounded.Search, "Search everything", onLongClick = { searchStart = settings.recentSearches.firstOrNull().orEmpty(); searchOpen = true }, onLongClickLabel = "Search again") { searchStart = ""; searchOpen = true }
                        // A ring while an update downloads, a dot when one is out or ready to install. Otherwise a ring
                        // while a long job runs, like linking past items: the update ring wins. The update sheet grows out of it.
                        val mark = rememberUpdateMark()
                        val jobsMark = rememberJobsMark()
                        val jobRing = !mark.ring && jobsMark.ring
                        Box(Modifier.sheetOrigin(UpdateSheetOrigin)) {
                            RoundButton(
                                Icons.Rounded.Settings, if (jobRing) "Settings. ${jobsMark.said}" else "Settings",
                                progress = if (jobRing) jobsMark.progress else mark.progress, ring = mark.ring || jobsMark.ring,
                                badge = mark.badge, onClick = onSettings,
                            )
                        }
                    }
                }
            }

            val inPlaylist = showLibrary && openPlaylist != null && playlists.any { it.id == openPlaylist }
            val searching = query.isNotBlank()
            val browsing = showLibrary && !inPlaylist && !searching && page == null
            val onMoreVideo: (String) -> Unit = { actionsInPlaylist = false; actionsFor = it }
            val rowPad = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)

            // First the thing you most likely came back for. One list, one shape: three rows you can scan, and the rest behind See all.
            if (browsing && resumeAll.isNotEmpty()) {
                item("resume-label") { SectionHeader("Watching now", resumeAll.size, limit = 3) { page = "resume" } }
                items(resumeAll.take(3), key = { "r" + it.meta.id }) { v ->
                    androidx.compose.foundation.layout.Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                        // The same swipes as every video row: right for done, left to pin.
                        SwipeDone(v.done, { toggleDone(v.meta.id) }, v.pinned, { app.library.edit(v.meta.id) { it.copy(pinned = !it.pinned) } }) { ContinueRow(v, onMoreVideo, ::toggleDone, onHold = holdIn("r")) { onOpen(v.meta.id) } }
                        holdMenu("r", v.meta.id)
                    }
                }
            }

            // Movies right under it while a film plays or once you have quotes (see HomeMovies.kt).
            if (browsing) homeMovies(movieList)

            // The search icon covers everything you saved. A box here is only for a long list of this one kind.
            val listSize = when {
                showFeed -> feed.items.size
                showQueue -> queue.size
                inPlaylist -> playlists.firstOrNull { it.id == openPlaylist }?.videoIds?.size ?: 0
                page == "playlists" -> PlaylistTree.children(playlists, plUi.folder).size
                page == "resume" -> resumeAll.size
                page == "pinned" -> pinned.size
                else -> 0
            }
            if (listSize >= 8 || query.isNotEmpty()) item("search") {
                SearchField(
                    query, { query = it },
                    when {
                        showFeed -> "Search the feed"
                        showQueue -> "Search the queue"
                        openPlaylist != null -> "Search this playlist"
                        page == "playlists" -> "Search all playlists"
                        else -> "Search this list"
                    },
                )
            }

            if (showFeed) feedTab(
                query = query,
                subs = subs, feed = feed, busy = feedBusy, library = videos, failed = feedFailed,
                filter = feedFilter, onFilter = { feedFilter = it },
                onOptions = { id -> actionsInPlaylist = false; actionsFromFeed = true; actionsMeta = feed.items.firstOrNull { it.meta.id == id }?.meta; actionsFor = id },
                onQueue = { id -> scope.launch {
                    if (app.holdForQueue(id)) app.queue.add(id)
                    else android.widget.Toast.makeText(ctx, "Could not reach YouTube. Try again.", android.widget.Toast.LENGTH_SHORT).show()
                } },
                onOpenVideo = onOpen, onOpenChannel = nav.openChannel,
                onFind = { addInitial = null; addOpen = true },
                onHide = { id -> hideFromFeed(id) },
                onRefresh = { app.feed.refresh(force = true) },
                picked = feedPicked?.toSet(),
                onPick = { id -> feedPicked = feedPicked?.let { if (id in it) it - id else it + id } },
                onStartPick = { feedPicked = emptyList() },
                onPlayAll = { list -> app.playAll(list)?.let(onOpen) },
                unwatched = { app.unwatched(it) },
                // A hold opens the same menu as a library row, out of the row; a video not kept yet is kept when a
                // choice needs it.
                onHold = holdIn("f"),
                holdMenu = { id ->
                    if (holdId == "f:$id") {
                        val meta = feed.items.firstOrNull { it.meta.id == id }?.meta
                        VideoHoldMenu(
                            id, holdOpen, onDismiss = { holdOpen = false }, onOpen = onOpen,
                            onSheet = { step -> actionsInPlaylist = false; actionsFromFeed = true; actionsMeta = meta; actionsStep = step; actionsFor = id },
                            onSelect = { feedPicked = listOf(id) },
                            notice = { said, undo -> scope.undoNotice(snackbar, said, undo) },
                            pending = meta,
                            onHide = { hideFromFeed(id) },
                        )
                    }
                },
            )
            if (showQueue) queueTab(
                queue = if (query.isBlank()) queue else queue.filter { id -> videoById[id]?.matchesQuery(query) == true },
                videos = videos, nowId = if (query.isBlank()) nowId else null, onOpenVideo = onOpen,
                onClear = {
                    val was = app.clearQueue()
                    scope.undoNotice(snackbar, "Queue cleared") { app.restoreQueue(was) }
                },
                onRemove = { id ->
                    // Undo puts back only this one, at its old place: anything queued or played since stays as it is.
                    val at = app.removeFromQueue(id).indexOf(id)
                    scope.undoNotice(snackbar, "Removed from the queue") {
                        QueueUndo.putBack(app.queue.ids.value, id, at, app.player.state.value.videoId)?.let { app.queue.replace(it) }
                    }
                },
                onPlayNext = { app.queue.playNext(it) },
                onMore = { actionsInPlaylist = false; actionsFor = it },
                onShuffle = { app.queue.putFirst(queue.shuffled()) },
                // The first one the queue shows: a private one waits while Settings › Private is locked.
                onPlay = { queue.firstOrNull { it in videoById }?.let { id -> app.queue.remove(id); onOpen(id) } },
                onSave = { feedSaving = queue.mapNotNull { id -> videoById[id]?.meta } },
            )

            if (inPlaylist) playlistsTab(
                playlists = playlists, videos = if (query.isBlank()) videos else videos.filter { it.matchesQuery(query) }, openId = openPlaylist,
                onOpenPlaylist = { openPlaylist = it }, onOpenVideo = onOpen,
                onMore = { actionsInPlaylist = true; actionsFor = it },
                onOptions = { plUi.optionsFor = it },
                picked = plVideosPicked?.toSet(),
                onPick = { id -> plVideosPicked = plVideosPicked?.let { if (id in it) it - id else it + id } },
                onArchive = if (query.isNotBlank()) null else ({ id ->
                    val before = app.playlists.all.value
                    val was = before.firstOrNull { it.id == id }
                    if (was != null) {
                        app.playlists.editAll { PlaylistTree.archive(it, id, PlaylistTree.newFolderId(), System.currentTimeMillis()) }
                        // The Archive folder, when this made it: Undo takes it away again while nothing else is in it.
                        val made = PlaylistTree.archivedIn(app.playlists.all.value, id)?.id?.takeIf { f -> before.none { it.id == f } }
                        openPlaylist = null
                        scope.undoNotice(snackbar, "Moved ${was.title} to ${ListFinish.ARCHIVE}") {
                            app.playlists.editAll { list ->
                                list.map { if (it.id == id) it.copy(parent = was.parent) else it }
                                    .filter { made == null || it.id != made || list.any { c -> c.parent == made && c.id != id } }
                            }
                        }
                    }
                }),
            )
            // The card above already shows this video, so it is not repeated here.
            val pinnedRow = pinned.filter { it.meta.id != resumeAll.firstOrNull()?.meta?.id }
            if (browsing && pinnedRow.isNotEmpty()) {
                item("pinned-label") { SectionHeader("Pinned", pinned.size, limit = 3) { page = "pinned" } }
                // The same row as every list here: one shape to read, three at most, the rest behind See all.
                items(pinnedRow.take(3), key = { "pn" + it.meta.id }) { v -> androidx.compose.foundation.layout.Box { SwipeDone(v.done, { toggleDone(v.meta.id) }, v.pinned, { app.library.edit(v.meta.id) { it.copy(pinned = !it.pinned) } }) { VideoRow(v, onMoreVideo, onHold = holdIn("pn")) { onOpen(v.meta.id) } }; holdMenu("pn", v.meta.id) } }
            }
            if (browsing && playlists.isNotEmpty()) {
                // The top level only: a folder is one card, and opens the Playlists page inside it.
                val top = PlaylistTree.sorted(playlists, PlaylistTree.children(playlists, ""), settings.playlistSort) { id -> playedAtById[id] ?: 0L }
                item("pl-label") { SectionHeader("Playlists", PlaylistTree.lists(playlists).size, limit = 3) { plUi.folder = ""; page = "playlists" } }
                items(top.take(3), key = { "pc" + it.id }) { p ->
                    PlaylistLine(p, videos, if (p.folder) PlaylistTree.countLabel(playlists, p.id) else null, onLongClick = { plUi.optionsFor = p.id }) {
                        if (p.folder) { plUi.folder = p.id; page = "playlists" } else openPlaylist = p.id
                    }
                }
            }
            if (showLibrary && !inPlaylist && page != null && page != "videos") {
                val pageTitle = when (page) { "playlists" -> "Playlists"; "resume" -> "Watching now"; else -> "Pinned" }
                val pageCount = when (page) { "playlists" -> playlists.size; "resume" -> resumeAll.size; else -> pinned.size }
                if (page != "playlists") item("page-head") { BackRow(pageTitle, { page = null }, "$pageCount") }
                if (page == "playlists") {
                    playlistsPage(
                        plUi, playlists, videos, query, settings.playlistSort,
                        onSort = { s -> app.settings.update { it.copy(playlistSort = s) } },
                        onOpenPlaylist = { openPlaylist = it }, onBack = { page = null },
                    )
                } else {
                    val list = (if (page == "pinned") pinned else resumeAll).filter { it.matchesQuery(query) }
                    if (list.isEmpty()) item("page-none") {
                        val why = when {
                            query.isNotBlank() -> "Nothing here matches."
                            page == "pinned" -> "Nothing is pinned. Swipe an item left to pin it, or tap its ⋮ and More."
                            else -> "Nothing to pick up. Items you started show here."
                        }
                        Text(why, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(list, key = { "pg" + it.meta.id }) { v -> androidx.compose.foundation.layout.Box { SwipeDone(v.done, { toggleDone(v.meta.id) }, v.pinned, { app.library.edit(v.meta.id) { it.copy(pinned = !it.pinned) } }) { VideoRow(v, onMoreVideo, onHold = holdIn("pg")) { onOpen(v.meta.id) } }; holdMenu("pg", v.meta.id) } }
                }
            }

            if (showLibrary && !inPlaylist && (page == null || page == "videos")) {
                // Home shows the newest five, like Recents; the whole list, with its sort and filters, is its own page.
                val allVideos = page == "videos"
                if (allVideos) item("lib-head") { BackRow("Videos", { page = null }, "${libraryVideos.size}") }
                else if (!searching) item("lib-label") { SectionHeader("Videos", libraryVideos.size, limit = 5) { page = "videos" } }
                if (libraryVideos.isNotEmpty() && (allVideos || searching)) item("lib-controls") {
                    LibraryControls(
                        libraryVideos, settings.librarySort, settings.librarySortReversed,
                        // The sort that is on reverses. A new one starts the normal way round.
                        onSort = { s -> app.settings.update { it.copy(librarySort = s, librarySortReversed = s == it.librarySort && !it.librarySortReversed) } },
                        filter = filter, onFilter = { filter = it },
                        hideDone = settings.hideDone, onHideDone = { on -> if (on != settings.hideDone) app.settings.update { it.copy(hideDone = on) } },
                        saved = savedAudio,
                    )
                }
                val shown = if (allVideos || searching) shownAll else shownAll.take(5)
                val more: (String) -> Unit = { actionsInPlaylist = false; actionsFor = it }
                // Until the library file is read, nothing: not the "add your first video" page.
                if (libraryVideos.isEmpty() && !libraryRead) {
                    item("reading") { Spacer(Modifier.height(1.dp)) }
                } else if (libraryVideos.isEmpty()) {
                    item("empty") { EmptyShelf(onAdd = { addInitial = null; addOpen = true }, onLinkVault = if (!VaultNotes.hasVault(settings)) onSettings else null) }
                } else if (shown.isEmpty() && !searching && libraryVideos.all { it.pinned } && !filter.active) {
                    item("all-pinned") { Text("Everything here is pinned. Tap See all above.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else if (shown.isEmpty()) {
                    item("none") {
                        // A filter that hides everything says so, with the one way out right there.
                        Column(Modifier.padding(24.dp)) {
                            Text(if (searching) "Nothing matches \"$query\"." else "Nothing matches this filter.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (!searching && filter.active) androidx.compose.material3.TextButton(onClick = { filter = LibraryFilter() }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Clear the filter") }
                        }
                    }
                } else if (libPicked != null) {
                    val pickedSet = libPicked.orEmpty().toSet()
                    items(shown, key = { "p" + it.meta.id }) { v ->
                        val toggle = { libPicked = libPicked?.let { if (v.meta.id in it) it - v.meta.id else it + v.meta.id } }
                        QueueRow(v, onClick = toggle, onLongClick = toggle, picked = v.meta.id in pickedSet, savingOnThumb = true)
                    }
                } else when (settings.libraryLayout) {
                    "grid" -> items(shown.chunked(2), key = { "g" + it.first().meta.id }) { pair -> VideoGridRow(pair, onOpen, holdIn("v")) { id -> holdMenu("v", id) } }
                    "compact" -> items(shown, key = { "c" + it.meta.id }) { v -> androidx.compose.foundation.layout.Box { VideoCompactRow(v, onOpen, holdIn("v")); holdMenu("v", v.meta.id) } }
                    else -> items(shown, key = { "v" + it.meta.id }) { v -> androidx.compose.foundation.layout.Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) { SwipeDone(v.done, { toggleDone(v.meta.id) }, v.pinned, { app.library.edit(v.meta.id) { it.copy(pinned = !it.pinned) } }) { VideoRow(v, more, onHold = holdIn("v")) { onOpen(v.meta.id) } }; holdMenu("v", v.meta.id) } }
                }
            }

            // More, at the end, like a side menu's last group: what you saved and how your week went.
            // Review has its own tab when that tab is on; with it off, Review is the first row here.
            val savedCount = videos.sumOf { v -> v.highlights.count { it.text.isNotBlank() || it.note.isNotBlank() } }
            if (browsing) item("more") {
                Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 16.dp)) {
                    Text("More", Modifier.padding(start = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if ("review" !in visibleTabs) ReviewRow(nav.openReview, dueCount)
                    // Films in Reel but no quote yet, or only private ones: Movies is here. Otherwise it is near the top.
                    val moviesUp = movieList.any { it.active } || movieList.any { m -> !PrivateMovies.isPrivate(m) && m.quotes.any { it.text.isNotBlank() || it.note.isNotBlank() } }
                    if (!moviesUp && (movieList.isNotEmpty() || reelTitles.isNotEmpty())) {
                        val watching = movieList.firstOrNull { it.active }
                        ListRow(
                            // A private film's name stays out of Home.
                            "Movies",
                            // Always the library, so it is never hidden while a film is on; that film is one tap
                            // away at the top of it, and Mark quote works from here. A private film is not named.
                            subtitle = watching?.let { w -> if (PrivateMovies.isPrivate(w)) "Watching now" else "Watching ${w.label}" },
                            icon = Icons.Rounded.Movie,
                            value = if (watching == null) glanceCount(movieList.sumOf { it.quotes.size }) else null,
                            onClick = { nav.openMovies() },
                            trailing = if (watching != null) ({
                                val view = androidx.compose.ui.platform.LocalView.current
                                // A light tick: the moment is caught, so the eyes can stay on the film.
                                RowAction("Mark quote", { Haptics.start(view); MovieMarker.mark(ctx)?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show() } })
                            }) else null,
                        )
                    }
                    if (savedCount > 0) ListRow("Highlights", icon = Icons.Rounded.BorderColor, value = glanceCount(savedCount), onClick = nav.openHighlights)
                    // What AI made (deep analyses), next to what you highlighted. Only once there is one.
                    AnalysesHomeRow()
                    // Shows once there is something liked, or a YouTube account to read likes from.
                    if (likedCount > 0 || signedIn) ListRow("Liked", icon = Icons.Rounded.ThumbUp, value = glanceCount(likedCount), onClick = nav.openLiked)
                    StatsRow(nav.openStats)
                }
            }
        }
        }

        if (plUi.newPlaylist) NameDialog("New playlist", "For example: Watch this week", onDismiss = { plUi.newPlaylist = false }) { name ->
            app.playlists.createIn(name, plUi.folder); plUi.newPlaylist = false
        }
        if (plUi.newFolder) NameDialog("New folder", "For example: Motivation", onDismiss = { plUi.newFolder = false }) { name ->
            app.playlists.createFolder(name, plUi.folder); plUi.newFolder = false
        }
        plUi.optionsFor?.let { id ->
            PlaylistOptionsSheet(
                id, plUi, inside = id == openPlaylist || id == plUi.folder,
                onOpen = { openPlaylist = it },
                onPickVideos = { plVideosPicked = emptyList() },
                onDismiss = { plUi.optionsFor = null },
                notice = { said, back -> scope.undoNotice(snackbar, said, back) },
            )
        }
        plUi.moving?.let { ids -> MoveToFolderSheet(ids, onDismiss = { plUi.moving = null; plUi.picked = null }) }
        if (plUi.sorting) SortIntoFoldersSheet(plUi.folder, onDismiss = { plUi.sorting = false }) { before, moved ->
            scope.undoNotice(snackbar, "Moved $moved playlist${if (moved == 1) "" else "s"} into folders") { app.playlists.replaceAll(before) }
        }

        if (searchOpen) LibrarySearchSheet(
            startWith = searchStart,
            onDismiss = { searchOpen = false; searchStart = "" },
            onOpenPlaylist = { id ->
                query = ""; tab = "library"
                if (playlists.firstOrNull { it.id == id }?.folder == true) { openPlaylist = null; plUi.folder = id; page = "playlists" }
                else { page = null; openPlaylist = id }
            },
        )

        if (addOpen) androidx.compose.runtime.CompositionLocalProvider(LocalSheetOrigin provides addOrigin) {
            AddSheet(
                initial = addInitial,
                onDismiss = { addOpen = false; addInitial = null },
                onPlaylist = { openPlaylist = it; tabRequest = "library" },
            )
        }

        actionsFor?.let { id ->
            VideoActionsSheet(
                id, inPlaylist = actionsInPlaylist, pending = actionsMeta,
                onHide = if (actionsFromFeed && showFeed) ({ hideFromFeed(id) }) else null,
                startStep = actionsStep,
                // Hold opens this sheet everywhere; picking several starts from its Select row.
                onSelect = when {
                    actionsFromFeed && showFeed -> ({ feedPicked = listOf(id) })
                    actionsInPlaylist && openPlaylist != null -> ({ plVideosPicked = listOf(id) })
                    showLibrary && openPlaylist == null && (page == null || page == "videos") && videos.any { it.meta.id == id && it.inLibrary } -> ({ page = "videos"; libPicked = listOf(id) })
                    else -> null
                },
                onDismiss = { actionsFor = null; actionsFromFeed = false; actionsMeta = null; actionsStep = null },
            )
        }

        StatusBarScrim()
        // Every bulk action says what it did in the one-line notice, with Undo.
        fun bulkNotice(said: String, undo: () -> Unit) = scope.undoNotice(snackbar, said, undo)
        /** Changes each picked video with [step]; Undo puts back what each one was. Only the ones it changes count. */
        fun editPicked(ids: List<String>, said: (Int) -> String, step: (SavedVideo) -> SavedVideo) {
            val before = ids.mapNotNull { app.library.get(it) }.associateBy { it.meta.id }
            val changing = before.values.filter { step(it) != it }.map { it.meta.id }
            if (changing.isEmpty()) return
            changing.forEach { id -> app.library.edit(id, step) }
            bulkNotice(said(changing.size)) { changing.forEach { id -> before[id]?.let { old -> app.library.edit(id) { old } } } }
        }
        fun doneMany(ids: List<String>, done: Boolean) {
            val changes = app.setDoneMany(ids, done)
            if (changes.isEmpty()) return
            bulkNotice(if (done) BulkWords.done(changes.size) else BulkWords.notDone(changes.size)) { changes.asReversed().forEach { app.undoDone(it) } }
        }
        /**
         * What the many-picked bar does with library videos, the same as their hold menu where it makes sense.
         * [clear] ends picking. [remove] is the bar's Remove, when it has one.
         */
        fun videoBulk(
            ids: List<String>, clear: () -> Unit, selectAll: (() -> Unit)?,
            remove: (() -> Unit)? = null, removeLabel: String = "Remove from ObsiTube", extra: List<SelectAction> = emptyList(),
        ): BulkActions {
            val picked = ids.mapNotNull { app.library.get(it) }
            val later = app.playlists.get(WATCH_LATER)?.videoIds.orEmpty().toSet()
            return BulkActions(
                done = { doneMany(ids, true); clear() },
                move = { feedSaving = picked.map { it.meta } },
                moveLabel = "Add to a playlist", moveIcon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                later = if (ids.any { it !in later }) ({
                    val add = ids.filter { it !in later }
                    app.playlists.watchLater()
                    add.forEach { app.playlists.addVideo(WATCH_LATER, it) }
                    bulkNotice(BulkWords.later(add.size, "Watch later")) { add.forEach { app.playlists.removeVideo(WATCH_LATER, it) } }
                    clear()
                }) else null,
                notDone = if (BulkRules.offerOff(picked) { it.done }) ({ doneMany(ids, false); clear() }) else null,
                pin = if (BulkRules.offerOn(picked) { it.pinned }) ({ editPicked(ids, BulkWords::pinned) { it.copy(pinned = true) }; clear() }) else null,
                unpin = if (BulkRules.offerOff(picked) { it.pinned }) ({ editPicked(ids, BulkWords::unpinned) { it.copy(pinned = false) }; clear() }) else null,
                tag = { tagPicked = ids },
                category = { categoryPicked = ids },
                download = if (picked.any { !app.audio.has(it.meta.id) }) ({
                    val add = picked.filter { !app.audio.has(it.meta.id) }
                    add.forEach { app.audio.saveAsync(it.meta.id, it.meta.title) }
                    bulkNotice(BulkWords.downloading(add.size)) { add.forEach { app.audio.remove(it.meta.id) } }
                    clear()
                }) else null,
                downloadLabel = "Save audio for offline",
                removeDownload = if (picked.any { app.audio.has(it.meta.id) }) ({
                    val gone = picked.filter { app.audio.has(it.meta.id) }
                    gone.forEach { app.audio.remove(it.meta.id) }
                    bulkNotice(BulkWords.downloadsRemoved(gone.size)) { gone.forEach { app.audio.saveAsync(it.meta.id, it.meta.title) } }
                    clear()
                }) else null,
                removeDownloadLabel = "Remove saved audio",
                // A video kept only for a playlist or the queue can go to the library, like its hold menu.
                moveToLibrary = if (picked.any { it.playlistId.isNotEmpty() }) ({ editPicked(ids, BulkWords::toLibrary) { it.copy(playlistId = "") }; clear() }) else null,
                makePrivate = { bulkMakePrivate("video", ids) { said, undo -> bulkNotice(said, undo) }; clear() },
                // Private videos show here while Settings › Private is open.
                makeNotPrivate = if (PrivateLock.revealed.value && ids.any { PrivateMarks.isPrivate("video", it) }) ({
                    bulkMakeNotPrivate("video", ids) { said, undo -> bulkNotice(said, undo) }; clear()
                }) else null,
                extra = extra,
                selectAll = selectAll,
                remove = remove, removeLabel = removeLabel,
            )
        }
        tagPicked?.let { ids ->
            val known = remember(videos) { videos.flatMap { it.tags }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() } }
            QuickPick(
                if (ids.size == 1) "Add a tag" else "Add a tag to ${ids.size}", known.map { PickItem(it, "#$it") }, null,
                onPick = { p ->
                    val t = p.id.trim().removePrefix("#").replace(' ', '-')
                    tagPicked = null
                    if (t.isNotEmpty()) editPicked(ids, { n -> BulkWords.tagged(n, t) }) { v -> if (v.tags.any { it.equals(t, true) }) v else v.copy(tags = v.tags + t) }
                },
                onDismiss = { tagPicked = null },
                placeholder = "Find or type a tag", allowTyped = true, typedTitle = { "New tag #$it" },
            )
        }
        categoryPicked?.let { ids ->
            val known = remember(videos) { videos.map { it.category }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() } }
            QuickPick(
                if (ids.size == 1) "Set the category" else "Set the category of ${ids.size}", known.map { PickItem(it, it) }, null,
                onPick = { p -> val c = p.id.trim(); categoryPicked = null; editPicked(ids, { n -> BulkWords.category(n, c) }) { it.copy(category = c) } },
                onDismiss = { categoryPicked = null },
                placeholder = "Find or type a category", allowTyped = true, typedTitle = { "New category \"$it\"" },
            )
        }
        // Remove asks first, like a single video's Remove: highlights and saved audio leave the phone.
        removePicked?.let { ids ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { removePicked = null },
                title = { Text(if (ids.size == 1) "Remove this video?" else "Remove ${ids.size} videos?") },
                text = { Text("Their highlights and saved audio are removed from this phone. Your Obsidian notes stay.") },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { removePicked = null; ids.forEach { app.removeVideo(it) } }) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { removePicked = null }) { Text("Keep") } },
            )
        }
        // Picking feed videos: what to do with them sits at the top, like Android's own picking bar.
        val pickedMetas = { feedPicked.orEmpty().mapNotNull { id -> feed.items.firstOrNull { it.meta.id == id }?.meta } }
        PickBar(
            picking = feedPicked != null, count = feedPicked?.size ?: 0,
            onCancel = { feedPicked = null },
            onQueue = { app.queueAll(pickedMetas()); feedPicked = null },
            onPlayNext = { app.queueAll(pickedMetas(), next = true); feedPicked = null },
            onPlay = { val m = pickedMetas(); feedPicked = null; app.playAll(m)?.let(onOpen) },
            modifier = Modifier.align(Alignment.TopCenter),
            onSelectAll = { feedPicked = (feedPicked.orEmpty() + feed.items.map { it.meta.id }).distinct() },
            onSave = { feedSaving = pickedMetas() },
        )
        feedSaving?.let { m -> SavePickedSheet(m, "", onDismiss = { feedSaving = null; feedPicked = null; plVideosPicked = null; libPicked = null }) }
        // Picking library videos: play, queue, save to a playlist or mark done.
        val pickedLib = libPicked
        PickBar(
            picking = pickedLib != null && showLibrary && (page == null || page == "videos") && openPlaylist == null, count = pickedLib?.size ?: 0,
            onCancel = { libPicked = null },
            onQueue = { app.queue.add(*pickedLib.orEmpty().toTypedArray()); libPicked = null },
            onPlayNext = { app.queue.playNext(pickedLib.orEmpty()); libPicked = null },
            onPlay = { val ids = pickedLib.orEmpty(); libPicked = null; playIds(app, ids)?.let(onOpen) },
            modifier = Modifier.align(Alignment.TopCenter),
            short = true,
            // Done and Add to a playlist beside Queue; the rest of the hold menu in ⋮, each with Undo.
            bulk = if (pickedLib == null) null else videoBulk(
                pickedLib, clear = { libPicked = null },
                selectAll = { libPicked = (pickedLib + videos.filter { it.playlistId.isEmpty() && (!settings.hideDone || !it.done) && filter.matches(it, savedAudio) && it.matchesQuery(query) }.map { it.meta.id }).distinct() },
                remove = { removePicked = pickedLib; libPicked = null },
            ),
        )
        // Picking playlists and folders: move them, or play what is in them.
        val pickedPl = plUi.picked
        PickBar(
            picking = pickedPl != null && showLibrary && page == "playlists" && openPlaylist == null, count = pickedPl?.size ?: 0,
            onCancel = { plUi.picked = null },
            onQueue = {
                val ids = pickedPl.orEmpty().flatMap { PlaylistTree.videoIds(playlists, it) }.distinct()
                app.queue.add(*ids.filter { app.library.get(it) != null }.toTypedArray()); plUi.picked = null
            },
            onPlayNext = {
                val ids = pickedPl.orEmpty().flatMap { PlaylistTree.videoIds(playlists, it) }.distinct()
                app.queue.playNext(ids.filter { app.library.get(it) != null }); plUi.picked = null
            },
            onPlay = {
                val ids = pickedPl.orEmpty().flatMap { PlaylistTree.videoIds(playlists, it) }.distinct()
                plUi.picked = null; playIds(app, ids)?.let(onOpen)
            },
            modifier = Modifier.align(Alignment.TopCenter),
            short = true,
            // Move beside Queue; Make private (like a playlist's hold menu) and Select all in ⋮.
            bulk = if (pickedPl == null) null else BulkActions(
                move = { plUi.moving = pickedPl },
                makePrivate = if (pickedPl.any { it != WATCH_LATER }) ({
                    bulkMakePrivate("playlist", pickedPl.filter { it != WATCH_LATER }) { said, undo -> bulkNotice(said, undo) }
                    plUi.picked = null
                }) else null,
                selectAll = { plUi.picked = (pickedPl + PlaylistTree.children(playlists, plUi.folder).map { it.id }).distinct() },
            ),
        )
        // Picking videos inside a playlist: remove them, put them first, or add them elsewhere.
        val pickedV = plVideosPicked
        val openP = playlists.firstOrNull { it.id == openPlaylist }
        PickBar(
            picking = pickedV != null && openP != null && showLibrary, count = pickedV?.size ?: 0,
            onCancel = { plVideosPicked = null },
            onQueue = { app.queue.add(*pickedV.orEmpty().toTypedArray()); plVideosPicked = null },
            onPlayNext = { app.queue.playNext(pickedV.orEmpty()); plVideosPicked = null },
            onPlay = { val ids = pickedV.orEmpty(); plVideosPicked = null; playIds(app, ids)?.let(onOpen) },
            modifier = Modifier.align(Alignment.TopCenter),
            short = true,
            // The same bar as the library's; inside a playlist Remove takes them out of it, and Move to the top is in ⋮.
            bulk = if (pickedV == null || openP == null) null else videoBulk(
                pickedV, clear = { plVideosPicked = null },
                selectAll = { plVideosPicked = (pickedV + openP.videoIds).distinct() },
                remove = {
                    val gone = pickedV
                    val was = openP.videoIds
                    app.playlists.setVideos(openP.id, was - gone.toSet())
                    plVideosPicked = null
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val r = kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                            snackbar.showSnackbar("Removed ${gone.size} from ${openP.title}", actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Indefinite)
                        }
                        if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) app.playlists.setVideos(openP.id, was)
                        else tidyRemoved(app, openP.id, gone)
                    }
                },
                removeLabel = "Remove from this playlist",
                extra = listOf(
                    SelectAction(Icons.Rounded.VerticalAlignTop, "Move to the top") {
                        app.playlists.setVideos(openP.id, pickedV.filter { it in openP.videoIds } + openP.videoIds.filter { it !in pickedV })
                        if (openP.sort.isNotEmpty()) app.playlists.setSort(openP.id, "")
                        plVideosPicked = null
                    },
                ),
            ),
        )
        // The mini player rests on the tab bar, like Apple Music: what plays, then where you can go.
        val tabbed = visibleTabs.size > 1
        HomeDock(
            listen = null,
            onSearch = { searchStart = ""; searchOpen = true },
            onSearchHold = { searchStart = settings.recentSearches.firstOrNull().orEmpty(); searchOpen = true },
            media = { NowPlayingBar(Modifier, onOpen) },
            tabs = if (tabbed) ({
                BottomTabs(
                    visibleTabs, tab.takeIf { it in visibleTabs } ?: visibleTabs.first(), queueShown(queue, videos), dueCount,
                    // The tab you are on, tapped again: out of an inner page first, then back to the top.
                    onReselect = { id ->
                        if (id == "review") nav.openReview()
                        else if (openPlaylist != null || page != null) { openPlaylist = null; page = null; plUi.folder = "" }
                        else scope.launch { listState.glideToTop(still) }
                    },
                ) { id ->
                    if (id == "review") nav.openReview()
                    else if (tab != id) tab = id
                }
            }) else null,
        )
        androidx.compose.material3.SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.systemBars)
                .padding(bottom = (if (nowId != null) 64.dp else 8.dp) + (if (tabbed) 72.dp else 4.dp)),
        ) { ObsiSnackbar(it) }
    }
}

/** The bar along the bottom while something plays. It reads the position itself, so only this bar redraws. */
@Composable
private fun NowPlayingBar(modifier: Modifier, onOpen: (String) -> Unit) {
    val app = LocalApp.current
    val player by app.player.state.collectAsState()
    val nowId = player.videoId
    // A private video playing while Settings › Private is locked: "Private", no picture.
    val inLists by PrivateMarks.inLists.collectAsState()
    val hide = nowId != null && PrivateMark.keyOf("video", nowId) in inLists
    MediaBar(
        visible = nowId != null, title = if (hide) "Private" else player.title, author = if (hide) "" else player.author, playing = player.playing,
        onOpen = { nowId?.let(onOpen) }, onToggle = { app.player.toggle() }, onStop = { app.player.stop() },
    ) {
        // A video is a wide picture. A circle would cut most of it away.
        AsyncImage(
            model = nowId?.takeIf { !hide }?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.height(40.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(20.dp)),
        )
    }
}

/**
 * One video in a list: the picture, the title, and one quiet line with what matters about it. The same row
 * in every list on Home, so the page reads as one list. Hold it, or tap the dots, for everything else.
 */
@Composable
internal fun VideoRow(v: SavedVideo, onMore: (String) -> Unit, onHold: ((String) -> Unit)? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    // The sheet opens on the lift: opened under a finger still down, some phones lose the taps on it.
    val hold = app.obsi.core.ui.rememberHoldOnLift(source) { (onHold ?: onMore)(v.meta.id) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(source, androidx.compose.material3.ripple(), onLongClick = hold, onClick = onClick)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = v.meta.thumb,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(104.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(Radius.thumb)),
            alpha = if (v.done) 0.5f else 1f,
        )
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(v.meta.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            // Most useful first, since a long line is cut at the end: how much is left (or how long), then
            // highlights, then the channel. Clipped lives in its sheet.
            val facts = RowLines.join(
                if (v.done) "Done" else RowLines.left(v.positionSec, v.meta.durationSec.toDouble()) ?: RowLines.length(v.meta.durationSec.toDouble()),
                RowLines.highlights(v.highlights.size),
                v.meta.author.takeIf { it.isNotBlank() },
            )
            if (facts.isNotEmpty()) Text(facts, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Saving shows as a ring on ⋮; the badge keeps Offline and Save failed.
            OfflineBadge(v.meta.id, showSaving = false)
        }
        MoreButton(savingId = v.meta.id) { onMore(v.meta.id) }
    }
}

/** One playlist or folder as a list row: its picture, its name, how many. */
@Composable
private fun PlaylistLine(p: Playlist, videos: List<SavedVideo>, folderLabel: String? = null, onLongClick: () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistThumb(p, videos, Modifier.width(104.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            // How far through it you are, not just how big it is; an empty one says how to fill it.
            val done = remember(p.videoIds, videos) { val ids = p.videoIds.toHashSet(); videos.count { it.meta.id in ids && it.done } }
            Text(
                if (folderLabel != null) (if (folderLabel == "Empty") "Empty folder" else folderLabel) else RowLines.list(p.videoIds.size, done, "Empty. Hold a video to add it"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The library before anything is in it: what fills it, one way in, and a quiet way to link the vault. */
@Composable
private fun EmptyShelf(onAdd: () -> Unit, onLinkVault: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth()) {
        EmptyState(
            Icons.Rounded.VideoLibrary, "Nothing here yet",
            "Paste a link, search YouTube, or share a video here from the YouTube app.",
            action = "Add a video", onAction = onAdd,
        )
        if (onLinkVault != null) Section("Your notes") { ListRow("Link your vault", icon = Icons.Rounded.Folder, onClick = onLinkVault) }
    }
}

/**
 * The tabs, as a floating bar at the bottom, the way Apple's own apps do it: an icon with a small name under
 * it, and a soft shape behind the chosen one that slides when you change tabs. The thumb reaches it, and the
 * top of the page is left for the page's name.
 */
@Composable
private fun BottomTabs(ids: List<String>, selected: String, queueCount: Int, reviewCount: Int, onReselect: (String) -> Unit, onSelect: (String) -> Unit) =
    FloatingTabs(
        ids.map { id ->
            val n = if (id == "review") reviewCount else 0
            TabItem(id, HomeTabs.getValue(id), tabIcon(id), n.takeIf { it > 0 }?.toString())
        },
        selected, onSelect,
        onReselect = onReselect,
    )

private fun tabIcon(id: String) = when (id) {
    "review" -> Icons.Rounded.Style
    "feed" -> Icons.Rounded.Subscriptions
    "queue" -> Icons.Rounded.QueueMusic
    else -> Icons.Rounded.VideoLibrary
}

/** A video you started: how far along it is, how much is left, and a button to call it finished. */
@Composable
private fun ContinueRow(v: SavedVideo, onMore: (String) -> Unit, onDone: (String) -> Unit, onHold: ((String) -> Unit)? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val total = v.meta.durationSec.toDouble()
    val frac = if (total > 0) (v.positionSec / total).toFloat().coerceIn(0f, 1f) else 0f
    val minutes = kotlin.math.ceil((total - v.positionSec).coerceAtLeast(0.0) / 60).toInt()
    val hold = app.obsi.core.ui.rememberHoldOnLift(source) { (onHold ?: onMore)(v.meta.id) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(source, androidx.compose.material3.ripple(), onLongClick = hold, onClick = onClick)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(model = v.meta.thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.width(104.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(Radius.thumb)))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(v.meta.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                // The same line as every other row: what is left ("1 h 12 min left"), highlights, then the channel.
                RowLines.join(
                    RowLines.left(v.positionSec, total) ?: "${minutes.coerceAtLeast(1)} min left",
                    RowLines.highlights(v.highlights.size),
                    v.meta.author,
                ),
                Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
            )
        }
        // How far along, at a glance: a ring that fills. Hold the row to mark it done.
        ValueRing("", frac, Modifier.padding(end = 12.dp), size = 24.dp, label = "${(frac * 100).toInt()}% watched")
    }
}

/** A section title with a See all button that opens that section on its own page. */
@Composable
private fun SectionHeader(title: String, count: Int, always: Boolean = false, limit: Int = 2, onSeeAll: () -> Unit) {
    // A quiet grey label over a list, like "Pinned" or "Recents"; the rows carry the weight.
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // A row already shows two. See all earns its place only when there is more to see.
        if (always || count > limit) TextButton(onClick = onSeeAll) { Text("See all $count", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        else Spacer(Modifier.height(48.dp))
    }
}

/** How many queued videos the Queue tab can show: ids no longer in the library are not counted. */
fun queueShown(queue: List<String>, videos: List<SavedVideo>): Int {
    if (queue.isEmpty()) return 0
    val ids = videos.mapTo(HashSet()) { it.meta.id }
    return queue.count { it in ids }
}

/**
 * Shows "Marked as done" with Undo for the last done change made anywhere: a row, the reader, the video menu.
 * Put it on each screen that has a snackbar. Only one screen shows each change.
 */
@Composable
fun DoneUndoHost(snackbar: androidx.compose.material3.SnackbarHostState, on: Boolean = true) {
    val app = LocalApp.current
    val change by app.doneChanged.collectAsState()
    // Its own scope: taking the change (below) restarts the effect, and that must not take the notice away.
    val noticeScope = rememberCoroutineScope()
    LaunchedEffect(change, on) {
        // Off while a sheet over this screen shows the notice on its own line.
        if (!on) return@LaunchedEffect
        val c = change ?: return@LaunchedEffect
        // Made a while ago on a screen with no snackbar: too late to offer Undo.
        if (System.currentTimeMillis() - c.at > 3_000 || !app.doneChanged.compareAndSet(c, null)) return@LaunchedEffect
        noticeScope.undoNotice(snackbar, if (c.done) "Marked as done" else "Marked as not done") { app.undoDone(c) }
    }
}

/**
 * Where the list was in each home tab, so going back to a tab lands where you left it. Kept through
 * another screen on top and through the app being put away; written as "tab=index,offset;...".
 */
internal class TabPlaces {
    private val places = LinkedHashMap<String, Pair<Int, Int>>()
    operator fun get(tab: String): Pair<Int, Int>? = places[tab]
    operator fun set(tab: String, place: Pair<Int, Int>) {
        // Newest last, so only the playlists opened longest ago are dropped: one place per playlist ever opened would grow for ever.
        places.remove(tab)
        places[tab] = place
        val lists = places.keys.filter { it.startsWith("pl:") }
        if (lists.size > MAX_LISTS) lists.take(lists.size - MAX_LISTS).forEach { places.remove(it) }
    }

    fun encode(): String = places.entries.joinToString(";") { "${it.key}=${it.value.first},${it.value.second}" }

    companion object {
        /** How many playlists' places are kept. */
        const val MAX_LISTS = 40

        fun decode(text: String): TabPlaces = TabPlaces().apply {
            text.split(';').forEach { e ->
                val k = e.substringBefore('=', "")
                val v = e.substringAfter('=', "").split(',')
                val i = v.getOrNull(0)?.toIntOrNull()
                val o = v.getOrNull(1)?.toIntOrNull()
                if (k.isNotEmpty() && i != null && o != null && i >= 0 && o >= 0) places[k] = i to o
            }
        }

        val Saver = androidx.compose.runtime.saveable.Saver<TabPlaces, String>(save = { it.encode() }, restore = { decode(it) })
    }
}
