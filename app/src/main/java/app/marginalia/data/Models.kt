package app.marginalia.data

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import kotlinx.serialization.Serializable

@Serializable
data class VideoMeta(
    val id: String,
    val title: String,
    val author: String,
    val description: String = "",
    val published: String = "",
    val durationSec: Int = 0,
    /** The channel that put the video up. Empty on videos saved before 2.72: then [author] is the channel. */
    val channel: String = "",
    /** How [author] was found: a [app.obsi.core.data.RealAuthor.From] id. Empty = not looked at yet. */
    val authorFrom: String = "",
    /** The first upload of this video, when this one is a re-upload. */
    val original: String = "",
    /** When this copy went up, when [published] is the original's date. */
    val uploaded: String = "",
) {
    /** Who put it up on YouTube. */
    val uploader: String get() = channel.ifBlank { author }
    val url: String get() = "https://www.youtube.com/watch?v=$id"
    val thumb: String get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
}








@Serializable
data class SavedVideo(
    val meta: VideoMeta,
    val chapters: List<Chapter> = emptyList(),
    val highlights: List<Highlight> = emptyList(),
    val positionSec: Double = 0.0,
    val pinned: Boolean = false,
    val updatedAt: Long = 0L,
    val clippedAt: Long = 0L,
    val tags: List<String> = emptyList(),
    val category: String = "",
    /** Empty = in the main library. Otherwise the video lives in that playlist only. */
    val playlistId: String = "",
    val addedAt: Long = 0L,
    /** Where the last clip of this video went, so it can be opened in Obsidian. */
    val noteVault: String = "",
    val notePath: String = "",
    /** What was filled in the last time this video was clipped. It comes back next time. */
    val lastClip: ClipMemo? = null,
    /** When you finished it, by hand or by watching it to the end. 0 means not done. */
    val doneAt: Long = 0L,
    /** Last time it played, so what you just watched comes first. */
    val playedAt: Long = 0L,
    /** How many times it played to the end. */
    val reads: Int = 0,
    /**
     * Highlights removed here, by id, with when. Another phone joins its copy of this video with ours
     * (see [combineSynced]); without these marks its old copy would bring a removed highlight back.
     */
    val goneHighlights: Map<String, Long> = emptyMap(),
) {
    val done: Boolean get() = doneAt > 0

    /**
     * A video only in the queue (or only in an imported playlist) moves to the library once you use it: you watch a minute of it, finish it,
     * highlight it, clip it, pin it or tag it. Until then it stays out of the library list.
     */
    fun keptIfUsed(): SavedVideo =
        if (playlistId == TRAILER) { if (yours) copy(playlistId = "") else this }
        else if (playlistId.isNotEmpty() && used) copy(playlistId = "")
        else this

    /** Something you made in it: a highlight, a clip, a pin or a tag. Watching alone is not. */
    val yours: Boolean
        get() = highlights.isNotEmpty() || clippedAt > 0 || pinned || tags.isNotEmpty()

    /** Something of yours is in it: you watched a minute, finished it, highlighted, clipped, pinned or tagged it. */
    val used: Boolean
        get() = done || highlights.isNotEmpty() || clippedAt > 0 || positionSec >= 60 || pinned || tags.isNotEmpty()

    /** In the main library. Queue-only videos and videos of an imported playlist you have not used are not. */
    val inLibrary: Boolean get() = playlistId.isEmpty()

    companion object {
        /** In [playlistId]: the video is in the queue only, not in the library yet. */
        const val QUEUE_ONLY = "queue"
        /**
         * In [playlistId]: a trailer opened from Movies. Watching it, even to the end, does not save it; a
         * highlight, clip, pin or tag does. Otherwise it goes once the player moves off it.
         */
        const val TRAILER = "trailer"
        /** Held, not in the library: in the queue only, or a trailer. */
        fun held(playlistId: String) = playlistId == QUEUE_ONLY || playlistId == TRAILER
    }

    /** Where to start. A video you finished starts over, so it does not end again in a few seconds. */
    val resumeSec: Double
        get() = if (meta.durationSec > 0 && positionSec >= meta.durationSec - 10) 0.0 else positionSec
}

/** The ids of the videos in the main library. Use it for every "In your library" label and filter. */
fun libraryIds(videos: List<SavedVideo>): Set<String> = videos.asSequence().filter { it.inLibrary }.map { it.meta.id }.toSet()

/**
 * The videos another phone gets. Queue-only videos stay on this phone. The description and chapters stay
 * too: YouTube gives them again when the video is opened there, and they were most of the sync file, which
 * is written into the vault on every change.
 */
fun syncedVideos(videos: List<SavedVideo>): List<SavedVideo> = videos.mapNotNull { v ->
    if (SavedVideo.held(v.playlistId)) null else forSync(v)
}

/** [v] without what YouTube gives again: the description and chapters. */
fun forSync(v: SavedVideo): SavedVideo =
    if (v.meta.description.isEmpty() && v.chapters.isEmpty()) v else v.copy(meta = v.meta.copy(description = ""), chapters = emptyList())

/** [v] with the description and chapters of [had] when it came without them, as [syncedVideos] sends it. */
fun withLocalExtras(v: SavedVideo, had: SavedVideo?): SavedVideo {
    if (had == null) return v
    val desc = v.meta.description.ifEmpty { had.meta.description }
    val chapters = v.chapters.ifEmpty { had.chapters }
    return if (desc === v.meta.description && chapters === v.chapters) v else v.copy(meta = v.meta.copy(description = desc), chapters = chapters)
}

/** Another phone's library, plus this phone's queue-only videos it does not know about. */
fun mergeSynced(incoming: List<SavedVideo>, local: List<SavedVideo>): List<SavedVideo> {
    val ids = incoming.mapTo(HashSet()) { it.meta.id }
    val byId = local.associateBy { it.meta.id }
    return incoming.map { withLocalExtras(it, byId[it.meta.id]) } + local.filter { SavedVideo.held(it.playlistId) && it.meta.id !in ids }
}

/** How long a removal mark of a highlight is kept: long after every phone has synced it. */
private const val KEEP_GONE_MS = 180L * 24 * 60 * 60 * 1000

/**
 * [new] with removal marks for the highlights it no longer has from [old], and without marks for any
 * that came back (an undo). So a removal reaches the other phones, and an undone one does not.
 */
fun withGoneMarks(old: SavedVideo?, new: SavedVideo, now: Long): SavedVideo {
    if (old == null || old.highlights === new.highlights) return new
    val have = new.highlights.mapTo(HashSet()) { it.id }
    val removed = old.highlights.filter { it.id !in have }.map { it.id }
    val back = new.goneHighlights.keys.filter { it in have }
    if (removed.isEmpty() && back.isEmpty()) return new
    return new.copy(goneHighlights = new.goneHighlights - back.toSet() + removed.associateWith { now })
}

/**
 * Two phones' copies of one video, joined. Nothing is lost because the other phone played the video
 * later: highlights are joined by id (the newer copy's version of each wins, a removal mark wins over
 * both), the place is the one from the copy that played last, and the rest comes from [newer].
 * The same on every phone, whichever runs it.
 */
fun combineSynced(newer: SavedVideo, older: SavedVideo): SavedVideo {
    val gone = HashMap(older.goneHighlights).apply { newer.goneHighlights.forEach { (id, at) -> if (at > (this[id] ?: 0L)) this[id] = at } }
    val cutoff = maxOf(newer.updatedAt, older.updatedAt, newer.playedAt, older.playedAt) - KEEP_GONE_MS
    gone.entries.removeAll { it.value < cutoff }
    val newerIds = newer.highlights.mapTo(HashSet()) { it.id }
    val onlyOlder = older.highlights.filter { it.id !in newerIds && it.id !in gone }
    val kept = newer.highlights.filter { it.id !in gone }
    val highlights = if (onlyOlder.isEmpty()) kept else (kept + onlyOlder).sortedWith(compareBy({ it.startSec }, { it.id }))
    val place = if (older.playedAt > newer.playedAt) older else newer
    val clip = if (older.clippedAt > newer.clippedAt) older else newer
    return withLocalExtras(newer, older).copy(
        highlights = highlights,
        goneHighlights = gone,
        positionSec = place.positionSec,
        playedAt = place.playedAt,
        reads = maxOf(newer.reads, older.reads),
        clippedAt = clip.clippedAt,
        noteVault = clip.noteVault,
        notePath = clip.notePath,
        lastClip = clip.lastClip ?: newer.lastClip,
    )
}

/** A video without what changes every few seconds while it plays, for deciding when to write the sync file. */
fun quietForSync(v: SavedVideo): SavedVideo = v.copy(positionSec = 0.0, playedAt = 0L, updatedAt = 0L)

/** [list] with [id] put back at [at], or at the end when the list got shorter. */
fun insertAt(list: List<String>, id: String, at: Int): List<String> {
    val without = list - id
    return without.toMutableList().apply { add(at.coerceIn(0, without.size), id) }
}

/** "Watched once", "Watched 3 times", or nothing. */
fun watchedTimes(n: Int): String = when { n <= 0 -> ""; n == 1 -> "Watched once"; else -> "Watched $n times" }
