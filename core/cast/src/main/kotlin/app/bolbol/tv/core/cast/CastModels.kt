package app.bolbol.tv.core.cast

import app.bolbol.tv.core.model.PlaybackRequest
import app.bolbol.tv.core.model.StreamOption

/** How a TV is reached. */
enum class CastKind {
    /** Chromecast, Android/Google TV, and TVs with "Google Cast" built in. */
    GOOGLE_CAST,

    /** Most LG, Samsung, Sony, Panasonic … TVs: the TV fetches the film from the phone (UPnP/DLNA). */
    DLNA,

    /** Any TV with a web browser: the viewer opens the address the phone shows. */
    BROWSER,
}

/** One TV in the picker. */
data class CastTarget(val id: String, val name: String, val kind: CastKind, val detail: String? = null) {
    companion object {
        /** Always offered; needs no discovery. */
        val Browser = CastTarget("browser", "مرورگر تلویزیون", CastKind.BROWSER)
    }
}

enum class CastPhase {
    /** Reaching the TV / handing it the film. */
    CONNECTING,

    /** [CastKind.BROWSER] only: nobody has opened the address on the TV yet. */
    WAITING_FOR_TV,
    BUFFERING,
    PLAYING,
    PAUSED,
    ENDED,
    FAILED,
}

enum class CastFailure {
    /** The phone is not on a Wi-Fi / LAN the TV could reach it on. */
    NO_WIFI,

    /** The TV did not answer, or refused the connection. */
    TV_UNREACHABLE,

    /** The TV answered but could not play the film. */
    TV_REFUSED,
}

/** What the TV is doing now, for the remote screen, the mini bar and the notification. */
data class CastSession(
    val target: CastTarget,
    val request: PlaybackRequest,
    val stream: StreamOption,
    val phase: CastPhase,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val failure: CastFailure? = null,
    /** [CastKind.BROWSER]: what to type in the TV's browser, e.g. `http://192.168.1.5:8080`. */
    val browserUrl: String? = null,
    val subtitleOffsetMs: Int = 0,
    /** The stream has a subtitle file but it could not be loaded; the film plays without it. */
    val subtitleMissing: Boolean = false,
) {
    val isPlaying: Boolean get() = phase == CastPhase.PLAYING || phase == CastPhase.BUFFERING
}

/** What a link reports back. */
internal data class LinkState(
    val phase: CastPhase = CastPhase.CONNECTING,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val failure: CastFailure? = null,
    /** The TV side ended the session (stopped with the TV's remote, another phone took over, …). */
    val closedByTv: Boolean = false,
)

/** Everything a link needs to start a film. URLs are reachable from the TV. */
internal data class LinkMedia(
    val id: String,
    val title: String,
    val line: String?,
    val posterUrl: String?,
    /** First choice; may be the CDN itself or the phone. */
    val videoUrl: String,
    /** The phone's relay of the same film (= [videoUrl] when it is already the relay). */
    val relayUrl: String,
    val vttUrl: String?,
    val srtUrl: String?,
    val startMs: Long,
)

internal class CastLinkException(val failure: CastFailure, cause: Throwable? = null) : Exception(failure.name, cause)

/** One way of driving a TV. Call from the main thread. */
internal interface CastLink {
    val state: kotlinx.coroutines.flow.StateFlow<LinkState>

    /** Starts [media], replacing what plays. Throws [CastLinkException]. */
    suspend fun load(media: LinkMedia)
    suspend fun play()
    suspend fun pause()
    suspend fun seekTo(positionMs: Long)

    /** Stops the film on the TV and lets go of it. Never throws. */
    suspend fun close()
}
