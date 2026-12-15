package app.marginalia.ui

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marginalia.data.ChannelSource
import app.marginalia.MarginaliaApp
import app.marginalia.data.ChannelVideo
import kotlinx.coroutines.launch

/** A channel's page: who it is, a Follow button, and its videos. Tap one to read it. */
@Composable
fun ChannelScreen(url: String, onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val subs by app.subscriptions.all.collectAsState()
    val library by app.library.videos.collectAsState()
    val cached = remember(url) { app.channelPages[url]?.takeIf { System.currentTimeMillis() - it.at < 15 * 60_000L } }
    var opened by remember(url) { mutableStateOf(cached?.opened) }
    var videos by remember(url) { mutableStateOf(cached?.videos.orEmpty()) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var more by remember(url) { mutableStateOf(cached?.more ?: false) }
    var loadingMore by remember(url) { mutableStateOf(false) }
    var query by androidx.compose.runtime.saveable.rememberSaveable(url) { mutableStateOf("") }
    var actionsFor by remember { mutableStateOf<String?>(null) }
    var actionsMeta by remember { mutableStateOf<app.marginalia.data.VideoMeta?>(null) }
    /** Null when not picking. Otherwise the videos picked so far, in the order picked. */
    var picked by remember(url) { mutableStateOf<List<String>?>(null) }
    androidx.activity.compose.BackHandler(enabled = picked != null) { picked = null }

    LaunchedEffect(url) {
        if (cached != null) return@LaunchedEffect
        runCatching { ChannelSource.open(app.youtube, url) }
            .onSuccess {
                opened = it; videos = it.videos; more = it.cursor.next != null
                app.channelPages[url] = MarginaliaApp.ChannelPage(it, videos, more, System.currentTimeMillis())
            }
            .onFailure { error = "Could not open that channel. Check your connection." }
    }

    actionsFor?.let { id -> VideoActionsSheet(id, pending = actionsMeta, onDismiss = { actionsFor = null }) }
    val inLibrary = remember(library) { library.map { it.meta.id }.toSet() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    OnChanged(query) { listState.scrollToItem(0) }
    val o = opened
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
                    Text(o?.channel?.name ?: "Channel", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (o != null) {
                item("head") {
                    val following = subs.any { it.url == o.channel.url }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(o.channel.avatar, 72)
                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(o.channel.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (o.subscribers > 0) Text(
                                    "${compactCount(o.subscribers)} subscribers",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (following) FilledTonalButton(onClick = {
                            app.subscriptions.remove(o.channel.url)
                            app.feed.forget(o.channel.url)
                        }, shapes = ButtonDefaults.shapes()) {
                            Icon(Icons.Rounded.Check, null, Modifier.padding(end = 6.dp)); Text("Following")
                        } else Button(onClick = {
                            app.subscriptions.add(o.channel)
                            app.feed.refresh(force = true)
                        }, shapes = ButtonDefaults.shapes()) { Text("Follow") }
                        if (o.description.isNotBlank()) Text(
                            o.description.trim(), maxLines = 3, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item("search") { SearchField(query, { query = it }, "Search this channel") }
                val shown = if (query.isBlank()) videos else videos.filter { matchesQuery(query, it.meta.title) }
                if (shown.isNotEmpty()) item("play") {
                    val toPlay = app.unwatched(shown.map { it.meta })
                    PlayAllRow(
                        if (toPlay.isEmpty()) null else if (toPlay.size == shown.size) "Play all" else "Play ${toPlay.size} unwatched",
                        onPlay = { app.playAll(toPlay)?.let { nav.openVideo(it) } },
                        onPick = { picked = emptyList() },
                    )
                }
                if (query.isNotBlank() && more) item("searching") {
                    Text(
                        "Looking through the rest of the channel…", Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(shown, key = { "cv" + it.meta.id }) { v ->
                    val options: () -> Unit = { actionsMeta = v.meta; actionsFor = v.meta.id }
                    ChannelVideoRow(
                        v, showChannel = false, saved = v.meta.id in inLibrary,
                        onOptions = options,
                        onQueue = { scope.launch { if (app.addToLibrary(v.meta.id)) { app.queue.add(v.meta.id); android.widget.Toast.makeText(ctx, "Added to the queue.", android.widget.Toast.LENGTH_SHORT).show() } } },
                        onLongClick = { picked = (picked ?: emptyList()).let { p -> if (v.meta.id in p) p - v.meta.id else p + v.meta.id } },
                        picked = picked?.let { v.meta.id in it },
                    ) {
                        val p = picked
                        if (p != null) picked = if (v.meta.id in p) p - v.meta.id else p + v.meta.id else nav.openVideo(v.meta.id)
                    }
                }
                if (shown.isEmpty() && !more) item("none") {
                    Text(if (query.isBlank()) "No videos found on this channel." else "No video matches \"$query\".", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (more) item("more") {
                    // Reaching the end of the list asks for the next page.
                    LaunchedEffect(videos.size) {
                        if (!loadingMore) {
                            loadingMore = true
                            val next = runCatching { ChannelSource.more(app.youtube, o.channel, o.cursor) }.getOrDefault(emptyList())
                            videos = (videos + next).distinctBy { it.meta.id }
                            more = o.cursor.next != null && next.isNotEmpty()
                            app.channelPages[url]?.let { it.videos = videos; it.more = more }
                            loadingMore = false
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                }
            } else item("wait") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error) else LoadingIndicator()
                }
            }
        }
        StatusBarScrim()
        val pickedMetas = { picked.orEmpty().mapNotNull { id -> videos.firstOrNull { it.meta.id == id }?.meta } }
        PickBar(
            picking = picked != null, count = picked?.size ?: 0,
            onCancel = { picked = null },
            onQueue = {
                app.queueAll(pickedMetas()); picked = null
                android.widget.Toast.makeText(ctx, "Added to the queue.", android.widget.Toast.LENGTH_SHORT).show()
            },
            onPlay = { val m = pickedMetas(); picked = null; app.playAll(m)?.let { nav.openVideo(it) } },
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}
