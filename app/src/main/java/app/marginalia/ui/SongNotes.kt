package app.marginalia.ui

import app.marginalia.data.SongWords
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
fun SongNotes(video: SavedVideo, failure: String?, now: () -> Double, onSeek: (Double) -> Unit, onRetry: () -> Unit, offline: Boolean = false) {
    val app = LocalApp.current
    val settings by app.settings.state.collectAsState()
    val listening by SongWords.busy.collectAsState()
    val busy = video.meta.id in listening
    SharedSongNotes(
        itemId = video.meta.id,
        highlights = video.highlights,
        highlightColor = settings.highlightColor,
        heading = when {
            busy -> "Listening for the words…"
            // YouTube could not be reached: that is not the same as a video with no captions.
            offline -> "You're offline"
            else -> "No captions for this one"
        },
        now = now,
        onSeek = onSeek,
        edit = { change -> app.library.edit(video.meta.id) { it.copy(highlights = change(it.highlights)) } },
    ) {
        TextButton(onClick = onRetry) { Text(if (offline) "Try again" else "Try captions again") }
        // The last way: the transcript service listens to it. Shown only when one is set up.
        if (!busy && !offline && SongWords.ready(app)) TextButton(onClick = { app.listenForWords(video.meta.id, force = true) }) { Text("Get the words by listening") }
        if (!offline && !failure.isNullOrBlank() && failure != "This video has no captions.") Text(
            failure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
