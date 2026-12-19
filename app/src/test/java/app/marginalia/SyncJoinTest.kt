package app.marginalia

import app.marginalia.data.SavedVideo
import app.marginalia.data.VideoMeta
import app.marginalia.data.combineSynced
import app.marginalia.data.withGoneMarks
import app.obsi.core.data.Highlight
import org.junit.Assert.assertEquals
import org.junit.Test

/** Two phones' copies of one video join: a highlight made on one is not lost because the other played on. */
class SyncJoinTest {
    private val base = SavedVideo(meta = VideoMeta("a", "t", "c", durationSec = 600))
    private fun h(id: String, at: Double) = Highlight(id, at, at + 1, "words $id")

    @Test fun aHighlightFromThePhoneThatPlayedEarlierStays() {
        val phoneA = base.copy(highlights = listOf(h("x", 10.0)), positionSec = 20.0, playedAt = 100)
        val phoneB = base.copy(positionSec = 300.0, playedAt = 500)
        val joined = combineSynced(phoneB, phoneA)
        assertEquals(listOf("x"), joined.highlights.map { it.id })
        assertEquals(300.0, joined.positionSec, 0.0)
        // The same whichever way round it runs.
        assertEquals(joined.highlights, combineSynced(phoneA, phoneB).highlights)
        assertEquals(300.0, combineSynced(phoneA, phoneB).positionSec, 0.0)
    }

    @Test fun aRemovedHighlightDoesNotComeBack() {
        val old = base.copy(highlights = listOf(h("x", 10.0), h("y", 20.0)))
        val removed = withGoneMarks(old, old.copy(highlights = listOf(h("y", 20.0))), now = 1_000)
        assertEquals(setOf("x"), removed.goneHighlights.keys)
        val joined = combineSynced(removed.copy(updatedAt = 1_000), old)
        assertEquals(listOf("y"), joined.highlights.map { it.id })
        // An undo takes the mark away again.
        val undone = withGoneMarks(removed, removed.copy(highlights = removed.highlights + h("x", 10.0)), now = 2_000)
        assertEquals(emptySet<String>(), undone.goneHighlights.keys)
    }
}
