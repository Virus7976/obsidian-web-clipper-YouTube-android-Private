package app.marginalia.ui

import android.provider.Settings
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One step a sideways swipe on a button takes, with the plain name screen readers offer for it. */
class StepAction(val label: String, val run: () -> Unit)

/** The phone's "Remove animations" is on: things act at once and do not slide. */
@Composable
internal fun reduceMotionOn(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
}

/**
 * Swipe a button sideways to step: left for [next], right for [back]. The button leans after your finger, a
 * tick says the step is ready, and it springs back when you let go. A tap still does what it did, and a short
 * drag that does not reach the line does nothing. Screen readers get both steps in the button's actions menu.
 */
internal fun Modifier.swipeStep(back: StepAction?, next: StepAction?): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val still = reduceMotionOn()
    val scope = rememberCoroutineScope()
    val line = with(LocalDensity.current) { SwipeStep.LINE_DP.dp.toPx() }
    var pulled by remember { mutableFloatStateOf(0f) }
    var armed by remember { mutableIntStateOf(0) }
    val backNow by rememberUpdatedState(back)
    val nextNow by rememberUpdatedState(next)
    val state = rememberDraggableState { d ->
        val p = pulled + d
        pulled = when {
            p > 0 && backNow == null -> 0f
            p < 0 && nextNow == null -> 0f
            else -> p
        }
        val side = SwipeStep.side(pulled, line)
        if (side != armed) {
            if (side != 0) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            armed = side
        }
    }
    val actions = listOfNotNull(back, next).map { a -> CustomAccessibilityAction(a.label) { a.run(); true } }
    this
        .semantics { if (actions.isNotEmpty()) customActions = actions }
        .graphicsLayer { if (!still) translationX = SwipeStep.lean(pulled, line) }
        .draggable(
            state = state,
            orientation = Orientation.Horizontal,
            enabled = back != null || next != null,
            onDragStopped = {
                when (SwipeStep.side(pulled, line)) {
                    1 -> backNow?.run?.invoke()
                    -1 -> nextNow?.run?.invoke()
                }
                armed = 0
                val from = pulled
                if (still) pulled = 0f
                else scope.launch { animate(from, 0f, animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f)) { v, _ -> pulled = v } }
            },
        )
}

/**
 * A small round button like the core's RoundButton, with a second move: hold it for [onHold]. The hold is
 * also in the button's actions menu as [holdLabel], so it is never the only way.
 */
@Composable
internal fun HoldRoundButton(icon: ImageVector, description: String, holdLabel: String, onHold: () -> Unit, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .semantics { customActions = listOf(CustomAccessibilityAction(holdLabel) { onHold(); true }) }
                .combinedClickable(onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onHold() }, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, description, Modifier.size(22.dp)) }
    }
}

/** The numbers behind [swipeStep], kept apart so they can be tested. */
object SwipeStep {
    /** How far, in dp, you must drag before the step is ready. */
    const val LINE_DP = 40f

    /** 1 when dragged right past the line (back), -1 when dragged left past it (next), else 0. */
    fun side(pulled: Float, line: Float): Int = when {
        line <= 0f -> 0
        pulled >= line -> 1
        pulled <= -line -> -1
        else -> 0
    }

    /** How far the button leans: half the drag up to the line, then much less, so it feels held. Never past [line]. */
    fun lean(pulled: Float, line: Float): Float {
        if (line <= 0f) return 0f
        val a = abs(pulled)
        val shown = if (a <= line) a * 0.5f else (line * 0.5f + (a - line) * 0.12f).coerceAtMost(line)
        return if (pulled < 0) -shown else shown
    }
}

/** Where the next and previous chapter or highlight is, from where the video is now. Times in seconds. */
object Steps {
    /** The start of the first chapter after the one playing, or null at the last one. */
    fun nextChapter(starts: List<Double>, at: Double): Double? = starts.sorted().firstOrNull { it > at + 0.5 }

    /**
     * Like a music player's back button: a few seconds into a chapter goes to its start; near its start goes
     * to the chapter before. Null when there is nothing before.
     */
    fun previousChapter(starts: List<Double>, at: Double): Double? {
        val s = starts.sorted()
        val i = s.indexOfLast { it <= at + 0.5 }
        if (i < 0) return null
        if (at - s[i] > RESTART_SEC) return s[i]
        return s.getOrNull(i - 1)
    }

    /** The first highlight that starts after now. Just past one you jumped to, it is the one after that. */
    fun nextHighlight(starts: List<Double>, at: Double): Double? = starts.sorted().firstOrNull { it > at + 1.0 }

    /** Like [previousChapter]: a few seconds into a highlight goes to its start; right at its start goes to the one before. */
    fun previousHighlight(starts: List<Double>, at: Double): Double? = starts.sorted().lastOrNull { it < at - RESTART_SEC }

    /** Seconds into a chapter or highlight after which back goes to its own start. */
    const val RESTART_SEC = 3.0
}
