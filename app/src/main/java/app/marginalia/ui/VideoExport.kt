package app.marginalia.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.marginalia.MarginaliaApp
import app.marginalia.data.MediaFile
import app.marginalia.data.MediaPicks
import app.marginalia.data.MediaQuality
import app.marginalia.data.SavedVideo
import app.marginalia.data.VideoExportData
import app.marginalia.data.VideoFiles
import app.marginalia.data.YouTube
import app.marginalia.obsidian.AutoClip
import app.obsi.core.ObsiApp
import app.obsi.core.data.SpeakerNames
import app.obsi.core.data.TranscriptData
import app.obsi.core.export.ChunkDownload
import app.obsi.core.export.ExportDoc
import app.obsi.core.export.ExportNames
import app.obsi.core.export.ExportOption
import app.obsi.core.export.ExportPrefs
import app.obsi.core.export.analyzeOptions
import app.obsi.core.export.AnalyzeSheet
import app.obsi.core.export.AnalyzePanel
import app.obsi.core.export.ExportPanel
import app.obsi.core.export.ExportPictures
import app.obsi.core.export.ExportSave
import app.obsi.core.export.HighlightExport
import app.obsi.core.export.MediaJoin
import app.obsi.core.export.ObsiFile
import app.obsi.core.link.Links
import app.obsi.core.export.RangeClip
import app.obsi.core.ui.ReaderMenuOrigin
import app.obsi.core.ui.SheetOrigin
import app.obsi.core.ui.SmoothSheet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Save and share for one video: the video itself in a few sizes, its sound, clips of its highlights, the transcript
 * as a document, captions, the cover picture, a `.obsi` file and a note in Obsidian. One sheet, opened from the
 * reader's ⋮ menu and a video's hold menu.
 */
@Composable
fun VideoExportSheet(
    video: SavedVideo, onDismiss: () -> Unit, transcript: TranscriptData? = null, atSec: Double = -1.0,
    // Opened from the reader's ⋮ menu: it grows out of that ⋮ and goes back into it.
    origin: SheetOrigin? = ReaderMenuOrigin,
) {
    SmoothSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false), origin = origin) {
        VideoExportPanel(video, onBack = null, transcript = transcript, atSec = atSec)
    }
}

/**
 * The Analyze sheet for one video, from the reader's ⋮ › Analyze…: just the analysis rows (your highlights, deep
 * analysis, past analyses), without the files. The transcript document is made off the main thread.
 */
@Composable
fun VideoAnalyzeSheet(video: SavedVideo, transcript: TranscriptData?, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val lineLength = app.settings.state.value.lineLength
    val shown = listOf(video.meta, video.highlights, video.tags, video.chapters)
    // Null until the rows are made (a moment), so the sheet never opens on an empty list.
    val options by produceState<List<ExportOption>?>(null, shown, transcript, lineLength) {
        value = withContext(Dispatchers.Default) {
            analyzeOptions(app, VideoExport.document(video, transcript?.cues.orEmpty(), lineLength, SpeakerNames.get(app).of(video.meta.id)), itemKey = "tube:${video.meta.id}")
        }
    }
    options?.let { AnalyzeSheet(video.meta.title, it, onDismiss) }
}

/** The same Analyze rows as a step of the hold menu, with [onBack]. The words are read from the phone. */
@Composable
fun VideoAnalyzePanel(video: SavedVideo, onBack: () -> Unit) {
    val app = LocalApp.current
    val lineLength = app.settings.state.value.lineLength
    val shown = listOf(video.meta, video.highlights, video.tags, video.chapters)
    val options by produceState<List<ExportOption>?>(null, shown, lineLength) {
        value = withContext(Dispatchers.Default) {
            val cues = withContext(Dispatchers.IO) { app.library.loadTranscript(video.meta.id) }?.cues.orEmpty()
            analyzeOptions(app, VideoExport.document(video, cues, lineLength, SpeakerNames.get(app).of(video.meta.id)), itemKey = "tube:${video.meta.id}")
        }
    }
    val rows = options
    // A thin line while the words are read, not "Nothing to save here yet".
    if (rows == null) Box(Modifier.fillMaxWidth().height(120.dp)) { LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter)) }
    else AnalyzePanel(video.meta.title, rows, onBack)
}

/** What [VideoExportSheet] shows, for a step inside another sheet (the hold menu), with [onBack] as its back arrow. */
@Composable
fun VideoExportPanel(video: SavedVideo, onBack: (() -> Unit)?, transcript: TranscriptData? = null, atSec: Double = -1.0) {
    val app = LocalApp.current
    val id = video.meta.id
    val lineLength = app.settings.state.value.lineLength
    // The words: the ones the reader has, else from the phone, else from YouTube (a video not in the library yet).
    val words by produceState(transcript, id) {
        if (value == null) value = withContext(Dispatchers.IO) {
            app.library.loadTranscript(id) ?: runCatching { app.youtube.fetch(id).transcript }.getOrNull()
        }
    }
    var attempt by remember(id) { mutableIntStateOf(0) }
    val files by produceState<VideoExport.Files>(VideoExport.Files.Looking, id, attempt) {
        value = VideoExport.Files.Looking
        value = runCatching { VideoExport.finder(app).find(id) }.getOrNull()?.let { VideoExport.Files.Found(it) } ?: VideoExport.Files.Failed
    }
    val cached = remember(id) { VideoExport.cachedAudio(app, id) }
    val at = if (atSec >= 0) atSec else video.positionSec
    val retry: (MarginaliaApp) -> Unit = { app2 -> VideoExport.finder(app2).forget(id); attempt++ }
    // Keyed on what the rows show, not the whole video: its place changes every few seconds while it plays.
    val shown = listOf(video.meta, video.highlights, video.tags, video.chapters)
    // The rows without the transcript are quick. The transcript as a document is built off the main thread.
    val quick = remember(shown, files, cached) { VideoExport.options(app, video, null, files, cached, at, lineLength, attempt, retry) }
    val options by produceState(quick, shown, words, files, cached, lineLength) {
        value = if (words?.cues.isNullOrEmpty()) quick
        else withContext(Dispatchers.Default) { VideoExport.options(app, video, words, files, cached, at, lineLength, attempt, retry) }
    }
    Box {
        ExportPanel(video.meta.title, options, onBack = onBack)
        // Finding the video files takes a few seconds: a thin line along the top says it is still looking.
        if (files == VideoExport.Files.Looking) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter))
    }
}

internal object VideoExport {
    /** Where finding the video files is. */
    sealed class Files {
        object Looking : Files()
        object Failed : Files()
        data class Found(val picks: MediaPicks) : Files()
    }

    @Volatile private var files: VideoFiles? = null

    /** The one [VideoFiles] of the app, so links found once are known on the next open. */
    fun finder(app: MarginaliaApp): VideoFiles = files ?: synchronized(this) {
        files ?: VideoFiles(app.youtube) { app.settings.value }.also { files = it }
    }

    /** The audio saved for offline, when it is an MP4 (M4A) file: then it is saved and cut without a download. */
    fun cachedAudio(app: MarginaliaApp, id: String): File? = runCatching {
        val s = app.audio.localStreams(id) ?: return null
        val f = File(android.net.Uri.parse(s.audioUrl).path ?: return null)
        if (!f.isFile || f.length() < 16) return null
        val head = ByteArray(8)
        f.inputStream().use { it.read(head) }
        // An MP4 file says "ftyp" in bytes 4 to 8. A WebM one starts with its own mark and is left out.
        if (String(head, 4, 4, Charsets.US_ASCII) == "ftyp") f else null
    }.getOrNull()

    /** Every row of the sheet, in groups: Video, Audio, Clips, Transcript, Highlights only, Captions, Picture, Obsi. */
    fun options(
        app: MarginaliaApp, video: SavedVideo, words: TranscriptData?, files: Files, cached: File?, atSec: Double,
        lineLength: Int, attempt: Int, retry: (MarginaliaApp) -> Unit,
    ): List<ExportOption> {
        val meta = video.meta
        val id = meta.id
        val title = meta.title.ifBlank { "YouTube video" }
        val picks = (files as? Files.Found)?.picks
        val finder = finder(app)
        val out = ArrayList<ExportOption>()

        // ---- Video
        picks?.muxed?.let { q -> out += single(finder, id, title, q.video, "mp4-${q.height}", "Video (${q.container.ext.uppercase()}, ${q.height}p)", "Smallest. Plays anywhere", "Video") }
        picks?.qualities?.forEach { q -> out += joined(finder, id, title, q) }
        if (files == Files.Failed) out += ExportOption.action(
            "find-$attempt", "Find video and audio again", "YouTube did not give the files just now", Icons.Rounded.Refresh, group = "Video",
        ) { ctx -> retry(ctx.applicationContext as MarginaliaApp); null }

        // ---- Audio
        if (cached != null) out += ExportOption.file(
            "m4a", "Audio (M4A)", "Plays anywhere. Already on this phone", cached, name = title, icon = Icons.Rounded.Headphones, group = "Audio", ext = "m4a",
        )
        else picks?.m4a?.let { a -> out += single(finder, id, title, a, "m4a", "Audio (M4A)", "Plays anywhere" + kbps(a), "Audio") }
        picks?.opus?.let { a -> out += single(finder, id, title, a, "opus", "Audio (Opus)", "Smaller, same sound. A WebM file" + kbps(a), "Audio", mime = "audio/webm") }

        // ---- Clips of highlights: only the seconds each needs are downloaded, when YouTube says where they are.
        if (picks != null || cached != null) {
            VideoExportData.clipHighlights(video.highlights).forEach { h -> out += clipRows(finder, id, title, h, meta.durationSec, picks, cached) }
        }

        // ---- The transcript as a document, with the highlights marked in it
        val cues = words?.cues.orEmpty()
        val doc = document(video, cues, lineLength, SpeakerNames.get(app).of(video.meta.id))
        if (cues.isNotEmpty()) out += ExportOption.document(doc, group = "Transcript")
        if (video.highlights.any { it.text.isNotBlank() }) {
            val hl = doc.onlyHighlights()
            if (cues.isEmpty()) out += ExportOption.document(hl, group = "Highlights", pictures = null)
            else {
                out += ExportOption.markdown(hl, id = "hl-md", about = "Just your highlights and notes, for Obsidian", group = "Highlights only")
                out += ExportOption.pdf(hl, id = "hl-pdf", about = "Just your highlights and notes", group = "Highlights only", pictures = null)
            }
        }
        if (cues.isNotEmpty()) out += ExportOption.captions(VideoExportData.captions(cues), name = title)

        // ---- The cover picture
        out += ExportOption("thumb", "Thumbnail (JPG)", "The cover picture, as big as YouTube has it", Icons.Rounded.Image, "jpg", name = title, group = "Picture") { _, o, p ->
            val pic = listOf("maxresdefault", "sddefault", "hqdefault").firstNotNullOfOrNull { n ->
                ExportPictures.fetch(ChunkDownload.client, "https://i.ytimg.com/vi/$id/$n.jpg")
            } ?: error("Could not get the picture. Check your connection.")
            p(0.8f)
            withContext(Dispatchers.IO) { o.write(pic.bytes) }
        }

        // ---- Obsi
        out += ExportOption.obsi(
            ObsiFile.Item(
                app = ObsiFile.appKey(ObsiApp.Tube), kind = "video", id = id, url = meta.url, title = title, author = meta.author,
                place = ObsiFile.Place(sec = atSec.coerceAtLeast(0.0)), highlights = video.highlights, tags = video.tags,
                made = System.currentTimeMillis(), extra = VideoExportData.extraOf(meta),
            ),
        )
        if (video.highlights.isNotEmpty()) out += ExportOption.action(
            "obsidian", "Note in Obsidian", "Saves the note with your highlights to your vault", Icons.Rounded.Diamond, group = "Obsi",
        ) { ctx ->
            val msg = AutoClip.run(ctx.applicationContext as MarginaliaApp, id)
            if (!AutoClip.worked(msg)) throw IllegalStateException(msg ?: "Could not save the note.")
            msg ?: "Saved to Obsidian"
        }
        if (cues.isNotEmpty() || video.highlights.isNotEmpty()) out += analyzeOptions(app, doc, itemKey = "tube:$id")
        return out
    }

    /**
     * The transcript and highlights of [video] as one document: cover, chapters as headings, times as links. Each
     * change of voice starts a paragraph that says who speaks, with the [names] you gave the voices.
     */
    fun document(video: SavedVideo, cues: List<app.obsi.core.data.Cue>, lineLength: Int, names: Map<String, String> = emptyMap()): ExportDoc {
        val meta = video.meta
        val id = meta.id
        val lines = if (cues.isEmpty()) emptyList() else YouTube.toLines(cues, lineLength, video.chapters)
        val body = if (lines.isEmpty()) emptyList() else listOf(ExportDoc.Block.Image(meta.thumb, alt = meta.title)) + VideoExportData.blocks(lines, video.chapters, names = names)
        return ExportDoc(
            title = meta.title.ifBlank { "YouTube video" },
            author = meta.author,
            url = meta.url,
            site = "YouTube",
            date = VideoExportData.publishedMs(meta.published),
            kind = "video",
            app = ObsiApp.Tube.title,
            blocks = body,
            highlights = video.highlights.filter { it.text.isNotBlank() || it.note.isNotBlank() }.sortedBy { it.startSec }.map { h ->
                ExportDoc.Mark.of(h, place = YouTube.formatTime(h.startSec), timed = true, link = Links.watchLink(id, h.startSec))
            },
            tags = video.tags,
            link = Links.watchLink(id),
            properties = buildMap {
                // What the video is, so its notes, its analysis and its knowledge file can always be traced to it.
                put("video", id)
                meta.uploader.ifBlank { meta.author }.takeIf { it.isNotBlank() }?.let { put("channel", it) }
                if (meta.durationSec > 0) put("duration", ExportNames.clock(meta.durationSec.toDouble()))
            },
            timeLink = { t -> youTubeLink(id, t) },
            // In the app, a point a deep analysis found plays the video here at its second.
            openAt = { t -> Links.watchLink(id, t) },
        ).markBody()
    }

    /**
     * The clip rows of one highlight: MP4 (picture and sound) and M4A (sound). Each downloads only the segments the
     * clip falls in ([RangeClip]) and shows that size; a stream YouTube gave no index for is cut from the whole file,
     * and the row says how much that is. The sound saved for offline is cut with no download at all.
     */
    fun clipRows(
        finder: VideoFiles, id: String, title: String, h: app.obsi.core.data.Highlight, durationSec: Int, picks: MediaPicks?, cached: File?,
    ): List<ExportOption> {
        val (from, to) = VideoExportData.clipTimes(h, durationSec)
        val label = VideoExportData.clipLabel(h, durationSec)
        val about = VideoExportData.clipAbout(h.text)
        val clipName = "$title ${ExportNames.clock(from).replace(':', '.')}"
        val rows = ArrayList<ExportOption>()
        val ranged = picks?.clip
        val full = picks?.muxed ?: picks?.qualities?.firstOrNull { it.container == MediaJoin.Container.Mp4 }
        if (ranged != null || full != null) {
            // Hold the row to cut it in another quality YouTube has; the one you pick is used next time too.
            val heights = picks?.clipChoices.orEmpty().map { "${it.height}p" }
            fun mp4(q: MediaQuality?): ExportOption {
                val streams = q?.let { c -> c.audio?.let { a -> listOf(stream(finder, id, c.video), stream(finder, id, a)) } }.orEmpty()
                val row = ExportOption.rangeClip(
                    "clip-${h.id}-mp4", if (q != null && heights.size >= 2) "$label (MP4, ${q.height}p)" else "$label (MP4)", about, "mp4", from, to, streams,
                    whole = if (full == null) null else wholeOf(finder, id, full, "c${h.id}"),
                    wholeBytes = full?.bytes, name = clipName, group = "Clips",
                )
                return if (q == null || heights.size < 2) row
                else row.withQualities(heights, "${q.height}p") { s -> mp4(picks?.clipAt(s.removeSuffix("p").toIntOrNull())) }
            }
            rows += mp4(ranged)
        }
        val sound = picks?.m4a
        when {
            cached != null -> rows += ExportOption.clip(
                "clip-${h.id}-m4a", "$label (M4A)", about, "m4a", from, to,
                input = { _, p -> p(1f); cached }, name = clipName, group = "Clips", deleteInput = false,
            )
            sound != null -> rows += ExportOption.rangeClip(
                "clip-${h.id}-m4a", "$label (M4A)", about, "m4a", from, to, listOf(stream(finder, id, sound)),
                whole = { ctx, p -> whole(ctx, finder, id, sound, "ca${h.id}", p) }, wholeBytes = sound.bytes, name = clipName, group = "Clips",
            )
        }
        return rows
    }

    /** The whole video, for a clip whose streams have no index. */
    private fun wholeOf(finder: VideoFiles, id: String, q: MediaQuality, tag: String): suspend (Context, (Float) -> Unit) -> File =
        { ctx, p -> wholeVideo(ctx, finder, id, q, tag, p) }

    /** A stream to cut a clip from, named by video and itag so its index is read once even when its link changes. */
    private fun stream(finder: VideoFiles, id: String, f: MediaFile) =
        RangeClip.Stream(finder.source(id, f), f.index, key = "yt:$id:${f.itag}:${f.bytes ?: 0}")

    /**
     * Save and share for one highlight on the Highlights page: its clip (MP4 and M4A) and a `.obsi` file that opens
     * the video at it. The clip rows find the video's files only when the sheet asks for their size or a row runs,
     * so the sheet opens at once. Core adds the highlight as text after these.
     */
    fun highlightOptions(app: MarginaliaApp, videoId: String, h: app.obsi.core.data.Highlight): List<ExportOption> {
        val video = app.library.get(videoId) ?: return emptyList()
        val meta = video.meta
        val title = meta.title.ifBlank { "YouTube video" }
        val finder = finder(app)
        val cached = cachedAudio(app, videoId)
        val out = ArrayList<ExportOption>()
        if (!h.picture && h.endSec > h.startSec - 0.001) {
            // The rows as the video's sheet makes them, built once the files are found.
            val (from, _) = VideoExportData.clipTimes(h, meta.durationSec)
            val label = VideoExportData.clipLabel(h, meta.durationSec)
            val about = VideoExportData.clipAbout(h.text)
            val clipName = "$title ${ExportNames.clock(from).replace(':', '.')}"
            val real = LazyRows(app) { clipRows(finder, videoId, title, h, meta.durationSec, if (cached != null && it == "m4a") null else finder.find(videoId), cached) }
            out += real.row("clip-${h.id}-mp4", "$label (MP4)", about, "mp4", clipName)
            out += real.row("clip-${h.id}-m4a", "$label (M4A)", about, "m4a", clipName)
        }
        out += ExportOption.obsi(
            ObsiFile.Item(
                app = ObsiFile.appKey(ObsiApp.Tube), kind = "video", id = videoId, url = meta.url, title = title, author = meta.author,
                place = ObsiFile.Place(sec = h.startSec.coerceAtLeast(0.0)), highlights = listOf(h), tags = video.tags,
                made = System.currentTimeMillis(), extra = VideoExportData.extraOf(meta),
            ),
        ).let { HighlightExport.named(it, "$title ${ExportNames.clock(h.startSec).replace(':', '.')}") }
        return out
    }

    /**
     * Rows whose real form is known only once the video's files are found: each keeps its name and place in the
     * sheet, and finds its real row (by id) when the sheet asks its size or it runs.
     */
    private class LazyRows(private val context: Context, private val make: suspend (ext: String) -> List<ExportOption>) {
        /**
         * One row. An MP4 clip offers the usual qualities when held, as the video's own Save and share does; the
         * one picked ([want]) is cut, or the nearest YouTube has below it.
         */
        fun row(rowId: String, label: String, about: String, ext: String, name: String, want: String? = null): ExportOption {
            val made = ExportOption(
                rowId, if (want != null) label.replace("(MP4)", "(MP4, $want)") else label, about, Icons.Rounded.ContentCut, ext, name = name, group = "Clip",
                measureLine = suspend { real(rowId, ext, want)?.let { r -> r.measureLine?.invoke() ?: r.size } },
            ) { ctx, o, progress ->
                val r = real(rowId, ext, want) ?: throw IllegalStateException("YouTube did not give the video's files just now. Try again in a moment.")
                r.write(ctx, o, progress)
            }
            return if (ext != "mp4") made else made.withQualities(CLIP_QUALITIES, want) { q -> row(rowId, label, about, ext, name, q) }
        }

        /** The real row, in [want] or else the quality you picked last time for its kind (Save and share remembers it). */
        private suspend fun real(rowId: String, ext: String, want: String?): ExportOption? = make(ext).firstOrNull { it.id == rowId }?.let { r ->
            val q = nearest(want ?: ExportPrefs.quality(context, r.ext), r.qualities)?.takeIf { it != r.quality }
            q?.let { r.requality?.invoke(it) } ?: r
        }
    }

    /** The qualities a Highlights page clip offers before the video's files are found. */
    private val CLIP_QUALITIES = listOf("360p", "480p", "720p", "1080p")

    /** [want] if [have] has it, else the best of [have] below it, else the lowest. Null when there is nothing to pick. */
    internal fun nearest(want: String?, have: List<String>): String? {
        if (want == null || have.isEmpty()) return null
        if (want in have) return want
        fun h(q: String) = q.removeSuffix("p").toIntOrNull() ?: 0
        // A kept pick that is not a height (an old or odd value): keep the row's own quality, not the lowest.
        if (h(want) <= 0) return null
        val sorted = have.sortedBy { h(it) }
        return sorted.lastOrNull { h(it) <= h(want) } ?: sorted.first()
    }

    private fun kbps(f: MediaFile): String = if (f.bitrate > 0) ". ${f.bitrate / 1000} kbps" else ""

    /** One stream saved as it is, downloaded in pieces with a fresh link when it expires. */
    private fun single(
        finder: VideoFiles, id: String, title: String, f: MediaFile, rowId: String, label: String, about: String, group: String,
        mime: String? = null,
    ): ExportOption {
        if (mime == null) return ExportOption.download(rowId, label, about, f.ext, finder.source(id, f), bytes = f.bytes, name = title, group = group)
        // A type of its own (Opus sound in a WebM file is audio/webm, not video/webm): the same download, by hand.
        return ExportOption(
            rowId, label, about, Icons.Rounded.Headphones, f.ext, mime,
            size = ExportNames.size(f.bytes), name = title, group = group,
        ) { ctx, out, progress ->
            val tmp = ExportSave.workFile(ctx, "dl-${Integer.toHexString(title.hashCode())}-$rowId.${f.ext}")
            try {
                ChunkDownload.download(ChunkDownload.client, finder.source(id, f), tmp) { d, t -> if (t > 0) progress(d.toFloat() / t * 0.95f) }
                ExportOption.copy(tmp, out) { progress(0.95f + it * 0.05f) }
                ChunkDownload.discard(tmp)
            } finally {
                tmp.delete()
            }
        }
    }

    /** A picture-only file and a sound file, joined on the phone: how YouTube gives 720p and up. */
    private fun joined(finder: VideoFiles, id: String, title: String, q: MediaQuality): ExportOption {
        val a = q.audio!!
        val webm = q.container == MediaJoin.Container.WebM
        return ExportOption.joined(
            "${q.container.ext}-${q.height}", "Video (${q.container.ext.uppercase()}, ${q.height}p)",
            if (webm) "Sharper. For VLC and most players" else if (q.height >= 1080) "Sharpest. Plays anywhere" else "Sharper. Plays anywhere",
            finder.source(id, q.video), finder.source(id, a), kind = q.container, videoBytes = q.video.bytes, audioBytes = a.bytes, name = title,
        )
    }

    /** The whole of one stream in a work file, for a clip to be cut from. [tag] keeps two clips' files apart. */
    private suspend fun whole(ctx: Context, finder: VideoFiles, id: String, f: MediaFile, tag: String, progress: (Float) -> Unit): File {
        val file = ExportSave.workFile(ctx, "$tag-$id-${f.itag}.${f.ext}")
        ChunkDownload.download(ChunkDownload.client, finder.source(id, f), file) { d, t -> if (t > 0) progress(d.toFloat() / t) }
        ChunkDownload.discard(file)
        return file
    }

    /** The whole video as one MP4 in a work file: the muxed file, or picture and sound joined. */
    private suspend fun wholeVideo(ctx: Context, finder: VideoFiles, id: String, q: MediaQuality, tag: String, progress: (Float) -> Unit): File {
        val a = q.audio ?: return whole(ctx, finder, id, q.video, tag, progress)
        val total = q.bytes?.toFloat()
        val vShare = if (total != null && total > 0) (q.video.bytes ?: 0L) / total else 0.85f
        val v = whole(ctx, finder, id, q.video, "$tag-v") { progress(it * vShare * 0.95f) }
        val s = try { whole(ctx, finder, id, a, "$tag-a") { progress((vShare + it * (1 - vShare)) * 0.95f) } } catch (e: Throwable) { v.delete(); throw e }
        val out = ExportSave.workFile(ctx, "$tag-j-$id.${q.container.ext}")
        try {
            withContext(Dispatchers.IO) { MediaJoin.join(v, s, out, active = { isActive }) { progress(0.95f + it * 0.05f) } }
        } finally {
            v.delete(); s.delete()
        }
        return out
    }
}
