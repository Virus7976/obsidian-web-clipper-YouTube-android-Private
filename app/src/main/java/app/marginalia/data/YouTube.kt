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
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import app.obsi.core.youtube.BotCheck
import app.obsi.core.source.SourceMapper
import app.obsi.core.youtube.Restricted
import app.obsi.core.youtube.YouTubeCheck
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import java.util.concurrent.TimeUnit

class YouTubeException(message: String) : Exception(message)

data class FetchResult(
    val meta: VideoMeta,
    val chapters: List<Chapter>,
    val transcript: TranscriptData?,
    val transcriptError: String?,
    /**
     * The captions of the video YouTube answered with instead of this one (it does that under a bot check), or
     * null. Never shown: kept only so a transcript saved from them by an older version can be recognised and dropped.
     */
    val otherAnswer: TranscriptData? = null,
)

/**
 * Talks to YouTube the same way the official mobile apps do. Every step has a
 * fallback so a change on YouTube's side degrades the app instead of breaking it:
 *   metadata: player API  ->  oEmbed  ->  watch page
 *   captions: Android client -> iOS client -> watch page
 */
class YouTube(private val settings: () -> AppSettings) {
    internal val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---------- public ----------

    /** Fast: title, author, thumbnail. Used for the paste preview. */
    suspend fun preview(id: String): VideoMeta = coroutineScope {
        val player = async { runCatching { playerResponse(id, "ANDROID") }.getOrNull() }
        val oembed = async { runCatching { oembed(id) }.getOrNull() }
        // Under a bot check YouTube may answer for another video: its title is not this one's.
        val p = player.await()?.takeIf { answersFor(it, id) }
        val o = oembed.await()
        val details = p?.get("videoDetails") as? JsonObject
        val title = details?.str("title") ?: o?.first
        val author = details?.str("author") ?: o?.second
        if (title == null) throw YouTubeException("Could not read that video. Check the link and your connection.")
        VideoMeta(
            id = id,
            title = title,
            author = author ?: "",
            channel = author ?: "",
            description = details?.str("shortDescription") ?: "",
            durationSec = details?.str("lengthSeconds")?.toIntOrNull() ?: 0,
        )
    }

    /** Everything: metadata, chapters, transcript. */
    suspend fun fetch(id: String): FetchResult = coroutineScope {
        val dateJob = async { runCatching { watchPageDate(id) }.getOrNull() }
        val pick = pickAnswer(id) { client -> runCatching { playerResponse(id, client) }.getOrNull() }
        var meta: VideoMeta? = pick.meta
        val tracks = pick.tracks
        val playerError = pick.error
        if (meta == null) {
            val o = runCatching { oembed(id) }.getOrNull()
                ?: throw YouTubeException("Could not read that video. Check the link and your connection.")
            meta = VideoMeta(id = id, title = o.first, author = o.second, channel = o.second)
        }
        val date = dateJob.await()
        val finalMeta = if (date != null) meta.copy(published = date) else meta

        var transcript: TranscriptData? = null
        var error: String? = null
        if (tracks.isEmpty()) {
            error = playerError ?: "This video has no captions."
        } else {
            val track = pickTrack(tracks, settings().captionLang)
            transcript = runCatching { downloadTrack(track) }.getOrNull()
            if (transcript == null || transcript.cues.isEmpty()) {
                error = "YouTube did not hand over the captions. Try again in a moment."
                transcript = null
            }
        }
        // A song: YouTube has no captions, only machine ones, or only "[Music]". Its lyrics, with times, are the transcript.
        if ((transcript == null || transcript.auto || musicOnly(transcript)) && Lyrics.looksLikeMusic(finalMeta.title, finalMeta.channel, finalMeta.description)) {
            val artist = RealAuthor.fromMusic(finalMeta.description, finalMeta.channel)?.name?.substringBefore(',').orEmpty()
            val words = runCatching { Lyrics.find(finalMeta.title, finalMeta.channel, finalMeta.durationSec, artist, id) }.getOrNull()
            if (words != null) {
                transcript = words
                error = null
            }
            // No lyrics anywhere: the same song uploaded again (its music video, a lyric video) often has captions.
            // Its own captions, when they say something, beat another video's.
            if (words == null && (transcript == null || musicOnly(transcript))) runCatching { captionsOfSameSong(finalMeta, artist) }.getOrNull()?.let {
                transcript = it
                error = null
            }
        }
        // Another video's captions, only to spot a wrong transcript saved before this check existed.
        val other = pick.otherTracks.takeIf { it.isNotEmpty() }?.let { runCatching { downloadTrack(pickTrack(it, settings().captionLang)) }.getOrNull() }
        // Stamped with the video it was fetched for: the phone refuses it for any other (see TranscriptData.isFor).
        FetchResult(finalMeta, parseChapters(finalMeta.description), transcript?.copy(videoId = id), error, other)
    }

    /** What the player answers say about [id]: details, caption tracks and why there are none. */
    internal class Pick(val meta: VideoMeta?, val tracks: List<Track>, val error: String?, val otherTracks: List<Track> = emptyList())

    /**
     * Asks each client in turn ([ask] gives its answer, or null) until one hands over captions.
     * An answer for another video is skipped whole: under a bot check YouTube may answer the iPhone or Android
     * client with a different video, and its captions then showed under this one (2.104: a Jack Neel podcast
     * read with another guest's words). yt-dlp skips these answers the same way.
     */
    internal suspend fun pickAnswer(id: String, ask: suspend (String) -> JsonObject?): Pick {
        var meta: VideoMeta? = null
        var playerError: String? = null
        var other: List<Track> = emptyList()
        for (client in listOf("ANDROID", "IOS")) {
            val resp = ask(client) ?: continue
            if (!answersFor(resp, id)) {
                if (other.isEmpty()) other = captionTracks(resp)
                playerError = playerError ?: "YouTube answered with another video. Try again in a moment."
                continue
            }
            val details = resp["videoDetails"] as? JsonObject
            if (meta == null && details != null) {
                meta = VideoMeta(
                    id = id,
                    title = details.str("title") ?: "",
                    author = details.str("author") ?: "",
                    channel = details.str("author") ?: "",
                    description = details.str("shortDescription") ?: "",
                    durationSec = details.str("lengthSeconds")?.toIntOrNull() ?: 0,
                )
            }
            val found = captionTracks(resp)
            if (found.isNotEmpty()) return Pick(meta, found, null, other)
            playerError = (resp["playabilityStatus"] as? JsonObject)?.str("reason") ?: playerError
        }
        return Pick(meta, emptyList(), playerError, other)
    }

    /**
     * The captions of another upload of the same song: same length (3 seconds either way) and every word of
     * its name in the title. A song on a "- Topic" channel has no captions, but its music video often does.
     */
    private suspend fun captionsOfSameSong(meta: VideoMeta, artist: String): TranscriptData? {
        if (meta.durationSec < 20) return null
        val song = Lyrics.songOf(meta.title, meta.channel)
        val name = Lyrics.original(song.track).ifBlank { song.track }
        val who = artist.ifBlank { song.artist }
        fun words(s: String) = s.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length > 1 }.toSet()
        val mine = words(name)
        if (mine.isEmpty()) return null
        val hits = ChannelSource.search(this, "$who $name".trim())
        val same = hits.filterIsInstance<ChannelSource.Hit.Vid>().map { it.video }
            .filter { it.meta.id != meta.id && kotlin.math.abs(it.meta.durationSec - meta.durationSec) <= 3 && words(it.meta.title).containsAll(mine) }
            .take(3)
        for (v in same) {
            val t = runCatching { captionsOnly(v.meta.id) }.getOrNull() ?: continue
            if (t.cues.isNotEmpty() && !musicOnly(t)) return t.copy(auto = true)
        }
        return null
    }

    /** Only the captions of [id], with no lyrics and no other tries. Also used by "Find the source". */
    internal suspend fun captionsOnly(id: String): TranscriptData? {
        val found = pickAnswer(id) { client -> runCatching { playerResponse(id, client) }.getOrNull() }.tracks
        if (found.isEmpty()) return null
        return runCatching { downloadTrack(pickTrack(found, settings().captionLang)) }.getOrNull()?.copy(videoId = id)
    }

    /** Captions that say nothing but "[Music]", "♪" and the like. */
    private fun musicOnly(t: TranscriptData): Boolean {
        val words = t.cues.joinToString(" ") { it.text }.replace(Regex("""\[[^\]]*]|[♪♫]|\(.*?\)"""), " ").split(Regex("""\s+""")).count { it.any(Char::isLetter) }
        return words < 15
    }

    // ---------- player API ----------

    internal data class Track(val url: String, val lang: String, val auto: Boolean, val name: String)

    private fun clientBody(client: String, id: String): Pair<String, Map<String, String>> {
        val s = settings()
        return if (client == "ANDROID_VR") {
            val v = s.vrClientVersion.ifBlank { "1.62.27" }
            """{"context":{"client":{"clientName":"ANDROID_VR","clientVersion":"$v","deviceMake":"Oculus","deviceModel":"Quest 3","androidSdkVersion":32,"osName":"Android","osVersion":"12L","hl":"en","gl":"US"}},"videoId":"$id","contentCheckOk":true,"racyCheckOk":true}""" to
                mapOf("User-Agent" to "com.google.android.apps.youtube.vr.oculus/$v (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip")
        } else if (client == "ANDROID") {
            val v = s.androidClientVersion.ifBlank { "20.10.38" }
            """{"context":{"client":{"clientName":"ANDROID","clientVersion":"$v","androidSdkVersion":34,"osName":"Android","osVersion":"14","hl":"en","gl":"US"}},"videoId":"$id","contentCheckOk":true,"racyCheckOk":true}""" to
                mapOf("User-Agent" to "com.google.android.youtube/$v (Linux; U; Android 14) gzip")
        } else {
            val v = s.iosClientVersion.ifBlank { "20.10.4" }
            """{"context":{"client":{"clientName":"IOS","clientVersion":"$v","deviceMake":"Apple","deviceModel":"iPhone16,2","osName":"iPhone","osVersion":"18.3.2.22D82","hl":"en","gl":"US"}},"videoId":"$id","contentCheckOk":true,"racyCheckOk":true}""" to
                mapOf("User-Agent" to "com.google.ios.youtube/$v (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)")
        }
    }

    internal suspend fun playerResponse(id: String, client: String): JsonObject = withContext(Dispatchers.IO) {
        val (body, headers) = clientBody(client, id)
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toRequestBody("application/json".toMediaType()))
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        http.newCall(req).execute().use { r ->
            // Too many asks: the full-video finder waits before it asks again.
            if (r.code == 429) SourceMapper.busy()
            if (!r.isSuccessful) throw YouTubeException("HTTP ${r.code}")
            json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject
        }
    }

    /**
     * YouTube's /next answer for [id]: the watch page's data, with the full description, the chapters, the cards
     * and a Short's related video. Only for "Find full video" (see SourceSignals). Null when it fails.
     * The WEB client version is one known to work; YouTube still answers /next for older versions.
     */
    internal suspend fun nextResponse(id: String): JsonObject? = withContext(Dispatchers.IO) {
        runCatching {
            val body = """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20250101.01.00","hl":"en","gl":"US"}},"videoId":"$id"}"""
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                .post(body.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                .build()
            http.newCall(req).execute().use { r ->
                if (r.code == 429) SourceMapper.busy()
                if (!r.isSuccessful) null else json.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject
            }
        }.getOrNull()
    }

    // ---------- signed in ----------

    /** Set by the app: the person's own YouTube account, for videos YouTube plays only to signed-in people. */
    @Volatile var account: app.obsi.core.youtube.YouTubeAccount? = null

    /** Why YouTube refused the last signed-in try, in its own words, or null. */
    @Volatile var signedInRefusal: String? = null
        private set

    /**
     * The player answer for [id] asked as the signed-in account, the way youtube.com asks: the web player with the
     * account's cookies. This is what plays age-checked and "sign in to confirm" videos. Every link in it is
     * ready to use: scrambled signatures and the slow-down parameter are undone with NewPipe's reading of
     * YouTube's own player script. Null when no one is signed in or YouTube still says no.
     */
    internal suspend fun signedInPlayer(id: String): JsonObject? = withContext(Dispatchers.IO) {
        signedInRefusal = null
        val acc = account?.takeIf { it.signedIn } ?: return@withContext null
        NewPipeBridge.ensureInit(http)
        // Which version of the player script the links are scrambled for. Without it they may not match.
        val sts = runCatching { org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager.getSignatureTimestamp(id) }.getOrNull()
        val resp = acc.post("player", app.obsi.core.youtube.YouTubeAuth.playerBody(id, sts), http) as? JsonObject ?: return@withContext null
        if (!app.obsi.core.youtube.Restricted.playable(resp)) {
            signedInRefusal = app.obsi.core.youtube.Restricted.reasonOf(resp)
            return@withContext null
        }
        withUnlockedLinks(id, resp)
    }

    /** [resp] with every link in its streamingData unscrambled. Null when it has no streamingData. */
    private fun withUnlockedLinks(id: String, resp: JsonObject): JsonObject? {
        val sd = resp["streamingData"] as? JsonObject ?: return null
        fun unlocked(list: JsonElement?): JsonArray = JsonArray((list as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val url = unlockedUrl(id, o) ?: return@mapNotNull null
            JsonObject(o + ("url" to JsonPrimitive(url)))
        })
        return JsonObject(resp + ("streamingData" to JsonObject(sd + mapOf("adaptiveFormats" to unlocked(sd["adaptiveFormats"]), "formats" to unlocked(sd["formats"])))))
    }

    // ---------- after "Check with YouTube" ----------

    /** Set by the app: the cookies kept from "Check with YouTube", for videos YouTube held back with its bot check. */
    @Volatile var check: YouTubeCheck? = null

    /** The cookies to ask with after a bot check: the check page's, then the signed-in account's. Null when none. */
    internal fun checkCookies(): String? = BotCheck.mergeCookies(check?.cookies(), account?.cookies())

    /** Why YouTube refused the last try with the check's cookies, in its own words, or null. */
    @Volatile var checkedRefusal: String? = null
        private set

    /**
     * The player answer for [id] asked as [client] with the cookies YouTube's own page left after its check (and the
     * account's session in them, if any). Links unscrambled like [signedInPlayer]. Null when no cookies are kept or
     * YouTube still says no. The cookies go only to youtube.com and are never logged.
     */
    internal suspend fun checkedPlayer(id: String, client: BotCheck.Client): JsonObject? = withContext(Dispatchers.IO) {
        checkedRefusal = null
        val cookies = checkCookies() ?: return@withContext null
        val visitor = check?.visitorData()
        NewPipeBridge.ensureInit(http)
        val sts = runCatching { YoutubeJavaScriptPlayerManager.getSignatureTimestamp(id) }.getOrNull()
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(BotCheck.playerBody(client, id, sts, visitor).toRequestBody("application/json".toMediaType()))
            .apply { BotCheck.headers(client, cookies, visitor, System.currentTimeMillis() / 1000).forEach { (k, v) -> header(k, v) } }
            .build()
        val resp = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) { checkedRefusal = "HTTP ${r.code}"; return@withContext null }
            runCatching { json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject }.getOrNull()
        } ?: return@withContext null
        // Under a bot check YouTube may answer for another video: never its links.
        if (!answersFor(resp, id)) { checkedRefusal = "not a bot check: answered with another video"; return@withContext null }
        if (!Restricted.playable(resp)) {
            checkedRefusal = Restricted.reasonOf(resp)
            return@withContext null
        }
        withUnlockedLinks(id, resp)
    }

    /** One format's link, unscrambled: its signature put back, and its "n" parameter undone so it is not slowed down. */
    private fun unlockedUrl(id: String, o: JsonObject): String? = runCatching {
        val plain = o.str("url") ?: o.str("signatureCipher")?.let { c ->
            val cipher = app.obsi.core.youtube.YouTubeAuth.cipher(c) ?: return@let null
            val s = cipher.s ?: return@let cipher.url
            val sig = org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager.deobfuscateSignature(id, s)
            cipher.url + "&" + cipher.sp + "=" + java.net.URLEncoder.encode(sig, "UTF-8")
        } ?: return@runCatching null
        org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(id, plain)
    }.getOrNull()

    private fun captionTracks(resp: JsonObject): List<Track> {
        val list = resp["captions"]?.jsonObject
            ?.get("playerCaptionsTracklistRenderer")?.jsonObject
            ?.get("captionTracks") as? JsonArray ?: return emptyList()
        return list.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val url = o.str("baseUrl") ?: return@mapNotNull null
            val nameObj = o["name"] as? JsonObject
            val name = nameObj?.str("simpleText")
                ?: (nameObj?.get("runs") as? JsonArray)?.firstOrNull()?.jsonObject?.str("text") ?: ""
            Track(url, o.str("languageCode") ?: "", o.str("kind") == "asr", name)
        }
    }

    private fun pickTrack(tracks: List<Track>, want: String): Track {
        val lang = want.ifBlank { java.util.Locale.getDefault().language.ifBlank { "en" } }
        fun same(t: Track) = t.lang.equals(lang, true) || t.lang.startsWith("$lang-", true)
        return tracks.firstOrNull { same(it) && !it.auto }
            ?: tracks.firstOrNull { same(it) }
            ?: tracks.firstOrNull { it.lang.startsWith("en", true) && !it.auto }
            ?: tracks.firstOrNull { !it.auto }
            ?: tracks.first()
    }

    private suspend fun downloadTrack(t: Track): TranscriptData = withContext(Dispatchers.IO) {
        val ua = "com.google.android.youtube/${settings().androidClientVersion.ifBlank { "20.10.38" }} (Linux; U; Android 14) gzip"
        val req = Request.Builder().url(t.url).header("User-Agent", ua).build()
        val text = http.newCall(req).execute().use { it.body?.string().orEmpty() }
        val cues = if (text.trimStart().startsWith("{")) parseJson3(text) else parseXml(text)
        TranscriptData(t.lang, t.auto, cues)
    }

    // ---------- caption parsing ----------

    private fun parseXml(xml: String): List<Cue> {
        val out = ArrayList<Cue>()
        val p = Regex("<p\\s+([^>]*)>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
        val tAttr = Regex("""\bt="(\d+)"""")
        val dAttr = Regex("""\bd="(\d+)"""")
        for (m in p.findAll(xml)) {
            val attrs = m.groupValues[1]
            val t = tAttr.find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            val d = dAttr.find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val inner = m.groupValues[2]
            val segs = Regex("<s(\\s[^>]*)?>(.*?)</s>", RegexOption.DOT_MATCHES_ALL).findAll(inner).map { sm ->
                val off = Regex("""\bt="(\d+)"""").find(sm.groupValues[1])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                unescape(sm.groupValues[2].replace(Regex("<[^>]+>"), "")) to off / 1000.0
            }.toList()
            if (segs.isNotEmpty()) {
                cueFromSegs(t / 1000.0, d / 1000.0, segs)?.let { out += it }
            } else {
                val text = unescape(inner.replace(Regex("<[^>]+>"), "")).replace(Regex("\\s+"), " ").trim()
                if (text.isNotEmpty()) out += Cue(t / 1000.0, d / 1000.0, text)
            }
        }
        return out
    }

    /** Auto captions carry the start of every word. Keep it, so the reader can follow word by word. */
    private fun cueFromSegs(start: Double, dur: Double, segs: List<Pair<String, Double>>): Cue? {
        val tokens = ArrayList<String>()
        val offs = ArrayList<Double>()
        for ((text, off) in segs) {
            text.split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach {
                tokens += it
                offs += off
            }
        }
        if (tokens.isEmpty()) return null
        val timed = offs.any { it > 0.0 } && offs.zipWithNext().all { (a, b) -> b >= a }
        return Cue(start, dur, tokens.joinToString(" "), if (timed) offs else null)
    }

    private fun parseJson3(text: String): List<Cue> {
        val events = json.parseToJsonElement(text).jsonObject["events"] as? JsonArray ?: return emptyList()
        val out = ArrayList<Cue>()
        for (e in events) {
            val o = e as? JsonObject ?: continue
            val segs = o["segs"] as? JsonArray ?: continue
            val t = o["tStartMs"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
            val d = o["dDurationMs"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val parts = segs.map { sg ->
                val so = sg.jsonObject
                (so.str("utf8") ?: "") to ((so["tOffsetMs"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L) / 1000.0
            }
            cueFromSegs(t / 1000.0, d / 1000.0, parts)?.let { out += it }
        }
        return out
    }

    private fun unescape(s: String): String {
        var r = s
        repeat(2) {
            r = r.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
                .replace("&nbsp;", " ")
            r = Regex("&#(\\d+);").replace(r) { m -> m.groupValues[1].toIntOrNull()?.let { c -> String(Character.toChars(c)) } ?: m.value }
        }
        return r
    }

    // ---------- fallbacks ----------

    private suspend fun oembed(id: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val u = "https://www.youtube.com/oembed?format=json&url=" + java.net.URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")
        http.newCall(Request.Builder().url(u).build()).execute().use { r ->
            if (!r.isSuccessful) throw YouTubeException("oembed ${r.code}")
            val o = json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject
            (o.str("title") ?: throw YouTubeException("no title")) to (o.str("author_name") ?: "")
        }
    }

    /** The link to a video's channel, from YouTube's small public page about the video. Null when it does not say. */
    suspend fun channelLink(id: String): String? = withContext(Dispatchers.IO) {
        val u = "https://www.youtube.com/oembed?format=json&url=" + java.net.URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")
        http.newCall(Request.Builder().url(u).build()).execute().use { r ->
            if (!r.isSuccessful) return@use null
            json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject.str("author_url")
                ?.trim()?.trimEnd('/')?.takeIf { it.startsWith("https://") }
        }
    }

    /** Title and channel of another video, from YouTube's small public page. Null when it can't be read. */
    suspend fun basics(id: String): Pair<String, String>? = runCatching { oembed(id) }.getOrNull()

    /** The publish date is not in the app API, so read it off the watch page. Best effort. */
    suspend fun watchPageDate(id: String): String? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://www.youtube.com/watch?v=$id")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cookie", "CONSENT=YES+1; SOCS=CAI")
            .build()
        val html = http.newCall(req).execute().use { it.body?.string().orEmpty() }
        Regex("\"publishDate\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            ?: Regex("itemprop=\"datePublished\"\\s+content=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        /** The video a player answer is for, as YouTube says it, or null when it does not say. */
        fun answerId(resp: JsonObject): String? =
            ((resp["videoDetails"] as? JsonObject)?.get("videoId") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

        /** False when YouTube answered for a video other than [id]. An answer that names no video passes. */
        fun answersFor(resp: JsonObject, id: String): Boolean = answerId(resp).let { it == null || it == id }

        /**
         * True when two transcripts are the words of the same video: a third of the three-word runs of the
         * shorter one are in the other. Hand-fixed words, or hand-made against machine captions, still match;
         * two different talks share almost none.
         */
        fun sameWords(a: TranscriptData, b: TranscriptData): Boolean {
            fun runs(t: TranscriptData): Set<String> {
                val w = t.cues.joinToString(" ") { it.text }.lowercase().split(Regex("""[^\p{L}\p{N}']+""")).filter { it.isNotEmpty() }
                return w.windowed(3).mapTo(HashSet()) { it.joinToString(" ") }
            }
            val x = runs(a)
            val y = runs(b)
            if (x.isEmpty() || y.isEmpty()) return false
            val small = if (x.size <= y.size) x else y
            val big = if (small === x) y else x
            return small.count { it in big } * 3 >= small.size
        }

        /**
         * What the phone keeps for [id] after fetching it again; null keeps nothing. [saved] is what it had (a blank
         * stamp: saved before the check), [fresh] the checked fetch, [other] the captions of the video YouTube
         * answered with instead. Words that turn out to be another video's go. Unchecked words that match the
         * fresh ones stay, with any fixes made to them, now marked checked; [freshWins] takes the fresh ones anyway.
         * Unchecked words with nothing to compare stay as they are, to be checked on a later open.
         */
        fun recheck(id: String, saved: TranscriptData?, fresh: TranscriptData?, other: TranscriptData?, freshWins: Boolean = false): TranscriptData? = when {
            saved == null || !saved.isFor(id) -> fresh
            saved.videoId == id -> fresh ?: saved
            other != null && sameWords(saved, other) -> fresh
            fresh == null -> saved
            freshWins || !sameWords(saved, fresh) -> fresh
            else -> saved.copy(videoId = id)
        }

        private val idPattern = Regex("^[A-Za-z0-9_-]{11}$")

        /** Pulls a video id out of any normal YouTube link, or a bare id. */
        /**
         * Text that is a video id on its own, not a link. An English word of 11 letters ("programming") is
         * not: a real id nearly always has a digit, '-' or '_', or capitals past its first letter.
         */
        fun isBareId(input: String): Boolean {
            val s = input.trim()
            if (!idPattern.matches(s)) return false
            if (s.any { it.isDigit() || it == '-' || it == '_' }) return true
            return s.any { it.isLowerCase() } && s.drop(1).any { it.isUpperCase() }
        }

        fun extractId(input: String): String? {
            val s = input.trim()
            if (isBareId(s)) return s
            val m = Regex("""(?:youtu\.be/|youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|live/|embed/|v/)|youtube-nocookie\.com/embed/)([A-Za-z0-9_-]{11})""")
                .find(s)
            return m?.groupValues?.get(1)
        }

        /** Chapters from description timestamps, the same rule YouTube uses: must start at 0:00, need 3+. */
        fun parseChapters(description: String): List<Chapter> {
            val rx = Regex("""^\s*[\[(]?((?:\d{1,2}:)?\d{1,2}:\d{2})[\])]?\s*[-–—:|]?\s*(.+?)\s*$""")
            val found = description.lines().mapNotNull { line ->
                val m = rx.find(line) ?: return@mapNotNull null
                val secs = m.groupValues[1].split(":").map { it.toInt() }.fold(0) { a, b -> a * 60 + b }
                Chapter(secs.toDouble(), m.groupValues[2])
            }
            if (found.size < 3 || found.first().start != 0.0) return emptyList()
            return found.sortedBy { it.start }
        }

        /** Glue short caption cues into readable lines. */
        fun toLines(cues: List<Cue>, lengthSetting: Int, chapters: List<Chapter>): List<Line> {
            val (target, max) = when (lengthSetting) {
                0 -> 80 to 140
                2 -> 280 to 460
                else -> 160 to 260
            }
            val out = ArrayList<Line>()
            val sb = StringBuilder()
            var start = 0.0
            var end = 0.0
            var chapterIdx = -1
            fun flush() {
                if (sb.isNotEmpty()) {
                    out += Line(start, end, sb.toString().trim())
                    sb.clear()
                }
            }
            for (c in cues) {
                val ci = chapters.indexOfLast { it.start <= c.start + 0.5 }
                if (ci != chapterIdx) {
                    flush()
                    chapterIdx = ci
                }
                if (sb.isNotEmpty() && c.start - end > 2.5) flush()
                if (sb.isEmpty()) start = c.start else sb.append(' ')
                sb.append(c.text)
                end = c.start + c.dur
                val done = Regex("[.?!][\"')\\]]?$").containsMatchIn(sb)
                if ((sb.length >= target && done) || sb.length >= max) flush()
            }
            flush()
            return out
        }

        fun formatTime(sec: Double): String {
            val t = sec.toInt().coerceAtLeast(0)
            val h = t / 3600
            val m = (t % 3600) / 60
            val s = t % 60
            return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s) else "%d:%02d".format(java.util.Locale.ROOT, m, s)
        }
    }
}
