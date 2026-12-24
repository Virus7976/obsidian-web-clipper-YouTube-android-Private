package app.marginalia

import app.marginalia.data.YouTube
import app.obsi.core.data.AppSettings
import app.obsi.core.data.Cue
import app.obsi.core.data.TranscriptData
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.104 on the phone: a Jack Neel podcast (8xHGLT0pQF0) read with another video's words while YouTube's bot
 * check was up. The Android client answered for the right video with no captions ("sign in to confirm"), the
 * iPhone client answered with a DIFFERENT video that had captions, and those captions were kept as this one's.
 */
class WrongVideoTranscriptTest {
    private val yt = YouTube { AppSettings(captionLang = "en") }
    private val gary = "8xHGLT0pQF0"
    private val other = "aQvGIIdgFDM"

    private fun answer(id: String?, title: String, captions: Boolean, reason: String? = null): JsonObject {
        val details = if (id == null) "" else """"videoDetails":{"videoId":"$id","title":"$title","author":"Jack Neel","lengthSeconds":"6000"},"""
        val caps = if (!captions) "" else """"captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[{"baseUrl":"https://example.test/$id","languageCode":"en","name":{"simpleText":"English"}}]}},"""
        val status = if (reason == null) """{"status":"OK"}""" else """{"status":"LOGIN_REQUIRED","reason":"$reason"}"""
        return Json.parseToJsonElement("""{$details$caps"playabilityStatus":$status}""").jsonObject
    }

    private fun words(vararg lines: String) = TranscriptData(lang = "en", cues = lines.mapIndexed { i, s -> Cue(i * 5.0, 5.0, s) })

    private val garyWords = words(
        "Gary the Numbers Guy, GG 33. Welcome back to the Jagnut podcast.",
        "Today we talk about numbers, birthdays and what your life path says about the people you meet.",
        "Thank you for having me, it is good to be back here with you again.",
    )
    private val otherWords = words(
        "Today's guest is an expert on purpose, meaning, and the science of happiness.",
        "Opening up your phone 205 times a day, which is what the average American is doing.",
        "That's the reason you're lonely. That's the reason you're depressed.",
    )

    @Test
    fun anAnswerForAnotherVideoIsNeverThisVideosCaptions() = runBlocking {
        val pick = yt.pickAnswer(gary) { client ->
            if (client == "ANDROID") answer(gary, "Gary the Numbers Guy", captions = false, reason = "Sign in to confirm you're not a bot")
            else answer(other, "Another talk", captions = true)
        }
        // Before the fix the iPhone answer's tracks were taken: the other video's words under this one.
        assertTrue(pick.tracks.isEmpty())
        assertEquals("Gary the Numbers Guy", pick.meta?.title)
        assertEquals(gary, pick.meta?.id)
        // Kept aside only to recognise a wrong transcript saved before.
        assertEquals("https://example.test/$other", pick.otherTracks.single().url)
        assertTrue(pick.error!!.isNotBlank())
    }

    @Test
    fun theRightAnswerStillGivesItsCaptions() = runBlocking {
        val pick = yt.pickAnswer(gary) { client ->
            if (client == "ANDROID") answer(other, "Another talk", captions = true) else answer(gary, "Gary the Numbers Guy", captions = true)
        }
        assertEquals("https://example.test/$gary", pick.tracks.single().url)
        assertEquals("Gary the Numbers Guy", pick.meta?.title)
    }

    @Test
    fun anAnswerThatNamesNoVideoPasses() {
        assertTrue(YouTube.answersFor(answer(null, "", captions = true), gary))
        assertTrue(YouTube.answersFor(answer(gary, "x", captions = true), gary))
        assertFalse(YouTube.answersFor(answer(other, "x", captions = true), gary))
    }

    @Test
    fun wordsStampedForAnotherVideoAreRefused() {
        assertFalse(otherWords.copy(videoId = other).isFor(gary))
        assertTrue(garyWords.copy(videoId = gary).isFor(gary))
        // Saved before the check: not known yet, so not refused on sight.
        assertTrue(otherWords.isFor(gary))
    }

    @Test
    fun anOldWrongTranscriptGoesEvenWhileTheBotCheckIsUp() {
        // Saved by 2.104 from the other video; now YouTube still gives no captions for this one but hands the
        // other video again: the saved words are recognised as that video's and dropped.
        assertNull(YouTube.recheck(gary, otherWords, null, otherWords))
    }

    @Test
    fun anOldWrongTranscriptIsReplacedByTheRightOne() {
        val fresh = garyWords.copy(videoId = gary)
        assertSame(fresh, YouTube.recheck(gary, otherWords, fresh, null))
    }

    @Test
    fun anOldRightTranscriptKeepsItsFixesAndIsMarkedChecked() {
        val fixed = TranscriptData(lang = "en", cues = garyWords.cues.mapIndexed { i, c -> if (i == 0) c.copy(text = "Gary the Numbers Guy, GG33. Welcome back to the Jack Neel podcast.") else c })
        val kept = YouTube.recheck(gary, fixed, garyWords.copy(videoId = gary), null)
        assertEquals(fixed.cues, kept?.cues)
        assertEquals(gary, kept?.videoId)
    }

    @Test
    fun anOldTranscriptWithNothingToCompareStays() {
        assertSame(garyWords, YouTube.recheck(gary, garyWords, null, null))
    }

    @Test
    fun twoDifferentTalksAreNotTheSameWords() {
        assertFalse(YouTube.sameWords(garyWords, otherWords))
        assertTrue(YouTube.sameWords(otherWords, otherWords.copy(videoId = other)))
    }
}
