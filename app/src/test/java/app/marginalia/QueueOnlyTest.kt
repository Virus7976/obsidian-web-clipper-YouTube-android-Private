package app.marginalia

import app.obsi.core.data.Highlight
import app.marginalia.data.SavedVideo
import app.marginalia.data.VideoMeta
import org.junit.Assert.assertEquals
import org.junit.Test

/** A video queued from a playlist stays out of the library until you use it. */
class QueueOnlyTest {
    private val queued = SavedVideo(meta = VideoMeta("a", "t", "c", durationSec = 600), playlistId = SavedVideo.QUEUE_ONLY)

    @Test fun aQueuedVideoYouHaveNotUsedStaysOutOfTheLibrary() {
        assertEquals(SavedVideo.QUEUE_ONLY, queued.keptIfUsed().playlistId)
        assertEquals(SavedVideo.QUEUE_ONLY, queued.copy(positionSec = 30.0).keptIfUsed().playlistId)
    }

    @Test fun watchingAMinuteHighlightingOrFinishingMovesItToTheLibrary() {
        assertEquals("", queued.copy(positionSec = 61.0).keptIfUsed().playlistId)
        assertEquals("", queued.copy(highlights = listOf(Highlight("h", 1.0, 2.0, "x"))).keptIfUsed().playlistId)
        assertEquals("", queued.copy(doneAt = 5L).keptIfUsed().playlistId)
        assertEquals("", queued.copy(clippedAt = 5L).keptIfUsed().playlistId)
    }

    @Test fun anImportedPlaylistVideoIsLeftAlone() {
        val inPlaylist = queued.copy(playlistId = "pl-x", positionSec = 120.0)
        assertEquals("pl-x", inPlaylist.keptIfUsed().playlistId)
    }
}
