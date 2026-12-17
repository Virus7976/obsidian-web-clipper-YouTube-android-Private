package app.marginalia.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.marginalia.data.SavedVideo
import app.obsi.core.player.SongNotes as SharedSongNotes

/**
 * For a song, or anything with no captions: write notes while it plays. The notes list is shared in
 * obsi-core; the part under it, asking YouTube for captions again, is ObsiTube's own.
 */
@Composable
fun SongNotes(video: SavedVideo, failure: String?, now: () -> Double, onSeek: (Double) -> Unit, onRetry: () -> Unit) {
    val app = LocalApp.current
    val settings by app.settings.state.collectAsState()
    SharedSongNotes(
        itemId = video.meta.id,
        highlights = video.highlights,
        highlightColor = settings.highlightColor,
        heading = "No captions for this one",
        now = now,
        onSeek = onSeek,
        edit = { change -> app.library.edit(video.meta.id) { it.copy(highlights = change(it.highlights)) } },
    ) {
        TextButton(onClick = onRetry) { Text("Try captions again") }
        if (!failure.isNullOrBlank() && failure != "This video has no captions.") Text(
            failure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
