package app.marginalia

import app.marginalia.data.VideoMeta
import org.junit.Assert.assertEquals
import org.junit.Test

class RealAuthorSaveTest {
    private val reupload = VideoMeta("abcdefghijk", "The Meaning of Life", author = "Wisdom Clips", published = "2024-01-02")

    @Test fun keepsTheChannelApart() {
        val m = withAuthor(reupload, "Jordan Peterson", "credit", "", "")
        assertEquals("Jordan Peterson", m.author)
        assertEquals("Wisdom Clips", m.channel)
        assertEquals("Wisdom Clips", m.uploader)
        assertEquals("2024-01-02", m.published)
        assertEquals("", m.uploaded)
    }

    @Test fun anOriginalsDateBecomesThePublishDate() {
        val m = withAuthor(reupload, "Jordan Peterson", "original", "https://www.youtube.com/watch?v=AAAAAAAAAAA", "2018-05-06")
        assertEquals("2018-05-06", m.published)
        assertEquals("2024-01-02", m.uploaded)
        // Found again later: the upload date is not lost.
        val again = withAuthor(m, "Jordan Peterson", "original", m.original, "2018-05-06")
        assertEquals("2024-01-02", again.uploaded)
        assertEquals("Wisdom Clips", again.channel)
    }

    @Test fun oldVideosUseTheAuthorAsTheChannel() {
        assertEquals("Wisdom Clips", reupload.uploader)
    }
}
