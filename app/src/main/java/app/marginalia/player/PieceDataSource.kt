package app.marginalia.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * YouTube sends a whole file slowly, at about the speed it plays, so a video stops to buffer.
 * A request for one piece comes at full speed. This asks for the file one piece after another.
 * Links that are not YouTube's go through unchanged.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PieceDataSource(private val upstream: DataSource, private val piece: Long = PIECE) : DataSource {

    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = PieceDataSource(upstream.createDataSource())
    }

    private var spec: DataSpec? = null
    private var pieces = false
    /** The next byte to read, counted from the start of the file. */
    private var pos = 0L
    /** One past the last byte wanted, or -1 when the request runs to the end of the file. */
    private var end = -1L
    /** The size of the whole file, once a reply has said it. */
    private var total = -1L
    private var leftInPiece = 0L

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        pieces = dataSpec.uri.host.orEmpty().endsWith("googlevideo.com")
        if (!pieces) return upstream.open(dataSpec)
        pos = dataSpec.position
        end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) pos + dataSpec.length else -1
        total = -1
        openPiece()
        return when {
            end >= 0 -> end - dataSpec.position
            total >= 0 -> total - dataSpec.position
            else -> C.LENGTH_UNSET.toLong()
        }
    }

    private fun openPiece() {
        val s = spec!!
        val want = if (end >= 0) minOf(piece, end - pos) else piece
        val n = upstream.open(s.subrange(pos - s.position, want))
        if (total < 0) total = totalFrom(upstream.responseHeaders)
        leftInPiece = if (n == C.LENGTH_UNSET.toLong()) want else n
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!pieces) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if ((end >= 0 && pos >= end) || (total >= 0 && pos >= total)) return C.RESULT_END_OF_INPUT
        if (leftInPiece <= 0) {
            upstream.close()
            openPiece()
        }
        val r = upstream.read(buffer, offset, minOf(length.toLong(), leftInPiece).toInt())
        if (r == C.RESULT_END_OF_INPUT) {
            // The piece ended early. That only happens at the end of the file, unless the size says more is left.
            if (total >= 0 && pos < total && (end < 0 || pos < end)) {
                leftInPiece = 0
                return read(buffer, offset, length)
            }
            return C.RESULT_END_OF_INPUT
        }
        pos += r
        leftInPiece -= r
        return r
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() = upstream.close()

    private companion object {
        /** Big enough that the extra requests cost little, small enough that each one comes fast. */
        const val PIECE = 4L * 1024 * 1024

        /** "bytes 0-4194303/41931014" gives 41931014. */
        fun totalFrom(headers: Map<String, List<String>>): Long {
            val range = headers.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.firstOrNull() ?: return -1
            return range.substringAfterLast('/', "").trim().toLongOrNull() ?: -1
        }
    }
}
