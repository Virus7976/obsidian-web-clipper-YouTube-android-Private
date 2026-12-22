package app.marginalia

import app.marginalia.data.MusicLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicLinkTest {
    @Test fun songLinksFromMusicAppsAreKnown() {
        assertTrue(MusicLink.isMusicLink("Listen to this https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=abc"))
        assertTrue(MusicLink.isMusicLink("https://music.apple.com/us/album/blinding-lights/1499378108?i=1499378615"))
        assertTrue(MusicLink.isMusicLink("https://soundcloud.com/artist/track"))
        assertTrue(MusicLink.isMusicLink("https://someband.bandcamp.com/track/song"))
        assertFalse(MusicLink.isMusicLink("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(MusicLink.isMusicLink("https://example.com/spotify.com/track"))
        assertFalse(MusicLink.isMusicLink("just words"))
    }

    @Test fun songLinkGivesTheYouTubeVideo() {
        val body = """{"entityUniqueId":"SPOTIFY_SONG::1","entitiesByUniqueId":{"SPOTIFY_SONG::1":{"title":"Blinding Lights","artistName":"The Weeknd"}},
            "linksByPlatform":{"spotify":{"url":"https://open.spotify.com/track/1"},"youtube":{"url":"https://www.youtube.com/watch?v=4NRXx6U8ABQ"}}}"""
        assertEquals(MusicLink.Found("4NRXx6U8ABQ", "Blinding Lights The Weeknd"), MusicLink.fromOdesli(body))
    }

    @Test fun songLinkWithNoYouTubeStillGivesWordsToSearch() {
        val body = """{"entityUniqueId":"A::1","entitiesByUniqueId":{"A::1":{"title":"Song","artistName":"Singer"}},"linksByPlatform":{}}"""
        assertEquals(MusicLink.Found(null, "Song Singer"), MusicLink.fromOdesli(body))
        assertEquals(MusicLink.Found(), MusicLink.fromOdesli("not json"))
    }

    @Test fun aSpotifyPageGivesNameAndSinger() {
        val html = """<html><head><meta property="og:title" content="Blinding Lights"/>
            <meta property="og:description" content="The Weeknd · After Hours · Song · 2019"/></head></html>"""
        assertEquals("Blinding Lights The Weeknd", MusicLink.fromPage(html).words)
    }

    @Test fun appleMusicTitlesLoseTheAppsWords() {
        val html = """<meta name="og:title" content="&lrm;Blinding Lights - Song by The Weeknd - Apple Music">"""
        assertEquals("Blinding Lights The Weeknd", MusicLink.clean("\u200EBlinding Lights - Song by The Weeknd - Apple Music"))
        assertEquals("Blinding Lights The Weeknd", MusicLink.fromPage(html).words)
    }

    @Test fun theSingerIsNotSaidTwice() {
        assertEquals("Blinding Lights The Weeknd", MusicLink.words("Blinding Lights The Weeknd", "The Weeknd"))
        assertEquals(null, MusicLink.words("  ", "Singer"))
    }
}
