package app.marginalia.data

import app.marginalia.MarginaliaApp
import app.obsi.core.ai.Ai
import app.obsi.core.data.TranscriptData
import app.obsi.core.speech.Cloud
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * The last way to get a video's words: listen to it. Used for a song with no captions and no lyrics
 * anywhere. The sound goes to the transcript service you set up in AI (OpenRouter, Groq or OpenAI,
 * with your key). With no such service, nothing happens. Each video is tried once.
 */
object SongWords {
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    /** Videos being listened to now, so the reader can say so and load the words when they come. */
    val busy: StateFlow<Set<String>> = _busy

    private fun prefs(app: MarginaliaApp) = app.getSharedPreferences("obsi_song_words", android.content.Context.MODE_PRIVATE)

    /** True when the transcript service is set up, so listening can work. */
    fun ready(app: MarginaliaApp): Boolean = Ai.store(app).value.speech != null

    fun tried(app: MarginaliaApp, id: String): Boolean = prefs(app).getBoolean(id, false)

    /**
     * Listens to the video and gives its words. [force] tries again a video that failed before.
     * Null when there is no service, or nothing was heard.
     */
    suspend fun listen(app: MarginaliaApp, id: String, force: Boolean = false): TranscriptData? {
        if (!ready(app)) return null
        if (!force && tried(app, id)) return null
        if (id in _busy.value) return null
        _busy.update { it + id }
        try {
            prefs(app).edit().putBoolean(id, true).apply()
            // The sound comes from the copy on the phone: saved once, it plays offline too.
            if (!app.audio.save(id)) return null
            val uri = app.audio.localStreams(id)?.audioUrl?.let(android.net.Uri::parse) ?: return null
            val ai = Ai.store(app).value
            val p = ai.speech ?: return null
            val v = app.library.get(id)
            val hint = listOfNotNull(v?.meta?.title, v?.meta?.author).joinToString(" · ")
            val t = Cloud(app.youtube.http, ai.url(p), ai.key(p), p.speechModel, "", hint)
                .transcribe(app, uri, emptyMap()) {}
            return t.takeIf { it.cues.isNotEmpty() }?.copy(auto = true)
        } catch (e: Exception) {
            return null
        } finally {
            _busy.update { it - id }
        }
    }
}
