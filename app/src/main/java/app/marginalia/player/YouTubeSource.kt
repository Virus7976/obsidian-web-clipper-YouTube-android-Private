package app.marginalia.player

import android.app.Application
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import app.marginalia.data.AudioCache
import app.marginalia.data.StreamFinder
import app.marginalia.data.Streams
import app.marginalia.data.userAgentFor
import app.obsi.core.data.AppSettings
import app.obsi.core.player.StreamSource
import app.obsi.core.player.playerHttp
import app.obsi.core.youtube.BotCheck
import kotlinx.coroutines.flow.Flow

/**
 * How a YouTube video id becomes something the shared player can play: audio saved on the phone first,
 * then the [StreamFinder] tiers. googlevideo wants the User-Agent of the client that made each link, and
 * some links stop after a piece, so every read goes through [PieceDataSource].
 */
class YouTubeSource(
    private val application: Application,
    private val finder: StreamFinder,
    private val cache: () -> AudioCache?,
    private val settings: () -> AppSettings,
) : StreamSource {
    override fun candidates(id: String): Flow<Streams> = finder.candidates(id)

    override fun local(id: String): Streams? = cache()?.localStreams(id)

    override fun remember(id: String, s: Streams) = finder.remember(id, s)

    override fun dataSource(url: String?, s: Streams?): DataSource.Factory =
        DefaultDataSource.Factory(application, PieceDataSource.Factory(playerHttp(url?.let { userAgentFor(it, settings()) })))

    /** A link YouTube refused stays refused. Asking again only adds seconds before the next source. */
    override val refusalIsFinal = true

    override val noSourceText: String
        get() = noSourceText(finder.lastRefusal, finder.needsSignIn, finder.needsCheck)

    override fun allFailedText(why: String) = "Every source failed ($why). Try again in a minute."
}

/** Said when a video needs a signed-in YouTube account and none is signed in. The player adds a Sign in button. */
const val NEEDS_SIGN_IN = "This video needs a YouTube sign-in."

/** Said when YouTube held a video back with its bot check. The player adds a Check with YouTube button. */
const val NEEDS_CHECK = "YouTube wants to check that you are not a bot before it plays this video."

/**
 * What to say when no source plays, from why YouTube refused (its own words), if it said. [needsSignIn]: the video
 * plays only to signed-in people and no one is signed in. [needsCheck]: YouTube's bot check held it back.
 */
internal fun noSourceText(refusal: String?, needsSignIn: Boolean = false, needsCheck: Boolean = false): String {
    val r = refusal?.trim().orEmpty()
    return when {
        needsCheck || BotCheck.ofMessage(r) -> "$NEEDS_CHECK Tap Check with YouTube, or try again in a few minutes."
        needsSignIn -> NEEDS_SIGN_IN
        r.contains("your age", ignoreCase = true) || r.contains("age-restricted", ignoreCase = true) -> "YouTube plays this video only to signed-in adults. Open it in YouTube."
        r.contains("private", ignoreCase = true) -> "This video is private."
        r.contains("country", ignoreCase = true) || r.contains("not available", ignoreCase = true) -> "YouTube says this video is not available here."
        r.isNotEmpty() -> "YouTube would not play this video: ${r.trimEnd('.')}."
        else -> "No source would play this video. Check your connection, then try again."
    }
}
