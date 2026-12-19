package app.marginalia

import app.marginalia.data.SavedVideo
import app.marginalia.data.VideoMeta
import app.marginalia.data.combineSynced
import app.marginalia.data.mergeSynced
import app.marginalia.data.syncedVideos
import app.obsi.core.data.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sync file in the vault leaves out what YouTube gives again, and nothing here is lost for it. */
class SyncSmallTest {
    private val full = SavedVideo(
        meta = VideoMeta("a", "Title", "Author", description = "A long description ".repeat(50), durationSec = 600),
        chapters = listOf(Chapter(0.0, "Intro"), Chapter(60.0, "Main")),
    )

    @Test fun theSyncedCopyHasNoDescriptionOrChapters() {
        val sent = syncedVideos(listOf(full)).single()
        assertEquals("", sent.meta.description)
        assertTrue(sent.chapters.isEmpty())
        assertEquals("Title", sent.meta.title)
    }

    @Test fun aVideoWithNothingToLeaveOutIsTheSameObject() {
        val bare = SavedVideo(meta = VideoMeta("b", "t", "c"))
        assertSame(bare, syncedVideos(listOf(bare)).single())
    }

    @Test fun takingInAnotherPhonesCopyKeepsOurDescriptionAndChapters() {
        val theirs = syncedVideos(listOf(full.copy(positionSec = 42.0, playedAt = 900))).single()
        val merged = mergeSynced(listOf(theirs), listOf(full)).single()
        assertEquals(full.meta.description, merged.meta.description)
        assertEquals(full.chapters, merged.chapters)
        assertEquals(42.0, merged.positionSec, 0.0)
    }

    @Test fun joiningKeepsWhicheverCopyHasThem() {
        val stripped = syncedVideos(listOf(full)).single().copy(playedAt = 500)
        val joined = combineSynced(stripped, full)
        assertEquals(full.meta.description, joined.meta.description)
        assertEquals(full.chapters, joined.chapters)
    }
}
