package app.marginalia

import app.marginalia.data.AudioCache
import app.marginalia.data.Channel
import app.marginalia.data.ChannelVideo
import app.marginalia.data.FeedState
import app.marginalia.data.FeedStore
import app.marginalia.data.SavedVideo
import app.marginalia.data.VideoMeta
import app.marginalia.data.YouTube
import app.marginalia.data.insertAt
import app.marginalia.data.mergeSynced
import app.marginalia.data.syncedVideos
import app.marginalia.data.upsertedAll
import app.marginalia.data.watchedTimes
import app.marginalia.obsidian.AutoClip
import app.marginalia.ui.PlaylistGone
import app.marginalia.ui.queueShown
import app.marginalia.ui.whenPlaylistGoes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditFixesTest {
    @Test fun anElevenLetterWordIsASearchNotAVideo() {
        assertNull(YouTube.extractId("programming"))
        assertNull(YouTube.extractId("Programming"))
        assertFalse(YouTube.isBareId("programming"))
    }

    @Test fun aRealBareIdStillOpens() {
        assertEquals("dQw4w9WgXcQ", YouTube.extractId("dQw4w9WgXcQ"))
        assertTrue(YouTube.isBareId("abc_defghij"))
        assertTrue(YouTube.isBareId("abcDefGhijk"))
        assertEquals("programming", YouTube.extractId("https://youtu.be/programming"))
    }

    private fun vid(id: String, playlistId: String = "") = SavedVideo(meta = VideoMeta(id, "t", "c", durationSec = 600), playlistId = playlistId)

    @Test fun queueOnlyVideosStayOffTheOtherPhone() {
        val local = listOf(vid("a"), vid("q", SavedVideo.QUEUE_ONLY))
        assertEquals(listOf("a"), syncedVideos(local).map { it.meta.id })
        // The other phone's list does not have the queue-only one, and it must not be deleted here.
        val merged = mergeSynced(listOf(vid("a"), vid("b")), local)
        assertEquals(listOf("a", "b", "q"), merged.map { it.meta.id })
        // The other phone has it in its library: that wins.
        assertEquals(listOf("q"), mergeSynced(listOf(vid("q")), local).map { it.meta.id })
        assertEquals("", mergeSynced(listOf(vid("q")), local).single().playlistId)
    }

    @Test fun undoPutsAVideoBackInItsPlace() {
        assertEquals(listOf("a", "x", "b"), insertAt(listOf("a", "b"), "x", 1))
        assertEquals(listOf("a", "x"), insertAt(listOf("a"), "x", 5))
        assertEquals(listOf("x", "a"), insertAt(listOf("a", "x"), "x", 0))
    }

    @Test fun watchCountReadsLikeVideos() {
        assertEquals("", watchedTimes(0))
        assertEquals("Watched once", watchedTimes(1))
        assertEquals("Watched 3 times", watchedTimes(3))
    }

    @Test fun manyVideosGoInWithOneChange() {
        val out = upsertedAll(listOf(vid("a"), vid("b")), listOf(vid("c"), vid("a", "pl-x"), vid("c")), 7L)
        assertEquals(listOf("c", "a", "b"), out.map { it.meta.id })
        assertEquals(7L, out.first().updatedAt)
        assertEquals("pl-x", out[1].playlistId)
    }

    @Test fun deletingAPlaylistKeepsWhatYouUsed() {
        val pid = "pl-x"
        assertEquals(PlaylistGone.Keep, whenPlaylistGoes(vid("a"), pid, false, false))
        assertEquals(PlaylistGone.Remove, whenPlaylistGoes(vid("a", pid), pid, false, false))
        assertEquals(PlaylistGone.ToLibrary, whenPlaylistGoes(vid("a", pid), pid, true, false))
        assertEquals(PlaylistGone.ToLibrary, whenPlaylistGoes(vid("a", pid).copy(doneAt = 1L), pid, false, false))
        assertEquals(PlaylistGone.ToLibrary, whenPlaylistGoes(vid("a", pid).copy(tags = listOf("t")), pid, false, false))
        assertEquals(PlaylistGone.ToQueue, whenPlaylistGoes(vid("a", pid), pid, false, true))
    }

    @Test fun theQueueBadgeCountsOnlyRowsItCanShow() {
        assertEquals(1, queueShown(listOf("a", "gone"), listOf(vid("a"))))
        assertEquals(0, queueShown(emptyList(), listOf(vid("a"))))
    }

    @Test fun aCheckWhereEveryChannelFailedDoesNotSayUpdated() {
        val c = Channel("u", "n")
        val old = FeedState(listOf(ChannelVideo(VideoMeta("a", "t", "c"), channelUrl = "u")), updatedAt = 5L)
        val failed = FeedStore.afterRefresh(old, listOf(c), listOf(null), 99L)
        assertEquals(5L, failed.updatedAt)
        assertEquals(listOf("a"), failed.items.map { it.meta.id })
        val worked = FeedStore.afterRefresh(old, listOf(c), listOf(listOf(ChannelVideo(VideoMeta("b", "t", "c"), channelUrl = "u"))), 99L)
        assertEquals(99L, worked.updatedAt)
        assertEquals(listOf("b"), worked.items.map { it.meta.id })
    }

    @Test fun saveProgressIsSentEveryPercentNotEveryPiece() {
        assertFalse(AudioCache.progressWorthShowing(0.10f, 0.105f))
        assertTrue(AudioCache.progressWorthShowing(0.10f, 0.11f))
        assertTrue(AudioCache.progressWorthShowing(0.995f, 1f))
        assertTrue(AudioCache.progressWorthShowing(-1f, 0f))
        assertEquals("Saved 3 videos for offline.", AudioCache.saveAllMessage(3, 3))
        assertEquals("Saved 1 of 3 for offline. Try again for the rest.", AudioCache.saveAllMessage(1, 3))
    }

    @Test fun aFailedAutoSaveIsTriedAgain() {
        assertTrue(AutoClip.worked(null))
        assertTrue(AutoClip.worked("Saved x to Obsidian."))
        assertTrue(AutoClip.worked(AutoClip.ASK))
        assertFalse(AutoClip.worked("Auto-save failed. Phone full."))
        assertFalse(AutoClip.worked("Auto-save skipped: could not read your vault."))
    }
}
