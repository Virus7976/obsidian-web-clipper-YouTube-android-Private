package app.marginalia

import app.marginalia.data.MediaFile
import app.marginalia.data.MediaPicks
import app.marginalia.data.VideoExportData
import app.marginalia.data.VideoFiles
import app.marginalia.data.VideoMeta
import app.obsi.core.data.Chapter
import app.obsi.core.data.Cue
import app.obsi.core.data.Highlight
import app.obsi.core.data.Line
import app.obsi.core.export.ExportDoc
import app.obsi.core.export.MediaJoin
import app.obsi.core.export.ObsiFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Save and share for a video: which files are offered, the transcript as a document, clips, and .obsi files. */
class VideoExportTest {
    private fun audio(itag: Int, mime: String, kbps: Int, original: Boolean = true) =
        MediaFile(itag, "https://a/$itag", mime, VideoFiles.codecOf(mime), 0, hasVideo = false, hasAudio = true, bitrate = kbps * 1000L, original = original)

    private fun picture(itag: Int, mime: String, h: Int, bitrate: Long = h * 1000L) =
        MediaFile(itag, "https://v/$itag", mime, VideoFiles.codecOf(mime), h, hasVideo = true, hasAudio = false, bitrate = bitrate)

    private val m4a = audio(140, "audio/mp4; codecs=\"mp4a.40.2\"", 129)
    private val m4aLow = audio(139, "audio/mp4; codecs=\"mp4a.40.5\"", 48)
    private val opus = audio(251, "audio/webm; codecs=\"opus\"", 135)
    private val muxed = MediaFile(18, "https://m/18", "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", "avc1.42001E", 360, hasVideo = true, hasAudio = true, bitrate = 500_000)
    private val avc720 = picture(136, "video/mp4; codecs=\"avc1.4d401f\"", 720)
    private val vp720 = picture(247, "video/webm; codecs=\"vp9\"", 720)
    private val avc1080 = picture(137, "video/mp4; codecs=\"avc1.640028\"", 1080)
    private val vp1080 = picture(248, "video/webm; codecs=\"vp9\"", 1080)
    private val av1080 = picture(399, "video/mp4; codecs=\"av01.0.08M.08\"", 1080)

    @Test fun codecIsTheFirstOneNamed() {
        assertEquals("avc1.42001E", VideoFiles.codecOf("video/mp4; codecs=\"avc1.42001E, mp4a.40.2\""))
        assertEquals("opus", VideoFiles.codecOf("audio/webm; codecs=\"opus\""))
        assertEquals("", VideoFiles.codecOf("video/mp4"))
    }

    @Test fun muxedThenSharperQualitiesJoinedAsMp4() {
        val p = MediaPicks.pick(listOf(m4a, m4aLow, opus, muxed, avc720, vp720, avc1080, vp1080), sdk = 34)
        assertEquals(18, p.muxed?.video?.itag)
        assertFalse(p.muxed!!.joined)
        // 360 is the muxed file, so only 720 and 1080 are joined, both H.264 with the best AAC.
        assertEquals(listOf(720, 1080), p.qualities.map { it.height })
        assertEquals(listOf(136, 137), p.qualities.map { it.video.itag })
        assertTrue(p.qualities.all { it.audio?.itag == 140 && it.container == MediaJoin.Container.Mp4 })
        assertEquals(140, p.m4a?.itag)
        assertEquals(251, p.opus?.itag)
    }

    @Test fun noH264AtAHeightFallsBackToVp9InWebM() {
        val p = MediaPicks.pick(listOf(m4a, opus, avc720, vp1080), sdk = 34)
        val q1080 = p.qualities.single { it.height == 1080 }
        assertEquals(248, q1080.video.itag)
        assertEquals(251, q1080.audio?.itag)
        assertEquals(MediaJoin.Container.WebM, q1080.container)
        // No muxed file: 360 is not offered when YouTube has no 360 picture.
        assertNull(p.muxed)
        assertEquals(listOf(720, 1080), p.qualities.map { it.height })
    }

    @Test fun av1OnlyOnAndroid14AndUp() {
        assertTrue(MediaPicks.pick(listOf(m4a, av1080), sdk = 33).qualities.isEmpty())
        assertEquals(399, MediaPicks.pick(listOf(m4a, av1080), sdk = 34).qualities.single().video.itag)
        // H.264 wins over AV1 when both are there.
        assertEquals(137, MediaPicks.pick(listOf(m4a, av1080, avc1080), sdk = 34).qualities.single().video.itag)
    }

    @Test fun theOriginalSoundWinsOverALouderDub() {
        val dub = audio(141, "audio/mp4; codecs=\"mp4a.40.2\"", 256, original = false)
        assertEquals(140, MediaPicks.pick(listOf(dub, m4a), sdk = 34).m4a?.itag)
        // Only dubs: one of them is still offered.
        assertEquals(141, MediaPicks.pick(listOf(dub), sdk = 34).m4a?.itag)
    }

    @Test fun keepDropsRowsWhoseFilesFailAndSizesTheRest() {
        val p = MediaPicks.pick(listOf(m4a, opus, muxed, avc720), sdk = 34)
        val ok = p.keep(mapOf(m4a.url to 2_000_000L, muxed.url to 9_000_000L))
        assertEquals(9_000_000L, ok.muxed?.bytes)
        assertEquals(2_000_000L, ok.m4a?.bytes)
        assertNull(ok.opus)
        // The 720p picture failed, so its joined row goes, even though its sound works.
        assertTrue(ok.qualities.isEmpty())
        val all = p.keep(p.files.associate { it.url to 1_000L })
        assertEquals(2_000L, all.qualities.single().bytes)
    }

    @Test fun nothingUsableIsEmpty() {
        assertTrue(MediaPicks.pick(emptyList(), sdk = 34).isEmpty)
    }

    @Test fun extOfEachStream() {
        assertEquals("m4a", m4a.ext)
        assertEquals("webm", opus.ext)
        assertEquals("mp4", muxed.ext)
        assertEquals("webm", vp720.ext)
    }

    // ---- the transcript as a document

    @Test fun chaptersBecomeHeadingsAndParagraphsKeepTheirTime() {
        val lines = listOf(
            Line(0.0, 4.0, "Hello there."), Line(4.0, 8.0, "Welcome in."),
            Line(60.0, 64.0, "Now the main part."), Line(64.0, 70.0, "It goes on."),
        )
        val blocks = VideoExportData.blocks(lines, listOf(Chapter(0.0, "Intro"), Chapter(60.0, "Main")))
        assertEquals(ExportDoc.Block.Heading("Intro", 2), blocks[0])
        assertEquals(0.0, (blocks[1] as ExportDoc.Block.Para).at!!, 0.001)
        assertTrue((blocks[1] as ExportDoc.Block.Para).text.contains("Welcome in."))
        assertEquals(ExportDoc.Block.Heading("Main", 2), blocks[2])
        assertEquals(60.0, (blocks[3] as ExportDoc.Block.Para).at!!, 0.001)
        // A paragraph never runs across a chapter's start.
        assertFalse((blocks[1] as ExportDoc.Block.Para).text.contains("main part"))
    }

    @Test fun noChaptersMeansNoHeadings() {
        val blocks = VideoExportData.blocks(listOf(Line(5.0, 6.0, "Words.")), emptyList())
        assertEquals(1, blocks.size)
        assertTrue(blocks.single() is ExportDoc.Block.Para)
    }

    @Test fun linesBeforeTheFirstChapterGetNoHeading() {
        val blocks = VideoExportData.blocks(listOf(Line(1.0, 2.0, "Early."), Line(30.0, 31.0, "Later.")), listOf(Chapter(20.0, "Part")))
        assertTrue(blocks[0] is ExportDoc.Block.Para)
        assertEquals(ExportDoc.Block.Heading("Part", 2), blocks[1])
    }

    @Test fun captionsFromCues() {
        val c = VideoExportData.captions(listOf(Cue(1.0, 2.5, "hi")))
        assertEquals(1.0, c.single().start, 0.0)
        assertEquals(3.5, c.single().end, 0.0)
        assertEquals("hi", c.single().text)
    }

    @Test fun publishedDate() {
        assertEquals(1714521600000L, VideoExportData.publishedMs("2024-05-01"))
        assertEquals(1714521600000L, VideoExportData.publishedMs("2024-05-01T10:00:00-07:00"))
        assertEquals(0L, VideoExportData.publishedMs(""))
    }

    // ---- clips

    private fun hl(id: String, a: Double, b: Double, text: String = "words", made: Long = 0L) = Highlight(id, a, b, text, createdAt = made)

    @Test fun clipsArePaddedAndKeptInsideTheVideo() {
        assertEquals(9.5 to 20.5, VideoExportData.clipTimes(hl("a", 10.0, 20.0)))
        assertEquals(0.0 to 5.5, VideoExportData.clipTimes(hl("b", 0.2, 5.0)))
        assertEquals(99.5 to 100.0, VideoExportData.clipTimes(hl("c", 100.0, 101.0), durationSec = 100))
        // A highlight of no length still makes a clip of a second or so.
        val (a, b) = VideoExportData.clipTimes(hl("d", 30.0, 30.0))
        assertTrue(b - a >= 1.5)
        assertEquals("Clip 0:09 to 0:20", VideoExportData.clipLabel(hl("a", 10.0, 20.0)))
    }

    @Test fun clipsAreOfferedForTheNewestHighlightsInVideoOrder() {
        val all = (1..8).map { hl("h$it", it * 100.0, it * 100.0 + 5, made = it.toLong()) }
        val picked = VideoExportData.clipHighlights(all, max = 3)
        assertEquals(listOf("h6", "h7", "h8"), picked.map { it.id })
        assertTrue(VideoExportData.clipHighlights(listOf(Highlight("p", 1.0, 2.0, "", picture = true))).isEmpty())
    }

    // ---- .obsi files

    @Test fun joinAddsOnlyNewHighlights() {
        val here = listOf(hl("a", 10.0, 12.0, "first", made = 1), hl("b", 20.0, 22.0, "second"))
        val file = listOf(hl("a", 10.0, 12.0, "first changed"), hl("x", 20.2, 22.0, "Second"), hl("c", 5.0, 6.0, "new"))
        val joined = VideoExportData.join(here, file)
        assertEquals(listOf("c", "a", "b"), joined.map { it.id })
        // Yours wins over the file's copy of the same highlight.
        assertEquals("first", joined.single { it.id == "a" }.text)
        assertSame(here, VideoExportData.join(here, listOf(hl("a", 10.0, 12.0))))
    }

    @Test fun videoIdFromTheItemOrItsLink() {
        fun item(id: String, url: String = "", kind: String = "video") = ObsiFile.Item(app = "obsitube", kind = kind, id = id, url = url)
        assertEquals("dQw4w9WgXcQ", VideoExportData.videoId(item("dQw4w9WgXcQ")))
        assertEquals("dQw4w9WgXcQ", VideoExportData.videoId(item("x", "https://youtu.be/dQw4w9WgXcQ")))
        assertNull(VideoExportData.videoId(item("dQw4w9WgXcQ", kind = "article")))
        assertNull(VideoExportData.videoId(item("nope")))
    }

    @Test fun obsiFileRoundTripOpensTheSameVideoAtTheSamePlace() {
        val meta = VideoMeta("dQw4w9WgXcQ", "A talk", "Speaker", durationSec = 212, channel = "Some channel", published = "2024-05-01")
        val item = ObsiFile.Item(
            app = ObsiFile.appKey(app.obsi.core.ObsiApp.Tube), kind = "video", id = meta.id, url = meta.url, title = meta.title,
            author = meta.author, place = ObsiFile.Place(sec = 42.5), highlights = listOf(hl("a", 40.0, 45.0, "the line", made = 7)),
            tags = listOf("talks"), extra = VideoExportData.extraOf(meta),
        )
        val bytes = ByteArrayOutputStream().also { ObsiFile.write(it, item) }.toByteArray()
        val back = ObsiFile.read(ByteArrayInputStream(bytes))?.item
        assertNotNull(back)
        assertEquals(app.obsi.core.ObsiApp.Tube, back!!.target)
        assertEquals(42.5, back.place?.sec!!, 0.0)
        assertEquals("the line", back.highlights.single().text)
        assertEquals("dQw4w9WgXcQ", VideoExportData.videoId(back))
        val m = VideoExportData.metaOf(back, "dQw4w9WgXcQ")
        assertEquals("A talk", m.title)
        assertEquals(212, m.durationSec)
        assertEquals("Some channel", m.channel)
        assertEquals("2024-05-01", m.published)
    }

    @Test fun clipsAreCutFromAnIndexedPictureNear720AndTheM4a() {
        fun indexed(f: MediaFile) = f.copy(initEnd = 740, indexStart = 741, indexEnd = 1600)
        val sound = indexed(audio(140, "audio/mp4; codecs=\"mp4a.40.2\"", 128))
        val p480 = indexed(picture(135, "video/mp4; codecs=\"avc1.4d401e\"", 480))
        val p720 = indexed(picture(136, "video/mp4; codecs=\"avc1.4d401f\"", 720))
        val p1080 = indexed(picture(137, "video/mp4; codecs=\"avc1.640028\"", 1080))
        val vp720 = indexed(picture(247, "video/webm; codecs=\"vp9\"", 720))
        val p = MediaPicks.pick(listOf(sound, p480, p720, p1080, vp720, muxed), sdk = 34)
        assertEquals(136, p.clip?.video?.itag)
        assertEquals(140, p.clip?.audio?.itag)
        assertEquals(MediaJoin.Container.Mp4, p.clip?.container)
        // Only bigger pictures: the smallest of them.
        assertEquals(137, MediaPicks.pick(listOf(sound, p1080), sdk = 34).clip?.video?.itag)
        // No index on the sound, or on any picture: no clip quality, so clips use the whole file.
        assertNull(MediaPicks.pick(listOf(audio(140, "audio/mp4; codecs=\"mp4a.40.2\"", 128), p720), sdk = 34).clip)
        assertNull(MediaPicks.pick(listOf(sound, picture(136, "video/mp4; codecs=\"avc1.4d401f\"", 720)), sdk = 34).clip)
        // The clip's picture is checked and sized with the rest.
        assertTrue(p.files.any { it.itag == 136 })
        assertNull("a file that does not work drops the clip quality", p.keep(p.files.filter { it.itag != 136 }.associate { it.url to 1000L }).clip)
    }

    @Test fun clipRowSaysItsWordsShort() {
        assertEquals("\u201CTo be or not\u201D", VideoExportData.clipAbout("  To be\n or   not "))
        val long = VideoExportData.clipAbout("word ".repeat(40))
        assertTrue(long.endsWith("\u2026\u201D"))
        assertTrue(long.length <= 73)
    }
}

