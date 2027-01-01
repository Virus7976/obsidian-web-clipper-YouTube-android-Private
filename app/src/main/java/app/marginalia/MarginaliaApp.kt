package app.marginalia
import app.obsi.core.youtube.YouTubeCheck
import app.obsi.core.player.SponsorSkip

import app.obsi.core.lock.withoutPrivate
import app.obsi.core.widget.ContinueText
import app.obsi.core.widget.WidgetSource
import app.obsi.core.widget.widgetDeck

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import android.app.Application
import app.marginalia.data.AudioCache
import app.marginalia.data.ChannelSource
import app.marginalia.data.Library
import app.marginalia.data.PlayerTricks
import app.obsi.core.data.PlayQueue
import app.obsi.core.data.Playlists
import app.obsi.core.data.SettingsStore
import app.marginalia.data.StreamFinder
import app.obsi.core.data.VaultStore
import app.obsi.core.update.SelfUpdate
import app.marginalia.data.YouTube
import app.obsi.core.source.SourceSignals
import app.obsi.core.obsidian.ClipperImport
import app.obsi.core.player.PlayerHost
import app.obsi.core.player.PlayerApp
import app.obsi.core.player.QuickHighlight
import app.obsi.core.player.LockScreenActivity
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

class MarginaliaApp : Application(), app.obsi.core.ObsiHost, PlayerApp, app.obsi.core.widget.WidgetPlayerApp, WidgetSource, app.obsi.core.notify.NoticeHost {
    override lateinit var settings: SettingsStore
        private set
    lateinit var library: Library
    /** The full text of every transcript or article, for search. */
    lateinit var textIndex: app.obsi.core.data.TextIndex
        private set
    lateinit var youtube: YouTube
        private set
    override lateinit var player: PlayerHost
        private set
    override lateinit var updates: SelfUpdate
        private set
    override lateinit var vaults: VaultStore
        private set
    lateinit var playlists: Playlists
        private set
    lateinit var queue: PlayQueue
        private set
    lateinit var subscriptions: app.marginalia.data.Subscriptions
        private set
    lateinit var feed: app.marginalia.data.FeedStore
        private set
    lateinit var audio: AudioCache
        private set

    /** The person's own YouTube account, signed in on YouTube's page (Settings › YouTube account). */
    val account: app.obsi.core.youtube.YouTubeAccount by lazy { app.obsi.core.youtube.YouTubeAccount.get(this) }

    /** Likes and dislikes, sent to the YouTube account, and the Liked list. */
    lateinit var likes: app.marginalia.data.Likes
        private set

    /** The media card's Like: the thumb fills when what plays is liked. */
    override val likeButton = object : app.obsi.core.player.LikeButton {
        override fun liked(id: String) = likes.rating(id) == app.obsi.core.youtube.Rating.LIKE
        override fun toggle(id: String) {
            val meta = library.get(id)?.meta ?: app.marginalia.data.VideoMeta(id = id, title = player.state.value.title, author = "")
            likes.toggleLike(meta)
        }
        override val changes: kotlinx.coroutines.flow.Flow<Any?> get() = likes.state
    }

    /**
     * Skip sponsors: the parts of each video that viewers marked (SponsorBlock), kept on the phone so a video
     * saved for offline skips them with no network too.
     */
    val skipParts by lazy {
        SponsorSkip.Lookup(java.io.File(filesDir, "skip-parts.json"), { url ->
            youtube.http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
                when {
                    r.code == 404 -> null
                    r.isSuccessful -> r.body?.string()
                    else -> throw java.io.IOException("SponsorBlock said ${r.code}")
                }
            }
        })
    }
    lateinit var reviews: app.marginalia.data.Reviews
        private set

    override val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private val noteUpdates = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    override val recentTags: kotlinx.coroutines.flow.StateFlow<List<String>> by lazy {
        settings.state.map { it.recentTags }.stateIn(appScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, settings.value.recentTags)
    }

    /** A video another Obsi app asked to open, and the second to start at. The app opens it and clears it. */
    val openItem = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, Double>?>(null)

    // A trailer from the movies screen: opened in the player, held, not saved, the same as a shared link.
    override fun playVideo(context: android.content.Context, videoId: String): Boolean {
        appScope.launch {
            // Held as a trailer: it plays and can be highlighted, but stays out of the library unless you do.
            if (library.get(videoId) == null) runCatching { youtube.preview(videoId) }.getOrNull()?.let { meta ->
                library.upsert(app.marginalia.data.SavedVideo(meta = meta, playlistId = app.marginalia.data.SavedVideo.TRAILER, addedAt = System.currentTimeMillis()))
            }
            openItem.value = videoId to -1.0
        }
        return true
    }

    // A film's trailer when TMDB has none: the best YouTube match, preferring one called a trailer.
    override suspend fun findVideo(query: String): String? = runCatching {
        val vids = ChannelSource.search(youtube, query).filterIsInstance<ChannelSource.Hit.Vid>().map { it.video.meta }
        (vids.firstOrNull { it.title.contains("trailer", ignoreCase = true) } ?: vids.firstOrNull())?.id
    }.getOrNull()

    /** YouTube search for "Find the source": the videos only, best first. */
    override suspend fun findVideos(query: String, max: Int): List<app.obsi.core.data.VideoHit> =
        runCatching { ChannelSource.search(youtube, query) }.getOrDefault(emptyList())
            .filterIsInstance<ChannelSource.Hit.Vid>()
            .map { hit -> hit.video.let { v -> app.obsi.core.data.VideoHit(v.meta.id, v.meta.title, v.channelName, v.views, v.publishedMs, v.meta.durationSec) } }
            .take(max)

    /** A video's captions, to check where a quote is said in it. */
    // A video in the library has its transcript on the phone already: no need to ask YouTube again.
    override suspend fun captionsOf(videoId: String): List<app.obsi.core.data.Cue>? =
        runCatching { library.loadTranscript(videoId)?.cues }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: runCatching { youtube.captionsOnly(videoId)?.cues }.getOrNull()?.takeIf { it.isNotEmpty() }

    /**
     * What "Find full video" needs about a video. [full]: also the watch page's description, chapters and the
     * videos YouTube links from it (one more ask). A video in the library needs no ask for its title.
     */
    override suspend fun videoFacts(videoId: String, full: Boolean): VideoFacts? {
        val saved = library.get(videoId)
        val meta = saved?.meta ?: runCatching { youtube.preview(videoId) }.getOrNull()
        val base = meta?.let { VideoFacts(videoId, it.title, it.uploader, it.description, it.durationSec, saved?.chapters.orEmpty()) }
        if (!full) return base
        val next = runCatching { youtube.nextResponse(videoId) }.getOrNull() ?: return base
        val fromNext = SourceSignals.descriptionOf(next)
        return VideoFacts(
            videoId,
            meta?.title.orEmpty(),
            meta?.uploader.orEmpty(),
            fromNext.ifBlank { meta?.description.orEmpty() },
            meta?.durationSec ?: 0,
            saved?.chapters?.takeIf { it.isNotEmpty() } ?: SourceSignals.chaptersOf(next),
            SourceSignals.linkedIds(next, videoId),
        )
    }

    /** Where a full video was opened from: the clip and its second, for the way back on the player. */
    data class CameFrom(val videoId: String, val fromId: String, val fromAt: Double)
    val cameFrom = kotlinx.coroutines.flow.MutableStateFlow<CameFrom?>(null)

    /**
     * A full video found for a clip, played at [at] in the reader. One not in the library is held, not saved, the way
     * any opened link is (it stays once you watch a minute or highlight it). The player offers the way back to [fromId].
     */
    override fun playVideoAt(context: android.content.Context, videoId: String, at: Double, fromId: String, fromAt: Double): Boolean {
        cameFrom.value = if (fromId.isNotBlank()) CameFrom(videoId, fromId, fromAt) else null
        openItem.value = videoId to at.coerceAtLeast(0.0)
        return true
    }

    /** A highlight picked in search: the reader scrolls to it when it opens. Video id and second. */
    val pendingSeek = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, Double>?>(null)

    /** Set when the review reminder was tapped. The app opens Review and clears it. */
    val openReview = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Set when the media notification was tapped. The app opens the playing video and clears it. */
    val openNowPlaying = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** True while the app is on screen. */
    @Volatile var inForeground = false

    /**
     * The last time the queue moved on by itself: the video that ended, and the one it started. Kept (not a
     * one-off signal), so a screen built again later, after the screen was off, still moves to the new video
     * instead of loading the old one over it.
     */
    val queueMoved = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)

    override fun onCreate() {
        super.onCreate()
        app.obsi.core.Brand.init(app.obsi.core.ObsiApp.Tube)
        app.obsi.core.ObsiStart.onCreate(this)
        // A .obsi file of a video opens here: the video, its highlights, at the same place.
        ObsiImport.register(this)
        // NFC tags: ObsiTube's own actions (its screens, a YouTube link, the queue).
        TubeNfc.register(this)
        // Notes list the words saved from each video, under its highlights.
        app.marginalia.obsidian.NoteBuilder.vocab = { app.obsi.core.data.Vocabulary.get(this).everything() }
        // Notes name the voices in a transcript the way you named them in the reader.
        app.marginalia.obsidian.NoteBuilder.speakerNames = { id -> SpeakerNames.get(this).of(id) }
        app.obsi.core.share.SharedHighlights.source = ::sharedHighlights
        app.obsi.core.share.SharedSetup.source = { app.obsi.core.share.SharedSetup.of(settings.value) }
        app.obsi.core.share.SharedStyle.source = { app.obsi.core.share.ObsiStyle.of(settings.value) }
        app.obsi.core.share.SharedSettings.source = { settings.value }
        app.obsi.core.share.SharedReview.due = { settings.state.value.let { st -> reviews.today(shownVideos(), st.reviewNewPerDay, st.reviewMaxPerDay) }.map { shared(it.item, it.highlight) } }
        app.obsi.core.share.SharedReview.act = { key, action -> reviews.act(key, action) }
        app.obsi.core.share.SharedSearch.source = { q ->
            app.marginalia.data.LibrarySearch.search(q, shownVideos(), shownPlaylists(), subscriptions.all.value.withoutPrivate("channel") { it.url }).mapNotNull { h ->
                when (h.kind) { app.marginalia.data.HitKind.Video -> hitFor(h, "item"); app.marginalia.data.HitKind.Highlight -> hitFor(h, "highlight"); else -> null }
            } + runCatching { textIndex.search(q, shownVideos().map { app.obsi.core.data.TextIndex.Item(it.meta.id, false) }, perItem = 2, limit = 20) }.getOrDefault(emptyList()).mapNotNull { f ->
                val v = library.get(f.id) ?: return@mapNotNull null
                app.obsi.core.share.SharedHit(app.obsi.core.ObsiApp.Tube, "text", v.meta.title, "", f.snippet, f.id, f.at.toString(), 30.0)
            }
        }
        settings = SettingsStore(this)
        vaults = VaultStore(this) { settings.value.vaultFolders }
        updates = SelfUpdate(this, settings)
        library = Library(this)
        textIndex = app.obsi.core.data.TextIndex(java.io.File(filesDir, "text-index"), { library.loadTranscript(it) }, { library.transcriptStamp(it) })
        reviews = app.marginalia.data.Reviews(this)
        // Film quotes: Memorize on each, and the picked ones come up in Review.
        app.obsi.core.movie.MovieReview.cards = reviews
        reviews.extra = { app.obsi.core.movie.MovieReview.entries(this) }
        playlists = Playlists(this)
        queue = PlayQueue(settings)
        youtube = YouTube { settings.value }
        youtube.account = account
        // Cookies kept from "Check with YouTube", for videos YouTube held back with its bot check.
        youtube.check = YouTubeCheck.get(this)
        likes = app.marginalia.data.Likes(java.io.File(filesDir, "likes.json"), account, appScope)
        // A session that ended says so once; a signed-in one is checked quietly now and then. Likes that could not
        // go out last time go now, and the account's Liked list is read again when it is old.
        account.checkSoon(appScope)
        likes.flushSoon(5_000)
        appScope.launch { kotlinx.coroutines.delay(8_000); likes.pull() }
        appScope.launch { account.signIns.collect { n -> if (n > 0) likes.afterSignIn() } }
        appScope.launch { account.switched.collect { key -> likes.onAccountSwitched(key) } }
        subscriptions = app.marginalia.data.Subscriptions(this)
        // The same library on every device, through files in the vault.
        app.obsi.core.share.DeviceSync.add(app.obsi.core.share.DeviceSync.Collection("playlists", app.obsi.core.data.Playlist.serializer(), { it.id }, { playlists.all.value }, { playlists.replaceAll(it) }, playlists.all))
        app.obsi.core.share.DeviceSync.add(app.obsi.core.share.DeviceSync.Collection("review", app.obsi.core.data.ReviewCard.serializer(), { it.id }, { reviews.cards.value.values.toList() }, { reviews.replaceAll(it) }, reviews.cards))
        // Queue-only videos stay on this phone: another phone neither gets them nor deletes them.
        app.obsi.core.share.DeviceSync.add(app.obsi.core.share.DeviceSync.Collection(
            "library", app.marginalia.data.SavedVideo.serializer(), { it.meta.id },
            { app.marginalia.data.syncedVideos(library.list()) },
            { library.replaceAll(app.marginalia.data.mergeSynced(it, library.list())) },
            library.whenRead.map { app.marginalia.data.syncedVideos(it) }.distinctUntilChanged(),
            // A highlight made on one phone is kept when another phone played the video later.
            combine = { newer, older -> app.marginalia.data.combineSynced(newer, older) },
            quiet = { app.marginalia.data.quietForSync(it) },
        ))
        app.obsi.core.share.DeviceSync.add(app.obsi.core.share.DeviceSync.Collection("channels", app.marginalia.data.Channel.serializer(), { it.url }, { subscriptions.all.value }, { subscriptions.replaceAll(it) }, subscriptions.all))
        app.obsi.core.share.DeviceSync.start(this)
        // Picked highlights go to the vault for the Spaced Writing plugin.
        app.obsi.core.share.ReviewShare.start(this, reviews)
        // A note in the vault for each word saved here, like the Spaced Writing plugin makes. Settings > AI > Word notes.
        app.obsi.core.ai.WordNotes.start(this)
        // The book web: context and links for every highlight, made by AI once you are done. Settings > AI.
        app.obsi.core.ai.HighlightContext.host = object : app.obsi.core.ai.HighlightContext.Host {
            // Private videos never go to the AI service.
            // Movie quotes get context the same way, from their subtitles (ids "movie:…", see MovieNotes).
            override fun items() = shownVideos().filter { it.highlights.isNotEmpty() }.map { v ->
                app.obsi.core.ai.HighlightContext.Item(v.meta.id, v.meta.title, v.meta.author, "video", v.highlights, done = v.done, opened = v.playedAt)
            } + app.obsi.core.movie.MovieNotes.contextItems(this@MarginaliaApp)
            override fun doc(itemId: String): app.obsi.core.data.TranscriptDoc? {
                if (app.obsi.core.movie.MovieNote.isMovie(itemId)) return app.obsi.core.movie.MovieNotes.contextDoc(this@MarginaliaApp, itemId, settings.value.lineLength)
                if (app.obsi.core.lock.PrivateMarks.isPrivate("video", itemId)) return null
                val v = library.get(itemId) ?: return null
                val tr = library.loadTranscript(itemId) ?: return null
                return app.obsi.core.data.TranscriptDoc.build(tr.cues, v.chapters, settings.value.lineLength, false)
            }
            override fun saveWeb(itemId: String, made: Map<String, app.obsi.core.ai.HighlightContext.Made>) {
                // A movie's note follows through NoteKeeper, which sees its quotes change.
                if (app.obsi.core.movie.MovieNote.isMovie(itemId)) { app.obsi.core.movie.MovieNotes.saveContext(this@MarginaliaApp, itemId, made); return }
                val mode = app.obsi.core.ai.HighlightContext.colourMode(this@MarginaliaApp)
                library.edit(itemId) { x -> x.copy(highlights = x.highlights.map { h ->
                    val m = made[h.id] ?: return@map h
                    app.obsi.core.ai.HighlightContext.apply(h, m, mode)
                }) }
                // Already in the vault: the note gets the web a few seconds later.
                if (!settings.value.keepNotesUpdated || (library.get(itemId)?.clippedAt ?: 0L) <= 0L) return
                noteUpdates[itemId]?.cancel()
                noteUpdates[itemId] = appScope.launch {
                    kotlinx.coroutines.delay(6_000)
                    app.obsi.core.data.NoteKeeper.report(itemId, runCatching { app.marginalia.obsidian.AutoClip.run(this@MarginaliaApp, itemId, onlyExisting = true) }
                        .getOrElse { app.obsi.core.obsidian.AutoSave.NOT_SAVED + (it.message ?: "something went wrong.") })
                }
            }
            override fun recolour(itemId: String, colours: Map<String, Int>) {
                if (app.obsi.core.movie.MovieNote.isMovie(itemId)) { app.obsi.core.movie.MovieNotes.recolour(this@MarginaliaApp, itemId, colours); return }
                library.edit(itemId) { x -> x.copy(highlights = x.highlights.map { h ->
                    val c = colours[h.id] ?: return@map h
                    h.copy(color = c, colourIdea = -1, colourWas = -1)
                }) }
                if (!settings.value.keepNotesUpdated || (library.get(itemId)?.clippedAt ?: 0L) <= 0L) return
                noteUpdates[itemId]?.cancel()
                noteUpdates[itemId] = appScope.launch {
                    kotlinx.coroutines.delay(6_000)
                    app.obsi.core.data.NoteKeeper.report(itemId, runCatching { app.marginalia.obsidian.AutoClip.run(this@MarginaliaApp, itemId, onlyExisting = true) }
                        .getOrElse { app.obsi.core.obsidian.AutoSave.NOT_SAVED + (it.message ?: "something went wrong.") })
                }
            }
            override fun knownTags() = (shownVideos().flatMap { x -> x.tags + x.highlights.flatMap { it.tags } } + app.obsi.core.movie.MovieNotes.tags(this@MarginaliaApp)).groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        }
        app.obsi.core.ai.HighlightContext.start(this, kotlinx.coroutines.flow.merge(library.videos, app.obsi.core.movie.Movies.store(this).movies))
        // Tags for saved videos with none: when saved, and the ones saved before, slowly. Settings > AI.
        app.obsi.core.ai.AutoTags.host = object : app.obsi.core.ai.AutoTags.Host {
            override val nouns = "videos"
            override fun items(): List<app.obsi.core.ai.AutoTags.Item> {
                // Private videos, and videos in a private playlist, never go to the AI service.
                val privateLists = playlists.all.value.map { it.id }.toSet() - shownPlaylists().map { it.id }.toSet()
                return library.videos.value.filter { !app.marginalia.data.SavedVideo.held(it.playlistId) }.map { v ->
                    app.obsi.core.ai.AutoTags.Item(
                        v.meta.id, v.meta.title, v.tags, added = v.addedAt,
                        private = app.obsi.core.lock.PrivateMarks.isPrivate("video", v.meta.id) || v.playlistId in privateLists,
                    )
                }
            }
            override fun about(id: String): String {
                val v = library.videos.value.firstOrNull { it.meta.id == id } ?: return ""
                return listOf(v.meta.uploader, v.meta.description).filter { it.isNotBlank() }.joinToString("\n")
            }
            override fun knownTags() = shownVideos().flatMap { x -> x.tags + x.highlights.flatMap { it.tags } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
            override fun addTags(id: String, tags: List<String>) { library.edit(id) { x -> x.copy(tags = (x.tags + tags).distinctBy { it.lowercase() }) } }
            override fun removeTags(id: String, tags: List<String>) { library.edit(id) { x -> x.copy(tags = x.tags.filterNot { t -> tags.any { it.equals(t, true) } }) } }
        }
        app.obsi.core.ai.AutoTags.start(this, library.videos)
        // Find the source: who first said a quote heard in a mix. Wikiquote, then YouTube's captions. See SourceFinder.
        app.obsi.core.source.SourceFinder.host = object : app.obsi.core.source.SourceFinder.Host {
            // Private videos are never looked up on the web.
            override fun items() = shownVideos().filter { it.highlights.isNotEmpty() }.map { v ->
                app.obsi.core.source.SourceFinder.Item(
                    v.meta.id, v.meta.title, v.meta.author, "video", v.highlights,
                    channel = v.meta.uploader, description = v.meta.description, videoId = v.meta.id, notePath = v.notePath,
                )
            }
            override fun save(itemId: String, highlightId: String, source: app.obsi.core.data.QuoteSource?) {
                library.edit(itemId) { x -> x.copy(highlights = x.highlights.map { if (it.id == highlightId) it.copy(source = source) else it }) }
            }
            // The full video a highlight in a compilation was cut from (see SourceMapper). The note follows through NoteKeeper.
            override fun saveOrigin(itemId: String, highlightId: String, origin: ClipOrigin?) {
                library.edit(itemId) { x -> x.copy(highlights = x.highlights.map { if (it.id == highlightId) it.copy(origin = origin) else it }) }
            }
        }
        app.obsi.core.source.SourceFinder.start(this, library.videos)
        app.obsi.core.ui.Dictionary.start(this)
        feed = app.marginalia.data.FeedStore(this, subscriptions, youtube)
        val finder = StreamFinder(youtube) { settings.value }
        audio = AudioCache(this, youtube, finder) { settings.value }
        // A video saved for offline gets its words too, so it reads offline as well as it plays.
        appScope.launch {
            var before = audio.saved.value
            audio.saved.collect { now ->
                (now - before).takeIf { it.isNotEmpty() }?.let { added ->
                    fetchAllLater(added.toList())
                    // Its sponsor parts too, so it skips them offline.
                    if (settings.value.skipSponsors) launch(kotlinx.coroutines.Dispatchers.IO) { added.forEach { runCatching { skipParts.get(it) } } }
                }
                before = now
            }
        }
        player = PlayerHost(this, app.marginalia.player.YouTubeSource(this, finder, { audio }, { settings.value }), { settings.value })
        player.artworkFor = { id -> "https://i.ytimg.com/vi/$id/hqdefault.jpg" }
        // Sponsor parts, and the channel's intro when you said yes to skipping it. See PlayerTricks.
        player.skipLookup = { id -> PlayerTricks.withIntro(this, id, runCatching { skipParts.get(id) }.getOrDefault(emptyList())) }
        PlayerTricks.start(this)
        // A private video says "Private" on the notification and the Now playing widget, and skips the lock screen player.
        player.isPrivate = { id -> app.obsi.core.lock.PrivateMarks.isPrivate("video", id) }
        // Songs start as sound only: the picture costs about five times the battery. Tap Watch to see it.
        player.soundOnly = { id ->
            library.get(id)?.let { v ->
                v.meta.authorFrom == "music" ||
                    app.obsi.core.data.Lyrics.looksLikeMusic(v.meta.title, v.meta.channel, v.meta.description)
            } ?: false
        }
        player.onEnded = {
            val ended = player.state.value.videoId
            ended?.let { markWatched(it); autoClip(it) }
            if (!player.sleepAtEndHit()) playNextInQueue(ended)
        }
        player.onWatched = { markWatched(it); autoClip(it) }
        // No screen of the app on show: only the sound plays, so the phone does not fetch and draw a hidden picture.
        // The lock screen player does not count as the app on show.
        app.obsi.core.player.SeenScreens.watch(this) { seen -> player.setSeen(seen); if (!seen) player.savePosition() }
        // The next queued video waits in the player's own list, so it starts by itself, even with the app closed.
        player.upNext = { cur -> nextQueued(cur)?.let { (id, title, author) -> PlayerHost.Upcoming(id, title, author) } }
        // Next on the widget: the one you left stays unwatched, and the queue moves on.
        player.onSkipped = { left, started ->
            queue.remove(left); queue.started(started)
            queueMoved.value = left to started
        }
        player.onAdvanced = { ended, started ->
            markWatched(ended); autoClip(ended)
            queue.remove(ended); queue.started(started)
            queueMoved.value = ended to started
        }
        // Previous went back: the one you left goes back to the front of the queue, so Next plays it again.
        player.onWentBack = { left, started ->
            queue.putFirst(listOf(left)); queue.nowPlaying(started)
            queueMoved.value = left to started
        }
        appScope.launch(kotlinx.coroutines.Dispatchers.Main) { queue.ids.collect { player.queueChanged(); dropUnusedQueued(it) } }
        // Save by itself at the first highlight, and keep clipped notes up to date. See NoteKeeper.
        // Private videos are left out: making a video private stops new writes to its note.
        // Movies are in the same list (ids "movie:…"): a quote saved while watching gets its note the same way.
        app.obsi.core.data.NoteKeeper.watch(
            appScope,
            kotlinx.coroutines.flow.combine(
                library.whenRead.map { l -> l.withoutPrivate("video") { it.meta.id }.map { app.obsi.core.data.NoteKeeper.Item(it.meta.id, it.highlights, it.clippedAt) } },
                app.obsi.core.movie.Movies.store(this).movies,
            ) { videos, movies -> videos + app.obsi.core.movie.MovieNotes.keeperItems(movies) },
            { settings.value },
            update = { id ->
                if (app.obsi.core.movie.MovieNote.isMovie(id)) app.obsi.core.movie.MovieNotes.run(this@MarginaliaApp, app.obsi.core.movie.MovieNote.movieId(id), onlyExisting = true)
                else app.marginalia.obsidian.AutoClip.run(this@MarginaliaApp, id, onlyExisting = true)
            },
            first = { id ->
                if (app.obsi.core.movie.MovieNote.isMovie(id)) appScope.launch { app.obsi.core.movie.MovieNotes.save(this@MarginaliaApp, app.obsi.core.movie.MovieNote.movieId(id)) }
                else autoClip(id, quiet = true)
            },
            waitingFile = java.io.File(filesDir, "notes-waiting.json"),
        )
        // The place goes to its own small file, not into the whole library each time. See Library.setPlace.
        player.onPosition = { id, sec -> library.setPlace(id, sec) }
        // Each channel keeps the speed you last played it at: a talk channel at 1.5x, music at 1x.
        player.speedFor = { id -> library.get(id)?.meta?.uploader?.let { Usual.speed(this, it) } }
        player.onSpeed = { id, speed -> library.get(id)?.meta?.uploader?.let { Usual.setSpeed(this, it, speed) } }
        // Played to the end once more: the watch count goes up.
        player.onReadThrough = { id -> library.edit(id) { it.copy(reads = it.reads + 1) } }
        // Each video that starts gets its transcript at once, so Highlight on the notification works
        // without opening the reader. A held video left unused goes when the player moves off it.
        appScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            var last: String? = null
            player.state.map { it.videoId }.distinctUntilChanged().collect { id ->
                if (id != null) appScope.launch {
                    runCatching { fetchVideo(id) }
                    QuickHighlight.warm(lockHost, id)
                }
                if (last != null && last != id) dropUnusedLater()
                last = id
            }
        }

        // Time spent, for the shared stats: counted from when it starts playing to when it stops, in the app or in
        // the background. Nothing wakes every 15 seconds any more; the time is written on pause and every few minutes.
        appScope.launch {
            val key = Any()
            player.state.map { p -> p.playing to (if (app.obsi.core.lock.PrivateMarks.isPrivate("video", p.videoId.orEmpty())) "" else p.title) }
                .distinctUntilChanged().collect { (playing, title) ->
                    if (playing) app.obsi.core.data.TimeCount.begin(this@MarginaliaApp, key, title) else app.obsi.core.data.TimeCount.end(key)
                }
        }
        // The reminder alarm follows the settings.
        appScope.launch {
            settings.state.map { it.reviewReminder to it.reviewHour }.distinctUntilChanged().collect { (on, hour) ->
                ReviewReminder.schedule(this@MarginaliaApp, on, hour)
            }
        }
        seedFromBundledClipperSettings()
        // No update check here: SelfUpdate looks when the app comes to the front, so a start by a widget or the
        // player in the background never goes to the network.
    }

    /**
     * Saves the highlights to Obsidian when a video ends, if that is switched on. Nothing is asked.
     * [quiet]: asked by NoteKeeper (it checks the setting itself), so a note that worked is not announced.
     */
    fun autoClip(id: String, quiet: Boolean = false) {
        if (!quiet && !settings.value.autoClip) return
        // A private video's note gets nothing new.
        if (app.obsi.core.lock.PrivateMarks.isPrivate("video", id)) return
        // It runs near the end and again at the end. The second run has work only if something changed.
        val now = library.get(id)?.highlights ?: return
        if (!autoSaves.begin(id, now)) return
        appScope.launch {
            val result = runCatching { app.marginalia.obsidian.AutoClip.run(this@MarginaliaApp, id) }
            // Only a save that worked stops the next try. A failed one runs again at the next chance.
            val again = autoSaves.end(id, now, result.isSuccess && app.marginalia.obsidian.AutoClip.worked(result.getOrNull()))
            val message = result.getOrElse { app.obsi.core.obsidian.AutoSave.NOT_SAVED + (it.message ?: "something went wrong.") }
            // A failure waits in Settings › Vaults and is tried again; it is not shown each time.
            app.obsi.core.data.NoteKeeper.report(id, message)
            app.obsi.core.data.NoteKeeper.toShow(message, quiet)?.let { text ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    android.widget.Toast.makeText(this@MarginaliaApp, text, android.widget.Toast.LENGTH_LONG).show()
                }
            }
            if (again) autoClip(id, quiet)
        }
    }

    private val autoSaves = app.obsi.core.obsidian.AutoSave.Guard()

    /** A channel page that was just read, so coming back from a video does not start it over. */
    class ChannelPage(val opened: app.marginalia.data.ChannelSource.Opened, var videos: List<app.marginalia.data.ChannelVideo>, var more: Boolean, val at: Long)
    val channelPages = HashMap<String, ChannelPage>()

    /** Takes a video off this phone: playback, queue, saved audio, playlists and library. */
    fun removeVideo(id: String) {
        if (player.state.value.videoId == id) player.stop()
        queue.remove(id)
        audio.remove(id)
        playlists.all.value.filter { id in it.videoIds }.forEach { playlists.removeVideo(it.id, id) }
        library.remove(id)
    }

    /** Done by hand. It works like watching to the end, and a finished video has no place in the queue. */
    fun setDone(id: String, done: Boolean) {
        if (done) { markWatched(id); queue.remove(id) }
        else library.edit(id) { it.copy(doneAt = 0L) }
    }

    /** What marking a video done or not done changed, so Undo can put it all back. */
    class DoneChange(
        val id: String,
        /** True when the video was marked done. */
        val done: Boolean,
        val wasDoneAt: Long,
        val wasPlaylistId: String,
        /** Its place in the queue before, or -1. */
        val queueAt: Int,
        /** The playlists it left, with its place in each. */
        val lists: List<Pair<String, Int>>,
        val at: Long = System.currentTimeMillis(),
    )

    /** The last done change made by hand. The screen in front shows it with Undo, then clears it. */
    val doneChanged = kotlinx.coroutines.flow.MutableStateFlow<DoneChange?>(null)

    /** Every "done" button comes here, so each one can be undone the same way. */
    fun toggleDone(id: String): DoneChange? {
        val v = library.get(id) ?: return null
        val change = DoneChange(
            id, !v.done, v.doneAt, v.playlistId, queue.ids.value.indexOf(id),
            if (v.done) emptyList() else playlists.all.value.filter { it.removeWhenWatched && id in it.videoIds }.map { it.id to it.videoIds.indexOf(id) },
        )
        setDone(id, !v.done)
        doneChanged.value = change
        return change
    }

    /**
     * Done or not done for many picked at once. Gives what each one changed, so one Undo puts them all back
     * ([undoDone] each, last first). Those already so are left alone.
     */
    fun setDoneMany(ids: Collection<String>, done: Boolean): List<DoneChange> = ids.distinct().mapNotNull { id ->
        val v = library.get(id) ?: return@mapNotNull null
        if (v.done == done) return@mapNotNull null
        val change = DoneChange(
            id, done, v.doneAt, v.playlistId, queue.ids.value.indexOf(id),
            if (!done) emptyList() else playlists.all.value.filter { it.removeWhenWatched && id in it.videoIds }.map { it.id to it.videoIds.indexOf(id) },
        )
        setDone(id, done)
        change
    }

    /** Puts back what [toggleDone] changed: done or not, the queue place and the playlists. */
    fun undoDone(c: DoneChange) {
        if (!c.done) { library.edit(c.id) { it.copy(doneAt = c.wasDoneAt) }; return }
        library.edit(c.id) { it.copy(doneAt = c.wasDoneAt, playlistId = c.wasPlaylistId) }
        if (c.queueAt >= 0 && c.id !in queue.ids.value) queue.putFirst(app.marginalia.data.insertAt(queue.ids.value, c.id, c.queueAt))
        if (c.lists.isNotEmpty()) {
            val back = c.lists.toMap()
            playlists.replaceAll(playlists.all.value.map { p ->
                val at = back[p.id] ?: return@map p
                if (c.id in p.videoIds) p else p.copy(videoIds = app.marginalia.data.insertAt(p.videoIds, c.id, at))
            })
        }
    }

    /** Videos whose finish was counted in the stats since the app started. Done, undo, done counts once. */
    private val finishCounted = java.util.Collections.synchronizedSet(HashSet<String>())

    /** A video was watched to the end. It counts as done, and leaves every playlist that is set to drop watched videos. */
    fun markWatched(id: String) {
        if (library.get(id)?.done == false && finishCounted.add(id)) app.obsi.core.data.Activity.log(this).finished()
        library.edit(id) { if (it.done) it else it.copy(doneAt = System.currentTimeMillis()) }
        playlists.all.value.filter { it.removeWhenWatched && id in it.videoIds }.forEach { p ->
            playlists.removeVideo(p.id, id)
            // An imported playlist hides its videos from the library. Let this one go there.
            if (library.get(id)?.playlistId == p.id) library.edit(id) { it.copy(playlistId = "") }
        }
    }

    /** Puts a video in the library if it is not there yet, reading its details first. False when it cannot be read. */
    suspend fun addToLibrary(id: String): Boolean {
        library.get(id)?.let { v ->
            // Only in the queue so far: you asked for it in the library, so it goes there now.
            if (app.marginalia.data.SavedVideo.held(v.playlistId)) library.edit(id) { it.copy(playlistId = "") }
            return true
        }
        val meta = runCatching { youtube.preview(id) }.getOrNull() ?: return false
        library.upsert(app.marginalia.data.SavedVideo(meta = meta, addedAt = System.currentTimeMillis()))
        return true
    }

    /**
     * Starts the next queued video. Skips ids that are no longer in the library, and the video that just
     * ended (it is still in the queue when you started it from there), so the same video never plays again.
     */
    /** Puts these videos in the library when they are not there yet. The queue plays only library videos. */
    private fun keepAll(metas: List<app.marginalia.data.VideoMeta>) {
        val now = System.currentTimeMillis()
        library.upsertAll(metas.distinctBy { it.id }.filter { library.get(it.id) == null }.map { app.marginalia.data.SavedVideo(meta = it, addedAt = now) })
    }

    /**
     * Keeps these videos for the queue only: they stay out of the library list until you watch, highlight or
     * clip one. A video already saved stays where it is.
     */
    private fun holdForQueue(metas: List<app.marginalia.data.VideoMeta>) {
        val now = System.currentTimeMillis()
        library.upsertAll(metas.distinctBy { it.id }.filter { library.get(it.id) == null }.map { app.marginalia.data.SavedVideo(meta = it, playlistId = app.marginalia.data.SavedVideo.QUEUE_ONLY, addedAt = now) })
    }

    /** Reads one video's details and keeps it for the queue only. False when it cannot be read. */
    suspend fun holdForQueue(id: String): Boolean {
        if (library.get(id) != null) return true
        val meta = runCatching { youtube.preview(id) }.getOrNull() ?: return false
        holdForQueue(listOf(meta))
        return true
    }

    /** Until this time nothing held for the queue is dropped: Undo of Clear can still bring it all back. */
    @Volatile private var keepQueuedUntil = 0L

    /** Clears the queue. Gives back what was in it, for Undo. Held videos stay until Undo is no longer offered. */
    fun clearQueue(undoMs: Long = 10_000): List<String> {
        val was = queue.ids.value
        keepQueuedUntil = System.currentTimeMillis() + undoMs
        queue.clear()
        appScope.launch(kotlinx.coroutines.Dispatchers.Main) { kotlinx.coroutines.delay(undoMs + 500); dropUnusedQueued(queue.ids.value) }
        return was
    }

    /**
     * Takes [id] off the queue. Gives back the queue before, for Undo with queue.replace. A video kept only for
     * the queue stays while Undo is offered, so Undo brings it back whole.
     */
    fun removeFromQueue(id: String, undoMs: Long = 10_000): List<String> {
        val was = queue.ids.value
        keepQueuedUntil = System.currentTimeMillis() + undoMs
        queue.remove(id)
        appScope.launch(kotlinx.coroutines.Dispatchers.Main) { kotlinx.coroutines.delay(undoMs + 500); dropUnusedQueued(queue.ids.value) }
        return was
    }

    /** Undo of [clearQueue]: what was queued comes back in front, in its order. */
    fun restoreQueue(was: List<String>) {
        if (was.isNotEmpty()) queue.putFirst(was)
    }

    /** Checks for unused held videos now, and once more when the "just added" time has passed. */
    private fun dropUnusedLater() {
        dropUnusedQueued(queue.ids.value)
        appScope.launch(kotlinx.coroutines.Dispatchers.Main) { kotlinx.coroutines.delay(31_000); dropUnusedQueued(queue.ids.value) }
    }

    /** Queue-only videos that left the queue unused: they go, since nothing of yours is in them. */
    private fun dropUnusedQueued(queued: List<String>) {
        if (System.currentTimeMillis() < keepQueuedUntil) return
        val playing = player.state.value.videoId
        // Just added: "Play all" opens the first one a moment after it queues the rest.
        val fresh = System.currentTimeMillis() - 30_000
        library.list().filter { app.marginalia.data.SavedVideo.held(it.playlistId) && !it.yours && it.meta.id !in queued && it.meta.id != playing && it.addedAt < fresh }
            .forEach { library.remove(it.meta.id) }
    }

    /** A song whose words were only heard by the speech service, not yet looked up again. See SongWords.lookAgain. */
    private fun heardOnly(id: String): Boolean {
        val v = library.get(id) ?: return false
        if (v.meta.authorFrom != "music" && !app.obsi.core.data.Lyrics.looksLikeMusic(v.meta.title, v.meta.channel, v.meta.description)) return false
        return app.marginalia.data.SongWords.lookAgain(this, id, library.loadTranscript(id))
    }

    private val fetching = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<app.marginalia.data.FetchResult?>>()

    /** Videos whose kept words are known to be checked against the video they were fetched for. */
    private val checkedWords = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * True when the words kept for [id] were saved before 2.105 and never checked: they may be another
     * video's (YouTube answered with a different video under a bot check). Fetched again once to make sure.
     */
    private fun uncheckedWords(id: String): Boolean {
        if (id in checkedWords || !library.hasTranscript(id)) return false
        val blank = library.loadTranscript(id)?.videoId?.isBlank() ?: return false
        if (!blank) checkedWords.add(id)
        return blank
    }

    /**
     * Reads a video's transcript, chapters and details from YouTube once, and keeps them. A second ask while
     * the first runs waits for the same answer. Returns null when it is known already (nothing to fetch).
     * Throws when YouTube could not be read.
     */
    suspend fun fetchVideo(id: String, force: Boolean = false, bulk: Boolean = false): app.marginalia.data.FetchResult? {
        val v = library.get(id) ?: return null
        val again = library.hasTranscript(id) && heardOnly(id)
        val unchecked = !bulk && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { uncheckedWords(id) }
        if (!force && v.meta.published.isNotBlank() && library.hasTranscript(id) && !again && !unchecked) { if (!bulk) findAuthorSoon(id); return null }
        val job = fetching.computeIfAbsent(id) {
            appScope.async(kotlinx.coroutines.Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    val r = youtube.fetch(id)
                    if (again) app.marginalia.data.SongWords.lookedAgain(this@MarginaliaApp, id)
                    library.edit(id) {
                        val found = it.meta.authorFrom.isNotBlank()
                        it.copy(
                            meta = r.meta.copy(
                                title = r.meta.title.ifBlank { it.meta.title },
                                // The real author, once found, stays: YouTube only knows the channel.
                                author = if (found) it.meta.author else r.meta.author.ifBlank { it.meta.author },
                                channel = r.meta.channel.ifBlank { it.meta.uploader },
                                authorFrom = it.meta.authorFrom,
                                original = it.meta.original,
                                published = if (it.meta.uploaded.isNotBlank()) it.meta.published else r.meta.published.ifBlank { it.meta.published },
                                uploaded = it.meta.uploaded,
                                description = r.meta.description.ifBlank { it.meta.description },
                                durationSec = if (r.meta.durationSec > 0) r.meta.durationSec else it.meta.durationSec,
                            ),
                            chapters = if (r.chapters.isNotEmpty()) r.chapters else it.chapters,
                        )
                    }
                    // Words saved before the check are kept only when they are this video's: another video's go,
                    // and any fixes you made to the right ones stay. See YouTube.recheck.
                    val saved = if (unchecked) library.loadTranscript(id) else null
                    val keep = YouTube.recheck(id, saved, r.transcript, r.otherAnswer, freshWins = again)
                    if (keep == null && saved != null) library.dropTranscript(id)
                    else if (keep != null && keep !== saved) library.saveTranscript(id, keep)
                    if (keep?.videoId == id) checkedWords.add(id)
                    // A song with no captions and no lyrics anywhere: listen to it, when a transcript service is set up.
                    // A song whose old words were only heard, with nothing better online: listen again, the better way.
                    // Many videos at once (saving a playlist for offline) do only the cheap part: no listening, no
                    // author lookups, no AI. Those come when you open the video.
                    if (!bulk && r.transcript == null && (again || app.obsi.core.data.Lyrics.looksLikeMusic(r.meta.title, r.meta.channel, r.meta.description))) listenForWords(id, force = again)
                    if (!bulk) findAuthorSoon(id)
                    r.copy(transcript = keep)
                } finally { fetching.remove(id) }
            }
        }
        job.start()
        return job.await()
    }

    private val findingAuthor = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Finds who really made the video, once, in the background (see AuthorFinder). [again] looks again,
     * as "Find the author again" does. An author you set by hand is never changed.
     */
    fun findAuthorSoon(id: String, again: Boolean = false) {
        val v = library.get(id) ?: return
        if (v.meta.authorFrom == app.obsi.core.data.RealAuthor.From.You.id) return
        if (!again && v.meta.authorFrom.isNotBlank()) return
        if (!findingAuthor.add(id)) return
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                if (again) app.obsi.core.ai.AuthorAi.forget(this@MarginaliaApp, id)
                val opening = library.loadTranscript(id)?.cues?.takeWhile { it.start < 75 }?.joinToString(" ") { it.text }.orEmpty()
                val f = app.marginalia.data.AuthorFinder.find(this@MarginaliaApp, youtube, v.meta, opening)
                library.edit(id) { cur ->
                    if (cur.meta.authorFrom == app.obsi.core.data.RealAuthor.From.You.id) cur
                    else cur.copy(meta = withAuthor(cur.meta, f.author, f.from.id, f.original, f.originalDate))
                }
            } catch (_: Exception) {
            } finally { findingAuthor.remove(id) }
        }
    }

    /** Sets the author by hand. [wholeChannel] makes it the rule for every video from that channel. */
    fun setAuthor(id: String, author: String, wholeChannel: Boolean) {
        val v = library.get(id) ?: return
        val channel = v.meta.uploader
        val name = author.trim().ifBlank { channel }
        app.obsi.core.data.ChannelAuthors.set(this, channel, if (wholeChannel) name else null)
        library.edit(id) { it.copy(meta = withAuthor(it.meta, name, app.obsi.core.data.RealAuthor.From.You.id, it.meta.original, "")) }
        if (wholeChannel) library.list().filter { it.meta.uploader == channel && it.meta.id != id && it.meta.authorFrom != app.obsi.core.data.RealAuthor.From.You.id }
            .forEach { o -> library.edit(o.meta.id) { it.copy(meta = withAuthor(it.meta, name, app.obsi.core.data.RealAuthor.From.Rule.id, it.meta.original, "")) } }
    }

    /** Listens to a video for its words, in the background, and keeps them as its transcript. */
    fun listenForWords(id: String, force: Boolean = false) {
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // Heard from this video's own sound: its words, checked.
            app.marginalia.data.SongWords.listen(this@MarginaliaApp, id, force)?.let { library.saveTranscript(id, it.copy(videoId = id)) }
        }
    }

    /**
     * Gets the words of each video, one after another, in the background: for videos saved for offline, so
     * they read offline too. Only the words: the author and anything that needs AI wait until you open one.
     */
    fun fetchAllLater(ids: List<String>) {
        if (ids.isEmpty()) return
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            for (id in ids.distinct()) {
                if (library.get(id) == null) continue
                if (library.hasTranscript(id) && library.get(id)?.meta?.published?.isNotBlank() == true) continue
                runCatching { fetchVideo(id, bulk = true) }
                kotlinx.coroutines.delay(1_500)
            }
        }
    }

    /** Videos not watched yet, in the order given. */
    fun unwatched(metas: List<app.marginalia.data.VideoMeta>) = metas.filter { library.get(it.id)?.done != true }

    /**
     * Play these one after another: the first plays now, the rest go to the front of the queue, in order.
     * Returns the first, for the caller to open.
     */
    fun playAll(metas: List<app.marginalia.data.VideoMeta>): String? {
        val list = metas.distinctBy { it.id }
        val first = list.firstOrNull() ?: return null
        holdForQueue(list)
        queue.putFirst(list.drop(1).map { it.id })
        return first.id
    }

    /** Adds these videos to the end of the queue. */
    /**
     * Saves a YouTube playlist as one of your playlists. Its videos stay out of the library list until you open one.
     * Saving it again updates the same playlist. Gives back the playlist's id.
     */
    fun savePlaylist(listId: String, r: app.marginalia.data.PlaylistImport.Result): String {
        val pid = "pl-$listId"
        val now = System.currentTimeMillis()
        library.upsertAll(r.videos.distinctBy { it.id }.filter { library.get(it.id) == null }.map { app.marginalia.data.SavedVideo(meta = it, playlistId = pid, addedAt = now) })
        playlists.put(app.obsi.core.data.Playlist(pid, r.title, listId, r.videos.map { it.id }, now))
        // Nothing is fetched per video now: the words come when you open one, or save it for offline.
        return pid
    }

    /** Puts videos on one of your playlists, keeping them in the library first. */
    fun addAllToPlaylist(pid: String, metas: List<app.marginalia.data.VideoMeta>) {
        keepAll(metas)
        metas.forEach { playlists.addVideo(pid, it.id) }
    }

    /** Puts these videos in the queue: at the end, or with [next] to play next. The screen says so, with Undo. */
    fun queueAll(metas: List<app.marginalia.data.VideoMeta>, next: Boolean = false) {
        holdForQueue(metas)
        if (next) queue.playNext(metas.map { it.id }) else queue.addToEnd(metas.map { it.id })
    }

    /** The first queued video after [current] that is still in the library: id, title, channel. */
    fun nextQueued(current: String): Triple<String, String, String>? =
        queue.ids.value.asSequence().filter { it != current }.mapNotNull { library.get(it) }.firstOrNull()
            ?.let { Triple(it.meta.id, it.meta.title, it.meta.author) }

    fun playNextInQueue(ended: String? = null) {
        while (true) {
            val id = queue.pop() ?: return
            if (id == ended) continue
            val v = library.get(id) ?: continue
            player.load(id, v.meta.title, v.meta.author, 0.0, force = true)
            if (ended != null) queueMoved.value = ended to id
            return
        }
    }

    /** First launch: load the clipper templates that ship inside the app. */
    override fun sampleVariables(s: app.obsi.core.data.AppSettings): Map<String, String> {
        val v = library.list().maxByOrNull { maxOf(it.playedAt, it.updatedAt) } ?: return emptyMap()
        val lines = library.loadTranscript(v.meta.id)?.let { YouTube.toLines(it.cues, s.lineLength, v.chapters) }.orEmpty()
        return app.marginalia.obsidian.NoteBuilder.variables(v, lines, s)
    }

    override fun previewLockScreen(context: android.content.Context) = LockScreenActivity.launch(context)

    // ---------- the home-screen widgets (the work is in obsi-core) ----------

    /** The videos Home lists under "Watching now", the one playing too. */
    override suspend fun recent(context: android.content.Context, n: Int) = shownVideos()
        .filter { !it.done && it.positionSec > 5 && it.resumeSec > 0.0 }
        .sortedByDescending { maxOf(it.playedAt, it.updatedAt) }.take(n)
        .map { ContinueText.timed(it.meta.id, it.meta.title, it.positionSec, it.meta.durationSec.toDouble(), lastAt = maxOf(it.playedAt, it.updatedAt)) }

    override fun reviewDeck() = reviews.widgetDeck(shownVideos()) { it.meta.title }

    // ---------- the shared player's service and lock screen ----------

    override val playerAppName = "ObsiTube"

    /** The app icon's Continue says what you do here. */
    override val continueWord = "Watch"

    /**
     * Highlight on the media notification or the lock screen: "Quote saved" with the words, a box to add a note to
     * that quote, and Remove for a tap made in a pocket. In place of the toast.
     */
    override val highlightNotice = app.obsi.core.player.HighlightNotice(title = "Quote saved", reply = "Add a note", hint = "Your note on this quote", kind = "quote")

    /** A note typed under "Quote saved" goes on that quote, and from there into the video's Obsidian note. */
    override suspend fun noticeReply(context: android.content.Context, kind: String, item: String, ref: String, text: String): String? =
        if (kind == highlightNotice.kind && QuickHighlight.note(lockHost, item, ref, text)) "Note saved" else null

    /** Remove under "Quote saved": the quote goes again. */
    override suspend fun noticeAct(context: android.content.Context, kind: String, item: String, ref: String): Boolean {
        if (kind != highlightNotice.removeKind) return false
        QuickHighlight.remove(lockHost, item, ref)
        return true
    }

    override val lockHost by lazy { app.marginalia.ui.AppLockHost(this) }

    /** The "Now playing" home-screen widget drives the shared player. */
    override val widgetPlayer by lazy { app.obsi.core.widget.MediaWidgetPlayer(this) }

    /** The widget's Play, a headset or the media card after Android closed the app: the last video you played, from its place. */
    override fun resumeItem(): PlayerHost.Upcoming? =
        shownVideos().filter { it.playedAt > 0 }.maxByOrNull { it.playedAt }
            ?.let { PlayerHost.Upcoming(it.meta.id, it.meta.title, it.meta.author, it.resumeSec) }

    override fun nowPlayingIntent(context: android.content.Context): android.content.Intent =
        android.content.Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_NOW_PLAYING, true)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)

    @androidx.compose.runtime.Composable
    override fun IconPicker() = app.marginalia.ui.AppIconPicker()

    /** Every highlight, for the other Obsi apps to show. */

    // ---------- Settings › Private ----------

    /** The library without private videos: for widgets, other Obsi apps, review. */
    private fun shownVideos() = library.list().withoutPrivate("video") { it.meta.id }

    /** Playlists and folders without private ones, and without what sits inside a private folder. */
    private fun shownPlaylists() = app.obsi.core.lock.PrivateRules.playlists(playlists.all.value, app.obsi.core.lock.PrivateMarks.hidden.value)

    override fun privateItems(): List<app.obsi.core.lock.PrivateItem> {
        val marks = app.obsi.core.lock.PrivateMarks
        fun item(v: app.marginalia.data.SavedVideo) =
            app.obsi.core.lock.PrivateItem("video", v.meta.id, v.meta.title, "Videos", v.meta.uploader, v.meta.thumb)
        val videos = library.list().filter { marks.isPrivate("video", it.meta.id) }.map(::item)
        val all = playlists.all.value
        val lists = all.filter { marks.isPrivate("playlist", it.id) }.map { p ->
            val inside = app.obsi.core.data.PlaylistTree.videoIds(all, p.id).mapNotNull { library.get(it) }.map(::item)
            app.obsi.core.lock.PrivateItem(
                "playlist", p.id, p.title, if (p.folder) "Folders" else "Playlists", "${inside.size} video${if (inside.size == 1) "" else "s"}",
                inside.firstOrNull()?.thumb.orEmpty(), children = inside, opens = false,
            )
        }
        val channels = subscriptions.all.value.filter { marks.isPrivate("channel", it.url) }
            .map { app.obsi.core.lock.PrivateItem("channel", it.url, it.name, "Channels", thumb = it.avatar) }
        // Films and series made private in Movies (their hold menu): the list is made in obsi-core.
        val films = runCatching { app.obsi.core.ui.PrivateMovies.items(this) }.getOrDefault(emptyList())
        return videos + lists + channels + films
    }

    /** This app's answer when another Obsi app searches. */
    private fun hitFor(h: app.marginalia.data.Hit, kind: String) = app.obsi.core.share.SharedHit(
        app = app.obsi.core.ObsiApp.Tube, kind = kind, title = h.title, subtitle = h.subtitle, snippet = h.snippet.orEmpty(),
        itemId = h.videoId, at = if (kind == "item") "" else h.sec.toString(), score = h.score,
        color = if (kind == "highlight") app.obsi.core.data.HighlightColors.getOrNull(h.color)?.ui ?: 0 else 0,
    )

    private fun sharedHighlights(): List<app.obsi.core.share.SharedHighlight> =
        shownVideos().flatMap { v -> v.highlights.map { h -> shared(v, h) } }

    private fun shared(v: app.marginalia.data.SavedVideo, h: app.obsi.core.data.Highlight) = app.obsi.core.share.SharedHighlight(
        app = app.obsi.core.ObsiApp.Tube, itemId = v.meta.id, itemTitle = v.meta.title, text = h.text, note = h.note,
        color = HighlightColors.getOrNull(h.color)?.ui ?: 0xFFF2C14E, at = h.startSec.toString(),
        place = YouTube.formatTime(h.startSec), created = h.createdAt.takeIf { it > 0 } ?: v.addedAt, tags = h.tags, key = h.id, about = h.about, headline = h.headline,
    )

    private fun seedFromBundledClipperSettings() {
        if (settings.value.templates.isNotEmpty()) return
        runCatching {
            val text = assets.open("default_clipper_settings.json").bufferedReader().use { it.readText() }
            settings.update { ClipperImport.apply(text, it) }
        }
    }
}

/** [m] with its real author set. The channel is kept apart; an original's date becomes the publish date. */
internal fun withAuthor(m: app.marginalia.data.VideoMeta, author: String, from: String, original: String, originalDate: String): app.marginalia.data.VideoMeta =
    m.copy(
        author = author,
        channel = m.uploader,
        authorFrom = from,
        original = original,
        published = originalDate.ifBlank { m.published },
        uploaded = if (originalDate.isNotBlank()) m.uploaded.ifBlank { m.published } else m.uploaded,
    )
