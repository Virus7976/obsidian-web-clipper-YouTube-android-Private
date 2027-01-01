package app.marginalia.data

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import app.obsi.core.source.SourceMapper
import app.obsi.core.youtube.BotCheck
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.TimeUnit

/**
 * One playable source, shared with the core player. [via] says which fallback tier found it. YouTube leaves out
 * the picture-and-sound file for many videos now, so a picture-only file often plays with the sound file.
 */
typealias Streams = app.obsi.core.player.Streams

/** Picture-only files go up to this height. Higher ones are too big for a phone reader. */
private const val PICTURE_MAX = 720

/** YouTube links last about six hours. Four leaves a safe margin. */
private const val KEEP_LINKS_MS = 4L * 60 * 60 * 1000

/** Some links stop after the first megabyte. The check reads just past it. */
private const val PAST_FIRST_PIECE = 1_500_000L

/** H.264 plays on every phone. VP9 and AV1 do not. */
private fun isAvc(mime: String) = mime.startsWith("video/mp4") && mime.contains("avc1")

/** YouTube marks each sound file in its link: acont=original, dubbed or dubbed-auto. Null when the link says nothing. */
private fun soundKind(url: String?): String? =
    url?.let { Regex("acont(?:%3D|=)([A-Za-z-]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.lowercase() }

/**
 * A video with dubbed sound tracks. Its picture-and-sound file carries the dub YouTube picks for the
 * phone's language, not the original voice. So such videos play the picture-only file with the original sound.
 */
private fun hasDubs(trackIds: List<String?>, urls: List<String?>): Boolean =
    trackIds.filterNotNull().distinct().size > 1 || urls.any { soundKind(it)?.let { k -> k != "original" } == true }

private const val UA_FIREFOX = "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"

/**
 * googlevideo checks that the User-Agent matches the client that made the link. The link says
 * which client that was in its c= parameter, the same trick NewPipe uses.
 */
fun userAgentFor(url: String, settings: AppSettings): String {
    val client = Regex("[?&]c=([A-Z_0-9]+)").find(url)?.groupValues?.get(1)
    return when (client) {
        "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/${settings.vrClientVersion.ifBlank { "1.62.27" }} (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        "ANDROID" -> "com.google.android.youtube/${settings.androidClientVersion.ifBlank { "20.10.38" }} (Linux; U; Android 14) gzip"
        "IOS" -> "com.google.ios.youtube/${settings.iosClientVersion.ifBlank { "20.10.4" }} (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)"
        "TVHTML5" -> BotCheck.Client.TV.userAgent
        else -> UA_FIREFOX
    }
}

/**
 * Finds a way to play a video. The quick sources (1 and 2) are asked all at once, and the first that
 * really answers is handed back first. 3 and 4 are asked only after them. Playback walks down the same list if a source dies mid-song.
 *
 *   1. YouTube's own phone-app clients (VR, Android, iOS). Fast, no third party.
 *   2. NewPipe Extractor. Maintained by the NewPipe team, a separate code path.
 *   3. Piped servers. Community run, found from the public list at run time.
 *   4. Invidious servers. Community run, found from the public list at run time.
 */
class StreamFinder(
    private val yt: YouTube,
    private val settings: () -> AppSettings,
) {
    private val http: OkHttpClient = yt.http.newBuilder().callTimeout(25, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Links found lately, by video. YouTube links last about six hours, so reopening a video needs no lookup. */
    private val recent = object : LinkedHashMap<String, Pair<Long, Streams>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, Streams>>) = size > 30
    }

    /**
     * Why YouTube itself last refused a video, in its own words ("Sign in to confirm you're not a bot"), or null.
     * When no source plays, this says why better than "check your connection".
     */
    @Volatile var lastRefusal: String? = null
        private set

    /**
     * True when the last lookup found a video YouTube plays only to signed-in people (an age check, "sign in to
     * confirm", members only) and no source could play it. Signed in, the account was asked too.
     */
    @Volatile var needsSignIn: Boolean = false
        private set

    /** Set while looking up: some source said the video needs a signed-in account. */
    @Volatile private var restricted = false

    /**
     * True when the last lookup ran into YouTube's bot check ("Sign in to confirm you're not a bot") and no source
     * could play the video, not even with the cookies kept from "Check with YouTube". The player offers that check.
     */
    @Volatile var needsCheck: Boolean = false
        private set

    /** Set while looking up: some source said YouTube wants its bot check. */
    @Volatile private var botCheck = false

    fun candidates(id: String): Flow<Streams> = channelFlow {
        lastRefusal = null
        needsSignIn = false
        needsCheck = false
        restricted = false
        botCheck = false
        val found = java.util.concurrent.atomic.AtomicBoolean(false)
        val known = synchronized(recent) { recent[id] }
        if (known != null && System.currentTimeMillis() - known.first < KEEP_LINKS_MS) {
            // If it fails, the player asks for the next one, and the normal lookup below runs.
            send(known.second)
            synchronized(recent) { recent.remove(id) }
        }
        // All quick sources are asked at the same time. The first one that really plays goes first.
        coroutineScope {
            for (c in listOf("ANDROID_VR", "ANDROID", "IOS")) launch { checked(c) { fromClient(id, c) }?.let { found.set(true); send(it) } }
            launch { checked("newpipe") { fromNewPipe(id) }?.let { found.set(true); send(it) } }
        }
        // A video YouTube plays only to signed-in people: asked as the signed-in account, before the community
        // servers. Not signed in: the community servers still get a try; if they fail too, the player says the
        // video needs a sign-in, with a Sign in button.
        if (!found.get() && (restricted || botCheck || app.obsi.core.youtube.Restricted.ofMessage(lastRefusal))) {
            val account = yt.account
            if (account?.signedIn == true) {
                checked("signedin") { fromSignedIn(id) }?.let { found.set(true); send(it) }
                if (!found.get()) yt.signedInRefusal?.let { lastRefusal = it }
            } else if (!botCheck && !BotCheck.ofMessage(lastRefusal)) needsSignIn = true
        }
        // YouTube's bot check, or a video the account could not get: asked again with the cookies YouTube's own page
        // left after "Check with YouTube" (and the account's session). Saved ones are tried every time, before the
        // error shows, so a check passed once keeps working until YouTube asks again.
        if (!found.get() && yt.checkCookies() != null) {
            for (c in BotCheck.Client.entries) {
                if (found.get()) break
                checked("checked") { fromChecked(id, c) }?.let { found.set(true); send(it) }
            }
            if (!found.get()) checked("newpipe") { NewPipeBridge.withCookies(yt.checkCookies()) { fromNewPipe(id) } }?.let { found.set(true); send(it) }
            if (!found.get()) yt.checkedRefusal?.takeIf { BotCheck.ofMessage(it) }?.let { lastRefusal = it }
        }
        // The community servers are slower. They are only asked when the quick sources are used up.
        for (base in runCatching { pipedInstances() }.getOrDefault(emptyList()).take(4)) {
            checked("piped") { fromPiped(id, base) }?.let { found.set(true); send(it) }
        }
        for (base in runCatching { invidiousInstances() }.getOrDefault(emptyList()).take(4)) {
            checked("invidious") { fromInvidious(id, base) }?.let { found.set(true); send(it) }
        }
        // Nothing played a video that needs the account, after a session that ended by itself: say so, with Sign in.
        if (!found.get() && needsSignIn) yt.account?.needed()
        if (!found.get() && (botCheck || BotCheck.ofMessage(lastRefusal))) needsCheck = true
    }.flowOn(Dispatchers.IO).buffer(Channel.RENDEZVOUS)

    /** Looks a source up and keeps only the links that really play. A picture that fails is dropped; the sound still plays. */
    private suspend fun checked(name: String, find: suspend () -> Streams?): Streams? = coroutineScope {
        val s = runCatching { find() }.getOrNull() ?: return@coroutineScope null
        val sound = async { works(s.audioUrl) }
        val video = async { s.videoUrl?.takeIf { works(it) } }
        val picture = async { s.pictureUrl?.takeIf { works(it) } }
        if (!sound.await()) {
            video.cancel(); picture.cancel()
            return@coroutineScope null
        }
        s.copy(videoUrl = video.await(), pictureUrl = picture.await())
    }

    /** Called when a source really plays, so the next open of this video can skip the lookup. */
    fun remember(id: String, s: Streams) {
        if (s.via == "saved") return
        // The same links again keep the time they were found. Stamping them anew made dead links look fresh.
        synchronized(recent) { recent[id] = (recent[id]?.takeIf { it.second == s }?.first ?: System.currentTimeMillis()) to s }
    }

    /**
     * YouTube now gives some links only their first megabyte, then refuses. So the check reads two bytes past that
     * point. A file smaller than that answers 416, and then its first two bytes are checked instead.
     */
    private fun works(url: String): Boolean {
        fun code(range: String): Int = runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", userAgentFor(url, settings()))
                .header("Range", "bytes=$range")
                .build()
            http.newCall(req).execute().use { it.code }
        }.getOrDefault(0)
        return when (code("$PAST_FIRST_PIECE-${PAST_FIRST_PIECE + 1}")) {
            200, 206 -> true
            416 -> code("0-1").let { it == 200 || it == 206 }
            else -> false
        }
    }

    // ---------- 1. YouTube's own clients ----------

    private suspend fun fromClient(id: String, client: String): Streams? {
        val resp = yt.playerResponse(id, client)
        // Under a bot check YouTube may answer for another video. Its links would play the wrong thing: skipped,
        // and treated as the bot check, so the player offers "Check with YouTube".
        if (!YouTube.answersFor(resp, id)) {
            botCheck = true
            if (lastRefusal == null) lastRefusal = ANSWERED_ANOTHER
            return null
        }
        val play = resp["playabilityStatus"] as? JsonObject
        if (play != null && play.str("status") != "OK") {
            play.str("reason")?.let { lastRefusal = it }
            if (app.obsi.core.youtube.Restricted.ofPlayer(resp)) restricted = true
            if (BotCheck.needsCheck(play.str("status"), play.str("reason"))) botCheck = true
        }
        return pick(resp, client.lowercase())
    }

    /** Asked as [client] with the cookies kept from "Check with YouTube" (see [YouTube.checkedPlayer]). */
    private suspend fun fromChecked(id: String, client: BotCheck.Client): Streams? =
        yt.checkedPlayer(id, client)?.let { pick(it, "checked-" + client.clientName.lowercase()) }

    /** The signed-in account's own player answer, with its links unscrambled (see [YouTube.signedInPlayer]). */
    private suspend fun fromSignedIn(id: String): Streams? = yt.signedInPlayer(id)?.takeIf { YouTube.answersFor(it, id) }?.let { pick(it, "signedin") }

    /** The best sound, picture-and-sound and picture-only links in a player answer. */
    private fun pick(resp: JsonObject, via: String): Streams? {
        val sd = resp["streamingData"] as? JsonObject ?: return null
        val adaptive = sd["adaptiveFormats"] as? JsonArray ?: JsonArray(emptyList())
        val muxed = sd["formats"] as? JsonArray ?: JsonArray(emptyList())

        val audio = adaptive.mapNotNull { it as? JsonObject }
            .filter { (it.str("mimeType") ?: "").startsWith("audio/") && it.str("url") != null }
            .sortedWith(
                compareByDescending<JsonObject> { isOriginalTrack(it) }
                    .thenByDescending { (it.str("mimeType") ?: "").startsWith("audio/mp4") }
                    .thenByDescending { if ((it.num("bitrate") ?: 0.0) <= 200_000) it.num("bitrate") ?: 0.0 else 0.0 },
            )
            .firstOrNull() ?: return null

        val sounds = adaptive.mapNotNull { it as? JsonObject }.filter { (it.str("mimeType") ?: "").startsWith("audio/") }
        val dubs = hasDubs(sounds.map { (it["audioTrack"] as? JsonObject)?.str("id") }, sounds.map { it.str("url") })
        val picture = adaptive.mapNotNull { it as? JsonObject }
            .filter { isAvc(it.str("mimeType").orEmpty()) && it.str("url") != null && (it.num("height") ?: 0.0) <= PICTURE_MAX }
            .maxByOrNull { it.num("height") ?: 0.0 }
        val video = muxed.mapNotNull { it as? JsonObject }
            .filter { (it.str("mimeType") ?: "").startsWith("video/mp4") && it.str("url") != null }
            .maxByOrNull { it.num("height") ?: 0.0 }
            ?.takeUnless { dubs && picture != null }
        return Streams(audio.str("url")!!, video?.str("url"), via, picture?.str("url"))
    }

    // ---------- 2. NewPipe Extractor ----------

    private fun fromNewPipe(id: String): Streams? {
        NewPipeBridge.ensureInit(http)
        // The links only. The full page info also reads related videos and more, which costs seconds.
        val info = try {
            ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id").apply { fetchPage() }
        } catch (e: Exception) {
            e.message?.takeIf { it.isNotBlank() }?.let { if (lastRefusal == null) lastRefusal = it }
            if (e is org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException || app.obsi.core.youtube.Restricted.ofMessage(e.message)) restricted = true
            if (e is ReCaptchaException || BotCheck.ofMessage(e.message)) botCheck = true
            throw e
        }
        val audio = info.audioStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
            .sortedWith(compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                    it.audioTrackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL
                }
                .thenByDescending { it.format?.suffix == "m4a" }
                .thenByDescending { if (it.averageBitrate in 1..200) it.averageBitrate else 0 })
            .firstOrNull() ?: return null
        val dubs = hasDubs(info.audioStreams.map { it.audioTrackId }, info.audioStreams.map { it.content })
        val picture = info.videoOnlyStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.height <= PICTURE_MAX && (it.codec ?: "").startsWith("avc1") }
            .maxByOrNull { it.height }
        val video = info.videoStreams
            .filter { !it.isVideoOnly && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
            .maxByOrNull { it.height }
            ?.takeUnless { dubs && picture != null }
        return Streams(audio.content, video?.content, "newpipe", picture?.content)
    }

    // ---------- 3. Piped ----------

    private fun pipedInstances(): List<String> {
        val body = get("https://piped-instances.kavin.rocks/") ?: return emptyList()
        return json.parseToJsonElement(body).jsonArray.mapNotNull { (it as? JsonObject)?.str("api_url") }
    }

    private fun fromPiped(id: String, base: String): Streams? {
        val body = get("${base.trimEnd('/')}/streams/$id") ?: return null
        val o = json.parseToJsonElement(body).jsonObject
        val sounds = (o["audioStreams"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val dubs = hasDubs(sounds.map { it.str("audioTrackId") }, sounds.map { it.str("url") })
        val audio = sounds
            .filter { it.str("url") != null }
            .sortedWith(compareByDescending<JsonObject> { it.str("audioTrackType")?.equals("ORIGINAL", true) ?: (soundKind(it.str("url")) in setOf(null, "original")) }
                .thenByDescending { (it.str("mimeType") ?: "").contains("mp4") }
                .thenByDescending { if ((it.num("bitrate") ?: 0.0) <= 200_000) it.num("bitrate") ?: 0.0 else 0.0 })
            .firstOrNull() ?: return null
        val video = (o["videoStreams"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it["videoOnly"]?.let { v -> (v as? JsonPrimitive)?.booleanOrNull } == false && it.str("url") != null }
            .maxByOrNull { it.num("height") ?: 0.0 }
            ?.takeUnless { dubs }
        val picture = (o["videoStreams"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it["videoOnly"]?.let { v -> (v as? JsonPrimitive)?.booleanOrNull } == true && it.str("url") != null }
            .filter { (it.str("codec") ?: "").startsWith("avc1") && (it.num("height") ?: 0.0) <= PICTURE_MAX }
            .maxByOrNull { it.num("height") ?: 0.0 }
        return Streams(audio.str("url")!!, video?.str("url"), "piped", picture?.str("url"))
    }

    // ---------- 4. Invidious ----------

    private fun invidiousInstances(): List<String> {
        val body = get("https://api.invidious.io/instances.json?sort_by=type,health") ?: return emptyList()
        return json.parseToJsonElement(body).jsonArray.mapNotNull { e ->
            val pair = e as? JsonArray ?: return@mapNotNull null
            val info = pair.getOrNull(1) as? JsonObject ?: return@mapNotNull null
            val api = info["api"]?.let { (it as? JsonPrimitive)?.booleanOrNull } == true
            val uri = info.str("uri")
            if (api && info.str("type") == "https" && uri != null) uri else null
        }
    }

    private fun fromInvidious(id: String, base: String): Streams? {
        val body = get("${base.trimEnd('/')}/api/v1/videos/$id?local=true") ?: return null
        val o = json.parseToJsonElement(body).jsonObject
        val sounds = (o["adaptiveFormats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { (it.str("type") ?: "").startsWith("audio/") && it.str("url") != null }
        val dubs = hasDubs(sounds.map { (it["audioTrack"] as? JsonObject)?.str("id") }, sounds.map { it.str("url") })
        val audio = sounds
            .sortedWith(compareByDescending<JsonObject> { soundKind(it.str("url")) in setOf(null, "original") }
                .thenByDescending { (it.str("type") ?: "").startsWith("audio/mp4") }
                .thenByDescending { it.str("bitrate")?.toDoubleOrNull() ?: 0.0 })
            .firstOrNull() ?: return null
        val video = (o["formatStreams"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.str("url") != null }
            .lastOrNull()
            ?.takeUnless { dubs }
        val picture = (o["adaptiveFormats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { isAvc(it.str("type").orEmpty()) && it.str("url") != null }
            .filter { (it.str("resolution")?.removeSuffix("p")?.toIntOrNull() ?: 9999) <= PICTURE_MAX }
            .maxByOrNull { it.str("resolution")?.removeSuffix("p")?.toIntOrNull() ?: 0 }
        return Streams(audio.str("url")!!, video?.str("url"), "invidious", picture?.str("url"))
    }

    private fun get(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", UA_FIREFOX).build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }.getOrNull()

    /**
     * YouTube can offer the same audio dubbed into other languages. The original track is marked
     * "original" in its name. A track with no name at all is the only one, so it counts as original.
     */
    private fun isOriginalTrack(o: JsonObject): Boolean {
        soundKind(o.str("url"))?.let { return it == "original" }
        val track = o["audioTrack"] as? JsonObject ?: return true
        val name = track.str("displayName").orEmpty()
        return name.contains("original", true) || (name.isEmpty() && track["audioIsDefault"]?.let { (it as? JsonPrimitive)?.booleanOrNull } == true)
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
}

/** Said for a player answer about another video. Has the bot-check words, so it counts as one ([BotCheck.ofMessage]). */
private const val ANSWERED_ANOTHER = "YouTube answered with another video, as it does when it wants to check you are not a bot."

/** Starts NewPipe Extractor once, using our own OkHttp for its network calls. */
object NewPipeBridge {
    @Volatile private var started = false

    /**
     * Cookies from "Check with YouTube" for the lookup running on this thread only. NewPipe calls the downloader on
     * the thread that asked, so other lookups (channels, search) never carry them.
     */
    private val cookies = ThreadLocal<String?>()

    /** Runs [block] with [saved] cookies added to its YouTube player calls. */
    fun <T> withCookies(saved: String?, block: () -> T): T {
        cookies.set(saved)
        try { return block() } finally { cookies.remove() }
    }

    /** True for the calls that ask YouTube for a video's links: the player API and the watch page. */
    private fun isPlayerCall(url: String): Boolean = url.contains("/youtubei/v1/player") || url.contains("/watch?")

    @Synchronized
    fun ensureInit(http: OkHttpClient) {
        if (started) return
        NewPipe.init(OkDownloader(http), Localization("en", "US"))
        started = true
    }

    private class OkDownloader(private val http: OkHttpClient) : Downloader() {
        override fun execute(request: org.schabi.newpipe.extractor.downloader.Request): Response {
            val body = request.dataToSend()?.let { okhttp3.RequestBody.create(null, it) }
            val b = Request.Builder().url(request.url())
                .method(request.httpMethod(), body ?: if (request.httpMethod() == "POST") okhttp3.RequestBody.create(null, ByteArray(0)) else null)
                .header("User-Agent", UA_FIREFOX)
            request.headers().forEach { (name, values) ->
                b.removeHeader(name)
                values.forEach { v -> b.addHeader(name, v) }
            }
            // Only during a lookup with the check's cookies, and only to youtube.com's player calls.
            val saved = cookies.get()
            if (saved != null && isPlayerCall(request.url()) && BotCheck.isYouTubeHost(request.url().toHttpUrlOrNull()?.host)) {
                val had = request.headers().entries.firstOrNull { it.key.equals("Cookie", ignoreCase = true) }?.value?.joinToString("; ")
                BotCheck.mergeCookies(had, saved)?.let { b.header("Cookie", it) }
            }
            http.newCall(b.build()).execute().use { r ->
                if (r.code == 429) {
                    // Too many asks: the full-video finder waits before it asks again.
                    SourceMapper.busy()
                    throw org.schabi.newpipe.extractor.exceptions.ReCaptchaException("rate limited", request.url())
                }
                val headers = r.headers.toMultimap()
                return Response(r.code, r.message, headers, r.body?.string().orEmpty(), r.request.url.toString())
            }
        }
    }
}
