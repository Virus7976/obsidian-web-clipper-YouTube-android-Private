package app.marginalia.ui
import app.marginalia.player.NEEDS_SIGN_IN
import app.marginalia.player.NEEDS_CHECK
import androidx.compose.foundation.layout.FlowRow
import app.marginalia.data.PlayerTricks
import app.obsi.core.source.SourceFinder
import app.obsi.core.ui.SourceTag
import app.obsi.core.export.AnalyzeMenuItem
import app.obsi.core.export.AnalyzeState
import app.obsi.core.export.rememberAnalyzeState
import app.obsi.core.player.IntroLearn
import app.obsi.core.player.PlayerKeys
import app.obsi.core.player.ReadPlace
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import app.obsi.core.player.SponsorSkip
import app.marginalia.data.SongWords
import app.obsi.core.ui.HighlightNoteBar
import app.obsi.core.ui.ColourGuideMenuItem
import app.obsi.core.ui.ContextMenuItem
import app.obsi.core.ui.ColourPicker
import app.obsi.core.ai.HighlightContext
import androidx.compose.material.icons.rounded.Hub
import app.obsi.core.ui.MenuDivider
import app.obsi.core.ui.TagIdeasRow
import app.obsi.core.R as CoreR

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.time.TimeClient
import app.obsi.core.source.SourceMapper
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import app.obsi.core.ui.DrawerMenu
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.displayCutout
import app.obsi.core.ui.MenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.marginalia.R
import app.obsi.core.data.Chapter
import app.obsi.core.data.Highlight
import app.obsi.core.data.HighlightColors
import app.obsi.core.data.Highlights
import app.marginalia.data.SavedVideo
import app.obsi.core.data.TranscriptDoc
import app.marginalia.data.YouTube
import app.obsi.core.obsidian.Template
import app.obsi.core.player.PlayerHost
import app.obsi.core.player.PlayerRules
import app.obsi.core.player.PlayerState
import app.obsi.core.player.PlaybackSheet
import app.obsi.core.player.ReaderHeader
import app.obsi.core.youtube.Rating
import app.obsi.core.player.ReaderStage
import app.obsi.core.player.StageTheme
import app.obsi.core.player.rememberStageScheme
import app.obsi.core.player.rememberVideoStage
import app.obsi.core.player.playbackSummary
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

private enum class Status { Loading, Ready, Failed }

/** The transcript of the reader shown last. Only one is kept: a long transcript is big. Main thread only. */
private object LastTranscript {
    private var id: String? = null
    private var data: app.obsi.core.data.TranscriptData? = null
    fun of(videoId: String): app.obsi.core.data.TranscriptData? = data.takeIf { id == videoId && it?.isFor(videoId) == true }
    fun keep(videoId: String, t: app.obsi.core.data.TranscriptData) { id = videoId; data = t }
    fun forget(videoId: String) { if (id == videoId) { id = null; data = null } }
}

@Composable
fun ReaderScreen(videoId: String, onBack: () -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val settings by app.settings.state.collectAsState()
    val videos by app.library.videos.collectAsState()
    val video = videos.firstOrNull { it.meta.id == videoId }
    val libraryRead by app.library.loaded.collectAsState()
    if (video == null) {
        // Opened at a cold start (a notification, a widget) before the library is read: wait for it.
        if (libraryRead) LaunchedEffect(Unit) { onBack() }
        return
    }
    val ps = app.player.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    // "Marked as done" with Undo, from the quick button, the menu or the video sheet.
    DoneUndoHost(snackbar)
    QueueAddedHost(app.queue, snackbar)
    // "You were signed out of YouTube", "Saved to Liked", the offer to send likes: with Sign in or Send.
    AccountNotices(snackbar)
    // Liked or disliked: the thumbs fill. Signed in, how you rated it on youtube.com shows too.
    val rating = rememberRating(videoId)
    val account by app.account.state.collectAsState()
    LaunchedEffect(videoId, account.signedIn) { if (account.signedIn) app.likes.readStatus(video.meta) }

    // Read from the phone off the main thread: a long transcript is a big file.
    // Back from a channel or another page: the words are there at once, with no loading flash.
    var transcript by remember(videoId) { mutableStateOf(LastTranscript.of(videoId)) }
    var status by remember(videoId) { mutableStateOf(if (transcript != null) Status.Ready else Status.Loading) }
    LaunchedEffect(videoId, transcript) { transcript?.let { LastTranscript.keep(videoId, it) } }
    val fromMemory = remember(videoId) { transcript != null }
    var failure by remember(videoId) { mutableStateOf<String?>(null) }
    /** YouTube could not be reached at all (not "this video has no captions"). */
    var offline by remember(videoId) { mutableStateOf(false) }
    var retry by remember(videoId) { mutableIntStateOf(0) }
    // Words made by listening come a while later: load them when they are done.
    LaunchedEffect(videoId) {
        var was = false
        SongWords.busy.collect { b -> val now = videoId in b; if (was && !now) retry++; was = now }
    }

    var showSave by remember { mutableStateOf(false) }
    var showHighlights by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showActions by remember { mutableStateOf(false) }
    var showPlayback by remember { mutableStateOf(false) }
    var showComments by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    // ⋮ › Analyze…: only with AI set up, and only when there are words or highlights to read.
    var showAnalyze by remember { mutableStateOf(false) }
    val analyze = rememberAnalyzeState(
        "tube:$videoId", video.meta.title,
        available = !transcript?.cues.isNullOrEmpty() || video.highlights.any { it.text.isNotBlank() },
    )
    var menu by remember { mutableStateOf(false) }
    var headerHidden by remember { mutableStateOf(false) }
    // The player folds into one row while you read, so the text gets the screen.
    var collapsed by remember(videoId) { mutableStateOf(false) }
    // Pinned: the big picture stays while you scroll.
    var pinned by remember(videoId) { mutableStateOf(false) }
    val pulled = remember { intArrayOf(0) }
    val foldAfter = with(LocalDensity.current) { 48.dp.roundToPx() }
    // Full screen reading: no top row, player, bottom bar, status bar or navigation bar.
    var immersive by remember { mutableStateOf(false) }
    // Full screen watching (core ReaderStage): upright the transcript stays under the video, sideways the picture
    // fills the screen and the transcript is a side panel. It follows the phone's Auto-rotate.
    val stage = rememberVideoStage(videoId)
    androidx.activity.compose.BackHandler(enabled = immersive) { immersive = false }
    androidx.activity.compose.BackHandler(enabled = stage.full) { stage.back() }
    val activity = remember(ctx) {
        var c: android.content.Context = ctx
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        c as? android.app.Activity
    }
    val barsOff = immersive || stage.full
    androidx.compose.runtime.DisposableEffect(barsOff) {
        val window = activity?.window
        val controller = window?.let { androidx.core.view.WindowInsetsControllerCompat(it, it.decorView) }
        if (barsOff) {
            controller?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }

    // The media notification needs leave to show. Asked once, the first time something plays, and never again.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val playingNow by remember { derivedStateOf { ps.value.playing } }
    LaunchedEffect(playingNow) {
        if (!playingNow || Build.VERSION.SDK_INT < 33) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        val prefs = ctx.getSharedPreferences("obsitube", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean("askedNotifications", false)) return@LaunchedEffect
        prefs.edit().putBoolean("askedNotifications", true).apply()
        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Start the audio right away. The transcript can arrive later.
    LaunchedEffect(videoId) {
        // A highlight picked in search starts at that highlight, even near the end.
        val start = app.pendingSeek.value?.takeIf { it.first == videoId }?.second ?: video.resumeSec
        // The queue already moved on from this video while the screen was away: never load it back over the new one.
        val moved = app.queueMoved.value
        if (moved?.first == videoId && app.player.state.value.videoId == moved.second) return@LaunchedEffect
        app.player.load(videoId, video.meta.title, video.meta.author, start)
        // A video you start from the queue comes off it, so the queue goes on to the next one.
        app.queue.started(videoId)
    }

    // The transcript on the phone first, then transcript, chapters and the publish date from YouTube.
    // The player fetches them too when a video starts; both wait for the same answer.
    LaunchedEffect(videoId, retry) {
        if (transcript == null) transcript = withContext(Dispatchers.IO) { app.library.loadTranscript(videoId) }
        // Shown from memory: the copy on the phone may have changed while you were away (words fixed,
        // a song's words heard). It replaces the shown one only when it differs.
        else if (fromMemory && retry == 0) withContext(Dispatchers.IO) { app.library.loadTranscript(videoId) }?.let { if (it != transcript) transcript = it }
        if (transcript != null) status = Status.Ready
        if (transcript != null && video.meta.published.isNotBlank()) {
            // A song whose words were only heard gets one more look; better words replace them here too.
            // Words saved before 2.105 are checked once against the video: another video's are dropped here.
            val r = runCatching { app.fetchVideo(videoId) }.getOrNull()
            if (r?.transcript != null) transcript = r.transcript
            else if (r != null && !withContext(Dispatchers.IO) { app.library.hasTranscript(videoId) }) {
                transcript = null
                LastTranscript.forget(videoId)
                failure = r.transcriptError
                status = Status.Failed
            }
            return@LaunchedEffect
        }
        if (transcript == null) status = Status.Loading
        offline = false
        runCatching { app.fetchVideo(videoId, force = true) }
            .onSuccess { r ->
                if (r?.transcript != null) {
                    transcript = r.transcript
                    status = Status.Ready
                } else if (transcript == null) {
                    failure = r?.transcriptError
                    status = Status.Failed
                }
            }
            .onFailure {
                if (transcript == null) {
                    failure = it.message
                    // A network failure anywhere in the chain (no route, no DNS, timed out) means offline.
                    offline = generateSequence(it as Throwable?) { e -> e.cause.takeIf { c -> c !== e } }.take(6).any { e -> e is java.io.IOException }
                    status = Status.Failed
                }
            }
    }

    // Playback keeps its own place while it runs. This catches a seek made while paused.
    DisposableEffect(videoId) { onDispose { app.player.savePosition() } }

    val playing by remember { derivedStateOf { ps.value.playing } }
    DisposableEffect(settings.keepScreenOn, playing) {
        view.keepScreenOn = settings.keepScreenOn && playing
        onDispose { view.keepScreenOn = false }
    }

    // The transcript as one block of text, built off the main thread.
    val doc by produceState<TranscriptDoc?>(null, transcript, settings.lineLength, settings.showTimestamps, settings.showSpeakers, video.chapters) {
        value = withContext(Dispatchers.Default) {
            transcript?.let { TranscriptDoc.build(it.cues, video.chapters, settings.lineLength, settings.showTimestamps, speakers = settings.showSpeakers) }
        }
    }
    // The names you gave the voices in this video, and the speaker mark being named.
    val speakerStore = remember { SpeakerNames.get(ctx) }
    val allSpeakers by speakerStore.state.collectAsState()
    val speakers = allSpeakers[videoId].orEmpty()
    var namingTurn by remember(videoId) { mutableStateOf(-1) }
    val colors = remember(doc, video.highlights) { doc?.let { Highlights.colorByWord(it.words, video.highlights) } }
    val noted = remember(doc, video.highlights) { doc?.let { Highlights.notedRuns(it.words, video.highlights) } }
    val runs = remember(doc, video.highlights) { doc?.let { Highlights.runs(it.words, video.highlights) } }
    // Find full video: for a compilation or a clip, the longer video each part was cut from (see SourceMapper).
    // Its map loads for the menu and the marks; the background look runs when Settings allows.
    val sourceClip = remember(videoId, transcript, video.meta.description, video.chapters) {
        transcript?.cues?.takeIf { it.isNotEmpty() }?.let { cues ->
            SourceMapper.Clip(videoId, video.meta.title, video.meta.uploader, video.meta.description, video.meta.durationSec, video.chapters, cues)
        }
    }
    LaunchedEffect(sourceClip) { sourceClip?.let { c -> SourceMapper.watch(ctx, c) { app.player.state.value.let { if (it.videoId == videoId) it.positionSec else 0.0 } } } }
    val sourceMaps by SourceMapper.maps.collectAsState()
    val sourceMap = sourceMaps[videoId]
    val sourceRuns = remember(doc, sourceMap) {
        val d = doc
        if (d == null || sourceMap == null) emptyList() else sourceMap.segments.filter { it.origin != null && it.status != ClipOrigin.NONE }.mapNotNull { sg ->
            val a = d.wordAtTime(sg.fromT + 0.05).coerceAtLeast(0)
            val b = d.wordAtTime(sg.toT - 0.05)
            if (b < a) null else (a..b) to (sg.status == ClipOrigin.CONFIRMED)
        }
    }
    // Each highlight's source as a line under it in the text; "Looking for the source…" while it is looked up.
    val findingIds by SourceFinder.working.collectAsState()
    val sourceTags = remember(video.highlights, findingIds) {
        video.highlights.mapNotNull { h ->
            val src = h.source?.takeIf { it.name.isNotBlank() }
            when {
                src != null -> SourceTag(h.w1, src.label, src.certain, h.id)
                h.id in findingIds -> SourceTag(h.w1, "Looking for the source\u2026", false, h.id)
                else -> null
            }
        }
    }
    // A passage whose full video is being looked up by a tap: its second and words.
    var findingFull by remember(videoId) { mutableStateOf<Pair<Double, String>?>(null) }
    val activeWord by remember(doc) { derivedStateOf { doc?.wordAtTime(ps.value.positionSec) ?: -1 } }
    val playerError by remember { derivedStateOf { ps.value.error } }
    val canWatch by remember { derivedStateOf { ps.value.canWatch } }
    val activeChapter by remember(video.chapters) {
        derivedStateOf { video.chapters.indexOfLast { it.start <= ps.value.positionSec + 0.5 } }
    }

    val scheme = rememberStageScheme(stage)
    val density = LocalDensity.current
    val darkText = scheme.onSurface.toArgb()
    val readerTypeface = remember(settings.readerFont, settings.customFontPath) {
        when (settings.readerFont) {
            "sans" -> ResourcesCompat.getFont(ctx, CoreR.font.atkinson_regular)
            "system" -> Typeface.DEFAULT
            "custom" -> customTypeface(settings.customFontPath) ?: ResourcesCompat.getFont(ctx, CoreR.font.newsreader)
            else -> ResourcesCompat.getFont(ctx, CoreR.font.newsreader)
        }
    }
    val style = ReaderStyle(
        textColor = darkText,
        mutedColor = scheme.onSurfaceVariant.toArgb(),
        accent = scheme.primary.toArgb(),
        sizeSp = settings.readerFontSize,
        lineMult = settings.lineHeight,
        typeface = readerTypeface,
        highlightAlpha = if (scheme.background.luminanceApprox() < 0.5f) 0.30f else 0.55f,
        holdSelects = settings.holdSelects,
        maxWidthPx = with(density) { (settings.maxWidth * settings.readerFontSize).dp.roundToPx() },
        highlighterOn = settings.highlighterEnabled,
    )

    var tview by remember { mutableStateOf<TranscriptView?>(null) }
    LaunchedEffect(playerError) { if (playerError != null) app.updates.checkSoon() }
    // Back from signing in with the video stuck on an error: try it again as the signed-in account.
    val signIns by app.account.signIns.collectAsState()
    val signInsAtOpen = remember(videoId) { signIns }
    LaunchedEffect(signIns) { if (signIns > signInsAtOpen && playerError != null) app.player.retry() }
    // "Check with YouTube": YouTube's own page in a sheet out of that button. Kept apart from the error row, which
    // goes away as the video is asked for again.
    var checking by remember(videoId) { mutableStateOf(false) }
    val checkOrigin = rememberSheetOrigin()
    if (checking) YouTubeCheckSheet(
        videoId = videoId,
        origin = checkOrigin,
        onDismiss = { checking = false },
        // A sign-in on that page already asks again (above). Otherwise ask again with the page's cookies.
        onChecked = { if (app.account.signIns.value == signIns) app.player.retry() },
    )
    // "Show the video" is a setting. Otherwise the reader is listen-only and has no picture.
    var videoAsked by remember(videoId) { mutableStateOf(false) }
    // Coming back to a video that already plays must not restart it just to show the picture.
    val alreadyPlaying = remember(videoId) { app.player.state.value.videoId == videoId && app.player.exo.mediaItemCount > 0 }
    LaunchedEffect(canWatch) {
        if (!videoAsked && canWatch) {
            videoAsked = true
            // A song stays sound only: the picture costs about five times the battery. Watch in the menu shows it.
            val song = app.player.soundOnly?.invoke(videoId) == true
            if (!alreadyPlaying && settings.pinPlayer && !song && !ps.value.videoOn) app.player.setVideo(true)
        }
    }
    // Back after a while, the video starts at the beginning of the sentence you were in, so you hear it whole.
    // Never when it already plays, or when search asked for a place.
    val awayMs = remember(videoId) { if (video.playedAt > 0) System.currentTimeMillis() - video.playedAt else 0L }
    val resumeFrom = remember(videoId) { if (alreadyPlaying || app.pendingSeek.value?.first == videoId) -1.0 else video.resumeSec }
    var resumePlaced by remember(videoId) { mutableStateOf(false) }
    LaunchedEffect(videoId, doc) {
        val d = doc ?: return@LaunchedEffect
        if (resumePlaced) return@LaunchedEffect
        resumePlaced = true
        if (!PlayerTricks.sentenceResume.value || resumeFrom < 3) return@LaunchedEffect
        val to = ReadPlace.resumeAt(d, resumeFrom, awayMs)
        if (to >= resumeFrom - 0.3) return@LaunchedEffect
        // A seek made before the stream is set up is lost, so wait for it (a few seconds at most).
        kotlinx.coroutines.withTimeoutOrNull(12_000) {
            androidx.compose.runtime.snapshotFlow { ps.value.loading }.first { !it }
        }
        val p = app.player.state.value
        if (p.videoId == videoId && p.error == null && kotlin.math.abs(p.positionSec - resumeFrom) < 2.5) app.player.seekTo(to)
    }
    // Find in this video. Searches only this transcript, nothing else.
    var searching by remember(videoId) { mutableStateOf(false) }
    var query by remember(videoId) { mutableStateOf("") }
    var matchCount by remember(videoId) { mutableIntStateOf(0) }
    var matchAt by remember(videoId) { mutableIntStateOf(-1) }
    LaunchedEffect(searching) {
        tview?.searching = searching
        if (!searching) { tview?.clearSearch(); query = ""; matchCount = 0; matchAt = -1 }
    }
    var away by remember { mutableStateOf(false) }
    var editingId by remember(videoId) { mutableStateOf<String?>(null) }
    // Words picked to fix with Edit: the first and last word, and what they say now.
    var fixing by remember(videoId) { mutableStateOf<Triple<Int, Int, String>?>(null) }
    // Look up, Translate and Search on picked words.
    val textTools = rememberTextTools()
    var noteFocused by remember(videoId) { mutableStateOf(false) }
    // The highlight just made, so its note can open with the keyboard up (Settings > Highlights).
    var justMade by remember(videoId) { mutableStateOf<String?>(null) }
    LaunchedEffect(settings.autoScroll) { if (!settings.autoScroll) away = false }
    // The spoken word changes several times a second. It goes straight to the text view, so this
    // whole screen does not redraw for it.
    LaunchedEffect(tview, doc, settings.autoScroll) {
        androidx.compose.runtime.snapshotFlow { activeWord }.collect { w ->
            tview?.setActive(w)
            if (settings.autoScroll) tview?.follow(w)
        }
    }
    androidx.activity.compose.BackHandler(enabled = searching) { searching = false }
    androidx.activity.compose.BackHandler(enabled = editingId != null) { editingId = null }
    // Working on a highlight: stay where you are, and offer the Sync button.
    LaunchedEffect(editingId) {
        if (editingId != null) tview?.pauseFollow()
        else {
            noteFocused = false; tview?.stopResize()
            // Done with the highlight and the spoken word is still in view: follow along again.
            tview?.let { tv -> if (activeWord >= 0 && tv.paused && tv.isComfortable(activeWord)) { tv.resync(activeWord); away = false } }
        }
    }
    // The note bar takes room from the text. Keep the marked words in view above it.
    LaunchedEffect(editingId) {
        val id = editingId ?: return@LaunchedEffect
        val w = video.highlights.firstOrNull { it.id == id }?.w0 ?: return@LaunchedEffect
        // The bar and the keyboard take a moment to settle, so look again until the marked words are clear of them.
        repeat(3) {
            delay(380)
            val tv = tview ?: return@LaunchedEffect
            if (w >= 0 && !tv.isComfortable(w)) { tv.scrollToWord(w); tv.pauseFollow() }
        }
    }
    // Playback waits only while you are in the note box, not every time a highlight is made.
    var pausedForNote by remember { mutableStateOf(false) }
    val typing = editingId != null && noteFocused
    // A pinned video stays big. Making a highlight or a note never folds the video.
    LaunchedEffect(searching) { if (searching && !pinned) collapsed = true }
    LaunchedEffect(typing) {
        if (typing) {
            if (settings.pauseWhileNoting && app.player.state.value.playing) { app.player.pause(); pausedForNote = true }
        } else if (pausedForNote) {
            pausedForNote = false
            app.player.play()
        }
    }
    DisposableEffect(Unit) { onDispose { if (pausedForNote) app.player.play() } }

    // A tap on a far word loses your place. For a few seconds there is a way back.
    var jumpedFrom by remember(videoId) { mutableStateOf<Double?>(null) }
    LaunchedEffect(jumpedFrom) { if (jumpedFrom != null) { delay(7000); jumpedFrom = null } }
    fun noteJump(to: Double) {
        val now = app.player.state.value.positionSec
        if (kotlin.math.abs(to - now) > 30) jumpedFrom = now
    }

    fun seek(sec: Double) {
        noteJump(sec)
        app.player.seekTo(sec)
        app.player.play()
    }

    val pictureOn by remember { derivedStateOf { ps.value.videoOn } }
    LaunchedEffect(pictureOn) { if (!pictureOn && stage.full) stage.leave() }

    // The way back to what plays lives on the play button as a small badge (and on the full screen button
    // in text only), never as a pill over the text.
    // It only offers Back to now when the spoken word is out of sight. Scrolled away, but still looking at it, there is nothing to go back to.
    var wordOffScreen by remember { mutableStateOf(true) }
    // With Follow off the page never moves by itself, so the spoken word is watched all the time.
    val watchingWord = away || !settings.autoScroll
    LaunchedEffect(watchingWord) {
        while (watchingWord) {
            wordOffScreen = tview?.isVisible(activeWord)?.not() ?: true
            delay(250)
        }
    }
    // Follow on: offered after you scroll away. Follow off: whenever the spoken word is out of sight,
    // and a tap jumps there once without turning Follow on.
    val offerNow = watchingWord && activeWord >= 0 && wordOffScreen && editingId == null && !stage.pictureOnly
    var lastJump by remember { mutableStateOf(0.0) }
    jumpedFrom?.let { lastJump = it }
    // Opened from a clip with Full video: the way back to the clip, at the same words.
    val cameFrom by app.cameFrom.collectAsState()
    val fromClip = cameFrom?.takeIf { it.videoId == videoId }
    val backTo: BackTo? = when {
        offerNow -> BackTo("Back to now", Icons.Rounded.MyLocation) { tview?.resync(activeWord); away = false }
        jumpedFrom != null && editingId == null && !stage.pictureOnly -> BackTo("Back to ${YouTube.formatTime(lastJump)}", Icons.Rounded.Replay) {
            val to = lastJump
            jumpedFrom = null
            app.player.seekTo(to)
            doc?.wordAtTime(to)?.takeIf { it >= 0 }?.let { tview?.resync(it) }
        }
        fromClip != null && editingId == null -> BackTo("Back to the clip, ${YouTube.formatTime(fromClip.fromAt)}", Icons.Rounded.Replay) {
            app.cameFrom.value = null
            app.openItem.value = fromClip.fromId to fromClip.fromAt
        }
        else -> null
    }

    // ---------- keyboard and volume keys ----------
    // YouTube's own keys on a tablet or a phone with a keyboard; ? lists them. They pause while you type.
    var showKeys by remember { mutableStateOf(false) }
    fun stepTo(sec: Double) {
        seek(sec)
        doc?.let { d -> d.wordAtTime(sec).takeIf { it >= 0 }?.let { tview?.scrollToWord(it) } }
    }
    fun flash(text: String) {
        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text, duration = SnackbarDuration.Short) }
    }
    // H: the sentence being said now becomes a highlight, with its note bar and handles, as a hold would make it.
    fun highlightNow() {
        val d = doc
        val tv = tview
        val r = if (d == null) null else ReadPlace.sentence(d, d.wordAtTime(ps.value.positionSec))
        if (d == null || tv == null || r == null) { flash("No words here yet."); return }
        val next = Highlights.apply(video.highlights, d.words, { a, b -> TranscriptTurns.text(d, a, b, speakers) }, r.first, r.last, settings.highlightColor, settings.highlightStyle)
        app.library.edit(videoId) { it.copy(highlights = next) }
        val made = next.firstOrNull { it.w0 == r.first && it.w1 == r.last } ?: next.firstOrNull { it.w0 <= r.first && it.w1 >= r.last }
        editingId = made?.id
        justMade = made?.id
        if (made != null) tv.post { tv.startResize(made.id, made.w0..made.w1) }
    }
    val volumeKeysOn by PlayerTricks.volumeKeys.collectAsState()
    ReaderKeys(
        typing = { searching || noteFocused || fixing != null },
        onKey = { k ->
            val now = ps.value.positionSec
            val dur = ps.value.durationSec
            when (k.action) {
                PlayerKeys.Action.PLAY_PAUSE -> app.player.toggle()
                PlayerKeys.Action.BACK_10 -> app.player.skip(-10.0)
                PlayerKeys.Action.FORWARD_10 -> app.player.skip(10.0)
                PlayerKeys.Action.BACK_5 -> app.player.skip(-5.0)
                PlayerKeys.Action.FORWARD_5 -> app.player.skip(5.0)
                PlayerKeys.Action.SLOWER, PlayerKeys.Action.FASTER -> {
                    val sp = PlayerKeys.stepSpeed(ps.value.speed, k.action == PlayerKeys.Action.FASTER)
                    app.player.setSpeed(sp)
                    flash(PlayerRules.speedText(sp))
                }
                PlayerKeys.Action.FULL_SCREEN -> if (ps.value.videoOn) { collapsed = false; stage.toggle() } else immersive = !immersive
                PlayerKeys.Action.MUTE -> {
                    val muted = app.player.exo.volume > 0f
                    app.player.exo.volume = if (muted) 0f else 1f
                    flash(if (muted) "Muted" else "Sound on")
                }
                PlayerKeys.Action.FIND -> searching = true
                PlayerKeys.Action.TO_START -> stepTo(if (k.tenth >= 0) PlayerKeys.tenthAt(k.tenth, dur) else 0.0)
                PlayerKeys.Action.TO_END -> if (dur > 3) stepTo(dur - 3)
                PlayerKeys.Action.PREVIOUS_HIGHLIGHT -> PlayerRules.chapterStep(now, video.highlights.map { it.startSec }, -1)?.let(::stepTo) ?: flash("No highlight before this")
                PlayerKeys.Action.NEXT_HIGHLIGHT -> PlayerRules.chapterStep(now, video.highlights.map { it.startSec }, 1, ahead = 1.0)?.let(::stepTo) ?: flash("No highlight after this")
                PlayerKeys.Action.PREVIOUS_CHAPTER -> PlayerRules.chapterStep(now, video.chapters.map { it.start }, -1)?.let(::stepTo) ?: stepTo(0.0)
                PlayerKeys.Action.NEXT_CHAPTER -> PlayerRules.chapterStep(now, video.chapters.map { it.start }, 1)?.let(::stepTo) ?: flash("No chapter after this")
                PlayerKeys.Action.HIGHLIGHT_NOW -> highlightNow()
                PlayerKeys.Action.NEXT_VIDEO -> if (!app.player.skipToNext()) flash("Nothing next in the queue")
                PlayerKeys.Action.PREVIOUS_VIDEO -> app.player.skipToPrevious()
                PlayerKeys.Action.BACK_TO_NOW -> backTo?.go?.invoke() ?: run { if (activeWord >= 0) { tview?.resync(activeWord); away = false } }
                PlayerKeys.Action.SHOW_KEYS -> showKeys = true
                PlayerKeys.Action.ESCAPE -> when {
                    searching -> searching = false
                    fixing != null -> fixing = null
                    editingId != null -> editingId = null
                    immersive -> immersive = false
                    stage.full -> stage.back()
                    else -> return@ReaderKeys false
                }
            }
            true
        },
        // Settings > Shortcuts and skips: in a video with highlights, volume down goes to the next one, up to the one before.
        volumeStep = if (volumeKeysOn && video.highlights.isNotEmpty() && !noteFocused && !searching) ({ dir ->
            val marks = video.highlights.map { it.startSec }
            PlayerRules.chapterStep(ps.value.positionSec, marks, dir, ahead = if (dir > 0) 1.0 else 0.5)?.let(::stepTo)
            true
        }) else null,
    )

    // The pills bar: in the reader, and under the transcript in upright full screen.
    val barShown = !headerHidden && !immersive && editingId == null && (!stage.full || stage.textBelow)
    StageTheme(stage) { Box(Modifier.fillMaxSize()) {
        ReaderStage(stage, app.player, Modifier.fillMaxSize(), turnToFull = !immersive, top = {
            Spacer(Modifier.height(if (immersive) 28.dp else if (stage.full) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()))
            val noPicture by remember { derivedStateOf { ps.value.noPicture } }
            LaunchedEffect(noPicture) { if (noPicture) snackbar.showSnackbar("This video has sound only.") }
            // Skip sponsors jumped over a part: say so, with Undo to play it.
            val skippedPart by app.player.skipped.collectAsState()
            LaunchedEffect(skippedPart) {
                val s = skippedPart ?: return@LaunchedEffect
                if (s.id != videoId || System.currentTimeMillis() - s.at > 5_000) { app.player.skipSeen(s); return@LaunchedEffect }
                val r = snackbar.showSnackbar(SponsorSkip.notice(s.part.kind), actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Short)
                if (r != androidx.compose.material3.SnackbarResult.ActionPerformed) { app.player.skipSeen(s); return@LaunchedEffect }
                app.player.undoSkip(s)
                // A learned intro played anyway: twice, and the channel's intros clearly changed, so it stops.
                if (s.part.kind == IntroLearn.KIND) {
                    val ch = video.meta.uploader
                    PlayerTricks.introUndone(scope, ch)?.let { rule ->
                        scope.undoNotice(snackbar, "Stopped skipping the intro on $ch") { PlayerTricks.restore(scope, rule.copy(undos = 0)) }
                    }
                }
            }
            // You jumped past the start of two videos from this channel to about the same place: offer to do it for you.
            val introOffer by PlayerTricks.offer.collectAsState()
            LaunchedEffect(introOffer) {
                val o = introOffer ?: return@LaunchedEffect
                if (!o.channel.equals(video.meta.uploader, ignoreCase = true)) return@LaunchedEffect
                val r = snackbar.showSnackbar("Skip the first ${IntroLearn.time(o.sec)} of ${o.channel} videos?", actionLabel = "Skip", duration = SnackbarDuration.Long)
                if (r == SnackbarResult.ActionPerformed) PlayerTricks.accept(scope, o) else PlayerTricks.dismiss(scope, o)
            }
            if (!immersive) ReaderHeader(
                title = video.meta.title, author = video.meta.author, thumb = video.meta.thumb, ps = ps, host = app.player,
                collapsed = collapsed, onExpand = { collapsed = false }, onBack = { if (stage.full) stage.back() else onBack() },
                searching = searching, onFind = { searching = !searching },
                pinned = pinned, onPin = { pinned = !pinned; if (pinned) collapsed = false },
                chapters = video.chapters,
                onJump = { noteJump(it); app.player.seekTo(it) },
                full = stage.full, onFull = { collapsed = false; stage.toggle() }, stage = stage,
                menuOpen = menu, onMenu = { menu = it },
                // ObsiTime: now and then what you track slides out of ⋮; while a video plays it may offer
                // "Track Watching/<channel>?" once. Nothing when ObsiTime is not on the phone.
                timeSuggest = if (playing) TimeClient.suggestion("Watching", video.meta.author.ifBlank { video.meta.title }, null) else null,
                peekBusy = searching || editingId != null,
                backTo = backTo,
                menuRing = analyze == AnalyzeState.Ready,
            ) {
                // Quick buttons you pick, then what is about the video, as a short list. The menu is the core's ActionMenu.
                val nav = LocalNav.current
                val watching = ps.value.videoOn
                val quick = listOf(
                    QuickAction("find", "Find", Icons.Rounded.Search, on = searching) { menu = false; searching = true },
                    QuickAction("follow", "Follow", Icons.Rounded.MyLocation, on = settings.autoScroll) { app.settings.update { it.copy(autoScroll = !it.autoScroll) } },
                    QuickAction("text", "Text only", Icons.Rounded.Fullscreen) { menu = false; if (stage.full) stage.leave(); immersive = true },
                    QuickAction(
                        "listen", if (watching) "Listen" else "Video", if (watching) Icons.Rounded.Headphones else Icons.Rounded.Videocam,
                        enabled = watching || !ps.value.noPicture,
                    ) { menu = false; app.player.setVideo(!watching) },
                    QuickAction("done", "Done", Icons.Rounded.TaskAlt, on = video.done) { app.toggleDone(videoId) },
                    QuickAction("like", if (rating == Rating.LIKE) "Liked" else "Like", likeIcon(rating == Rating.LIKE), on = rating == Rating.LIKE) { app.likes.toggleLike(video.meta) },
                    QuickAction("dislike", if (rating == Rating.DISLIKE) "Disliked" else "Dislike", dislikeIcon(rating == Rating.DISLIKE), on = rating == Rating.DISLIKE) { app.likes.toggleDislike(video.meta) },
                    QuickAction("note", "Note", Icons.Rounded.Sell) { menu = false; showActions = true },
                    QuickAction("about", "About", Icons.Outlined.Description) { menu = false; showAbout = true },
                    QuickAction("youtube", "YouTube", Icons.Rounded.OpenInNew) { menu = false; openInYouTube(ctx, videoId, ps.value.positionSec) },
                    QuickAction("channel", "Channel", Icons.Rounded.Person) { menu = false; nav.openChannelOfVideo(videoId) },
                    QuickAction("share", "Share", Icons.Outlined.Share) { menu = false; shareVideoLink(ctx, video.meta.title, videoId, ps.value.positionSec) },
                    QuickAction("copy", "Copy link", Icons.Rounded.ContentCopy) { menu = false; copyVideoLink(ctx, videoId, ps.value.positionSec) },
                    QuickAction("speed", "Speed", Icons.Rounded.Speed) { menu = false; showPlayback = true },
                    QuickAction("sleep", "Sleep", Icons.Rounded.Bedtime, on = app.player.sleepAt.value != 0L) { menu = false; showPlayback = true },
                    QuickAction("loop", "Loop", Icons.Rounded.Repeat, on = app.player.looping) { if (app.player.looping) app.player.loopOff() else app.player.setLoop(true) },
                    QuickAction("comments", "Comments", Icons.Rounded.ChatBubbleOutline) { menu = false; showComments = true },
                )
                ActionMenu(
                    quick, settings.quickButtons ?: listOf("find", "follow", "text", "listen"),
                    onPicked = { keys -> app.settings.update { it.copy(quickButtons = keys) } },
                    close = { menu = false },
                ) { _ ->
                val sleepAt by app.player.sleepAt.collectAsState()
                val loopWhole by app.player.loop.collectAsState()
                val loopPart by app.player.abLoop.collectAsState()
                val lists by app.playlists.all.collectAsState()
                val queued by app.queue.ids.collectAsState()
                val later = lists.firstOrNull { it.id == WATCH_LATER }?.videoIds?.contains(videoId) == true
                val dim = scheme.onSurfaceVariant
                @Composable fun Group() = MenuDivider()
                // Three groups, like a system menu: this video, watching it, leaving the app.
                MenuItem(
                    text = { Text("Mark as done") },
                    leadingIcon = { Icon(Icons.Rounded.TaskAlt, null) },
                    trailingIcon = { if (video.done) Icon(Icons.Rounded.Check, "On", tint = scheme.primary) },
                    onClick = { app.toggleDone(videoId) },
                )
                // Like and Dislike, like YouTube's: the thumb fills when it is on. They go to your YouTube account.
                // Picked as quick buttons, they sit at the top instead.
                val quickNow = settings.quickButtons ?: listOf("find", "follow", "text", "listen")
                if ("like" !in quickNow) MenuItem(
                    text = { Text(if (rating == Rating.LIKE) "Liked" else "Like") },
                    leadingIcon = { Icon(likeIcon(rating == Rating.LIKE), null, tint = if (rating == Rating.LIKE) scheme.primary else androidx.compose.material3.LocalContentColor.current) },
                    onClick = { app.likes.toggleLike(video.meta) },
                )
                if ("dislike" !in quickNow) MenuItem(
                    text = { Text(if (rating == Rating.DISLIKE) "Disliked" else "Dislike") },
                    leadingIcon = { Icon(dislikeIcon(rating == Rating.DISLIKE), null, tint = if (rating == Rating.DISLIKE) scheme.primary else androidx.compose.material3.LocalContentColor.current) },
                    onClick = { app.likes.toggleDislike(video.meta) },
                )
                ContextMenuItem(video.meta.id, video.highlights.any { it.text.isNotBlank() }) { menu = false }
                ColourGuideMenuItem { menu = false }
                // Watch later, the queue, playlists, tags and audio are all in this one sheet.
                MenuItem(
                    text = { Text("Save to a list") },
                    leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null) },
                    trailingIcon = { if (later || videoId in queued) Icon(Icons.Rounded.Check, "Saved", tint = scheme.primary) },
                    onClick = { menu = false; showActions = true },
                )
                // The video, its sound, clips, the transcript as a file, captions, a .obsi file: one sheet.
                MenuItem(
                    text = { Text("Save and share…") },
                    leadingIcon = { Icon(Icons.Rounded.IosShare, null) },
                    onClick = { menu = false; showExport = true },
                )
                // Deep analysis, one tap from ⋮ instead of inside Save and share. Its name says when it is ready.
                analyze?.let { st -> AnalyzeMenuItem(st, "tube:$videoId") { menu = false; showAnalyze = true } }
                Group()
                // Speed, sleep timer and loop live in one sheet, so they are one row here.
                MenuItem(
                    text = { Text("Speed and sleep timer") },
                    leadingIcon = { Icon(Icons.Rounded.Speed, null) },
                    trailingIcon = {
                        val bits = playbackSummary(ps.value.speed, sleepAt, loopWhole || loopPart != null)
                        if (bits.isNotEmpty()) Text(bits, color = scheme.primary)
                    },
                    onClick = { menu = false; showPlayback = true },
                )
                MenuItem(
                    text = { Text("About this video") },
                    leadingIcon = { Icon(Icons.Outlined.Description, null) },
                    onClick = { menu = false; showAbout = true },
                )
                MenuItem(
                    text = { Text("Comments") },
                    leadingIcon = { Icon(Icons.Rounded.ChatBubbleOutline, null) },
                    onClick = { menu = false; showComments = true },
                )
                // Only once you said yes to skipping this channel's intro: tap to stop, with Undo.
                val introBook by PlayerTricks.book.collectAsState()
                val channelName = video.meta.uploader
                IntroLearn.ruleFor(introBook, channelName)?.let { rule ->
                    MenuItem(
                        text = { Text("Skips the first ${IntroLearn.time(rule.sec)}") },
                        leadingIcon = { Icon(Icons.Rounded.SkipNext, null) },
                        trailingIcon = { Icon(Icons.Rounded.Check, "On", tint = scheme.primary) },
                        onClick = {
                            menu = false
                            PlayerTricks.remove(scope, channelName)
                            scope.undoNotice(snackbar, "Stopped skipping the intro on $channelName") { PlayerTricks.restore(scope, rule) }
                        },
                    )
                }
                // Only with a keyboard plugged in or paired.
                if (hasKeyboard()) MenuItem(
                    text = { Text("Keyboard shortcuts") },
                    leadingIcon = { Icon(Icons.Rounded.Keyboard, null) },
                    trailingIcon = { Text("?", color = dim) },
                    onClick = { menu = false; showKeys = true },
                )
                Group()
                MenuItem(
                    text = { Text("Go to ${video.meta.uploader.ifBlank { "the channel" }}", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Outlined.Person, null) },
                    onClick = { menu = false; nav.openChannelOfVideo(videoId) },
                )
                MenuItem(
                    text = { Text("Open in YouTube") },
                    leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) },
                    onClick = { menu = false; openInYouTube(ctx, videoId, ps.value.positionSec) },
                )
                MenuItem(
                    text = { Text("Share") },
                    leadingIcon = { Icon(Icons.Outlined.Share, null) },
                    onClick = { menu = false; shareVideoLink(ctx, video.meta.title, videoId, ps.value.positionSec) },
                )
                }
            }

        }, body = {
            if (searching && !immersive) {
                FindBar(
                    query = query,
                    count = matchCount,
                    at = matchAt,
                    onQuery = {
                        query = it
                        matchCount = tview?.search(it) ?: 0
                        matchAt = if (matchCount > 0) 0 else -1
                    },
                    onStep = { d -> tview?.goToMatch(matchAt + d)?.let { matchAt = it } },
                    onClose = { searching = false },
                )
            }

            playerError?.let { e ->
                if (!immersive) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(e, color = scheme.error, style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // A video YouTube plays only to signed-in people: sign in here, and it plays when you come back.
                        if (e.contains(NEEDS_SIGN_IN) && !account.signedIn) RowAction("Sign in", { app.account.openSignIn.value = true })
                        RowAction("Try again", { app.player.retry() })
                        RowAction("Open in YouTube", { openInYouTube(ctx, video.meta.id, ps.value.positionSec) })
                        // YouTube's bot check: pass it on YouTube's own page, then the video plays here.
                        if (e.contains(NEEDS_CHECK)) RowAction("Check with YouTube", { checking = true }, Modifier.sheetOrigin(checkOrigin))
                    }
                }
            }

            // The long transcript is laid out only after the screen has slid in. Doing both at once made it stutter.
            var settled by remember(videoId) { mutableStateOf(false) }
            LaunchedEffect(videoId) { delay(380); settled = true }
            val fade by androidx.compose.animation.core.animateFloatAsState(if (settled) 1f else 0f, androidx.compose.animation.core.tween(220), label = "transcriptFade")
            // The text stops above the phone's own buttons, so nothing is read through them.
            Box(Modifier.weight(1f).fillMaxWidth().then(if (barsOff || editingId != null) Modifier else Modifier.navigationBarsPadding()).clipToBounds().graphicsLayer { alpha = fade }) {
                val d = doc
                if (d != null && settled) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { c ->
                            TranscriptView(c).also { tv ->
                                tview = tv
                            }
                        },
                        update = { tv ->
                            tv.onSeek = { sec -> seek(sec) }
                            tv.playable = true
                            // A stray tap must not lose your place. Hold a word and pick Play here instead.
                            tv.tapPlays = settings.tapWordToPlay
                            // Only your own finger folds the player and hides the bar. Follow-along scrolling leaves them alone.
                            tv.onUserScroll = { dy, atTop ->
                                if (dy > 6) headerHidden = true else if (dy < -6) headerHidden = false
                                if (atTop) { collapsed = false; pulled[0] = 0 }
                                else if (dy > 0 && !pinned) { pulled[0] += dy; if (pulled[0] > foldAfter) collapsed = true }
                                else pulled[0] = 0
                            }
                            tv.currentColor = settings.highlightColor
                            tv.onAway = { away = it && settings.autoScroll }
                            // The bottom bar sits over the text. A spoken word behind it is out of sight, so Back to now shows.
                            tv.bottomCover = if (barShown) (76 * tv.resources.displayMetrics.density).toInt() else 0
                            tv.onTapWord = { w ->
                                val h = Highlights.at(video.highlights, w)
                                when {
                                    // Tapping a highlight opens it with handles on its ends, ready to drag.
                                    h != null -> { editingId = h.id; tv.startResize(h.id, h.w0..h.w1); true }
                                    // A tap beside it puts it away.
                                    editingId != null -> { editingId = null; true }
                                    // In full screen a stray tap must not jump the audio.
                                    else -> immersive
                                }
                            }
                            textTools.attach(tv) { q -> searching = true; query = q; matchCount = tv.search(q); matchAt = if (matchCount > 0) 0 else -1 }
                            tv.onPaint = { a, b, color ->
                                val next = Highlights.apply(video.highlights, d.words, { x, y -> TranscriptTurns.text(d, x, y, speakers) }, a, b, color, settings.highlightStyle)
                                app.library.edit(videoId) { it.copy(highlights = next) }
                                app.settings.update { s -> s.copy(highlightColor = color) }
                                // open the note bar on the highlight that was just made, with handles on it
                                val made = next.firstOrNull { it.w0 == minOf(a, b) && it.w1 == maxOf(a, b) }
                                editingId = made?.id
                                justMade = made?.id
                                if (made != null) tv.post { tv.startResize(made.id, made.w0..made.w1) }
                            }
                            tv.onResize = { id, a, b ->
                                app.library.edit(videoId) { it.copy(highlights = Highlights.resize(it.highlights, d.words, { x, y -> TranscriptTurns.text(d, x, y, speakers) }, id, a, b)) }
                            }
                            tv.onErase = { a, b ->
                                app.library.edit(videoId) { it.copy(highlights = Highlights.erase(it.highlights, d.words, d::plainText, a, b)) }
                            }
                            tv.onEditWords = { a, b, t -> fixing = Triple(a, b, t) }
                            tv.bind(d, style)
                            tv.onSpeakerHold = { t -> namingTurn = t }
                            tv.speakerNames = speakers
                            colors?.let { tv.applyHighlights(it, runs.orEmpty()) }
                            noted?.let { tv.applyNotes(it) }
                            tv.applySources(sourceRuns)
                            tv.applySourceTags(sourceTags)
                            tv.onSourceTap = { id ->
                                val src = video.highlights.firstOrNull { it.id == id }?.source
                                if (src != null) { SourceFinder.open(ctx, src); true } else false
                            }
                            // One item on the hold menu: the full video of these words, or a look for it.
                            tv.fullVideoLabel = { a, _ ->
                                val t = d.words.getOrNull(a)?.start
                                val seg = t?.let { SourceMapper.segmentAt(videoId, it) }
                                when {
                                    seg?.status == ClipOrigin.CONFIRMED -> "Full video"
                                    seg != null -> "Full video (close match)"
                                    sourceClip?.clipLike == true -> "Find full video"
                                    else -> null
                                }
                            }
                            tv.onFullVideo = { a, b ->
                                d.words.getOrNull(a)?.start?.let { t ->
                                    val seg = SourceMapper.segmentAt(videoId, t)
                                    if (seg != null) SourceMapper.open(ctx, seg, videoId, t) else findingFull = t to d.plainText(a, b).trim()
                                }
                            }
                            tv.setActive(androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { activeWord })
                        },
                    )
                } else if (status == Status.Failed) {
                    SongNotes(video, failure, now = { ps.value.positionSec }, onSeek = { seek(it) }, onRetry = { retry++ }, offline = offline)
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                }
            }
            // Hold a speaker mark: name that voice, for every turn it takes.
            doc?.let { d ->
                if (namingTurn >= 0) SpeakerNamePick(
                    videoId, d, namingTurn, video.meta.author, video.meta.uploader, video.meta.title, video.meta.description,
                    onDismiss = { namingTurn = -1 },
                )
            }
            // Find full video, tapped on a passage whose full video is not known yet.
            val ff = findingFull
            if (ff != null && sourceClip != null) FullVideoSheet(sourceClip, ff.first, ff.second, onDismiss = { findingFull = null })
            // Note bar for the highlight just made, or the one that was tapped.
            val editing = video.highlights.firstOrNull { it.id == editingId }
            // Tags and links come from the vault you save to.
            val noteVault = settings.linkedVault(settings.vault) ?: settings.vaultFolders.keys.firstOrNull()
            val tagPool = remember(editingId, noteVault) {
                app.library.list().flatMap { v -> v.highlights.flatMap { it.tags } }
                    .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } +
                    (noteVault?.let { app.vaults.indexes.value[it]?.tags?.keys }.orEmpty())
            }
            AnimatedVisibility(
                visible = editing != null,
                enter = androidx.compose.animation.expandVertically(spring(1f, 500f)) + fadeIn(),
                exit = androidx.compose.animation.shrinkVertically(spring(1f, 500f)) + fadeOut(),
            ) {
                var last by remember { mutableStateOf(editing) }
                if (editing != null) last = editing
                last?.let { h ->
                    HighlightNoteBar(
                        itemId = videoId,
                        h = h,
                        focusNow = settings.noteAfterHighlight && h.id == justMade && h.note.isBlank(),
                        onNote = { text -> app.library.edit(videoId) { v -> v.copy(highlights = v.highlights.map { if (it.id == h.id) it.copy(note = text) else it }) } },
                        tags = h.tags,
                        onTags = { t -> app.library.edit(videoId) { v -> v.copy(highlights = v.highlights.map { if (it.id == h.id) it.copy(tags = t) else it }) } },
                        vault = noteVault,
                        suggestTags = tagPool,
                        onTyping = { noteFocused = it },
                        onColor = { c ->
                            app.library.edit(videoId) { v -> v.copy(highlights = v.highlights.map { if (it.id == h.id) it.copy(color = c) else it }) }
                            app.settings.update { it.copy(highlightColor = c) } // the next highlight starts with this colour
                        },
                        onStyle = { st ->
                            app.library.edit(videoId) { v -> v.copy(highlights = v.highlights.map { if (it.id == h.id) it.copy(style = st) else it }) }
                            app.settings.update { it.copy(highlightStyle = st) }
                        },
                        onDelete = {
                            editingId = null
                            app.library.edit(videoId) { v -> v.copy(highlights = v.highlights.filterNot { it.id == h.id }) }
                            scope.undoNotice(snackbar, "Highlight deleted") {
                                app.library.edit(videoId) { v -> if (v.highlights.any { it.id == h.id }) v else v.copy(highlights = v.highlights + h) }
                            }
                        },
                        onPlay = { seek(h.startSec) },
                        onClose = { editingId = null },
                        reviews = app.reviews,
                        emptyLabel = "Note at ${YouTube.formatTime(h.startSec)}",
                    )
                }
            }
        })

        // Bottom bar: only what you need while reading. It slides away when you scroll down
        // and comes back when you scroll up. The chapter you are in is its middle button.
        AnimatedVisibility(
            visible = barShown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.slideInVertically(spring(1f, 500f)) { it },
            exit = androidx.compose.animation.slideOutVertically(spring(1f, 500f)) { it },
        ) {
            Surface(modifier = Modifier.fillMaxWidth(), color = scheme.surfaceContainer) {
                Row(
                    Modifier.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Swipe a pill sideways to step: left for the next highlight or chapter, right for the one before.
                    // Back works like a music player's: a few seconds in, it goes to the start of this one first.
                    fun jumpTo(sec: Double) {
                        seek(sec)
                        doc?.let { d -> d.wordAtTime(sec).takeIf { it >= 0 }?.let { tview?.scrollToWord(it) } }
                    }
                    val now = { ps.value.positionSec }
                    val marks = video.highlights.map { it.startSec }
                    BarPill(
                        Icons.Rounded.BorderColor, if (video.highlights.isNotEmpty()) "${video.highlights.size}" else null, "Highlights", { showHighlights = true }, tint = scheme.tertiary,
                        modifier = if (marks.isEmpty()) Modifier else Modifier.swipeStep(
                            back = StepAction("Previous highlight") { PlayerRules.chapterStep(now(), marks, -1)?.let(::jumpTo) },
                            next = StepAction("Next highlight") { PlayerRules.chapterStep(now(), marks, 1, ahead = 1.0)?.let(::jumpTo) },
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    val chapter = video.chapters.getOrNull(activeChapter)
                    val starts = video.chapters.map { it.start }
                    if (video.chapters.isNotEmpty()) BarPill(
                        Icons.Rounded.FormatListBulleted, chapter?.title ?: "Chapters", "Chapters", { showChapters = true },
                        Modifier.weight(1f, fill = false).swipeStep(
                            back = StepAction("Previous chapter") { PlayerRules.chapterStep(now(), starts, -1)?.let(::jumpTo) },
                            next = StepAction("Next chapter") { PlayerRules.chapterStep(now(), starts, 1)?.let(::jumpTo) },
                        ),
                    )
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    // The loud button means one thing: you marked something that is not in Obsidian yet.
                    val clipped = video.clippedAt > 0
                    val unsaved = video.highlights.count { it.createdAt > video.clippedAt }
                    val label = when { !clipped -> "Clip"; unsaved > 0 -> "Clip $unsaved new"; else -> "Clipped" }
                    val icon = if (clipped && unsaved == 0) Icons.Rounded.Check else Icons.Rounded.Upload
                    BarPill(icon, label, null, { showSave = true }, main = unsaved > 0)
                }
            }
        }


        // The only control left in full screen. It is faint, so it does not pull the eye from the text.
        AnimatedVisibility(
            visible = immersive,
            modifier = Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.displayCutout).padding(top = 6.dp, end = 6.dp),
            enter = fadeIn(), exit = fadeOut(),
        ) {
            // Text only has no play button or time, so the way back is a quiet text button beside this one.
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackToReadout(
                    backTo, style = MaterialTheme.typography.labelLarge, alignment = Alignment.CenterEnd,
                    padding = PaddingValues(horizontal = 8.dp),
                ) {}
                IconButton(onClick = { immersive = false }) {
                    Icon(Icons.Rounded.FullscreenExit, "Leave full screen", tint = scheme.onSurface.copy(alpha = 0.35f))
                }
            }
        }

        TextToolsSheets(textTools, video.meta.title, videoId, onOpenUrl = { openInBrowser(ctx, it) })
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 72.dp),
        ) { ObsiSnackbar(it) }
    } }

    // A highlight picked in search: show the place it came from.
    val pending by app.pendingSeek.collectAsState()
    LaunchedEffect(pending, videoId, doc, tview, status) {
        val p = pending ?: return@LaunchedEffect
        if (p.first != videoId) return@LaunchedEffect
        val d = doc
        val tv = tview
        // Still reading the transcript: wait for it, or the place is lost.
        if (status == Status.Loading || (transcript != null && (d == null || tv == null))) return@LaunchedEffect
        settleText()
        d?.wordAtTime(p.second)?.takeIf { it >= 0 }?.let { tv?.scrollToWord(it) }
        app.pendingSeek.value = null
    }
    // Coming back to a video: the page opens where you are, not at the first line.
    var placed by remember(videoId) { mutableStateOf(false) }
    LaunchedEffect(videoId, doc, tview) {
        val d = doc ?: return@LaunchedEffect
        val tv = tview ?: return@LaunchedEffect
        if (placed) return@LaunchedEffect
        placed = true
        if (app.pendingSeek.value?.first == videoId) return@LaunchedEffect
        settleText()
        // Opened cold (the Continue shortcut, a widget, the notification): the player may not have this video yet,
        // and its position then is 0 or another video's. The place it was told to start at is where you are.
        val now = app.player.state.value
        val at = if (now.videoId == videoId && now.positionSec > 0) now.positionSec else video.resumeSec
        d.wordAtTime(at).takeIf { it > 0 }?.let { tv.scrollToWord(it) }
    }

    if (showSave) {
        SaveSheet(
            video = video,
            lines = remember(transcript, settings.lineLength, video.chapters) {
                transcript?.let { YouTube.toLines(it.cues, settings.lineLength, video.chapters) }.orEmpty()
            },
            onDismiss = { showSave = false },
            onDone = { message, _ ->
                showSave = false
                scope.launch { snackbar.showSnackbar(message) }
            },
        )
    }
    if (showHighlights) {
        HighlightsSheet(
            video = video,
            onDismiss = { showHighlights = false },
            onJump = { h ->
                showHighlights = false
                seek(h.startSec)
                doc?.let { d -> d.wordAtTime(h.startSec).takeIf { it >= 0 }?.let { tview?.scrollToWord(it) } }
            },
        )
    }
    if (showChapters) {
        val sheet = rememberModalBottomSheetState()
        SmoothSheet(onDismissRequest = { showChapters = false }, sheetState = sheet) {
            Column(Modifier.padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
                SheetHeader("Chapters", if (video.chapters.size == 1) "1 chapter" else "${video.chapters.size} chapters")
                video.chapters.forEachIndexed { i, c ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            showChapters = false
                            seek(c.start)
                            doc?.let { d -> d.wordAtTime(c.start).takeIf { it >= 0 }?.let { tview?.scrollToWord(it) } }
                        }.padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            YouTube.formatTime(c.start),
                            Modifier.width(64.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (i == activeChapter) scheme.primary else scheme.onSurfaceVariant,
                        )
                        Text(c.title, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
    if (showActions) VideoActionsSheet(videoId, onDismiss = { showActions = false })
    if (showExport) VideoExportSheet(video, onDismiss = { showExport = false }, transcript = transcript,
        atSec = if (ps.value.videoId == videoId) ps.value.positionSec else video.positionSec)
    if (showAnalyze) VideoAnalyzeSheet(video, transcript, onDismiss = { showAnalyze = false })
    if (showPlayback) PlaybackSheet(app.player, onDismiss = { showPlayback = false })
    if (showKeys) ShortcutsSheet(onDismiss = { showKeys = false })
    fixing?.let { (a, b, words) ->
        EditWordsDialog(words, onDismiss = { fixing = null }, onSave = { new ->
            fixing = null
            val tr = transcript ?: return@EditWordsDialog
            val (cues, delta) = Transcripts.replaceWords(tr.cues, a, b, new)
            val fixed = tr.copy(cues = cues)
            app.library.saveTranscript(videoId, fixed)
            transcript = fixed
            // Highlights count words, so the ones after the fix move by the words added or taken out.
            if (delta != 0) app.library.edit(videoId) { v ->
                v.copy(highlights = v.highlights.map { h ->
                    when {
                        h.w0 < 0 -> h
                        h.w0 > b -> h.copy(w0 = h.w0 + delta, w1 = h.w1 + delta)
                        h.w1 >= a -> h.copy(w1 = (h.w1 + delta).coerceAtLeast(h.w0))
                        else -> h
                    }
                })
            }
        })
    }
    if (showComments) CommentsSheet(videoId, ps.value.durationSec, onSeek = { sec ->
        seek(sec)
        doc?.let { d -> d.wordAtTime(sec).takeIf { it >= 0 }?.let { tview?.scrollToWord(it) } }
    }, onDismiss = { showComments = false })
    if (showAbout) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        SmoothSheet(onDismissRequest = { showAbout = false }, sheetState = sheet) {
            SheetHeader("About")
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(video.meta.title, style = MaterialTheme.typography.titleLarge)
                AuthorLines(video)
                Template.formatDate(video.meta.published, "D MMM, YYYY")?.takeIf { it.isNotBlank() }?.let { d ->
                    val up = Template.formatDate(video.meta.uploaded, "D MMM, YYYY").orEmpty()
                    Text(
                        if (up.isNotBlank() && up != d) "$d  ·  uploaded $up" else d,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary,
                    )
                }
                Text(video.meta.description.trim(), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
    }
}

private fun Color.luminanceApprox(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

/** The video's link, starting at [atSec] when it is past the first few seconds. */
internal fun youTubeLink(id: String, atSec: Double = 0.0): String =
    "https://www.youtube.com/watch?v=$id" + if (atSec >= 5) "&t=${atSec.toInt()}s" else ""

/** Opens the video in the YouTube app at [atSec], or in the browser when the app is not there. */
internal fun openInYouTube(ctx: android.content.Context, id: String, atSec: Double = 0.0) {
    val uri = Uri.parse(youTubeLink(id, atSec))
    val inApp = Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.youtube").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val web = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(inApp) }.onFailure { runCatching { ctx.startActivity(web) } }
}

/** Sends the video's link, at [atSec], to the app you pick. */
internal fun shareVideoLink(ctx: android.content.Context, title: String, id: String, atSec: Double = 0.0) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, youTubeLink(id, atSec))
    runCatching { ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

// ---------- highlights sheet ----------

@Composable
private fun HighlightsSheet(video: SavedVideo, onDismiss: () -> Unit, onJump: (Highlight) -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val snackbar = remember { SnackbarHostState() }
    var find by remember { mutableStateOf("") }
    val ordered = remember(video.highlights, find) { video.highlights.sortedBy { it.startSec }.filter { matchesQuery(find, it.text, it.note, it.tags.joinToString(" ")) } }
    fun change(h: Highlight, block: (Highlight) -> Highlight) =
        app.library.edit(video.meta.id) { v -> v.copy(highlights = v.highlights.map { if (it.id == h.id) block(it) else it }) }
    SmoothSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Box {
            Column(Modifier.padding(bottom = 24.dp)) {
                SheetHeader(if (video.highlights.isEmpty()) "No highlights yet" else if (video.highlights.size == 1) "1 highlight" else "${video.highlights.size} highlights")
                if (video.highlights.isEmpty()) {
                    Text(
                        "Hold a word in the transcript. Drag the handles to take more, then pick a colour.",
                        Modifier.padding(horizontal = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // A long list is hard to scan. The box finds a word in what you highlighted or wrote.
                if (video.highlights.size >= 5) SearchField(find, { find = it }, "Search these highlights")
                if (find.isNotBlank() && ordered.isEmpty()) Text(
                    "No highlight matches \"$find\".", Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    itemsIndexed(ordered, key = { _, h -> h.id }) { _, h ->
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                                .clip(MaterialTheme.shapes.large)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RowAction(YouTube.formatTime(h.startSec), { onJump(h) }, Modifier.padding(end = 0.dp))
                                Spacer(Modifier.weight(1f))
                                ColorDots(h.color) { i -> change(h) { it.copy(color = i) } }
                                IconButton(onClick = {
                                    app.library.edit(video.meta.id) { v -> v.copy(highlights = v.highlights.filterNot { it.id == h.id }) }
                                    scope.undoNotice(snackbar, "Highlight deleted") {
                                        app.library.edit(video.meta.id) { v -> if (v.highlights.any { it.id == h.id }) v else v.copy(highlights = v.highlights + h) }
                                    }
                                }) { Icon(Icons.Rounded.Close, "Remove highlight") }
                            }
                            if (h.text.isNotBlank()) Text(h.text, style = MaterialTheme.typography.bodyMedium)
                            var note by remember(h.id) { mutableStateOf(h.note) }
                            // A note being typed is written a moment after the last pause, once, not at each pause.
                            SaveWhenIdle(note, h.note) { n -> app.library.editSoon(video.meta.id) { v -> v.copy(highlights = v.highlights.map { if (it.id == h.id) it.copy(note = n) else it }) } }
                            ObsiField(note, { note = it }, label = "Note", placeholder = "Add a note", singleLine = false)
                            if (h.tags.isNotEmpty()) Text(
                                h.tags.joinToString(" ") { "#$it" }, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) { ObsiSnackbar(it) }
        }
    }
}

/** The text view lays its words out a frame or two after it gets them. Before that it has no line positions. */
private suspend fun settleText() = repeat(3) { androidx.compose.runtime.withFrameNanos { } }

/** Saves typed text shortly after typing stops, and once more when the box goes away. */
@Composable
internal fun SaveWhenIdle(text: String, saved: String, onSave: (String) -> Unit) {
    LaunchedEffect(text) { if (text != saved) { delay(450); onSave(text) } }
    val latest by androidx.compose.runtime.rememberUpdatedState(text)
    val stored by androidx.compose.runtime.rememberUpdatedState(saved)
    val save by androidx.compose.runtime.rememberUpdatedState(onSave)
    DisposableEffect(Unit) { onDispose { if (latest != stored) save(latest) } }
}

/** Search box for the transcript in front of you. Shows how many matches and steps between them. */
@Composable
private fun FindBar(query: String, count: Int, at: Int, onQuery: (String) -> Unit, onStep: (Int) -> Unit, onClose: () -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchField(query, onQuery, "Find in this video", Modifier.weight(1f).focusRequester(focus))
        Text(
            if (query.trim().length < 2) "" else if (count == 0) "None" else "${at + 1}/$count",
            Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(onClick = { onStep(-1) }, enabled = count > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Previous match") }
        IconButton(onClick = { onStep(1) }, enabled = count > 0) { Icon(Icons.Rounded.KeyboardArrowDown, "Next match") }
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close search") }
    }
}


/**
 * One button in the reader's bottom bar: a quiet pill with an icon and a short word. [main] makes it
 * the loud one (inverse colours), for the one thing that needs you: highlights not saved yet.
 */
@Composable
private fun BarPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String?,
    description: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    main: Boolean = false,
    tint: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, modifier = modifier.heightIn(min = 44.dp), shape = androidx.compose.foundation.shape.CircleShape,
        color = if (main) scheme.onSurface else scheme.surfaceContainerHighest,
        contentColor = if (main) scheme.surface else scheme.onSurface,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, description, Modifier.size(20.dp), tint = if (main || tint == androidx.compose.ui.graphics.Color.Unspecified) androidx.compose.material3.LocalContentColor.current else tint)
            if (text != null) {
                Spacer(Modifier.width(8.dp))
                Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
