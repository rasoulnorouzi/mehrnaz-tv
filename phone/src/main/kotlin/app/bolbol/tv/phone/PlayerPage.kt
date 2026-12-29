package app.bolbol.tv.phone

import android.content.ComponentCallbacks2
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.exoplayer.ExoPlayer
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.BolbolIcons
import app.bolbol.tv.core.designsystem.SubtitleText
import app.bolbol.tv.core.designsystem.formatEpisodeFa
import app.bolbol.tv.core.designsystem.formatResumeFromFa
import app.bolbol.tv.core.designsystem.toPersianDigits
import app.bolbol.tv.core.model.PlaybackRequest
import app.bolbol.tv.core.model.StreamOption
import app.bolbol.tv.core.model.SubtitleStyle
import app.bolbol.tv.core.model.WatchKey
import app.bolbol.tv.core.player.AutoNextState
import app.bolbol.tv.core.player.PlaybackError
import app.bolbol.tv.core.player.PlaybackSpeeds
import app.bolbol.tv.core.player.PlayerEvent
import app.bolbol.tv.core.player.subtitles.SubtitleOffset
import app.bolbol.tv.feature.playback.PlayerPhase
import app.bolbol.tv.feature.playback.PlayerViewModel
import app.bolbol.tv.feature.playback.episodeRows
import app.bolbol.tv.feature.playback.formatPlaybackTime
import app.bolbol.tv.feature.playback.formatSpeedMultiplier
import app.bolbol.tv.feature.playback.formatSubtitleOffset
import app.bolbol.tv.feature.playback.initialPanelSeason
import kotlinx.coroutines.delay

private sealed interface Resolve {
    data object Loading : Resolve
    data class Ready(val request: PlaybackRequest) : Resolve
    data object Failed : Resolve
}

/** Looks the film's links up, then plays. The TV app's player engine, with touch controls. */
@Composable
fun PlayerPage(app: PhoneApp, route: PlayerRoute, nav: PhoneNav, replace: (WatchKey, Long) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val state by produceState<Resolve>(Resolve.Loading, route, attempt) {
        value = Resolve.Loading
        value = app.playbackRequest(route.key, route.startMs.takeIf { it >= 0 })?.let { Resolve.Ready(it) } ?: Resolve.Failed
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val s = state) {
            Resolve.Loading -> Loading()
            Resolve.Failed -> {
                Message("پخش این مورد ممکن نیست.", action = RETRY, onAction = { attempt++ })
                IconBtn(PhoneIcons.Back, "بازگشت", Modifier.displayCutoutPadding().padding(8.dp), onClick = nav.back)
            }
            is Resolve.Ready -> {
                val vm: PlayerViewModel = viewModel(
                    key = "player-${route.key.asString()}",
                    factory = PlayerViewModel.factory(s.request, app.playerFactory, app.data.watch, app.data.prefs, app.downloads),
                )
                Player(vm, nav, onExit = { app.pushProgress(route.key); nav.back() }, replace)
            }
        }
    }
}

/**
 * Landscape and no system bars while the player is the page on top. Used by [PhoneRoot], not by the page: when the next episode
 * replaces the player, the old page is disposed after the new one has opened and would undo its full screen.
 */
@Composable
internal fun FullScreen() {
    val activity = LocalActivity.current ?: return
    val bars = remember(activity) { WindowCompat.getInsetsController(activity.window, activity.window.decorView) }
    // Android shows the bars again when the app was left and reopened, and ignores hide() until the window has focus.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused) bars.hide(WindowInsetsCompat.Type.systemBars()) }
    DisposableEffect(activity) {
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}

private enum class Panel { SETTINGS, EPISODES }

@Composable
private fun Player(vm: PlayerViewModel, nav: PhoneNav, onExit: () -> Unit, replace: (WatchKey, Long) -> Unit) {
    val c = vm.controller
    val screen by vm.screen.collectAsStateWithLifecycle()
    val status by c.status.collectAsStateWithLifecycle()
    val error by c.error.collectAsStateWithLifecycle()
    val style by c.subtitleStyle.collectAsStateWithLifecycle()
    val switching by c.switchingQuality.collectAsStateWithLifecycle()
    val autoNext by vm.autoNext.collectAsStateWithLifecycle()
    var controls by remember { mutableStateOf(true) }
    var touches by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    val playing = screen.phase == PlayerPhase.Playing
    val exit = { vm.prepareExit(); onExit() }
    val currentReplace by rememberUpdatedState(replace)

    BackHandler { if (panel != null) panel = null else exit() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onStop() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (vm.onStart()) controls = true }
    val context = LocalContext.current
    DisposableEffect(vm) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) = vm.onTrimMemory(level)
            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        }
        context.applicationContext.registerComponentCallbacks(callbacks)
        onDispose { context.applicationContext.unregisterComponentCallbacks(callbacks) }
    }
    LaunchedEffect(vm) { vm.playNext.collect { currentReplace(it, 0) } }
    LaunchedEffect(vm) { vm.switchEpisode.collect { currentReplace(it, -1) } }
    LaunchedEffect(vm) { c.events.collect { if (it == PlayerEvent.SubtitleLoadFailed) toast = "زیرنویس بارگذاری نشد" } }
    LaunchedEffect(toast) { if (toast != null) { delay(2_500); toast = null } }
    LaunchedEffect(controls, touches, status.playWhenReady, status.isEnded, panel) {
        if (controls && status.playWhenReady && !status.isEnded && panel == null) { delay(4_000); controls = false }
    }
    LaunchedEffect(status.isEnded) { if (status.isEnded && vm.request.next == null) controls = true }
    LaunchedEffect(panel) { vm.setChromeCovering(panel != null) }

    // A TV connected as a second screen (Miracast, HDMI) gets the film alone; the phone keeps the controls.
    val display = rememberSecondDisplay()
    Box(
        Modifier.fillMaxSize().keepScreenOn().pointerInput(vm) {
            detectTapGestures(
                onTap = { controls = !controls; touches++ },
                onDoubleTap = { at ->
                    val step = when {
                        at.x < size.width * 0.4f -> -10_000L
                        at.x > size.width * 0.6f -> 10_000L
                        else -> 0L
                    }
                    if (step == 0L) c.togglePlayPause() else { c.seekBy(step); toast = if (step > 0) "۱۰ ثانیه جلو" else "۱۰ ثانیه عقب" }
                },
            )
        },
    ) {
        if (display == null) {
            Video(vm.player, status.videoAspectRatio)
            SubtitleLines(vm, style, if (controls && playing) 48 else 0)
        } else {
            SecondScreen(display, vm)
            Fa("فیلم روی «${display.name}» پخش می‌شود", Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp), color = BolbolColors.TextSecondary)
        }
        if (playing && error == null && (status.isBuffering || switching)) CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp))
        AnimatedVisibility(playing && controls && error == null, enter = fadeIn(), exit = fadeOut()) {
            Controls(
                vm, onExit = exit, onTouch = { touches++ }, onPanel = { panel = it },
                onCast = {
                    val stream: StreamOption? = c.stream
                    nav.castTo(CastAsk(vm.request.key, vm.player.currentPosition, stream) { vm.prepareExit(); onExit() })
                },
            )
        }
        (autoNext as? AutoNextState.Counting)?.let { n ->
            val next = vm.request.next
            if (playing && next != null && panel == null && error == null) NextCard(next, n.remainingMs, vm)
        }
        when (val p = screen.phase) {
            is PlayerPhase.AskResume -> Ask(vm.request.title.shown, listOfNotNull(vm.request.subtitleLine)) {
                Button({ vm.onResumeChoice(true) }) { Fa(formatResumeFromFa(p.positionMs)) }
                OutlinedButton({ vm.onResumeChoice(false) }) { Text("از ابتدا") }
            }
            PlayerPhase.NoStreams -> Ask("لینک پخشی برای این عنوان پیدا نشد.") { Button(exit) { Text("بازگشت") } }
            else -> Unit
        }
        error?.let { e ->
            if (playing) Ask(errorText(e.kind)) {
                Button(vm::retry) { Text(RETRY) }
                if (vm.canLowerQuality()) OutlinedButton(vm::lowerQuality) { Text("کیفیت پایین‌تر") }
                OutlinedButton(exit) { Text("بازگشت") }
            }
        }
        toast?.let {
            Fa(it, Modifier.align(Alignment.TopCenter).padding(top = 64.dp).background(Color(0xCC151922), RoundedCornerShape(20.dp)).padding(16.dp, 8.dp))
        }
    }
    when (panel) {
        Panel.SETTINGS -> SettingsSheet(vm, status.stream, screen.offline) { panel = null }
        Panel.EPISODES -> EpisodesSheet(vm) { panel = null }
        null -> Unit
    }
}

private fun errorText(kind: PlaybackError.Kind): String = when (kind) {
    PlaybackError.Kind.NETWORK -> "اتصال به سرور فیلم برقرار نشد. اینترنت را بررسی کنید."
    PlaybackError.Kind.SOURCE_4XX -> "فایل این کیفیت روی سرور پیدا نشد."
    PlaybackError.Kind.SOURCE_5XX -> "سرور فیلم موقتاً در دسترس نیست."
    PlaybackError.Kind.SOURCE_FORMAT -> "فایل ویدیو قابل پخش نیست."
    PlaybackError.Kind.DECODER -> "این گوشی نمی‌تواند این کیفیت را پخش کند."
    PlaybackError.Kind.OTHER -> "پخش با خطا متوقف شد."
}

@Composable
internal fun Video(player: ExoPlayer, aspectRatio: Float) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            { SurfaceView(it).apply { keepScreenOn = true; player.setVideoSurfaceView(this) } },
            // Clipped: a SurfaceView cuts its hole through everything it may draw on, which is the whole window.
            Modifier.aspectRatio(aspectRatio.takeIf { it > 0f } ?: (16f / 9f)).clipToBounds(),
            onRelease = { player.clearVideoSurfaceView(it) },
        )
    }
}

@Composable
internal fun SubtitleLines(vm: PlayerViewModel, style: SubtitleStyle, liftDp: Int) {
    val lines by vm.controller.subtitleLines.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().padding(bottom = liftDp.dp)) { TvSubtitles(lines, style) }
}

/** The TV app's subtitle renderer: it thinks in a 960×540 screen, so the density is scaled to make this area one. */
@Composable
fun TvSubtitles(lines: List<String>, style: SubtitleStyle) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val real = LocalDensity.current
        val scale = (constraints.maxWidth / 960f).coerceAtLeast(real.density * 0.5f)
        CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) { SubtitleText(lines, style) }
    }
}

@Composable
private fun BoxScope.Ask(title: String, lines: List<String> = emptyList(), buttons: @Composable () -> Unit) {
    Column(
        Modifier.align(Alignment.Center).background(Color(0xF0151922), RoundedCornerShape(16.dp)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Fa(title, style = MaterialTheme.typography.titleMedium, align = TextAlign.Center)
        lines.forEach { Fa(it, color = BolbolColors.TextSecondary) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { buttons() }
    }
}

@Composable
private fun Controls(vm: PlayerViewModel, onExit: () -> Unit, onTouch: () -> Unit, onPanel: (Panel) -> Unit, onCast: () -> Unit) {
    val c = vm.controller
    val status by c.status.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(Color(0x80000000)).displayCutoutPadding()) {
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(PhoneIcons.Back, "بازگشت", onClick = onExit)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Fa(vm.request.title.shown, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                vm.request.subtitleLine?.let { Fa(it, style = MaterialTheme.typography.bodySmall, color = BolbolColors.TextSecondary) }
            }
            if (vm.hasEpisodePanel) IconBtn(PhoneIcons.List, "قسمت‌ها") { onPanel(Panel.EPISODES) }
            IconBtn(PhoneIcons.Settings, "تنظیمات پخش") { onPanel(Panel.SETTINGS) }
            IconBtn(PhoneIcons.Cast, "پخش روی تلویزیون", tint = BolbolColors.Accent, size = 28.dp, onClick = onCast)
        }
        // Left-to-right like the timeline: previous on the left, next on the right.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
                val e = vm.episodeButtons
                if (e.visible) IconBtn(PhoneIcons.Previous, "قسمت قبل", Modifier.size(56.dp), size = 36.dp, enabled = e.hasPrevious) { vm.playPreviousEpisode() }
                IconBtn(
                    if (status.playWhenReady && !status.isEnded) PhoneIcons.Pause else BolbolIcons.Play, if (status.playWhenReady) "توقف" else "پخش",
                    Modifier.size(76.dp).background(Color(0x66000000), RoundedCornerShape(50)), size = 52.dp,
                ) { c.togglePlayPause(); onTouch() }
                if (e.visible) IconBtn(PhoneIcons.Next, "قسمت بعد", Modifier.size(56.dp), size = 36.dp, enabled = e.hasNext) { vm.playNextEpisode() }
            }
            val position by c.position.collectAsStateWithLifecycle()
            SeekLine(position.positionMs, position.durationMs, Modifier.align(Alignment.BottomCenter), onTouch) { c.seekTo(it) }
        }
    }
}

/** Time · slider · time, left to right. Seeks once, when the finger lifts. */
@Composable
fun SeekLine(positionMs: Long, durationMs: Long, modifier: Modifier = Modifier, onTouch: () -> Unit = {}, onSeek: (Long) -> Unit) {
    var drag by remember { mutableFloatStateOf(-1f) }
    // After lifting, hold the chosen place until the player reports it (casting takes a second or two).
    var pending by remember { mutableLongStateOf(-1) }
    LaunchedEffect(positionMs) { if (pending >= 0 && kotlin.math.abs(positionMs - pending) < 5_000) pending = -1 }
    LaunchedEffect(pending) { if (pending >= 0) { delay(6_000); pending = -1 } }
    val shown = when {
        drag >= 0 -> (drag * durationMs).toLong()
        pending >= 0 -> pending
        else -> positionMs
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(formatPlaybackTime(shown, durationMs >= 3_600_000).toPersianDigits(), style = MaterialTheme.typography.labelMedium)
            Slider(
                if (durationMs > 0) (shown.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                { drag = it; onTouch() }, Modifier.weight(1f), enabled = durationMs > 0,
                onValueChangeFinished = {
                    if (drag >= 0) { pending = (drag * durationMs).toLong(); onSeek(pending) }
                    drag = -1f
                },
            )
            Text(formatPlaybackTime(durationMs).toPersianDigits(), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun BoxScope.NextCard(next: WatchKey, remainingMs: Long, vm: PlayerViewModel) {
    Row(
        Modifier.align(Alignment.BottomEnd).padding(24.dp, 72.dp).background(Color(0xF0151922), RoundedCornerShape(14.dp)).padding(12.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Column {
            Text("قسمت بعد", color = BolbolColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
            Fa(formatEpisodeFa(next.season, next.episode), style = MaterialTheme.typography.titleSmall)
        }
        Button(vm::playNextNow) { Text("پخش (${((remainingMs + 999) / 1000).toInt().toPersianDigits()})") }
        IconBtn(PhoneIcons.Close, "نه", onClick = vm::dismissAutoNext)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(label: String, content: @Composable () -> Unit) {
    Fa(label, Modifier.padding(horizontal = 20.dp, vertical = 2.dp), MaterialTheme.typography.labelLarge, BolbolColors.TextSecondary)
    FlowRow(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun SettingsSheet(vm: PlayerViewModel, stream: StreamOption?, offline: Boolean, onClose: () -> Unit) {
    val c = vm.controller
    val style by c.subtitleStyle.collectAsStateWithLifecycle()
    val offset by c.subtitleOffsetMs.collectAsStateWithLifecycle()
    val speed by c.speed.collectAsStateWithLifecycle()
    Sheet("تنظیمات پخش", onClose) {
        if (offline) {
            Fa("نسخهٔ ذخیره‌شده پخش می‌شود", Modifier.padding(20.dp, 4.dp), color = BolbolColors.TextSecondary)
        } else if (stream != null) {
            val streams = vm.request.streams
            val audios = streams.map { it.audio }.distinct()
            if (audios.size > 1) Chips("صدا") { audios.forEach { a -> FilterChip(a == stream.audio, { vm.selectAudio(a) }, { Text(a.fa) }) } }
            Chips("کیفیت") {
                streams.filter { it.audio == stream.audio }.map { it.quality }.distinct().sortedDescending()
                    .forEach { q -> FilterChip(q == stream.quality, { vm.selectQuality(q) }, { Text(q.toPersianDigits()) }) }
            }
        }
        Chips("سرعت پخش") {
            PlaybackSpeeds.CHOICES.forEach { s -> FilterChip(s == speed, { vm.setSpeed(s) }, { Text(if (PlaybackSpeeds.isNormal(s)) "عادی" else formatSpeedMultiplier(s)) }) }
        }
        if (stream?.subtitleUrl != null) {
            Chips("زیرنویس") {
                FilterChip(style.enabled, { vm.setSubtitlesEnabled(true) }, { Text("روشن") })
                FilterChip(!style.enabled, { vm.setSubtitlesEnabled(false) }, { Text("خاموش") })
            }
            Chips("اندازهٔ زیرنویس") {
                SubtitleStyle.SIZE_STEPS.zip(listOf("کوچک", "معمولی", "بزرگ", "خیلی بزرگ")).forEach { (size, label) ->
                    FilterChip(size == style.sizeScale, { vm.setSubtitleSize(size) }, { Text(label) })
                }
            }
            OffsetLine(offset) { vm.shiftSubtitles(it - offset) }
        }
    }
}

/** «زودتر / دیرتر» for subtitles that are not in step with the voices. */
@Composable
fun OffsetLine(offsetMs: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ onChange(SubtitleOffset.shift(offsetMs, -SubtitleOffset.SMALL_STEP_MS)) }) { Text("زودتر") }
        Fa("همگام‌سازی: ${formatSubtitleOffset(offsetMs)} ثانیه", Modifier.weight(1f), align = TextAlign.Center)
        TextButton({ onChange(SubtitleOffset.shift(offsetMs, SubtitleOffset.SMALL_STEP_MS)) }) { Text("دیرتر") }
    }
}

@Composable
private fun EpisodesSheet(vm: PlayerViewModel, onClose: () -> Unit) {
    val progress by vm.titleProgress.collectAsStateWithLifecycle()
    val seasons = vm.request.seasons
    var number by remember { mutableStateOf(initialPanelSeason(seasons, vm.request.key)) }
    val season = seasons.firstOrNull { it.number == number } ?: return
    Sheet("قسمت‌ها", onClose) {
        if (seasons.size > 1) Chips("فصل") { seasons.forEach { s -> FilterChip(s.number == number, { number = s.number }, { Text(s.number.toPersianDigits()) }) } }
        episodeRows(vm.request.key.postId, season, progress, vm.request.key).forEach { row ->
            Line(
                "قسمت ${row.number.toPersianDigits()}", if (row.watched) BolbolIcons.Check else BolbolIcons.Play,
                detail = if (row.current) "در حال پخش" else row.title, enabled = row.playable && !row.current,
                tint = if (row.current) BolbolColors.Accent else BolbolColors.TextPrimary,
            ) { onClose(); vm.switchToEpisode(row.key) }
        }
    }
}
