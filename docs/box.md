# Box app: «مهرناز» for phone-style Android boxes

A **separate app** made from the TV app, for cheap Android boxes that run phone Android (no Android TV). User decision
2026-12-28: the TV app stays exactly as it is; the box gets its own app, as similar as possible, in the same repository.

| | TV app | Box app |
|---|---|---|
| Branch | `main` | `claude/stoic-archimedes-dl19i7` (**never merge into `main`**; merge `main` into it to bring new features) |
| Package | `app.mehrnaz.tv` | `app.mehrnaz.box` |
| Android | 10+ | **6.0+** (API 23) |
| Update file | `releases/latest/download/update.json` | `releases/download/box/update.json` (one *pre-release* tagged `box`) |
| APK | `mehrnaz-tv-v<version>.apk` | `mehrnaz-box-v<version>.apk` |

GitHub never reports a pre-release as "latest", so the TV is never offered a box version. Both use the same signing key.
`versionName` = the TV version it is made from; `versionCode` counts box releases on its own (1, 2, 3 …).

## What differs from the TV app
- **Icon** in the normal app drawer (`LAUNCHER`), PNG icons for Android < 8, no Android TV requirement.
- **`BoxDisplay`**: boxes report phone densities, which would draw our 960×540 dp screens at the wrong size. The density is
  overridden so the long side is always 960 dp; status and navigation bars are hidden.
- **`mouseClicks()`**: tv-material buttons ignore mouse clicks; air-mouse remotes now focus and press what they point at.
- **`LegacyTrust`** (Android < 8): adds four public roots (ISRG X1/X2, GTS R1/R4) that old devices lack; checking stays on.
- **Player buffer**: 60 MB or a third of the app's heap, whichever is smaller.
- **Old-API guards**: notification channels, foreground service, network callback, install permission; no `java.time`,
  `Map.putIfAbsent` or `Comparator.reversed` (they do not exist on Android 6/7).

- **Title index** is read with `kotlinx-serialization-json-okio`: Android 6's own UTF-8 decoder throws "Bad position" on a large
  streamed file, which silently disabled search for new titles, categories and the local home rows. Don't go back to `InputStream`.

## Before every box release
1. Merge `main`, bump `versionCode`/`versionName` in `app/build.gradle.kts`.
2. `:<module>:lintDebug` must show **no `[NewApi]`** line: each one is a crash on an old box.
3. `navigation3` officially needs API 24 (`tools:overrideLibrary` in the manifest): start the app on an API 23 emulator.
4. On that emulator, check that `files/search/search-index-v2.tsv` exists after a few minutes (its failure is silent).
5. `tools/release.sh --notes "…"` (add `--publish` only when the user says so).

## Verified (2026-12-28, Android 6.0 emulator, 1280×720, 1 GB RAM, 96 MB heap, stand-in site)
Start, home, series page, player with Persian subtitles, mouse click, 22 MB title index (30,000 titles; 85 s in the
background, 40 MB RAM in use), search "Carrie", category pages (up to 16 s with that index on this very slow emulator), saving
an episode offline, in-app update to a test version.
**Not verified:** a real box, the real site, hardware H.264 decoding (the emulator's software decoder crashes on H.264, so
an MPEG-4 clip was used), Android 7/8/9.
