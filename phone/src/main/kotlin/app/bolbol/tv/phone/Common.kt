package app.bolbol.tv.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.formatImdb
import app.bolbol.tv.core.designsystem.toPersianDigits
import app.bolbol.tv.core.model.TitleSummary
import coil3.compose.AsyncImage

val PagePadding = 16.dp

val TitleSummary.shown: String get() = faTitle.ifBlank { title }

/** The bar on top of every page, below the status bar. */
@Composable
fun PageBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconBtn(PhoneIcons.Back, "بازگشت", onClick = onBack) else Spacer(Modifier.width(12.dp))
        Fa(title, Modifier.weight(1f), MaterialTheme.typography.titleLarge, maxLines = 1)
        actions()
    }
}

@Composable
fun IconBtn(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = BolbolColors.TextPrimary, size: Dp = 24.dp, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, modifier, enabled = enabled) {
        Icon(icon, label, Modifier.size(size), tint = if (enabled) tint else tint.copy(alpha = 0.35f))
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

@Composable
fun Message(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Fa(text, style = MaterialTheme.typography.bodyLarge, color = BolbolColors.TextSecondary, align = TextAlign.Center)
        if (action != null) Button(onAction) { Text(action) }
    }
}

const val RETRY = "تلاش دوباره"

/** A cover, decoded at its on-screen size; the title stands in while it loads or when there is none. */
@Composable
fun Cover(url: String?, title: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(BolbolColors.SurfaceHigh), contentAlignment = Alignment.Center) {
        Fa(title, Modifier.padding(8.dp), MaterialTheme.typography.labelMedium, BolbolColors.TextSecondary, maxLines = 3, align = TextAlign.Center)
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun Poster(item: TitleSummary, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
        Box {
            Cover(item.posterUrl, item.shown, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
            if (item.hasDub) {
                Text(
                    "دوبله",
                    Modifier.align(Alignment.TopStart).padding(6.dp).background(BolbolColors.Accent, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp),
                    color = BolbolColors.OnAccent, style = MaterialTheme.typography.labelSmall,
                )
            }
            item.imdbRating?.takeIf { it > 0 }?.let {
                Text(
                    "★ " + formatImdb(it),
                    Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC0B0D12), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp),
                    color = BolbolColors.Accent, style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        Fa(item.shown, Modifier.padding(top = 6.dp), MaterialTheme.typography.labelLarge, maxLines = 1)
        Fa(item.year?.toPersianDigits().orEmpty(), Modifier.padding(bottom = 4.dp), MaterialTheme.typography.labelSmall, BolbolColors.TextSecondary, maxLines = 1)
    }
}

/** Three posters across a phone, more on a tablet. [onNearEnd] gets the last visible index as the viewer scrolls. */
@Composable
fun PosterGrid(
    items: List<TitleSummary>,
    onOpen: (TitleSummary) -> Unit,
    modifier: Modifier = Modifier,
    resetKey: Any? = null,
    onNearEnd: (Int) -> Unit = {},
    header: (LazyGridScope.() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    val state = rememberLazyGridState()
    val nearEnd by rememberUpdatedState(onNearEnd)
    val headers = if (header != null) 1 else 0
    LaunchedEffect(state, headers) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index to state.layoutInfo.totalItemsCount }
            .collect { (last, _) -> if (last != null) nearEnd(last - headers) }
    }
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp), modifier.fillMaxSize(), state,
        contentPadding = PaddingValues(start = PagePadding, end = PagePadding, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header?.invoke(this)
        items(items, key = { it.id }) { Poster(it) { onOpen(it) } }
        if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { footer() } }
    }
    LaunchedEffect(resetKey) { if (resetKey != null) state.scrollToItem(0) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onClose: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = BolbolColors.Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(bottom = 12.dp)) {
            Fa(title, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** One tappable line: icon, text, small text, something at the end. */
@Composable
fun Line(
    text: String,
    icon: ImageVector? = null,
    detail: String? = null,
    selected: Boolean? = null,
    enabled: Boolean = true,
    tint: Color = BolbolColors.TextPrimary,
    end: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) RadioButton(selected, onClick = null, Modifier.padding(end = 14.dp))
        if (icon != null) Icon(icon, null, Modifier.padding(end = 16.dp).size(24.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Fa(text, style = MaterialTheme.typography.bodyLarge, color = if (enabled) tint else BolbolColors.TextSecondary)
            if (!detail.isNullOrEmpty()) Fa(detail, style = MaterialTheme.typography.bodySmall, color = BolbolColors.TextSecondary)
        }
        end?.invoke()
    }
}
