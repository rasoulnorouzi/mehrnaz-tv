package app.bolbol.tv.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.BolbolIcons
import app.bolbol.tv.core.designsystem.DedicationLine
import app.bolbol.tv.core.designsystem.formatBytesFa
import app.bolbol.tv.core.designsystem.toPersianDigits
import app.bolbol.tv.core.model.UpdateState
import app.bolbol.tv.feature.account.AccountViewModel
import app.bolbol.tv.feature.account.LoginPhase
import app.bolbol.tv.feature.account.ProfileViewModel
import app.bolbol.tv.feature.account.SyncPhase
import app.bolbol.tv.feature.account.shownName
import app.bolbol.tv.feature.account.vipStatusText
import app.bolbol.tv.feature.downloads.DownloadRowUi
import app.bolbol.tv.feature.downloads.DownloadsConfirm
import app.bolbol.tv.feature.downloads.DownloadsUiState
import app.bolbol.tv.feature.downloads.DownloadsViewModel
import app.bolbol.tv.feature.downloads.RowStatus
import app.bolbol.tv.feature.settings.OptionSpec
import app.bolbol.tv.feature.settings.PlaybackOptionSpecs
import app.bolbol.tv.feature.settings.SettingsViewModel
import app.bolbol.tv.feature.settings.SubtitleOptionSpecs
import app.bolbol.tv.feature.settings.UpdateAction
import app.bolbol.tv.feature.settings.updateUi

@Composable
fun MePage(app: PhoneApp, vm: AccountViewModel, nav: PhoneNav) {
    val state by vm.state.collectAsStateWithLifecycle()
    val update by app.updates.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        PageBar("من")
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Entry("پروفایل", PhoneIcons.Person, if (state.loggedIn) "وارد شده‌اید" else "ورود اختیاری است؛ همه‌چیز بدون حساب هم کار می‌کند") { nav.open(ProfileRoute) }
            Entry("لیست من", PhoneIcons.Bookmark, "${state.myList.size.toPersianDigits()} عنوان") { nav.open(MyListRoute) }
            Entry("دانلودها", BolbolIcons.Download, "تماشا بدون اینترنت") { nav.open(DownloadsRoute) }
            Entry("تنظیمات", PhoneIcons.Settings, if (update is UpdateState.Available) "نسخهٔ تازه آماده است" else "زیرنویس، کیفیت، به‌روزرسانی", highlight = update is UpdateState.Available) { nav.open(SettingsRoute) }
        }
    }
}

@Composable
private fun Entry(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, detail: String, highlight: Boolean = false, onClick: () -> Unit) =
    Line(
        text, icon, detail, tint = if (highlight) BolbolColors.Accent else BolbolColors.TextPrimary,
        end = { Icon(PhoneIcons.Open, null, tint = BolbolColors.TextSecondary) }, onClick = onClick,
    )

@Composable
fun MyListPage(vm: AccountViewModel, nav: PhoneNav) {
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        PageBar("لیست من", nav.back)
        when {
            !state.loaded -> Loading()
            state.myList.isEmpty() -> Message("لیست شما خالی است. در صفحهٔ هر فیلم یا سریال، «لیست من» را بزنید.")
            else -> PosterGrid(state.myList, { nav.open(DetailsRoute(it.id)) })
        }
    }
}

@Composable
fun DownloadsPage(vm: DownloadsViewModel, nav: PhoneNav) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val confirm by vm.confirm.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        PageBar("دانلودها", nav.back)
        when (val s = state) {
            DownloadsUiState.Loading -> Loading()
            is DownloadsUiState.Content -> if (s.rows.isEmpty()) {
                Message("هنوز چیزی دانلود نکرده‌اید. در صفحهٔ هر فیلم یا قسمت، دکمهٔ دانلود را بزنید تا بدون اینترنت هم پخش شود.")
            } else {
                LazyColumn {
                    s.storage?.let { st ->
                        item {
                            Row(Modifier.padding(start = PagePadding, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Fa("دانلودها: ${formatBytesFa(st.usedByDownloadsBytes)} · خالی: ${formatBytesFa(st.freeBytes)}", Modifier.weight(1f), color = BolbolColors.TextSecondary)
                                TextButton(vm::onRemoveAllClicked) { Text("پاک کردن همه", color = BolbolColors.Error) }
                            }
                        }
                    }
                    items(s.rows, key = { it.key.asString() }) { row -> DownloadRow(row, vm, nav) }
                }
            }
        }
    }
    when (val c = confirm) {
        is DownloadsConfirm.RemoveOne -> Confirm("«${listOfNotNull(c.titleText, c.subtitleLine).joinToString(" · ")}» از گوشی پاک شود؟", "پاک کردن", vm::onConfirm, vm::onDismissConfirm)
        is DownloadsConfirm.RemoveAll -> Confirm("هر ${c.count.toPersianDigits()} دانلود از گوشی پاک شود؟", "پاک کردن همه", vm::onConfirm, vm::onDismissConfirm)
        null -> Unit
    }
}

@Composable
private fun DownloadRow(row: DownloadRowUi, vm: DownloadsViewModel, nav: PhoneNav) {
    Row(Modifier.fillMaxWidth().padding(start = PagePadding, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(row.posterUrl, "", Modifier.size(52.dp, 78.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Fa(row.titleText, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Fa(dotted(row.subtitleLine, row.quality.toPersianDigits(), row.audio.fa), style = MaterialTheme.typography.bodySmall, color = BolbolColors.TextSecondary, maxLines = 1)
            val status = when (row.status) {
                RowStatus.COMPLETED -> "آماده · ${formatBytesFa(row.bytesDownloaded)}"
                RowStatus.QUEUED -> "در صف"
                RowStatus.PAUSED -> "متوقف؛ با وصل شدن اینترنت ادامه پیدا می‌کند"
                RowStatus.FAILED -> failureFa(row.failure)
                RowStatus.DOWNLOADING -> "در حال دانلود" + (row.percent?.let { " ${it.toPersianDigits()}٪" } ?: "")
            }
            Fa(status, style = MaterialTheme.typography.bodySmall, color = if (row.status == RowStatus.FAILED) BolbolColors.Error else BolbolColors.TextSecondary, maxLines = 2)
            if (row.showProgress) LinearProgressIndicator({ row.progressFraction }, Modifier.fillMaxWidth().height(3.dp), drawStopIndicator = {})
        }
        if (row.canPlay) {
            IconBtn(BolbolIcons.Play, "پخش", tint = BolbolColors.Accent) { nav.play(row.key, -1) }
            IconBtn(PhoneIcons.Cast, "پخش روی تلویزیون") { nav.castTo(CastAsk(row.key)) }
        }
        if (row.canRetry) IconBtn(BolbolIcons.Refresh, RETRY) { vm.onRetry(row.key) }
        IconBtn(BolbolIcons.Delete, "پاک کردن", tint = BolbolColors.TextSecondary) { vm.onRemoveClicked(row) }
    }
}

@Composable
fun ProfilePage(vm: ProfileViewModel, nav: PhoneNav) {
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().imePadding()) {
        PageBar("پروفایل", nav.back)
        if (!state.loaded) return@Column Loading()
        Column(Modifier.verticalScroll(rememberScrollState()).padding(PagePadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val profile = state.profile
            if (state.loggedIn && profile != null) {
                Fa(profile.shownName ?: "وارد شده‌اید", style = MaterialTheme.typography.headlineSmall)
                profile.email?.takeIf { it.isNotBlank() && it != profile.shownName }?.let { Fa(it, color = BolbolColors.TextSecondary) }
                Fa(vipStatusText(profile.vipDaysLeft), color = BolbolColors.Accent)
                Button(vm::syncNow, Modifier.fillMaxWidth(), enabled = state.sync != SyncPhase.Syncing) {
                    Text(
                        when (state.sync) {
                            SyncPhase.Idle -> "همگام‌سازی لیست من"
                            SyncPhase.Syncing -> "در حال همگام‌سازی…"
                            SyncPhase.Done -> "انجام شد"
                            SyncPhase.Failed -> "ناموفق بود؛ دوباره"
                        },
                    )
                }
                OutlinedButton(vm::requestLogout, Modifier.fillMaxWidth()) { Text("خروج از حساب") }
            } else {
                Fa("ورود اختیاری است. با حساب بلبل‌جان، «لیست من» و «ادامه تماشا» بین گوشی، تلویزیون و سایت یکی می‌شود.", color = BolbolColors.TextSecondary)
                LoginForm(state.login, vm)
            }
        }
    }
    if (state.confirmingLogout) Confirm("از حساب خارج می‌شوید؟", "خروج", vm::confirmLogout, vm::cancelLogout)
}

@Composable
private fun ColumnScope.LoginForm(phase: LoginPhase, vm: ProfileViewModel) {
    // Not saved across process death on purpose: a password must not land in the saved state.
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        OutlinedTextField(
            user, { user = it; vm.onInputChanged() }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Username }, singleLine = true,
            label = { Text("نام کاربری یا ایمیل") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            password, { password = it; vm.onInputChanged() }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Password }, singleLine = true,
            label = { Text("رمز عبور") }, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { vm.login(user, password) }),
        )
    }
    if (phase is LoginPhase.Error) Fa(phase.message, color = BolbolColors.Error)
    Button({ vm.login(user, password) }, Modifier.fillMaxWidth(), enabled = phase != LoginPhase.Submitting) { Text(if (phase == LoginPhase.Submitting) "در حال ورود…" else "ورود") }
}

@Composable
fun SettingsPage(vm: SettingsViewModel, nav: PhoneNav) {
    val style by vm.subtitleStyle.collectAsStateWithLifecycle()
    val prefs by vm.playbackPrefs.collectAsStateWithLifecycle()
    val update by vm.updateState.collectAsStateWithLifecycle()
    val resetDone by vm.mirrorResetDone.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.checkForUpdate(force = false) }
    Column(Modifier.fillMaxSize()) {
        PageBar("تنظیمات", nav.back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = PagePadding, end = PagePadding, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card("به‌روزرسانی") {
                val ui = updateUi(update)
                Fa("نسخهٔ شما: ${vm.versionName.toPersianDigits()}", color = BolbolColors.TextSecondary)
                // The text is shared with the TV app and names that one.
                Fa(ui.status.replace("مهرناز", APP_NAME), color = if (ui.highlight) BolbolColors.Accent else Color.Unspecified)
                if (ui.size.isNotEmpty()) Fa(ui.size, color = BolbolColors.TextSecondary)
                if (ui.notes.isNotEmpty()) Fa(ui.notes)
                (update as? UpdateState.Downloading)?.let { d -> LinearProgressIndicator({ d.percent / 100f }, Modifier.fillMaxWidth(), drawStopIndicator = {}) }
                ui.buttons.forEach { b ->
                    Button(
                        {
                            when (b.action) {
                                UpdateAction.CHECK -> vm.checkForUpdate(force = true)
                                UpdateAction.DOWNLOAD -> vm.downloadAndInstall()
                                UpdateAction.OPEN_PERMISSION_SETTINGS -> vm.openInstallPermissionSettings()
                                UpdateAction.NONE -> Unit
                            }
                        },
                        Modifier.fillMaxWidth(), enabled = b.action != UpdateAction.NONE,
                    ) { Text(b.label) }
                }
            }
            Card("زیرنویس") {
                Box(Modifier.fillMaxWidth().height(120.dp).background(Color(0xFF39445A), RoundedCornerShape(10.dp))) { TvSubtitles(listOf("این یک نمونهٔ زیرنویس است"), style) }
                SubtitleOptionSpecs.forEach { Options(it, style) { c -> vm.onSubtitleChange(c) } }
            }
            Card("پخش") { PlaybackOptionSpecs.forEach { Options(it, prefs) { c -> vm.onPlaybackChange(c) } } }
            Card("اتصال") {
                Fa("اگر فیلم‌ها باز نمی‌شوند، فهرست سرورها را به حالت اول برگردانید.", color = BolbolColors.TextSecondary)
                OutlinedButton(vm::onResetMirrors, Modifier.fillMaxWidth()) { Text(if (resetDone) "انجام شد" else "بازنشانی سرورها") }
            }
            DedicationLine(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp), MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(BolbolColors.Surface, RoundedCornerShape(14.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Fa(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <S, C> Options(spec: OptionSpec<S, C>, state: S, onChange: (C) -> Unit) {
    Fa(spec.label, style = MaterialTheme.typography.labelLarge, color = BolbolColors.TextSecondary)
    val selected = spec.selectedIndex(state)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        spec.options.forEachIndexed { i, label -> FilterChip(i == selected, { onChange(spec.change(i)) }, { Text(label) }) }
    }
}
