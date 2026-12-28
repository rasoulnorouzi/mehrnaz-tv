package app.bolbol.tv.core.cast

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.util.Log
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import app.bolbol.tv.core.model.SubtitleBackground
import app.bolbol.tv.core.model.SubtitleColor
import app.bolbol.tv.core.model.SubtitleStyle
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.TextTrackStyle
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession as GmsSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.images.WebImage
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Named in the manifest; Google's own receiver app plays the film, so nothing has to be registered with Google. */
class PhoneCastOptions : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        // CastService shows one notification for every kind of TV.
        .setCastMediaOptions(CastMediaOptions.Builder().setNotificationOptions(null).setMediaSessionEnabled(false).build())
        .setStopReceiverApplicationWhenEndingSession(true)
        .setResumeSavedSession(false)
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** Google Cast through Play services. Everything here is main-thread, and absent on phones without Play services. */
internal class GoogleCast(context: Context) {
    private val appContext = context.applicationContext
    private var cast: CastContext? = null

    private val selector: MediaRouteSelector = MediaRouteSelector.Builder()
        .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
        .build()

    private suspend fun context(): CastContext? {
        cast?.let { return it }
        return try {
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) != ConnectionResult.SUCCESS) return null
            suspendCancellableCoroutine { c ->
                CastContext.getSharedInstance(appContext, executor).addOnCompleteListener { task ->
                    if (c.isActive) c.resume(if (task.isSuccessful) task.result else null)
                }
            }.also { cast = it }
        } catch (e: RuntimeException) {
            Log.i(TAG, "no Google Cast: ${e.message}")
            null
        }
    }

    /** Cast TVs on the Wi-Fi while collected. */
    fun devices(): Flow<List<CastTarget>> = callbackFlow {
        if (context() == null) {
            trySend(emptyList())
            awaitClose()
            return@callbackFlow
        }
        val router = MediaRouter.getInstance(appContext)
        fun publish() {
            trySend(
                router.routes.filter { !it.isDefault && it.isEnabled && it.matchesSelector(selector) }
                    .map { CastTarget(it.id, it.name, CastKind.GOOGLE_CAST, it.description) },
            )
        }
        val callback = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = publish()
            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = publish()
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = publish()
        }
        router.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        publish()
        awaitClose { router.removeCallback(callback) }
    }

    suspend fun connect(target: CastTarget, style: SubtitleStyle): GoogleCastLink {
        val cast = context() ?: throw CastLinkException(CastFailure.TV_UNREACHABLE)
        val router = MediaRouter.getInstance(appContext)
        val route = router.routes.firstOrNull { it.id == target.id } ?: throw CastLinkException(CastFailure.TV_UNREACHABLE)
        val started = CompletableDeferred<GmsSession?>()
        val link = GoogleCastLink(style) { runCatching { cast.sessionManager.endCurrentSession(true) } }
        val listener = object : SessionManagerListener<GmsSession> {
            override fun onSessionStarted(session: GmsSession, id: String) { started.complete(session) }
            override fun onSessionStartFailed(session: GmsSession, error: Int) { started.complete(null) }
            override fun onSessionEnded(session: GmsSession, error: Int) {
                started.complete(null)
                cast.sessionManager.removeSessionManagerListener(this, GmsSession::class.java)
                link.onSessionEnded()
            }
            override fun onSessionStarting(session: GmsSession) = Unit
            override fun onSessionEnding(session: GmsSession) = Unit
            override fun onSessionResuming(session: GmsSession, id: String) = Unit
            override fun onSessionResumed(session: GmsSession, wasSuspended: Boolean) = Unit
            override fun onSessionResumeFailed(session: GmsSession, error: Int) = Unit
            override fun onSessionSuspended(session: GmsSession, reason: Int) = link.onSuspended()
        }
        cast.sessionManager.addSessionManagerListener(listener, GmsSession::class.java)
        router.selectRoute(route)
        val session = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { started.await() }
        val client = session?.remoteMediaClient
        if (client == null) {
            cast.sessionManager.removeSessionManagerListener(listener, GmsSession::class.java)
            router.unselect(MediaRouter.UNSELECT_REASON_STOPPED)
            throw CastLinkException(CastFailure.TV_UNREACHABLE)
        }
        link.attach(client)
        return link
    }

    private companion object {
        const val TAG = "MehrnazCast"
        const val CONNECT_TIMEOUT_MS = 20_000L
        val executor by lazy { Executors.newSingleThreadExecutor() }
    }
}

internal class GoogleCastLink(private val style: SubtitleStyle, private val end: () -> Unit) : CastLink {
    private val _state = MutableStateFlow(LinkState())
    override val state: StateFlow<LinkState> = _state.asStateFlow()
    private var client: RemoteMediaClient? = null
    private var closing = false

    /** Status updates of the previous film still arrive while the next one loads. */
    private var loading = false

    private val callback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = publish()
    }
    private val progress = RemoteMediaClient.ProgressListener { position, duration ->
        if (!loading) _state.update { it.copy(positionMs = position, durationMs = duration.takeIf { d -> d > 0 } ?: it.durationMs) }
    }

    fun attach(client: RemoteMediaClient) {
        this.client = client
        client.registerCallback(callback)
        client.addProgressListener(progress, 1_000)
    }

    private fun publish() {
        val c = client ?: return
        if (loading) return
        val phase = when (c.playerState) {
            MediaStatus.PLAYER_STATE_PLAYING -> CastPhase.PLAYING
            MediaStatus.PLAYER_STATE_PAUSED -> CastPhase.PAUSED
            MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> CastPhase.BUFFERING
            MediaStatus.PLAYER_STATE_IDLE -> when (c.idleReason) {
                MediaStatus.IDLE_REASON_FINISHED -> CastPhase.ENDED
                MediaStatus.IDLE_REASON_ERROR -> CastPhase.FAILED
                MediaStatus.IDLE_REASON_CANCELED -> {
                    _state.update { it.copy(closedByTv = !closing) }
                    return
                }
                else -> return
            }
            else -> return
        }
        _state.update {
            it.copy(
                phase = phase,
                failure = CastFailure.TV_REFUSED.takeIf { phase == CastPhase.FAILED },
                durationMs = c.streamDuration.takeIf { d -> d > 0 } ?: it.durationMs,
            )
        }
    }

    override suspend fun load(media: LinkMedia) {
        val c = client ?: throw CastLinkException(CastFailure.TV_UNREACHABLE)
        loading = true
        _state.value = LinkState(positionMs = media.startMs)
        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, media.title)
            media.line?.let { putString(MediaMetadata.KEY_SUBTITLE, it) }
            media.posterUrl?.let { addImage(WebImage(Uri.parse(it))) }
        }
        val info = MediaInfo.Builder(media.videoUrl)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType("video/mp4")
            .setMetadata(metadata)
        if (media.vttUrl != null) {
            info.setMediaTracks(
                listOf(
                    MediaTrack.Builder(SUBTITLE_TRACK, MediaTrack.TYPE_TEXT)
                        .setSubtype(MediaTrack.SUBTYPE_SUBTITLES).setName("فارسی").setLanguage("fa")
                        .setContentId(media.vttUrl).setContentType("text/vtt").build(),
                ),
            )
            info.setTextTrackStyle(style.toTrackStyle())
        }
        val request = MediaLoadRequestData.Builder().setMediaInfo(info.build()).setAutoplay(true).setCurrentTime(media.startMs)
        if (media.vttUrl != null) request.setActiveTrackIds(longArrayOf(SUBTITLE_TRACK))
        val ok = withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                c.load(request.build()).setResultCallback { if (cont.isActive) cont.resume(it.status.isSuccess) }
            }
        }
        loading = false
        if (ok != true) throw CastLinkException(CastFailure.TV_REFUSED)
        publish()
    }

    override suspend fun play() { client?.play() }
    override suspend fun pause() { client?.pause() }
    override suspend fun seekTo(positionMs: Long) {
        client?.seek(MediaSeekOptions.Builder().setPosition(positionMs).build())
        _state.update { it.copy(positionMs = positionMs) }
    }

    override suspend fun close() {
        closing = true
        detach()
        end()
    }

    fun onSuspended() = _state.update { it.copy(phase = CastPhase.BUFFERING) }

    fun onSessionEnded() {
        detach()
        if (!closing) _state.update { it.copy(closedByTv = true) }
    }

    private fun detach() {
        client?.unregisterCallback(callback)
        client?.removeProgressListener(progress)
        client = null
    }

    private companion object {
        const val SUBTITLE_TRACK = 1L
        const val LOAD_TIMEOUT_MS = 40_000L
    }
}

private fun SubtitleStyle.toTrackStyle(): TextTrackStyle = TextTrackStyle().apply {
    foregroundColor = color.argb
    backgroundColor = if (background == SubtitleBackground.BOX) Color.argb(153, 0, 0, 0) else Color.TRANSPARENT
    if (background == SubtitleBackground.OUTLINE) {
        edgeType = TextTrackStyle.EDGE_TYPE_OUTLINE
        edgeColor = Color.BLACK
    }
    fontScale = sizeScale
    fontGenericFamily = TextTrackStyle.FONT_FAMILY_SANS_SERIF
    fontStyle = if (bold) TextTrackStyle.FONT_STYLE_BOLD else TextTrackStyle.FONT_STYLE_NORMAL
}

/** The same colours as `BolbolColors.Subtitle*`. */
internal val SubtitleColor.argb: Int
    get() = when (this) {
        SubtitleColor.WHITE -> 0xFFFFFFFF
        SubtitleColor.YELLOW -> 0xFFFFE14D
        SubtitleColor.CYAN -> 0xFF7FDBFF
        SubtitleColor.GREEN -> 0xFFA6F28F
        SubtitleColor.PINK -> 0xFFFFB3D1
    }.toInt()
