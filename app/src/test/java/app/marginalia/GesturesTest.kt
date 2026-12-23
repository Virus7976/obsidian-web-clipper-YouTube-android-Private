package app.marginalia

import app.marginalia.ui.Steps
import app.marginalia.ui.SwipeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GesturesTest {
    private val chapters = listOf(0.0, 60.0, 120.0)

    @Test fun nextChapterIsTheOneAfterThePlayingOne() {
        assertEquals(60.0, Steps.nextChapter(chapters, 10.0)!!, 0.0)
        // Just jumped to a chapter: next is the one after it, not the same one again.
        assertEquals(120.0, Steps.nextChapter(chapters, 60.0)!!, 0.0)
        assertNull(Steps.nextChapter(chapters, 130.0))
    }

    @Test fun previousChapterRestartsThenStepsBack() {
        // Well into a chapter: back to its start.
        assertEquals(60.0, Steps.previousChapter(chapters, 90.0)!!, 0.0)
        // Near its start: the chapter before.
        assertEquals(0.0, Steps.previousChapter(chapters, 61.0)!!, 0.0)
        // At the very start of the first chapter there is nothing before.
        assertNull(Steps.previousChapter(chapters, 1.0))
        assertEquals(0.0, Steps.previousChapter(chapters, 30.0)!!, 0.0)
    }

    @Test fun chaptersOutOfOrderStillStepInTime() {
        assertEquals(60.0, Steps.nextChapter(listOf(120.0, 0.0, 60.0), 10.0)!!, 0.0)
    }

    @Test fun highlightsStepAroundNow() {
        val hs = listOf(30.0, 10.0, 50.0)
        assertEquals(30.0, Steps.nextHighlight(hs, 12.0)!!, 0.0)
        // Sitting on one you jumped to: the next is the one after it.
        assertEquals(50.0, Steps.nextHighlight(hs, 30.0)!!, 0.0)
        assertNull(Steps.nextHighlight(hs, 55.0))
        assertEquals(10.0, Steps.previousHighlight(hs, 31.0)!!, 0.0)
        assertEquals(30.0, Steps.previousHighlight(hs, 40.0)!!, 0.0)
        assertNull(Steps.previousHighlight(hs, 11.0))
        assertNull(Steps.nextHighlight(emptyList(), 0.0))
    }

    @Test fun swipeStepNeedsTheLine() {
        assertEquals(0, SwipeStep.side(39f, 40f))
        assertEquals(1, SwipeStep.side(40f, 40f))
        assertEquals(-1, SwipeStep.side(-45f, 40f))
        assertEquals(0, SwipeStep.side(100f, 0f))
    }

    @Test fun leanFollowsHalfThenHolds() {
        assertEquals(10f, SwipeStep.lean(20f, 40f), 0.001f)
        assertEquals(-10f, SwipeStep.lean(-20f, 40f), 0.001f)
        // Past the line it moves much less, and never past the line.
        assertEquals(20f + 60f * 0.12f, SwipeStep.lean(100f, 40f), 0.001f)
        assertEquals(40f, SwipeStep.lean(10_000f, 40f), 0.001f)
        assertEquals(0f, SwipeStep.lean(50f, 0f), 0.001f)
    }
}
