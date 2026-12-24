package app.marginalia.data

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

class Library(private val context: Context) :
    JsonFileStore<List<SavedVideo>>(File(context.filesDir, "library.json")) {
    /**
     * The file is read off the main thread, so a big library does not hold up the app's start. [videos]
     * is empty until then and [loaded] turns true. Reading the list by code waits for the read first; a
     * change waits in [early] and is put in after it, so nothing is ever saved over the file before it has been read.
     */
    private val ready = java.util.concurrent.CountDownLatch(1)
    private val _state = MutableStateFlow<List<SavedVideo>>(emptyList())
    val videos: StateFlow<List<SavedVideo>> = _state.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    /** [videos], but only once the file has been read: never the empty list from before. */
    val whenRead: kotlinx.coroutines.flow.Flow<List<SavedVideo>> =
        kotlinx.coroutines.flow.combine(_state, _loaded) { v, ok -> if (ok) v else null }.filterNotNull()

    /**
     * The playing place of each video, in its own small file (see PlaceStore). The player saves the place
     * every 45 seconds; that used to rewrite the whole library and its backup copy each time.
     */
    private val places = PlaceStore(File(context.filesDir, "positions.json"))

    /** Changes made before the file was read. They are put in, in order, once it has been. */
    private val early = ArrayList<(List<SavedVideo>) -> List<SavedVideo>>()

    override val soonMillis: Long = 2_000L

    init {
        Thread({
            try {
                val read = runCatching { readOrNull() }.getOrNull()
                val saved = runCatching { places.all() }.getOrDefault(emptyMap())
                var list = PlaceStore.mergeInto(read.orEmpty(), saved, { it.meta.id }, { it.playedAt }) { v, p -> v.copy(positionSec = p.sec, playedAt = p.at) }
                val changed = synchronized(early) {
                    early.forEach { change -> list = change(list) }
                    _state.value = list
                    _loaded.value = true
                    early.isNotEmpty().also { early.clear() }
                }
                if (changed) persist(_state.value)
                // Places the library file already has, or of videos no longer in it, are not needed twice.
                val inFile = read.orEmpty().associateBy { it.meta.id }
                val have = _state.value.mapTo(HashSet()) { it.meta.id }
                places.prune { id, p -> inFile[id]?.let { p.at > it.playedAt } ?: (id in have) }
            } finally {
                ready.countDown()
                synchronized(early) { _loaded.value = true }
            }
        }, "library-read").start()
        // The last place and the last few edits reach the file when the app leaves the screen.
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onStop(owner: androidx.lifecycle.LifecycleOwner) { flushNow(); places.flushNow() }
            })
        }
    }

    private fun waitRead() = ready.await()

    /**
     * Changes the list. Before the file has been read the change waits and is put in after, so a tap on
     * the main thread never waits for a big library to load, and nothing is saved over the unread file.
     * [soon] writes a moment later, for edits that come often (a note being typed).
     */
    private fun change(soon: Boolean = false, block: (List<SavedVideo>) -> List<SavedVideo>) {
        synchronized(early) { if (!_loaded.value) { early += block; return } }
        _state.update(block)
        if (soon) persistSoon(_state.value) else persist(_state.value)
    }

    /**
     * The video's playing place. Kept in memory and in the small place file; the library file takes it with
     * its next real change. Nothing that watches highlights is woken by this.
     */
    fun setPlace(id: String, sec: Double, at: Long = System.currentTimeMillis()) {
        places.put(id, sec, at)
        synchronized(early) {
            if (!_loaded.value) return // The place file is merged in when the library is read.
        }
        _state.update { list -> list.map { if (it.meta.id == id) it.copy(positionSec = sec, playedAt = at) else it } }
    }

    /** The whole list, once the file has been read. Use this, not videos.value, outside the screens. */
    fun list(): List<SavedVideo> { waitRead(); return _state.value }

    override fun encode(value: List<SavedVideo>) = storeJson.encodeToString(ListSerializer(SavedVideo.serializer()), value)
    override fun decode(text: String) = storeJson.decodeFromString(ListSerializer(SavedVideo.serializer()), text)

    /** The list as it was last looked up by id, and that lookup. Built again only when the list changes. */
    @Volatile private var indexed: Pair<List<SavedVideo>, Map<String, SavedVideo>> = emptyList<SavedVideo>() to emptyMap()

    private fun index(): Map<String, SavedVideo> {
        val list = _state.value
        val known = indexed
        if (known.first === list) return known.second
        val map = HashMap<String, SavedVideo>(list.size * 2)
        // The first wins, like a scan from the top would.
        for (v in list) map.putIfAbsent(v.meta.id, v)
        indexed = list to map
        return map
    }

    fun get(id: String): SavedVideo? { waitRead(); return index()[id] }

    /** Puts in the whole list at once (another device's changes). */
    fun replaceAll(list: List<SavedVideo>) = change { list }

    fun upsert(video: SavedVideo) = change { list ->
        val now = System.currentTimeMillis()
        val old = list.firstOrNull { it.meta.id == video.meta.id }
        val without = list.filterNot { it.meta.id == video.meta.id }
        listOf(withGoneMarks(old, video, now).keptIfUsed().copy(updatedAt = now)) + without
    }

    /**
     * Puts in many at once: one change and one save, not one per video. Each goes to the top,
     * like [upsert], in the order given.
     */
    fun upsertAll(videos: List<SavedVideo>) {
        if (videos.isEmpty()) return
        val now = System.currentTimeMillis()
        change { list -> upsertedAll(list, videos, now) }
    }

    /** Change one video in place without moving it to the top. */
    fun edit(id: String, block: (SavedVideo) -> SavedVideo) = edited(id, false, block)

    /**
     * Like [edit], written a moment later: many edits in a row (a note being typed) make one write.
     * What waits is written when the app leaves the screen.
     */
    fun editSoon(id: String, block: (SavedVideo) -> SavedVideo) = edited(id, true, block)

    private fun edited(id: String, soon: Boolean, block: (SavedVideo) -> SavedVideo) {
        val now = System.currentTimeMillis()
        change(soon) { list -> list.map { v ->
            if (v.meta.id != id) return@map v
            val new = withGoneMarks(v, block(v), now).keptIfUsed()
            // The place was set by an edit: an older one in the place file must not come back.
            if (new.positionSec != v.positionSec) places.drop(id)
            new
        } }
    }

    fun remove(id: String) {
        change { list -> list.filterNot { it.meta.id == id } }
        File(transcriptDir(), "$id.json").delete()
    }

    private fun transcriptDir() = File(context.filesDir, "transcripts").also { it.mkdirs() }

    /** When a transcript was last written, so search reads a new one again. */
    fun transcriptStamp(id: String): Long = File(transcriptDir(), "$id.json").lastModified()

    fun hasTranscript(id: String): Boolean = File(transcriptDir(), "$id.json").length() > 0

    /** Refuses words fetched for another video: they never go in under this one. */
    fun saveTranscript(id: String, data: TranscriptData) {
        if (!data.isFor(id)) return
        runCatching {
            // Written whole or not at all: a phone that dies mid-write never leaves half a transcript.
            StoreFiles.writeAtomic(File(transcriptDir(), "$id.json"), storeJson.encodeToString(TranscriptData.serializer(), data))
        }
    }

    /** The words kept for [id]. A file that says it holds another video's words is dropped, so they are fetched again. */
    fun loadTranscript(id: String): TranscriptData? {
        val t = runCatching {
            storeJson.decodeFromString(TranscriptData.serializer(), File(transcriptDir(), "$id.json").readText())
        }.getOrNull() ?: return null
        if (t.isFor(id)) return t
        dropTranscript(id)
        return null
    }

    /** Forgets the words kept for [id]; the next open fetches them again. */
    fun dropTranscript(id: String) {
        File(transcriptDir(), "$id.json").delete()
    }
}

/** [list] with [videos] put in at the top, in their order, replacing any with the same id. */
internal fun upsertedAll(list: List<SavedVideo>, videos: List<SavedVideo>, now: Long): List<SavedVideo> {
    val fresh = videos.distinctBy { it.meta.id }.map { it.keptIfUsed().copy(updatedAt = now) }
    val ids = fresh.mapTo(HashSet()) { it.meta.id }
    return fresh + list.filterNot { it.meta.id in ids }
}
