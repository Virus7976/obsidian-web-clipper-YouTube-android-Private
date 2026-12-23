package app.marginalia

import app.marginalia.ui.Screen
import app.marginalia.ui.restoreStack
import app.marginalia.ui.screenKey
import app.marginalia.ui.screenOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The open screens come back the same after Android ends the app in the background. */
class ScreenStackTest {
    private val every = listOf(
        Screen.Home, Screen.Welcome, Screen.Reader("abc123"), Screen.Channel("https://www.youtube.com/@someone"),
        Screen.YtList("PL123"), Screen.Settings, Screen.Review, Screen.Highlights, Screen.Stats,
        Screen.Template("t1"), Screen.Movies, Screen.SavedAudio, Screen.Movie("m:1"), Screen.MovieSettings, Screen.Account(false), Screen.Liked, Screen.PlayerTricks,
    )

    @Test fun everyScreenComesBackTheSame() {
        every.forEach { assertEquals(it, screenOf(screenKey(it))) }
    }

    @Test fun homeIsAlwaysAtTheBottomOnce() {
        assertEquals(listOf(Screen.Home, Screen.Channel("c")), restoreStack(listOf("channel:c")))
        assertEquals(listOf(Screen.Home, Screen.Settings), restoreStack(listOf("home", "settings", "home")))
        assertEquals(listOf(Screen.Home), restoreStack(emptyList()))
    }

    @Test fun aReaderIsNotReopenedSoNothingStartsPlayingByItself() {
        assertEquals(listOf(Screen.Home, Screen.Channel("c")), restoreStack(listOf("home", "channel:c", "reader:a")))
    }

    @Test fun unknownOrBrokenLinesAreLeftOut() {
        assertNull(screenOf("someday-screen"))
        assertNull(screenOf("reader:"))
        assertEquals(listOf(Screen.Home, Screen.Stats), restoreStack(listOf("nope", "reader:", "stats")))
    }
}
