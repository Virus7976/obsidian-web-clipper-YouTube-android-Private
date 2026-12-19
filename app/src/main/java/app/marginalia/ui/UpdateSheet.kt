package app.marginalia.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.obsi.core.ui.Caption
import app.obsi.core.ui.MarkdownText
import app.obsi.core.ui.PillButton
import app.obsi.core.ui.PillTone
import app.obsi.core.ui.SheetHeader
import app.obsi.core.ui.SmoothSheet
import app.obsi.core.ui.Space
import app.obsi.core.update.UpdateState

/**
 * A new release was found (for example a playback fix): say so right away, in a sheet with what is new.
 * "Not now" keeps it away for a day; Settings still shows it and can install it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatePopUp() {
    val app = LocalApp.current
    val update by app.updates.state.collectAsState()
    var closed by remember { mutableStateOf<String?>(null) }
    val info = (update as? UpdateState.Available)?.takeIf { !it.skipped }?.info
    if (info != null && closed != info.version) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        SmoothSheet(onDismissRequest = { closed = info.version }, sheetState = sheet) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = Space.l, end = Space.l, bottom = Space.l)) {
                SheetHeader("Update ready", subtitle = "Version ${info.version}")
                val notes = info.notes.trim()
                if (notes.isNotBlank()) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = Space.s)) {
                        MarkdownText(notes)
                    }
                } else Caption("A new version is ready.")
                Spacer(Modifier.height(Space.m))
                PillButton("Install", { closed = info.version; app.updates.installFlow(info) })
                remember(info) { app.updates.dataNote(info) }?.let { Caption(it) }
                Spacer(Modifier.height(Space.s))
                PillButton("Not now", { closed = info.version; app.updates.ignore(info) }, tone = PillTone.Quiet)
            }
        }
    }
}
