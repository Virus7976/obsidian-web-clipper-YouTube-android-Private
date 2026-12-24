package app.marginalia.ui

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marginalia.data.Channel
import app.marginalia.data.ChannelVideo
import app.marginalia.data.FeedState
import app.marginalia.data.SavedVideo
import app.marginalia.data.libraryIds
import app.marginalia.data.YouTube
import coil3.compose.AsyncImage

val FeedFilters = listOf("all" to "All", "new" to "New", "unwatched" to "Not watched", "library" to "In library")

/** The newest videos from the channels you follow: your channels across the top, then a tight list. */
fun LazyListScope.feedTab(
    query: String,
    subs: List<Channel>,
    feed: FeedState,
    busy: Boolean,
    library: List<SavedVideo>,
    /** The last check reached no channel. */
    failed: Boolean = false,
    filter: String,
    onFilter: (String) -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onOptions: (String) -> Unit,
    onQueue: (String) -> Unit,
    onFind: () -> Unit,
    /** Null when not picking. Otherwise the videos picked so far. */
    picked: Set<String>? = null,
    onPick: (String) -> Unit = {},
    onStartPick: () -> Unit = {},
    onPlayAll: (List<app.marginalia.data.VideoMeta>) -> Unit = {},
    unwatched: (List<app.marginalia.data.VideoMeta>) -> List<app.marginalia.data.VideoMeta> = { it },
    /** Hides a video from the feed. With it, a row swipes left to hide and right to queue. */
    onHide: ((String) -> Unit)? = null,
    /** Checks for new videos now: a tap on the "Updated" line, for anyone who does not pull down. */
    onRefresh: (() -> Unit)? = null,
    /** A hold on a row: opens [holdMenu] out of that row. Null opens [onOptions], the full sheet. */
    onHold: ((String) -> Unit)? = null,
    holdMenu: (@Composable (String) -> Unit)? = null,
) {
    if (subs.isEmpty()) {
        item("feed-empty") {
            EmptyState(
                Icons.Rounded.Subscriptions, "Follow a channel",
                "Its newest videos show up here. Search for a channel, hold a video and tap Go to the channel, or import your subscriptions from YouTube or NewPipe.",
                action = "Find or import", onAction = onFind,
            )
        }
        return
    }
    item("feed-channels") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(subs, key = { it.url }) { c ->
                Column(
                    Modifier.width(84.dp).clip(RoundedCornerShape(18.dp)).clickable { onOpenChannel(c.url) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Avatar(c.avatar, 68)
                    Text(
                        c.name, Modifier.padding(top = 6.dp).fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
    item("feed-filters") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            MenuChip(FeedFilters.map { (id, label) -> MenuChoice(id, label) }, filter, onFilter)
        }
    }
    item("feed-status") {
        Text(
            when {
                busy -> "Checking for new videos…"
                failed -> "Could not check. You may be offline."
                feed.updatedAt == 0L -> "Pull down to check for new videos."
                else -> "Updated ${ago(feed.updatedAt)}. Pull down to check again."
            },
            if (onRefresh != null && !busy) Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Check now", onClick = onRefresh).padding(horizontal = 12.dp, vertical = 6.dp)
            else Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val byId = library.associateBy { it.meta.id }
    val inLibrary = libraryIds(library)
    val hidden = feed.hidden.toHashSet()
    val shown = feed.items.filter { v ->
        v.meta.id !in hidden && matchesQuery(query, v.meta.title, v.channelName) && when (filter) {
            "new" -> v.meta.id !in inLibrary
            "unwatched" -> byId[v.meta.id]?.done != true
            "library" -> v.meta.id in inLibrary
            else -> true
        }
    }
    val toPlay = unwatched(shown.take(150).map { it.meta })
    if (shown.isNotEmpty()) item("feed-play") {
        PlayAllRow(if (toPlay.isEmpty()) null else "Play ${toPlay.size} unwatched", onPlay = { onPlayAll(toPlay) })
    }
    if (shown.isEmpty() && !busy && feed.updatedAt != 0L) {
        item("feed-none") {
            Text(
                if (query.isNotBlank()) "Nothing in the feed matches \"$query\"." else "Nothing here. Pull down to check again.",
                Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    items(shown.take(150), key = { "f" + it.meta.id }) { v ->
        val mine = byId[v.meta.id]
        val frac = if (mine != null && v.meta.durationSec > 0) (mine.positionSec / v.meta.durationSec).toFloat().coerceIn(0f, 1f) else 0f
        // Swipe right to queue it, left to hide it from the feed (with Undo). Off while picking several.
        Box {
        SwipeRow(
            start = SwipeAction("Queue", Icons.AutoMirrored.Rounded.PlaylistAdd) { onQueue(v.meta.id) },
            end = onHide?.let { hide -> SwipeAction("Hide", Icons.Rounded.VisibilityOff) { hide(v.meta.id) } },
            enabled = picked == null,
        ) {
        ChannelVideoRow(
            v, showChannel = true, saved = v.meta.id in inLibrary,
            avatar = subs.firstOrNull { it.url == v.channelUrl }?.avatar.orEmpty(),
            progress = frac,
            onOptions = { onOptions(v.meta.id) }, onQueue = { onQueue(v.meta.id) },
            // Hold opens the video's actions, like everywhere; Select in there starts picking several.
            onLongClick = { if (picked != null) onPick(v.meta.id) else (onHold ?: onOptions)(v.meta.id) },
            onChannel = v.channelUrl.takeIf { it.isNotBlank() && picked == null }?.let { url -> { onOpenChannel(url) } },
            picked = picked?.let { v.meta.id in it },
        ) { if (picked != null) onPick(v.meta.id) else onOpenVideo(v.meta.id) }
        }
        holdMenu?.invoke(v.meta.id)
        }
    }
}

/**
 * One video as a wide picture with the facts beside it. Pass [onOptions] for the three-dot button.
 */
@Composable
fun ChannelVideoRow(
    v: ChannelVideo,
    showChannel: Boolean,
    saved: Boolean,
    avatar: String = "",
    progress: Float = 0f,
    onOptions: (() -> Unit)? = null,
    onQueue: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    /** Set to open the channel when its picture or name is tapped, not the video. */
    onChannel: (() -> Unit)? = null,
    /** Null when not picking. Otherwise whether this one is picked: a tick shows on the picture. */
    picked: Boolean? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(120.dp)) {
            AsyncImage(
                v.meta.thumb, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().androidxAspect().clip(RoundedCornerShape(Radius.thumb)),
            )
            if (v.meta.durationSec > 0) Text(
                YouTube.formatTime(v.meta.durationSec.toDouble()),
                Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall, color = Color.White,
            )
            if (picked != null) Box(
                Modifier.matchParentSize().clip(RoundedCornerShape(Radius.thumb))
                    .background(if (picked) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else Color(0x33000000)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape)
                        .background(if (picked) MaterialTheme.colorScheme.primary else Color(0x99000000)),
                    contentAlignment = Alignment.Center,
                ) { if (picked) Icon(Icons.Rounded.Check, "Picked", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimary) }
            }
            if (progress > 0f) Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp).height(4.dp)
                    .clip(CircleShape).background(Color(0x66000000)),
            ) { Box(Modifier.fillMaxWidth(progress).height(4.dp).background(MaterialTheme.colorScheme.primary)) }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(v.meta.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            // One quiet line of facts. The channel name opens the channel when that is set.
            val facts = listOfNotNull(
                v.channelName.takeIf { showChannel && it.isNotBlank() },
                v.ago.takeIf { it.isNotBlank() },
                "Saved".takeIf { saved },
            ).joinToString(" \u00b7 ")
            if (facts.isNotBlank()) Text(
                facts, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = if (onChannel != null && showChannel) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onChannel) else Modifier,
            )
        }
        // One quiet three-dot button at the end, like every other list. Everything else is in its menu.
        if (onOptions != null && picked == null) MoreButton(onClick = onOptions)
    }
}

/** "Play all" above a list of videos. [playLabel] null hides it: nothing left to watch. Hold a video to pick. */
@Composable
fun PlayAllRow(playLabel: String?, onPlay: () -> Unit) {
    if (playLabel == null) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(onClick = onPlay, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
            Row(Modifier.padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.padding(end = 6.dp).size(18.dp))
                Text(playLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** "3 min ago", "2 h ago". */
fun ago(whenMs: Long): String {
    val m = ((System.currentTimeMillis() - whenMs) / 60_000L).coerceAtLeast(0)
    return when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 24 * 60 -> "${m / 60} h ago"
        else -> "${m / (24 * 60)} d ago"
    }
}
