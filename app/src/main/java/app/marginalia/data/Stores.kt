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
     * is empty until then and [loaded] turns true. Everything that reads or changes the list by code
     * waits for the read first, so nothing is ever saved over the file before it has been read.
     */
    private val ready = java.util.concurrent.CountDownLatch(1)
    private val _state = MutableStateFlow<List<SavedVideo>>(emptyList())
    val videos: StateFlow<List<SavedVideo>> = _state.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    /** [videos], but only once the file has been read: never the empty list from before. */
    val whenRead: kotlinx.coroutines.flow.Flow<List<SavedVideo>> =
        kotlinx.coroutines.flow.combine(_state, _loaded) { v, ok -> if (ok) v else null }.filterNotNull()

    init {
        Thread({
            try { runCatching { readOrNull() }.getOrNull()?.let { _state.value = it } }
            finally { ready.countDown(); _loaded.value = true }
        }, "library-read").start()
    }

    private fun waitRead() = ready.await()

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
    fun replaceAll(list: List<SavedVideo>) {
        waitRead()
        _state.value = list
        persist(list)
    }

    fun upsert(video: SavedVideo) {
        waitRead()
        _state.update { list ->
            val now = System.currentTimeMillis()
            val old = list.firstOrNull { it.meta.id == video.meta.id }
            val without = list.filterNot { it.meta.id == video.meta.id }
            listOf(withGoneMarks(old, video, now).keptIfUsed().copy(updatedAt = now)) + without
        }
        persist(_state.value)
    }

    /**
     * Puts in many at once: one change and one save, not one per video. Each goes to the top,
     * like [upsert], in the order given.
     */
    fun upsertAll(videos: List<SavedVideo>) {
        if (videos.isEmpty()) return
        waitRead()
        val now = System.currentTimeMillis()
        _state.update { list -> upsertedAll(list, videos, now) }
        persist(_state.value)
    }

    /** Change one video in place without moving it to the top. */
    fun edit(id: String, block: (SavedVideo) -> SavedVideo) {
        waitRead()
        val now = System.currentTimeMillis()
        _state.update { list -> list.map { if (it.meta.id == id) withGoneMarks(it, block(it), now).keptIfUsed() else it } }
        persist(_state.value)
    }

    fun remove(id: String) {
        waitRead()
        _state.update { list -> list.filterNot { it.meta.id == id } }
        persist(_state.value)
        File(transcriptDir(), "$id.json").delete()
    }

    private fun transcriptDir() = File(context.filesDir, "transcripts").also { it.mkdirs() }

    /** When a transcript was last written, so search reads a new one again. */
    fun transcriptStamp(id: String): Long = File(transcriptDir(), "$id.json").lastModified()

    fun hasTranscript(id: String): Boolean = File(transcriptDir(), "$id.json").length() > 0

    fun saveTranscript(id: String, data: TranscriptData) {
        runCatching {
            File(transcriptDir(), "$id.json").writeText(storeJson.encodeToString(TranscriptData.serializer(), data))
        }
    }

    fun loadTranscript(id: String): TranscriptData? = runCatching {
        storeJson.decodeFromString(TranscriptData.serializer(), File(transcriptDir(), "$id.json").readText())
    }.getOrNull()
}

/** [list] with [videos] put in at the top, in their order, replacing any with the same id. */
internal fun upsertedAll(list: List<SavedVideo>, videos: List<SavedVideo>, now: Long): List<SavedVideo> {
    val fresh = videos.distinctBy { it.meta.id }.map { it.keptIfUsed().copy(updatedAt = now) }
    val ids = fresh.mapTo(HashSet()) { it.meta.id }
    return fresh + list.filterNot { it.meta.id in ids }
}
