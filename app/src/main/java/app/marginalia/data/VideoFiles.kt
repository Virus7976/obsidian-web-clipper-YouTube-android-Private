package app.marginalia.data

import app.obsi.core.data.AppSettings
import app.obsi.core.export.ChunkDownload
import app.obsi.core.export.MediaJoin
import app.obsi.core.export.RangeClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import java.util.concurrent.TimeUnit

/**
 * One file YouTube offers for a video: picture and sound together (muxed), picture only, or sound only.
 * [mime] is the full type as listed (`video/mp4; codecs="avc1.4d401f"`), [codec] the first codec name in it.
 * [bytes] is its size once known, [bitrate] bits a second. [original] is false for a dubbed sound track.
 * [initEnd], [indexStart] and [indexEnd] say where its header and segment index are (DASH streams only): with them a
 * clip downloads only the seconds it needs ([RangeClip]).
 */
data class MediaFile(
    val itag: Int,
    val url: String,
    val mime: String,
    val codec: String = "",
    val height: Int = 0,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val bitrate: Long = 0,
    val bytes: Long? = null,
    val original: Boolean = true,
    val initEnd: Long? = null,
    val indexStart: Long? = null,
    val indexEnd: Long? = null,
) {
    /** Where its index is, when YouTube said and it makes sense. */
    val index: RangeClip.Index? get() = RangeClip.Index.of(initEnd, indexStart, indexEnd)

    /** The name [MediaJoin.container] reads: the codec when known, else the type. */
    val kind: String get() = codec.ifBlank { mime }

    /** The file ending this stream has on its own: mp4, m4a or webm. */
    val ext: String get() {
        val m = mime.substringBefore(';').trim().lowercase()
        return when {
            m.endsWith("webm") -> "webm"
            hasVideo -> "mp4"
            else -> "m4a"
        }
    }
}

/** One video quality to offer: [video] alone when it is muxed, else joined with [audio] into [container]. */
data class MediaQuality(val height: Int, val video: MediaFile, val audio: MediaFile?, val container: MediaJoin.Container) {
    val joined: Boolean get() = audio != null

    /** Both files together, when both sizes are known. */
    val bytes: Long? get() = if (audio == null) video.bytes else video.bytes?.let { v -> audio.bytes?.let { v + it } }
}

/** What the export sheet offers from one video's files. */
data class MediaPicks(
    /** The best picture-and-sound file YouTube has (usually 360p). Plays anywhere, no joining. */
    val muxed: MediaQuality?,
    /** Joined qualities, low to high, for the heights the muxed file does not cover. */
    val qualities: List<MediaQuality>,
    /** The best AAC sound (M4A). */
    val m4a: MediaFile?,
    /** The best Opus sound, in a WebM file as YouTube serves it. */
    val opus: MediaFile?,
    /**
     * What clips are cut from: an H.264 picture near [CLIP_HEIGHT] and the M4A sound, both with an index, so a clip
     * downloads only its own seconds. Null when YouTube gave no index.
     */
    val clip: MediaQuality? = null,
    /** Every height a clip can be cut in, one each, low to high (the same kind of file as [clip]). */
    val clipChoices: List<MediaQuality> = emptyList(),
) {
    val isEmpty: Boolean get() = muxed == null && qualities.isEmpty() && m4a == null && opus == null

    /** Every file the rows use, to check and size them. */
    val files: List<MediaFile> get() = (listOfNotNull(muxed?.video, m4a, opus, clip?.video) + qualities.flatMap { listOfNotNull(it.video, it.audio) } +
        clipChoices.map { it.video }).distinctBy { it.url }

    /** The clip quality of [height], else the default [clip]. */
    fun clipAt(height: Int?): MediaQuality? = height?.let { h -> clipChoices.firstOrNull { it.height == h } } ?: clip

    /** The picks with only the files in [ok], sized from it. A row whose file does not work is left out. */
    fun keep(ok: Map<String, Long>): MediaPicks {
        fun MediaFile.sized(): MediaFile? = ok[url]?.let { copy(bytes = it.takeIf { b -> b > 0 }) }
        fun MediaQuality.sized(): MediaQuality? {
            val v = video.sized() ?: return null
            if (audio == null) return copy(video = v)
            val a = audio.sized() ?: return null
            return copy(video = v, audio = a)
        }
        return MediaPicks(muxed?.sized(), qualities.mapNotNull { it.sized() }, m4a?.sized(), opus?.sized(), clip?.sized(), clipChoices.mapNotNull { it.sized() })
    }

    companion object {
        /** The heights offered, when YouTube has them. */
        val HEIGHTS = listOf(360, 720, 1080)

        /** The picture height clips aim for: sharp on a phone, a few megabytes for a short clip. */
        const val CLIP_HEIGHT = 720

        /** The heights a clip can be picked in (each is checked once, so only the useful ones). */
        val CLIP_HEIGHTS = listOf(360, 480, 720, 1080)

        /**
         * Picks what to offer from a video's [files]. Sound: the original track (a dub only when there is no
         * original), the highest bitrate of each kind. Picture: for each of [heights], a picture-only file of
         * exactly that height that the phone can join with a sound file: H.264 with AAC into an MP4 first, then
         * VP9 with Opus into a WebM, then AV1 with AAC (Android 14 and up). [sdk] is the Android version.
         */
        fun pick(files: List<MediaFile>, sdk: Int, heights: List<Int> = HEIGHTS): MediaPicks {
            val sounds = files.filter { it.hasAudio && !it.hasVideo }.let { all -> all.filter { it.original }.ifEmpty { all } }
            val m4a = sounds.filter { MediaJoin.container(null, it.kind, sdk) == MediaJoin.Container.Mp4 }.maxByOrNull { it.bitrate }
            val opus = sounds.filter { normalAudio(it.kind) == "opus" }.maxByOrNull { it.bitrate }
            val muxed = files.filter { it.hasAudio && it.hasVideo }.maxWithOrNull(compareBy<MediaFile>({ it.height }, { it.bitrate }))
                ?.let { MediaQuality(it.height, it, null, if (it.ext == "webm") MediaJoin.Container.WebM else MediaJoin.Container.Mp4) }
            val pictures = files.filter { it.hasVideo && !it.hasAudio }
            val qualities = heights.filter { it != muxed?.height }.mapNotNull { h ->
                val here = pictures.filter { it.height == h }
                // In order: what plays everywhere, then what is smaller, then the newest.
                val options = listOf(
                    here.filter { MediaJoin.container(it.kind, null, sdk) == MediaJoin.Container.Mp4 && !isAv1(it.kind) } to m4a,
                    here.filter { MediaJoin.container(it.kind, null, sdk) == MediaJoin.Container.WebM } to opus,
                    here.filter { isAv1(it.kind) && MediaJoin.container(it.kind, null, sdk) == MediaJoin.Container.Mp4 } to m4a,
                )
                options.firstNotNullOfOrNull { (videos, sound) ->
                    val v = videos.maxByOrNull { it.bitrate } ?: return@firstNotNullOfOrNull null
                    sound ?: return@firstNotNullOfOrNull null
                    MediaJoin.container(v.kind, sound.kind, sdk)?.let { c -> MediaQuality(h, v, sound, c) }
                }
            }
            // Clips: the sharpest H.264 picture up to CLIP_HEIGHT (else the smallest above it) with an index, and the
            // M4A sound with one. Then a clip downloads its own seconds and nothing more.
            val clip = m4a?.takeIf { it.index != null }?.let { sound ->
                val ok = pictures.filter {
                    it.index != null && it.height > 0 && !isAv1(it.kind) && MediaJoin.container(it.kind, sound.kind, sdk) == MediaJoin.Container.Mp4
                }
                val v = ok.filter { it.height <= CLIP_HEIGHT }.maxWithOrNull(compareBy<MediaFile>({ it.height }, { it.bitrate }))
                    ?: ok.minWithOrNull(compareBy<MediaFile>({ it.height }, { -it.bitrate }))
                v?.let { MediaQuality(it.height, it, sound, MediaJoin.Container.Mp4) }
            }
            // Every height YouTube offers for clips, so a clip can be cut sharper or smaller (hold its row).
            val clipChoices = m4a?.takeIf { it.index != null && clip != null }?.let { sound ->
                pictures.filter {
                    it.index != null && it.height in CLIP_HEIGHTS && !isAv1(it.kind) && MediaJoin.container(it.kind, sound.kind, sdk) == MediaJoin.Container.Mp4
                }.groupBy { it.height }.toSortedMap().map { (h, vs) -> MediaQuality(h, vs.maxBy { it.bitrate }, sound, MediaJoin.Container.Mp4) }
            }.orEmpty()
            return MediaPicks(muxed, qualities, m4a, opus, clip, clipChoices)
        }

        private fun isAv1(kind: String) = kind.lowercase().let { "av01" in it || it == "av1" }

        private fun normalAudio(kind: String): String {
            val k = kind.lowercase()
            return when {
                "opus" in k -> "opus"
                "mp4a" in k || "audio/mp4" in k -> "aac"
                else -> k
            }
        }
    }
}

/**
 * Finds the files of a video to save: every quality, not only the ones the player uses. Each source is asked in
 * turn (NewPipe first, the one that really plays, then YouTube's own clients) and each file is checked past the
 * first megabyte, because some links stop there. The first source whose sound works gives the rows. Links are
 * kept for four hours, so opening the sheet again is instant.
 */
class VideoFiles(private val yt: YouTube, private val settings: () -> AppSettings) {
    private val http: OkHttpClient = yt.http.newBuilder().callTimeout(25, TimeUnit.SECONDS).build()

    /** What was found, by video id: when, from which source, and the picks. */
    private val found = HashMap<String, Triple<Long, String, MediaPicks>>()

    /** The files of [id], checked and sized, or null when no source gave working files. */
    suspend fun find(id: String): MediaPicks? = withContext(Dispatchers.IO) {
        synchronized(found) { found[id] }?.let { (at, _, p) -> if (System.currentTimeMillis() - at < KEEP_MS) return@withContext p }
        for (source in SOURCES) {
            val files = runCatching { list(id, source) }.getOrNull().orEmpty()
            if (files.isEmpty()) continue
            val picks = MediaPicks.pick(files, android.os.Build.VERSION.SDK_INT)
            if (picks.isEmpty) continue
            val sizes = coroutineScope { picks.files.map { f -> async { f.url to probe(f.url) } }.awaitAll() }
                .mapNotNull { (u, s) -> s?.let { u to it } }.toMap()
            val ok = picks.keep(sizes)
            // The sound is what matters most: a source whose sound fails is likely refusing everything.
            if (ok.m4a == null && ok.opus == null && ok.muxed == null) continue
            synchronized(found) { found[id] = Triple(System.currentTimeMillis(), source, ok) }
            return@withContext ok
        }
        null
    }

    /** Forgets what was found for [id], so the next [find] asks again. */
    fun forget(id: String) { synchronized(found) { found.remove(id) } }

    /** Headers a download of [url] needs: the User-Agent of the client that made the link. */
    fun headers(url: String): Map<String, String> = mapOf("User-Agent" to userAgentFor(url, settings()))

    /**
     * The download source for [file] of video [id]: when its link expires, the same source is asked again for a
     * fresh link to the same stream (same itag).
     */
    fun source(id: String, file: MediaFile): ChunkDownload.Source {
        val from = synchronized(found) { found[id]?.second } ?: SOURCES.first()
        return ChunkDownload.Source(file.url, headers(file.url)) { fresh(id, from, file) }
    }

    private suspend fun fresh(id: String, from: String, file: MediaFile): String? = withContext(Dispatchers.IO) {
        forget(id)
        val again = runCatching { list(id, from) }.getOrNull().orEmpty()
        (again.firstOrNull { it.itag == file.itag && it.itag != 0 }
            ?: again.firstOrNull { it.hasVideo == file.hasVideo && it.hasAudio == file.hasAudio && it.height == file.height && it.kind == file.kind })?.url
    }

    /**
     * Whether [url] really gives its file, and its size: two bytes just past the first megabyte (some links stop
     * there). A file smaller than that answers 416, and then its first two bytes are asked. Null when it fails.
     */
    private fun probe(url: String): Long? {
        fun ask(range: String): Pair<Int, Long?> = runCatching {
            val req = Request.Builder().url(url).header("User-Agent", userAgentFor(url, settings()))
                .header("Range", "bytes=$range").header("Accept-Encoding", "identity").build()
            http.newCall(req).execute().use { r -> r.code to (ChunkDownload.totalOf(r.header("Content-Range")) ?: r.body?.contentLength()?.takeIf { it > 0 }) }
        }.getOrDefault(0 to null)
        val (code, total) = ask("$PAST_FIRST_PIECE-${PAST_FIRST_PIECE + 1}")
        return when (code) {
            200, 206 -> total ?: 0L
            416 -> ask("0-1").let { (c, t) -> if (c == 200 || c == 206) t ?: 0L else null }
            else -> null
        }
    }

    private suspend fun list(id: String, source: String): List<MediaFile> = when (source) {
        "newpipe" -> fromNewPipe(id)
        // Last: a video YouTube gives only to signed-in people, asked as the account (nothing when signed out).
        "signedin" -> yt.signedInPlayer(id)?.takeIf { YouTube.answersFor(it, id) }?.let(::files).orEmpty()
        // Under a bot check YouTube may answer for another video: its files are not this one's.
        else -> yt.playerResponse(id, source).takeIf { YouTube.answersFor(it, id) }?.let(::files).orEmpty()
    }

    private fun files(resp: JsonObject): List<MediaFile> {
        val sd = resp["streamingData"] as? JsonObject ?: return emptyList()
        val adaptive = (sd["adaptiveFormats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val muxed = (sd["formats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        fun file(o: JsonObject, both: Boolean): MediaFile? {
            val url = o.str("url") ?: return null
            val mime = o.str("mimeType") ?: return null
            val video = both || mime.startsWith("video/")
            val audio = both || mime.startsWith("audio/")
            val init = o["initRange"] as? JsonObject
            val index = o["indexRange"] as? JsonObject
            return MediaFile(
                itag = o.num("itag")?.toInt() ?: 0, url = url, mime = mime, codec = codecOf(mime),
                height = o.num("height")?.toInt() ?: 0, hasVideo = video, hasAudio = audio,
                bitrate = o.num("bitrate")?.toLong() ?: 0L, bytes = o.str("contentLength")?.toLongOrNull(),
                original = !audio || both || originalTrack(o),
                initEnd = init?.str("end")?.toLongOrNull(), indexStart = index?.str("start")?.toLongOrNull(), indexEnd = index?.str("end")?.toLongOrNull(),
            )
        }
        return adaptive.mapNotNull { file(it, false) } + muxed.mapNotNull { file(it, true) }
    }

    private fun fromNewPipe(id: String): List<MediaFile> {
        NewPipeBridge.ensureInit(http)
        val info = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id").apply { fetchPage() }
        val out = ArrayList<MediaFile>()
        info.audioStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }.forEach { a ->
            out += MediaFile(
                itag = a.itag, url = a.content, mime = a.format?.mimeType ?: "audio/mp4", codec = a.codec.orEmpty(),
                hasVideo = false, hasAudio = true, bitrate = a.averageBitrate.toLong() * 1000,
                original = a.audioTrackType == null || a.audioTrackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL,
                initEnd = a.initEnd.toLong(), indexStart = a.indexStart.toLong(), indexEnd = a.indexEnd.toLong(),
            )
        }
        info.videoOnlyStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }.forEach { v ->
            out += MediaFile(
                itag = v.itag, url = v.content, mime = v.format?.mimeType ?: "video/mp4", codec = v.codec.orEmpty(),
                height = v.height, hasVideo = true, hasAudio = false,
                initEnd = v.initEnd.toLong(), indexStart = v.indexStart.toLong(), indexEnd = v.indexEnd.toLong(),
            )
        }
        info.videoStreams.filter { !it.isVideoOnly && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }.forEach { v ->
            out += MediaFile(
                itag = v.itag, url = v.content, mime = v.format?.mimeType ?: "video/mp4", codec = "",
                height = v.height, hasVideo = true, hasAudio = true,
            )
        }
        return out
    }

    private fun originalTrack(o: JsonObject): Boolean {
        Regex("acont(?:%3D|=)([A-Za-z-]+)", RegexOption.IGNORE_CASE).find(o.str("url").orEmpty())?.groupValues?.get(1)?.let { return it.equals("original", true) }
        val track = o["audioTrack"] as? JsonObject ?: return true
        val name = track.str("displayName").orEmpty()
        return name.contains("original", true) || (name.isEmpty() && (track["audioIsDefault"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull

    companion object {
        /** The sources, in the order asked. */
        val SOURCES = listOf("newpipe", "ANDROID_VR", "ANDROID", "IOS", "signedin")

        private const val KEEP_MS = 4L * 60 * 60 * 1000

        /** Some links stop after the first megabyte. The check reads just past it. */
        private const val PAST_FIRST_PIECE = 1_500_000L

        /** The first codec in a type: `video/mp4; codecs="avc1.4d401f"` gives `avc1.4d401f`. Empty when it names none. */
        fun codecOf(mime: String): String =
            mime.substringAfter("codecs=", "").trim().trim('"', '\'').split(',').firstOrNull()?.trim()?.trim('"', '\'').orEmpty()
    }
}
