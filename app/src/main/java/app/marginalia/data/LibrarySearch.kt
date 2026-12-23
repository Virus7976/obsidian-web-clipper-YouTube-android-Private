package app.marginalia.data

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*
import app.obsi.core.search.Words
import app.obsi.core.search.SearchQuery
import app.obsi.core.search.SearchRank

enum class HitKind { Video, Highlight, Text, Playlist, Channel }

/**
 * One row in the library search. A highlight hit carries the video it is in and the second it starts at,
 * so a tap can open the reader right there.
 */
data class Hit(
    val kind: HitKind,
    val title: String,
    val subtitle: String = "",
    /** Positions in [title] to draw bold. */
    val matched: List<Int> = emptyList(),
    val snippet: String? = null,
    val snippetMatch: IntRange? = null,
    val score: Double = 0.0,
    val videoId: String = "",
    val sec: Double = 0.0,
    /** Playlist id or channel address. */
    val ref: String = "",
    val color: Int = 0,
    /** The highlight's own id, for a highlight hit: two highlights can start on the same second. */
    val id: String = "",
) {
    /** A key no other row in the same list has: a word found twice in one line differs by where it starts. */
    val key: String get() = listOf(kind.name, videoId, sec.toString(), ref, id, snippetMatch?.first?.toString() ?: "", title).joinToString("|")
}

/**
 * Search over everything you saved, in the spirit of Obsidian's Omnisearch.
 * Type a few letters of a title, a channel, a tag, or a phrase you highlighted or wrote.
 * Skipped letters are forgiven in names. Several words must all match. `#word` looks only at tags and categories.
 * Case, accents and apostrophes do not count: "cafe" finds "Café", "dont" finds "don’t".
 * Hidden filters narrow it (see [SearchQuery]): `by:huberman`, `tag:sleep`, `is:new`, `has:highlights`,
 * `after:30d`, `>20m`, `in:highlights`, `-word`. Filters alone, with no words, list what fits, newest first.
 */
object LibrarySearch {
    private const val MAX_HIGHLIGHTS = 40

    /** The filters this search reads. */
    val KEYS = SearchQuery.ALL_KEYS

    /** [raw] read with this search's filters. */
    fun query(raw: String): SearchQuery = SearchQuery.parse(raw, KEYS)

    /** True when [v] passes every filter in [sq]. */
    fun keeps(sq: SearchQuery, v: SavedVideo): Boolean = sq.keeps(
        by = listOf(v.meta.author, v.meta.channel),
        tags = v.tags + v.category,
        done = v.done,
        opened = v.playedAt > 0 || v.positionSec > 1.0,
        pinned = v.pinned,
        highlights = v.highlights.any { it.text.isNotBlank() },
        notes = v.highlights.any { it.note.isNotBlank() },
        time = v.addedAt.takeIf { it > 0 } ?: v.clippedAt,
        lengthSec = v.meta.durationSec,
        words = listOf(v.meta.title, v.meta.author, v.category) + v.tags,
    )

    /** The videos that pass the filters in [raw], for searches that run elsewhere (the full text). */
    fun pool(raw: String, videos: List<SavedVideo>): List<SavedVideo> {
        val sq = query(raw)
        return if (sq.hasFilters) videos.filter { keeps(sq, it) } else videos
    }

    /** When it was last touched, for the small lift recent things get. */
    private fun touched(v: SavedVideo) = maxOf(v.playedAt, v.addedAt, v.updatedAt)

    fun search(
        raw: String,
        videos: List<SavedVideo>,
        playlists: List<Playlist>,
        channels: List<Channel>,
        limit: Int = 90,
        now: Long = System.currentTimeMillis(),
    ): List<Hit> {
        if (raw.isBlank()) return emptyList()
        val sq = query(raw)
        var q = sq.text.trim()
        val tagsOnly = q.startsWith("#")
        if (tagsOnly) q = q.drop(1).trim()
        val tokens = Words.queryWords(q)
        val pool = if (sq.hasFilters) videos.filter { keeps(sq, it) } else videos
        if (tokens.isEmpty() && !tagsOnly) return if (sq.hasFilters) filtered(sq, pool, limit) else emptyList()
        val out = ArrayList<Hit>()

        // ---- videos
        if (sq.inOk("videos")) for (v in pool) {
            var total = 0.0
            var ok = true
            var at: List<Int> = emptyList()
            for (tk in tokens) {
                val inTitle = Words.fuzzyName(v.meta.title, tk)
                val inAuthor = Words.fuzzyName(v.meta.author, tk)
                val inTag = v.tags.any { Words.has(it, tk) } || Words.has(v.category, tk)
                val best = when {
                    tagsOnly -> if (inTag) 120.0 else -1.0
                    inTitle != null -> { if (tokens.size == 1) at = inTitle.at; inTitle.score * 3 }
                    inAuthor != null -> inAuthor.score * 1.5
                    inTag -> 90.0
                    else -> -1.0
                }
                if (best < 0) { ok = false; break }
                total += best
            }
            if (tokens.isEmpty() && tagsOnly) total = if (v.tags.isNotEmpty() || v.category.isNotBlank()) 50.0 else { ok = false; 0.0 }
            if (!ok) continue
            if (v.pinned) total += 6
            total += SearchRank.recency(touched(v), now)
            out += Hit(
                HitKind.Video, v.meta.title,
                listOf(v.meta.author, v.category).filter { it.isNotBlank() }.joinToString(" · "),
                at, score = total, videoId = v.meta.id,
            )
        }
        if (tagsOnly) {
            // Highlights with that tag too.
            if (sq.inOk("highlights")) for (v in pool) for (h in v.highlights) {
                if (h.tags.isEmpty() || !tokens.all { t -> h.tags.any { g -> Words.has(g, t) } }) continue
                if (!sq.notWordsOk(h.text, h.note)) continue
                out += Hit(
                    HitKind.Highlight, v.meta.title, YouTube.formatTime(h.startSec) + " · " + h.tags.joinToString(" ") { "#$it" },
                    snippet = h.text.ifBlank { h.note }.take(140), score = 80.0, videoId = v.meta.id, sec = h.startSec, color = h.color,
                    id = h.id,
                )
            }
            return out.sortedByDescending { it.score }.take(limit)
        }

        // ---- highlights and notes
        val phrase = tokens.joinToString(" ")
        val marks = ArrayList<Hit>()
        if (sq.inOk("highlights")) for (v in pool) for (h in v.highlights) {
            if (h.text.isBlank() && h.note.isBlank()) continue
            if (!sq.notWordsOk(h.text, h.note)) continue
            val text = Words.fold(h.text)
            val note = Words.fold(h.note)
            // Who first said it counts too: "simpsons" finds a Simpsons line heard in a mix.
            val said = Words.fold(h.source?.name.orEmpty())
            // What AI wrote about it: "winston julia" finds the highlight it called "Winston breaks up with Julia".
            val headline = Words.fold(h.headline)
            val about = Words.fold(h.about)
            if (!tokens.all { t -> text.has(t) || note.has(t) || said.has(t) || headline.has(t) || about.has(t) || h.tags.any { g -> Words.has(g, t) } }) continue
            var s = 40.0
            if (text.has(phrase) || note.has(phrase)) s += 120.0
            else if (headline.has(phrase)) s += 60.0
            if (tokens.any { note.has(it) }) s += 12.0
            // A word that starts a word beats one inside another: "art" finds "art" before "start".
            s += tokens.count { text.startsWord(it) || note.startsWord(it) } * 6.0
            s += tokens.sumOf { tk -> minOf(text.count(tk) + note.count(tk), 4) * 3.0 }
            // Where to show the match: the words, else the note, else what AI wrote. A match only in the tags has no place to mark.
            val from = listOf(text, note, headline, about).firstOrNull { f -> f.original.isNotBlank() && tokens.any { f.has(it) } }
                ?: if (h.text.isNotBlank()) text else note
            val snip = tokens.firstNotNullOfOrNull { from.find(it) }?.let { snippetAround(from.original, it) }
            marks += Hit(
                HitKind.Highlight, v.meta.title,
                YouTube.formatTime(h.startSec) + if (h.note.isNotBlank() && from === text) " · " + h.note.take(80) else "",
                snippet = snip?.first ?: from.original.take(140), snippetMatch = snip?.second, score = s,
                videoId = v.meta.id, sec = h.startSec, color = h.color, id = h.id,
            )
        }
        out += marks.sortedByDescending { it.score }.take(MAX_HIGHLIGHTS)

        // Playlists and channels have no state, length or date: a filter other than in: leaves them out.
        val lists = sq.onlyKinds

        // ---- playlists
        if (lists && sq.inOk("playlists")) for (p in playlists) {
            if (!sq.notWordsOk(p.title)) continue
            var total = 0.0
            var ok = true
            for (tk in tokens) {
                val f = Words.fuzzyName(p.title, tk)
                if (f == null) { ok = false; break }
                total += f.score * 2.5
            }
            if (ok) out += Hit(HitKind.Playlist, p.title, if (p.folder) "Folder · " + app.obsi.core.data.PlaylistTree.countLabel(playlists, p.id) else "${p.videoIds.size} video${if (p.videoIds.size == 1) "" else "s"}", score = total, ref = p.id)
        }

        // ---- channels
        if (lists && sq.inOk("channels")) for (c in channels) {
            if (!sq.notWordsOk(c.name)) continue
            var total = 0.0
            var ok = true
            for (tk in tokens) {
                val f = Words.fuzzyName(c.name, tk)
                if (f == null) { ok = false; break }
                total += f.score * 2.5
            }
            if (ok) out += Hit(HitKind.Channel, c.name, "Following", score = total, ref = c.url)
        }

        return out.sortedWith(compareByDescending<Hit> { it.score }.thenBy { it.title.lowercase() }).take(limit)
    }

    /**
     * Filters with no words: the videos that fit, newest first, or with `in:highlights` their highlights,
     * newest first. So `is:new >20m` is a list of long videos not started yet.
     */
    private fun filtered(sq: SearchQuery, pool: List<SavedVideo>, limit: Int): List<Hit> {
        if (sq.values(SearchQuery.IN).any { SearchQuery.canonical(SearchQuery.IN, it) == "highlights" }) {
            return pool.flatMap { v -> v.highlights.filter { (it.text.isNotBlank() || it.note.isNotBlank()) && sq.notWordsOk(it.text, it.note) }.map { v to it } }
                .sortedByDescending { (v, h) -> maxOf(h.createdAt, v.addedAt) }
                .take(limit)
                .map { (v, h) ->
                    Hit(
                        HitKind.Highlight, v.meta.title, YouTube.formatTime(h.startSec),
                        snippet = h.text.ifBlank { h.note }.take(140), videoId = v.meta.id, sec = h.startSec, color = h.color, id = h.id,
                    )
                }
        }
        if (!sq.inOk("videos")) return emptyList()
        return pool.sortedWith(compareByDescending<SavedVideo> { it.pinned }.thenByDescending { touched(it) }).take(limit).map { v ->
            Hit(
                HitKind.Video, v.meta.title,
                listOf(v.meta.author, v.category).filter { it.isNotBlank() }.joinToString(" · "),
                score = 1.0, videoId = v.meta.id,
            )
        }
    }

    /** A short piece of [text] around [at], with the match marked by its range. */
    private fun snippetAround(text: String, at: IntRange): Pair<String, IntRange> {
        val i = at.first
        val from = (i - 50).coerceAtLeast(0)
        val to = (at.last + 1 + 100).coerceAtMost(text.length)
        val lead = if (from > 0) "…" else ""
        val s = lead + text.substring(from, to) + if (to < text.length) "…" else ""
        val start = lead.length + (i - from)
        return s to (start until start + (at.last + 1 - i))
    }
}
