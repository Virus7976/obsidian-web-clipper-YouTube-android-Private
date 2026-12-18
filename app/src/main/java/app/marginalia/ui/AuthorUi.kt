package app.marginalia.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.marginalia.data.SavedVideo
import app.marginalia.data.YouTube
import app.obsi.core.data.RealAuthor

/**
 * Who made the video, and who put it up when that is someone else. "Change" fixes the author by
 * hand; "Look again" runs the finder once more. A link to the original shows when there is one.
 */
@Composable
fun AuthorLines(video: SavedVideo) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val m = video.meta
    var fixing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("By ${m.author.ifBlank { "unknown" }}", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
        if (m.uploader.isNotBlank() && !RealAuthor.same(m.uploader, m.author)) {
            Text("Uploaded by ${m.uploader}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        val from = RealAuthor.From.of(m.authorFrom)
        if (from != null && from != RealAuthor.From.Channel && from != RealAuthor.From.You) {
            Text("Found from ${from.label}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { fixing = true }) { Text("Change author") }
            if (m.authorFrom != RealAuthor.From.You.id) TextButton(onClick = {
                app.findAuthorSoon(m.id, again = true)
                android.widget.Toast.makeText(ctx, "Looking for the author.", android.widget.Toast.LENGTH_SHORT).show()
            }) { Text("Look again") }
            YouTube.extractId(m.original)?.let { oid ->
                TextButton(onClick = { openInYouTube(ctx, oid) }) { Text("Open the original") }
            }
        }
    }
    if (fixing) AuthorDialog(
        current = m.author,
        channel = m.uploader,
        onDismiss = { fixing = false },
        onSave = { name, all -> fixing = false; app.setAuthor(m.id, name, all) },
    )
}

@Composable
private fun AuthorDialog(current: String, channel: String, onDismiss: () -> Unit, onSave: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf(current) }
    var all by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Who made this?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Author") }, modifier = Modifier.fillMaxWidth())
                if (channel.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(all, { all = it })
                    Text("Every video from $channel is by this author", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, all) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
