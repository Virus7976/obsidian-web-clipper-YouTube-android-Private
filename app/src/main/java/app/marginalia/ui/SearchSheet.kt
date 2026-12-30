package app.marginalia.ui

import app.obsi.core.ui.notPrivatePlaylists
import app.obsi.core.ui.notPrivate
import app.obsi.core.ui.Dictionary
import app.obsi.core.ui.lookUpWord
import app.obsi.core.ai.Meaning
import app.obsi.core.ui.findByMeaning
import app.obsi.core.export.AnalyzeSearch
import app.obsi.core.export.analyzeResult
import app.obsi.core.ui.knowledgeResults
import app.obsi.core.ui.knowledgeOffers
import app.obsi.core.ui.rememberOtherHits
import app.obsi.core.ui.rememberOthersDue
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import app.obsi.core.data.TextIndex
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marginalia.data.Hit
import app.obsi.core.data.HighlightColors
import app.marginalia.data.HitKind
import app.marginalia.data.LibrarySearch
import app.marginalia.data.YouTube
import coil3.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import app.obsi.core.search.HintKey
import app.obsi.core.search.SearchHints
import app.obsi.core.search.SearchHistory
import app.obsi.core.search.SearchOpen
import app.obsi.core.search.Words
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material.icons.rounded.PlayCircle

/**
 * One search box for everything you saved, like Obsidian's Omnisearch. It finds videos, the words you
 * highlighted, your timed notes, playlists and channels. Type `#` to look only at tags.
 * A highlight opens the reader at the place it came from.
 *
 * Filters stay hidden until a colon is typed (`by:`, `tag:`, `is:new`, `after:7d`, `>20m`, see [LibrarySearch]);
 * then a row of hints unfolds under the box. The keyboard's search key opens the top result. With the box empty:
 * your last searches and what you opened from search lately, each one a hold or a swipe from gone (with Undo).
 * A search you only read the results of is kept too, when the sheet closes. Undo for a hold menu's one-tap
 * changes shows here, on the sheet's own notice line, not under it.
 * [startWith] opens it with words already in, like the last search (hold the search button).
 */
@Composable
fun LibrarySearchSheet(onDismiss: () -> Unit, onOpenPlaylist: (String) -> Unit, startWith: String = "") {
    val app = LocalApp.current
    val nav = LocalNav.current
    val settings by app.settings.state.collectAsState()
    // Private things are never found here: Settings › Private has them.
    val videos = app.library.videos.collectAsState().value.notPrivate("video") { it.meta.id }
    val playlists = app.playlists.all.collectAsState().value.notPrivatePlaylists()
    val channels = app.subscriptions.all.collectAsState().value.notPrivate("channel") { it.url }
    val scheme = MaterialTheme.colorScheme
    var query by remember { mutableStateOf(startWith) }
    var filter by remember { mutableStateOf<HitKind?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val savedOpens by SearchHistory.opens.collectAsState()
    val opens = savedOpens ?: SearchHistory.load(ctx)
    val undo = rememberSearchUndo()
    // Notices with Undo show on the sheet itself: Home's line is hidden under it.
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Mark as done from a hold menu: "Marked as done · Undo" here.
    DoneUndoHost(snackbar)
    // What the filters can be, from your own library: channels and tags you use most come first.
    val hintKeys = remember(videos) {
        SearchHints.standard(
            byLabel = "Channel",
            byValues = SearchHints.byCount(videos.map { it.meta.channel.ifBlank { it.meta.author } }),
            tags = SearchHints.byCount(videos.flatMap { it.tags + it.category }),
            inValues = listOf("videos", "highlights", "text", "playlists", "channels"),
        )
    }
    val sq = remember(query) { LibrarySearch.query(query) }
    /** The words without the filters, for the searches that know no filters (full text, meaning, other apps). */
    val words = sq.text.trim()
    /** Hold on a video's row opens its actions, like everywhere. */
    var actionsFor by remember { mutableStateOf<String?>(null) }
    var actionsStep by remember { mutableStateOf<String?>(null) }
    // A hold on a kept video's row opens the library's menu out of the row; anything else opens its sheet.
    var holdKey by remember { mutableStateOf<String?>(null) }
    var holdOpen by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(Unit) { sheet.awaitOpen(); runCatching { focus.requestFocus() } }
    // Read the text in while the sheet opens, so the first letters you type do not wait for it.
    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { val job = coroutineContext[kotlinx.coroutines.Job]; app.textIndex.warm(videos.map { TextIndex.Item(it.meta.id, false) }, alive = { job?.isActive != false }) } }

    val all by produceState(emptyList<Hit>(), query, videos, playlists, channels) {
        // Wait for a pause in typing, so each letter does not start its own search.
        delay(200)
        value = withContext(Dispatchers.Default) {
            val titled = videos.associateBy { it.meta.id }
            // Inside the full text: the phrase as you typed it, in the videos the filters leave.
            val inText = words.removePrefix("#").isNotBlank() && !words.startsWith("#") && sq.inOk("text")
            val inside = if (!inText) emptyList<Hit>() else runCatching { val job = coroutineContext[kotlinx.coroutines.Job]; app.textIndex.search(words, LibrarySearch.pool(query, videos).map { TextIndex.Item(it.meta.id, false) }, alive = { job?.isActive != false }) }.getOrDefault(emptyList()).mapNotNull { f ->
                val v = titled[f.id] ?: return@mapNotNull null
                Hit(
                    HitKind.Text, v.meta.title, YouTube.formatTime(f.at), snippet = f.snippet,
                    snippetMatch = f.matchStart until (f.matchStart + f.matchLen), score = 30.0, videoId = f.id, sec = f.at,
                )
            }
            LibrarySearch.search(query, videos, playlists, channels) + inside
        }
    }
    // The other Obsi apps answer too, so one search finds everything.
    val others = rememberOtherHits(if (sq.hasFilters) "" else words)
    val counts = all.groupingBy { it.kind }.eachCount()
    val shown = if (filter == null || counts[filter] == null) all else all.filter { it.kind == filter }
    // The words typed when the sheet closes, while they found something: kept as a recent search.
    val closing = remember { arrayOf("") }
    closing[0] = if (shown.isNotEmpty() || others.isNotEmpty()) query else ""
    DisposableEffect(Unit) {
        onDispose { closing[0].takeIf { it.isNotBlank() }?.let { q -> app.settings.update { it.copy(recentSearches = SearchHistory.keepOnClose(it.recentSearches, q, found = true)) } } }
    }

    fun open(h: Hit) {
        if (query.isNotBlank()) app.settings.update { it.copy(recentSearches = SearchHistory.addSearch(it.recentSearches, query)) }
        SearchHistory.opened(ctx, SearchOpen(h.kind.name, h.videoId.ifEmpty { h.ref }, h.title, h.snippet?.takeIf { h.kind == HitKind.Highlight || h.kind == HitKind.Text }?.let { Words.clip(it.removePrefix("…"), 80) } ?: h.subtitle, h.sec, h.id))
        when (h.kind) {
            HitKind.Video -> nav.openVideo(h.videoId)
            HitKind.Highlight, HitKind.Text -> {
                // Start the reader at the highlight. A video that is already playing is moved there now.
                if (app.player.state.value.videoId == h.videoId) app.player.seekTo(h.sec)
                app.pendingSeek.value = h.videoId to h.sec
                nav.openVideo(h.videoId)
            }
            HitKind.Playlist -> onOpenPlaylist(h.ref)
            HitKind.Channel -> nav.openChannel(h.ref)
        }
        onDismiss()
    }

    // A hold opens the full sheet at once, as ⋮ does (the small menu in front of it only added a step).
    fun hold(@Suppress("UNUSED_PARAMETER") key: String, id: String) { actionsFor = id }
    val holdMenu: @Composable (String, String) -> Unit = { key, id ->
        if (holdKey == key) VideoHoldMenu(
            id, holdOpen, onDismiss = { holdOpen = false }, onOpen = { nav.openVideo(it); onDismiss() },
            onSheet = { step -> actionsStep = step; actionsFor = id },
            onSelect = null,
            notice = { said, back -> scope.undoNotice(snackbar, said, back) },
        )
    }

    SmoothSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
            SearchField(
                query, { query = it; filter = null }, "Search videos, highlights, notes", Modifier.focusRequester(focus),
                filterKeys = LibrarySearch.KEYS,
                onGo = { shown.firstOrNull()?.let { open(it) } },
            )
            SearchHintRow(query, hintKeys, { query = it; filter = null })

            if (query.isNotBlank() && counts.size > 1) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All · ${all.size}") }) }
                    items(HitKind.entries.filter { counts[it] != null }, key = { it.name }) { k ->
                        FilterChip(
                            selected = filter == k, onClick = { filter = if (filter == k) null else k },
                            label = { Text(kindLabel(k) + " · " + counts[k]) },
                        )
                    }
                }
            }

            if (query.isBlank()) {
                EmptyState(
                    recent = settings.recentSearches,
                    onRecent = { query = it },
                    onFill = { query = "$it " },
                    onForget = { r ->
                        val before = app.settings.state.value.recentSearches
                        app.settings.update { s -> s.copy(recentSearches = s.recentSearches.filter { it != r }) }
                        val back: () -> Unit = { app.settings.update { s -> s.copy(recentSearches = before) } }
                        back
                    },
                    onClearRecent = {
                        val before = app.settings.state.value.recentSearches
                        app.settings.update { s -> s.copy(recentSearches = emptyList()) }
                        val back: () -> Unit = { app.settings.update { s -> s.copy(recentSearches = before) } }
                        back
                    },
                    opens = opens.filter { o -> o.kind != HitKind.Video.name || videos.any { it.meta.id == o.ref } },
                    onOpenRecent = { o -> HitKind.entries.firstOrNull { it.name == o.kind }?.let { k -> open(Hit(k, o.title, o.subtitle, videoId = if (k == HitKind.Playlist || k == HitKind.Channel) "" else o.ref, sec = o.sec, ref = o.ref, id = o.id)) } },
                    onForgetOpen = { o ->
                        val at = opens.indexOfFirst { it.key == o.key }
                        SearchHistory.forget(ctx, o)
                        val back: () -> Unit = { SearchHistory.restore(ctx, o, at) }
                        back
                    },
                    undo = undo,
                    videosWithHighlights = videos,
                    onOpen = ::open,
                    snackbar = snackbar,
                    noticeScope = scope,
                )
            } else if (shown.isEmpty() && others.isEmpty() && (sq.hasFilters || (!AnalyzeSearch.matches(words) && !knowledgeOffers(ctx, words))) && (sq.hasFilters || (!Meaning.offered(words) && !Dictionary.isWord(words)))) {
                Text(
                    when {
                        sq.badDates.isNotEmpty() -> "\"${sq.badDates.first().value}\" is not a date this can read. Try 2024-03, 7d or month."
                        sq.hasFilters -> "Nothing matches \"${query.trim()}\". Take a filter off, or try fewer letters."
                        else -> "Nothing matches \"${query.trim()}\". Try fewer letters, or a word from the note."
                    },
                    Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                )
            } else {
                val list = androidx.compose.foundation.lazy.rememberLazyListState()
                // New words start the list at the top, where the dictionary row and the best matches are. Without this
                // the list holds on to the old first result, and the rows that come in above it stay out of sight.
                LaunchedEffect(query, filter) { list.scrollToItem(0) }
                LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
                    // One quiet row finds your highlights by meaning, not only by their words. Not for a filtered search.
                    // "analyze", "deep" or "AI": your analyses, or how to set AI up.
                    if (!sq.hasFilters) analyzeResult(words)
                    // Ask, Everything about X, what AI did and what it found in your items.
                    if (!sq.hasFilters) knowledgeResults(words)
                    if (!sq.hasFilters) findByMeaning(words)
                    // One row looks the words up in the dictionary, spelled however.
                    if (!sq.hasFilters) lookUpWord(words)
                    // Keys must never repeat, or the list crashes: the same word twice in one caption line is two hits.
                    items(shown.distinctBy { it.key }, key = { it.key }) { h ->
                        Box {
                            HitRow(h, onLongClick = h.videoId.takeIf { it.isNotEmpty() }?.let { id -> { hold(h.key, id) } }) { open(h) }
                            if (h.videoId.isNotEmpty()) holdMenu(h.key, h.videoId)
                        }
                    }
                    otherAppsResults(others, words)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(bottom = 8.dp)) { ObsiSnackbar(it) }
        }
    }
    actionsFor?.let { id -> VideoActionsSheet(id, startStep = actionsStep, onDismiss = { actionsFor = null; actionsStep = null }) }
}

private fun kindLabel(k: HitKind) = when (k) {
    HitKind.Video -> "Videos"
    HitKind.Highlight -> "Highlights"
    HitKind.Text -> "In transcripts"
    HitKind.Playlist -> "Playlists"
    HitKind.Channel -> "Channels"
}

@Composable
private fun EmptyState(
    recent: List<String>,
    onRecent: (String) -> Unit,
    onFill: (String) -> Unit,
    onForget: (String) -> (() -> Unit),
    onClearRecent: () -> (() -> Unit),
    opens: List<SearchOpen>,
    onOpenRecent: (SearchOpen) -> Unit,
    onForgetOpen: (SearchOpen) -> (() -> Unit),
    undo: SearchUndo,
    videosWithHighlights: List<app.marginalia.data.SavedVideo>,
    onOpen: (Hit) -> Unit,
    snackbar: SnackbarHostState,
    /** The sheet's scope: outlives the rows and this empty view, so a deleted highlight's Undo stays once you type. */
    noticeScope: CoroutineScope,
) {
    val scheme = MaterialTheme.colorScheme
    val app = LocalApp.current
    val scope = noticeScope
    // A hold on a highlight opens the same menu as its card on the Highlights page, out of the row.
    var heldKey by remember { mutableStateOf<String?>(null) }
    var heldOpen by remember { mutableStateOf(false) }
    // The newest highlights, so the box is useful before you type anything.
    val latest = remember(videosWithHighlights) {
        videosWithHighlights.flatMap { v -> v.highlights.filter { it.text.isNotBlank() || it.note.isNotBlank() }.map { h -> v to h } }
            .sortedByDescending { (v, h) -> maxOf(h.createdAt, v.addedAt) }
            .take(6)
            .map { (v, h) ->
                Hit(
                    HitKind.Highlight, v.meta.title, YouTube.formatTime(h.startSec),
                    snippet = h.text.ifBlank { h.note }.take(140), videoId = v.meta.id, sec = h.startSec, color = h.color, id = h.id,
                )
            }
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        recentSearches(recent, undo, onSearch = onRecent, onFill = onFill, onForget = onForget, onClear = onClearRecent)
        recentOpens(
            opens, undo, onOpen = onOpenRecent, onForget = onForgetOpen,
            icon = { o ->
                when (o.kind) {
                    HitKind.Highlight.name -> Icons.Rounded.FormatQuote
                    HitKind.Text.name -> Icons.Rounded.Subject
                    HitKind.Playlist.name -> Icons.Rounded.QueueMusic
                    HitKind.Channel.name -> Icons.Rounded.Person
                    else -> Icons.Rounded.PlayCircle
                }
            },
        )
        if (latest.isNotEmpty()) {
            item("lh") {
                Text(
                    "Latest highlights", Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant,
                )
            }
            items(latest.distinctBy { it.key }, key = { "l" + it.key }) { h ->
                Box {
                    HitRow(h, onLongClick = { heldKey = h.key; heldOpen = true }) { onOpen(h) }
                    if (heldKey == h.key) {
                        val v = videosWithHighlights.firstOrNull { it.meta.id == h.videoId }
                        val mark = v?.highlights?.firstOrNull { it.id == h.id }
                        // Where it was among the video's highlights, so Undo puts it back in the same place.
                        val markAt = v?.highlights?.indexOfFirst { it.id == h.id } ?: -1
                        if (v != null && mark != null) HighlightHoldMenu(
                            HighlightSource(v.meta.id, v.meta.title, v.meta.author, v.addedAt, v.highlights), mark, YouTube.formatTime(mark.startSec),
                            expanded = heldOpen, onDismiss = { heldOpen = false },
                            onRemove = { app.library.edit(v.meta.id) { x -> x.copy(highlights = x.highlights.filterNot { it.id == mark.id }) } },
                            onRestore = { app.library.edit(v.meta.id) { x -> if (x.highlights.any { it.id == mark.id }) x else x.copy(highlights = x.highlights.toMutableList().apply { add(markAt.coerceIn(0, size), mark) }) } },
                            snackbar = snackbar,
                            saveShare = { VideoExport.highlightOptions(app, v.meta.id, mark) },
                            scope = scope,
                        )
                    }
                }
            }
        } else if (recent.isEmpty() && opens.isEmpty()) {
            item("none") {
                Text(
                    "Type a few letters of a title, a channel, or a phrase you highlighted. Use # to look only at tags, or a colon for filters like by: and is:new.",
                    Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HitRow(h: Hit, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        when (h.kind) {
            HitKind.Video -> AsyncImage(
                "https://i.ytimg.com/vi/${h.videoId}/mqdefault.jpg", null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 64.dp, height = 38.dp).clip(RoundedCornerShape(10.dp)).background(scheme.surfaceContainerHigh),
            )
            HitKind.Highlight -> {
                val c = HighlightColors.getOrNull(h.color)?.ui?.let { Color(it) } ?: scheme.primary
                // The colour you marked it in, the same bar as on the highlights page.
                Box(Modifier.padding(top = 3.dp).size(width = 4.dp, height = 34.dp).clip(RoundedCornerShape(2.dp)).background(c))
            }
            HitKind.Text -> Box(Modifier.padding(top = 3.dp).size(width = 4.dp, height = 34.dp).clip(RoundedCornerShape(2.dp)).background(scheme.outlineVariant))
            HitKind.Playlist -> Box(Modifier.size(38.dp).clip(CircleShape).background(scheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.QueueMusic, null, tint = scheme.onTertiaryContainer, modifier = Modifier.size(20.dp))
            }
            HitKind.Channel -> Box(Modifier.size(38.dp).clip(CircleShape).background(scheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Person, null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            if (h.kind == HitKind.Highlight || h.kind == HitKind.Text) {
                // The words come first, because they are what you were looking for.
                h.snippet?.let { s ->
                    Text(
                        buildAnnotatedString {
                            append(s)
                            h.snippetMatch?.let { r -> addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = scheme.primary), r.first, (r.last + 1).coerceAtMost(s.length)) }
                        },
                        style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    h.title + if (h.subtitle.isNotBlank()) " · " + h.subtitle else "",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            } else {
                Text(marked(h.title, h.matched, scheme.primary), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (h.subtitle.isNotBlank()) Text(
                    h.subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
