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

    @Test fun aTrailerFromMoviesStaysOutEvenWhenWatchedToTheEnd() {
        val t = queued.copy(playlistId = SavedVideo.TRAILER)
        assertEquals(SavedVideo.TRAILER, t.copy(positionSec = 590.0, doneAt = 5L).keptIfUsed().playlistId)
        assertEquals("", t.copy(highlights = listOf(Highlight("h", 1.0, 2.0, "x"))).keptIfUsed().playlistId)
        assertEquals("", t.copy(tags = listOf("film")).keptIfUsed().playlistId)
        assertEquals(false, t.inLibrary)
    }

    @Test fun anImportedPlaylistVideoStaysOutUntilUsed() {
        val inPlaylist = queued.copy(playlistId = "pl-x")
        assertEquals("pl-x", inPlaylist.keptIfUsed().playlistId)
        assertEquals("pl-x", inPlaylist.copy(positionSec = 30.0).keptIfUsed().playlistId)
    }

    @Test fun anImportedPlaylistVideoReachesTheLibraryOnceUsed() {
        val inPlaylist = queued.copy(playlistId = "pl-x")
        assertEquals("", inPlaylist.copy(positionSec = 120.0).keptIfUsed().playlistId)
        assertEquals("", inPlaylist.copy(pinned = true).keptIfUsed().playlistId)
        assertEquals("", inPlaylist.copy(doneAt = 9L).keptIfUsed().playlistId)
    }

    @Test fun onlyLibraryVideosCountAsInYourLibrary() {
        val lib = queued.copy(meta = VideoMeta("b", "t", "c"), playlistId = "")
        val pl = queued.copy(meta = VideoMeta("c", "t", "c"), playlistId = "pl-x")
        assertEquals(setOf("b"), app.marginalia.data.libraryIds(listOf(queued, lib, pl)))
    }
}
