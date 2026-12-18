package app.marginalia.data

import android.content.Context
import app.obsi.core.ai.Ai
import app.obsi.core.ai.AuthorAi
import app.obsi.core.data.ChannelAuthors
import app.obsi.core.data.RealAuthor
import app.obsi.core.data.RealAuthor.From
import app.obsi.core.data.RealAuthor.Guess

/**
 * Finds who really made a video, not only who put it up. In order:
 *  1. You: an author you set by hand is never changed.
 *  2. Your rule for the channel ("every video from this channel is by …").
 *  3. YouTube's song details (a "- Topic" channel, "Provided to YouTube by").
 *  4. A link in the description to the original video: that video's channel, and its date.
 *  5. A credit line in the description, then a name in the title.
 *  6. A look on YouTube for the first upload of the same video (same length, a like title, older).
 *  7. AI, when it is set up: it weighs all of the above with the first minute of the transcript and
 *     what it knows. With AI off, the surest of 3 to 6 wins.
 * When nothing is sure enough, the channel stays the author.
 */
object AuthorFinder {
    /** What was found. [original] and [originalDate] are set when this video is a copy of another. */
    data class Found(val author: String, val from: From, val original: String = "", val originalDate: String = "")

    suspend fun find(context: Context, yt: YouTube, meta: VideoMeta, opening: String): Found {
        val channel = meta.uploader
        ChannelAuthors.get(context, channel)?.let { return Found(it, From.Rule) }

        val music = RealAuthor.fromMusic(meta.description, channel)
        if (music != null) return Found(music.name, From.Music)

        val hints = mutableListOf<Guess>()

        // A link to the original: its channel is the maker, unless it is this same channel.
        for (oid in RealAuthor.originalIds(meta.description, meta.id)) {
            val b = yt.basics(oid) ?: continue
            if (b.second.isBlank() || RealAuthor.same(b.second, channel)) continue
            hints += Guess(b.second, From.Original, 90, oid)
            break
        }
        RealAuthor.fromCredit(meta.description, channel)?.let { hints += it }
        RealAuthor.fromTitle(meta.title, channel)?.let { hints += it }

        // The first upload of the same video, when nothing above is sure.
        if ((RealAuthor.best(hints)?.sure ?: 0) < 90) {
            firstUpload(yt, meta)?.let { (name, id) ->
                val agrees = hints.any { RealAuthor.same(it.name, name) }
                hints += Guess(name, From.Lookup, if (agrees) 88 else 70, id)
            }
        }

        var pick = RealAuthor.best(hints)
        if ((pick?.sure ?: 0) < 90 && Ai.readyNow) {
            val ai = runCatching {
                AuthorAi.guess(context, AuthorAi.Clues(meta.id, meta.title, channel, meta.description, opening, hints))
            }.getOrNull()
            // AI wins when it is surer than the rules; it also settles a fight between two rule guesses.
            if (ai != null && ai.sure >= RealAuthor.ENOUGH && ai.sure >= (pick?.sure ?: 0)) pick = ai
            // AI sure the channel made it: keep the channel.
            if (ai != null && ai.sure >= 80 && RealAuthor.same(ai.name, channel)) pick = null
        }
        val p = pick
        if (p == null || RealAuthor.same(p.name, channel)) return Found(channel, From.Channel)

        // The original video and its date, when one was found for this same maker.
        val oid = p.originalId.ifBlank { hints.firstOrNull { it.originalId.isNotBlank() && RealAuthor.same(it.name, p.name) }?.originalId.orEmpty() }
        if (oid.isBlank()) return Found(p.name, p.from)
        val date = runCatching { yt.watchPageDate(oid) }.getOrNull().orEmpty()
        return Found(p.name, p.from, "https://www.youtube.com/watch?v=$oid", date)
    }

    /**
     * Looks on YouTube for the same video put up earlier by another channel: about the same length and
     * a title that shares most of its words. Gives that channel's name and the video's id.
     */
    private suspend fun firstUpload(yt: YouTube, meta: VideoMeta): Pair<String, String>? {
        if (meta.durationSec < 30) return null
        val hits = runCatching { ChannelSource.search(yt, cleanTitle(meta.title)) }.getOrNull() ?: return null
        val mine = words(meta.title)
        val myTime = runCatching { java.time.OffsetDateTime.parse(meta.published).toInstant().toEpochMilli() }
            .recoverCatching { java.time.LocalDate.parse(meta.published.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }
            .getOrNull() ?: Long.MAX_VALUE
        return hits.asSequence().filterIsInstance<ChannelSource.Hit.Vid>().map { it.video }
            .filter { it.meta.id != meta.id && it.channelName.isNotBlank() && !RealAuthor.same(it.channelName, meta.uploader) }
            .filter { kotlin.math.abs(it.meta.durationSec - meta.durationSec) <= 3 }
            .filter { overlap(mine, words(it.meta.title)) >= 0.4 }
            .filter { it.publishedMs in 1 until myTime }
            .minByOrNull { it.publishedMs }
            ?.let { it.channelName to it.meta.id }
    }

    private fun cleanTitle(t: String) = t.replace(Regex("""[#|]|\s+-\s+|[\[(].*?[\])]"""), " ").replace(Regex("""\s+"""), " ").trim().take(90)
    private fun words(t: String) = t.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length > 2 }.toSet()
    private fun overlap(a: Set<String>, b: Set<String>): Double = if (a.isEmpty() || b.isEmpty()) 0.0 else a.intersect(b).size.toDouble() / minOf(a.size, b.size)
}
