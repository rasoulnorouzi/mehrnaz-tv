package app.bolbol.tv.core.cast

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.bolbol.tv.core.lanremote.AndroidLanAddress
import app.bolbol.tv.core.model.PlaybackProgress
import app.bolbol.tv.core.model.PlaybackRequest
import app.bolbol.tv.core.model.StreamOption
import app.bolbol.tv.core.model.SubtitleBackground
import app.bolbol.tv.core.model.SubtitleStyle
import app.bolbol.tv.core.model.WatchRepository
import app.bolbol.tv.core.player.ProgressSavePolicy
import app.bolbol.tv.core.player.SaveReason
import app.bolbol.tv.core.player.subtitles.SubtitleLoadException
import app.bolbol.tv.core.player.subtitles.SubtitleLoader
import app.bolbol.tv.core.player.subtitles.SubtitleTrack
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Plays films on a TV instead of the phone (docs/phone.md §Casting). One per process, main thread.
 *
 * It finds TVs ([targets]), hands one a film ([cast]), mirrors what the TV does in [session], and saves watch progress
 * by the same rules as the phone's own player. [CastService] keeps the process alive meanwhile.
 */
class CastManager(
    context: Context,
    client: OkHttpClient,
    private val watch: WatchRepository,
    private val subtitles: SubtitleLoader,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lanAddress = AndroidLanAddress(appContext)
    private val lan = LanNetwork(appContext)

    /** Films and TVs: no app interceptors (they are for the API), no disk cache, no overall time limit. */
    private val mediaClient by lazy {
        client.newBuilder().apply { interceptors().clear(); networkInterceptors().clear() }.cache(null)
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
    }
    private val tvClient by lazy { mediaClient.newBuilder().socketFactory(lan.socketFactory).connectTimeout(5, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build() }

    private val server = LanMediaServer(lanAddress)
    private val google by lazy { GoogleCast(appContext) }
    private val dlna by lazy { DlnaDiscovery(appContext, tvClient, lanAddress, lan::bind) }
    private var dlnaDevices: List<DlnaDevice> = emptyList()

    private val _session = MutableStateFlow<CastSession?>(null)

    /** What the TV is doing; null when nothing is cast. */
    val session: StateFlow<CastSession?> = _session.asStateFlow()

    private val _finished = MutableSharedFlow<PlaybackRequest>(extraBufferCapacity = 1)

    /** A film ended on the TV by itself (the app starts the next episode). */
    val finished: SharedFlow<PlaybackRequest> = _finished.asSharedFlow()

    private val _left = MutableSharedFlow<PlaybackRequest>(extraBufferCapacity = 4)

    /** A film stopped being cast (stopped, ended or replaced): its last position is saved. */
    val left: SharedFlow<PlaybackRequest> = _left.asSharedFlow()

    private var link: CastLink? = null
    private var linkTarget: CastTarget? = null
    private var job: Job? = null
    private var mirror: Job? = null
    private var published: PublishedMedia? = null
    private var track: SubtitleTrack? = null
    private var style = SubtitleStyle()
    private val savePolicy = ProgressSavePolicy()

    /** TVs on this Wi-Fi, searched for while collected. The browser way is always last. */
    fun targets(): Flow<List<CastTarget>> = combine(
        google.devices().onStart { emit(emptyList()) },
        dlna.devices().onStart { emit(emptyList()) },
    ) { cast, renderers ->
        dlnaDevices = renderers
        // A TV that offers both is listed once, by its better way.
        val castNames = cast.map { it.name }.toSet()
        cast + renderers.filter { it.name !in castNames }.map { CastTarget(it.udn, it.name, CastKind.DLNA, it.model) } + CastTarget.Browser
    }

    /** True when there is a Wi-Fi/LAN a TV could share with the phone. */
    fun hasLan(): Boolean = lanAddress() != null

    /** The phone's traffic goes through a VPN, which usually hides the TVs on the Wi-Fi from it. */
    fun vpnActive(): Boolean = lan.vpnActive()

    fun cast(target: CastTarget, request: PlaybackRequest, stream: StreamOption, startMs: Long, subtitleOffsetMs: Int, style: SubtitleStyle) {
        val previous = _session.value
        if (previous != null) {
            save(previous, SaveReason.SWITCH)
            if (previous.request.key != request.key) _left.tryEmit(previous.request)
        }
        this.style = style
        savePolicy.reset(SystemClock.elapsedRealtime(), startMs)
        _session.value = CastSession(target, request, stream, CastPhase.CONNECTING, startMs, subtitleOffsetMs = subtitleOffsetMs)
        CastService.start(appContext)
        val old = job
        mirror?.cancel()
        job = scope.launch {
            old?.cancel()
            old?.join()
            try {
                begin(target, request, stream, startMs, subtitleOffsetMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CastLinkException) {
                Log.i(TAG, "cast failed: ${e.failure}")
                _session.update { it?.copy(phase = CastPhase.FAILED, failure = e.failure) }
            }
        }
    }

    private suspend fun begin(target: CastTarget, request: PlaybackRequest, stream: StreamOption, startMs: Long, offsetMs: Int) {
        if (linkTarget != target) {
            link?.close()
            link = null
            linkTarget = null
        }
        val base = withContext(Dispatchers.IO) { server.start() } ?: throw CastLinkException(CastFailure.NO_WIFI)
        val subtitleUrl = stream.subtitleUrl.takeIf { style.enabled }
        val cues = subtitleUrl?.let {
            try {
                subtitles.load(it)
            } catch (e: SubtitleLoadException) {
                Log.i(TAG, "no subtitle: ${e.message}")
                null
            }
        }
        track = cues
        _session.update { it?.copy(subtitleMissing = subtitleUrl != null && cues == null) }
        val local = stream.url.startsWith("file:")
        val source = if (local) FileMediaSource(File(URI(stream.url))) else HttpMediaSource(mediaClient, stream.url)
        val media = server.publish(source, cues?.let { SubtitleExport.webVtt(it, offsetMs) }, cues?.let { SubtitleExport.srt(it, offsetMs) })
        published = media
        val relay = server.videoUrl(media)
        val direct = when {
            local -> false
            // The TV has no VPN: what the phone can open through one, the TV may not.
            target.kind == CastKind.GOOGLE_CAST -> !lan.vpnActive() && (cues == null || withContext(Dispatchers.IO) { allowsCors(stream.url) })
            target.kind == CastKind.BROWSER -> true
            else -> false
        }
        val linkMedia = LinkMedia(
            id = media.token,
            title = request.title.faTitle.ifBlank { request.title.title },
            line = request.subtitleLine,
            posterUrl = request.title.posterUrl?.takeIf { it.startsWith("http") },
            videoUrl = if (direct) stream.url else relay,
            relayUrl = relay,
            vttUrl = cues?.let { server.vttUrl(media) },
            srtUrl = cues?.let { server.srtUrl(media) },
            startMs = startMs,
        )
        val active = link ?: open(target).also { link = it; linkTarget = target }
        if (active is BrowserLink) {
            active.setSubtitles(cues?.let { SubtitleExport.json(it, offsetMs) } ?: "[]", browserStyle(style))
            server.tvPage = active
            _session.update { it?.copy(browserUrl = base) }
        }
        mirror?.cancel()
        val spare = active.loadOrRelay(linkMedia)
        mirror = scope.launch { mirror(active, spare) }
    }

    /** [spare]: the same film through the phone, for when the TV gives up on the site in the middle. */
    private suspend fun mirror(active: CastLink, spare: LinkMedia?) {
        var next = spare
        active.state.collect { state ->
            val media = next
            if (state.phase == CastPhase.FAILED && media != null) {
                next = null
                Log.i(TAG, "the TV gave up on the site; through the phone now")
                val at = _session.value?.positionMs ?: media.startMs
                _session.update { it?.copy(phase = CastPhase.CONNECTING) }
                try {
                    active.load(media.copy(startMs = at))
                } catch (e: CastLinkException) {
                    _session.update { it?.copy(phase = CastPhase.FAILED, failure = e.failure) }
                }
            } else {
                onLinkState(state)
            }
        }
    }

    private suspend fun open(target: CastTarget): CastLink = when (target.kind) {
        CastKind.GOOGLE_CAST -> google.connect(target, style)
        CastKind.DLNA -> DlnaLink(
            dlnaDevices.firstOrNull { it.udn == target.id }?.avTransportUrl ?: throw CastLinkException(CastFailure.TV_UNREACHABLE),
            tvClient, scope,
        )
        CastKind.BROWSER -> BrowserLink(scope)
    }

    private fun onLinkState(state: LinkState) {
        val before = _session.value ?: return
        val now = before.copy(phase = state.phase, positionMs = state.positionMs, durationMs = state.durationMs, failure = state.failure)
        _session.value = now
        when {
            state.closedByTv -> stop()
            state.phase == CastPhase.ENDED && before.phase != CastPhase.ENDED -> {
                save(now, SaveReason.ENDED)
                _finished.tryEmit(now.request)
            }
            state.phase == CastPhase.PAUSED && before.phase != CastPhase.PAUSED -> save(now, SaveReason.PAUSE)
            state.phase == CastPhase.FAILED && before.phase != CastPhase.FAILED -> save(now, SaveReason.ERROR)
            state.phase == CastPhase.PLAYING -> save(now, SaveReason.TICK)
        }
    }

    private fun save(session: CastSession, reason: SaveReason) {
        val progress: PlaybackProgress = savePolicy.evaluate(
            session.request.key, session.positionMs, session.durationMs, ended = reason == SaveReason.ENDED,
            reason, SystemClock.elapsedRealtime(), System.currentTimeMillis(),
        ) ?: return
        scope.launch {
            try {
                watch.saveProgress(session.request.title, progress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "saveProgress failed", e)
            }
        }
    }

    fun togglePlayPause() {
        val s = _session.value ?: return
        if (s.phase == CastPhase.ENDED || s.phase == CastPhase.FAILED) retry() else command { if (s.isPlaying) it.pause() else it.play() }
    }

    fun seekTo(positionMs: Long) {
        val s = _session.value ?: return
        val target = positionMs.coerceIn(0, if (s.durationMs > 0) s.durationMs else Long.MAX_VALUE)
        command { it.seekTo(target) }
    }

    fun seekBy(deltaMs: Long) {
        _session.value?.let { seekTo(it.positionMs + deltaMs) }
    }

    /** Again from where it stopped (from the start after the end). */
    fun retry() {
        val s = _session.value ?: return
        cast(s.target, s.request, s.stream, if (s.phase == CastPhase.ENDED) 0 else s.positionMs, s.subtitleOffsetMs, style)
    }

    fun switchStream(stream: StreamOption) {
        val s = _session.value ?: return
        cast(s.target, s.request, stream, s.positionMs, s.subtitleOffsetMs, style)
    }

    /** The browser page takes new timings at once; other TVs only read subtitles at the start, so the film reloads. */
    fun setSubtitleOffset(offsetMs: Int) {
        val s = _session.value ?: return
        val browser = link as? BrowserLink
        val cues = track
        if (browser != null && cues != null) {
            _session.value = s.copy(subtitleOffsetMs = offsetMs)
            browser.setSubtitles(SubtitleExport.json(cues, offsetMs), browserStyle(style))
        } else {
            cast(s.target, s.request, s.stream, s.positionMs, offsetMs, style)
        }
    }

    private fun command(block: suspend (CastLink) -> Unit) {
        val active = link ?: return
        scope.launch {
            try {
                block(active)
            } catch (e: CastLinkException) {
                Log.i(TAG, "command failed: ${e.failure}") // the state poll tells the user if the TV is really gone
            }
        }
    }

    /** Ends casting and saves the place. */
    fun stop() {
        val s = _session.value ?: return
        if (s.phase != CastPhase.ENDED) save(s, SaveReason.STOP)
        _session.value = null
        _left.tryEmit(s.request)
        mirror?.cancel()
        val old = job
        val active = link
        link = null
        linkTarget = null
        track = null
        published = null
        job = scope.launch {
            old?.cancel()
            old?.join()
            // `old` may have opened a link of its own just before it was cancelled.
            (link ?: active)?.close()
            link = null
            linkTarget = null
            withContext(Dispatchers.IO) { server.stop() }
        }
    }

    /** Can Google's receiver page read this film together with a subtitle file? It needs the CDN's permission (CORS). */
    private fun allowsCors(url: String): Boolean = try {
        val request = Request.Builder().url(url).header("Range", "bytes=0-0").header("Origin", "https://www.gstatic.com").build()
        mediaClient.newCall(request).execute().use { r -> r.isSuccessful && r.header("Access-Control-Allow-Origin") in setOf("*", "https://www.gstatic.com") }
    } catch (_: IOException) {
        false
    }

    private companion object {
        const val TAG = "MehrnazCast"
    }
}

/**
 * Loads [media]; when the TV refuses to play it from the site, once more through the phone. Returns the phone's copy while it
 * is still unused. The browser page tries both by itself, and DLNA always uses the phone.
 */
internal suspend fun CastLink.loadOrRelay(media: LinkMedia): LinkMedia? {
    val relayed = media.copy(videoUrl = media.relayUrl).takeIf { this !is BrowserLink && media.videoUrl != media.relayUrl }
    try {
        load(media)
        return relayed
    } catch (e: CastLinkException) {
        if (relayed == null || e.failure != CastFailure.TV_REFUSED) throw e
    }
    load(relayed)
    return null
}

/** [SubtitleStyle] for the TV-browser page. */
internal fun browserStyle(style: SubtitleStyle): String {
    val color = "#" + (style.color.argb and 0xFFFFFF).toString(16).padStart(6, '0')
    val look = when (style.background) {
        SubtitleBackground.BOX -> "background:rgba(0,0,0,.6);"
        SubtitleBackground.OUTLINE -> "text-shadow:-2px -2px 0 #000,2px -2px 0 #000,-2px 2px 0 #000,2px 2px 0 #000,0 3px 0 #000,0 -3px 0 #000,3px 0 0 #000,-3px 0 0 #000;"
    }
    val css = "color:$color;font-weight:${if (style.bold) "bold" else "normal"};$look"
    return "{\"on\":${if (style.enabled) 1 else 0},\"scale\":${style.sizeScale},\"bottom\":${style.position.bottomFraction * 100},\"css\":${jsonString(css)}}"
}
