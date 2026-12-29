package app.bolbol.tv.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.BolbolIcons
import app.bolbol.tv.core.designsystem.formatContinueSubtitleFa
import app.bolbol.tv.core.designsystem.toPersianDigits
import app.bolbol.tv.core.model.Category
import app.bolbol.tv.core.model.ContinueWatchingItem
import app.bolbol.tv.core.model.TitleType
import app.bolbol.tv.core.model.UpdateState
import app.bolbol.tv.feature.browse.toRouteString
import app.bolbol.tv.feature.home.HomeError
import app.bolbol.tv.feature.home.HomeRow
import app.bolbol.tv.feature.home.HomeUiState
import app.bolbol.tv.feature.home.HomeViewModel

@Composable
fun HomePage(app: PhoneApp, vm: HomeViewModel, nav: PhoneNav) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val update by app.updates.state.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf<ContinueWatchingItem?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageBar(APP_NAME)
        when (val s = state) {
            HomeUiState.Loading -> Loading()
            is HomeUiState.Error -> Message(
                when (s.error) {
                    HomeError.OFFLINE -> "اتصال اینترنت برقرار نیست. فیلم‌های دانلودشده در «من › دانلودها» بدون اینترنت پخش می‌شوند."
                    HomeError.SERVER_DOWN -> "ارتباط با سرور برقرار نشد. کمی بعد دوباره تلاش کنید."
                    HomeError.GENERIC -> "مشکلی پیش آمد. دوباره تلاش کنید."
                },
                action = RETRY, onAction = vm::retry,
            )
            is HomeUiState.Content -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                (update as? UpdateState.Available)?.let { u ->
                    item("update") {
                        Row(
                            Modifier.padding(horizontal = PagePadding).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer).clickable { nav.open(SettingsRoute) }.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(BolbolIcons.Download, null, Modifier.padding(end = 12.dp), tint = BolbolColors.Accent)
                            Fa("نسخهٔ ${u.update.versionName.toPersianDigits()} آماده است. برای نصب بزنید.", color = BolbolColors.Accent)
                        }
                    }
                }
                items(s.rows, key = { it.id }) { row ->
                    when (row) {
                        is HomeRow.ContinueWatching -> Column {
                            RowTitle("ادامه تماشا", null)
                            LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(row.items, key = { it.title.id }) { item ->
                                    ContinueCard(item, onMenu = { menu = item }) { nav.play(item.progress.key, item.progress.positionMs) }
                                }
                            }
                        }
                        is HomeRow.Titles -> Column {
                            RowTitle(row.title, if (!row.hasViewAll) null else {
                                {
                                    val q = row.viewAll
                                    val f = row.localViewAll
                                    if (q != null) {
                                        nav.open(BrowseRoute(row.title, q.category.name, q.country, q.genre, q.imdbTop250))
                                    } else if (f != null) {
                                        val category = if (f.type == TitleType.SERIES) Category.SERIES else Category.MOVIES
                                        nav.open(BrowseRoute(row.title, category.name, type = f.type?.name, filter = f.toRouteString() ?: "s=NEWEST_ADDED"))
                                    }
                                }
                            })
                            LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(row.items, key = { it.id }) { Poster(it, Modifier.width(116.dp)) { nav.open(DetailsRoute(it.id)) } }
                            }
                        }
                    }
                }
            }
        }
    }
    menu?.let { item ->
        Sheet(item.title.shown, onClose = { menu = null }) {
            Line("صفحهٔ این عنوان", PhoneIcons.List) {
                menu = null
                nav.open(DetailsRoute(item.title.id, item.progress.key.season, item.progress.key.episode))
            }
            Line("پخش روی تلویزیون", PhoneIcons.Cast) { menu = null; nav.castTo(CastAsk(item.progress.key, item.progress.positionMs)) }
            Line("دیده‌ام", BolbolIcons.Check) { menu = null; vm.markWatched(item) }
            Line("حذف از ادامه تماشا", BolbolIcons.Delete) { menu = null; vm.removeFromContinueWatching(item) }
        }
    }
}

@Composable
private fun RowTitle(text: String, onAll: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = PagePadding, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Fa(text, Modifier.weight(1f).padding(vertical = 6.dp), MaterialTheme.typography.titleMedium, maxLines = 1)
        if (onAll != null) TextButton(onAll) { Text("مشاهده همه") }
    }
}

@Composable
private fun ContinueCard(item: ContinueWatchingItem, onMenu: () -> Unit, onPlay: () -> Unit) {
    Column(Modifier.width(230.dp)) {
        Box(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onPlay)) {
            Cover(item.title.backdropUrl ?: item.title.posterUrl, item.title.shown, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Icon(
                BolbolIcons.Play, "پخش",
                Modifier.align(Alignment.Center).size(44.dp).background(Color(0x99000000), RoundedCornerShape(50)).padding(8.dp), tint = Color.White,
            )
            LinearProgressIndicator(
                { item.progress.fraction }, Modifier.align(Alignment.BottomCenter).fillMaxWidth(), trackColor = Color(0x66FFFFFF), drawStopIndicator = {},
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Fa(item.title.shown, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Fa(formatContinueSubtitleFa(item.progress), style = MaterialTheme.typography.labelSmall, color = BolbolColors.TextSecondary, maxLines = 1)
            }
            IconBtn(PhoneIcons.More, "گزینه‌ها", tint = BolbolColors.TextSecondary, onClick = onMenu)
        }
    }
}
