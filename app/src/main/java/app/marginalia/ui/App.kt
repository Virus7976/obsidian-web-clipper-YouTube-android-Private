package app.marginalia.ui

import app.obsi.core.ui.PrivateMovies
import app.obsi.core.movie.Movies as ObsiMovies
import app.obsi.core.movie.MovieMarker
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.Icons
import app.obsi.core.widget.WidgetActions
import app.obsi.core.nfc.NfcScreens
import app.obsi.core.lock.PrivateUi

import app.obsi.core.ui.WhatsNewAfterUpdate
import app.obsi.core.ui.ObsiOnLeave
import app.obsi.core.ui.Onboarding as ObsiOnboarding
import app.obsi.core.ui.OnboardingScreen as ObsiOnboardingScreen

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import app.marginalia.data.PlayerTricks
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import app.marginalia.MarginaliaApp
import app.marginalia.data.ChannelSource
import app.marginalia.data.YouTube
import kotlinx.coroutines.launch

val LocalApp = staticCompositionLocalOf<MarginaliaApp> { error("MarginaliaApp not provided") }

/** Ways to move around that any screen can use. */
class Nav(
    val openVideo: (String) -> Unit,
    val openChannel: (String) -> Unit,
    val openChannelOfVideo: (String) -> Unit,
    /** Opens a YouTube playlist by its list id, to look at before saving it. */
    val openPlaylist: (String) -> Unit = {},
    val openReview: () -> Unit = {},
    val openHighlights: () -> Unit = {},
    val openStats: () -> Unit = {},
    /** Movies you marked quotes in, and the sheet that starts one. */
    val openMovies: () -> Unit = {},
    val openMovie: (String) -> Unit = {},
    val startMovie: () -> Unit = {},
    /** Every liked video, here and on YouTube. */
    val openLiked: () -> Unit = {},
    /** Settings › YouTube account. [signIn] opens YouTube's sign-in page at once, and comes back after. */
    val openAccount: (signIn: Boolean) -> Unit = {},
)

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav not provided") }

sealed interface Screen {
    data object Home : Screen
    /** The first-run walk-through. */
    data object Welcome : Screen
    data class Reader(val id: String) : Screen
    data class Channel(val url: String) : Screen
    data class YtList(val id: String) : Screen
    data object Settings : Screen
    data object Review : Screen
    data object Highlights : Screen
    data object Stats : Screen
    data class Template(val id: String) : Screen
    data object Movies : Screen
    data object SavedAudio : Screen
    data object PlayerTricks : Screen
    data class Movie(val id: String) : Screen
    data object MovieSettings : Screen
    /** Settings › YouTube account; [signIn] goes straight to YouTube's sign-in page. */
    data class Account(val signIn: Boolean = false) : Screen
    data object Liked : Screen
}

@Composable
fun AppRoot(app: MarginaliaApp, incomingLink: String?, onLinkConsumed: () -> Unit) {
    val settings by app.settings.state.collectAsState()
    MarginaliaTheme(settings) {
        CompositionLocalProvider(LocalApp provides app) {
            // After an update: what changed, one time.
            WhatsNewAfterUpdate()
            ObsiOnLeave()
            // Kept when Android ends the app in the background, so coming back opens the same screen.
            val stack = androidx.compose.runtime.saveable.rememberSaveable(saver = ScreenStackSaver) {
                mutableStateListOf<Screen>(Screen.Home).also { if (ObsiOnboarding.needed(app.settings.value)) it.add(Screen.Welcome) }
            }
            // Home stays underneath. A second Back in the same frame must not take it away too.
            fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
            BackHandler(enabled = stack.size > 1 && stack.last() != Screen.Welcome) { pop() }
            // Each screen keeps its place while another one is on top: open tab, scroll, search box.
            val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            fun toast(text: String) = android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).show()

            // The reader on top is replaced by the next video, so Back still goes home.
            fun pushReader(id: String) {
                val top = stack.last()
                if (top is Screen.Reader) { if (top.id != id) stack[stack.lastIndex] = Screen.Reader(id) }
                else stack.add(Screen.Reader(id))
            }
            fun pushChannel(url: String) {
                val top = stack.last()
                if (!(top is Screen.Channel && top.url == url)) stack.add(Screen.Channel(url))
            }
            var startingMovie by remember { androidx.compose.runtime.mutableStateOf(false) }
            fun pushMovie(id: String) {
                val top = stack.last()
                if (top is Screen.Movie) { if (top.id != id) stack[stack.lastIndex] = Screen.Movie(id) } else stack.add(Screen.Movie(id))
            }
            val nav = remember {
                Nav(
                    openVideo = { id ->
                        if (app.library.get(id) != null) pushReader(id)
                        else scope.launch {
                            toast("Opening…")
                            // Held, not saved: it goes to the library once you watch a minute or highlight it,
                            // and leaves when the player moves off it unused.
                            if (app.holdForQueue(id)) pushReader(id) else toast("Could not load that video.")
                        }
                    },
                    openChannel = { url -> pushChannel(url) },
                    openPlaylist = { id -> if (stack.last() != Screen.YtList(id)) stack.add(Screen.YtList(id)) },
                    openReview = { if (stack.last() != Screen.Review) stack.add(Screen.Review) },
                    openHighlights = { if (stack.last() != Screen.Highlights) stack.add(Screen.Highlights) },
                    openStats = { if (stack.last() != Screen.Stats) stack.add(Screen.Stats) },
                    openMovies = { if (stack.last() != Screen.Movies) stack.add(Screen.Movies) },
                    startMovie = { startingMovie = true },
                    openMovie = { pushMovie(it) },
                    openLiked = { if (stack.last() != Screen.Liked) stack.add(Screen.Liked) },
                    openAccount = { signIn -> if (stack.last() !is Screen.Account) stack.add(Screen.Account(signIn)) },
                    openChannelOfVideo = { id ->
                        scope.launch {
                            val url = runCatching { ChannelSource.channelOfVideo(app.youtube, id) }.getOrNull()
                            if (url == null) toast("Could not find the channel.") else pushChannel(url)
                        }
                    },
                )
            }

            // A link from the YouTube app. It is handled here, not on the home screen, so it works
            // whatever screen is open. A video goes straight to the reader.
            var addLink by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
            androidx.compose.runtime.LaunchedEffect(incomingLink) {
                val link = incomingLink ?: return@LaunchedEffect
                onLinkConsumed()
                val id = YouTube.extractId(link)
                when {
                    id != null -> nav.openVideo(id)
                    ChannelSource.isChannelLink(link) -> nav.openChannel(link)
                    else -> { while (stack.size > 1) stack.removeAt(stack.lastIndex); addLink = link }
                }
            }
            // A video another Obsi app asked to open.
            val openItem by app.openItem.collectAsState()
            androidx.compose.runtime.LaunchedEffect(openItem) {
                val (id, at) = openItem ?: return@LaunchedEffect
                app.openItem.value = null
                if (at >= 0) app.pendingSeek.value = id to at
                // A note link to the video already playing: the reader is already up, so jump there now.
                if (at >= 0 && app.player.state.value.videoId == id) app.player.seekTo(at)
                nav.openVideo(id)
            }
            // A video or channel tapped in Settings › Private.
            val privateAsk by PrivateUi.opening.collectAsState()
            androidx.compose.runtime.LaunchedEffect(privateAsk) {
                val p = privateAsk ?: return@LaunchedEffect
                PrivateUi.opening.value = null
                when (p.kind) {
                    "channel" -> nav.openChannel(p.id)
                    // A film: the Movies screen opens it.
                    PrivateMovies.KIND -> { PrivateMovies.openFilm.value = p.id; nav.openMovies() }
                    else -> nav.openVideo(p.id)
                }
            }
            // The movie notification or the Mark quote tile asked for a movie, or for the start sheet.
            val movieAsk by ObsiMovies.openRequest.collectAsState()
            androidx.compose.runtime.LaunchedEffect(movieAsk) {
                val id = movieAsk ?: return@LaunchedEffect
                ObsiMovies.openRequest.value = null
                if (id == ObsiMovies.NEW) startingMovie = true
                // From the "a movie is playing" notification: the movie you watch, or pick which movie this is.
                else if (id == ObsiMovies.FOLLOW) { val m = ObsiMovies.store(app).active; if (m != null) pushMovie(m.id) else startingMovie = true }
                else if (ObsiMovies.store(app).get(id) != null) pushMovie(id)
            }
            if (startingMovie) MovieStartSheet(onDismiss = { startingMovie = false }, onStarted = { id -> startingMovie = false; pushMovie(id) })
            // The Continue widget's Add or Search: Home opens the sheet, so go back to Home first.
            val widgetAsk by WidgetActions.asked.collectAsState()
            androidx.compose.runtime.LaunchedEffect(widgetAsk) {
                if (widgetAsk != null) while (stack.size > 1 && stack.last() != Screen.Welcome) stack.removeAt(stack.lastIndex)
            }
            // A Sign in button anywhere (a notice, the player, the Liked list) opens YouTube's sign-in page over
            // the screen it came from, and goes back to it after.
            val wantSignIn by app.account.openSignIn.collectAsState()
            androidx.compose.runtime.LaunchedEffect(wantSignIn) {
                if (wantSignIn) { app.account.openSignIn.value = false; nav.openAccount(true) }
            }
            CompositionLocalProvider(LocalNav provides nav) {
            // The daily reminder opens Review.
            val wantReview by app.openReview.collectAsState()
            androidx.compose.runtime.LaunchedEffect(wantReview) {
                if (wantReview) { app.openReview.value = false; nav.openReview() }
            }
            // An NFC tag asked for one of ObsiTube's screens.
            val nfcAsk by NfcScreens.ask.collectAsState()
            androidx.compose.runtime.LaunchedEffect(nfcAsk) {
                val k = nfcAsk ?: return@LaunchedEffect
                NfcScreens.ask.value = null
                when (k) {
                    "liked" -> nav.openLiked()
                    "movies" -> nav.openMovies()
                    "highlights" -> nav.openHighlights()
                    "stats" -> nav.openStats()
                    "review" -> nav.openReview()
                }
            }
            // The media notification opens the video that is playing.
            val wantPlaying by app.openNowPlaying.collectAsState()
            androidx.compose.runtime.LaunchedEffect(wantPlaying) {
                if (wantPlaying) { app.openNowPlaying.value = false; app.player.state.value.videoId?.let(nav.openVideo) }
            }
            // When the queue starts the next video, the open reader follows it.
            androidx.compose.runtime.LaunchedEffect(Unit) {
                app.queueMoved.collect { moved ->
                    val (from, to) = moved ?: return@collect
                    if ((stack.last() as? Screen.Reader)?.id == from) stack[stack.lastIndex] = Screen.Reader(to)
                }
            }
            val spring = LocalSpring.current

            // Self-healing: when a new release is found (for example a playback fix), say so right away.
            UpdatePopUp()

            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                AnimatedContent(
                    targetState = stack.last(),
                    // Like an iPhone: a new screen slides in over the old one from the right edge, and the old one
                    // drifts a little to the left under it. Back is the same in reverse. Nothing scales and nothing
                    // fades out from under you, so the page you are looking at stays solid the whole way.
                    transitionSpec = {
                        val deeper = depth(targetState) >= depth(initialState)
                        val move = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(380, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.9f, 0.1f, 1f))
                        if (deeper) {
                            (slideInHorizontally(move) { it } togetherWith slideOutHorizontally(move) { -it / 4 })
                                .apply { targetContentZIndex = 1f }
                        } else {
                            (slideInHorizontally(move) { -it / 4 } togetherWith slideOutHorizontally(move) { it })
                                .apply { targetContentZIndex = -1f }
                        }
                    },
                    label = "screens",
                ) { screen ->
                    // Each screen is solid, so the one underneath never shows through while they slide.
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    saved.SaveableStateProvider(screen.toString()) {
                    when (screen) {
                        Screen.Welcome -> ObsiOnboardingScreen(pitch = "Watch YouTube with the transcript under the video. Highlight what is said, and save it to your Obsidian vault.", steps = emptyList(), onDone = { stack.remove(Screen.Welcome) })
                        Screen.Home -> HomeScreen(
                            incoming = addLink,
                            onConsumed = { addLink = null },
                            onOpen = nav.openVideo,
                            onSettings = { stack.add(Screen.Settings) },
                        )
                        // The reader also goes back by itself when its video is removed, so it checks that it is on top.
                        is Screen.Reader -> ReaderScreen(screen.id, onBack = { if (stack.last() == screen) pop() })
                        is Screen.Channel -> ChannelScreen(screen.url, onBack = { pop() })
                        is Screen.YtList -> YtPlaylistScreen(screen.id, onBack = { pop() })
                        Screen.Settings -> { val account by app.account.state.collectAsState(); val savedAudio by app.audio.saved.collectAsState()
                            // Each row says what it is set to, like Playback.
                            val sentence by PlayerTricks.sentenceResume.collectAsState()
                            val volume by PlayerTricks.volumeKeys.collectAsState()
                            val intros by PlayerTricks.book.collectAsState()
                            val tricksOn = listOf(sentence, volume).count { it }
                            val tricksValue = RowLines.join(
                                if (tricksOn > 0) "$tricksOn on" else "Off",
                                intros.rules.size.takeIf { it > 0 }?.let { if (it == 1) "1 skip" else "$it skips" },
                            )
                            val settingsCtx = androidx.compose.ui.platform.LocalContext.current
                            val moviesResumed = rememberResumeCount()
                            val moviesValue = remember(moviesResumed) { movieQuotesValue(settingsCtx) }
                            SettingsScreen(
                            onBack = { pop() },
                            onEditTemplate = { stack.add(Screen.Template(it)) },
                            appPages = listOf(
                                SettingsEntry("movies", "Movie quotes", "Mark quote button, subtitles", androidx.compose.material.icons.Icons.Rounded.Movie, moviesValue),
                                SettingsEntry("audio", "Saved audio", "Room it takes, remove", androidx.compose.material.icons.Icons.Rounded.Download, savedAudio.size.takeIf { it > 0 }?.toString() ?: "None"),
                                SettingsEntry("tricks", "Shortcuts and skips", "Keyboard, volume keys, intros", Icons.Rounded.Keyboard, tricksValue),
                                SettingsEntry("youtube", "YouTube account", account.said.takeIf { account.signedIn || account.lost } ?: "Sign in to like videos and play restricted ones", Icons.Rounded.AccountCircle, if (account.signedIn) "Signed in" else "Not signed in"),
                            ),
                            onAppPage = { when (it) { "movies" -> stack.add(Screen.MovieSettings); "audio" -> stack.add(Screen.SavedAudio); "tricks" -> stack.add(Screen.PlayerTricks); "youtube" -> nav.openAccount(false) } },
                        ) }
                        Screen.Movies -> MoviesScreen(onBack = { pop() }, onOpen = { pushMovie(it) }, onStart = { startingMovie = true })
                        is Screen.Movie -> MovieScreen(screen.id, onBack = { if (stack.last() == screen) pop() })
                        Screen.MovieSettings -> MovieSettingsPage(onBack = { pop() })
                        Screen.SavedAudio -> SavedAudioPage(onBack = { pop() })
                        Screen.PlayerTricks -> PlayerTricksPage(onBack = { pop() })
                        is Screen.Account -> YouTubeAccountScreen(screen.signIn, onBack = { if (stack.last() == screen) pop() })
                        Screen.Liked -> LikedScreen(onBack = { pop() })
                        is Screen.Template -> TemplateEditorScreen(screen.id, onBack = { pop() })
                        Screen.Review -> ReviewScreen(onBack = { pop() })
                        Screen.Highlights -> HighlightsScreen(onBack = { pop() })
                        Screen.Stats -> StatsScreen(onBack = { pop() })
                    }
                    }
                    }
                }
            }
            }
            // Long jobs show as a ring round the reader's ⋮. This asks for the notification permission and says when one fails.
            JobsWatch()
        }
    }
}

private fun depth(s: Screen) = when (s) {
    Screen.Welcome -> 3
    Screen.Home -> 0
    is Screen.Reader -> 1
    is Screen.Channel -> 1
    is Screen.YtList -> 1
    Screen.Settings -> 1
    Screen.Review -> 1
    Screen.Highlights -> 1
    Screen.Stats -> 1
    is Screen.Template -> 2
    Screen.Movies -> 1
    is Screen.Movie -> 2
    Screen.MovieSettings -> 2
    Screen.SavedAudio -> 2
    Screen.PlayerTricks -> 2
    is Screen.Account -> 2
    Screen.Liked -> 1
}

/** A screen as a short line of text, to keep the open screens when Android ends the app. */
internal fun screenKey(s: Screen): String = when (s) {
    Screen.Home -> "home"
    Screen.Welcome -> "welcome"
    is Screen.Reader -> "reader:" + s.id
    is Screen.Channel -> "channel:" + s.url
    is Screen.YtList -> "ytlist:" + s.id
    Screen.Settings -> "settings"
    Screen.Review -> "review"
    Screen.Highlights -> "highlights"
    Screen.Stats -> "stats"
    is Screen.Template -> "template:" + s.id
    Screen.Movies -> "movies"
    Screen.SavedAudio -> "audio"
    Screen.PlayerTricks -> "tricks"
    is Screen.Movie -> "movie:" + s.id
    Screen.MovieSettings -> "moviesettings"
    // Coming back after hours, the account page opens as it is, never the sign-in page by itself.
    is Screen.Account -> "account"
    Screen.Liked -> "liked"
}

/** The screen a [screenKey] line names, or null for one this version does not know. */
internal fun screenOf(key: String): Screen? {
    val kind = key.substringBefore(':')
    val arg = key.substringAfter(':', "")
    return when (kind) {
        "home" -> Screen.Home
        "welcome" -> Screen.Welcome
        "reader" -> arg.takeIf { it.isNotEmpty() }?.let { Screen.Reader(it) }
        "channel" -> arg.takeIf { it.isNotEmpty() }?.let { Screen.Channel(it) }
        "ytlist" -> arg.takeIf { it.isNotEmpty() }?.let { Screen.YtList(it) }
        "settings" -> Screen.Settings
        "review" -> Screen.Review
        "highlights" -> Screen.Highlights
        "stats" -> Screen.Stats
        "template" -> arg.takeIf { it.isNotEmpty() }?.let { Screen.Template(it) }
        "movies" -> Screen.Movies
        "audio" -> Screen.SavedAudio
        "tricks" -> Screen.PlayerTricks
        "movie" -> arg.takeIf { it.isNotEmpty() }?.let { Screen.Movie(it) }
        "moviesettings" -> Screen.MovieSettings
        "account" -> Screen.Account(false)
        "liked" -> Screen.Liked
        else -> null
    }
}

/**
 * The screens brought back, always with Home at the bottom. A reader is left out: opening it starts its
 * video, and the app coming back after hours must not start playing by itself.
 */
internal fun restoreStack(keys: List<String>): List<Screen> {
    val screens = keys.mapNotNull(::screenOf).filter { it != Screen.Home && it !is Screen.Reader }
    return listOf(Screen.Home) + screens
}

private val ScreenStackSaver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<Screen>, String>(
    save = { st -> st.map(::screenKey) },
    restore = { keys -> mutableStateListOf<Screen>().apply { addAll(restoreStack(keys)) } },
)
