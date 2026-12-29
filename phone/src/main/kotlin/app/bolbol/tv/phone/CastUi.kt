package app.bolbol.tv.phone

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bolbol.tv.core.cast.CastFailure
import app.bolbol.tv.core.cast.CastKind
import app.bolbol.tv.core.cast.CastManager
import app.bolbol.tv.core.cast.CastPhase
import app.bolbol.tv.core.cast.CastSession
import app.bolbol.tv.core.cast.CastTarget
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.BolbolIcons
import app.bolbol.tv.core.designsystem.toPersianDigits
import app.bolbol.tv.core.player.subtitles.SubtitleOffset
import kotlinx.coroutines.delay

/** «پخش روی تلویزیون»: every TV on the Wi-Fi, then the ways that always exist. */
@Composable
fun CastPicker(cast: CastManager, onClose: () -> Unit, onPick: (CastTarget) -> Unit) {
    val context = LocalContext.current
    val targets by remember(cast) { cast.targets() }.collectAsStateWithLifecycle(listOf(CastTarget.Browser))
    val found = targets.filter { it.kind != CastKind.BROWSER }
    // Looked at again and again: the user may go and change the Wi-Fi or the VPN while this is open.
    val net by produceState(cast.hasLan() to cast.vpnActive(), cast) { while (true) { delay(2_000); value = cast.hasLan() to cast.vpnActive() } }
    val (lan, vpn) = net
    Sheet("پخش روی تلویزیون", onClose) {
        if (!lan) {
            Fa("گوشی به وای‌فای وصل نیست. گوشی و تلویزیون باید روی یک وای‌فای باشند.", Modifier.padding(20.dp, 6.dp), color = BolbolColors.Error)
        } else {
            Row(Modifier.padding(20.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Fa(
                    if (found.isEmpty()) "در حال پیدا کردن تلویزیون‌های روی این وای‌فای…" else "تلویزیون‌های پیداشده:",
                    Modifier.padding(start = 12.dp), color = BolbolColors.TextSecondary,
                )
            }
        }
        if (lan && vpn && found.isEmpty()) VpnHelp { openVpnSettings(context) }
        found.forEach { t -> Line(t.name, PhoneIcons.Tv, t.detail) { onPick(t) } }
        Line("مرورگر تلویزیون", PhoneIcons.Web, "برای هر تلویزیونی که مرورگر اینترنت دارد (مثل LG و سامسونگ)", enabled = lan) { onPick(CastTarget.Browser) }
        Line("نمایش بی‌سیم اندروید (Miracast)", PhoneIcons.Mirror, "تلویزیون را در صفحهٔ اندروید انتخاب کنید، بعد فیلم را در همین گوشی پخش کنید") {
            onClose()
            openWirelessDisplay(context)
        }
    }
}

/**
 * A VPN takes the search for TVs away from the Wi-Fi, and since Android 10 a strict one also drops what the TV sends here
 * (so the browser page is no way out). Only its own settings can allow the local network.
 */
@Composable
private fun VpnHelp(onSettings: () -> Unit) {
    Column(
        Modifier.padding(20.dp, 6.dp).fillMaxWidth().background(BolbolColors.SurfaceHigh, RoundedCornerShape(12.dp)).padding(14.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        Fa("وی‌پی‌ان روشن است و شاید نمی‌گذارد تلویزیون پیدا شود.", color = BolbolColors.Accent)
        Fa("۱. در برنامهٔ وی‌پی‌ان، دسترسی به شبکهٔ محلی را روشن کنید (Allow LAN یا Local network access).", style = MaterialTheme.typography.bodyMedium)
        Fa("۲. یا فیلم را دانلود کنید، وی‌پی‌ان را خاموش کنید و فیلم دانلودشده را پخش کنید.", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onSettings) { Text("تنظیمات وی‌پی‌ان") }
    }
}

private fun openVpnSettings(context: Context) {
    try {
        context.startActivity(Intent("android.net.vpn.SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "تنظیمات وی‌پی‌ان باز نشد.", Toast.LENGTH_LONG).show()
    }
}

/** Android has no public screen for this; these are the ones phones really have. */
private fun openWirelessDisplay(context: Context) {
    val tries = listOf(
        Intent("com.samsung.wfd.LAUNCH_WFD_PICKER_DLG"),
        Intent("android.settings.CAST_SETTINGS"),
        Intent("android.settings.WIFI_DISPLAY_SETTINGS"),
        Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS),
    )
    for (intent in tries) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    Toast.makeText(context, "این گوشی صفحه‌ای برای نمایش بی‌سیم ندارد.", Toast.LENGTH_LONG).show()
}

private fun statusText(s: CastSession): String = when (s.phase) {
    CastPhase.CONNECTING -> "در حال اتصال به ${s.target.name}…"
    CastPhase.WAITING_FOR_TV -> "منتظر تلویزیون"
    CastPhase.BUFFERING -> "در حال بارگذاری روی ${s.target.name}…"
    CastPhase.PLAYING -> "در حال پخش روی ${s.target.name}"
    CastPhase.PAUSED -> "متوقف روی ${s.target.name}"
    CastPhase.ENDED -> "پایان"
    CastPhase.FAILED -> when (s.failure) {
        CastFailure.NO_WIFI -> "گوشی به وای‌فای وصل نیست. گوشی و تلویزیون باید روی یک وای‌فای باشند."
        CastFailure.TV_REFUSED -> "تلویزیون نتوانست این فیلم را پخش کند. کیفیت دیگری را امتحان کنید، یا «مرورگر تلویزیون» را."
        else -> "تلویزیون جواب نداد. روشن بودن و وای‌فای آن را بررسی کنید. اگر وی‌پی‌ان روشن است، در آن Allow LAN را روشن کنید."
    }
}

/** Above the tabs while a TV plays. */
@Composable
fun MiniRemote(s: CastSession, cast: CastManager, onOpen: () -> Unit) {
    Column(Modifier.background(BolbolColors.SurfaceHigh).clickable(onClick = onOpen)) {
        if (s.durationMs > 0) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                LinearProgressIndicator({ (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(2.dp), drawStopIndicator = {})
            }
        }
        Row(Modifier.padding(start = PagePadding, end = 4.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(PhoneIcons.CastOn, null, tint = BolbolColors.Accent)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Fa(dotted(s.request.title.shown, s.request.subtitleLine), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Fa(statusText(s), style = MaterialTheme.typography.labelSmall, color = BolbolColors.TextSecondary, maxLines = 1)
            }
            IconBtn(if (s.isPlaying) PhoneIcons.Pause else BolbolIcons.Play, if (s.isPlaying) "توقف" else "پخش", onClick = cast::togglePlayPause)
            IconBtn(PhoneIcons.Close, "پایان پخش روی تلویزیون", onClick = cast::stop)
        }
    }
}

/** The phone as the TV's remote. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemotePage(app: PhoneApp, nav: PhoneNav) {
    val cast = app.castManager
    val session by cast.session.collectAsStateWithLifecycle()
    val preparing by app.castPreparing.collectAsStateWithLifecycle()
    val s = session
    LaunchedEffect(s == null, preparing) { if (s == null && !preparing) nav.back() }
    Column(Modifier.fillMaxSize()) {
        PageBar("پخش روی تلویزیون", nav.back)
        if (s == null) return@Column Loading()
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(PagePadding),
            Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
        ) {
            val url = s.browserUrl
            if (s.phase == CastPhase.WAITING_FOR_TV && url != null) BrowserHelp(url, cast.vpnActive()) else Cover(s.request.title.posterUrl, s.request.title.shown, Modifier.size(160.dp, 240.dp))
            Fa(s.request.title.shown, style = MaterialTheme.typography.titleLarge, align = TextAlign.Center)
            s.request.subtitleLine?.let { Fa(it, color = BolbolColors.TextSecondary) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (s.phase == CastPhase.CONNECTING || s.phase == CastPhase.BUFFERING) CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), strokeWidth = 2.dp)
                Fa(statusText(s), color = if (s.phase == CastPhase.FAILED) BolbolColors.Error else BolbolColors.Accent, align = TextAlign.Center)
            }
            if (s.subtitleMissing) Fa("زیرنویس بارگذاری نشد؛ فیلم بدون زیرنویس پخش می‌شود.", color = BolbolColors.Error, align = TextAlign.Center)
            SeekLine(s.positionMs, s.durationMs) { cast.seekTo(it) }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val r = s.request
                    if (r.key.isEpisode) IconBtn(PhoneIcons.Previous, "قسمت قبل", size = 30.dp, enabled = r.previous != null) { r.previous?.let { app.castTitle(s.target, it, null) } }
                    OutlinedButton({ cast.seekBy(-10_000) }) { Text("\u2066−۱۰\u2069") }
                    IconBtn(
                        if (s.isPlaying) PhoneIcons.Pause else BolbolIcons.Play, if (s.isPlaying) "توقف" else "پخش",
                        Modifier.size(72.dp).background(BolbolColors.Accent, RoundedCornerShape(50)), BolbolColors.OnAccent, 44.dp, onClick = cast::togglePlayPause,
                    )
                    OutlinedButton({ cast.seekBy(10_000) }) { Text("\u2066+۱۰\u2069") }
                    if (r.key.isEpisode) IconBtn(PhoneIcons.Next, "قسمت بعد", size = 30.dp, enabled = r.next != null) { r.next?.let { app.castTitle(s.target, it, null) } }
                }
            }
            val streams = s.request.streams
            if (!s.stream.url.startsWith("file:") && streams.size > 1) {
                FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    streams.sortedWith(compareBy({ it.audio }, { -it.quality })).forEach { o ->
                        FilterChip(o == s.stream, { if (o != s.stream) cast.switchStream(o) }, { Text("${o.quality.toPersianDigits()} · ${o.audio.fa}") })
                    }
                }
            }
            if (s.stream.subtitleUrl != null && !s.subtitleMissing) {
                OffsetLine(s.subtitleOffsetMs) { app.setCastSubtitleOffset(s.request.key, SubtitleOffset.normalize(it)) }
            }
            Button(cast::stop, Modifier.fillMaxWidth()) { Icon(PhoneIcons.Stop, null, Modifier.padding(end = 8.dp)); Text("پایان پخش روی تلویزیون") }
        }
    }
}

@Composable
private fun BrowserHelp(url: String, vpn: Boolean) {
    Column(
        Modifier.fillMaxWidth().background(BolbolColors.Surface, RoundedCornerShape(14.dp)).padding(18.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
    ) {
        Fa("در تلویزیون، برنامهٔ مرورگر اینترنت را باز کنید و این آدرس را بنویسید:", align = TextAlign.Center)
        Box(Modifier.background(BolbolColors.Background, RoundedCornerShape(10.dp)).padding(16.dp, 10.dp)) {
            // Latin digits on purpose: this is what gets typed.
            Text(url.removePrefix("http://"), color = BolbolColors.Accent, style = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Ltr))
        }
        Fa("گوشی و تلویزیون باید روی یک وای‌فای باشند. فیلم خودش شروع می‌شود.", style = MaterialTheme.typography.bodySmall, color = BolbolColors.TextSecondary, align = TextAlign.Center)
        if (vpn) Fa("وی‌پی‌ان روشن است. اگر صفحه در تلویزیون باز نشد، در برنامهٔ وی‌پی‌ان Allow LAN را روشن کنید.", style = MaterialTheme.typography.bodySmall, color = BolbolColors.TextSecondary, align = TextAlign.Center)
    }
}
