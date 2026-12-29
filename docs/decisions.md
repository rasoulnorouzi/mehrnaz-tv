# Decisions (lightweight ADRs)

Format: date · decision · why · alternatives rejected · revisit-if. Append new entries; to reverse one,
add a new entry that references it.

---

## Player
**2026-10-11 · Media3 ExoPlayer 1.11.x as the only engine, rendering to a SurfaceView.**
- Why: it's what YouTube, Google TV, Plex (fork) and Stremio (default) use on Android TV. It has
  hardware MediaCodec decoding, native progressive-MP4-over-range support, side-loaded WebVTT
  (`MediaItem.SubtitleConfiguration`), and a tiny footprint (~0.3 MB). It has `PlaybackStatsListener`
  for metrics and scrubbing mode (1.8+) for fast D-pad seeking. SurfaceView gives the most efficient
  composition path and full-resolution video on TVs that upscale a 1080p UI.
- Rejected: **libVLC** (heavy native libs, a history of RTL subtitle bugs, 4.0 not stable);
  **mpv-android** (best subtitle typography via libass, but heavy and harder to integrate with
  Compose/TV); the **Media3 FFmpeg extension** (audio-only decoders; our streams are H.264+AAC).
  The **Compose `PlayerSurface`** isn't at parity yet, so we use `AndroidView(SurfaceView)`.
- Tuning: explicit `DefaultLoadControl` values (start ~1.5 s, rebuffer ~3 s, max ~40 s, 60 MB cap),
  `setScrubbingModeEnabled` while seeking, one player instance, released on stop.
- Subtitles: Persian VTT via the Media3 text pipeline, `CaptionStyleCompat` with the Vazirmatn
  typeface, explicit RTL alignment. Strip the site-credit first cue. Test cues that start with Latin text/digits.
- Revisit if: sources switch to MKV/HEVC/AC-3 (then add the FFmpeg audio extension) or ASS subtitles appear.

**2026-10-11 · Quality switch (v1.1-2): keyframe start, own media client, watchdog, pre-warm.** Evidence in
`perf/reports/v1.1-quality-switch.md`: a movie's qualities sit on different CDN hosts (1080p+480p vs 720p; cold DNS
1.7 s), every file's `moov` is 2-4.5 MB at the front, keyframes are 1-10 s apart, and `setMediaItem(item, pos)` ignores
`SeekParameters` (hidden decode from the previous keyframe).
- Switches start at the keyframe before the old position (`KeyframeStart` wrapper period, `PREVIOUS_SYNC` for the
  start only; ≤ 15 s back). Replays ≤ 10 s rather than skipping anything. `start()` is unchanged.
- Video uses `MediaHttp.mediaClient` = the shared client's `newBuilder()` (same pool) **without the disk cache** (the
  first, Range-less 200 response was being teed into the API cache) and with **connect 6 s / read 10 s**; Media3's retry
  policy with 0.2/0.5/1/2 s delays and fatal 4xx (except 408/429). Subtitles keep the cached shared client.
- Watchdog (`StreamSwitchPolicy`): no first frame 8 s after a switch and no bytes for 2 s → re-prepare once on fresh
  connections; again (or 20 s total) → error panel with «کیفیت پایین‌تر».
- Pre-warm: one `Range: bytes=0-0` request per other host after the first frame of `start()` (≤ 1/host/min).
- `switchingQuality` flow + `QualitySwitchIndicator` keep the last frame with «در حال تغییر کیفیت…».
- LoadControl unchanged (40 s of 1080p ≈ 20 MB, under the 60 MB cap). Revisit after the TV measurement (`BolbolSwitch` log).

## UI toolkit
**2026-10-11 · Jetpack Compose for TV (`androidx.tv:tv-material` 1.1.0, Foundation lazy lists).**
- Why: Google recommends it, and Leanback is deprecated ("use Compose for TV instead"). It has
  built-in TV focus handling and is fastest to build polished custom UI with.
- Risk: Compose stutters on the first passes on low-end TVs. Mitigations are mandatory: Baseline + Startup
  Profiles, R8 full mode, strong skipping (Kotlin ≥ 2.0.20), stable keys/contentType, focus effects in `graphicsLayer`.
- Rejected: Leanback (deprecated, rigid look); classic Views (slow to build, no advantage after profiles).
- Revisit if: after profiles, scroll jank stays above budget on the TV (fallback: RecyclerView rows in `AndroidView`).

## Data & storage
**2026-10-11 · Retrofit + OkHttp + kotlinx.serialization; Room; Hilt; Coil 3.**
- Lenient JSON (the API mixes maps/arrays, `"on"`/`""` flags, string numbers). DTOs stay inside `core/network`.
- Room stores watch progress (the server has none), history, preferences, home-row cache, my-list.
- Mirror failover inside an OkHttp interceptor (`euploadi.com` → `uuploadi.ir` → …), user-editable.

## Product
- **2026-10-11 · Persian RTL UI**, Vazirmatn font (user choice).
- **2026-10-11 · No profiles**, a single shared history (user choice).
- **2026-10-11 · No trailer autoplay, no runtime blur, no seek-preview thumbnails**: RAM/CPU cost on a 2 GB TV.
- **2026-10-11 · Watch Next via `androidx.tvprovider`**, not the Engage SDK (Engage requires Google
  allowlisting; tvprovider still works until about H2 2027 on Android TV home). Low priority: PatchWall may ignore it.
- **2026-10-11 · Phone/QR remote via NanoHTTPD** (tiny), LAN-only, active only while search is open, random token.
- **2026-10-11 · minSdk 29, targetSdk 36**: one known device; no need for older APIs.
- **2026-10-11 · Rebrand «بلبل تی‌وی» → «مهرناز» (Mehrnaz)** before the first release, so the app does not look like the website's own app (user request). New sun-with-play-triangle logo («مهر» = love and sun; accent `#FFC93C`), banner, adaptive icon and launch screen; `applicationId` `app.mehrnaz.tv`; deep-link scheme `mehrnaz://`. Kotlin packages/namespaces stay `app.bolbol.tv.*` (invisible to the user, large rename). The login card says «ورود به حساب کاربری سایت» (it is the user's account on the website). The subtitle credit-cue filters keep matching the site's name: they detect subtitle content, not our branding.

## Architecture (M1)
**2026-10-11 · Manual dependency injection instead of Hilt.**
- Why: one activity and a handful of repositories. A hand-written `AppGraph` in `:app` is trivially
  small, starts faster (no generated component graph, no extra KSP pass), and avoids Hilt/AGP 9
  compatibility risk. ViewModels get their dependencies through `viewModelFactory { initializer { … } }`.
- Revisit if: the graph grows past ~15 bindings or needs scoping that becomes painful.

**2026-10-11 · Navigation 3 (`androidx.navigation3` 1.2.0) in `:app`.** Feature modules expose screen
composables with callbacks (`onOpenTitle(id)`, `onPlay(request)`); only `:app` knows the back stack.

**2026-10-11 · Data layer split:** `:core:network` (Retrofit/DTOs/mappers/mirrors) and `:core:database`
(Room) are internal. `:core:data` implements the `core:model` repository interfaces on top of both.
Features see only `core:model` interfaces.

**2026-10-11 · Player timeline stays left-to-right inside the RTL UI.** DPAD_RIGHT = forward +10 s,
the seek bar fills left→right. This matches the remote's arrows and how media timelines work. The rest of
the player chrome (titles, menus) is RTL.

**2026-10-11 · Account session stored in plain private SharedPreferences, no Keystore.** The login token (and display
name, VIP days) is kept in `shared_prefs/account_session.xml` inside the app sandbox. Why: the app is private, sideloaded
on one TV, `allowBackup` is false, and the token only reaches the user's own favourites and watch positions on a movie
site; Keystore + DataStore (docs/auth.md 8.4's first recommendation) would add moving parts for no real gain on this
threat model. The password is never stored. Revisit if the app is ever shared or the token gains wider powers.

**2026-10-11 · "My List" = the site's `favorite-list`; server `watch-list` = continue watching with position**
(confirmed from the official TV app, docs/auth.md section 0). My List stays local-first in Room and is mirrored
best effort; progress is pushed on player exit and pulled at app start, only filling in what is missing or further.

## Accounts & sync (M3)
**2026-10-11 · Login = the official app's API** (confirmed by decompiling it with the user's permission, docs/auth.md §0):
form `username`/`password` → `data.token`; `Authorization: Bearer`. Token stored in app-private SharedPreferences
(`account_session.xml`): the TV app sandbox is the protection for this private app; the password is never stored or logged.
**«لیست من» = local Room list (source of truth) + best-effort two-way sync with the site's favourites** (toggle endpoint, so
membership is checked before toggling). **Progress sync:** push `current_time` (seconds) to the site's watch-list when the
player closes; pull once per app start, filling titles/episodes missing locally or further on the server.

## Local files (v1.3, planned)
**2026-10-12 · (planned) USB playback reuses the online pipeline via negative title ids.** Local titles get ids < 0 from a
new `local_title` table, so progress, title snapshots, prefs, subtitle offsets, Continue Watching, Watch Next, auto-next and
the episodes panel work without changes; a local file is keyed by USB volume UUID + relative path. DB v1 → v2 is additive
(2 tables + tested migration). Storage access = `MANAGE_EXTERNAL_STORAGE` (private sideloaded app; granted once via ADB
appops or TV Settings), SAF picker as fallback. Embedded text subtitles are drawn by our own renderer so the user's style and
sync apply. Continue Watching for local titles: shared row vs separate row, both built behind a Settings switch; the user picks.
- Rejected: a separate progress store for local files (duplicates every resume/CW path); `READ_EXTERNAL_STORAGE` + MediaStore
  only (on API 30 it can't see sidecar `.srt` files); VLC/Kodi side by side (loses our UI, subtitles and history).
- Revisit if: the TV doesn't allow all-files access, or the user wants LAN (PC/NAS) sources instead of USB.

## Updates, downloads, genres (v1.4)
**2026-10-14 · In-app update from a public releases-only repo** (user choice). `rasoulnorouzi/mehrnaz-releases` holds only
signed APKs + `update.json` (version, URL, size, SHA-256, Persian notes); the code repo stays private. The app checks at most
once a day, verifies the SHA-256, installs with `PackageInstaller` (one-time "install unknown apps" switch). Same key as
`tools/release.sh`, so data survives. The APK is publicly downloadable by URL; it holds no secrets (login is typed on the TV).
- Rejected: reading the private repo (would need a token in the app); serving from the PC on Wi-Fi (PC must be on);
  upload from the phone page (the APK still has to reach the phone first).
**2026-10-14 · Update source changed: the code repo itself** (supersedes the releases-only repo above). The user made the
repo public and asked for a new name: `bolboljan-androidtv` → **`rasoulnorouzi/mehrnaz-tv`**. Updates come from its Releases
(`releases/latest/download/update.json`). History was checked for secrets before relying on it being public: none (the signing
key and passwords live in `~/.bolboltv/`, the login token only on the TV).
**2026-10-14 · The update button lives only in Settings › «به‌روزرسانی»** (user: "update button should come in settings
as update part"). The daily background check still runs, so the section already shows «نسخهٔ … آماده است» when opened.
**2026-10-14 · Offline saving is now in scope** (was out of scope because of 16 GB storage). Guard rails instead: the
quality is asked every time with sizes and free space shown, a 300 MB free-space margin, one download at a time, and a
clear «حذف» everywhere. DB v1 → v2 adds the download table (tested migration). USB files (v1.3) are postponed by the user.
**2026-10-14 · Offline saving engine: own resumable OkHttp writer to one plain file per item** (v1.4-1; reasons in
`core/download/README.md`). A saved copy is an ordinary `.mp4` played through `DefaultDataSource` (`file://`), so the
streaming path, its LoadControl and memory budget are untouched and no `SimpleCache` is shared between modules; Room's
`download` table (DB v2, tested `Migration(1,2)`) is the only source of truth. Range + `If-Range` resume, back-off retry,
network-callback pause/resume, a `dataSync` foreground service and the 300 MB free-space rule are ours (unit-tested).
- Rejected: Media3 `DownloadManager` + `DownloadService` + `SimpleCache` (second SQLite index to keep in step, 5 MB span
  files, a cache instance the player must share, `CacheDataSource` in the playback path).
- Revisit if: streams become HLS/DASH (then Media3's segment downloaders are worth it).
**2026-10-14 · Genres come from a researched per-kind table** (movie and series genre ids differ, docs/api.md quirk 13),
exposed as `CatalogRepository.genres(category)`, so the source can later move to an API endpoint without touching the UI.

## Search and mirrors without app updates (v1.5)
**2026-10-24 · Search uses an on-device copy of the site's daily `search-data.json`** (user: new titles such as "Carrie 2026"
were not findable; "it should be fully automated"). The API search misses new titles by their Latin name. The 28.7 MB index
is 4.2 MB gzipped and answers 304 when unchanged, so a refresh every 12 h is cheap; it is streamed to a compact file and
scanned per query (no big in-memory structure on the 2 GB TV, no DB migration). API search stays as the fallback.
- Rejected: Room table + FTS (schema migration for a cache that is rebuilt daily); holding the index in memory (~10 MB on
  a 2 GB TV); searching only by Persian titles through the API (the user types Latin names).
**2026-10-24 · Mirrors learn redirects.** A domain move announced by a redirect is adopted and saved automatically.
- Revisit if: the site moves without redirects; then a mirror list published with the releases (`update.json`) is next.
**2026-10-29 · Categories and Home recommendations are computed on the TV from the daily index** (v1.6). The API only
knows one genre/country/top-250 filter at a time with per-kind ids; the index has genres, countries, dub flag, year, IMDb
and date added for ~100 % of titles, so every combination works offline-fast and stays current by itself.
- Rejected: more API rows (no combinations, ids differ per kind, needs research per new genre); a Room catalogue (migration
  for data rebuilt daily). Browse keeps at most 2,400 results per filter (100 pages); the header shows the real count.

## Android box app
**2026-12-28 · A separate app on its own branch, not one APK for both.** The user wants the working TV app left alone.
- Own package, own update channel (a pre-release tagged `box`), same key. minSdk 23, because old boxes often stay on Android 6/7.
- Rejected: one APK for TV + box (would change the TV app); a second repository (user: use the same one); a Gradle flavour on
  `main` (touches the TV build); core library desugaring (only three small calls needed it).
- Revisit if: the box features should come back to the TV, or merging `main` into the branch becomes painful.

## Android phone app
**2026-12-28 · A third app in the same repository and branch as the box app** (user: "the same for android phones… casting
movies (of course with subtitle) into a tv"; "an app like the others, with internal update, with account or without login").
- `:phone` has its own touch UI (Material 3) but uses the TV's ViewModels, whose visibility became `public`. Rejected: stretching
  the TV screens to a phone (D-pad focus UI, 960 dp layouts); copying the logic (two places to fix every bug).
- **Four ways to a TV, because no single one reaches every TV:** Google Cast first, DLNA for LG/Samsung/Sony, a page the phone serves
  for any TV browser, and Miracast as a second screen. Subtitles are certain with Cast, browser and Miracast; with DLNA they
  depend on the TV, so the picker names the browser as the way that always exists.
- The film goes through the phone when the TV cannot fetch it itself (DLNA TVs often refuse https; Cast and browsers need CORS
  headers, which the app checks at play time). Rejected: burning subtitles into the picture on the phone (battery, heat, quality).
- Plain HTTP is allowed in this app only: LAN TVs have no https and unknown addresses.
- **2026-12-29 · The phone app is renamed mei_tv** (user); TV and box stay «مهرناز».
- **2026-12-29 · VPN:** go around it when it allows that, otherwise explain; no more than that (user: do not spend long on it).
- Revisit if: a real TV refuses DLNA subtitles often enough to put the browser first.
