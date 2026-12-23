package app.marginalia.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.marginalia.data.LikedList
import app.marginalia.data.LikedVideo
import app.marginalia.data.SavedVideo
import app.obsi.core.ui.BackRow
import app.obsi.core.ui.EmptyState
import app.obsi.core.ui.GroupCard
import app.obsi.core.ui.ListRow
import app.obsi.core.ui.ObsiSnackbar
import app.obsi.core.ui.SearchField
import app.obsi.core.ui.Section
import app.obsi.core.ui.SwipeAction
import app.obsi.core.ui.SwipeRow
import app.obsi.core.ui.YouTubeAccountPage
import app.obsi.core.ui.YouTubeNotices
import app.obsi.core.ui.actionNotice
import app.obsi.core.ui.notPrivate
import app.obsi.core.ui.undoNotice
import app.obsi.core.youtube.Rating
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The Like thumb: full when liked, an outline when not. */
fun likeIcon(on: Boolean): ImageVector = if (on) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp

/** The Dislike thumb: full when disliked. */
fun dislikeIcon(on: Boolean): ImageVector = if (on) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown

/** How [id] is rated now, following every change (the player, a list, the media card, youtube.com). */
@Composable
fun rememberRating(id: String): Rating {
    val app = LocalApp.current
    val st by app.likes.state.collectAsState()
    return remember(st, id) { LikedList.ratingOf(st.items, id) }
}

/**
 * The account's and the likes' notices on this screen's notice line: "You were signed out of YouTube · Sign in",
 * "Saved to Liked. Sign in to send likes to YouTube. · Sign in", "Send 3 likes saved here to YouTube? · Send".
 */
@Composable
fun AccountNotices(snackbar: SnackbarHostState) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    YouTubeNotices(snackbar) { app.account.openSignIn.value = true }
    LaunchedEffect(Unit) {
        app.likes.notices.collect { n ->
            if (!app.likes.take(n)) return@collect
            val action = n.action
            if (action != null) scope.actionNotice(snackbar, n.said, action, ms = if (action == "Send") 10_000L else 6_000L, onAction = n.onAction)
            else scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                withTimeoutOrNull(2_500L) { snackbar.showSnackbar(n.said) }
            }
        }
    }
}

/**
 * Settings › YouTube account: YouTube's own sign-in page, who is signed in, and Sign out. Under it the likes:
 * the Liked list, likes kept here while signed out (Send), and likes waiting for the network.
 */
@Composable
fun YouTubeAccountScreen(signIn: Boolean, onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val st by app.likes.state.collectAsState()
    val acc by app.account.state.collectAsState()
    YouTubeAccountPage(onBack = onBack, startSignIn = signIn) {
        val liked = LikedList.liked(st.items)
        val waiting = LikedList.waiting(st.items)
        val queued = LikedList.queued(st.items)
        Section("Likes", Modifier.padding(top = 8.dp)) {
            ListRow("Liked videos", icon = Icons.Rounded.ThumbUp, value = liked.size.takeIf { it > 0 }?.toString(), onClick = { nav.openLiked() })
            if (acc.signedIn && waiting.isNotEmpty()) ListRow(
                "Send ${countWord(waiting.size)} to YouTube", subtitle = "Saved here while you were signed out",
                icon = Icons.Rounded.CloudUpload, onClick = { app.likes.sendWaiting() },
            )
            if (acc.signedIn && queued.isNotEmpty()) ListRow(
                "${countWord(queued.size).replaceFirstChar { it.uppercase() }} waiting", subtitle = "They go to YouTube by themselves. Tap to try now.",
                icon = Icons.Rounded.Schedule, onClick = { app.likes.flushSoon(0) },
            )
        }
    }
}

private fun countWord(n: Int) = if (n == 1) "1 like" else "$n likes"

/**
 * Liked: every video you liked, here and on YouTube, newest first. The same rows and swipes as the library:
 * pull right for Done, pull left to Unlike (with Undo). Pull down to read the account's list again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LikedScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val st by app.likes.state.collectAsState()
    val acc by app.account.state.collectAsState()
    val pulling by app.likes.pulling.collectAsState()
    val videos by app.library.videos.collectAsState()
    val byId = remember(videos) { videos.associateBy { it.meta.id } }
    // A private video shows only in Settings › Private.
    val liked = remember(st) { LikedList.liked(st.items) }.notPrivate("video") { it.id }
    val waiting = remember(st) { LikedList.waiting(st.items).size }
    var query by rememberSaveable { mutableStateOf("") }
    var actionsFor by remember { mutableStateOf<LikedVideo?>(null) }
    val shown = remember(liked, query) {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) liked else liked.filter { v -> val hay = (v.title + " " + v.author).lowercase(); words.all { hay.contains(it) } }
    }
    // Opened signed in: what was liked on youtube.com shows, and anything waiting goes.
    LaunchedEffect(acc.signedIn) { if (acc.signedIn) { app.likes.flushSoon(0); app.likes.pull() } }
    DoneUndoHost(snackbar)
    AccountNotices(snackbar)
    fun unlike(id: String) {
        val was = app.likes.unlike(id) ?: return
        scope.undoNotice(snackbar, "Removed from Liked") { app.likes.undoUnlike(was) }
    }

    Box(Modifier.fillMaxSize()) {
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = pulling,
            onRefresh = { if (acc.signedIn) scope.launch { app.likes.pull(force = true) } },
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 80.dp,
                ),
            ) {
                item("head") { BackRow("Liked", onBack, liked.size.takeIf { it > 0 }?.toString()) }
                if (!acc.signedIn) item("signin") {
                    GroupCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        ListRow(
                            if (acc.lost) "Sign in again" else "Sign in to YouTube",
                            subtitle = if (acc.lost) "You were signed out. Likes made now wait here." else "See the videos you liked on YouTube here, and send likes to your account.",
                            icon = Icons.AutoMirrored.Rounded.Login,
                            onClick = { app.account.openSignIn.value = true },
                        )
                    }
                } else if (waiting > 0) item("send") {
                    GroupCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        ListRow(
                            "Send ${countWord(waiting)} to YouTube", subtitle = "Saved here while you were signed out",
                            icon = Icons.Rounded.CloudUpload, onClick = { app.likes.sendWaiting() },
                        )
                    }
                }
                if (liked.size >= 8 || query.isNotEmpty()) item("search") { SearchField(query, { query = it }, "Search liked videos") }
                if (liked.isEmpty()) item("none") {
                    EmptyState(
                        Icons.Outlined.ThumbUp, if (pulling) "Reading your likes…" else "No liked videos",
                        if (acc.signedIn) "Videos you like, here or on YouTube, show here, newest first."
                        else "Tap the thumb in the player to like a video. It shows here.",
                    )
                } else if (shown.isEmpty()) item("nomatch") {
                    EmptyState(Icons.Outlined.ThumbUp, "Nothing matches", "No liked video has \"$query\" in its name or channel.")
                }
                items(shown, key = { "lk" + it.id }) { lv ->
                    val saved = byId[lv.id]
                    val v = saved ?: SavedVideo(meta = lv.meta)
                    Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                        SwipeRow(
                            // Done needs the video in the library; one only liked on YouTube has no Done yet.
                            start = saved?.let { s -> SwipeAction(if (s.done) "Not done" else "Done", if (s.done) Icons.Rounded.Close else Icons.Rounded.Check) { app.toggleDone(lv.id) } },
                            end = SwipeAction("Unlike", Icons.Outlined.ThumbUp) { unlike(lv.id) },
                        ) { VideoRow(v, onMore = { actionsFor = lv }) { nav.openVideo(lv.id) } }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp)) { ObsiSnackbar(it) }
    }
    actionsFor?.let { lv -> VideoActionsSheet(lv.id, pending = byId[lv.id]?.meta ?: lv.meta, onDismiss = { actionsFor = null }) }
}
