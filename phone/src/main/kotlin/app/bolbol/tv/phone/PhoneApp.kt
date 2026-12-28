package app.bolbol.tv.phone

import android.app.Application
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import app.bolbol.tv.core.cast.CastManager
import app.bolbol.tv.core.cast.CastManagerOwner
import app.bolbol.tv.core.cast.CastTarget
import app.bolbol.tv.core.data.DataGraph
import app.bolbol.tv.core.data.downloadDao
import app.bolbol.tv.core.download.DownloadRepositoryImpl
import app.bolbol.tv.core.model.DownloadRepository
import app.bolbol.tv.core.model.DownloadStatus
import app.bolbol.tv.core.model.PlaybackRequest
import app.bolbol.tv.core.model.StreamOption
import app.bolbol.tv.core.model.TitleSummary
import app.bolbol.tv.core.model.UpdateRepository
import app.bolbol.tv.core.model.WatchKey
import app.bolbol.tv.core.model.pick
import app.bolbol.tv.core.model.playbackRequest
import app.bolbol.tv.core.player.PlayerFactory
import app.bolbol.tv.core.update.UpdateRepositoryImpl
import app.bolbol.tv.core.update.UpdateSettings
import app.bolbol.tv.feature.details.MyListActions
import app.bolbol.tv.feature.settings.AppSettings
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath

/** The phone app's dependency graph: the same repositories as the TV app, plus casting (docs/phone.md). */
class PhoneApp : Application(), SingletonImageLoader.Factory, CastManagerOwner {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val data: DataGraph by lazy { DataGraph(this) }
    val playerFactory: PlayerFactory by lazy { PlayerFactory(this, data.okHttpClient) }
    val appSettings: AppSettings by lazy { AppSettings(this) }
    val downloads: DownloadRepository by lazy { DownloadRepositoryImpl(this, data.okHttpClient, data.downloadDao) }
    val updateSettings: UpdateSettings by lazy { UpdateSettings(this) }

    /** Reads the phone app's own channel; the TV and the box have theirs (docs/update.md). */
    val updates: UpdateRepository by lazy {
        val plain = data.okHttpClient.newBuilder().apply {
            interceptors().clear()
            networkInterceptors().clear()
        }.cache(null).build()
        UpdateRepositoryImpl(
            this, plain, versionCode,
            manifestUrlProvider = { updateSettings.manifestUrlOverride.ifBlank { UPDATE_URL } },
            settings = updateSettings,
        )
    }

    override val castManager: CastManager by lazy {
        CastManager(this, data.okHttpClient, data.watch, playerFactory.subtitleLoader).also(::followCasting)
    }

    private val versionCode: Int by lazy {
        runCatching { PackageInfoCompat.getLongVersionCode(packageManager.getPackageInfo(packageName, 0)).toInt() }.getOrDefault(0)
    }
    val versionName: String by lazy {
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
    }

    val myListActions: MyListActions by lazy {
        object : MyListActions {
            override fun isInMyList(postId: Long): Flow<Boolean> = data.account.isInMyList(postId)
            override suspend fun setInMyList(title: TitleSummary, inList: Boolean) {
                data.account.setInMyList(title, inList)
                appScope.launch { data.account.syncMyList() }
            }
        }
    }

    /** Sends the saved position to the site (signed in only), a moment after the player's or the TV's last save. */
    fun pushProgress(key: WatchKey) {
        appScope.launch {
            delay(1_500)
            data.watch.progress(key)?.let { data.pushProgress(it) }
        }
    }

    private var backgroundStarted = false

    /** After the first frame. The same jobs as the TV app, without the TV home-screen row. */
    fun startBackgroundWork() {
        if (backgroundStarted) return
        backgroundStarted = true
        appScope.launch {
            runCatching { data.pullProgress() }
            runCatching { data.account.syncMyList() }
        }
        appScope.launch {
            while (true) {
                runCatching { data.refreshSearchIndex() }
                delay(6 * 60 * 60 * 1000L)
            }
        }
        appScope.launch { downloads }
        appScope.launch { runCatching { updates.check(force = false) } }
    }

    // ---- what to play ----------------------------------------------------------------------

    /** Fresh links for [key]; with no internet a saved copy still plays. Null when neither exists. */
    suspend fun playbackRequest(key: WatchKey, startMs: Long?): PlaybackRequest? = try {
        data.catalog.details(key.postId).playbackRequest(key, startMs)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        runCatching {
            downloads.downloadsForTitle(key.postId).first()
                .firstOrNull { it.key == key && it.status == DownloadStatus.COMPLETED }
                ?.let { PlaybackRequest(it.key, it.title, it.subtitleLine, listOf(it.stream), startMs, next = null) }
        }.getOrNull()
    }

    // ---- casting ---------------------------------------------------------------------------

    private val _castPreparing = MutableStateFlow(false)

    /** Between the tap and the moment [CastManager.session] exists (fetching the film's links). */
    val castPreparing: StateFlow<Boolean> = _castPreparing
    private var castJob: Job? = null

    /** Plays [key] on [target]. [startMs] null = where it was left. [stream] null = the saved copy or the usual choice. */
    fun castTitle(target: CastTarget, key: WatchKey, startMs: Long?, stream: StreamOption? = null, onFailed: () -> Unit = {}) {
        castJob?.cancel()
        _castPreparing.value = true
        castJob = mainScope.launch {
            try {
                val request = playbackRequest(key, null)
                val chosen = stream ?: request?.let { savedCopy(key) ?: it.streams.pick(data.prefs.titlePrefs(key.postId) ?: data.prefs.globalPrefs().first()) }
                if (request == null || chosen == null) {
                    onFailed()
                    return@launch
                }
                val start = startMs ?: data.watch.progress(key)?.takeIf { !it.completed && it.positionMs >= 5_000 }?.positionMs ?: 0
                castManager.cast(target, request, chosen, start, data.prefs.subtitleOffsetMs(key.postId), data.prefs.subtitleStyle().first())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MehrnazCast", "castTitle", e)
                onFailed()
            } finally {
                if (castJob == coroutineContext[Job]) _castPreparing.value = false
            }
        }
    }

    private suspend fun savedCopy(key: WatchKey): StreamOption? = runCatching { downloads.offlineMedia(key) }.getOrNull()
        ?.let { m -> m.stream.copy(subtitleUrl = m.subtitleUri ?: m.stream.subtitleUrl) }

    fun setCastSubtitleOffset(key: WatchKey, offsetMs: Int) {
        castManager.setSubtitleOffset(offsetMs)
        appScope.launch { runCatching { data.prefs.saveSubtitleOffsetMs(key.postId, offsetMs) } }
    }

    private fun followCasting(cast: CastManager) {
        mainScope.launch { cast.left.collect { pushProgress(it.key) } }
        mainScope.launch {
            cast.finished.collect { request ->
                val target = cast.session.value?.target ?: return@collect
                val next = request.next
                if (next != null) {
                    castTitle(target, next, startMs = 0)
                } else {
                    delay(8_000) // leave «پایان» on the screens for a moment
                    if (cast.session.value?.request == request) cast.stop()
                }
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { data.okHttpClient })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("bolbol_images").toOkioPath()).maxSizeBytes(96L * 1024 * 1024).build() }
        .crossfade(true)
        .build()

    private companion object {
        const val UPDATE_URL = "https://github.com/rasoulnorouzi/mehrnaz-tv/releases/download/phone/update.json"
    }
}
