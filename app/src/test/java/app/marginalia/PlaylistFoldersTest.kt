package app.marginalia

import app.marginalia.data.ChannelVideo
import app.marginalia.data.FeedState
import app.marginalia.data.FeedStore
import app.marginalia.data.SavedVideo
import app.marginalia.data.VideoMeta
import app.marginalia.data.Channel
import app.marginalia.ui.playlistVideos
import app.obsi.core.data.Playlist
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistFoldersTest {
    private fun v(id: String, title: String, author: String, sec: Int = 0, done: Boolean = false) =
        SavedVideo(VideoMeta(id, title, author, durationSec = sec), doneAt = if (done) 1L else 0L)

    private val videos = listOf(v("a", "Zebra", "Mo", 300, done = true), v("b", "apple", "Al", 100), v("c", "Mango", "Zed", 200))

    @Test fun videosInAPlaylistFollowItsSort() {
        val p = Playlist("p", "P", videoIds = listOf("a", "b", "c", "gone"))
        assertEquals(listOf("a", "b", "c"), playlistVideos(p, videos).map { it.meta.id })
        assertEquals(listOf("b", "c", "a"), playlistVideos(p.copy(sort = "title"), videos).map { it.meta.id })
        assertEquals(listOf("b", "a", "c"), playlistVideos(p.copy(sort = "channel"), videos).map { it.meta.id })
        assertEquals(listOf("b", "c", "a"), playlistVideos(p.copy(sort = "length"), videos).map { it.meta.id })
        // Not watched first, otherwise in the playlist's own order.
        assertEquals(listOf("b", "c", "a"), playlistVideos(p.copy(sort = "unwatched"), videos).map { it.meta.id })
    }

    @Test fun aHiddenFeedVideoStaysHiddenAfterACheck() {
        val ch = Channel("u1", "One")
        fun cv(id: String) = ChannelVideo(VideoMeta(id, id, "One"), channelUrl = "u1")
        val old = FeedState(listOf(cv("x"), cv("y")), 1L, hidden = listOf("x", "gone"))
        val after = FeedStore.afterRefresh(old, listOf(ch), listOf(listOf(cv("x"), cv("z"))), 5L)
        assertEquals(listOf("x"), after.hidden)
        assertEquals(5L, after.updatedAt)
    }
}
