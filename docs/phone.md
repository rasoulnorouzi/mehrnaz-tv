# Phone app: «مهرناز» for Android phones

A **third, separate app** for Android phones and tablets (user decision 2026-12-28), with the TV app's features, touch screens
of its own, and a button that plays films **with their Persian subtitles** on a TV. The TV and box apps are not changed by it.

| | |
|---|---|
| Module | `:phone` (`phone/`), on branch `claude/stoic-archimedes-dl19i7`, next to the box app's `:app` |
| Package | `app.mehrnaz.phone` (launch: `app.mehrnaz.phone/app.bolbol.tv.phone.MainActivity`) |
| Android | 7.0+ (API 24) |
| Update file | `releases/download/phone/update.json` (one *pre-release* tagged `phone`; never "latest", so the TV never sees it) |
| APK | `mehrnaz-phone-v<version>.apk`, built with `tools/release.sh --app phone`, same signing key |

## How it is built
- Same repositories, database, player engine, downloads and updater as the TV app (`core/*`), and the **ViewModels** of
  `feature/*`. Those ViewModels and a few text helpers were made `public` for this; the TV screens in the same modules are not
  used and R8 drops them. Only `:phone` has touch UI: Material 3, dark, the TV app's colours and Vazirmatn, always RTL.
- Tabs: خانه · فیلم · سریال · جستجو · من. Each keeps its own history (`PhoneRoot`). «من» holds the optional login, «لیست من»,
  downloads and settings (with «به‌روزرسانی»).
- Player: tap = controls, double tap on the left/right = ∓10 s, in the middle = pause. Subtitles use the TV renderer
  scaled to the phone (`TvSubtitles`).
- Plain HTTP is allowed (`network_security_config`): TVs on the Wi-Fi speak nothing else and their addresses can't be listed.
  Site, film and update addresses are https; an update is also checked by SHA-256 and by Android against the signing key.

## Playing on a TV (`core:cast`)
The button «پخش روی تلویزیون» is on the title page, in the player, and in the menus of episodes, continue watching and downloads.

| Way | TVs | Who fetches the film | Subtitles |
|---|---|---|---|
| Google Cast | Chromecast, Google TV / Android TV | the TV, from the site; else through the phone | WebVTT, styled |
| DLNA | most LG, Samsung, Sony, Philips… | through the phone | SRT, announced the DLNA and the Samsung way; **the TV decides whether it draws them** |
| TV browser | any TV with a browser | the TV if it can, else through the phone | drawn by our page, always |
| Miracast / HDMI | TVs with wireless display (not iPhone-only ones) | the phone plays, the TV is a second screen | drawn by our player, always |

- `CastManager` = one session at a time; the phone is the remote (`RemotePage`, mini bar, notification) and saves the
  position like the player does. The next episode starts by itself.
- `LanMediaServer` listens on the Wi-Fi address only, ports 8080–8099, behind a random path that changes with every film, and refuses
  other Host names. It exists only while casting.
- `CastService` keeps Wi-Fi and CPU awake. The phone must stay on the same Wi-Fi; it can be locked.
- Android has no public API to start Miracast. The button opens Android's own screen; when the TV is connected, playing a film
  shows it there alone (`SecondScreen`), not a copy of the phone.

## Before every phone release
1. Bump `versionCode`/`versionName` in `phone/build.gradle.kts`.
2. Unit tests of `core:cast` (they include a fake DLNA TV) and of the `feature/*` modules.
3. `tools/release.sh --app phone --notes "…"` (add `--publish` only when the user says so).

