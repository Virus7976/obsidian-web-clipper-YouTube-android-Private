package app.marginalia

import app.marginalia.data.PlaylistImport
import app.marginalia.data.PlaylistImport.Way
import app.marginalia.data.YouTubeException
import app.obsi.core.youtube.YouTubeAccount
import app.obsi.core.youtube.YtJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Playlist links, and when a playlist is read as the signed-in account. No network. */
class PlaylistLinkTest {
    private val pl = "PLrAXtmErZgOeiKm4sgNOknGvNjby9efdf"

    @Test fun readsEveryShapeOfPlaylistLink() {
        val links = listOf(
            "https://www.youtube.com/playlist?list=$pl",
            "https://youtube.com/playlist?list=$pl&si=AbCdEf123456",
            "https://m.youtube.com/playlist?list=$pl",
            "https://music.youtube.com/playlist?list=$pl&feature=share",
            "https://music.youtube.com/browse/VL$pl",
            "Look at this https://www.youtube.com/playlist?feature=shared&list=$pl",
        )
        for (l in links) {
            assertEquals(l, pl, PlaylistImport.listId(l))
            assertTrue(l, PlaylistImport.isPlaylistLink(l))
        }
    }

    @Test fun likedVideosWatchLaterAndLikedMusic() {
        assertEquals("LL", PlaylistImport.listId("https://www.youtube.com/playlist?list=LL"))
        assertEquals("WL", PlaylistImport.listId("https://www.youtube.com/playlist?list=WL&si=x1"))
        assertEquals("LM", PlaylistImport.listId("https://music.youtube.com/playlist?list=LM"))
        assertTrue(PlaylistImport.isPlaylistLink("https://www.youtube.com/playlist?list=WL"))
        assertTrue(PlaylistImport.personal("LL"))
        assertTrue(PlaylistImport.personal("WL"))
        assertFalse(PlaylistImport.personal(pl))
    }

    @Test fun otherShortIdsAreNotPlaylists() {
        assertNull(PlaylistImport.listId("https://www.youtube.com/playlist?list=AB"))
        assertNull(PlaylistImport.listId("https://www.youtube.com/playlist?list="))
        assertNull(PlaylistImport.listId("https://youtu.be/dQw4w9WgXcQ"))
        assertNull(PlaylistImport.listId("https://example.com/?playlist=$pl"))
    }

    @Test fun aVideoInAPlaylistOpensTheVideo() {
        // The id is read, but the link is a video link: the video opens, as before.
        for (l in listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=$pl",
            "https://www.youtube.com/watch?list=$pl&v=dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ?list=$pl&si=abc",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=LL",
        )) {
            assertTrue(l, PlaylistImport.listId(l) != null)
            assertFalse(l, PlaylistImport.isPlaylistLink(l))
        }
    }

    @Test fun choosesHowToRead() {
        // Liked videos and Watch later: only as the account, and not at all when signed out.
        assertEquals(Way.ACCOUNT, PlaylistImport.firstWay("LL", signedIn = true))
        assertEquals(Way.ACCOUNT, PlaylistImport.firstWay("WL", signedIn = true))
        assertNull(PlaylistImport.firstWay("LL", signedIn = false))
        // Any other playlist: as anyone first; as the account after that fails, only when signed in.
        assertEquals(Way.OPEN, PlaylistImport.firstWay(pl, signedIn = true))
        assertEquals(Way.OPEN, PlaylistImport.firstWay(pl, signedIn = false))
        assertTrue(PlaylistImport.tryAccountAfter(Way.OPEN, signedIn = true))
        assertFalse(PlaylistImport.tryAccountAfter(Way.OPEN, signedIn = false))
        assertFalse(PlaylistImport.tryAccountAfter(Way.ACCOUNT, signedIn = true))
    }

    @Test fun saysWhatWentWrongInPlainWords() {
        val notIn = PlaylistImport.failure(false, YouTubeException("private"))
        assertEquals(PlaylistImport.NOT_SIGNED_IN, notIn.said)
        assertTrue(notIn.signIn)
        val notYours = PlaylistImport.failure(true, RuntimeException("The playlist does not exist."))
        assertEquals(PlaylistImport.NOT_YOURS, notYours.said)
        assertTrue(notYours.signIn)
        val offline = PlaylistImport.failure(false, IOException("timeout"))
        assertEquals(PlaylistImport.OFFLINE, offline.said)
        assertFalse(offline.signIn)
        assertTrue(PlaylistImport.failure(true, YouTubeAccount.SignedOut()).signIn)
        val personal = PlaylistImport.failure(false, PlaylistImport.Failed(PlaylistImport.personalNeedsSignIn("WL"), true))
        assertEquals("Watch later is private to your account. Sign in to YouTube to add it.", personal.said)
        assertTrue(personal.signIn)
        for (f in listOf(notIn, notYours, offline, personal)) assertFalse(f.said, f.said.contains('\u2014'))
    }

    @Test fun readsAPlaylistPageAsTheAccount() {
        val json = """
            {"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
              {"itemSectionRenderer":{"contents":[{"playlistVideoListRenderer":{"contents":[
                {"playlistVideoRenderer":{"videoId":"aaaaaaaaaaa","title":{"runs":[{"text":"One"}]},"shortBylineText":{"runs":[{"text":"Chan A"}]},"lengthSeconds":"61","isPlayable":true}},
                {"playlistVideoRenderer":{"videoId":"bbbbbbbbbbb","title":{"runs":[{"text":"[Private video]"}]},"isPlayable":false}},
                {"playlistVideoRenderer":{"videoId":"ccccccccccc","title":{"simpleText":"Three"},"shortBylineText":{"runs":[{"text":"Chan C"}]},"lengthSeconds":"200"}},
                {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"NEXT1"}}}}
              ]}}]}}
            ]}}}}]}},
             "header":{"playlistHeaderRenderer":{"title":{"simpleText":"Header title"},"ownerText":{"runs":[{"text":"Jake"}]}}},
             "metadata":{"playlistMetadataRenderer":{"title":"My private list"}}}
        """.trimIndent()
        val p = PlaylistImport.accountPage(YtJson.parse(json), "PLprivate000")
        assertEquals("My private list", p.title)
        assertEquals("Jake", p.author)
        assertEquals(listOf("aaaaaaaaaaa", "ccccccccccc"), p.page.videos.map { it.id })
        assertEquals(61, p.page.videos[0].durationSec)
        assertEquals("NEXT1", p.page.next)
        assertNull(PlaylistImport.emptyAccountPage(p))
    }

    @Test fun personalListsFallBackToTheirNames() {
        val p = PlaylistImport.accountPage(YtJson.parse("""{"contents":{"playlistVideoRenderer":{"videoId":"aaaaaaaaaaa","title":{"simpleText":"x"}}}}"""), "WL")
        assertEquals("Watch later", p.title)
    }

    @Test fun anAlertWithNoVideosIsNotYours() {
        val json = """{"alerts":[{"alertRenderer":{"type":"ERROR","text":{"runs":[{"text":"The playlist does not exist."}]}}}]}"""
        val p = PlaylistImport.accountPage(YtJson.parse(json), "PLsomeoneelse")
        assertEquals("The playlist does not exist.", p.alert)
        val f = PlaylistImport.emptyAccountPage(p)!!
        assertEquals(PlaylistImport.NOT_YOURS, f.message)
        assertTrue(f.signIn)
        // No alert, no videos: the account can see it, it is just empty.
        val empty = PlaylistImport.emptyAccountPage(PlaylistImport.accountPage(YtJson.parse("{}"), "PLempty00000"))!!
        assertEquals(PlaylistImport.EMPTY, empty.message)
        assertFalse(empty.signIn)
    }
}
