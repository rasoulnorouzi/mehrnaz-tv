package app.bolbol.tv.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.feature.browse.BrowsePhase
import app.bolbol.tv.feature.browse.BrowseUiState
import app.bolbol.tv.feature.browse.BrowseViewModel
import app.bolbol.tv.feature.browse.FilterKind
import app.bolbol.tv.feature.browse.buttonLabel
import app.bolbol.tv.feature.browse.isActive
import app.bolbol.tv.feature.browse.isSelected
import app.bolbol.tv.feature.browse.isSet
import app.bolbol.tv.feature.browse.localSubtitle
import app.bolbol.tv.feature.browse.pickerOptions

@Composable
fun BrowsePage(vm: BrowseViewModel, nav: PhoneNav, isTab: Boolean) {
    val state by vm.state.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<FilterKind?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageBar(state.title, onBack = nav.back.takeIf { !isTab })
        Filters(state, vm) { picking = it }
        when (state.phase) {
            BrowsePhase.Loading -> Loading()
            BrowsePhase.Empty -> Message(
                "چیزی با این فیلترها پیدا نشد", action = "پاک کردن فیلترها".takeIf { state.filter?.isActive() == true }, onAction = vm::clearFilters,
            )
            BrowsePhase.Error -> Message(state.error.orEmpty(), action = RETRY, onAction = vm::retry)
            BrowsePhase.Content -> PosterGrid(
                state.items, { nav.open(DetailsRoute(it.id)) },
                onNearEnd = { i -> state.items.getOrNull(i)?.let { vm.onItemFocused(it.id, i) } },
                footer = when {
                    state.loadingMore -> { { CircularProgressIndicator() } }
                    state.loadMoreError != null -> { { TextButton(vm::loadMore) { Text(RETRY) } } }
                    else -> null
                },
            )
        }
    }
    val filter = state.filter
    picking?.let { kind ->
        if (filter == null) return@let
        Sheet(kind.title, onClose = { picking = null }) {
            pickerOptions(kind, state.facets).forEach { option ->
                Line(option.label, selected = filter.isSelected(kind, option)) { picking = null; vm.pick(kind, option) }
            }
        }
    }
}

@Composable
private fun Filters(state: BrowseUiState, vm: BrowseViewModel, onPick: (FilterKind) -> Unit) {
    val filter = state.filter
    LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (filter != null) {
            items(FilterKind.entries) { kind -> FilterChip(filter.isSet(kind), { onPick(kind) }, { Text(filter.buttonLabel(kind)) }) }
            item { FilterChip(filter.dubbedOnly, vm::toggleDubbed, { Text("دوبله فارسی") }) }
            if (filter.isActive()) item { TextButton(vm::clearFilters) { Text("پاک کردن") } }
        } else {
            // The on-device title index is not there yet (first minutes after install): the site's own lists.
            items(state.filters) { f -> FilterChip(f == state.selected, { vm.selectFilter(f) }, { Text(f.label) }) }
            items(state.genres, key = { it.id }) { g -> FilterChip(g == state.selectedGenre, { vm.selectGenre(g) }, { Text(g.name) }) }
        }
    }
    val line = localSubtitle(state)
    if (line.isNotEmpty()) {
        Fa(line, Modifier.padding(horizontal = PagePadding, vertical = 4.dp), MaterialTheme.typography.bodySmall, BolbolColors.TextSecondary, maxLines = 1)
    }
}
