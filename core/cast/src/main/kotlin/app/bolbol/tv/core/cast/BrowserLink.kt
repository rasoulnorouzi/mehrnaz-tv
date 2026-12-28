package app.bolbol.tv.core.cast

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Drives the page that the phone serves and a TV's browser shows ([TvPage]). The page asks "what now?" once a second
 * (`/s`), reporting where it is; the answer names the film and the commands it has not confirmed yet.
 */
internal class BrowserLink(
    private val scope: CoroutineScope,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : CastLink, TvPageHandler {
    private class Command(val seq: Int, val op: String, val atMs: Long)

    private val _state = MutableStateFlow(LinkState())
    override val state: StateFlow<LinkState> = _state.asStateFlow()

    private var media: LinkMedia? = null
    private var version = 0
    private var cues = "[]"
    private var cuesVersion = 0
    private var style = "{}"
    private val commands = ArrayDeque<Command>()
    private var seq = 0
    private var lastPoll = 0L
    private var watchdog: Job? = null

    override fun page(): String = TvPage.HTML

    @Synchronized
    fun setSubtitles(cuesJson: String, styleJson: String) {
        cues = cuesJson
        style = styleJson
        cuesVersion++
    }

    override suspend fun load(media: LinkMedia) {
        synchronized(this) {
            this.media = media
            version++
            commands.clear()
            val open = lastPoll != 0L && now() - lastPoll < GONE_MS
            _state.value = LinkState(if (open) CastPhase.CONNECTING else CastPhase.WAITING_FOR_TV, positionMs = media.startMs)
        }
        if (watchdog == null) watchdog = scope.launch {
            while (true) {
                delay(1_000)
                synchronized(this@BrowserLink) {
                    val s = _state.value
                    if (s.phase != CastPhase.WAITING_FOR_TV && s.phase != CastPhase.ENDED && now() - maxOf(lastPoll, 1) > GONE_MS) {
                        _state.value = s.copy(phase = CastPhase.WAITING_FOR_TV) // the page was closed: keep the place
                    }
                }
            }
        }
    }

    @Synchronized
    override fun poll(query: Map<String, String>): String {
        val m = media ?: return "{}"
        lastPoll = now()
        val fresh = query["v"]?.toIntOrNull() == version
        if (fresh) {
            val ack = query["a"]?.toIntOrNull() ?: 0
            while (commands.isNotEmpty() && commands.first().seq <= ack) commands.removeFirst()
            val phase = when (query["st"]) {
                "playing" -> CastPhase.PLAYING
                "paused" -> CastPhase.PAUSED
                "ended" -> CastPhase.ENDED
                "error" -> CastPhase.FAILED
                else -> CastPhase.BUFFERING
            }
            val position = query["p"]?.toLongOrNull()?.coerceAtLeast(0)
            val duration = query["d"]?.toLongOrNull()?.takeIf { it > 0 }
            // While a command is on its way, the page still reports the old place: don't make the slider jump back.
            if (commands.isEmpty()) {
                _state.update {
                    it.copy(
                        phase = phase,
                        positionMs = position ?: it.positionMs,
                        durationMs = duration ?: it.durationMs,
                        failure = CastFailure.TV_REFUSED.takeIf { phase == CastPhase.FAILED },
                    )
                }
            }
        } else {
            _state.update { it.copy(phase = CastPhase.CONNECTING) }
        }
        return buildString {
            append("{\"v\":").append(version).append(",\"cv\":").append(cuesVersion)
            if (!fresh) {
                // A page opened (or reloaded) in the middle starts where the film is, not where it began.
                append(",\"src\":[").append(listOf(m.videoUrl, m.relayUrl).distinct().joinToString(",") { jsonString(it) }).append(']')
                append(",\"title\":").append(jsonString(m.title)).append(",\"line\":").append(jsonString(m.line.orEmpty()))
                append(",\"start\":").append(_state.value.positionMs)
            }
            if (query["cv"]?.toIntOrNull() != cuesVersion) append(",\"cues\":").append(cues).append(",\"style\":").append(style)
            append(",\"cmd\":[").append(commands.joinToString(",") { "{\"n\":${it.seq},\"op\":\"${it.op}\",\"t\":${it.atMs}}" }).append("]}")
        }
    }

    override suspend fun play() = send("play")
    override suspend fun pause() = send("pause")
    override suspend fun seekTo(positionMs: Long) = send("seek", positionMs)

    @Synchronized
    private fun send(op: String, atMs: Long = 0) {
        if (_state.value.phase == CastPhase.WAITING_FOR_TV) {
            if (op == "seek") _state.update { it.copy(positionMs = atMs) }
            return
        }
        commands += Command(++seq, op, atMs)
        _state.update {
            when (op) {
                "play" -> it.copy(phase = CastPhase.PLAYING)
                "pause" -> it.copy(phase = CastPhase.PAUSED)
                else -> it.copy(positionMs = atMs)
            }
        }
    }

    override suspend fun close() {
        watchdog?.cancel()
        synchronized(this) { media = null }
    }

    private companion object {
        const val GONE_MS = 12_000L
    }
}
