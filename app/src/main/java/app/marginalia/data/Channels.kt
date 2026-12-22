package app.marginalia.data

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.File

/** A YouTube channel you follow. [url] is the stable channel/UC... address. */
@Serializable
data class Channel(val url: String, val name: String, val avatar: String = "", val subscribedAt: Long = 0L)

/** One video as listed on a channel page or in the feed. Not in the library until you open it. */
@Serializable
data class ChannelVideo(
    val meta: VideoMeta,
    val channelUrl: String = "",
    val channelName: String = "",
    val publishedMs: Long = 0L,
    val ago: String = "",
    /** How many times it was watched on YouTube, or -1 when YouTube does not say. */
    val views: Long = -1,
)

/** A YouTube playlist as listed on a channel page or in search. [count] is -1 when YouTube does not say. */
@Serializable
data class YtPlaylist(val id: String, val title: String, val thumb: String = "", val count: Long = -1, val author: String = "")

@Serializable
data class FeedState(
    val items: List<ChannelVideo> = emptyList(),
    val updatedAt: Long = 0L,
    /** Videos you hid from the feed. They stay hidden when the feed is checked again. */
    val hidden: List<String> = emptyList(),
)

class Subscriptions(context: Context) : JsonFileStore<List<Channel>>(File(context.filesDir, "subscriptions.json")) {
    private val _state = MutableStateFlow(readOrNull().orEmpty())
    val all: StateFlow<List<Channel>> = _state.asStateFlow()

    override fun encode(value: List<Channel>) = storeJson.encodeToString(ListSerializer(Channel.serializer()), value)
    override fun decode(text: String) = storeJson.decodeFromString(ListSerializer(Channel.serializer()), text)

    fun has(url: String) = _state.value.any { it.url == url }

    /** Puts in the whole list at once (another device's changes). */
    fun replaceAll(list: List<Channel>) {
        _state.value = list
        persist(list)
    }

    fun add(c: Channel) {
        _state.update { list -> if (list.any { it.url == c.url }) list else listOf(c.copy(subscribedAt = System.currentTimeMillis())) + list }
        persist(_state.value)
    }

    fun remove(url: String) {
        _state.update { list -> list.filterNot { it.url == url } }
        persist(_state.value)
    }

    /** Follows every channel of an imported list that is not followed yet. Gives back the ones added. */
    fun addAll(list: List<Channel>): List<Channel> {
        val now = System.currentTimeMillis()
        val fresh = SubsImport.newOnes(list, _state.value).map { it.copy(subscribedAt = now) }
        if (fresh.isEmpty()) return fresh
        _state.update { it + fresh }
        persist(_state.value)
        return fresh
    }

    /** Stops following [urls] at once, for Undo after an import. */
    fun removeAll(urls: Set<String>) {
        _state.update { list -> list.filterNot { it.url in urls } }
        persist(_state.value)
    }

    /**
     * Fills in a missing name or picture from what a check of the channel found. An imported channel can come
     * with no name, and never comes with a picture. [found] lines up with [asked]; null is a channel that failed.
     */
    fun fillIn(asked: List<Channel>, found: List<Channel?>) {
        val better = asked.indices.mapNotNull { i ->
            val a = asked[i]
            val f = found.getOrNull(i) ?: return@mapNotNull null
            if ((a.name.isBlank() && f.name.isNotBlank()) || (a.avatar.isBlank() && f.avatar.isNotBlank())) a.url to f else null
        }.toMap()
        if (better.isEmpty()) return
        _state.update { list -> list.map { c -> better[c.url]?.let { f -> c.copy(name = c.name.ifBlank { f.name }, avatar = c.avatar.ifBlank { f.avatar }) } ?: c } }
        persist(_state.value)
    }
}

/** The newest videos from every channel you follow, newest first. Kept on disk so it opens at once. */
class FeedStore(context: Context, private val subs: Subscriptions, private val yt: YouTube) :
    JsonFileStore<FeedState>(File(context.filesDir, "feed.json")) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    // Read off the main thread, so a long feed does not hold up the app's start. Changes wait for it.
    private val ready = java.util.concurrent.CountDownLatch(1)
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state.asStateFlow()

    init {
        Thread({
            try { runCatching { readOrNull() }.getOrNull()?.let { _state.value = it } } finally { ready.countDown() }
        }, "feed-read").start()
    }
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    override fun encode(value: FeedState) = storeJson.encodeToString(FeedState.serializer(), value)
    override fun decode(text: String) = storeJson.decodeFromString(FeedState.serializer(), text)

    private val _failed = MutableStateFlow(false)
    /** True when the last check reached no channel at all, for example with no network. */
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    /** A follow came in while a check ran: one more check runs when it ends. */
    private var again = false
    /** The channels the feed was last checked for. A new one is checked at once, whatever the age. */
    private var checkedFor: Set<String> = emptySet()

    /** Fetches again when the feed is older than [maxAgeMs], or always when [force]. */
    fun refresh(force: Boolean = false, maxAgeMs: Long = 30 * 60_000L) {
        // The saved feed is still being read: check once it is, so its age is known.
        if (ready.count > 0) {
            scope.launch { withContext(Dispatchers.IO) { ready.await() }; refresh(force, maxAgeMs) }
            return
        }
        val channels = subs.all.value
        // Only a channel you just followed needs a check. One you stopped following is dropped by [forget].
        val added = checkedFor.isNotEmpty() && channels.any { it.url !in checkedFor }
        if (_busy.value) { if (added || force) again = true; return }
        if (channels.isEmpty()) { _state.value = FeedState(); persist(_state.value); _failed.value = false; return }
        if (!force && !added && System.currentTimeMillis() - _state.value.updatedAt < maxAgeMs) {
            checkedFor = channels.map { it.url }.toSet()
            return
        }
        _busy.value = true
        checkedFor = channels.map { it.url }.toSet()
        scope.launch {
            val gate = Semaphore(4)
            val got = withContext(Dispatchers.IO) {
                channels.map { c ->
                    async { gate.withPermit { runCatching { ChannelSource.latestWithChannel(yt, c, 12) }.getOrNull() } }
                }.awaitAll()
            }
            val fetched = got.map { it?.second }
            subs.fillIn(channels, got.map { it?.first })
            _state.value = afterRefresh(_state.value, channels, fetched, System.currentTimeMillis())
            persist(_state.value)
            _failed.value = fetched.all { it == null }
            _busy.value = false
            if (again) { again = false; refresh(force = true) }
        }
    }

    companion object {
        /**
         * The feed after a check. A channel that failed keeps what the feed already had for it. The time of the
         * last check moves only when at least one channel answered, so "Updated just now" is never a lie.
         */
        fun afterRefresh(old: FeedState, channels: List<Channel>, fetched: List<List<ChannelVideo>?>, now: Long): FeedState {
            val merged = channels.flatMapIndexed { i, c -> fetched.getOrNull(i) ?: old.items.filter { it.channelUrl == c.url } }
            val sorted = merged.distinctBy { it.meta.id }.sortedByDescending { it.publishedMs }
            val ids = sorted.mapTo(HashSet()) { it.meta.id }
            // A hidden video that left the feed is forgotten, so the list does not grow for ever.
            return FeedState(sorted, if (fetched.any { it != null }) now else old.updatedAt, old.hidden.filter { it in ids })
        }
    }

    /** Hides one video from the feed. */
    fun hide(id: String) {
        ready.await()
        _state.update { if (id in it.hidden) it else it.copy(hidden = it.hidden + id) }
        persist(_state.value)
    }

    /** Shows a hidden video again. */
    fun unhide(id: String) {
        ready.await()
        _state.update { it.copy(hidden = it.hidden - id) }
        persist(_state.value)
    }

    /** Drops a channel's videos from the feed right away. */
    fun forget(channelUrl: String) {
        ready.await()
        _state.update { it.copy(items = it.items.filterNot { v -> v.channelUrl == channelUrl }) }
        persist(_state.value)
    }
}

/** Reads channels, their videos and YouTube search with NewPipe Extractor. Always call off the main thread. */
object ChannelSource {
    /** The first page of a channel's Videos tab, and how to get the next one. */
    class Cursor(val tab: ListLinkHandler?, var next: Page?)

    class Opened(
        val channel: Channel, val subscribers: Long, val description: String, val videos: List<ChannelVideo>, val cursor: Cursor,
        val verified: Boolean = false, val banner: String = "", val handle: String = "",
        /** The other tabs the channel has, in YouTube's order: Shorts, Live, Playlists. */
        val tabs: List<Tab> = emptyList(),
    )

    /** One tab on a channel page. [kind] is one of ChannelTabs' names. */
    class Tab(val kind: String, val handler: ListLinkHandler) {
        val label: String get() = when (kind) {
            ChannelTabs.SHORTS -> "Shorts"
            ChannelTabs.LIVESTREAMS -> "Live"
            ChannelTabs.PLAYLISTS -> "Playlists"
            else -> "Videos"
        }
    }

    /** One page of a tab: videos, or playlists for the Playlists tab. [next] is null on the last page. */
    class TabPage(val videos: List<ChannelVideo>, val playlists: List<YtPlaylist>, val next: Page?)

    sealed interface Hit {
        data class Chan(val channel: Channel, val subscribers: Long) : Hit
        data class Vid(val video: ChannelVideo) : Hit
        data class Plist(val playlist: YtPlaylist) : Hit
    }

    private val channelLink = Regex("youtube\\.com/(channel/UC[A-Za-z0-9_-]+|@[A-Za-z0-9_.-]+|c/[^/?#\\s]+|user/[^/?#\\s]+)", RegexOption.IGNORE_CASE)

    fun isChannelLink(text: String): Boolean = YouTube.extractId(text) == null && channelLink.containsMatchIn(text)

    /** The first link in a block of text, as YouTube's Share gives it ("Title https://..."). */
    fun firstUrl(text: String): String? = Regex("https?://[^\\s]+").find(text)?.value

    private fun avatarOf(images: List<org.schabi.newpipe.extractor.Image>?): String =
        images.orEmpty().maxByOrNull { it.width.coerceAtLeast(0) }?.url ?: images?.firstOrNull()?.url.orEmpty()

    private fun normal(url: String) = url.trim().trimEnd('/')

    /** [any] keeps Shorts and live streams too, for the tabs that hold only those. */
    fun video(i: StreamInfoItem, fallbackChannel: Channel? = null, any: Boolean = false): ChannelVideo? {
        val id = YouTube.extractId(i.url) ?: return null
        if (!any && i.streamType != StreamType.VIDEO_STREAM && i.streamType != StreamType.AUDIO_STREAM) return null
        if (!any && i.isShortFormContent) return null
        val whenMs = i.uploadDate?.instant?.toEpochMilli() ?: 0L
        return ChannelVideo(
            meta = VideoMeta(id, i.name, i.uploaderName?.takeIf { it.isNotBlank() } ?: fallbackChannel?.name.orEmpty(), durationSec = i.duration.coerceAtLeast(0).toInt()),
            channelUrl = i.uploaderUrl?.let(::normal) ?: fallbackChannel?.url.orEmpty(),
            channelName = i.uploaderName?.takeIf { it.isNotBlank() } ?: fallbackChannel?.name.orEmpty(),
            publishedMs = whenMs,
            views = i.viewCount,
            ago = listOfNotNull(
                i.viewCount.takeIf { it > 0 }?.let { "${compactViews(it)} views" },
                i.textualUploadDate?.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
        )
    }

    private fun compactViews(n: Long): String = when {
        n >= 1_000_000_000 -> "%.1fB".format(n / 1e9).replace(".0", "")
        n >= 1_000_000 -> "%.1fM".format(n / 1e6).replace(".0", "")
        n >= 1_000 -> "%.1fK".format(n / 1e3).replace(".0", "")
        else -> n.toString()
    }

    fun playlistOf(i: org.schabi.newpipe.extractor.playlist.PlaylistInfoItem): YtPlaylist? {
        val id = PlaylistImport.listId(i.url) ?: return null
        return YtPlaylist(id, i.name.orEmpty(), avatarOf(i.thumbnails), i.streamCount, i.uploaderName.orEmpty())
    }

    private fun videosOf(items: List<InfoItem>, channel: Channel?): List<ChannelVideo> =
        items.filterIsInstance<StreamInfoItem>().mapNotNull { video(it, channel) }

    private fun videosTab(info: ChannelInfo): ListLinkHandler? =
        info.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters } ?: info.tabs.firstOrNull()

    suspend fun open(yt: YouTube, url: String): Opened = withContext(Dispatchers.IO) {
        NewPipeBridge.ensureInit(yt.http)
        val info = ChannelInfo.getInfo(ServiceList.YouTube, url)
        val channel = Channel(normal(info.url), info.name.orEmpty(), avatarOf(info.avatars))
        val tab = videosTab(info)
        val page = tab?.let { ChannelTabInfo.getInfo(ServiceList.YouTube, it) }
        val wanted = listOf(ChannelTabs.SHORTS, ChannelTabs.LIVESTREAMS, ChannelTabs.PLAYLISTS)
        val tabs = wanted.mapNotNull { k -> info.tabs.firstOrNull { k in it.contentFilters }?.let { Tab(k, it) } }
        val handle = listOf(url, info.originalUrl.orEmpty()).firstNotNullOfOrNull { Regex("/(@[A-Za-z0-9_.-]+)").find(it)?.groupValues?.get(1) }.orEmpty()
        var videos = videosOf(page?.relatedItems.orEmpty(), channel)
        var cursor = Cursor(tab, page?.nextPage)
        // A "- Topic" channel has no Videos tab. Its songs are in YouTube Music's song search.
        if (videos.isEmpty()) runCatching { topicSongs(channel) }.getOrNull()?.let { (v, c) -> videos = v; cursor = c }
        Opened(
            channel, info.subscriberCount, info.description.orEmpty(),
            videos, cursor,
            verified = info.isVerified, banner = avatarOf(info.banners), handle = handle, tabs = tabs,
        )
    }

    /** One page of a Shorts, Live or Playlists tab. Pass [page] from the last call for the next one. */
    suspend fun tab(yt: YouTube, channel: Channel, tab: Tab, page: Page? = null): TabPage = withContext(Dispatchers.IO) {
        NewPipeBridge.ensureInit(yt.http)
        val (items, next) = if (page == null) ChannelTabInfo.getInfo(ServiceList.YouTube, tab.handler).let { it.relatedItems to it.nextPage }
        else ChannelTabInfo.getMoreItems(ServiceList.YouTube, tab.handler, page).let { it.items to it.nextPage }
        TabPage(
            items.filterIsInstance<StreamInfoItem>().mapNotNull { video(it, channel, any = true) },
            items.filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>().mapNotNull { playlistOf(it) },
            next,
        )
    }

    /** The artist of a "- Topic" channel, or null for any other channel. */
    private fun topicArtist(channel: Channel): String? =
        channel.name.trim().takeIf { it.endsWith(" - Topic") }?.removeSuffix(" - Topic")?.trim()?.takeIf { it.isNotEmpty() }

    private fun byArtist(i: StreamInfoItem, artist: String): Boolean {
        val a = artist.lowercase()
        return i.uploaderName.orEmpty().lowercase().split(Regex("""\s*(?:,|&|•|\bx\b|\bfeat\.?|\bft\.?)\s*""")).any { it.trim() == a } ||
            i.uploaderName.orEmpty().lowercase().contains(a)
    }

    /** The songs of a "- Topic" channel, from YouTube Music's song search for its artist. */
    private fun topicSongs(channel: Channel): Pair<List<ChannelVideo>, Cursor>? {
        val artist = topicArtist(channel) ?: return null
        val q = ServiceList.YouTube.searchQHFactory.fromQuery(artist, listOf("music_songs"), "")
        val info = SearchInfo.getInfo(ServiceList.YouTube, q)
        val songs = info.relatedItems.filterIsInstance<StreamInfoItem>().filter { byArtist(it, artist) }
            .mapNotNull { video(it, channel, any = true)?.copy(channelUrl = channel.url, channelName = channel.name) }
        return songs to Cursor(q, info.nextPage)
    }

    suspend fun more(yt: YouTube, channel: Channel, cursor: Cursor): List<ChannelVideo> = withContext(Dispatchers.IO) {
        val tab = cursor.tab ?: return@withContext emptyList()
        val next = cursor.next ?: return@withContext emptyList()
        NewPipeBridge.ensureInit(yt.http)
        if (tab is org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler) {
            val artist = topicArtist(channel).orEmpty()
            val page = SearchInfo.getMoreItems(ServiceList.YouTube, tab, next)
            cursor.next = page.nextPage
            return@withContext page.items.filterIsInstance<StreamInfoItem>().filter { artist.isEmpty() || byArtist(it, artist) }
                .mapNotNull { video(it, channel, any = true)?.copy(channelUrl = channel.url, channelName = channel.name) }
        }
        val page = ChannelTabInfo.getMoreItems(ServiceList.YouTube, tab, next)
        cursor.next = page.nextPage
        videosOf(page.items, channel)
    }

    /** The newest [count] videos of a channel, for the feed. */
    suspend fun latest(yt: YouTube, channel: Channel, count: Int): List<ChannelVideo> = latestWithChannel(yt, channel, count).second

    /** [latest], with the channel as YouTube names it now (its name and picture). */
    suspend fun latestWithChannel(yt: YouTube, channel: Channel, count: Int): Pair<Channel, List<ChannelVideo>> {
        val o = open(yt, channel.url)
        val name = channel.name.ifBlank { o.channel.name }
        return o.channel to o.videos.take(count).map { it.copy(channelUrl = channel.url, channelName = name) }
    }

    /** The channel a video belongs to. */
    suspend fun channelOfVideo(yt: YouTube, videoId: String): String? = withContext(Dispatchers.IO) {
        // The small public page is quick and keeps working when the full read of the video fails.
        runCatching { yt.channelLink(videoId) }.getOrNull() ?: runCatching {
            NewPipeBridge.ensureInit(yt.http)
            StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId").uploaderUrl?.let(::normal)
        }.getOrNull()
    }

    /** One comment under a video. */
    class Comment(
        val author: String, val avatar: String, val text: String, val likes: Int, val ago: String, val replies: Int, val pinned: Boolean, val byOwner: Boolean,
        /** Where its replies are, or null when it has none. */
        val repliesPage: Page? = null,
    )

    /** A page of comments, and the key to the next page or null. */
    class Comments(val items: List<Comment>, val next: Page?)

    /** The comments under a video, a page at a time. Pass [next] from the last page to get more. */
    suspend fun comments(yt: YouTube, videoId: String, next: Page? = null): Comments = withContext(Dispatchers.IO) {
        NewPipeBridge.ensureInit(yt.http)
        val service = ServiceList.YouTube
        val url = "https://www.youtube.com/watch?v=$videoId"
        val page = if (next == null) org.schabi.newpipe.extractor.comments.CommentsInfo.getInfo(service, url).let { it.relatedItems to it.nextPage }
        else org.schabi.newpipe.extractor.comments.CommentsInfo.getMoreItems(service, url, next).let { it.items to it.nextPage }
        commentsOf(page.first, page.second)
    }

    /** The replies to a comment, a page at a time: [page] is the comment's repliesPage, then the last page's next. */
    suspend fun replies(yt: YouTube, videoId: String, page: Page): Comments = withContext(Dispatchers.IO) {
        NewPipeBridge.ensureInit(yt.http)
        val more = org.schabi.newpipe.extractor.comments.CommentsInfo.getMoreItems(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId", page)
        commentsOf(more.items, more.nextPage)
    }

    private fun commentsOf(list: List<org.schabi.newpipe.extractor.comments.CommentsInfoItem>, nextPage: Page?): Comments =
        Comments(
            list.map { c ->
                Comment(
                    author = c.uploaderName.orEmpty(),
                    avatar = avatarOf(c.uploaderAvatars),
                    text = runCatching { c.commentText?.content }.getOrNull().orEmpty()
                        .replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")
                        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").trim(),
                    likes = c.likeCount.coerceAtLeast(0),
                    ago = c.textualUploadDate.orEmpty(),
                    replies = c.replyCount.coerceAtLeast(0),
                    pinned = c.isPinned,
                    byOwner = c.isChannelOwner,
                    repliesPage = runCatching { c.replies }.getOrNull()?.takeIf { it.url != null || it.id != null || it.body != null },
                )
            },
            nextPage?.takeIf { it.url != null || it.id != null || it.body != null },
        )

    suspend fun search(yt: YouTube, query: String): List<Hit> = withContext(Dispatchers.IO) {
        NewPipeBridge.ensureInit(yt.http)
        val service = ServiceList.YouTube
        val handler = service.searchQHFactory.fromQuery(query, listOf("all"), "")
        SearchInfo.getInfo(service, handler).relatedItems.mapNotNull { item ->
            when (item) {
                is ChannelInfoItem -> Hit.Chan(Channel(normal(item.url), item.name.orEmpty(), avatarOf(item.thumbnails)), item.subscriberCount)
                is StreamInfoItem -> video(item)?.let { Hit.Vid(it) }
                is org.schabi.newpipe.extractor.playlist.PlaylistInfoItem -> playlistOf(item)?.let { Hit.Plist(it) }
                else -> null
            }
        }
    }
}
