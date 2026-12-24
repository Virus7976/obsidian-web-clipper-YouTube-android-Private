package app.marginalia

import app.marginalia.player.NEEDS_CHECK
import app.marginalia.player.NEEDS_SIGN_IN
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

    @Test fun botCheckOffersTheCheck() {
        assertTrue(noSourceText("Sign in to confirm you’re not a bot").contains(NEEDS_CHECK))
        assertTrue(noSourceText(null, needsCheck = true).contains(NEEDS_CHECK))
        // The check comes before a sign-in: YouTube's own page lets you do either.
        assertTrue(noSourceText("Sign in to confirm you're not a bot", needsSignIn = true).contains(NEEDS_CHECK))
        assertEquals(NEEDS_SIGN_IN, noSourceText("Sign in to confirm your age", needsSignIn = true))
        assertTrue(!noSourceText(null, needsCheck = true).contains("—"))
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
