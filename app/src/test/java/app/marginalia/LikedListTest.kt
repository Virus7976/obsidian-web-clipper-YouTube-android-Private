package app.marginalia

import app.marginalia.data.LikedList
import app.marginalia.data.LikedVideo
import app.obsi.core.youtube.Rating
import app.obsi.core.youtube.YouTubeAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Liked list: rating, Unlike and Undo, what waits to be sent, and joining the account's list from YouTube. */
class LikedListTest {
    private fun v(id: String, title: String = "Video $id") = LikedVideo(id, title, "Chan")
    private fun yt(id: String) = YouTubeAuth.Video(id, "Remote $id", "Remote chan", 60)

    @Test fun aLikeGoesToTheTopAndDislikeIsNotInLiked() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, now = 100, sent = false, queued = true)
        l = LikedList.rate(l, v("b"), Rating.LIKE, now = 200, sent = false, queued = true)
        l = LikedList.rate(l, v("c"), Rating.DISLIKE, now = 300, sent = false, queued = true)
        assertEquals(listOf("b", "a"), LikedList.liked(l).map { it.id })
        assertEquals(Rating.DISLIKE, LikedList.ratingOf(l, "c"))
        assertEquals(Rating.NONE, LikedList.ratingOf(l, "zz"))
        // Liking a disliked one makes it a like.
        l = LikedList.rate(l, v("c"), Rating.LIKE, now = 400, sent = false, queued = true)
        assertEquals(listOf("c", "b", "a"), LikedList.liked(l).map { it.id })
    }

    @Test fun likingAgainKeepsItsPlace() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 100, sent = true, queued = false)
        l = LikedList.rate(l, v("a"), Rating.LIKE, 999, sent = true, queued = false)
        assertEquals(100L, l.single().at)
    }

    @Test fun takingBackALikeYouTubeNeverHadLeavesNoMark() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 100, sent = false, queued = false)
        l = LikedList.rate(l, v("a"), Rating.NONE, 200, sent = false, queued = false)
        assertTrue(l.isEmpty())
    }

    @Test fun takingBackASentLikeWaitsUntilYouTubeHears() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 100, sent = true, queued = false)
        val (after, was) = LikedList.unlike(l, "a", 200)
        assertNotNull(was)
        assertTrue(LikedList.liked(after).isEmpty())
        assertEquals(Rating.NONE, LikedList.ratingOf(after, "a"))
        assertEquals(listOf("a"), LikedList.queued(after).map { it.id })
        l = LikedList.markSent(after, "a", Rating.NONE)
        assertTrue(l.isEmpty())
    }

    @Test fun undoPutsTheLikeBackAtItsOldPlace() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 100, sent = true, queued = false)
        l = LikedList.rate(l, v("b"), Rating.LIKE, 200, sent = true, queued = false)
        val (after, was) = LikedList.unlike(l, "a", 300)
        val (back, sendAgain) = LikedList.undo(after, was!!)
        assertEquals(listOf("b", "a"), LikedList.liked(back).map { it.id })
        assertEquals(100L, back.first { it.id == "a" }.at)
        // The removal was never sent, so nothing has to go to YouTube again.
        assertFalse(sendAgain)
        assertTrue(LikedList.queued(back).none { it.id == "a" && it.rating == Rating.NONE.word })
    }

    @Test fun undoAfterTheRemovalWasSentLikesItAgainOnYouTube() {
        val l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 100, sent = true, queued = false)
        val (after, was) = LikedList.unlike(l, "a", 200)
        val sent = LikedList.markSent(after, "a", Rating.NONE)
        val (back, sendAgain) = LikedList.undo(sent, was!!)
        assertTrue(sendAgain)
        assertEquals(listOf("a"), LikedList.queued(back).map { it.id })
    }

    @Test fun undoDoesNothingWhenRatedAgainSince() {
        val l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 100, sent = true, queued = false)
        val (after, was) = LikedList.unlike(l, "a", 200)
        val disliked = LikedList.rate(after, v("a"), Rating.DISLIKE, 300, sent = false, queued = true)
        val (back, _) = LikedList.undo(disliked, was!!)
        assertEquals(Rating.DISLIKE, LikedList.ratingOf(back, "a"))
    }

    @Test fun likesMadeSignedOutWaitForTheOffer() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 100, sent = false, queued = false)
        l = LikedList.rate(l, v("b"), Rating.LIKE, 200, sent = false, queued = true)
        assertEquals(listOf("a"), LikedList.waiting(l).map { it.id })
        assertEquals(listOf("b"), LikedList.queued(l).map { it.id })
    }

    @Test fun mergeAddsLikesFromYouTubeInTheirOrderAndMarksKnownOnesSent() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 1_000, sent = false, queued = true)
        l = LikedList.mergeRemote(l, listOf(yt("x"), yt("a"), yt("y")), complete = true, now = 5_000)
        assertEquals(listOf("x", "a", "y"), LikedList.liked(l).map { it.id })
        val a = l.first { it.id == "a" }
        assertTrue(a.sent)
        assertFalse(a.queued)
        assertEquals("Video a", a.title)
        assertEquals("Remote x", l.first { it.id == "x" }.title)
    }

    @Test fun mergeNeverBringsBackALikeTakenBackHere() {
        var l = LikedList.mergeRemote(emptyList(), listOf(yt("a")), complete = true, now = 5_000)
        l = LikedList.unlike(l, "a", 6_000).first
        // YouTube has not heard yet, so it still lists it.
        l = LikedList.mergeRemote(l, listOf(yt("a")), complete = true, now = 7_000)
        assertTrue(LikedList.liked(l).isEmpty())
        assertEquals(listOf("a"), LikedList.queued(l).map { it.id })
    }

    @Test fun aLikeTakenBackOnYouTubeGoesOnlyWhenTheWholeListWasRead() {
        var l = LikedList.mergeRemote(emptyList(), listOf(yt("a"), yt("b")), complete = true, now = 5_000)
        val part = LikedList.mergeRemote(l, listOf(yt("a")), complete = false, now = 6_000)
        assertEquals(setOf("a", "b"), LikedList.liked(part).map { it.id }.toSet())
        l = LikedList.mergeRemote(l, listOf(yt("a")), complete = true, now = 6_000)
        assertEquals(listOf("a"), LikedList.liked(l).map { it.id })
    }

    @Test fun aLikeMadeHereButNotSentIsKeptByAFullRead() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, 100, sent = false, queued = true)
        l = LikedList.mergeRemote(l, emptyList(), complete = true, now = 5_000)
        assertEquals(listOf("a"), LikedList.liked(l).map { it.id })
    }

    @Test fun statusFromTheWatchPageShowsALikeMadeOnYouTube() {
        var l = LikedList.mergeStatus(emptyList(), v("a"), Rating.LIKE, 100)
        assertEquals(Rating.LIKE, LikedList.ratingOf(l, "a"))
        assertTrue(l.single().sent)
        l = LikedList.mergeStatus(l, v("a"), Rating.NONE, 200)
        assertTrue(l.isEmpty())
        // A rating waiting to be sent wins over what YouTube still says.
        val waiting = LikedList.rate(emptyList(), v("b"), Rating.LIKE, 100, sent = false, queued = true)
        assertEquals(Rating.LIKE, LikedList.ratingOf(LikedList.mergeStatus(waiting, v("b"), Rating.NONE, 200), "b"))
    }

    @Test fun anotherAccountKeepsOnlyWhatWasRatedHere() {
        var l = LikedList.mergeRemote(emptyList(), listOf(yt("x")), complete = true, now = 5_000)
        l = LikedList.rate(l, v("a"), Rating.LIKE, 6_000, sent = true, queued = false)
        val other = LikedList.forOtherAccount(l)
        assertEquals(listOf("a"), other.map { it.id })
        assertEquals(listOf("a"), LikedList.waiting(other).map { it.id })
    }

    @Test fun sendingAgainWaitsLongerEachTime() {
        assertEquals(30_000L, LikedList.backoffMs(1))
        assertEquals(60_000L, LikedList.backoffMs(2))
        assertEquals(30L * 60 * 1000, LikedList.backoffMs(20))
    }

    @Test fun queuedRatingsGoOnlyToTheirOwnAccount() {
        var l = LikedList.rate(emptyList(), v("a"), Rating.LIKE, now = 1, sent = false, queued = true)
        l = LikedList.stamp(l, "a", "acct1")
        l = LikedList.rate(l, v("b"), Rating.LIKE, now = 2, sent = false, queued = true) // from before keys were kept
        assertEquals("acct1", l.first { it.id == "a" }.account)
        assertEquals(listOf("a", "b"), LikedList.sendable(l, "acct1").map { it.id }.sorted())
        assertEquals(listOf("b"), LikedList.sendable(l, "acct2").map { it.id })
        // Another account: nothing it had queued is sent, and the key goes.
        val other = LikedList.forOtherAccount(l)
        assertTrue(LikedList.queued(other).isEmpty())
        assertTrue(other.all { it.account.isEmpty() })
    }

    @Test fun aRefusalPutsBackOnlyThatVideo() {
        val sentA = v("a").copy(rating = Rating.LIKE.word, sent = true)
        var l = listOf(sentA, v("b").copy(rating = Rating.LIKE.word, sent = true))
        // Take the like off a; meanwhile b is unliked too.
        l = LikedList.rate(l, sentA, Rating.NONE, now = 5, sent = false, queued = true)
        l = LikedList.rate(l, l.first { it.id == "b" }, Rating.NONE, now = 6, sent = false, queued = true)
        val back = LikedList.rollback(l, "a", Rating.NONE, sentA)
        assertEquals(Rating.LIKE, LikedList.ratingOf(back, "a"))
        assertEquals("b is left as tapped", Rating.NONE.word, back.first { it.id == "b" }.rating)
        // Rated again since the refused send: the newer rating stays.
        val again = LikedList.rate(l, sentA, Rating.DISLIKE, now = 7, sent = false, queued = true)
        assertEquals(again, LikedList.rollback(again, "a", Rating.NONE, sentA))
        // Never on YouTube before: the row simply goes.
        val fresh = LikedList.rate(emptyList(), v("c"), Rating.LIKE, now = 8, sent = false, queued = true)
        assertTrue(LikedList.rollback(fresh, "c", Rating.LIKE, null).isEmpty())
    }
}
