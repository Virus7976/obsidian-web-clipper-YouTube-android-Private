package app.marginalia.data

import app.obsi.core.data.Chapter
import app.obsi.core.data.Cue
import app.obsi.core.data.Highlight
import app.obsi.core.export.Captions
import app.obsi.core.export.ExportDoc
import app.obsi.core.export.ExportNames
import app.obsi.core.export.ObsiFile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The pure parts of saving a video out of ObsiTube and opening a `.obsi` file back in: the transcript as a
 * document, captions, clip times, and joining the highlights of a file into a video here. Tested on the computer.
 */
object VideoExportData {
    /** A clip of a highlight starts this much before its first word and ends this much after its last. */
    const val CLIP_PAD = 0.5

    /** Caption lines from YouTube's cues, for SRT and VTT. */
    fun captions(cues: List<Cue>): List<Captions.Line> = cues.map { Captions.Line(it.start, it.start + it.dur, it.text) }

    /**
     * The transcript as paragraphs of about [every] seconds, each with its time, and a heading where each chapter
     * starts. [lines] are the reader's lines ([YouTube.toLines]). Each change of voice starts a new paragraph,
     * with the name in bold when it is known ([names], see [app.obsi.core.data.TranscriptTurns]).
     */
    fun blocks(lines: List<app.obsi.core.data.Line>, chapters: List<Chapter>, every: Double = 30.0, names: Map<String, String> = emptyMap()): List<ExportDoc.Block> {
        val sortedChapters = chapters.sortedBy { it.start }
        val out = ArrayList<ExportDoc.Block>()
        // Paragraphs never run across a chapter's start: each chapter's lines are made into paragraphs on their own.
        // The voices are found over the whole video first, so they keep taking turns across chapters.
        val bounds = sortedChapters.map { it.start }
        fun chapterOf(t: Double): Int = bounds.indexOfLast { it <= t + 0.001 }
        val groups = ExportDoc.voicePieces(lines, names).groupBy { chapterOf(it.start) }
        val keys = groups.keys.sorted()
        for (k in keys) {
            if (k >= 0) sortedChapters[k].title.trim().takeIf { it.isNotEmpty() }?.let { out += ExportDoc.Block.Heading(it, 2) }
            out += ExportDoc.timedPieces(groups.getValue(k), every)
        }
        return out
    }

    /** From and to of a clip of [h] (padded by [CLIP_PAD]), kept inside the video when its length is known. */
    fun clipTimes(h: Highlight, durationSec: Int = 0): Pair<Double, Double> {
        val from = (h.startSec - CLIP_PAD).coerceAtLeast(0.0)
        var to = maxOf(h.endSec, h.startSec + 1.0) + CLIP_PAD
        if (durationSec > 0) to = to.coerceAtMost(durationSec.toDouble())
        return from to maxOf(to, from + 0.5)
    }

    /** "Clip 1:23 to 1:45": a clip's row name. */
    fun clipLabel(h: Highlight, durationSec: Int = 0): String {
        val (a, b) = clipTimes(h, durationSec)
        return "Clip ${ExportNames.clock(a)} to ${ExportNames.clock(b)}"
    }

    /** The line under a clip's row: its words in quotes, cut at [max] characters. */
    fun clipAbout(text: String, max: Int = 70): String {
        val words = text.trim().replace(Regex("\\s+"), " ")
        return "\u201C" + (if (words.length > max) words.take(max).trimEnd() + "\u2026" else words) + "\u201D"
    }

    /** The highlights clips are offered for: the most recent [max], in the order they come in the video. */
    fun clipHighlights(all: List<Highlight>, max: Int = 5): List<Highlight> =
        all.filter { !it.picture && it.endSec > it.startSec - 0.001 }
            .sortedWith(compareByDescending<Highlight> { it.createdAt }.thenByDescending { it.startSec })
            .take(max)
            .sortedBy { it.startSec }

    /** The date a document shows, from YouTube's publish date ("2024-05-01" or longer). 0 when it cannot be read. */
    fun publishedMs(published: String): Long = runCatching {
        java.time.LocalDate.parse(published.trim().take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrDefault(0L)

    // ------------------------------------------------------------------ .obsi files

    private val idPattern = Regex("^[A-Za-z0-9_-]{11}$")

    /** The YouTube id a `.obsi` item is for, from its id or its link. Null when it names no video. */
    fun videoId(item: ObsiFile.Item): String? {
        if (item.kind != "video") return null
        item.id.trim().takeIf { idPattern.matches(it) }?.let { return it }
        return YouTube.extractId(item.url)
    }

    /** What ObsiTube knows of a video from a `.obsi` file alone, for when YouTube cannot be reached. */
    fun metaOf(item: ObsiFile.Item, id: String): VideoMeta {
        val x = item.extra
        return VideoMeta(
            id = id,
            title = item.title.ifBlank { "YouTube video" },
            author = item.author,
            durationSec = x?.int("durationSec") ?: 0,
            channel = x?.text("channel").orEmpty(),
            published = x?.text("published").orEmpty(),
        )
    }

    /** What a `.obsi` file of a video carries besides the basics, so it opens well even offline. */
    fun extraOf(meta: VideoMeta): JsonObject = JsonObject(buildMap {
        if (meta.durationSec > 0) put("durationSec", JsonPrimitive(meta.durationSec))
        if (meta.channel.isNotBlank()) put("channel", JsonPrimitive(meta.channel))
        if (meta.published.isNotBlank()) put("published", JsonPrimitive(meta.published))
    })

    /**
     * The highlights of a file joined into the ones here. One with an id already here is kept as it is here (yours
     * wins); one with the same words at the same time is the same highlight too. The rest are added, in time order.
     */
    fun join(have: List<Highlight>, incoming: List<Highlight>): List<Highlight> {
        val ids = have.mapTo(HashSet()) { it.id }
        fun same(a: Highlight, b: Highlight) = kotlin.math.abs(a.startSec - b.startSec) < 0.5 && a.text.trim().equals(b.text.trim(), ignoreCase = true)
        val added = incoming.filter { h -> h.id !in ids && have.none { same(it, h) } }.distinctBy { it.id }
        if (added.isEmpty()) return have
        return (have + added).sortedWith(compareBy({ it.startSec }, { it.id }))
    }

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
}
