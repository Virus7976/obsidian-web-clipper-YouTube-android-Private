package app.marginalia.data

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import app.obsi.core.youtube.YouTubeAccount
import app.obsi.core.youtube.YouTubeAuth
import app.obsi.core.youtube.YtJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import java.io.IOException

/**
 * Reads a YouTube playlist link. A public or unlisted playlist is read with NewPipe Extractor, as anyone. A
 * private one (and Liked videos, Watch later) is read as the signed-in account, the way youtube.com does it:
 * InnerTube browse "VL<id>" with the session cookies, as yt-dlp and LibreTube read a signed-in account's lists.
 */
object PlaylistImport {
    private const val MAX = 500

    /** Lists that belong to whoever is signed in: Liked videos, Watch later, Liked music. Always private. */
    private val PERSONAL = mapOf("LL" to "Liked videos", "WL" to "Watch later", "LM" to "Liked music")

    /**
     * The playlist id in a link: youtube.com/playlist?list=…, m. and music. links, a watch or youtu.be link with
     * list=, share links with si=, and music.youtube.com/browse/VL…. Short ids count only for LL, WL and LM.
     */
    fun listId(input: String): String? {
        val raw = Regex("[?&]list=([A-Za-z0-9_-]+)").find(input)?.groupValues?.get(1)
            ?: Regex("youtube\\.com/browse/VL([A-Za-z0-9_-]+)").find(input)?.groupValues?.get(1)
            ?: return null
        return raw.takeIf { it.length >= 10 || it in PERSONAL }
    }

    /** A playlist page, with no single video in the link. A watch link with list= opens that video instead. */
    fun isPlaylistLink(input: String): Boolean = listId(input) != null && YouTube.extractId(input) == null

    /** True for Liked videos, Watch later and Liked music: only the signed-in account can read them. */
    fun personal(listId: String): Boolean = listId in PERSONAL

    /** How a playlist is read: as anyone (NewPipe), or as the signed-in account. */
    enum class Way { OPEN, ACCOUNT }

    /** How to read [listId] first. Null: it cannot be read until someone signs in. */
    fun firstWay(listId: String, signedIn: Boolean): Way? = when {
        personal(listId) -> if (signedIn) Way.ACCOUNT else null
        else -> Way.OPEN
    }

    /** After reading as anyone failed: read it again as the account, when someone is signed in. */
    fun tryAccountAfter(way: Way, signedIn: Boolean): Boolean = way == Way.OPEN && signedIn

    /** A playlist that cannot be read, in plain words. [signIn]: signing in may fix it. */
    class Failed(message: String, val signIn: Boolean) : Exception(message)

    /** What to say when reading failed. [signIn]: offer Sign in. */
    data class Failure(val said: String, val signIn: Boolean)

    const val NOT_SIGNED_IN = "This playlist is private. Sign in with the Google account that owns it."
    const val NOT_YOURS = "This playlist is private, and the account you are signed in with cannot see it. Sign in with the account that owns it."
    const val OFFLINE = "Could not reach YouTube. Check your connection."
    const val EMPTY = "That playlist has no videos."

    fun personalNeedsSignIn(listId: String): String = "${PERSONAL[listId] ?: "This list"} is private to your account. Sign in to YouTube to add it."

    /** What to tell the person after [e], the last error. [signedIn]: someone was signed in when it was tried. */
    fun failure(signedIn: Boolean, e: Throwable): Failure = when (e) {
        is Failed -> Failure(e.message.orEmpty(), e.signIn)
        is YouTubeAccount.SignedOut -> Failure("You were signed out of YouTube. Sign in again to add this playlist.", true)
        is YouTubeAccount.Busy -> Failure("YouTube is busy. Try again in a minute.", false)
        is YouTubeAccount.Refused -> Failure(NOT_YOURS, true)
        is IOException -> Failure(OFFLINE, false)
        else -> if (signedIn) Failure(NOT_YOURS, true) else Failure(NOT_SIGNED_IN, true)
    }

    /** One page of a playlist read as the account: its title and owner, the videos, and YouTube's alert if any. */
    class AccountPage(val title: String, val author: String, val page: YouTubeAuth.Page, val alert: String?)

    /**
     * Reads a browse "VL<id>" answer. The title comes from the page's metadata or header; Liked videos and Watch
     * later fall back to their names. [AccountPage.alert] is YouTube's message when it shows no list
     * ("The playlist does not exist.").
     */
    fun accountPage(e: JsonElement?, listId: String): AccountPage {
        fun str(x: JsonElement?): String? = YtJson.text(x)?.trim()?.takeIf { it.isNotEmpty() }
        val title = (YtJson.first(YtJson.first(e, "playlistMetadataRenderer"), "title") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: str(YtJson.first(YtJson.first(e, "playlistHeaderRenderer"), "title"))
            ?: str(YtJson.first(YtJson.first(e, "pageHeaderRenderer"), "pageTitle"))
            ?: PERSONAL[listId]
            ?: "Playlist"
        val author = str(YtJson.first(YtJson.first(e, "playlistHeaderRenderer"), "ownerText")).orEmpty()
        val alert = str(YtJson.first(YtJson.first(e, "alertRenderer"), "text"))
            ?: str(YtJson.first(YtJson.first(e, "alertWithButtonRenderer"), "text"))
        return AccountPage(title, author, YouTubeAuth.likedPage(e), alert)
    }

    /** What an account page with no videos and no next page means: not the account's to see, or empty. */
    fun emptyAccountPage(p: AccountPage): Failed? =
        if (p.page.videos.isNotEmpty() || p.page.next != null) null
        else if (p.alert != null) Failed(NOT_YOURS, true) else Failed(EMPTY, false)

    /** The first page as the account, or [Failed] when YouTube shows the account no list. */
    private suspend fun accountFirst(account: YouTubeAccount, listId: String): AccountPage {
        val p = accountPage(account.post("browse", YouTubeAuth.browseBody("VL$listId")), listId)
        emptyAccountPage(p)?.let { throw it }
        return p
    }

    private fun YouTubeAuth.Video.channelVideo() =
        ChannelVideo(VideoMeta(id, title, author, durationSec = durationSec, channel = author), channelName = author)

    /**
     * Reads [listId] the right way: as anyone first, then as the signed-in account when that fails; Liked videos
     * and Watch later only as the account. The error thrown is the last one, for [failure].
     */
    private suspend fun <T> read(listId: String, account: YouTubeAccount?, open: suspend () -> T, mine: suspend (YouTubeAccount) -> T): T {
        val signedIn = account?.signedIn == true
        val way = firstWay(listId, signedIn) ?: throw Failed(personalNeedsSignIn(listId), true)
        if (way == Way.ACCOUNT) return mine(account!!)
        return try {
            open()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (!tryAccountAfter(way, signedIn)) throw e
            mine(account!!)
        }
    }

    data class Result(val title: String, val videos: List<VideoMeta>)

    /** Where the next page starts: a NewPipe page, or the account's continuation token. */
    class Next internal constructor(internal val page: org.schabi.newpipe.extractor.Page?, internal val token: String?)

    private fun org.schabi.newpipe.extractor.Page?.asNext(): Next? = this?.let { Next(it, null) }

    /** A playlist page, to look at before saving it. [next] is null on the last page. */
    class Opened(
        val id: String, val title: String, val author: String, val authorUrl: String, val count: Long, val thumb: String,
        val description: String, val videos: List<ChannelVideo>, val next: Next?,
    )

    class More(val videos: List<ChannelVideo>, val next: Next?)

    suspend fun open(yt: YouTube, account: YouTubeAccount?, listId: String): Opened = withContext(Dispatchers.IO) {
        read(listId, account, open = {
            NewPipeBridge.ensureInit(yt.http)
            val info = PlaylistInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/playlist?list=$listId")
            Opened(
                listId, info.name.ifBlank { "Playlist" }, info.uploaderName.orEmpty(), info.uploaderUrl.orEmpty().trim().trimEnd('/'),
                info.streamCount, info.thumbnails.maxByOrNull { it.width.coerceAtLeast(0) }?.url.orEmpty(),
                runCatching { info.description?.content }.getOrNull().orEmpty(),
                info.relatedItems.mapNotNull { ChannelSource.video(it, any = true) }, info.nextPage.asNext(),
            )
        }, mine = { acc ->
            val p = accountFirst(acc, listId)
            Opened(
                listId, p.title, p.author, "", -1, "", "",
                p.page.videos.map { it.channelVideo() }, p.page.next?.let { Next(null, it) },
            )
        })
    }

    suspend fun more(yt: YouTube, account: YouTubeAccount?, listId: String, next: Next): More = withContext(Dispatchers.IO) {
        val token = next.token
        if (token != null) {
            val acc = account ?: throw YouTubeAccount.SignedOut()
            val p = YouTubeAuth.likedPage(acc.post("browse", YouTubeAuth.continuationBody(token)))
            return@withContext More(p.videos.map { it.channelVideo() }, p.next?.let { Next(null, it) })
        }
        NewPipeBridge.ensureInit(yt.http)
        val m = PlaylistInfo.getMoreItems(ServiceList.YouTube, "https://www.youtube.com/playlist?list=$listId", next.page)
        More(m.items.mapNotNull { ChannelSource.video(it, any = true) }, m.nextPage.asNext())
    }

    suspend fun fetch(yt: YouTube, account: YouTubeAccount?, listId: String): Result = withContext(Dispatchers.IO) {
        read(listId, account, open = { fetchOpen(yt, listId) }, mine = { acc -> fetchMine(acc, listId) })
    }

    private fun fetchOpen(yt: YouTube, listId: String): Result {
        NewPipeBridge.ensureInit(yt.http)
        val service = ServiceList.YouTube
        val url = "https://www.youtube.com/playlist?list=$listId"
        val info = PlaylistInfo.getInfo(service, url)
        val out = ArrayList<VideoMeta>()
        val seen = HashSet<String>()
        /** Adds the new videos of a page. Gives how many were new. */
        fun take(items: List<org.schabi.newpipe.extractor.stream.StreamInfoItem>): Int {
            var added = 0
            for (i in items) {
                val id = YouTube.extractId(i.url) ?: continue
                if (seen.add(id)) { out += VideoMeta(id, i.name, i.uploaderName.orEmpty(), durationSec = i.duration.coerceAtLeast(0).toInt(), channel = i.uploaderName.orEmpty()); added++ }
            }
            return added
        }
        take(info.relatedItems)
        var page = info.nextPage
        // A YouTube Music mix ("RD…") never ends: it gives the same songs again. Stop at a page with nothing new.
        var pages = 0
        while (page != null && out.size < MAX && pages < 60) {
            val more = PlaylistInfo.getMoreItems(service, url, page)
            pages++
            if (take(more.items) == 0) break
            page = more.nextPage
        }
        // Nothing readable as anyone: maybe private. Thrown, so a signed-in account gets its turn.
        if (out.isEmpty()) throw YouTubeException("That playlist has no videos I can read. It may be private.")
        return Result(info.name.ifBlank { "Playlist" }, out.take(MAX))
    }

    private suspend fun fetchMine(account: YouTubeAccount, listId: String): Result {
        val first = accountFirst(account, listId)
        val out = LinkedHashMap<String, VideoMeta>()
        fun take(p: YouTubeAuth.Page): Int {
            var added = 0
            for (v in p.videos) if (!out.containsKey(v.id)) { out[v.id] = v.channelVideo().meta; added++ }
            return added
        }
        take(first.page)
        var next = first.page.next
        var pages = 0
        while (next != null && out.size < MAX && pages < 60) {
            val p = YouTubeAuth.likedPage(account.post("browse", YouTubeAuth.continuationBody(next)))
            pages++
            if (take(p) == 0) break
            next = p.next
        }
        if (out.isEmpty()) throw Failed(EMPTY, false)
        return Result(first.title, out.values.take(MAX))
    }
}
