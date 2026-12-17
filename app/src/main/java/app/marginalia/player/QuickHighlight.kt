package app.marginalia.player

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import app.marginalia.MarginaliaApp
import app.obsi.core.data.Highlight
import app.obsi.core.data.Highlights
import app.marginalia.data.YouTube
import app.obsi.core.data.TranscriptDoc

/**
 * Highlights the sentence being spoken right now, without opening the app.
 * Used by the Highlight button on the media notification and the lock screen.
 */
object QuickHighlight {
    /** What a built transcript was made from. Any change means it is built again. */
    private data class Key(val id: String, val stamp: Long, val chapters: List<Chapter>, val lineLength: Int, val timestamps: Boolean)

    /** The last transcript built, so a tap on Highlight does not read and lay out the whole file again. */
    @Volatile private var cached: Pair<Key, TranscriptDoc>? = null

    private fun keyFor(app: MarginaliaApp, video: app.marginalia.data.SavedVideo): Key {
        val s = app.settings.value
        return Key(video.meta.id, app.library.transcriptStamp(video.meta.id), video.chapters, s.lineLength, s.showTimestamps)
    }

    /** The transcript laid out for [video], from the cache when nothing changed. Null when there is none. */
    private fun docFor(app: MarginaliaApp, video: app.marginalia.data.SavedVideo): TranscriptDoc? {
        val key = keyFor(app, video)
        cached?.let { (k, d) -> if (k == key) return d }
        val transcript = app.library.loadTranscript(video.meta.id) ?: return null
        val doc = TranscriptDoc.build(transcript.cues, video.chapters, key.lineLength, key.timestamps)
        cached = key to doc
        return doc
    }

    /** Builds the playing video's transcript ahead of time, off the main thread. */
    fun warm(app: MarginaliaApp, id: String) {
        val video = app.library.get(id) ?: return
        runCatching { docFor(app, video) }
    }

    /** Returns a short message for the user. */
    fun run(app: MarginaliaApp): String {
        val ps = app.player.state.value
        val id = ps.videoId ?: return "Nothing is playing."
        val video = app.library.get(id) ?: return "This video is not in your library."
        val doc = docFor(app, video)
        if (doc == null) {
            // No captions, for example a song. Keep the moment, so a note can be added to it later.
            val t = ps.positionSec
            val mark = Highlight(java.util.UUID.randomUUID().toString(), t, t, "", "", app.settings.value.highlightColor, createdAt = System.currentTimeMillis())
            app.library.edit(id) { it.copy(highlights = it.highlights + mark) }
            return "Marked " + YouTube.formatTime(t) + "."
        }
        val s = app.settings.value
        val w = doc.wordAtTime(ps.positionSec)
        if (w < 0) return "No words here yet."

        fun endsSentence(i: Int): Boolean {
            val from = doc.words[i].charStart
            val to = if (i < doc.words.lastIndex) doc.words[i + 1].charStart else doc.text.length
            return doc.text.substring(from, to).trimEnd().trimEnd('"', '\'', ')', '”').let { it.endsWith('.') || it.endsWith('?') || it.endsWith('!') }
        }
        var a = w
        while (a > 0 && w - a < 40 && !endsSentence(a - 1)) a--
        var b = w
        while (b < doc.words.lastIndex && b - w < 40 && !endsSentence(b)) b++

        val next = Highlights.apply(video.highlights, doc.words, doc::plainText, a, b, s.highlightColor)
        app.library.edit(id) { it.copy(highlights = next) }
        return "Highlighted: " + doc.plainText(a, b).take(60)
    }
}
