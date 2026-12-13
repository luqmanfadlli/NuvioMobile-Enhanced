# Cast subtitles: progress and handoff

Read this first when continuing this work in a new session.

## Goal

When casting to a Chromecast, the TV shows the same subtitles as the phone: any
language, add-on subtitles (OpenSubtitles add-on included), stream subtitles and
local files, with the delay, AutoSync timing and style the player uses.

Working branch: `claude/lucid-darwin-kl3mzw` on the GitHub fork
`aocruz99/NuvioMobile-Enhanced_Subtitles`. No pull request has been opened.

## Why subtitles never showed on the TV

The Cast load had no text tracks. The Default Media Receiver (CC1AD845) only
shows side-loaded **WebVTT** that it can fetch **cross-origin (CORS)**. Add-on
subtitles are mostly SRT, served without CORS.

## How it works now (commit `feat(cast): show the player's subtitles on the Cast device`)

The phone runs a small HTTP server on the LAN for the cast session. It
downloads the picked subtitle, converts it to WebVTT, applies the delay,
AutoSync retime and SDH filter, and serves it with `Access-Control-Allow-Origin: *`
under a random token. The media is loaded with that file as its active text track.

All files are in `composeApp/src/`.

| File | Role |
|---|---|
| `androidMain/.../player/CastSubtitleHttpServer.kt` | Minimal JVM HTTP server (GET/HEAD/OPTIONS, CORS, 404/405) |
| `androidMain/.../player/CastSubtitleServer.kt` | Server lifecycle per bridge, picks the LAN IPv4 that reaches the Cast device, downloads (`AutomaticSubtitleSync.downloadSubtitleBody`) or reads local files, caches, builds VTT. `CastSubtitleVariant` = delay/retime generation/stripSdh in the URL path |
| `androidMain/.../player/CastSubtitleCueConverter.kt` | SRT/VTT/SSA/TTML → cues via `parseSidecarTimedCuesRobust(..., applyRtlFix = false)`; bold/italic/underline → VTT tags |
| `androidMain/.../player/CastSubtitleWebVtt.kt` | Cue list + offset → WebVTT text |
| `commonMain/.../player/CastSubtitleRetimes.kt` | AutoSync retime timelines (recorded by both AutoSync coordinators) for the server to apply |
| `androidMain/.../player/PlayerCastBridge.android.kt` | Mirrors the player's subtitle choice on the receiver. Controller wrappers intercept `setSubtitleUri`, `selectSubtitleTrack`, `clearExternalSubtitle*`, `setSubtitleDelayMs`, `applySubtitleStyle` and AutoSync's `setSubtitleUriWith*AutoSync`/applied listener |
| `androidMain/.../player/PlayerEngine.android.kt` | Passes stream subtitles to the bridge |
| `androidMain/.../player/PlayerSidecarSubtitles.kt` | `applyRtlFix` parameter (default true, unchanged for existing callers) |
| `commonMain/.../player/PlayerModels.kt` | `PlayerPlaybackSnapshot.isCastingMedia` |
| `commonMain/.../player/PlayerScreenRuntimeAutoSubtitles.kt` | Auto-show-on-rewind skipped while casting |
| `commonMain/composeResources/values/strings.xml` | 7 new `player_cast_subtitle_*` toasts (English) |
| `androidHostTest/.../player/CastSubtitle*Test.kt` | Tests for VTT building, variants, HTTP server, cue conversion |

Behavior:
- Picking a different file, changing the delay (after 1.2 s without changes) or an
  AutoSync result reloads the media at the same position (brief rebuffer). Off/on
  switches tracks without a reload.
- Style (size, colors, outline, bold) is sent as the Cast `TextTrackStyle`.
- HLS/DASH subtitle renditions are matched to the receiver's own tracks.
- Subtitles **embedded in MKV/MP4** (e.g. Remux releases) cannot reach the Default
  Media Receiver. A same-language stream or add-on subtitle is used instead. Toasts (user's wording request): stand-in named by its add-on ("a subtitle from OpenSubtitles v3 ... instead"), or the stream's own; no subtitle add-on installed → "Install the OpenSubtitles v3 add-on to cast subtitles"; add-ons but no same-language file → `player_cast_subtitle_builtin_unavailable`.
- If the receiver fails media that carries a subtitle, it is reloaded without one.
- The phone and the Chromecast must be on the same network.

## Verification so far

- New standalone files compiled with kotlinc 2.4.10 against the Android 15 framework jar plus stubs: OK.
- `CastSubtitleWebVttTest` and `CastSubtitleHttpServerTest`: 15/15 pass locally (real sockets).
- `CastSubtitleCueConverterTest` (Robolectric + Media3) not run here: Google Maven is blocked in the cloud container.
- `PlayerCastBridge.android.kt` reviewed by hand against the app and Cast SDK APIs; not compiled here (no Android SDK).
- **A full build must come from GitHub Actions**: the "PR Full Debug Build" workflow (workflow_dispatch) on this branch
  builds `androidApp-full-debug.apk`. Fix any compile errors it reports first.

## Building an APK to install on a phone

The cloud container cannot build Android (no SDK) and cannot start GitHub Actions
(the proxy blocks Actions API paths), so the build is started from github.com:

1. Fork on GitHub → **Actions** tab → enable workflows if asked.
2. **PR Full Debug Build** → **Run workflow** → branch `claude/lucid-darwin-kl3mzw` → Run.
3. When it finishes, download the `androidApp-full-debug` artifact (a zip with the APK), unzip, install on the phone.

Account login needs `NUVIO_SUPABASE_URL` and `NUVIO_SUPABASE_ANON_KEY` (no defaults in
`composeApp/build.gradle.kts`). CI reads them from the repository secret
`NUVIO_LOCAL_PROPERTIES_BASE64` (a base64 `local.properties`). Without that secret the APK
builds and casting works, but signing in to a Nuvio account does not; add-ons can still be
installed by URL.

## Test status (from the user's phone)

- **"PR Full Debug Build" on this branch passed (green)**: everything compiles. APK installed on the phone.
- Account sign-in fails in the fork build ("Link sign-in failed"), as expected without the Supabase secret.
  The user tests with "Continue Without Account" and add-ons installed by URL.
- Open issue: with Torrentio and OpenSubtitles installed, a movie showed only one "Embedded" stream
  and no subtitles. Torrentio/OpenSubtitles returned nothing. Unconfirmed causes: the phone's VPN
  (Torrentio blocks many VPN IPs) or an add-on install problem. Casting with subtitles not yet tested.
  VPN off did not help. Next hypothesis: the fork build also lacks `TMDB_API_KEY` (empty, no default), which may
  break the movie-to-IMDb-id lookup the add-ons need. Workaround being tried: a personal TMDB key in the app's
  TMDB settings ("Personal API key", see `TmdbSettingsRepository.effectiveApiKey`).

- Later test: a Torrentio Remux stream (Predator Badlands, MKV) plays and casts. Picking a built-in subtitle
  shows the toast `player_cast_subtitle_builtin_unavailable` on the phone, so the bridge code runs on device.
  **OpenSubtitles results do not appear in the subtitle list** (only Built-in tracks: English x2 incl. Forced,
  Spanish LatAm, French). Not yet known whether the add-on is installed correctly or its request fails.

- **Confirmed on device (with Cinemeta installed, movie opened via Search):** OpenSubtitles lists all
  languages, and subtitles show on the TV while casting, including the same-language stand-in for built-in picks.

- **Latest build confirmed working by the user**, including the built-in stand-in / install-add-on notices.

## Proposing upstream

Upstream is `luqmanfadlli/NuvioMobile-Enhanced` (base `enhanced`). Its CONTRIBUTING.md requires an approved
**Feature Request issue** before any feature PR; unapproved feature PRs are closed. Plan: the user files the
feature request (drafted in chat: Claude disclosure, tested only with OpenSubtitles v3), waits for approval,
then a PR is opened following `.github/PULL_REQUEST_TEMPLATE.md`, linking the approved issue. Before the PR,
drop this notes file from the branch (and consider dropping the `Subtitles/AddonFetch` logging commit).

## Next steps

1. Run "PR Full Debug Build" on `claude/lucid-darwin-kl3mzw`, fix compile errors if any, install the APK, and test:
   add-on SRT in several languages, OpenSubtitles add-on results, delay change, AutoSync, Off/on, style, HLS stream.
2. **User priority:** debug why add-on subtitles (OpenSubtitles v3,
   `https://opensubtitles-v3.strem.io/manifest.json`) don't appear in the fork build (check the add-on fetch in
   `SubtitleRepository`, the add-on's request id format, and the user's Addons screen).
   A TMDB key was added on the phone: no change. Leads: `addonSubtitleRequests` (AddonSubtitleLoader.kt) skips
   add-ons whose `idPrefixes` don't match the video id; `loadAddonSubtitles` has a 10 s timeout and swallows
   errors silently (no log line), so a slow/failed OpenSubtitles request is invisible. Torrentio works, so the
   id is probably `tt…`. Asked the user for: Addons screen screenshot, a test with an older popular movie,
   and Settings → Advanced → Debug Logs. Addons screen: OpenSubtitles v3 installed, Active, "1 id rules".
   Everything works in the user's regular Nuvio Enhanced app, so the issue is specific to this build/setup.
   Added `Subtitles/AddonFetch` log lines (AddonSubtitleLoader.kt, PlayerScreenRuntimeSubtitleActions.kt,
   PlayerScreenRuntimeEffects.kt): video id/type used, add-ons asked or skipped (with their types/idPrefixes),
   per-add-on result count, timeout, or error. Next: user rebuilds, plays a movie, sends Debug Logs.
   **Logs received — root cause found:** the user opens titles from Torrentio TB's TorBox library catalog
   (meta `type=other`, `id=torbox:torrents-N`, embedded stream). `addonSubtitleFetchKey`
   (`buildAddonSubtitleFetchKey`, PlayerTrackSelection.kt) is null because no subtitle add-on supports type
   `other` / prefix `torbox:` → "skipped: no fetch key". The meta's first video id IS an IMDb id
   (`tt31227572`, or `tt20859904:4:19` for episodes). The regular app works because the user opens movies
   from Cinemeta (type movie, tt id). Workaround: install Cinemeta (`https://v3-cinemeta.strem.io/manifest.json`)
   and open movies via Search. Planned fix: for non-movie/series items, use the meta video's `tt…` id with
   type movie (or series when `:s:e`) for the subtitle lookup.
   Also seen: Predator Badlands MKV carries text (SubRip) built-in subtitles; Dirty Rotten Scoundrels carries PGS (image).
3. **User wants built-in Remux subtitles on the TV too.** Possible improvement: text subtitles embedded in MKV Remux files (SRT/ASS tracks; not PGS images) could be
   extracted and served too. That needs reading the MKV over HTTP (Media3 extractor) on the phone; not started.
4. Optional: translate the 5 new strings into the other `values-*` folders.
