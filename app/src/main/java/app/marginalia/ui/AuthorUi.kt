package app.marginalia.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import app.obsi.core.ui.PillButton
import app.obsi.core.ui.RowAction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import app.obsi.core.ui.SheetHeader
import app.obsi.core.ui.SmoothSheet
import app.obsi.core.ui.ObsiField
import app.obsi.core.ui.awaitOpen
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization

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
        Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            RowAction("Change author", { fixing = true }, Modifier.padding(end = 0.dp))
            if (m.authorFrom != RealAuthor.From.You.id) RowAction("Look again", {
                app.findAuthorSoon(m.id, again = true)
                android.widget.Toast.makeText(ctx, "Looking for the author.", android.widget.Toast.LENGTH_SHORT).show()
            })
            YouTube.extractId(m.original)?.let { oid ->
                RowAction("Open the original", { openInYouTube(ctx, oid) })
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

/** Who made this: a sheet with the name, and a switch to say it for the whole channel. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AuthorDialog(current: String, channel: String, onDismiss: () -> Unit, onSave: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf(current) }
    var all by remember { mutableStateOf(false) }
    val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { sheet.awaitOpen(); runCatching { focus.requestFocus() } }
    SmoothSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(start = 8.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetHeader("Who made this?", onBack = onDismiss)
            ObsiField(
                value = name, onValueChange = { name = it }, label = "Author",
                modifier = Modifier.padding(start = 12.dp).focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onSave(name.trim(), all) }),
            )
            if (channel.isNotBlank()) Row(
                Modifier.fillMaxWidth().padding(start = 12.dp).clickable { all = !all },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Every video from $channel is by this author", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                androidx.compose.material3.Switch(all, { all = it })
            }
            PillButton("Save", { onSave(name.trim(), all) }, Modifier.padding(start = 12.dp), enabled = name.isNotBlank())
        }
    }
}
