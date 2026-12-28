package app.bolbol.tv.core.cast

import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** What the phone offers the TV for one film. */
internal class PublishedMedia(val token: String, val source: MediaSource, @Volatile var vtt: String?, @Volatile var srt: String?)

/** Answers the TV-browser page's requests (`/` and `/s`). */
internal interface TvPageHandler {
    fun page(): String

    /** One poll: what the page is doing ([query]) → what it should do next (JSON). */
    fun poll(query: Map<String, String>): String
}

/**
 * The small web server the TV fetches from while casting. It binds to the phone's LAN address only, serves one film at
 * a time under an unguessable path, and runs only during a cast session.
 */
internal class LanMediaServer(
    private val address: () -> String?,
    private val ports: List<Int> = (8080..8099).toList(),
) {
    private var server: Http? = null

    @Volatile private var media: PublishedMedia? = null

    /** Set while a [CastKind.BROWSER] session runs; `/` is 404 otherwise. */
    @Volatile var tvPage: TvPageHandler? = null

    /** `http://192.168.1.5:8080`, or null when not running. */
    var baseUrl: String? = null
        private set

    /** Starts (or keeps) the server. Null when the phone has no LAN address or no port is free. */
    @Synchronized
    fun start(): String? {
        val host = try {
            address()
        } catch (_: RuntimeException) {
            null
        }
        val running = server
        if (running != null && running.isAlive && running.hostname == host) return baseUrl
        stopLocked()
        if (host == null) return null
        for (port in ports) {
            val candidate = Http(host, port)
            try {
                candidate.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
            } catch (_: IOException) {
                candidate.stop()
                continue
            }
            server = candidate
            baseUrl = "http://$host:${candidate.listeningPort}"
            return baseUrl
        }
        return null
    }

    fun publish(source: MediaSource, vtt: String?, srt: String?): PublishedMedia =
        PublishedMedia(newToken(), source, vtt, srt).also { media = it }

    fun videoUrl(m: PublishedMedia) = "$baseUrl/${m.token}/film.mp4"
    fun vttUrl(m: PublishedMedia) = "$baseUrl/${m.token}/film.vtt"
    fun srtUrl(m: PublishedMedia) = "$baseUrl/${m.token}/film.srt"

    @Synchronized
    fun stop() = stopLocked()

    private fun stopLocked() {
        server?.stop()
        server = null
        baseUrl = null
        media = null
        tvPage = null
    }

    private fun newToken(): String {
        val bytes = ByteArray(12).also { SecureRandom().nextBytes(it) }
        return bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    private inner class Http(host: String, port: Int) : NanoHTTPD(host, port) {
        init {
            setAsyncRunner(CastAsyncRunner())
        }

        override fun useGzipWhenAccepted(r: Response): Boolean = false

        override fun serve(session: IHTTPSession): Response = try {
            route(session).apply {
                addHeader("Access-Control-Allow-Origin", "*")
                addHeader("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges")
                addHeader("X-Content-Type-Options", "nosniff")
            }
        } catch (_: RangeNotSatisfiable) {
            text(Response.Status.RANGE_NOT_SATISFIABLE, "")
        } catch (_: IOException) {
            text(Response.Status.lookup(502) ?: Response.Status.INTERNAL_ERROR, "")
        }

        private fun route(session: IHTTPSession): Response {
            // A page on the internet that points its own name at this address (DNS rebinding) sends that name here.
            if (session.headers["host"]?.substringBefore(':') != hostname) return text(Response.Status.FORBIDDEN, "")
            if (session.method == Method.OPTIONS) {
                return text(Response.Status.NO_CONTENT, "").apply {
                    addHeader("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
                    addHeader("Access-Control-Allow-Headers", "Range, Content-Type")
                }
            }
            if (session.method != Method.GET && session.method != Method.HEAD) return text(Response.Status.METHOD_NOT_ALLOWED, "")
            val page = tvPage
            when (session.uri) {
                "/" -> if (page != null) return bytes("text/html; charset=utf-8", page.page(), noStore = true)
                "/s" -> if (page != null) {
                    return bytes("application/json; charset=utf-8", page.poll(session.parameters.mapValues { it.value.firstOrNull().orEmpty() }), noStore = true)
                }
            }
            val m = media ?: return text(Response.Status.NOT_FOUND, "")
            return when (session.uri) {
                "/${m.token}/film.mp4" -> video(session, m)
                "/${m.token}/film.vtt" -> m.vtt?.let { bytes("text/vtt; charset=utf-8", it, noStore = true) }
                "/${m.token}/film.srt" -> m.srt?.let { bytes("application/x-subrip; charset=utf-8", it, noStore = true) }
                else -> null
            } ?: text(Response.Status.NOT_FOUND, "")
        }

        private fun video(session: IHTTPSession, m: PublishedMedia): Response {
            val range = ByteRange.parse(session.headers["range"])
            val head = session.method == Method.HEAD
            val opened = m.source.open(if (head) ByteRange(range?.start ?: 0, range?.endInclusive) else range)
            val body = if (head) {
                opened.stream.close()
                ByteArrayInputStream(ByteArray(0))
            } else {
                opened.stream
            }
            val status = if (range != null) Response.Status.PARTIAL_CONTENT else Response.Status.OK
            return newFixedLengthResponse(status, "video/mp4", body, opened.length).apply {
                if (head) addHeader("Content-Length", opened.length.toString())
                if (range != null) addHeader("Content-Range", "bytes ${opened.start}-${opened.endInclusive}/${opened.totalBytes}")
                addHeader("Accept-Ranges", "bytes")
                addHeader("transferMode.dlna.org", "Streaming")
                addHeader("contentFeatures.dlna.org", Dlna.CONTENT_FEATURES)
                // Samsung asks for the subtitle address with the film's own request.
                if (m.srt != null) addHeader("CaptionInfo.sec", srtUrl(m))
            }
        }

        private fun bytes(type: String, body: String, noStore: Boolean): Response {
            val data = body.toByteArray(Charsets.UTF_8)
            return newFixedLengthResponse(Response.Status.OK, type, ByteArrayInputStream(data), data.size.toLong()).apply {
                if (noStore) addHeader("Cache-Control", "no-store")
            }
        }

        private fun text(status: Response.IStatus, body: String) = newFixedLengthResponse(status, "text/plain", body)
    }
}

/** At most 24 connections (a TV opens a handful); more are closed instead of piling up threads. */
private class CastAsyncRunner : NanoHTTPD.AsyncRunner {
    private val running = Collections.synchronizedSet(LinkedHashSet<NanoHTTPD.ClientHandler>())
    private val pool = ThreadPoolExecutor(0, 24, 10, TimeUnit.SECONDS, SynchronousQueue()) { r ->
        Thread(r, "mehrnaz-cast").apply { isDaemon = true }
    }

    override fun exec(clientHandler: NanoHTTPD.ClientHandler) {
        running.add(clientHandler)
        try {
            pool.execute(clientHandler)
        } catch (_: RejectedExecutionException) {
            running.remove(clientHandler)
            clientHandler.close()
        }
    }

    override fun closed(clientHandler: NanoHTTPD.ClientHandler) {
        running.remove(clientHandler)
    }

    override fun closeAll() {
        synchronized(running) { running.toList() }.forEach { it.close() }
        pool.shutdownNow()
    }
}
