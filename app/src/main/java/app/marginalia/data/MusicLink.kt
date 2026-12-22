package app.marginalia.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * A song shared from a music app (Spotify, Apple Music, SoundCloud and others), found on YouTube so it plays
 * here with its words. song.link (Odesli, free) names the same song on YouTube; when it cannot, the song's
 * name and singer are read off the shared page and searched for.
 */
object MusicLink {
    /** What a music link became: a YouTube video, or words to search for. Both null: nothing found. */
    data class Found(val videoId: String? = null, val words: String? = null)

    fun isMusicLink(text: String): Boolean = app.obsi.core.link.Links.firstLink(text)?.let(app.obsi.core.link.Links::isMusicLink) == true

    fun odesliUrl(link: String): String =
        "https://api.song.link/v1-alpha.1/links?url=" + java.net.URLEncoder.encode(link, "UTF-8")

    /** The YouTube video in song.link's answer, else the song's name and singer. */
    fun fromOdesli(body: String): Found = runCatching {
        val root = Json.parseToJsonElement(body) as JsonObject
        val links = root["linksByPlatform"] as? JsonObject
        val yt = listOf("youtube", "youtubeMusic").firstNotNullOfOrNull { p ->
            ((links?.get(p) as? JsonObject)?.get("url"))?.jsonPrimitive?.contentOrNull?.let(YouTube::extractId)
        }
        val key = root["entityUniqueId"]?.jsonPrimitive?.contentOrNull
        val entity = ((root["entitiesByUniqueId"] as? JsonObject)?.get(key ?: "")) as? JsonObject
        val title = entity?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
        val artist = entity?.get("artistName")?.jsonPrimitive?.contentOrNull.orEmpty()
        Found(yt, words(title, artist))
    }.getOrDefault(Found())

    /** Words to search for, read off the shared page's own title and description. */
    fun fromPage(html: String): Found {
        fun meta(name: String): String = Regex(
            """<meta[^>]+(?:property|name)=["']$name["'][^>]*content=["']([^"']*)["']""", RegexOption.IGNORE_CASE,
        ).find(html)?.groupValues?.get(1)?.let(::unescape).orEmpty()
        val title = meta("og:title").ifBlank {
            Regex("<title[^>]*>([^<]*)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let(::unescape).orEmpty()
        }
        // Spotify: "The Weeknd · After Hours · Song · 2019". The first part is the singer.
        val desc = meta("og:description")
        val artist = if (" · " in desc) desc.substringBefore(" · ") else meta("music:musician_description")
        return Found(words = words(clean(title), artist))
    }

    /** A page title without the app's own words: "Song - Song by Singer - Apple Music" becomes "Song - Song by Singer". */
    fun clean(title: String): String = title
        .replace("\u200E", "")
        .replace(Regex("""\s*[|\-–]\s*(Spotify|Apple Music|SoundCloud|Deezer|TIDAL|Amazon Music|Bandcamp|Shazam|Apple Podcasts)\s*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+on (Spotify|Apple Music|SoundCloud|Deezer|TIDAL|Amazon Music|Apple Podcasts)\s*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""^(Listen to|Stream)\s+""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*-\s*(song|single|album|EP) (and lyrics )?by\s+""", RegexOption.IGNORE_CASE), " ")
        .trim()

    /** "Song Singer", or null when there is nothing to search for. The singer is left out when the title has it. */
    fun words(title: String, artist: String): String? {
        val t = title.trim()
        val a = artist.trim()
        if (t.isBlank()) return null
        return if (a.isBlank() || t.contains(a, ignoreCase = true)) t else "$t $a"
    }

    private fun unescape(s: String) = s.replace("&lrm;", "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").trim()

    /** Finds [link] on YouTube. Call it off the main thread; it asks the network. */
    suspend fun find(http: OkHttpClient, link: String): Found = withContext(Dispatchers.IO) {
        val odesli = runCatching {
            http.newCall(Request.Builder().url(odesliUrl(link)).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull()?.let(::fromOdesli) ?: Found()
        if (odesli.videoId != null) return@withContext odesli
        val page = runCatching {
            http.newCall(Request.Builder().url(link).header("Accept-Language", "en").build()).execute().use { r -> if (r.isSuccessful) r.body?.string()?.take(400_000) else null }
        }.getOrNull()?.let(::fromPage) ?: Found()
        Found(words = odesli.words ?: page.words)
    }
}
