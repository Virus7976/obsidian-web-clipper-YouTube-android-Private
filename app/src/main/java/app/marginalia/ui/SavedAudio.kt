package app.marginalia.ui

import app.obsi.core.lock.PrivateMarks
import app.obsi.core.lock.PrivateMark
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.obsi.core.ui.BackRow
import app.obsi.core.ui.ConfirmStep
import app.obsi.core.ui.EmptyState
import app.obsi.core.ui.ListRow
import app.obsi.core.ui.RowAction
import app.obsi.core.ui.Section
import app.obsi.core.ui.SmoothSheet

/** "12 MB", "1.4 GB". */
fun sizeLabel(mb: Double): String = when {
    mb >= 1024 -> "%.1f GB".format(mb / 1024)
    mb >= 10 -> "%.0f MB".format(mb)
    else -> "%.1f MB".format(mb)
}

/**
 * Settings > Saved audio: what is kept on the phone for offline, how much room it takes, and a way to
 * take any of it off again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedAudioPage(onBack: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val saved by app.audio.saved.collectAsState()
    val videos by app.library.videos.collectAsState()
    var confirmAll by remember { mutableStateOf(false) }
    // Biggest first: those free the most room. File sizes are read off the main thread.
    // A private video's name does not show here, unless Settings › Private is open.
    val hiddenMarks by PrivateMarks.inLists.collectAsState()
    val titles = remember(videos, hiddenMarks) {
        videos.associate { it.meta.id to if (PrivateMark.keyOf("video", it.meta.id) in hiddenMarks) "Private video" else it.meta.title }
    }
    val sizes by androidx.compose.runtime.produceState(emptyMap<String, Double>(), saved) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { saved.associateWith { app.audio.sizeMb(it) } }
    }
    val rows = remember(saved, titles, sizes) {
        saved.map { id -> Triple(id, titles[id] ?: id, sizes[id]) }.sortedByDescending { it.third ?: 0.0 }
    }
    val total = rows.sumOf { it.third ?: 0.0 }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
            bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
        ),
    ) {
        item("head") { BackRow("Saved audio", onBack, if (rows.isEmpty() || sizes.isEmpty()) null else sizeLabel(total)) }
        if (rows.isEmpty()) item("none") {
            EmptyState(Icons.Rounded.DownloadDone, "No saved audio", "Hold a video and tap Save audio. It then plays with no network.")
        } else {
            item("all") {
                Section("On this phone") {
                    ListRow("Remove all", icon = Icons.Rounded.Delete, titleColor = MaterialTheme.colorScheme.error, value = sizeLabel(total), onClick = { confirmAll = true })
                }
            }
            item("list") {
                Section("Videos") {
                    rows.forEach { (id, title, mb) ->
                        // Tap plays the video; Remove takes only its audio off the phone.
                        ListRow(
                            title, value = mb?.let(::sizeLabel),
                            onClick = if (id in titles) ({ nav.openVideo(id) }) else null,
                            trailing = { RowAction("Remove", { app.audio.remove(id) }) },
                        )
                    }
                }
            }
        }
    }
    if (confirmAll) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        SmoothSheet(onDismissRequest = { confirmAll = false }, sheetState = sheet) {
            Column {
                ConfirmStep(
                    "Remove all saved audio?", "${sizeLabel(total)} is freed. The videos stay; they play from YouTube again.",
                    "Remove all", "Keep it", onBack = { confirmAll = false },
                ) { app.audio.removeAll(); confirmAll = false }
            }
        }
    }
}
