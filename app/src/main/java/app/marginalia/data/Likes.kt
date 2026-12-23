package app.marginalia.data

import app.obsi.core.youtube.Rating
import app.obsi.core.youtube.YouTubeAccount
import app.obsi.core.youtube.YouTubeAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.WeakHashMap

/**
 * One rating kept on the phone. [rating] is YouTube's word: LIKE, DISLIKE, or INDIFFERENT for a like taken back
 * that YouTube has not heard about yet. [sent]: YouTube has it. [queued]: send it by itself when it can (the
 * network or YouTube failed, or the session ended mid-way); a rating made while signed out is not queued, it waits
 * for the one-time offer after sign-in. [fromYouTube]: it came from the account's own Liked list.
 */
@Serializable
data class LikedVideo(
    val id: String,
    val title: String = "",
    val author: String = "",
    val durationSec: Int = 0,
    val rating: String = "LIKE",
    val at: Long = 0L,
    val sent: Boolean = false,
    val queued: Boolean = false,
    val fromYouTube: Boolean = false,
    /** Rated in this app (not only read from the account's list). These stay when another account signs in. */
    val here: Boolean = false,
    /** The account a queued rating was made for: it goes only to that account (blank: kept from before this was known). */
    val account: String = "",
) {
    val liked: Boolean get() = rating == Rating.LIKE.word
    val meta: VideoMeta get() = VideoMeta(id = id, title = title, author = author, channel = author, durationSec = durationSec)
}

@Serializable
data class LikesFile(
    val items: List<LikedVideo> = emptyList(),
    /** When the account's Liked list was last read in full. */
    val pulledAt: Long = 0L,
    /** The account this list belongs to (YouTube's key for it). Blank until it is first known. */
    val accountKey: String = "",
)

/** The rules of the Liked list, as plain functions on a list, so they are tested on the JVM. */
object LikedList {
    /** Liked videos, newest first. */
    fun liked(items: List<LikedVideo>): List<LikedVideo> = items.filter { it.liked }.sortedByDescending { it.at }

    fun ratingOf(items: List<LikedVideo>, id: String): Rating =
        items.firstOrNull { it.id == id }?.let { Rating.of(it.rating) }?.takeIf { it != Rating.NONE } ?: Rating.NONE

    /**
     * Sets [id] to [rating]. A like or dislike goes to the top of the list (newest). NONE takes it out; when
     * YouTube already had it, a mark stays (INDIFFERENT, not sent) until YouTube hears the like was taken back.
     * [base] gives the title and channel for a new one.
     */
    fun rate(items: List<LikedVideo>, base: LikedVideo, rating: Rating, now: Long, sent: Boolean, queued: Boolean): List<LikedVideo> {
        val old = items.firstOrNull { it.id == base.id }
        val rest = items.filter { it.id != base.id }
        val known = old ?: base
        val title = base.title.ifBlank { known.title }
        val author = base.author.ifBlank { known.author }
        val duration = if (base.durationSec > 0) base.durationSec else known.durationSec
        if (rating == Rating.NONE) {
            // Never on YouTube (or the removal is already sent): simply gone.
            val onYouTube = old != null && (old.sent || old.fromYouTube) && old.rating != Rating.NONE.word
            if (!onYouTube || sent) return rest
            return rest + known.copy(title = title, author = author, durationSec = duration, rating = Rating.NONE.word, at = now, sent = false, queued = queued)
        }
        // A rating set back to what YouTube already has (a dislike undone to a like YouTube still holds) needs no send.
        val alreadyThere = old != null && old.rating == Rating.NONE.word && old.fromYouTube && rating == Rating.LIKE
        return rest + known.copy(
            title = title, author = author, durationSec = duration, rating = rating.word, here = true,
            at = if (old != null && old.rating == rating.word) old.at else now,
            sent = sent || alreadyThere, queued = queued && !alreadyThere,
        )
    }

    /** Takes the like off [id]. Gives the list and what was there, for Undo. */
    fun unlike(items: List<LikedVideo>, id: String, now: Long): Pair<List<LikedVideo>, LikedVideo?> {
        val old = items.firstOrNull { it.id == id && it.liked } ?: return items to null
        return rate(items, old, Rating.NONE, now, sent = false, queued = old.sent || old.fromYouTube) to old
    }

    /**
     * Undo of [unlike]: [was] comes back at its old place in the list. Not when [id] was rated again since.
     * [sendNeeded] is false when YouTube never heard about the removal, so nothing has to go to YouTube again.
     */
    fun undo(items: List<LikedVideo>, was: LikedVideo): Pair<List<LikedVideo>, Boolean> {
        val now = items.firstOrNull { it.id == was.id }
        if (now != null && now.rating != Rating.NONE.word) return items to false
        val sendNeeded = now == null && (was.sent || was.fromYouTube)
        return (items.filter { it.id != was.id } + was.copy(sent = was.sent && !sendNeeded, queued = sendNeeded || was.queued)) to sendNeeded
    }

    /**
     * Joins the account's Liked list (newest first) with the phone's. A video liked on youtube.com shows here; one
     * YouTube already has is marked sent. A rating not yet sent is kept as it is, so a like taken back here is
     * never brought back. With [complete] (the whole list was read), a like that came from YouTube and is no longer
     * there was taken back on youtube.com, so it goes here too.
     */
    fun mergeRemote(items: List<LikedVideo>, remote: List<YouTubeAuth.Video>, complete: Boolean, now: Long): List<LikedVideo> {
        val byId = items.associateBy { it.id }.toMutableMap()
        val remoteIds = remote.map { it.id }.toSet()
        // Each new one goes just under the one above it in YouTube's order, so both lists keep their order.
        var above = now
        for (v in remote) {
            val mine = byId[v.id]
            if (mine == null) {
                above -= 1
                byId[v.id] = LikedVideo(v.id, v.title, v.author, v.durationSec, Rating.LIKE.word, above, sent = true, fromYouTube = true)
                continue
            }
            above = minOf(above, mine.at)
            byId[v.id] = when {
                !mine.sent && mine.rating != Rating.LIKE.word -> mine.copy(fromYouTube = true)
                else -> mine.copy(
                    title = mine.title.ifBlank { v.title }, author = mine.author.ifBlank { v.author },
                    durationSec = if (mine.durationSec > 0) mine.durationSec else v.durationSec,
                    rating = Rating.LIKE.word, sent = true, queued = false, fromYouTube = true,
                )
            }
        }
        if (complete) byId.values.toList().forEach { m ->
            if (m.id !in remoteIds && m.liked && m.sent && m.fromYouTube) byId.remove(m.id)
        }
        return byId.values.toList()
    }

    /** What YouTube said about one video: joins it in, as above, for that one video. */
    fun mergeStatus(items: List<LikedVideo>, base: LikedVideo, remote: Rating, now: Long): List<LikedVideo> {
        val mine = items.firstOrNull { it.id == base.id }
        // A rating waiting to be sent wins: YouTube will hear it soon.
        if (mine != null && !mine.sent) return items
        return when (remote) {
            Rating.LIKE -> if (mine?.liked == true) items.map { if (it.id == base.id) it.copy(sent = true, fromYouTube = true) else it }
                else items.filter { it.id != base.id } + (mine ?: base).copy(title = base.title.ifBlank { mine?.title.orEmpty() }, rating = Rating.LIKE.word, at = now, sent = true, queued = false, fromYouTube = true)
            Rating.DISLIKE -> items.filter { it.id != base.id } + (mine ?: base).copy(rating = Rating.DISLIKE.word, at = mine?.at ?: now, sent = true, queued = false, fromYouTube = true)
            Rating.NONE -> items.filter { it.id != base.id }
        }
    }

    /** Ratings to send by themselves. */
    fun queued(items: List<LikedVideo>): List<LikedVideo> = items.filter { !it.sent && it.queued }

    /** The queued ratings that may go to the account [key] now: made for it (or before accounts were told apart). */
    fun sendable(items: List<LikedVideo>, key: String): List<LikedVideo> =
        queued(items).filter { it.account.isBlank() || key.isBlank() || it.account == key }

    /** Marks [id]'s queued rating as made for account [key]. */
    fun stamp(items: List<LikedVideo>, id: String, key: String): List<LikedVideo> =
        items.map { if (it.id == id && it.queued && !it.sent) it.copy(account = key) else it }

    /**
     * YouTube refused the rating [rating] on [id]. When it is still what the row says, the row goes back to [was]
     * (what it was before the taps YouTube had not confirmed; null: no row), only that row. A row rated again since is
     * left: the newer rating goes next.
     */
    fun rollback(items: List<LikedVideo>, id: String, rating: Rating, was: LikedVideo?): List<LikedVideo> {
        val row = items.firstOrNull { it.id == id }
        if (row != null && row.rating != rating.word) return items
        val rest = items.filter { it.id != id }
        return if (was == null) rest else rest + was
    }

    /** Ratings made while signed out, waiting for the offer after sign-in. */
    fun waiting(items: List<LikedVideo>): List<LikedVideo> = items.filter { !it.sent && !it.queued && it.rating != Rating.NONE.word }

    /** Marks [id] as sent with [rating]. A sent removal leaves the list. */
    fun markSent(items: List<LikedVideo>, id: String, rating: Rating): List<LikedVideo> =
        if (rating == Rating.NONE) items.filter { !(it.id == id && it.rating == Rating.NONE.word) }
        else items.map { if (it.id == id && it.rating == rating.word) it.copy(sent = true, queued = false) else it }

    /** Another account signed in: what came from the old account's list goes, and what was sent for it waits for the offer. */
    fun forOtherAccount(items: List<LikedVideo>): List<LikedVideo> =
        items.filter { it.here && it.rating != Rating.NONE.word }
            .map { it.copy(sent = false, queued = false, fromYouTube = false, account = "") }

    /** How long to wait before sending again after [fails] failures in a row: 30 s, doubling, at most 30 min. */
    fun backoffMs(fails: Int): Long = (30_000L shl (fails - 1).coerceIn(0, 6)).coerceAtMost(30L * 60 * 1000)
}

/**
 * Likes and dislikes, like YouTube's own app: they go to the signed-in account, and every liked video is in the
 * Liked list (Home › More › Liked), newest first, joined with the account's own Liked list on YouTube.
 *
 * Every change shows at once. A tap only changes the row and queues it; one sender, one rating at a time, sends the
 * newest rating of each video, so Like then Unlike in quick taps always ends as the last tap says. If YouTube cannot
 * be reached it is kept and sent later by itself; if YouTube refuses it, that video goes back and [notices] says so.
 * Signed out, a like is kept here, and after the next sign-in the app offers once to send those to YouTube.
 */
class Likes(
    private val file: File,
    private val account: YouTubeAccount,
    private val scope: CoroutineScope,
) {
    /** A notice for the screen on top. [action] is a button on it, like "Sign in" or "Send". */
    class Notice(val said: String, val action: String? = null, val onAction: () -> Unit = {})

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val lock = Mutex()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<LikesFile> = _state.asStateFlow()

    /** Notices for whatever screen is on top. Several screens listen; [AccountNotices] takes each one once. */
    val notices = MutableSharedFlow<Notice>(extraBufferCapacity = 4)

    private val taken = Collections.newSetFromMap(WeakHashMap<Notice, Boolean>())

    /** True for the first screen that takes [n], so a notice shows once even with two screens on the way in and out. */
    fun take(n: Notice): Boolean = synchronized(taken) { taken.add(n) }

    /** True while the account's Liked list is being read. */
    val pulling = MutableStateFlow(false)

    /** The send run waiting (or running), and when it was due. */
    private var timer: Job? = null
    private var timerAt = Long.MAX_VALUE
    private var fails = 0
    private var toldSignedOut = false

    /** Per video, the row as YouTube last had it, before taps it has not confirmed (null: no row). For a refusal. */
    private val before = HashMap<String, LikedVideo?>()

    /** Videos whose removal waits for the Undo notice to go, with when it may go. */
    private val held = HashMap<String, Long>()

    /** The video being sent right now: a tap on it meanwhile must be sent after, never dropped. */
    @Volatile private var inFlight: String? = null

    /** True between a sign-in and knowing whose account it is: nothing is sent to an account not yet known. */
    @Volatile private var settling = false

    fun rating(id: String): Rating = LikedList.ratingOf(_state.value.items, id)

    fun liked(): List<LikedVideo> = LikedList.liked(_state.value.items)

    /** Likes kept here while signed out, that YouTube has not got. */
    fun waitingCount(): Int = LikedList.waiting(_state.value.items).size

    private fun load(): LikesFile = runCatching { json.decodeFromString(LikesFile.serializer(), file.readText()) }.getOrDefault(LikesFile())

    /** The newest list not yet written, or null. */
    private var pendingWrite: LikesFile? = null
    private val writeLock = Mutex()

    /** Shows [f] at once; the file is written off the main thread, the newest list only. */
    private fun save(f: LikesFile) {
        _state.value = f
        synchronized(this) { pendingWrite = f }
        scope.launch(Dispatchers.IO) {
            writeLock.withLock {
                val next = synchronized(this@Likes) { pendingWrite.also { pendingWrite = null } } ?: return@withLock
                // Written whole to a side file, then swapped in, so a crash mid-write never loses the list.
                runCatching {
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    tmp.writeText(json.encodeToString(LikesFile.serializer(), next))
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                }
            }
        }
    }

    private fun edit(block: (List<LikedVideo>) -> List<LikedVideo>) = synchronized(this) { save(_state.value.copy(items = block(_state.value.items))) }

    /** [items] with [id] counted as on YouTube while it is being sent, so a tap now queues a change instead of dropping it. */
    private fun withFlight(items: List<LikedVideo>, id: String): List<LikedVideo> =
        if (inFlight == id) items.map { if (it.id == id && !it.sent) it.copy(sent = true) else it } else items

    /** Remembers [id]'s row as it is now, before a tap YouTube has not confirmed (only the first since it last did). */
    private fun keepBefore(id: String) {
        if (!before.containsKey(id)) before[id] = _state.value.items.firstOrNull { it.id == id }?.takeIf { it.sent || it.fromYouTube }
    }

    /** Tap on Like: like it, or take the like back when it is liked already. */
    fun toggleLike(meta: VideoMeta) = rate(meta, if (rating(meta.id) == Rating.LIKE) Rating.NONE else Rating.LIKE)

    /** Tap on Dislike: dislike it, or take the dislike back. */
    fun toggleDislike(meta: VideoMeta) = rate(meta, if (rating(meta.id) == Rating.DISLIKE) Rating.NONE else Rating.DISLIKE)

    /** Sets the rating now, and queues it for YouTube when signed in. */
    fun rate(meta: VideoMeta, rating: Rating) {
        val base = LikedVideo(meta.id, meta.title, meta.uploader, meta.durationSec)
        val now = System.currentTimeMillis()
        if (!account.signedIn) {
            edit { LikedList.rate(it, base, rating, now, sent = false, queued = false) }
            when {
                // The session ended by itself: say so, with Sign in.
                account.needed() -> Unit
                rating == Rating.LIKE && !toldSignedOut -> {
                    toldSignedOut = true
                    notices.tryEmit(Notice("Saved to Liked. Sign in to send likes to YouTube.", YouTubeAccount.SIGN_IN) { account.openSignIn.value = true })
                }
                rating == Rating.LIKE -> notices.tryEmit(Notice("Saved to Liked"))
            }
            return
        }
        val key = account.accountKey
        synchronized(this) {
            keepBefore(meta.id)
            held.remove(meta.id)
            edit { LikedList.stamp(LikedList.rate(withFlight(it, meta.id), base, rating, now, sent = false, queued = true), meta.id, key) }
        }
        flushSoon(0)
    }

    /** Swipe or Unlike: takes the like off, with Undo through [undoUnlike]. Null when it was not liked. */
    fun unlike(id: String): LikedVideo? {
        var was: LikedVideo? = null
        val key = account.accountKey
        synchronized(this) {
            val had = before.containsKey(id)
            keepBefore(id)
            edit { items -> LikedList.unlike(withFlight(items, id), id, System.currentTimeMillis()).also { was = it.second }.first.let { LikedList.stamp(it, id, key) } }
            if (was == null && !had) before.remove(id)
        }
        val w = was ?: return null
        // Sent after the Undo notice is gone, so an Undo never has to like it on YouTube again.
        if (w.sent || w.fromYouTube) {
            synchronized(this) { held[id] = System.currentTimeMillis() + UNDO_WAIT_MS }
            flushSoon(UNDO_WAIT_MS)
        }
        return w
    }

    fun undoUnlike(was: LikedVideo) {
        var again = false
        val key = account.accountKey
        synchronized(this) {
            held.remove(was.id)
            edit { items -> LikedList.undo(items, was).also { again = it.second }.first.let { LikedList.stamp(it, was.id, key) } }
        }
        if (again) flushSoon(0)
    }

    /**
     * Sends what is queued, after [delayMs]. The sooner of two waits wins; a run already sending picks up new taps
     * by itself, and one that already looked is followed by another.
     */
    fun flushSoon(delayMs: Long = 0) {
        if (!account.signedIn) return
        val at = System.currentTimeMillis() + delayMs.coerceAtLeast(0)
        synchronized(this) {
            if (timer?.isActive == true && timerAt <= at) return
            timer?.cancel()
            timerAt = at
            val job = scope.launch(start = CoroutineStart.LAZY) {
                if (delayMs > 0) delay(delayMs)
                // From here a new tap starts its own run after this one (this one may already have looked).
                synchronized(this@Likes) { if (timer === coroutineContext.job) timerAt = Long.MAX_VALUE }
                lock.withLock { withContext(NonCancellable) { sendQueued() } }
            }
            timer = job
            job.start()
        }
    }

    /**
     * Sends the queued ratings, one at a time, the newest of each video (the list is read again before each one).
     * Network trouble or a busy YouTube: kept, and sent again later. The session ended: kept and sent after the next
     * sign-in. YouTube refused a tap: that video goes back as it was, with a notice; refused from before: kept here.
     */
    private suspend fun sendQueued() {
        var rounds = 0
        while (rounds++ < MAX_SENDS) {
            if (!account.signedIn || settling) return
            val now = System.currentTimeMillis()
            val key = account.accountKey
            val v = synchronized(this) { LikedList.sendable(_state.value.items, key).firstOrNull { (held[it.id] ?: 0L) <= now } } ?: break
            val r = Rating.of(v.rating)
            if (r == null) { edit { items -> items.map { if (it.id == v.id) it.copy(queued = false) else it } }; continue }
            inFlight = v.id
            try {
                account.post(r.path, YouTubeAuth.likeBody(v.id))
                synchronized(this) {
                    edit { LikedList.markSent(it, v.id, r) }
                    val row = _state.value.items.firstOrNull { it.id == v.id }
                    // What YouTube has now is what a refusal of the next tap goes back to.
                    if (row == null || row.sent) before.remove(v.id)
                    else before[v.id] = if (r == Rating.NONE) null else row.copy(rating = r.word, sent = true, queued = false)
                }
                fails = 0
            } catch (e: YouTubeAccount.Refused) {
                var said = false
                synchronized(this) {
                    if (before.containsKey(v.id)) {
                        val was = before.remove(v.id)
                        edit { LikedList.rollback(it, v.id, r, was) }
                        said = true
                    } else {
                        // A video taken down, say: YouTube will never take it. Kept here, not sent again.
                        edit { LikedList.markSent(it, v.id, r) }
                    }
                }
                if (said) notices.tryEmit(Notice(if (r == Rating.NONE) "YouTube did not take that back. Try again." else "YouTube did not take that. Try again."))
            } catch (e: YouTubeAccount.SignedOut) {
                // Stays queued: it goes once you sign in again. The account shows its own notice.
                return
            } catch (e: IOException) {
                fails++
                flushSoon(LikedList.backoffMs(fails))
                return
            } finally {
                inFlight = null
            }
        }
        // A removal held for its Undo notice goes once that is over.
        val now = System.currentTimeMillis()
        val next = synchronized(this) {
            held.entries.removeAll { it.value <= now }
            held.values.minOrNull()
        }
        if (next != null) flushSoon((next - now).coerceAtLeast(1))
    }

    /**
     * How the signed-in account rated [meta] on YouTube, from the watch page's like button: a video liked on
     * youtube.com shows as liked here. Quiet: nothing happens when it cannot be read.
     */
    suspend fun readStatus(meta: VideoMeta) {
        if (!account.signedIn) return
        val r = runCatching { YouTubeAuth.likeStatus(account.post("next", YouTubeAuth.nextBody(meta.id))) }.getOrNull() ?: return
        edit { LikedList.mergeStatus(it, LikedVideo(meta.id, meta.title, meta.uploader, meta.durationSec), r, System.currentTimeMillis()) }
    }

    /**
     * Reads the account's Liked list from YouTube and joins it in. [force] reads it even if it was read lately.
     * True when it was read.
     */
    suspend fun pull(force: Boolean = false): Boolean {
        if (!account.signedIn || pulling.value || settling) return false
        if (!force && System.currentTimeMillis() - _state.value.pulledAt < PULL_EVERY_MS) return false
        pulling.value = true
        try {
            val all = ArrayList<YouTubeAuth.Video>()
            var page = YouTubeAuth.likedPage(account.post("browse", YouTubeAuth.browseBody(YouTubeAuth.LIKED_BROWSE_ID)))
            all += page.videos
            var pages = 1
            while (page.next != null && pages < MAX_PAGES) {
                page = YouTubeAuth.likedPage(account.post("browse", YouTubeAuth.continuationBody(page.next!!)))
                if (page.videos.isEmpty()) break
                all += page.videos
                pages++
            }
            val complete = page.next == null
            val now = System.currentTimeMillis()
            synchronized(this) {
                val f = _state.value
                save(f.copy(items = LikedList.mergeRemote(f.items, all.distinctBy { it.id }, complete, now), pulledAt = now))
            }
            flushSoon(0)
            return true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return false
        } finally {
            pulling.value = false
        }
    }

    /**
     * After a sign-in: first learn whose account it is (a different one than before clears the old account's list),
     * then send what waits for it, offer the likes made while signed out, and read the Liked list.
     */
    fun afterSignIn() {
        settling = true
        scope.launch {
            try {
                val old = account.accountKey
                try { account.refreshWho() } catch (e: Exception) { if (e is CancellationException) throw e }
                val now = account.accountKey
                syncAccount(now, switched = old.isNotBlank() && now.isNotBlank() && old != now)
            } finally {
                settling = false
            }
            flushSoon(0)
            val n = waitingCount()
            if (n > 0) notices.tryEmit(
                Notice("Send ${if (n == 1) "1 like" else "$n likes"} saved here to YouTube?", "Send") { sendWaiting() },
            )
            pull(force = true)
        }
    }

    /** The offer said yes: everything kept here while signed out goes to YouTube, for the account signed in now. */
    fun sendWaiting() {
        val key = account.accountKey
        edit { items -> items.map { if (!it.sent && !it.queued && it.rating != Rating.NONE.word) it.copy(queued = true, account = key) else it } }
        flushSoon(0)
    }

    /** A different account ([key]) signed in: the old account's list goes, the rest waits for the offer. */
    fun onAccountSwitched(key: String = account.accountKey) {
        syncAccount(key, switched = true)
        flushSoon(0)
        scope.launch { pull(force = true) }
    }

    /**
     * Makes the list belong to account [key]. Another account than the list's ([switched], or a different key kept
     * in the file): the old account's list goes and what was sent for it waits for the offer. Safe to call twice.
     */
    private fun syncAccount(key: String, switched: Boolean) {
        if (key.isBlank()) return
        synchronized(this) {
            val f = _state.value
            if (f.accountKey == key) return
            val other = (switched || f.accountKey.isNotBlank())
            if (other) { before.clear(); held.clear() }
            save(if (other) LikesFile(items = LikedList.forOtherAccount(f.items), accountKey = key) else f.copy(accountKey = key))
        }
    }

    companion object {
        private const val PULL_EVERY_MS = 10L * 60 * 1000
        /** A little longer than the Undo notice stays. */
        private const val UNDO_WAIT_MS = 3_500L
        /** At most this many pages of 100 are read: 5,000 likes. */
        private const val MAX_PAGES = 50
        /** At most this many sends in one run, so a list that keeps changing can never keep it going for ever. */
        private const val MAX_SENDS = 500
    }
}
