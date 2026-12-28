package app.bolbol.tv.core.cast

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

/** An HTTP byte range request, or the lack of one. */
internal data class ByteRange(val start: Long, val endInclusive: Long?) {
    companion object {
        /** `bytes=0-`, `bytes=100-199`. Suffix (`bytes=-500`) and multi-part ranges → null (= serve everything). */
        fun parse(header: String?): ByteRange? {
            val spec = header?.trim()?.takeIf { it.startsWith("bytes=") }?.removePrefix("bytes=")?.trim() ?: return null
            if (',' in spec) return null
            val start = spec.substringBefore('-', "").trim().toLongOrNull()?.takeIf { it >= 0 } ?: return null
            val endText = spec.substringAfter('-').trim()
            if (endText.isEmpty()) return ByteRange(start, null)
            val end = endText.toLongOrNull() ?: return null
            return if (end < start) null else ByteRange(start, end)
        }
    }
}

/** An opened piece of a film: bytes [start]..[endInclusive] of [totalBytes]. */
internal class OpenedMedia(
    val start: Long,
    val endInclusive: Long,
    val totalBytes: Long,
    val stream: InputStream,
) {
    val length: Long get() = endInclusive - start + 1
}

internal class RangeNotSatisfiable(val totalBytes: Long) : IOException("range")

/** Where the film's bytes come from: the CDN, or a copy saved on the phone. */
internal interface MediaSource {
    /** Throws [RangeNotSatisfiable] or another [IOException]. */
    fun open(range: ByteRange?): OpenedMedia
}

internal class FileMediaSource(private val file: File) : MediaSource {
    override fun open(range: ByteRange?): OpenedMedia {
        val total = file.length()
        val start = range?.start ?: 0
        if (start >= total) throw RangeNotSatisfiable(total)
        val end = minOf(range?.endInclusive ?: (total - 1), total - 1)
        val raf = RandomAccessFile(file, "r")
        try {
            raf.seek(start)
        } catch (e: IOException) {
            raf.close()
            throw e
        }
        return OpenedMedia(start, end, total, object : InputStream() {
            override fun read(): Int = raf.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = raf.read(b, off, len)
            override fun close() = raf.close()
        })
    }
}

/**
 * Relays the CDN. A TV that is paused for minutes stops reading, and the CDN then drops the connection; TVs treat a
 * short answer as "the film ended". So [ResumingStream] reconnects where it stopped instead of passing the cut on.
 */
internal class HttpMediaSource(
    private val callFactory: Call.Factory,
    private val url: String,
    private val sleep: (Long) -> Unit = Thread::sleep,
) : MediaSource {

    override fun open(range: ByteRange?): OpenedMedia {
        val response = request(range?.start ?: 0, range?.endInclusive)
        val start = range?.start ?: 0
        val total = response.totalBytes(start)
        val end = minOf(range?.endInclusive ?: Long.MAX_VALUE, total - 1)
        return OpenedMedia(start, end, total, ResumingStream(response, start, end))
    }

    private fun request(start: Long, end: Long?): Response {
        val response = callFactory.newCall(
            Request.Builder().url(url).header("Range", "bytes=$start-${end ?: ""}").header("Accept-Encoding", "identity").build(),
        ).execute()
        if (response.code == 416) {
            val total = response.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: 0
            response.close()
            throw RangeNotSatisfiable(total)
        }
        // A 200 to a range request that starts at 0 is the whole file: usable. Anywhere else it is not.
        if (response.code == 206 || (response.code == 200 && start == 0L)) return response
        response.close()
        throw IOException("HTTP ${response.code}")
    }

    private fun Response.totalBytes(start: Long): Long {
        val total = header("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull()
            ?: body.contentLength().takeIf { it >= 0 }?.plus(start)
        if (total == null) {
            close()
            throw IOException("unknown size")
        }
        return total
    }

    private inner class ResumingStream(private var response: Response, private var position: Long, private val end: Long) : InputStream() {
        private var failures = 0

        @Volatile private var closed = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position <= end) {
                try {
                    val n = response.body.byteStream().read(b, off, minOf(len.toLong(), end - position + 1).toInt())
                    if (n > 0) {
                        position += n
                        failures = 0
                        return n
                    }
                    reconnect(IOException("cut at $position"))
                } catch (e: IOException) {
                    if (e is RangeNotSatisfiable) throw e
                    reconnect(e)
                }
            }
            return -1
        }

        private fun reconnect(cause: IOException) {
            response.close()
            while (true) {
                if (closed || failures >= MAX_FAILURES) throw cause
                if (failures > 0) sleep(500L * failures)
                failures++
                try {
                    response = request(position, end)
                    return
                } catch (e: RangeNotSatisfiable) {
                    throw e
                } catch (_: IOException) {
                    // try again
                }
            }
        }

        override fun close() {
            closed = true
            response.close()
        }
    }

    private companion object {
        const val MAX_FAILURES = 6
    }
}
