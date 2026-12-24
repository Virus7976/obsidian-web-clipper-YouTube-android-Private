package app.marginalia

import android.content.Intent
import android.net.Uri
import app.obsi.core.Brand
import app.obsi.core.link.Links
import app.obsi.core.lock.PrivateMarks
import app.obsi.core.lock.PrivateRules
import app.obsi.core.nfc.NfcActions
import app.obsi.core.nfc.NfcOption
import app.obsi.core.nfc.NfcParam
import app.obsi.core.nfc.NfcResult
import app.obsi.core.nfc.NfcScreens
import app.obsi.core.nfc.ParamKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ObsiTube's own NFC tag actions, beside the ones every Obsi app has (Continue, Open a video, Play or pause, Sleep
 * timer…): its screens, a YouTube link at a time, the queue, and one of your playlists.
 */
object TubeNfc {
    fun register(tube: MarginaliaApp) {
        NfcScreens.offer(
            "liked" to "Liked videos",
            "movies" to "Movies",
            "highlights" to "Highlights",
            "stats" to "Stats",
            "review" to "Review",
        )
        NfcActions.register(
            "youtube", "Open a YouTube link", "A video (at its time, with t=), a playlist or a channel.",
            params = listOf(NfcParam("url", "Link", hint = "Like youtu.be/abc?t=90 or a playlist link")),
            front = true,
        ) { call ->
            val url = call.arg("url").let { if (it.startsWith("http")) it else "https://$it" }
            if (call.arg("url").isBlank()) return@register NfcResult.fail("Paste a YouTube link first.")
            val open = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setClass(call.context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (runCatching { call.context.startActivity(open) }.isSuccess) NfcResult.done("Opened the link") else NfcResult.fail("Could not open the link.")
        }
        NfcActions.register("queue", "Play the queue", "Opens the first video in your queue.", front = true) { call ->
            val first = tube.queue.ids.value.firstOrNull() ?: return@register NfcResult.fail("The queue is empty.")
            Links.openIn(call.context, Brand.app, first)
            NfcResult.done("Playing the queue")
        }
        NfcActions.register(
            "playlist", "Play a playlist", "Plays what you have not watched yet in one of your playlists, then the rest of your queue.",
            params = listOf(
                NfcParam("playlist", "Playlist", ParamKind.Pick),
                NfcParam("shuffle", "Shuffle", ParamKind.Switch, hint = "A new order each tap", optional = true),
            ),
            front = true,
            // Played last first, so a tag made from an idea guesses the playlist you use.
            options = { _, _ ->
                withContext(Dispatchers.IO) {
                    val lists = PrivateRules.playlists(tube.playlists.all.value, PrivateMarks.hidden.value).filter { !it.folder }
                    val last = lists.associate { p -> p.id to (p.videoIds.maxOfOrNull { tube.library.get(it)?.playedAt ?: 0L } ?: 0L) }
                    lists.sortedByDescending { last[it.id] ?: 0L }.map { p ->
                        val n = p.videoIds.size
                        NfcOption(p.id, p.title, if (n == 1) "1 video" else "$n videos")
                    }
                }
            },
        ) { call ->
            val p = tube.playlists.get(call.arg("playlist")) ?: return@register NfcResult.fail("That playlist is not here any more.")
            val first = withContext(Dispatchers.IO) {
                val all = p.videoIds.mapNotNull { tube.library.get(it)?.meta }
                val left = tube.unwatched(all).ifEmpty { all }
                if (left.isEmpty()) null else withContext(Dispatchers.Main) { tube.playAll(if (call.arg("shuffle") == "true") left.shuffled() else left) }
            } ?: return@register NfcResult.fail("${p.title.take(40)} has no videos.")
            Links.openIn(call.context, Brand.app, first)
            NfcResult.done("Playing ${p.title.take(40)}")
        }
    }
}
