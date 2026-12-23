package app.marginalia

import app.marginalia.ui.QueueUndo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueUndoTest {
    @Test fun putsTheOneBackAtItsPlace() {
        assertEquals(listOf("a", "b", "c"), QueueUndo.putBack(listOf("a", "c"), "b", 1, null))
    }

    @Test fun keepsWhatChangedSince() {
        // "d" was queued after the remove and "a" was played: both changes stay, only "b" comes back.
        assertEquals(listOf("c", "b", "d"), QueueUndo.putBack(listOf("c", "d"), "b", 1, "a"))
    }

    @Test fun aPlaceNowPastTheEndGoesLast() {
        assertEquals(listOf("a", "z"), QueueUndo.putBack(listOf("a"), "z", 5, null))
    }

    @Test fun leavesTheQueueAloneWhenUndoHasNothingToDo() {
        assertNull(QueueUndo.putBack(listOf("a", "b"), "b", 1, null))
        assertNull(QueueUndo.putBack(listOf("a"), "b", 1, "b"))
        assertNull(QueueUndo.putBack(listOf("a"), "b", -1, null))
    }
}
