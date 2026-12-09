package app.marginalia.ui

import app.obsi.core.ui.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.marginalia.data.ChannelSource
import app.marginalia.data.YouTube
import app.marginalia.player.PlayerHost
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Copies the video's link, at [atSec], and says so. */
internal fun copyVideoLink(ctx: android.content.Context, id: String, atSec: Double = 0.0) {
    val clip = ctx.getSystemService(android.content.ClipboardManager::class.java)
    clip?.setPrimaryClip(android.content.ClipData.newPlainText("YouTube link", youTubeLink(id, atSec)))
    android.widget.Toast.makeText(ctx, if (atSec >= 5) "Copied the link at ${YouTube.formatTime(atSec)}." else "Copied the link.", android.widget.Toast.LENGTH_SHORT).show()
}

/** What the speed menu offers, as YouTube does. */
internal val PlaybackSpeeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

internal fun speedText(s: Float) = "${s}x".replace(".0x", "x")

/** "Off", "12:30 left" or "End of video", for the menu row. */
internal fun sleepText(at: Long, now: Long = System.currentTimeMillis()): String = when {
    at == PlayerHost.SLEEP_AT_END.toLong() -> "End of video"
    at > now -> ((at - now) / 1000).let { "%d:%02d left".format(it / 60, it % 60) }
    else -> "Off"
}

/** Speed, sleep timer and loop, in one sheet. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackSheet(host: PlayerHost, onDismiss: () -> Unit) {
    val ps by host.state.collectAsState()
    val sleepAt by host.sleepAt.collectAsState()
    val loop by host.loop.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleepAt) { while (sleepAt > 0) { now = System.currentTimeMillis(); delay(1000) } }
    val scheme = MaterialTheme.colorScheme
    SmoothSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Speed", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaybackSpeeds.forEach { s ->
                    FilterChip(selected = ps.speed == s, onClick = { host.setSpeed(s) }, label = { Text(if (s == 1f) "Normal" else speedText(s)) })
                }
            }
            Spacer(Modifier.size(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sleep timer", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (sleepAt != 0L) Text(sleepText(sleepAt, now), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val picks = listOf(0 to "Off", 10 to "10 min", 15 to "15 min", 20 to "20 min", 30 to "30 min", 45 to "45 min", 60 to "1 hour", PlayerHost.SLEEP_AT_END to "End of video")
                picks.forEach { (m, label) ->
                    val on = when (m) {
                        0 -> sleepAt == 0L
                        PlayerHost.SLEEP_AT_END -> sleepAt == PlayerHost.SLEEP_AT_END.toLong()
                        else -> false
                    }
                    FilterChip(selected = on, onClick = { host.setSleep(m) }, label = { Text(label) })
                }
            }
            Spacer(Modifier.size(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Loop this video", style = MaterialTheme.typography.titleMedium)
                    Text("It starts again when it ends.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                Switch(checked = loop, onCheckedChange = { host.setLoop(it) })
            }
        }
    }
}

private val TimeInText = Regex("""(?<![\d:])(\d{1,2}:)?\d{1,2}:\d{2}(?![\d:])""")

private fun secondsOf(t: String): Double = t.split(':').fold(0.0) { acc, p -> acc * 60 + (p.toIntOrNull() ?: 0) }

private fun countText(n: Int): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0).replace(".0M", "M")
    n >= 1_000 -> "%.1fK".format(n / 1_000.0).replace(".0K", "K")
    else -> n.toString()
}

/** The replies opened under one comment. */
private data class Thread(
    val items: List<ChannelSource.Comment> = emptyList(),
    val next: org.schabi.newpipe.extractor.Page? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
)

/** One comment, or a reply when [small]. Its reply count opens the replies when [onReplies] is set. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentRow(
    c: ChannelSource.Comment, durationSec: Double, onSeek: (Double) -> Unit, onDismiss: () -> Unit,
    small: Boolean = false, onReplies: (() -> Unit)? = null, repliesOpen: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = if (small) 8.dp else 10.dp)) {
        AsyncImage(c.avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.size(if (small) 24.dp else 32.dp).clip(CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                listOfNotNull(if (c.pinned) "Pinned" else null, c.author, c.ago.takeIf { it.isNotBlank() }).joinToString("  ·  "),
                style = MaterialTheme.typography.labelMedium,
                color = if (c.byOwner) scheme.primary else scheme.onSurfaceVariant,
            )
            Text(c.text, style = MaterialTheme.typography.bodyMedium)
            val times = remember(c.text) {
                TimeInText.findAll(c.text).map { it.value }.distinct()
                    .filter { durationSec <= 0 || secondsOf(it) <= durationSec }.take(6).toList()
            }
            if (times.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                times.forEach { t -> AssistChip(onClick = { onSeek(secondsOf(t)); onDismiss() }, label = { Text("Go to $t") }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (c.likes > 0) Text("${countText(c.likes)} likes", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                if (c.replies > 0) {
                    if (c.likes > 0) Text("  ·  ", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    val label = if (repliesOpen) "Hide replies" else "${countText(c.replies)} ${if (c.replies == 1) "reply" else "replies"}"
                    if (onReplies != null) Text(
                        label, style = MaterialTheme.typography.labelSmall, color = scheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = label, onClick = onReplies).padding(horizontal = 4.dp, vertical = 8.dp),
                    ) else Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** The comments under a video. A time in a comment, like 3:15, jumps there. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CommentsSheet(videoId: String, durationSec: Double, onSeek: (Double) -> Unit, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val items = remember(videoId) { mutableStateListOf<ChannelSource.Comment>() }
    var next by remember(videoId) { mutableStateOf<org.schabi.newpipe.extractor.Page?>(null) }
    var loading by remember(videoId) { mutableStateOf(true) }
    var failed by remember(videoId) { mutableStateOf(false) }
    fun load(more: Boolean) {
        loading = true; failed = false
        scope.launch {
            runCatching { ChannelSource.comments(app.youtube, videoId, if (more) next else null) }
                .onSuccess { items.addAll(it.items); next = it.next }
                .onFailure { failed = true }
            loading = false
        }
    }
    LaunchedEffect(videoId) { load(false) }
    // Replies, per comment: shown under it once you tap its reply count.
    val threads = remember(videoId) { androidx.compose.runtime.mutableStateMapOf<ChannelSource.Comment, Thread>() }
    fun loadReplies(c: ChannelSource.Comment) {
        val t = threads[c] ?: return
        val page = (if (t.items.isEmpty()) c.repliesPage else t.next) ?: return
        threads[c] = t.copy(loading = true, failed = false)
        scope.launch {
            runCatching { ChannelSource.replies(app.youtube, videoId, page) }
                .onSuccess { r -> threads[c]?.let { threads[c] = it.copy(items = it.items + r.items, next = r.next, loading = false) } }
                .onFailure { threads[c]?.let { threads[c] = it.copy(loading = false, failed = true) } }
        }
    }
    fun toggle(c: ChannelSource.Comment) {
        if (threads.containsKey(c)) threads.remove(c) else { threads[c] = Thread(); loadReplies(c) }
    }
    SmoothSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Comments", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            items(items, key = null) { c ->
                val open = threads[c]
                CommentRow(c, durationSec, onSeek, onDismiss, onReplies = if (c.repliesPage != null) ({ toggle(c) }) else null, repliesOpen = open != null)
                // Its replies open right under it, a little in, like a drawer out of the comment you tapped.
                androidx.compose.animation.AnimatedVisibility(open != null) {
                    val t = open ?: return@AnimatedVisibility
                    Column(Modifier.padding(start = 44.dp)) {
                        t.items.forEach { r -> CommentRow(r, durationSec, onSeek, onDismiss, small = true) }
                        when {
                            t.loading -> Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(Modifier.size(22.dp)) }
                            t.failed -> TextButton(onClick = { loadReplies(c) }) { Text("Could not load the replies. Try again") }
                            t.next != null -> TextButton(onClick = { loadReplies(c) }) { Text("More replies") }
                        }
                    }
                }
            }
            item {
                when {
                    loading -> Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
                    failed -> Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Could not load the comments.", Modifier.weight(1f), color = scheme.error)
                        TextButton(onClick = { load(items.isNotEmpty()) }) { Text("Try again") }
                    }
                    items.isEmpty() -> Text("No comments, or they are turned off.", Modifier.padding(vertical = 12.dp), color = scheme.onSurfaceVariant)
                    next != null -> TextButton(onClick = { load(true) }, modifier = Modifier.fillMaxWidth()) { Text("More comments") }
                }
            }
        }
    }
}
