package app.marginalia

import app.obsi.core.ui.AppLockGate
import app.obsi.core.widget.WidgetActions
import app.obsi.core.player.KeyRouter
import app.obsi.core.export.ObsiFile

import app.obsi.core.*
import app.obsi.core.data.*
import app.obsi.core.obsidian.*
import app.obsi.core.ui.*
import app.obsi.core.update.*
import app.obsi.core.link.*
import app.obsi.core.share.*

import android.content.Intent
import app.obsi.core.movie.Movies as ObsiMovies
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.marginalia.data.ChannelSource
import app.marginalia.data.PlaylistImport
import app.marginalia.data.YouTube
import app.marginalia.ui.AppRoot

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<String?>(null)
    private var routedAway = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as MarginaliaApp
        app.player.connectService(this)
        // A .obsi file (a video with its highlights, sent from another phone) opens the video. Read before the link
        // check, which would send a shared file on to ObsiLearn.
        val obsi = savedInstanceState == null && ObsiFile.openInBackground(this, intent)
        // A restart (like a turn of the phone) must not send the same link again.
        if (savedInstanceState == null && !obsi) incoming = linkFrom(intent)
        // Opened only to pass a link on: step out of the way.
        if (routedAway) { finish(); return }
        openFrom(intent)
        WidgetActions.take(intent)
        intent?.getStringExtra(ObsiMovies.EXTRA_MOVIE)?.let { ObsiMovies.openRequest.value = it; intent.removeExtra(ObsiMovies.EXTRA_MOVIE) }
        if (intent?.getBooleanExtra(ReviewReminder.EXTRA_REVIEW, false) == true) app.openReview.value = true
        if (intent?.getBooleanExtra(EXTRA_NOW_PLAYING, false) == true) app.openNowPlaying.value = true
        setContent {
            // Settings › Private: the whole-app lock, when it is on, and the lock setup for a first "Make private".
            AppLockGate(app.settings) { AppRoot(app, incoming) { incoming = null } }
        }
    }

    override fun onResume() {
        super.onResume()
        // The notification says this: open the app to unlock.
        (application as MarginaliaApp).player.phoneUnlocked()
    }

    override fun onStart() {
        super.onStart()
        val app = application as MarginaliaApp
        app.inForeground = true
    }

    override fun onStop() {
        super.onStop()
        (application as MarginaliaApp).inForeground = false
        (application as MarginaliaApp).player.savePosition()
    }

    // Keyboard shortcuts (and volume keys that step through highlights) go to the screen on show first.
    // Sheets and dialogs are their own windows, so a key typed in one never comes here.
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        KeyRouter.dispatch(event) || super.dispatchKeyEvent(event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(ReviewReminder.EXTRA_REVIEW, false)) (application as MarginaliaApp).openReview.value = true
        if (intent.getBooleanExtra(EXTRA_NOW_PLAYING, false)) (application as MarginaliaApp).openNowPlaying.value = true
        if (!ObsiFile.openInBackground(this, intent)) linkFrom(intent)?.let { incoming = it }
        openFrom(intent)
        WidgetActions.take(intent)
        intent?.getStringExtra(ObsiMovies.EXTRA_MOVIE)?.let { ObsiMovies.openRequest.value = it; intent.removeExtra(ObsiMovies.EXTRA_MOVIE) }
    }

    companion object {
        const val EXTRA_NOW_PLAYING = "app.marginalia.NOW_PLAYING"
    }

    /** A link shared from the YouTube app, or tapped anywhere on the phone. */
    private fun linkFrom(intent: Intent?): String? {
        intent ?: return null
        // A video or audio file shared here: ObsiLearn plays files, so it goes there.
        if (intent.action == Intent.ACTION_SEND && intent.getStringExtra(Intent.EXTRA_TEXT).isNullOrBlank()) {
            @Suppress("DEPRECATION")
            val stream = (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? android.net.Uri) ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            if (stream != null) {
                if (Links.routeFile(this, intent, stream, Links.fileType(this, intent, stream), Links.fileName(this, stream))) routedAway = true
                else android.widget.Toast.makeText(this, "ObsiTube plays YouTube. ObsiLearn plays video and audio files. Get ObsiLearn to open this.", android.widget.Toast.LENGTH_LONG).show()
                return null
            }
        }
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return null
        // A link in a note: obsitube://watch?v=<id>&t=<sec> or obsitube://movie/<id>?t=<sec>.
        Links.parseOpen(text)?.takeIf { it.scheme == Links.TUBE }?.let { open -> openLink(open); return null }
        // An article or Bible link goes to the app that reads it.
        if (Links.route(this, intent, text)) { routedAway = true; return null }
        YouTube.extractId(text)?.let { id ->
            // A link with a time (t=90, t=1m30s, start=90) opens the video at that second.
            val at = Links.youTubeStart(text)
            if (at >= 0) { (application as MarginaliaApp).openItem.value = id to at; return null }
            return "https://www.youtube.com/watch?v=$id"
        }
        // A playlist or a channel shared from YouTube.
        val url = ChannelSource.firstUrl(text) ?: text
        if (PlaylistImport.listId(text) != null || ChannelSource.isChannelLink(text)) return url
        // Anything else shared from any app goes to the Add sheet: a song link from a music app is found on
        // YouTube, words (a song or talk name) are searched for, and any other link gets a plain message there
        // instead of nothing happening.
        if (intent.action == Intent.ACTION_SEND) return (if (Links.firstLink(text) != null) url else text).trim().take(500).ifBlank { null }
        return null
    }

    /** A note link: the video at its second, or the film's page in Movies. */
    private fun openLink(open: Links.OpenLink) {
        when (open.kind) {
            Links.Kind.Video -> (application as MarginaliaApp).openItem.value = open.id to open.at
            Links.Kind.Movie ->
                if (ObsiMovies.store(this).get(open.id) != null) ObsiMovies.openRequest.value = open.id
                else android.widget.Toast.makeText(this, "That film is not in ObsiTube on this phone.", android.widget.Toast.LENGTH_LONG).show()
            Links.Kind.Item -> Unit
        }
    }

    /** Another Obsi app asked to open one of our videos, at a highlight. */
    private fun openFrom(intent: Intent?) {
        // An answer you asked for, from another app's search: its Ask page.
        if (Links.takeAsk(this, intent)) return
        val id = intent?.getStringExtra(Links.EXTRA_OPEN_ID) ?: return
        val at = intent.getStringExtra(Links.EXTRA_OPEN_AT)?.toDoubleOrNull() ?: -1.0
        intent.removeExtra(Links.EXTRA_OPEN_ID)
        (application as MarginaliaApp).openItem.value = id to at
    }
}
