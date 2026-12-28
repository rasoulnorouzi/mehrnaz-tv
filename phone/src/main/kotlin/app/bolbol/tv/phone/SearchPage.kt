package app.bolbol.tv.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.BolbolIcons
import app.bolbol.tv.feature.search.SearchError
import app.bolbol.tv.feature.search.SearchPhase
import app.bolbol.tv.feature.search.SearchViewModel

@Composable
fun SearchPage(vm: SearchViewModel, nav: PhoneNav) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    // The field keeps its own text: the ViewModel cleans what it gets, which would fight the keyboard.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    fun fill(text: String) {
        field = TextFieldValue(text, TextRange(text.length))
        focus.clearFocus()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        OutlinedTextField(
            field,
            {
                val changed = it.text != field.text
                field = it
                if (changed) vm.onExternalInput(it.text)
            },
            Modifier.fillMaxWidth().padding(PagePadding, 10.dp),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.ContentOrRtl),
            placeholder = { Text("نام فیلم یا سریال", color = BolbolColors.TextSecondary) },
            leadingIcon = { Icon(BolbolIcons.Search, null) },
            trailingIcon = if (field.text.isEmpty()) null else { { IconBtn(PhoneIcons.Close, "پاک کردن") { field = TextFieldValue(); vm.onExternalInput("") } } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        if (state.predictions.isNotEmpty()) {
            LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.predictions) { p -> SuggestionChip({ fill(p); vm.onPredictionClicked(p) }, { Fa(p, maxLines = 1) }) }
            }
        }
        when (state.phase) {
            SearchPhase.Idle -> if (state.recents.isEmpty()) {
                Message("حداقل دو حرف از نام فیلم یا سریال را وارد کنید")
            } else {
                LazyColumn {
                    item { Fa("جستجوهای اخیر", Modifier.padding(20.dp, 8.dp), MaterialTheme.typography.titleSmall, BolbolColors.TextSecondary) }
                    items(state.recents) { r -> Line(r, BolbolIcons.Replay) { fill(r); vm.onRecentClicked(r) } }
                }
            }
            SearchPhase.Empty -> Message("نتیجه‌ای پیدا نشد")
            SearchPhase.Error -> Message(
                if (state.error == SearchError.Offline) "اتصال اینترنت برقرار نیست. اتصال گوشی را بررسی کنید و دوباره تلاش کنید."
                else (state.error ?: SearchError.Unknown).message,
                action = RETRY, onAction = vm::retry,
            )
            SearchPhase.Loading, SearchPhase.Results -> if (state.items.isEmpty()) Loading() else PosterGrid(
                state.items, { vm.onResultOpened(it); nav.open(DetailsRoute(it.id)) },
                resetKey = state.generation, onNearEnd = { vm.onResultFocused(it, 3) },
            )
        }
    }
}
