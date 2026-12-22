package app.marginalia.data
import app.obsi.core.data.Opml

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The channels you follow somewhere else, read from the file that app gives you:
 * - YouTube (Google Takeout): subscriptions.csv, "Channel Id,Channel Url,Channel Title".
 * - NewPipe, Tubular, LibreTube: a JSON file with a "subscriptions" list of url and name.
 * - FreeTube, Grayjay and feed readers: OPML, with YouTube feed links (channel_id=UC...).
 * Anything else that holds channel links still gives those channels, with no names.
 */
object SubsImport {
    private val channelId = Regex("UC[A-Za-z0-9_-]{22}")

    fun url(id: String) = "https://www.youtube.com/channel/$id"

    /** The most of one file (or one file in a zip) that is read. A list of channels is far smaller. */
    const val MAX_BYTES = 20 * 1024 * 1024

    /**
     * Every channel in a picked file. Takeout comes as a .zip, maybe with your videos in it too: it is read as
     * it streams, and only its small list files are kept, so there is no need to open the zip first. A file
     * whose name says "subscriptions" wins; with none (Takeout in another language), every list file counts.
     */
    fun read(input: java.io.InputStream): List<Channel> {
        val buf = java.io.BufferedInputStream(input)
        buf.mark(4)
        val head = ByteArray(2).also { buf.read(it) }
        buf.reset()
        if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) return read(readCapped(buf).decodeToString())
        val named = ArrayList<Channel>()
        val other = ArrayList<Channel>()
        runCatching {
            java.util.zip.ZipInputStream(buf).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name.lowercase()
                    val list = !e.isDirectory && listOf(".csv", ".json", ".opml", ".xml").any { name.endsWith(it) }
                    if (!list) continue
                    val bytes = readCapped(z)
                    if (bytes.size >= MAX_BYTES) continue
                    (if ("subscri" in name || name.endsWith(".opml")) named else other) += read(bytes.decodeToString())
                }
            }
        }
        return named.ifEmpty { other }.distinctBy { it.url }
    }

    private fun readCapped(input: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val b = ByteArray(64 * 1024)
        while (out.size() < MAX_BYTES) {
            val n = input.read(b)
            if (n < 0) break
            out.write(b, 0, n)
        }
        return out.toByteArray()
    }

    /** Every channel in [text], once each, in file order. Nothing found gives an empty list. */
    fun read(text: String): List<Channel> {
        val t = text.trimStart('\uFEFF').trim()
        val found = when {
            t.startsWith("{") || t.startsWith("[") -> fromJson(t)
            t.startsWith("<") -> fromOpml(t)
            else -> fromCsv(t)
        }.ifEmpty { anyLinks(t) }
        return found.distinctBy { it.url }
    }

    private fun fromJson(t: String): List<Channel> = runCatching {
        val root = Json.parseToJsonElement(t)
        val list = when (root) {
            is JsonObject -> root["subscriptions"] as? JsonArray
            is JsonArray -> root
            else -> null
        } ?: return emptyList()
        list.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val link = (o["url"] ?: o["channelUrl"] ?: o["channelId"])?.jsonPrimitive?.contentOrNull.orEmpty()
            val id = channelId.find(link)?.value ?: return@mapNotNull null
            Channel(url(id), (o["name"] ?: o["title"])?.jsonPrimitive?.contentOrNull.orEmpty().trim())
        }
    }.getOrDefault(emptyList())

    private fun fromOpml(t: String): List<Channel> = Opml.read(t).mapNotNull { e ->
        channelId.find(e.url)?.value?.let { Channel(url(it), e.title) }
    }

    /** Takeout's CSV. Its header is in your own language, so lines are known by the channel id, not by the header. */
    private fun fromCsv(t: String): List<Channel> = t.lines().mapNotNull { line ->
        val cells = cells(line)
        val id = cells.firstOrNull()?.trim()?.takeIf { channelId.matches(it) } ?: return@mapNotNull null
        Channel(url(id), cells.getOrNull(2)?.trim().orEmpty())
    }

    /** One CSV line's cells. A cell in quotes may hold commas, and "" inside it is one quote. */
    internal fun cells(line: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && line.getOrNull(i + 1) == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString()
        return out
    }

    private fun anyLinks(t: String): List<Channel> =
        Regex("""(?:/channel/|channel_id=)(UC[A-Za-z0-9_-]{22})""").findAll(t).map { Channel(url(it.groupValues[1]), "") }.toList()

    /** [list] without the channels already in [have] (the same channel id counts as the same channel). */
    fun newOnes(list: List<Channel>, have: List<Channel>): List<Channel> {
        val ids = have.mapNotNullTo(HashSet()) { channelId.find(it.url)?.value }
        val urls = have.mapTo(HashSet()) { it.url }
        return list.filter { c -> c.url !in urls && channelId.find(c.url)?.value !in ids }
    }
}
