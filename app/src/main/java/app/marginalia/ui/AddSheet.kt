package app.marginalia.ui
import app.marginalia.data.MusicLink
import app.obsi.core.youtube.YouTubeAccount
import app.marginalia.data.SubsImport
import app.marginalia.data.Channel

import androidx.compose.material.icons.rounded.Movie
import app.obsi.core.movie.Movies
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Subscriptions
import app.obsi.core.data.HttpWords
import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marginalia.data.ChannelSource
import app.obsi.core.data.Playlist
import app.marginalia.data.PlaylistImport
import app.marginalia.data.SavedVideo
import app.marginalia.data.YouTube
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One pop-up for everything you can add: a video link, a playlist link, a channel link, or words to
 * search for. A video opens in the reader at once, so there is no second button to reach.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheet(initial: String?, onDismiss: () -> Unit, onPlaylist: (String) -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf(initial.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    /** The error is one that signing in may fix: the error line carries a Sign in button. */
    var errorSignIn by remember { mutableStateOf(false) }
    /** Hold on a video result opens its actions, like everywhere. */
    var actionsFor by remember { mutableStateOf<app.marginalia.data.VideoMeta?>(null) }
    var hits by remember { mutableStateOf<List<ChannelSource.Hit>?>(null) }
    val focus = remember { FocusRequester() }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    /** The channels the last import added, for its line and Undo. */
    var imported by remember { mutableStateOf<List<Channel>?>(null) }
    var importNote by remember { mutableStateOf<String?>(null) }
    // Your subscriptions from YouTube (Takeout), NewPipe or any OPML file.
    val pickSubs = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        error = null
        importNote = null
        scope.launch {
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { SubsImport.read(it) } }.getOrNull()
            }.orEmpty()
            busy = false
            if (found.isEmpty()) { error = "No channels in that file. Pick subscriptions.csv (or the zip) from Google Takeout, or a NewPipe or OPML export."; return@launch }
            val added = app.subscriptions.addAll(found)
            imported = added
            importNote = if (added.isEmpty()) "You already follow all ${found.size} channels in that file."
            else "Following ${added.size} more channel${if (added.size == 1) "" else "s"}. Their new videos are in Feed."
            if (added.isNotEmpty()) app.feed.refresh(force = true)
        }
    }

    fun go(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val link = ChannelSource.firstUrl(text)
        error = null
        errorSignIn = false
        hits = null
        val id = YouTube.extractId(text)
        fun search() {
            busy = true
            scope.launch {
                runCatching { ChannelSource.search(app.youtube, text) }
                    .onSuccess { hits = it; if (it.isEmpty()) error = "Nothing found." }
                    .onFailure { error = "Search did not work. Check your connection." }
                busy = false
            }
        }
        when {
            // Just an id, no link: open it only if YouTube knows it. Otherwise search for the words.
            id != null && YouTube.isBareId(text) -> {
                busy = true
                scope.launch {
                    val found = runCatching { app.youtube.preview(id) }.isSuccess
                    busy = false
                    if (found) { nav.openVideo(id); onDismiss() } else search()
                }
            }
            id != null -> { nav.openVideo(id); onDismiss() }
            // Like Grayjay: a playlist link becomes one of your own playlists at once, and opens.
            PlaylistImport.isPlaylistLink(text) -> {
                val listId = PlaylistImport.listId(text)!!
                busy = true
                scope.launch {
                    // A private playlist, Liked videos or Watch later is read as the signed-in account.
                    val signedIn = app.account.signedIn
                    runCatching { PlaylistImport.fetch(app.youtube, app.account, listId) }
                        .onSuccess { onPlaylist(app.savePlaylist(listId, it)); onDismiss() }
                        .onFailure { e -> PlaylistImport.failure(signedIn, e).let { error = it.said; errorSignIn = it.signIn } }
                    busy = false
                }
            }
            ChannelSource.isChannelLink(text) -> { nav.openChannel(link ?: text); onDismiss() }
            // A song from Spotify, Apple Music, SoundCloud and the like: the same song on YouTube.
            link != null && Links.isMusicLink(link) -> {
                busy = true
                scope.launch {
                    val found = MusicLink.find(app.youtube.http, link)
                    busy = false
                    val vid = found.videoId
                    val words = found.words
                    when {
                        vid != null -> { nav.openVideo(vid); onDismiss() }
                        words != null -> { input = words; go(words) }
                        else -> error = "Could not find that song on YouTube. Type its name to search."
                    }
                }
            }
            // A web page, a podcast or a file link: the Obsi app that reads it opens it, when it is on the phone.
            link != null -> { if (Links.passOn(ctx, text)) onDismiss() else error = "That is not a YouTube link. Paste a YouTube link, a song link, or words to search." }
            else -> search()
        }
    }

    LaunchedEffect(Unit) {
        if (!initial.isNullOrBlank()) go(initial)
        else { sheet.awaitOpen(); runCatching { focus.requestFocus() } }
    }

    SmoothSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetHeader("Add")
            SearchField(
                input,
                { new ->
                    // A pasted link goes at once; words wait for Search.
                    val pasted = new.length - input.length > 8 && ChannelSource.firstUrl(new) != null
                    input = new
                    if (new.isEmpty()) { error = null; hits = null }
                    if (pasted) go(new)
                },
                "Paste a link, or search YouTube",
                Modifier.focusRequester(focus),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(
                    "Paste and go",
                    {
                        val text = readClip(ctx)
                        if (text.isNullOrBlank()) error = "The clipboard is empty." else { input = text; go(text) }
                    },
                    Modifier.weight(1f), tone = PillTone.Quiet,
                )
                if (input.isNotBlank() && !busy) PillButton("Search", { go(input) }, Modifier.weight(1f))
            }
            // Movies are not on YouTube: their own way in, only while nothing is typed. While one plays, Mark quote
            // catches the line at once; otherwise start one, or open the films and quotes you have.
            if (input.isBlank() && !busy) GroupCard {
                val watching = Movies.store(ctx).active
                if (watching != null) {
                    ListRow(
                        "Mark quote", if (PrivateMovies.isPrivate(watching)) "In the film playing now" else "In ${watching.label}",
                        Icons.Rounded.Movie, onClick = { onDismiss(); catchQuote(ctx, nav) },
                    )
                    ListRow(Icons.Rounded.FormatQuote, "Open the film's quotes") { onDismiss(); nav.openMovie(watching.id) }
                } else {
                    ListRow(Icons.Rounded.Movie, "Mark quotes in a movie", subtitle = "Pick the film, then tap Mark quote as a line lands") { onDismiss(); nav.startMovie() }
                    if (Movies.store(ctx).movies.value.isNotEmpty()) {
                        ListRow(Icons.Rounded.FormatQuote, "Movies and quotes") { onDismiss(); nav.openMovies() }
                    }
                }
                ListRow(Icons.Rounded.Subscriptions, "Import subscriptions", subtitle = "From YouTube, NewPipe or an OPML file") {
                    pickSubs.launch(arrayOf("*/*"))
                }
            }
            importNote?.let { note ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(note, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    val added = imported.orEmpty()
                    if (added.isNotEmpty()) androidx.compose.material3.TextButton(onClick = {
                        app.subscriptions.removeAll(added.mapTo(HashSet()) { it.url })
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) { added.forEach { app.feed.forget(it.url) } }
                        imported = null
                        importNote = null
                    }) { Text("Undo") }
                }
            }
            if (busy) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            error?.let { said ->
                if (!errorSignIn) Text(said, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(said, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    // After signing in, paste the link again: it is read as the account then.
                    TextButton(onClick = { app.account.openSignIn.value = true; onDismiss() }) { Text(YouTubeAccount.SIGN_IN) }
                }
            }

            hits?.takeIf { it.isNotEmpty() }?.let { list ->
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(list, key = { h -> when (h) { is ChannelSource.Hit.Chan -> "c" + h.channel.url; is ChannelSource.Hit.Vid -> "v" + h.video.meta.id; is ChannelSource.Hit.Plist -> "p" + h.playlist.id } }) { h ->
                        when (h) {
                            is ChannelSource.Hit.Chan -> Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { nav.openChannel(h.channel.url); onDismiss() }.padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(h.channel.avatar, 48)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(h.channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (h.subscribers > 0) "Channel · ${compactCount(h.subscribers)} subscribers" else "Channel",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            is ChannelSource.Hit.Vid -> Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).combinedClickable(
                                    onLongClick = { actionsFor = h.video.meta },
                                    onClick = { nav.openVideo(h.video.meta.id); onDismiss() },
                                ).padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    h.video.meta.thumb, null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.width(96.dp).androidxAspect().clip(RoundedCornerShape(12.dp)),
                                )
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(h.video.meta.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    Text(h.video.channelName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            is ChannelSource.Hit.Plist -> Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { nav.openPlaylist(h.playlist.id); onDismiss() }.padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PlaylistPicture(h.playlist, Modifier.width(96.dp), small = true)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(h.playlist.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        listOf("Playlist", h.playlist.author, if (h.playlist.count >= 0) videoCount(h.playlist.count.toInt()) else "").filter { it.isNotBlank() }.joinToString(" · "),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    actionsFor?.let { m -> VideoActionsSheet(m.id, pending = m, onDismiss = { actionsFor = null }) }
}

/** A round picture, or a plain disc when there is none. */
@Composable
fun Avatar(url: String, size: Int) {
    if (url.isBlank()) Box(Modifier.size(size.dp).clip(CircleShape).then(Modifier), contentAlignment = Alignment.Center) {
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = CircleShape, modifier = Modifier.size(size.dp)) {}
    } else AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size.dp).clip(CircleShape))
}

/** 1200 becomes 1.2K, 3400000 becomes 3.4M. */
fun compactCount(n: Long): String = when {
    n >= 1_000_000_000 -> "%.1fB".format(n / 1e9).replace(".0", "")
    n >= 1_000_000 -> "%.1fM".format(n / 1e6).replace(".0", "")
    n >= 1_000 -> "%.1fK".format(n / 1e3).replace(".0", "")
    else -> n.toString()
}

internal fun readClip(ctx: Context): String? {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
}
