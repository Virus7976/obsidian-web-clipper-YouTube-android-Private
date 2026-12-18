package app.marginalia.data

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo

/** Reads a YouTube playlist link with NewPipe Extractor. */
object PlaylistImport {
    private const val MAX = 500

    fun listId(input: String): String? = Regex("[?&]list=([A-Za-z0-9_-]{10,})").find(input)?.groupValues?.get(1)

    /** A playlist page, with no single video in the link. */
    fun isPlaylistLink(input: String): Boolean = listId(input) != null && YouTube.extractId(input) == null

    data class Result(val title: String, val videos: List<VideoMeta>)

    /** A playlist page, to look at before saving it. [next] is null on the last page. */
    class Opened(
        val id: String, val title: String, val author: String, val authorUrl: String, val count: Long, val thumb: String,
        val description: String, val videos: List<ChannelVideo>, val next: org.schabi.newpipe.extractor.Page?,
    )

    class More(val videos: List<ChannelVideo>, val next: org.schabi.newpipe.extractor.Page?)

    suspend fun open(yt: YouTube, listId: String): Opened = withContext(Dispatchers.IO) {
        NewPipeBridge.ensureInit(yt.http)
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/playlist?list=$listId")
        Opened(
            listId, info.name.ifBlank { "Playlist" }, info.uploaderName.orEmpty(), info.uploaderUrl.orEmpty().trim().trimEnd('/'),
            info.streamCount, info.thumbnails.maxByOrNull { it.width.coerceAtLeast(0) }?.url.orEmpty(),
            runCatching { info.description?.content }.getOrNull().orEmpty(),
            info.relatedItems.mapNotNull { ChannelSource.video(it, any = true) }, info.nextPage,
        )
    }

    suspend fun more(yt: YouTube, listId: String, page: org.schabi.newpipe.extractor.Page): More = withContext(Dispatchers.IO) {
        NewPipeBridge.ensureInit(yt.http)
        val m = PlaylistInfo.getMoreItems(ServiceList.YouTube, "https://www.youtube.com/playlist?list=$listId", page)
        More(m.items.mapNotNull { ChannelSource.video(it, any = true) }, m.nextPage)
    }

    suspend fun fetch(yt: YouTube, listId: String): Result = withContext(Dispatchers.IO) {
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
        if (out.isEmpty()) throw YouTubeException("That playlist has no videos I can read. It may be private.")
        Result(info.name.ifBlank { "Playlist" }, out.take(MAX))
    }
}
