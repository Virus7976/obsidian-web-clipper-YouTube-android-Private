package app.marginalia.player

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.obsi.core.data.AppSettings
import app.marginalia.data.AudioCache
import app.marginalia.data.StreamFinder
import app.marginalia.data.Streams
import app.marginalia.data.userAgentFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerState(
    val videoId: String? = null,
    val title: String = "",
    val author: String = "",
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val loading: Boolean = false,
    val ended: Boolean = false,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val speed: Float = 1f,
    val error: String? = null,
    val videoOn: Boolean = false,
    val canWatch: Boolean = false,
    /** Every source was asked for a picture and none had one. Only the sound can play. */
    val noPicture: Boolean = false,
    /** Which fallback tier is playing right now. */
    val via: String = "",
)

/**
 * The one player for the whole app. It lives here, not in a screen, so audio keeps going when
 * the screen goes away. Sources come from [StreamFinder]; if one dies, the next one takes over
 * at the same spot.
 */
class PlayerHost(
    private val app: Application,
    private val finder: StreamFinder,
    private val settings: () -> AppSettings,
) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _locked = MutableStateFlow(false)

    /**
     * Touch lock, for a phone in a pocket. While it is on, the notification, the lock screen card and
     * the headset buttons cannot pause, skip or seek. The screens in the app still work.
     */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    fun setLocked(on: Boolean) { _locked.value = on }

    private val keyguard = app.getSystemService(android.app.KeyguardManager::class.java)
    private val power = app.getSystemService(android.os.PowerManager::class.java)

    /** True while the phone is locked. The lock button on the media card exists only then. */
    val phoneLocked = MutableStateFlow(false)

    /** The phone is open in your hand, so no touch protection is needed. */
    fun phoneUnlocked() {
        phoneLocked.value = false
        _locked.value = false
    }

    private val http = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)

    /** A link YouTube refused stays refused. Asking again only adds seconds before the next source. */
    private val noRetryOnRefusal = object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val e = info.exception
            if (e is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException && e.responseCode in 400..499) return C.TIME_UNSET
            return super.getRetryDelayMsFor(info)
        }
    }

    val exo: ExoPlayer by lazy {
        ExoPlayer.Builder(app)
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(app, PieceDataSource.Factory(http))).setLoadErrorHandlingPolicy(noRetryOnRefusal))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Without this the player never hears about volume changes, so Pause on mute cannot work.
            .setDeviceVolumeControlEnabled(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { it.addListener(listener) }
    }

    /** Audio saved on the phone. Played first when it exists. */
    var cache: AudioCache? = null

    /** Called when a video plays to its end and nothing was waiting after it. The queue hooks in here. */
    var onEnded: (() -> Unit)? = null

    /** Asked for the video to play after [current]: its id, title and channel. Null when the queue is empty. */
    var upNext: ((current: String) -> Triple<String, String, String>?)? = null

    /** Called when the player went on to the queued video by itself: the one that ended, the one that started. */
    var onAdvanced: ((ended: String, started: String) -> Unit)? = null

    /**
     * The next queued video, already in the player's own list behind this one. Like a music player, it is found
     * before this video ends, so the player goes on by itself, with no gap, even when the app is closed.
     */
    private class Ahead(val id: String, val title: String, val author: String, val streams: Streams, val useVideo: Boolean)
    private var ahead: Ahead? = null
    private var aheadJob: Job? = null
    /** "this video > next video", once tried. A lookup that failed is not tried again every second. */
    private var aheadKey: String? = null

    /** Called with the video id and second to keep, while playing and whenever playback stops or moves on. */
    var onPosition: ((String, Double) -> Unit)? = null

    /** Called each time a video plays to its end after being before 90%: the watch count goes up. */
    var onReadThrough: ((String) -> Unit)? = null
    private var readCounter = ReadCounter()
    private var readId: String? = null

    /** Tells the counter how far into [id] playback is. A new video starts a new count. */
    private fun readAt(id: String, frac: Double) {
        if (readId != id) { readId = id; readCounter = ReadCounter() }
        if (readCounter.at(frac)) onReadThrough?.invoke(id)
    }

    /** Called once when a video gets within the last 5 percent, so a playlist can drop it. */
    var onWatched: ((String) -> Unit)? = null
    private var watchedId: String? = null

    private var controllerFuture: Any? = null
    private var queue: ReceiveChannel<Streams>? = null
    private var current: Streams? = null
    private var job: Job? = null
    private var pausedByMute = false
    private var lastSave = 0L

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                _state.value.videoId?.let { readAt(it, 1.0) }
                main.post { onEnded?.invoke() }
            }
            if (playbackState == Player.STATE_READY) {
                val id = _state.value.videoId
                val s = current
                if (id != null && s != null) finder.remember(id, s)
            }
            _state.update {
                it.copy(
                    buffering = playbackState == Player.STATE_BUFFERING,
                    ended = playbackState == Player.STATE_ENDED,
                    durationSec = exo.duration.takeIf { d -> d != C.TIME_UNSET }?.div(1000.0) ?: it.durationSec,
                )
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(playing = isPlaying) }
            if (isPlaying) kickPoll()
            if (!isPlaying) savePosition()
        }

        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
            val silent = volume <= 0 || muted
            if (silent && exo.playWhenReady && settings().pauseOnMute) {
                pausedByMute = true
                exo.pause()
            } else if (!silent && pausedByMute) {
                pausedByMute = false
                if (settings().pauseOnMute && !exo.playWhenReady) exo.play()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // You pressed play yourself, so the volume no longer decides.
            if (playWhenReady) { pausedByMute = false; kickPoll() }
        }

        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
            _state.update { it.copy(speed = playbackParameters.speed) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
            val a = ahead ?: return
            if (mediaItem?.mediaId != a.id) return
            val ended = _state.value.videoId ?: return
            readAt(ended, 1.0)
            ahead = null
            aheadKey = null
            // Only the playing video stays in the list. The next one is added near its end.
            if (exo.currentMediaItemIndex > 0) exo.removeMediaItems(0, exo.currentMediaItemIndex)
            job?.cancel()
            queue?.cancel()
            queue = null
            current = a.streams
            watchedId = null
            _state.value = PlayerState(
                videoId = a.id, title = a.title, author = a.author, playing = exo.isPlaying, speed = _state.value.speed,
                videoOn = a.useVideo, canWatch = a.streams.hasPicture || a.streams.via == "saved", via = a.streams.via,
            )
            main.post { onAdvanced?.invoke(ended, a.id) }
        }

        override fun onPlayerError(error: PlaybackException) {
            // This source died. Move to the next one and carry on from the same second.
            next(exo.currentPosition / 1000.0, error.errorCodeName)
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            // The unlock broadcast did not always arrive on the test phone, so ask directly.
            if (phoneLocked.value && power?.isInteractive == true && keyguard?.isKeyguardLocked == false) phoneUnlocked()
            val st = _state.value
            // While a source loads, or after every source failed, the player has no position. The last good one stays.
            if (st.videoId != null && !st.loading && st.error == null && exo.mediaItemCount > 0) {
                val pos = exo.currentPosition / 1000.0
                val dur = exo.duration.takeIf { it != C.TIME_UNSET }?.div(1000.0)
                val vid = _state.value.videoId
                if (dur != null && dur > 0 && vid != null) readAt(vid, pos / dur)
                if (dur != null && dur > 60 && vid != null) {
                    if (pos >= dur * 0.95 && watchedId != vid) { watchedId = vid; onWatched?.invoke(vid) }
                    else if (pos < dur * 0.5 && watchedId == vid) watchedId = null
                }
                _state.update { s ->
                    if (kotlin.math.abs(s.positionSec - pos) < 0.04 && (dur == null || dur == s.durationSec)) s
                    else s.copy(positionSec = pos, durationSec = dur ?: s.durationSec)
                }
                val now = android.os.SystemClock.uptimeMillis()
                if (exo.isPlaying && now - lastSave >= SAVE_EVERY_MS) { lastSave = now; savePosition() }
                if (exo.isPlaying && dur != null && dur - pos <= AHEAD_SEC) loadAhead()
            }
            // Paused, nothing moves: the check stops until play is pressed, so a paused phone can sleep.
            if (exo.isPlaying) main.postDelayed(this, 200)
            else if (exo.playWhenReady || st.loading) main.postDelayed(this, 1000)
        }
    }

    private fun kickPoll() {
        main.removeCallbacks(poll)
        main.post(poll)
    }

    /**
     * False while no screen of the app is on show. Then the picture is not fetched or drawn, only the sound,
     * like a music app. It saves a lot of battery and data. The picture comes back when you open the app.
     */
    fun setSeen(seen: Boolean) {
        val p = exo.trackSelectionParameters
        if (p.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) == !seen) return
        exo.trackSelectionParameters = p.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !seen).build()
    }

    /** Keeps the current second, wherever the app is: reader open, reader closed, or the queue moving on. */
    fun savePosition() {
        val s = _state.value
        val id = s.videoId ?: return
        if (s.positionSec > 1) onPosition?.invoke(id, s.positionSec)
    }

    // ---------- loading ----------

    fun load(id: String, title: String, author: String, startSec: Double, force: Boolean = false) {
        val cur = _state.value
        if (!force && cur.videoId == id && cur.error == null && (cur.loading || exo.mediaItemCount > 0)) {
            _state.update { it.copy(title = title, author = author) }
            return
        }
        begin(id, title, author, startSec, force || settings().autoPlay)
    }

    fun retry() {
        val s = _state.value
        val id = s.videoId ?: return
        begin(id, s.title, s.author, s.positionSec, true)
    }

    private fun begin(id: String, title: String, author: String, startSec: Double, autoplay: Boolean) {
        val sameVideo = _state.value.videoId == id
        savePosition()
        job?.cancel()
        queue?.cancel()
        exo.stop()
        exo.clearMediaItems()
        current = null
        // "Show the video" on: the first source plays with its picture, not sound first and the picture after.
        _state.value = PlayerState(videoId = id, title = title, author = author, positionSec = startSec, loading = true, speed = _state.value.speed, videoOn = settings().pinPlayer)
        main.removeCallbacks(poll)
        main.post(poll)
        if (loop.value && !sameVideo) setLoop(false)

        // The flow is lazy. The next source is only looked up if the current one fails.
        val local = cache?.localStreams(id)
        if (local != null) {
            // Saved audio needs no lookup. The online sources are only asked if the file fails.
            queue = null
            job = scope.launch { start(local, startSec, autoplay) }
            return
        }
        val q = finder.candidates(id).produceIn(scope)
        queue = q
        job = scope.launch {
            val first = q.receiveCatching().getOrNull()
            if (first == null) fail("No source would play this video. Check your connection, then try again.")
            else start(first, startSec, autoplay)
        }
    }

    private fun next(resumeSec: Double, why: String) {
        val id = _state.value.videoId ?: return
        val q = queue ?: finder.candidates(id).produceIn(scope).also { queue = it }
        // A paused video stays paused when its source changes.
        val play = exo.playWhenReady
        _state.update { it.copy(loading = true, buffering = false) }
        job?.cancel()
        job = scope.launch {
            val n = q.receiveCatching().getOrNull()
            if (n == null) fail("Every source failed ($why). Try again in a minute.")
            else start(n, resumeSec, play)
        }
    }

    private fun start(s: Streams, startSec: Double, autoplay: Boolean) {
        dropAhead()
        current = s
        val st = _state.value
        val useVideo = st.videoOn && s.hasPicture
        exo.setMediaSource(sourceFor(s, st.videoId.orEmpty(), st.title, st.author, useVideo), (startSec * 1000).toLong())
        exo.prepare()
        exo.playWhenReady = autoplay
        _state.update { it.copy(loading = false, error = null, canWatch = s.hasPicture || s.via == "saved", via = s.via, videoOn = useVideo) }
    }

    /** One video for the player's list. Each has its own connection settings, so two can sit in the list at once. */
    private fun sourceFor(s: Streams, id: String, title: String, author: String, useVideo: Boolean): androidx.media3.exoplayer.source.MediaSource {
        // No file with both: the picture-only file and the sound file play together.
        val merged = useVideo && s.videoUrl == null
        val url = if (useVideo && !merged) s.videoUrl!! else s.audioUrl
        val net = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setUserAgent(userAgentFor(url, settings()))
        val data = androidx.media3.datasource.DefaultDataSource.Factory(app, PieceDataSource.Factory(net))
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(author)
                    .setArtworkUri(Uri.parse("https://i.ytimg.com/vi/$id/hqdefault.jpg"))
                    .build(),
            )
            .build()
        if (!merged) return DefaultMediaSourceFactory(data).setLoadErrorHandlingPolicy(noRetryOnRefusal).createMediaSource(item)
        val f = ProgressiveMediaSource.Factory(data).setLoadErrorHandlingPolicy(noRetryOnRefusal)
        // The sound comes first, so the notification shows its title and picture.
        return MergingMediaSource(f.createMediaSource(item), f.createMediaSource(MediaItem.fromUri(s.pictureUrl!!)))
    }

    /** Finds the next queued video and puts it in the player's list behind this one. */
    private fun loadAhead() {
        if (ahead != null || aheadJob?.isActive == true) return
        if (loop.value || sleepAt.value == SLEEP_AT_END.toLong() || exo.mediaItemCount != 1) return
        val cur = _state.value.videoId ?: return
        val n = upNext?.invoke(cur) ?: return
        val key = "$cur>${n.first}"
        if (aheadKey == key) return
        aheadKey = key
        aheadJob = scope.launch {
            val s = cache?.localStreams(n.first)
                ?: runCatching { finder.candidates(n.first).firstOrNull() }.getOrNull()
                ?: return@launch
            // The video or the list changed while it was looked up.
            if (_state.value.videoId != cur || exo.mediaItemCount != 1 || loop.value) return@launch
            val useVideo = _state.value.videoOn && s.hasPicture
            exo.addMediaSource(sourceFor(s, n.first, n.second, n.third, useVideo))
            ahead = Ahead(n.first, n.second, n.third, s, useVideo)
        }
    }

    /** Takes the waiting video out of the player's list. */
    private fun dropAhead() {
        aheadJob?.cancel()
        aheadJob = null
        aheadKey = null
        if (ahead != null && exo.mediaItemCount > 1) exo.removeMediaItems(exo.currentMediaItemIndex + 1, exo.mediaItemCount)
        ahead = null
    }

    /** The queue changed. If the waiting video is no longer next, it goes, and the right one is found later. */
    fun queueChanged() {
        val cur = _state.value.videoId
        val nextId = cur?.let { upNext?.invoke(it)?.first }
        if (ahead?.id != nextId || (ahead == null && aheadKey != null)) dropAhead()
    }

    private fun fail(message: String) {
        _state.update { it.copy(loading = false, buffering = false, playing = false, error = message) }
    }

    /** Switch between listening and watching without losing the spot. */
    fun setVideo(on: Boolean) {
        val s = current ?: return
        if (on && !s.hasPicture) {
            // This source has sound only. Look for one with a picture; the sound plays on meanwhile.
            findPicture()
            return
        }
        _state.update { it.copy(videoOn = on) }
        start(s, exo.currentPosition / 1000.0, exo.playWhenReady)
    }

    /**
     * Asks the other sources, one by one, for one with a picture. The first that has one takes over at the same
     * spot. If none has one, playback stays as it was and [PlayerState.noPicture] says so.
     */
    private fun findPicture() {
        val id = _state.value.videoId ?: return
        _state.update { it.copy(videoOn = true, loading = true) }
        job?.cancel()
        job = scope.launch {
            // What is left of this lookup first, then one fresh lookup, since an earlier source may have a picture now.
            val tries = listOfNotNull(queue, finder.candidates(id).produceIn(scope))
            for (q in tries) {
                while (true) {
                    val n = q.receiveCatching().getOrNull() ?: break
                    if (n.hasPicture) {
                        queue = q
                        start(n, exo.currentPosition / 1000.0, exo.playWhenReady)
                        return@launch
                    }
                }
            }
            tries.forEach { it.cancel() }
            queue = null
            _state.update { it.copy(videoOn = false, loading = false, noPicture = true) }
        }
    }

    fun connectService(context: Context) {
        if (controllerFuture != null) return
        runCatching {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            controllerFuture = MediaController.Builder(context.applicationContext, token).buildAsync()
        }
    }

    // ---------- controls ----------

    fun play() {
        if (_state.value.ended) exo.seekTo(0)
        exo.play()
    }

    fun pause() = exo.pause()
    fun toggle() = if (exo.isPlaying || exo.playWhenReady) pause() else play()

    fun seekTo(sec: Double) {
        val s = sec.coerceAtLeast(0.0)
        exo.seekTo((s * 1000).toLong())
        _state.update { it.copy(positionSec = s) }
    }

    fun skip(deltaSec: Double) = seekTo(exo.currentPosition / 1000.0 + deltaSec)

    fun setSpeed(speed: Float) = exo.setPlaybackSpeed(speed)

    // ---------- sleep timer and loop ----------

    /** When the sleep timer pauses: a time in ms, [SLEEP_AT_END] for the end of this video, or 0 when it is off. */
    val sleepAt = MutableStateFlow(0L)
    private val sleepNow = Runnable { sleepAt.value = 0L; exo.pause() }

    /** Pauses after [minutes]. [SLEEP_AT_END] stops at the end of this video, so the queue does not go on. 0 turns it off. */
    fun setSleep(minutes: Int) {
        main.removeCallbacks(sleepNow)
        sleepAt.value = when {
            minutes == SLEEP_AT_END -> SLEEP_AT_END.toLong()
            minutes > 0 -> System.currentTimeMillis() + minutes * 60_000L
            else -> 0L
        }
        if (minutes > 0) main.postDelayed(sleepNow, minutes * 60_000L)
        // Stop at the end of this video: nothing may wait behind it.
        if (minutes == SLEEP_AT_END) dropAhead()
    }

    /** True one time when the video ended with the timer set to its end: nothing more plays. */
    fun sleepAtEndHit(): Boolean {
        if (sleepAt.value != SLEEP_AT_END.toLong()) return false
        sleepAt.value = 0L
        return true
    }

    /** Plays this video again and again. A new video turns it off. */
    val loop = MutableStateFlow(false)
    fun setLoop(on: Boolean) {
        loop.value = on
        if (on) dropAhead()
        exo.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    fun stop() {
        savePosition()
        dropAhead()
        job?.cancel()
        queue?.cancel()
        queue = null
        exo.stop()
        exo.clearMediaItems()
        main.removeCallbacks(poll)
        _state.value = PlayerState(speed = _state.value.speed)
        _locked.value = false
    }

    companion object {
        /**
         * While playing, the place goes into the library this often. Pause, stop, a new video and leaving the
         * app save it at once. More often rewrote the whole library file and redrew every list for nothing.
         */
        private const val SAVE_EVERY_MS = 45_000L
        /** How long before the end the next queued video is looked up. */
        private const val AHEAD_SEC = 45.0
        const val SLEEP_AT_END = -1
    }
}
