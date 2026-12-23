package app.marginalia

import app.marginalia.player.noSourceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoSourceTextTest {
    @Test fun botCheckSaysSoNotConnection() {
        val t = noSourceText("Sign in to confirm you’re not a bot")
        assertTrue(t, t.contains("not a bot"))
        assertTrue(t, !t.contains("connection"))
    }

    @Test fun nothingKnownBlamesTheConnection() {
        assertTrue(noSourceText(null).contains("connection"))
        assertTrue(noSourceText("  ").contains("connection"))
    }

    @Test fun otherReasonsAreNamed() {
        assertEquals("This video is private.", noSourceText("Video unavailable. This video is private"))
        assertTrue(noSourceText("Sign in to confirm your age").contains("adults"))
        assertEquals("YouTube would not play this video: Removed by uploader.", noSourceText("Removed by uploader."))
    }
}
