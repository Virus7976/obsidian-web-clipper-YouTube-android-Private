package app.marginalia.ui

import app.obsi.core.ui.notPrivate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.marginalia.data.YouTube
import app.obsi.core.ui.HighlightReviewScreen

/** Review mode. The screen and its rules are shared by every Obsi app, in obsi-core. */
@Composable
fun ReviewScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    // Highlights from private videos stay in Settings › Private.
    val items = app.library.videos.collectAsState().value.notPrivate("video") { it.meta.id }
    HighlightReviewScreen(
        onBack = onBack,
        reviews = app.reviews,
        items = items,
        itemId = { it.meta.id },
        itemTitle = { it.meta.title },
        place = { YouTube.formatTime(it.highlight.startSec) },
        onOpen = { e ->
            if (app.player.state.value.videoId == e.itemId) app.player.seekTo(e.highlight.startSec)
            app.pendingSeek.value = e.itemId to e.highlight.startSec
            nav.openVideo(e.itemId)
        },
        onEditNote = { e, text -> app.library.edit(e.itemId) { v -> v.copy(highlights = v.highlights.map { if (it.id == e.highlight.id) it.copy(note = text) else it }) } },
        onDelete = { e -> app.library.edit(e.itemId) { v -> v.copy(highlights = v.highlights.filterNot { it.id == e.highlight.id }) } },
    )
}
