package app.marginalia.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Alignment
import app.obsi.core.ui.ObsiSnackbar
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.marginalia.data.PlayerTricks
import app.obsi.core.player.IntroLearn
import app.obsi.core.ui.BackRow
import app.obsi.core.ui.ListRow
import app.obsi.core.ui.RowAction
import app.obsi.core.ui.Section
import app.obsi.core.ui.ShortcutsSheet
import app.obsi.core.ui.undoNotice

/**
 * Settings > Shortcuts and skips: picking up at the sentence, volume keys, the intros learned per channel,
 * and the keyboard shortcuts list.
 */
@Composable
fun PlayerTricksPage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val sentence by PlayerTricks.sentenceResume.collectAsState()
    val volume by PlayerTricks.volumeKeys.collectAsState()
    val book by PlayerTricks.book.collectAsState()
    var keys by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
            ),
        ) {
            item("head") { BackRow("Shortcuts and skips", onBack) }
            item("play") {
                Section("Playing") {
                    ListRow(
                        "Pick up at the sentence", "Back after a few minutes, a video starts at the beginning of the sentence you were in.",
                        onClick = { PlayerTricks.setSentenceResume(!sentence) },
                        trailing = { Switch(sentence, { PlayerTricks.setSentenceResume(it) }) },
                    )
                    ListRow(
                        "Volume keys go to highlights", "In a video with highlights, volume down goes to the next one and up to the one before. Volume works as usual everywhere else.",
                        onClick = { PlayerTricks.setVolumeKeys(!volume) },
                        trailing = { Switch(volume, { PlayerTricks.setVolumeKeys(it) }) },
                    )
                    ListRow("Keyboard shortcuts", "Space, J, K, L and more, like YouTube. Press ? in a video.", icon = Icons.Rounded.Keyboard, onClick = { keys = true })
                }
            }
            item("intros") {
                Section(
                    "Skipped intros",
                    footer = if (book.rules.isEmpty()) "Jump past the start of two videos from one channel to about the same second, and ObsiTube offers to do it for you."
                    else "Each skip shows Undo. Play an intro twice with Undo and its channel stops skipping.",
                ) {
                    if (book.rules.isEmpty()) ListRow("None yet")
                    book.rules.sortedBy { it.channel.lowercase() }.forEach { rule ->
                        ListRow(
                            rule.channel, "Skips the first ${IntroLearn.time(rule.sec)}",
                            trailing = {
                                RowAction("Stop", {
                                    PlayerTricks.remove(scope, rule.channel)
                                    scope.undoNotice(snackbar, "Stopped skipping the intro on ${rule.channel}") { PlayerTricks.restore(scope, rule) }
                                })
                            },
                        )
                    }
                }
            }
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(WindowInsets.navigationBars.asPaddingValues()),
        ) { ObsiSnackbar(it) }
    }
    if (keys) ShortcutsSheet(onDismiss = { keys = false })
}
