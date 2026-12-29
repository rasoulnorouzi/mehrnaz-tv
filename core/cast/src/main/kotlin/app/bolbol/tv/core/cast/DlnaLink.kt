package app.bolbol.tv.core.cast

import android.util.Log
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Drives a DLNA TV: SOAP commands, and a one-second poll for where it is. */
internal class DlnaLink(
    private val controlUrl: String,
    private val http: Call.Factory,
    private val scope: CoroutineScope,
    private val pollMs: Long = 1_000,
) : CastLink {
    private val _state = MutableStateFlow(LinkState())
    override val state: StateFlow<LinkState> = _state.asStateFlow()
    private var poll: Job? = null

    override suspend fun load(media: LinkMedia) {
        poll?.cancel()
        _state.value = LinkState(positionMs = media.startMs)
        runCatching { call("Stop") } // some TVs refuse a new film while one plays; others answer an error when idle
        call("SetAVTransportURI", listOf("CurrentURI" to media.relayUrl, "CurrentURIMetaData" to Dlna.didl(media)))
        call("Play", listOf("Speed" to "1"))
        poll = scope.launch { watch(media.startMs) }
    }

    /** DLNA has no start position: seek once the film runs. */
    private suspend fun watch(startMs: Long) {
        var pendingStart = startMs.takeIf { it > 0 }
        var started = false
        var silent = 0
        var idle = 0
        var wasZero = false
        while (true) {
            delay(pollMs)
            val transport: String?
            val info: String
            try {
                transport = Dlna.responseValue(call("GetTransportInfo"), "CurrentTransportState")
                info = call("GetPositionInfo")
                silent = 0
            } catch (e: CastLinkException) {
                // A TV that just woke up or is changing apps can miss a few polls.
                if (++silent >= MAX_SILENT) {
                    _state.update { it.copy(phase = CastPhase.FAILED, failure = CastFailure.TV_UNREACHABLE) }
                    return
                }
                continue
            }
            val duration = Dlna.parseTime(Dlna.responseValue(info, "TrackDuration"))?.takeIf { it > 0 } ?: _state.value.durationMs
            // The film can end between the two questions: "playing", then 0:00:00. Believe a fall to zero the second time.
            val told = Dlna.parseTime(Dlna.responseValue(info, "RelTime"))
            val position = told.takeUnless { it == 0L && !wasZero }
            wasZero = told == 0L
            when (transport) {
                "PLAYING" -> {
                    started = true
                    idle = 0
                    val target = pendingStart
                    if (target != null) {
                        pendingStart = null
                        runCatching { call("Seek", listOf("Unit" to "REL_TIME", "Target" to Dlna.formatTime(target))) }
                        _state.update { it.copy(phase = CastPhase.BUFFERING, durationMs = duration) }
                    } else {
                        _state.update { it.copy(phase = CastPhase.PLAYING, positionMs = position ?: it.positionMs, durationMs = duration) }
                    }
                }
                "PAUSED_PLAYBACK" -> {
                    started = true
                    _state.update { it.copy(phase = CastPhase.PAUSED, positionMs = position ?: it.positionMs, durationMs = duration) }
                }
                "STOPPED", "NO_MEDIA_PRESENT" -> {
                    if (started) {
                        // The TV reports 0:00:00 once stopped, so judge by where it was a moment ago.
                        val s = _state.value
                        val finished = s.durationMs > 0 && s.positionMs >= s.durationMs - END_WINDOW_MS
                        _state.update { if (finished) it.copy(phase = CastPhase.ENDED, positionMs = it.durationMs) else it.copy(closedByTv = true) }
                        return
                    }
                    if (++idle >= MAX_IDLE) {
                        _state.update { it.copy(phase = CastPhase.FAILED, failure = CastFailure.TV_REFUSED) }
                        return
                    }
                }
                else -> _state.update { it.copy(phase = CastPhase.BUFFERING, durationMs = duration) } // TRANSITIONING
            }
        }
    }

    override suspend fun play() {
        call("Play", listOf("Speed" to "1"))
        _state.update { it.copy(phase = CastPhase.PLAYING) }
    }

    override suspend fun pause() {
        call("Pause")
        _state.update { it.copy(phase = CastPhase.PAUSED) }
    }

    override suspend fun seekTo(positionMs: Long) {
        call("Seek", listOf("Unit" to "REL_TIME", "Target" to Dlna.formatTime(positionMs)))
        _state.update { it.copy(positionMs = positionMs) }
    }

    override suspend fun close() {
        poll?.cancel()
        runCatching { call("Stop") }
    }

    private suspend fun call(action: String, args: List<Pair<String, String>> = emptyList()): String = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(controlUrl)
                .header("SOAPACTION", Dlna.soapAction(action))
                .post(Dlna.envelope(action, args).toByteArray().toRequestBody(XML))
                .build()
            http.newCall(request).execute().use { r ->
                val body = r.body.source().let { if (it.request(MAX_BODY + 1)) "" else it.buffer.readUtf8() }
                if (!r.isSuccessful) {
                    Log.i("MehrnazCast", "$action: HTTP ${r.code} ${Dlna.responseValue(body, "errorCode")}")
                    throw CastLinkException(CastFailure.TV_REFUSED)
                }
                body
            }
        } catch (e: IOException) {
            throw CastLinkException(CastFailure.TV_UNREACHABLE, e)
        }
    }

    private companion object {
        val XML = "text/xml; charset=\"utf-8\"".toMediaType()
        const val MAX_BODY = 256L * 1024
        const val MAX_SILENT = 8
        const val MAX_IDLE = 25
        const val END_WINDOW_MS = 15_000L
    }
}
