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

    override val noSourceText = "No source would play this video. Check your connection, then try again."

    override fun allFailedText(why: String) = "Every source failed ($why). Try again in a minute."
}
