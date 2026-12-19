package app.marginalia.ui

import app.obsi.core.movie.Movies as ObsiMovies
import app.obsi.core.movie.MovieMarker
import androidx.compose.material.icons.rounded.Movie
import app.obsi.core.widget.WidgetActions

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
    data class Movie(val id: String) : Screen
    data object MovieSettings : Screen
}

@Composable
fun AppRoot(app: MarginaliaApp, incomingLink: String?, onLinkConsumed: () -> Unit) {
    val settings by app.settings.state.collectAsState()
    MarginaliaTheme(settings) {
        CompositionLocalProvider(LocalApp provides app) {
            // After an update: what changed, one time.
            WhatsNewAfterUpdate()
            ObsiOnLeave()
            val stack = remember { mutableStateListOf<Screen>(Screen.Home).also { if (ObsiOnboarding.needed(app.settings.value)) it.add(Screen.Welcome) } }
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
                nav.openVideo(id)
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
            CompositionLocalProvider(LocalNav provides nav) {
            // The daily reminder opens Review.
            val wantReview by app.openReview.collectAsState()
            androidx.compose.runtime.LaunchedEffect(wantReview) {
                if (wantReview) { app.openReview.value = false; nav.openReview() }
            }
            // The media notification opens the video that is playing.
            val wantPlaying by app.openNowPlaying.collectAsState()
            androidx.compose.runtime.LaunchedEffect(wantPlaying) {
                if (wantPlaying) { app.openNowPlaying.value = false; app.player.state.value.videoId?.let(nav.openVideo) }
            }
            // Auto-save found a new note with empty fields: ask for them here, over any screen.
            val askSave by app.askSave.collectAsState()
            askSave?.let { id ->
                val video = app.library.get(id)
                if (video == null) app.askSave.value = null
                else {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    // Read off the main thread: a long transcript is a big file.
                    val lines by androidx.compose.runtime.produceState(emptyList<app.obsi.core.data.Line>(), id) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            app.library.loadTranscript(id)?.let {
                                YouTube.toLines(it.cues, app.settings.value.lineLength, video.chapters)
                            }.orEmpty()
                        }
                    }
                    SaveSheet(
                        video = video,
                        lines = lines,
                        onDismiss = { app.askSave.value = null },
                        onDone = { message, ok ->
                            app.askSave.value = null
                            if (ok) app.library.edit(id) { it.copy(clippedAt = System.currentTimeMillis()) }
                            android.widget.Toast.makeText(ctx, message, android.widget.Toast.LENGTH_LONG).show()
                        },
                    )
                }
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
            val update by app.updates.state.collectAsState()
            var later by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
            // A skipped version does not pop up. Settings still shows it.
            (update as? app.obsi.core.update.UpdateState.Available)?.takeIf { !it.skipped }?.info?.let { info ->
                if (later != info.version) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { later = info.version },
                        title = { androidx.compose.material3.Text("Update ready: ${info.version}") },
                        text = {
                            androidx.compose.material3.Text(
                                info.notes.trim().ifBlank { "A new version is ready." }.take(500),
                            )
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { later = info.version; app.updates.installFlow(info) }) {
                                androidx.compose.material3.Text("Install")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { later = info.version }) {
                                androidx.compose.material3.Text("Later")
                            }
                        },
                    )
                }
            }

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
                        Screen.Settings -> SettingsScreen(
                            onBack = { pop() },
                            onEditTemplate = { stack.add(Screen.Template(it)) },
                            appPages = listOf(
                                SettingsEntry("movies", "Movie quotes", "Mark quote button, subtitles", androidx.compose.material.icons.Icons.Rounded.Movie),
                            ),
                            onAppPage = { if (it == "movies") stack.add(Screen.MovieSettings) },
                        )
                        Screen.Movies -> MoviesScreen(onBack = { pop() }, onOpen = { pushMovie(it) }, onStart = { startingMovie = true })
                        is Screen.Movie -> MovieScreen(screen.id, onBack = { if (stack.last() == screen) pop() })
                        Screen.MovieSettings -> MovieSettingsPage(onBack = { pop() })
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
            // Long jobs, like making context, show over every screen while they run.
            JobsBar()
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
}
