package app.bolbol.tv.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.BolbolIcons
import app.bolbol.tv.core.designsystem.formatBytesFa
import app.bolbol.tv.core.designsystem.formatEpisodeFa
import app.bolbol.tv.core.designsystem.formatImdb
import app.bolbol.tv.core.designsystem.formatResumeFromFa
import app.bolbol.tv.core.designsystem.formatRuntimeFa
import app.bolbol.tv.core.designsystem.toPersianDigits
import app.bolbol.tv.core.model.AudioType
import app.bolbol.tv.core.model.DownloadFailure
import app.bolbol.tv.core.model.WatchKey
import app.bolbol.tv.feature.details.DetailsError
import app.bolbol.tv.feature.details.DetailsOverlay
import app.bolbol.tv.feature.details.DetailsUiState
import app.bolbol.tv.feature.details.DetailsViewModel
import app.bolbol.tv.feature.details.DownloadButtonState
import app.bolbol.tv.feature.details.DownloadMessage
import app.bolbol.tv.feature.details.DownloadPickState
import app.bolbol.tv.feature.details.EpisodeItem
import app.bolbol.tv.feature.details.episodeSubtitle
import coil3.compose.AsyncImage

val AudioType.fa: String get() = if (this == AudioType.DUBBED) "دوبله" else "زیرنویس"

fun failureFa(f: DownloadFailure?): String = when (f) {
    DownloadFailure.NO_SPACE -> "فضای خالی گوشی کافی نیست."
    DownloadFailure.NETWORK -> "اتصال اینترنت قطع شد."
    DownloadFailure.SOURCE_GONE -> "این فایل روی سرور پیدا نشد."
    else -> "دانلود انجام نشد."
}

@Composable
fun DetailsPage(vm: DetailsViewModel, nav: PhoneNav) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    when (val s = state) {
        DetailsUiState.Loading -> Column { PageBar("", nav.back); Loading() }
        is DetailsUiState.Error -> Column {
            PageBar("", nav.back)
            Message(
                when (s.error) {
                    DetailsError.OFFLINE -> "اتصال اینترنت برقرار نیست."
                    DetailsError.SERVER_DOWN -> "ارتباط با سرور برقرار نشد. کمی بعد دوباره تلاش کنید."
                    DetailsError.NOT_FOUND -> "این عنوان پیدا نشد."
                    DetailsError.GENERIC -> "مشکلی پیش آمد. دوباره تلاش کنید."
                },
                action = RETRY, onAction = vm::retry,
            )
        }
        is DetailsUiState.Content -> Content(s, vm, nav)
    }
    val overlay by vm.overlay.collectAsStateWithLifecycle()
    when (val o = overlay) {
        is DetailsOverlay.Pick -> DownloadSheet(o.state, vm, nav)
        is DetailsOverlay.ConfirmRemove -> Confirm("دانلود «${o.subtitleLine ?: "این فیلم"}» از گوشی پاک شود؟", "پاک کردن", vm::onConfirmRemoveDownload, vm::closeOverlay)
        null -> Unit
    }
}

@Composable
fun Confirm(text: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) = AlertDialog(
    onDismissRequest = onNo,
    confirmButton = { TextButton(onYes) { Text(yes, color = BolbolColors.Error) } },
    dismissButton = { TextButton(onNo) { Text("نه") } },
    text = { Fa(text, style = MaterialTheme.typography.bodyLarge) },
    containerColor = BolbolColors.SurfaceHigh,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Content(s: DetailsUiState.Content, vm: DetailsViewModel, nav: PhoneNav) {
    val d = s.details
    var episodeMenu by remember { mutableStateOf<EpisodeItem?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item("head") {
            Box(Modifier.fillMaxWidth().height(280.dp)) {
                AsyncImage(d.summary.backdropUrl ?: d.summary.posterUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x99000000), 0.35f to Color.Transparent, 1f to BolbolColors.Background)))
                IconBtn(PhoneIcons.Back, "بازگشت", Modifier.statusBarsPadding().padding(4.dp), onClick = nav.back)
                Row(Modifier.align(Alignment.BottomStart).padding(horizontal = PagePadding), verticalAlignment = Alignment.Bottom) {
                    Cover(d.summary.posterUrl, d.summary.shown, Modifier.size(96.dp, 144.dp))
                    Column(Modifier.padding(start = 14.dp)) {
                        Fa(d.summary.shown, style = MaterialTheme.typography.headlineSmall, maxLines = 3)
                        if (d.summary.title != d.summary.shown) Fa(d.summary.title, color = BolbolColors.TextSecondary, maxLines = 2)
                    }
                }
            }
        }
        item("facts") {
            Column(Modifier.padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val facts = listOfNotNull(
                    d.summary.imdbRating?.takeIf { it > 0 }?.let { "IMDb " + formatImdb(it) },
                    d.summary.year?.toPersianDigits(), d.runtimeMinutes?.takeIf { it > 0 }?.let(::formatRuntimeFa),
                    d.ageRating?.takeIf { it.isNotBlank() }, d.countries.take(2).joinToString("، ").ifEmpty { null },
                )
                Fa(facts.joinToString(" · "), Modifier.padding(top = 12.dp), color = BolbolColors.Accent)
                if (d.genres.isNotEmpty()) Fa(d.genres.joinToString("، "), color = BolbolColors.TextSecondary)
                d.updateText?.takeIf { it.isNotBlank() }?.let { Fa(it, color = BolbolColors.TextSecondary) }
                val play = s.primary
                if (play == null) {
                    Fa("هنوز لینک پخشی برای این عنوان نیست.", color = BolbolColors.TextSecondary)
                } else {
                    val episode = if (play.key.isEpisode) formatEpisodeFa(play.key.season, play.key.episode) else null
                    Button({ nav.play(play.key, play.startPositionMs) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp)) {
                        BtnIcon(BolbolIcons.Play)
                        Fa(listOfNotNull(if (play.resume) formatResumeFromFa(play.startPositionMs) else "پخش", episode).joinToString(" · "), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    }
                    FilledTonalButton(
                        { nav.castTo(CastAsk(play.key, play.startPositionMs)) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp),
                    ) {
                        BtnIcon(PhoneIcons.Cast)
                        Text("پخش روی تلویزیون", style = MaterialTheme.typography.titleSmall)
                    }
                    if (play.resume) TextButton({ nav.play(play.key, 0) }) { Text("پخش از ابتدا") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    s.inMyList?.let { listed ->
                        OutlinedButton(vm::onToggleMyList) { BtnIcon(if (listed) BolbolIcons.Check else BolbolIcons.Add); Text(if (listed) "در لیست من" else "لیست من") }
                    }
                    s.movieDownload?.let { dl ->
                        val key = WatchKey(d.summary.id)
                        OutlinedButton({ onDownload(dl, key, vm) }) { BtnIcon(if (dl == DownloadButtonState.Idle) BolbolIcons.Download else BolbolIcons.Delete); Text(downloadLabel(dl)) }
                    }
                }
                val c = s.choices
                if (c.audioOptions.size > 1 || c.qualityOptions.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (c.audioOptions.size > 1) c.audioOptions.forEach { a -> FilterChip(a == c.selectedAudio, { vm.onAudioSelected(a) }, { Text(a.fa) }) }
                        if (c.qualityOptions.size > 1) c.qualityOptions.forEach { q -> FilterChip(q == c.selectedQuality, { vm.onQualitySelected(q) }, { Text(q.toPersianDigits()) }) }
                    }
                }
                if (d.plot.isNotBlank()) {
                    var open by rememberSaveable { mutableStateOf(false) }
                    Fa(d.plot, Modifier.clickable { open = !open }.padding(vertical = 4.dp), MaterialTheme.typography.bodyMedium, maxLines = if (open) 100 else 4)
                }
            }
        }
        if (s.seasons.size > 1) item("seasons") {
            LazyRow(contentPadding = PaddingValues(horizontal = PagePadding, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(s.seasons) { n -> FilterChip(n == s.selectedSeason, { vm.onSeasonSelected(n) }, { Text("فصل ${n.toPersianDigits()}") }) }
            }
        }
        items(s.episodes, key = { "e" + it.key.asString() }) { e -> EpisodeRow(e, vm, nav) { episodeMenu = e } }
        if (s.cast.isNotEmpty()) item("cast") {
            Section("بازیگران")
            LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(s.cast, key = { it.id }) { p ->
                    Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(68.dp).clip(CircleShape).background(BolbolColors.SurfaceHigh)) {
                            AsyncImage(p.photoUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Fa(p.name, Modifier.padding(top = 4.dp), MaterialTheme.typography.labelSmall, BolbolColors.TextSecondary, maxLines = 2, align = TextAlign.Center)
                    }
                }
            }
        }
        if (s.related.isNotEmpty()) item("related") {
            Section("پیشنهادها")
            LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(s.related, key = { it.id }) { Poster(it, Modifier.width(116.dp)) { nav.open(DetailsRoute(it.id)) } }
            }
        }
    }
    episodeMenu?.let { e ->
        Sheet(formatEpisodeFa(e.key.season, e.key.episode), onClose = { episodeMenu = null }) {
            Line("پخش روی تلویزیون", PhoneIcons.Cast, enabled = e.playable) { episodeMenu = null; nav.castTo(CastAsk(e.key, e.startPositionMs)) }
            Line("پخش از ابتدا", BolbolIcons.Replay, enabled = e.playable) { episodeMenu = null; nav.play(e.key, 0) }
            Line(if (e.completed) "ندیده‌ام" else "دیده‌ام", BolbolIcons.Check) { episodeMenu = null; vm.onSetWatched(e.key, !e.completed) }
        }
    }
}

@Composable
private fun BtnIcon(icon: ImageVector) = Icon(icon, null, Modifier.padding(end = 8.dp).size(20.dp))

@Composable
private fun Section(text: String) = Fa(text, Modifier.padding(start = PagePadding, end = PagePadding, top = 20.dp, bottom = 8.dp), MaterialTheme.typography.titleMedium)

@Composable
private fun EpisodeRow(e: EpisodeItem, vm: DetailsViewModel, nav: PhoneNav, onMenu: () -> Unit) {
    Column(Modifier.clickable(enabled = e.playable) { nav.play(e.key, e.startPositionMs) }.padding(start = PagePadding, end = 4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(BolbolColors.SurfaceHigh, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                if (e.completed) Icon(BolbolIcons.Check, "دیده‌شده", Modifier.size(20.dp), tint = BolbolColors.Accent) else Text(e.number.toPersianDigits(), style = MaterialTheme.typography.titleSmall)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Fa("قسمت ${e.number.toPersianDigits()}", style = MaterialTheme.typography.bodyLarge, color = if (e.playable) Color.Unspecified else BolbolColors.TextSecondary)
                val small = listOfNotNull(episodeSubtitle(e.title), e.progressLabel, "به‌زودی".takeIf { !e.playable }).joinToString(" · ")
                if (small.isNotEmpty()) Fa(small, style = MaterialTheme.typography.bodySmall, color = BolbolColors.TextSecondary, maxLines = 1)
            }
            e.download?.takeIf { e.playable }?.let { dl ->
                val percent = (dl as? DownloadButtonState.Downloading)?.percent ?: (dl as? DownloadButtonState.Paused)?.percent
                Box(contentAlignment = Alignment.Center) {
                    when (dl) {
                        is DownloadButtonState.Downloading, DownloadButtonState.Queued ->
                            if (percent != null) CircularProgressIndicator({ percent / 100f }, Modifier.size(38.dp), strokeWidth = 2.dp) else CircularProgressIndicator(Modifier.size(38.dp), strokeWidth = 2.dp)
                        else -> Unit
                    }
                    IconBtn(
                        when (dl) {
                            DownloadButtonState.Idle -> BolbolIcons.Download
                            is DownloadButtonState.Failed -> BolbolIcons.Refresh
                            DownloadButtonState.Completed -> BolbolIcons.Delete
                            else -> PhoneIcons.Close
                        },
                        downloadLabel(dl), size = 20.dp, tint = if (dl is DownloadButtonState.Failed) BolbolColors.Error else if (dl == DownloadButtonState.Completed) BolbolColors.Accent else BolbolColors.TextSecondary,
                    ) { onDownload(dl, e.key, vm) }
                }
            }
            IconBtn(PhoneIcons.More, "گزینه‌ها", tint = BolbolColors.TextSecondary, onClick = onMenu)
        }
        if (e.fraction > 0) LinearProgressIndicator({ e.fraction }, Modifier.fillMaxWidth().padding(end = 12.dp).height(3.dp), drawStopIndicator = {})
    }
}

private fun onDownload(state: DownloadButtonState, key: WatchKey, vm: DetailsViewModel) = when (state) {
    DownloadButtonState.Idle -> vm.onDownloadClicked(key)
    is DownloadButtonState.Failed -> vm.onRetryDownload(key)
    else -> vm.onRemoveDownloadClicked(key)
}

private fun downloadLabel(s: DownloadButtonState): String = when (s) {
    DownloadButtonState.Idle -> "دانلود"
    DownloadButtonState.Queued -> "در صف دانلود"
    is DownloadButtonState.Downloading -> "در حال دانلود" + (s.percent?.let { " ${it.toPersianDigits()}٪" } ?: "")
    is DownloadButtonState.Paused -> "متوقف" + (s.percent?.let { " ${it.toPersianDigits()}٪" } ?: "")
    DownloadButtonState.Completed -> "پاک کردن دانلود"
    is DownloadButtonState.Failed -> "دانلود نشد؛ دوباره"
}

@Composable
private fun DownloadSheet(state: DownloadPickState, vm: DetailsViewModel, nav: PhoneNav) {
    Sheet("دانلود" + (state.subtitleLine?.let { " · $it" } ?: ""), onClose = vm::closeOverlay) {
        state.freeBytes?.let { Fa("فضای خالی گوشی: ${formatBytesFa(it)}", Modifier.padding(horizontal = 20.dp), MaterialTheme.typography.bodySmall, BolbolColors.TextSecondary) }
        state.options.forEach { o ->
            Line(
                "${o.stream.quality.toPersianDigits()} · ${o.stream.audio.fa}", BolbolIcons.Download,
                detail = when {
                    o.sizeLoading -> "در حال خواندن حجم…"
                    !o.fits -> "فضای خالی کافی نیست"
                    else -> o.sizeBytes?.let(::formatBytesFa)
                },
                enabled = !state.starting,
            ) { nav.askNotifications(); vm.onDownloadOptionChosen(o.stream) }
        }
        when (val m = state.message) {
            is DownloadMessage.NotEnoughSpace -> Fa("به ${formatBytesFa(m.neededBytes)} فضا نیاز است؛ ${formatBytesFa(m.freeBytes)} خالی است.", Modifier.padding(20.dp, 6.dp), color = BolbolColors.Error)
            is DownloadMessage.Failed -> Fa(failureFa(m.failure), Modifier.padding(20.dp, 6.dp), color = BolbolColors.Error)
            null -> Spacer(Modifier.height(4.dp))
        }
    }
}
