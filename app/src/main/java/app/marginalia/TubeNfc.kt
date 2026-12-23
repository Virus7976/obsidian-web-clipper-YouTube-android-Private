package app.marginalia

import android.content.Intent
import android.net.Uri
import app.obsi.core.Brand
import app.obsi.core.link.Links
import app.obsi.core.nfc.NfcActions
import app.obsi.core.nfc.NfcParam
import app.obsi.core.nfc.NfcResult
import app.obsi.core.nfc.NfcScreens

/**
 * ObsiTube's own NFC tag actions, beside the ones every Obsi app has (Continue, Open a video, Play or pause, Sleep
 * timer…): its screens, a YouTube link at a time, and the queue.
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
    }
}
