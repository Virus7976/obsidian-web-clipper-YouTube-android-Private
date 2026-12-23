package app.marginalia.ui

import app.obsi.core.ui.notPrivate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.marginalia.data.YouTube
import app.obsi.core.data.ArticleDoc
import app.obsi.core.data.Highlights
import app.obsi.core.data.TranscriptDoc
import app.obsi.core.ui.HighlightSource
import app.obsi.core.ui.HighlightsLibrary

/** Every highlight in one place. The page itself is shared by every Obsi app, in obsi-core. */
@Composable
fun HighlightsScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    // Highlights from private videos stay in Settings › Private.
    val items = app.library.videos.collectAsState().value.notPrivate("video") { it.meta.id }
    val sources = remember(items) { items.map { HighlightSource(it.meta.id, it.meta.title, it.meta.author, it.addedAt, it.highlights) } }
    HighlightsLibrary(
        onBack = onBack,
        videos = sources,
        place = { src, h -> YouTube.formatTime(h.startSec) },
        onOpen = { id, h ->
            if (app.player.state.value.videoId == id) app.player.seekTo(h.startSec)
            app.pendingSeek.value = id to h.startSec
            nav.openVideo(id)
        },
        onRemove = { id, h -> app.library.edit(id) { v -> v.copy(highlights = v.highlights.filterNot { it.id == h.id }) } },
        onRestore = { id, h -> app.library.edit(id) { v -> v.copy(highlights = v.highlights + h) } },
        emptyHint = "Hold a word in a transcript to highlight it. Everything you highlight or note shows up here.",
        // Export: the highlights as Markdown, PDF and more. A whole video (its file, transcript, .obsi) is in the reader's ⋮.
        canExport = true,
        // Each card's Save and share: a clip of that moment (only its seconds download) and a .obsi file that opens there.
        saveShare = { src, h -> VideoExport.highlightOptions(app, src.id, h) },
        // The transcript laid out as the reader lays it out, so the highlight's words are found in it.
        context = { src, h ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val v = items.firstOrNull { it.meta.id == src.id } ?: return@withContext null
                val tr = app.library.loadTranscript(src.id) ?: return@withContext null
                val s = app.settings.state.value
                val doc = TranscriptDoc.build(tr.cues, v.chapters, s.lineLength, false)
                // Without time stamps the words are the same, so the highlight's word numbers still fit.
                Highlights.around(doc, h)
            }
        },
    )
}
