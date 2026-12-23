package app.marginalia.data

import android.content.Context
import android.os.SystemClock
import app.marginalia.MarginaliaApp
import app.obsi.core.player.IntroBook
import app.obsi.core.player.IntroLearn
import app.obsi.core.player.IntroRule
import app.obsi.core.player.IntroSeen
import app.obsi.core.player.SkipPart
import app.obsi.core.player.SponsorSkip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The player's quiet extras, kept on this phone only (never in the vault):
 * - skip intros, learned per channel (see [IntroLearn]);
 * - pick up at the start of the sentence you were in (see [app.obsi.core.player.ReadPlace]);
 * - volume keys that step between highlights in the reader, when you turn it on.
 */
object PlayerTricks {
    private const val PREFS = "obsitube-tricks"
    private const val KEY_VOLUME = "volumeKeysStep"
    private const val KEY_SENTENCE = "resumeAtSentence"
    private const val FILE = "intro-skips.json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private var file: File? = null
    private var prefs: android.content.SharedPreferences? = null
    /** The app's own scope: a write must not stop when the screen that asked for it goes. */
    private var saveScope: CoroutineScope? = null

    private val _book = MutableStateFlow(IntroBook())
    val book: StateFlow<IntroBook> = _book.asStateFlow()

    /** Volume keys go to the previous and next highlight while the reader is open. Off at first. */
    val volumeKeys = MutableStateFlow(false)

    /** Back after a while, a video starts at the beginning of the sentence you were in. On at first. */
    val sentenceResume = MutableStateFlow(true)

    /** An offer to skip a channel's intro, waiting for a reader to show it. */
    data class Offer(val channel: String, val sec: Double, val videoId: String)
    val offer = MutableStateFlow<Offer?>(null)

    fun setVolumeKeys(on: Boolean) { volumeKeys.value = on; prefs?.edit()?.putBoolean(KEY_VOLUME, on)?.apply() }
    fun setSentenceResume(on: Boolean) { sentenceResume.value = on; prefs?.edit()?.putBoolean(KEY_SENTENCE, on)?.apply() }

    private fun change(scope: CoroutineScope, block: (IntroBook) -> IntroBook) {
        val next = block(_book.value)
        _book.value = next
        val f = file ?: return
        (saveScope ?: scope).launch(Dispatchers.IO) {
            runCatching {
                synchronized(this@PlayerTricks) {
                    val tmp = File(f.parentFile, f.name + ".tmp")
                    tmp.writeText(json.encodeToString(IntroBook.serializer(), _book.value))
                    if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
                }
            }
        }
    }

    /** Reads what was kept and starts watching for jumps past the start of a video. Call once, from the app. */
    fun start(app: MarginaliaApp) {
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also {
            volumeKeys.value = it.getBoolean(KEY_VOLUME, false)
            sentenceResume.value = it.getBoolean(KEY_SENTENCE, true)
        }
        saveScope = app.appScope
        val f = File(app.filesDir, FILE).also { file = it }
        // Read here, before anything can change it: a read that landed after a change would throw that change away
        // (and the next write would keep the old book). The file is a few hundred bytes.
        runCatching { if (f.exists()) _book.value = json.decodeFromString(IntroBook.serializer(), f.readText()) }
        watch(app)
    }

    private fun channelOf(app: MarginaliaApp, id: String): String =
        runCatching { app.library.get(id)?.meta?.uploader }.getOrNull().orEmpty()

    /** Base skip parts of [id] with the channel's learned intro added. Called off the main thread. */
    fun withIntro(app: MarginaliaApp, id: String, base: List<SkipPart>): List<SkipPart> {
        val v = runCatching { app.library.get(id) }.getOrNull() ?: return base
        val rule = IntroLearn.ruleFor(_book.value, v.meta.uploader) ?: return base
        val intro = IntroLearn.part(rule, v.meta.durationSec.toDouble()) ?: return base
        // A sponsor part that starts the video wins the merge, but the intro still stretches it.
        return SponsorSkip.clean(listOf(intro) + base)
    }

    /**
     * Watches the place of what plays. A jump from the first few seconds to somewhere up to three minutes in,
     * soon after it started, made by you (not by Skip sponsors), is remembered for its channel.
     */
    private fun watch(app: MarginaliaApp) {
        app.appScope.launch {
            var id: String? = null
            var last = 0.0
            var startedAt = 0L
            var lastAt = 0L
            app.player.state.collect { s ->
                val vid = s.videoId
                val now = SystemClock.elapsedRealtime()
                if (vid != id) { id = vid; last = s.positionSec; lastAt = now; startedAt = 0L; return@collect }
                if (vid == null) return@collect
                if (s.playing && startedAt == 0L) startedAt = now
                val pos = s.positionSec
                val from = last
                // Playing on its own moves this far; a slow clock in the background must not look like a jump.
                val played = if (s.playing) (now - lastAt) / 1000.0 * s.speed else 0.0
                last = pos
                lastAt = now
                if (startedAt == 0L || pos - from - played < 6.0) return@collect
                val since = SystemClock.elapsedRealtime() - startedAt
                if (!IntroLearn.looksLikeIntroSkip(from, pos, since)) return@collect
                // Skip sponsors (or a learned intro) made this jump, not you.
                val sk = app.player.skipped.value
                if (sk != null && sk.id == vid && System.currentTimeMillis() - sk.at < 2_500) return@collect
                if (!app.settings.value.skipSponsors) return@collect
                val channel = channelOf(app, vid)
                if (channel.isBlank()) return@collect
                change(app.appScope) { IntroLearn.record(it, IntroSeen(channel, vid, pos, System.currentTimeMillis())) }
                IntroLearn.suggestion(_book.value, channel)?.let { sec -> offer.value = Offer(channel, sec, vid) }
            }
        }
    }

    fun accept(scope: CoroutineScope, o: Offer) { offer.value = null; change(scope) { IntroLearn.accept(it, o.channel, o.sec, System.currentTimeMillis()) } }
    fun decline(scope: CoroutineScope, o: Offer) { offer.value = null; change(scope) { IntroLearn.decline(it, o.channel) } }
    private val dismissedOnce = HashSet<String>()

    /** The offer went by without a tap. It may come once more on the next jump; after that it never asks again. */
    fun dismiss(scope: CoroutineScope, o: Offer) {
        offer.value = null
        if (!dismissedOnce.add(o.channel.lowercase())) decline(scope, o)
    }

    fun remove(scope: CoroutineScope, channel: String) = change(scope) { IntroLearn.remove(it, channel) }
    fun restore(scope: CoroutineScope, rule: IntroRule) = change(scope) { IntroLearn.restore(it, rule) }

    /** You played a learned intro with Undo. Gives the rule when that dropped it, so a notice can offer it back. */
    fun introUndone(scope: CoroutineScope, channel: String): IntroRule? {
        val had = IntroLearn.ruleFor(_book.value, channel) ?: return null
        val (next, dropped) = IntroLearn.undone(_book.value, channel)
        change(scope) { next }
        return if (dropped) had else null
    }
}
