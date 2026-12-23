package app.marginalia.ui

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.obsi.core.player.KeyRouter
import app.obsi.core.player.PlayerKeys

/**
 * Hands the keyboard to the reader while it is on show: YouTube's own shortcuts (see [PlayerKeys]), and the
 * volume keys when [volumeStep] is set. [typing] says a text box has the keyboard, so only Escape is ours.
 * [onKey] gives back false for a key it did not use (Escape with nothing open), so it goes on to the phone.
 * A key used on its way down is kept on its way up too, so nothing else sees half of it.
 */
@Composable
internal fun ReaderKeys(
    typing: () -> Boolean,
    onKey: (PlayerKeys.Decided) -> Boolean,
    volumeStep: ((dir: Int) -> Boolean)?,
) {
    val isTyping by rememberUpdatedState(typing)
    val handle by rememberUpdatedState(onKey)
    val volume by rememberUpdatedState(volumeStep)
    DisposableEffect(Unit) {
        val owner = Any()
        val held = HashSet<Int>()
        KeyRouter.set(owner) { e ->
            val code = e.keyCode
            if (e.action == KeyEvent.ACTION_UP) return@set held.remove(code)
            if (e.action != KeyEvent.ACTION_DOWN) return@set false
            val used = if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
                // Volume down goes on, like turning a page; volume up goes back.
                volume?.invoke(if (code == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1) == true
            } else {
                val d = PlayerKeys.decide(code, e.isShiftPressed, e.isCtrlPressed, e.isAltPressed, isTyping(), e.repeatCount)
                d != null && handle(d)
            }
            if (used) held += code
            used
        }
        onDispose { KeyRouter.clear(owner) }
    }
}
