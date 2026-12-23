package app.marginalia

import app.marginalia.data.SavedVideo
import app.marginalia.data.VideoExportData
import app.obsi.core.export.ObsiFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Opens a `.obsi` file of a video: the video joins the library (read from YouTube, or from the file when offline),
 * the file's highlights join the ones here, and the reader opens at the place the file was saved at.
 */
object ObsiImport {
    /** Registers the opener with core. Once, in Application.onCreate. */
    fun register(app: MarginaliaApp) {
        ObsiFile.onOpen { _, pack -> open(app, pack.item) }
    }

    /** False when the file is not a video ObsiTube can open; then core says so. */
    fun open(app: MarginaliaApp, item: ObsiFile.Item): Boolean {
        val id = VideoExportData.videoId(item) ?: return false
        app.appScope.launch {
            val had = withContext(Dispatchers.IO) { app.library.get(id) }
            if (had == null) {
                val meta = runCatching { app.youtube.preview(id) }.getOrNull()
                    ?.let { m -> if (m.title.isBlank()) m.copy(title = item.title) else m }
                    ?: VideoExportData.metaOf(item, id)
                app.library.upsert(SavedVideo(meta = meta, addedAt = System.currentTimeMillis(), tags = item.tags))
            } else if (SavedVideo.held(had.playlistId)) {
                // Opened on purpose: it belongs in the library now.
                app.library.edit(id) { it.copy(playlistId = "") }
            }
            val before = app.library.get(id)?.highlights.orEmpty()
            val joined = VideoExportData.join(before, item.highlights)
            if (joined !== before) app.library.edit(id) { v -> v.copy(highlights = VideoExportData.join(v.highlights, item.highlights)) }
            val added = joined.size - before.size
            val at = item.place?.sec?.takeIf { it >= 0 } ?: -1.0
            withContext(Dispatchers.Main) {
                app.openItem.value = id to at
                val said = when {
                    added == 1 -> "Opened with 1 new highlight."
                    added > 1 -> "Opened with $added new highlights."
                    item.highlights.isNotEmpty() -> "Opened. Its highlights were already here."
                    else -> null
                }
                said?.let { android.widget.Toast.makeText(app, it, android.widget.Toast.LENGTH_LONG).show() }
            }
        }
        return true
    }
}
