<div align="center">

  <img src="https://nuvio.tv/assets/nuvio-app-logo-wordmark.webp" alt="Nuvio" width="320" />

  <h1>Nuvio Enhanced</h1>

  <p>
    An unofficial fork of <a href="https://github.com/NuvioMedia/NuvioMobile">Nuvio Mobile</a> that keeps pace with
    upstream and adds the features and platform polish on top of it.
    <br /><br />
    Bring your own sources. Nuvio turns them into a library with artwork, ratings, subtitles, and your place saved on every screen.
  </p>

  <p>
    <a href="https://github.com/luqmanfadlli/NuvioMobile-Enhanced/releases/latest">Releases</a> ·
    <a href="https://github.com/NuvioMedia/NuvioMobile">Upstream project</a> ·
    <a href="https://nuvio.tv">nuvio.tv</a> ·
    <a href="https://nuvio.tv/support">Support Nuvio</a>
  </p>

</div>

> **Unofficial.** This fork is not affiliated with or supported by the Nuvio team. Please report bugs you find here to
> **this** repository, not upstream — unless you can reproduce them on an official build too.

---

## Screenshots

<table>
  <tr>
    <td align="center" width="25%"><img src="assets/screenshots/home.webp" alt="Home screen with a featured movie" /><br /><sub><b>Home</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/discover.webp" alt="Discover grid of public domain movies" /><br /><sub><b>Discover</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/streams.webp" alt="Stream list with the best match first" /><br /><sub><b>Smart Streams</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/appearance.webp" alt="Appearance settings with Glass UI on" /><br /><sub><b>Glass UI</b></sub></td>
  </tr>
  <tr>
    <td align="center" width="25%"><img src="assets/screenshots/sportshub.webp" alt="SportsHub with live scores and results" /><br /><sub><b>SportsHub</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/match-details.webp" alt="Match details with team stats" /><br /><sub><b>Match details</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/live-tv.webp" alt="Live TV channel list" /><br /><sub><b>Live TV</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/profile-insight.webp" alt="Profile Insight with watch time and Taste DNA" /><br /><sub><b>Profile Insight</b></sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="50%"><img src="assets/screenshots/player.webp" alt="Video player in landscape" /><br /><sub><b>Player</b></sub></td>
    <td align="center" width="50%"><img src="assets/screenshots/player-buttons.webp" alt="Panel to arrange the player buttons" /><br /><sub><b>Player buttons</b></sub></td>
  </tr>
</table>

<p align="center">…and much more. See <a href="#what-enhanced-adds">everything Enhanced adds</a>.</p>

---

## Install

### iOS — AltStore / SideStore

Add this source, then install **Nuvio Enhanced** from it:

```
https://github.com/luqmanfadlli/NuvioMobile-Enhanced/raw/refs/heads/enhanced/store.json
```
or grab the IPA from [the latest release](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/releases/latest).

#### Beta builds

Pre-release builds have their own source. Add it instead of the stable one if you want to try new features early:

```
https://github.com/luqmanfadlli/NuvioMobile-Enhanced/raw/refs/heads/enhanced/store-beta.json
```

Both sources install the same app, so use only one of them on a device. Beta IPAs are also attached to the [pre-releases](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/releases).

### Android

Grab the APK from [the latest release](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/releases/latest). Beta APKs are on the [pre-releases](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/releases).

---

## What Enhanced adds

Everything below is added on top of upstream Nuvio Mobile. Features that upstream has since adopted are dropped from this list.

### Home

| Feature | Where | Default |
|---|---|---|
| **Hero trailer autoplay** — trailers play in the hero carousel instead of static artwork. The carousel stops auto-advancing while a trailer plays, so it only moves when you swipe. | Settings → Layout → Home Layout → **Hero Trailer Playback** | Off |
| **Trailer start with sound** — start the hero trailer unmuted instead of muted. You can still mute it with the speaker button. Appears once trailer playback is on. | Settings → Layout → Home Layout → **Start with sound** | Off |
| **Trailer start delay** — how long the artwork holds before the trailer starts, `Instant` to 10 s. Appears once trailer playback is on. | Settings → Layout → Home Layout → **Trailer Start Delay** | Instant |
| **Hero style** — `Full-bleed` (artwork spans the screen) or `Card` (rounded, inset). | Settings → Layout → Home Layout → **Hero Style** | Full-bleed |
| **Dynamic background** — tints the home screen with a gradient pulled from the featured artwork's colours. | Settings → Layout → Home → **Dynamic background color** | Off |
| **Catalog accent underline** — accent rule under each catalog row heading. | Settings → Layout → Home → **Catalog accent underline** | Off |
| **Cleaner Continue Watching cards** — hide the title text or the status badge (watched %, Next Up, air date) on Continue Watching cards; the progress bar stays. | Settings → Continue Watching → **Show Title on Cards** / **Show Status Badge** | Both shown |
| **Smart hero framing** — when a wide backdrop is cropped to fit the hero, the visible part is chosen to keep the subject in frame instead of always cutting to the centre. | — | Always on |
| **Accent gradient on more surfaces** — the theme's accent gradient also colours settings and Profile Insight icons, Taste DNA bars and chips, the catalog accent underline, primary buttons, and the tinted iOS tab bar in every tab bar mode. | Settings → Layout → **Theme** | Follows the selected theme |

### Appearance

| Feature | Where | Default |
|---|---|---|
| **App background** — set a photo from your gallery or any image URL (JPG, PNG, GIF or WebP) as the background behind every screen. | Settings → Appearance → **Background** | Default |
| **Glass UI** *(experimental)* — cards, sheets, dialogs and headers become frosted glass over the app background, with `Dark`, `Balanced` and `Vivid` styles. | Settings → Appearance → **Glass UI** | Off |
| **Custom interface font** — import a `.ttf` or `.otf` file (up to 10 MB) and use it across the whole app, navigation labels included. Remove it to get the default font back. Kept apart from subtitle fonts and stored on this device only. | Settings → Appearance → **Custom font** | Default font |
| **More posters in landscape** — Discover and collection folders show 6 posters per row in landscape on phones and 7 on tablets. | — | Always on |

### Player

| Feature | Where | Default |
|---|---|---|
| **Tap-to-seek on the timeline** — tap anywhere on the progress bar to jump there. | — | Always on |
| **Volume Boost** — volume can be boosted past 100% | Swipe up all the way past 100% | Always on |
| **Stream Quality Chooser** — add quality indicator and ability to choose quality on HLS stream whenever available, in both the legacy and the new control layout | Player screen overlay | Best quality supported by hardware |
| **Info Button** — add playback info button to show currently playing video and audio information, in both the legacy and the new control layout | Player screen overlay | — |
| **Picture in Picture button** — enter PiP straight from the player overlay, in both the legacy and the new control layout. | Player screen overlay | — |
| **Gesture readouts** — swiping shows the seek target and delta, and the volume/brightness percentage, in the new control layout as well. | — | Always on |
| **Swipe to Seek toggle** — an option to turn it off to prevent accidental seeking while keeping the up/down brightness and volume swipes. | Settings → Playback → **Swipe to Seek** (under Touch Gestures) | On |
| **Hardware keyboard shortcuts** — <kbd>Space</kbd> play/pause, <kbd>←</kbd> / <kbd>→</kbd> seek, <kbd>↑</kbd> / <kbd>↓</kbd> volume, <kbd>Esc</kbd> leave the player. Inert while a panel is open or the controls are locked. | — | Always on |
| **Adjustable subtitle transparency** | Settings → Playback → Subtitle Rendering → **Background Color** | — |
| **Subtitle background per line** — the subtitle background hugs each line of text, like most players. Turn it off for one box around the whole subtitle. | Settings → Playback → Subtitle Rendering → **Background per line** | On |
| **Subtitle shadow** — a soft shadow behind subtitle text, with adjustable strength, to keep it readable on bright scenes. | Settings → Playback → Subtitle Rendering → **Shadow** | Off |
| **Outline blur** — softens only the subtitle outline while the text stays sharp. | Settings → Playback → Subtitle Rendering → **Outline blur** | Off |
| **Subtitle style per device** — subtitle size, colours, outline and position are kept per device, so a phone and a tablet on the same profile can look different. | — | Always on |
| **Custom subtitle fonts** — import a `.ttf` or `.otf` file and use it for subtitles. Fonts stay on the device; subtitles in non-Latin scripts keep a font that supports them. | Settings → Playback → Subtitle Rendering → **Font** → **Import Font** | Default |
| **Hebrew subtitle punctuation fix** *(iOS)* — external Hebrew subtitles authored for left-to-right renderers get their punctuation moved back to the end of the sentence. Correctly authored files are left untouched. | — | Always on |
| **Sync subtitles by ear** — tap **Heard** when you hear a line and **Saw** when its subtitle appears, in either order, and the offset is set for you. | Player → Subtitles panel → **Sync by ear** | — |
| **Buffered range on the legacy seek bar** — the legacy control layout's timeline shows how far ahead the stream is buffered, like the new layout does. | — | Always on |
| **Seek bar thumbnails** — a preview frame floats above the seek bar while you drag it, so you can see where you will land. After you let go, the chosen frame stays on screen until the video plays from there. | Settings → Playback → Player interface → **Seek Bar Thumbnails** | On |
| **Background thumbnails** *(iOS)* — on Wi-Fi, thumbnails for the whole video are made while you watch and saved on the phone, so they show instantly while you drag. Choose how many are made at once (1–6), allow mobile data, or clear the saved ones. Pauses on low battery, in Low Power Mode and when the phone gets hot. | Settings → Playback → Player interface → **Seek-bar picture makers** / **Seek Bar Thumbnails on Mobile Data** / **Clear Saved Seek Bar Thumbnails** | On · 2 · Wi-Fi only |
| **Seek bar filmstrip** *(iOS)* — slide your finger up while dragging the seek bar to open a strip of thumbnails and pick the exact scene, in both control layouts. | Drag the seek bar, then slide up | Always on with seek bar thumbnails |
| **Remembered pinch zoom** — the zoom you set by pinching is restored when you play the same release again. Kept for the last stream you zoomed. | — | Always on |
| **Player buttons** — choose and order the player buttons. In the new layout, put each button on the bar, behind the arrow or turn it off, and align the bar left, center or right. In the legacy layout, reorder or hide the top and bottom bar buttons. Both layouts can also be edited from inside the player with the customize button; changes are saved to the same settings. | Settings → Playback → **Player buttons** (new layout) / **Top bar buttons** and **Bottom bar buttons** (legacy layout), or the customize button in the player | All buttons in the usual order |
| **Keeps playing when audio moves** *(iOS)* — unplugging an HDMI adapter, headphones or a Bluetooth device no longer freezes the picture. The audio output is reopened on the new device, and playback pauses when headphones or Bluetooth disconnect. | — | Always on |
| **Keeps playing behind Notification Center** *(iOS)* — pulling down Notification Center no longer pauses the video: audio keeps going and the picture picks up right where it is when you come back. If you stay away for more than 10 seconds, playback pauses as before. | — | Always on |
| **Movie recommendations** — in the last four minutes of a movie, a small card suggests More Like This titles you haven't watched, from your chosen More Like This source (TMDB, Trakt or SIMKL, falling back to TMDB). Dismissing it snoozes it for a minute. | Settings → Playback → **Movie Recommendations** | On |
| **Night mode** — lifts dialogue and quiet sounds for listening at a low volume, on every engine including iOS. Choose how strong it is (Light +6 dB, Medium +10 dB, Strong +15 dB) in Settings or in the player's audio panel. | Settings → Playback → Audio → **Night Mode** | Off |
| **Anime4K** *(Android)* — a 2x upscaler and a line sharpener for anime, on ExoPlayer and libmpv. Only applied to anime. The line sharpener has a **Performance**, **Balanced** or **Quality** mode to trade image quality for smoother playback. | Settings → Playback → Video → **Anime 2x Upscaler** / **Anime Line Sharpener**; mode in the player's anime panel | Off · Quality |
| **Anime4K** *(iOS)* — anime upscaling with *Fast*, *Soft & Clear* and *Sharp & Detailed* presets, plus **Motion smoothing** that interpolates frames up to 60 FPS. | Player → video settings → **Anime upscaler** / **Motion smoothing** | Off |
| **Plain controls** — hide the glass backgrounds behind player buttons and time pills, the skip back/forward buttons, or the *Ends at* time under the timeline. Stored on this device only. | Settings → Playback → Player interface → **Glass Backgrounds on Controls** / **Show Skip Buttons** / **Show End Time** | On |
| **Title logo in the player** — show the title artwork instead of the title text in the player controls. When playback starts without a logo (for example from Continue Watching), the logo is looked up so the loading screen and the player still show it. | Settings → Playback → Player interface → **Show title logo** | Off |
| **Sleep timer** — pause playback after 15, 30, 45, 60 or 90 minutes, or stop at the end of the current episode instead of starting the next one. The moon button is accent-coloured while a timer runs. | Player → moon button (behind the arrow by default; move or hide it with **Player buttons**) | Off |
| **Skip Intro timing** — show the Skip Intro button earlier or later than the intro timestamp. | Settings → Playback → Skip segments → **Skip Intro Timing** | On time |
| **Skip buttons on the right** — Skip Intro, Recap and Outro sit on the right, just above *Ends at*, so they no longer cover the chapter name. The Next Episode and movie recommendation cards line up on the same edge and stack above the skip button. Title, logo and badges stay visible while a skip button is shown. | — | Always on |
| **Watched threshold** — choose how far into a movie or episode it counts as watched (80–99%). Below it, Continue Watching keeps your resume point; playing to the end always counts. Stored on this device only. | Settings → Playback → Watch progress → **Watched threshold** | 90% |
| **Avoid notch and rounded corners** — move the player controls inward so the notch, camera cutout or rounded screen corners don't cover them. | Settings → Playback → Player interface → **Avoid Notch and Rounded Corners** | Off |
| **Any Android player as the external player** *(Android)* — pick any installed video app as the external player instead of only the system chooser. | Settings → Playback → **External Player App** | Android system player |
| **Ended-early guard** — when a stream stops abruptly long before the credits, the episode is not marked watched and Continue Watching keeps your place. | — | Always on |
| **Download speed while loading** — the loading screen shows how fast the stream is downloading. | — | Always on |
| **Mini player** *(Android)* — keep watching in a small floating window while you browse. Tap it to return to full screen. With it on, the player's back button still ends playback; use the **PiP** button in the player header (or the system back gesture) to minimize. | Settings → Playback → **Mini Player** | Off |
| **Private viewing** — play without saving watch progress, Continue Watching or watched status, and without syncing playback to connected trackers. | Settings → Playback → **Private Viewing** | Off |

### Live TV

Upstream Nuvio has no Live TV. This fork adds the whole feature.

| Feature | Where | Default |
|---|---|---|
| **M3U playlists** | Settings → Integrations → Live TV → **Playlists** | — |
| **Xtream** — connect with a server URL, username and password. | Settings → Integrations → Live TV → **Providers** → Xtream | Not configured |
| **Stalker Portal** — connect with a portal URL and MAC address; login details optional. | Settings → Integrations → Live TV → **Providers** → Stalker Portal | Not configured |
| **TV guide (EPG)** — now/next programmes in the channel list and the player, plus a full guide per channel. XMLTV guides linked in playlists and from Xtream/Stalker are found automatically; you can also add your own `.xml` or `.xml.gz` URLs. | Settings → Integrations → Live TV → **TV Guide (EPG)** | Auto-detect on |
| **SportsHub** — games from over 100 competitions, from 7 days back to 14 days ahead, grouped by league in sections you can open and close. Follow your favorite teams and leagues, filter by sport or live games, and hide scores. Live games come first, and **Can watch** shows only games with a source. Tap a game for its stats, then **Watch** to look up every channel (matched by TV guide, channel name and broadcaster) and the streams of every sports addon showing it: play the best source with one tap or pick your own. Long-press an addon stream for its details page. | Live TV → **SportsHub** | — |
| **Replays** — a finished game looks for its full match and highlights in the replay catalogs of your sports addons, in ESPN's game videos and on verified YouTube channels, and lists your channels that have catch-up for it. | Live TV → **SportsHub** → a finished game | — |
| **Match details** — tap a game: **Stats** opens first, with the score by period, goals and cards or scoring plays, a comparison of both teams, key players, soccer lineups, recent form and the venue. Live games update every minute. With hidden scores on, nothing is shown until you tap. | Live TV → **SportsHub** → a game → **Stats** | — |
| **Standings** — the table of a game's competition with both teams highlighted, and the tables of every competition your followed teams play in. Tap a competition to see its full table. | Live TV → **SportsHub** → **My teams** → **Standings**, or a game → **Standings** | — |
| **Channel groups** — channels are grouped by category in sections you can open and close, and the app remembers which ones are open. Your favorites are the first group, and recently watched channels are in a row at the top. | Live TV → **Channels** | Always on |
| **Sports sources** — games in SportsHub are also looked up in your installed sports addons. A matching game lists the addon under **Watch**. One switch per addon; addons with a sports catalog are on by default. Stored on this device only. | Settings → Integrations → Live TV → **Sports sources** | On for sports addons |
| **On Demand** — browse and play the movies and series of your Xtream provider. | Live TV → **On Demand** | — |
| **Quality chooser** — pick a quality on HLS channels that offer several; Auto stays the default. | Player screen overlay | Auto |
| **DRM channels** — channels protected with ClearKey or Widevine play when the playlist gives the license (`#KODIPROP` `license_type` / `license_key` / `drm_legacy`). ExoPlayer plays ClearKey and Widevine; mpv (iOS and Android libmpv) plays ClearKey with keys from the playlist. | — | Always on |
| **Category search** — Live TV search also matches channel categories. | Live TV → search | Always on |
| **Show Live TV in navigation** — without a playlist or provider the tab appears as **SportsHub** with a sports field icon, and only SportsHub is shown. Add a source and it becomes Live TV with all its sections. | Settings → Integrations → Live TV → **Show Live TV in navigation** (**Show SportsHub in navigation** without a source) | On |

### Profiles

| Feature | Where | Default |
|---|---|---|
| **Profile Insights** — activity, library and taste breakdowns for the active profile, in Overview and Taste sections. | Settings → **Profile** | Always available |
| **Custom profile background** — point a profile at any `http(s)` image URL. | Edit Profile → **Choose Profile Background** → Custom → **Custom background URL** | None |
| **Biometric unlock** — unlock the PIN-locked primary profile with fingerprint or Face ID at launch and when switching profiles. The PIN stays available as a fallback. Biometric data never leaves the device; adding or removing a fingerprint or face turns it off until you re-enable it with your PIN. | Edit Profile (primary profile, PIN lock on) → **Biometric unlock** | Off |

### Details & discovery

| Feature | Where | Default |
|---|---|---|
| **More Like This → View All** — the recommendation rail's header opens the full list as a paged grid that keeps loading as you scroll, instead of stopping at one page. | — | Always on when the rail has more to show |
| **Episode navigator** — a sticky bar above the episode list of every season to search episodes by title, plot or number, jump straight to an episode number, and sort (first to last, last to first, highest rated, newest aired, unwatched first). | Details page → episode list | Always on for series |
| **Progress on episode cards** — partially watched episodes show a progress bar on their card. | — | Always on |
| **Original-language titles** — show titles, title logos, posters and backdrops in the title's original language, falling back to your TMDB language when unavailable. | Settings → Content & Discovery → TMDB Enrichment → **Original language** | Off |
| **Budget and revenue** — added to the details block for movies. | Shown with Settings → Layout → Detail Page → **Details** | — |
| **Icon action row** — play/resume spans the full width and the other actions (download, start from the beginning, random episode, external player, watched, library) sit as icons underneath it, instead of hiding behind the 3-dots menu. Turn it off to get the old row back. | Settings → Layout → Detail Page → **Icon action row** | On |
| **Download button** — adds a download button under Play that opens the stream list in download mode. | Settings → Downloads → **Show download button** | On |
| **Trailer start with sound** — start the details-page trailer unmuted. Appears once trailer playback is on. | Settings → Layout → Detail Page → **Start with sound** | Off |
| **In-app ratings** — rate a movie, show, season or episode from 1 to 10 on the details page. The rating syncs to Trakt, SIMKL, MDBList, and/or AniList. | Details page → star row under the actions → **Rate** | — |
| **Library icon on saved items** — the library action shows when a title is already saved. | — | Always on |
| **Desktop hero on tablets** — tablets use the wide desktop details hero with a reworked action layout. | — | Always on on tablets |

### Streams

| Feature | Where | Default |
|---|---|---|
| **Pinned sources** — pin an addon or a scraper source so its results always sort to the top of the stream list. Pins are kept per profile. | Stream list → long-press a stream or its source header → **Pin to top** | None pinned |
| **Search bar** — a filter field above the stream list that narrows the results as you type, matching every term against the stream name, description, source, addon, filename and badges — so `1080 hevc multi` works. | Settings → Layout → Streams → **Search bar** | Off |
| **Smart Sorting toggle** — turn Smart Streams off to get the plain addon-ordered stream list back, on phones and tablets. Smart auto-play is not affected. | Settings → Layout → Streams → **Smart Sorting** | On |
| **Smart Streams: sort & filters** — merge every addon's results into one list and sort it by *Best match*, *Highest quality*, *Smallest file*, *Largest file* or keep *Addon order*. Filter by resolution, HDR / Dolby Vision, codec, audio, source (Remux, Blu-ray, WEB-DL…), file size and *Instant only*; CAM / telesync copies are hidden by default. Active filters show as removable chips. | Stream list → **Sort** / **Filters**, or Settings → Playback → Smart Streams → **Preferences** | Best match, low quality hidden |
| **Play best for this device** — one tap plays the top *Best match* stream. Long-press it to see why it was picked and what the device reports (screen, HDR formats, hardware decoders, memory, connection). | Stream list → **Play best for this device** | — |
| **Device-aware ranking** — *Best match* weighs what the device can really play: hardware HEVC / AV1 decoding and 4K Main10 support (VideoToolbox on iOS, MediaCodec on Android), the HDR formats the screen supports (Dolby Vision only when it can be decoded), and memory (4K only with enough RAM, Remux / very high bitrates held back on 3–5.5 GB devices). In *Auto* it aims at the screen's resolution, so a phone picks a sensibly sized 4K file instead of a 30+ GB remux. It also prefers instant streams and a sensible bitrate, and saves data on mobile networks. | Settings → Playback → Smart Streams → **Highest resolution** / **On mobile data** | Auto · Save data |
| **Preferred audio language** — streams in your preferred audio language rank higher, then the secondary language, then multi-audio releases; streams clearly in another language rank lower. Untagged single-audio releases count as English when English is your first language. Uses the languages you already set for audio, read from addon metadata, flags and names such as `ITA` or `Latino`. | Settings → Playback → Audio → **Preferred audio language** | Device language |
| **Last used badge** — the stream you played last for a title is marked **Last used** in the stream list. The last played link is remembered even when Reuse Last Link is off. | — | Always on |
| **Smart auto-play** — a fourth stream selection mode that waits for sources up to your stream timeout, then plays the *Best match* stream without asking. The loading screen shows how many sources have answered and the best candidate so far. With *Fall back to the next source* on, a failed start moves to the next ranked stream, and the next episode keeps the same release group when it can. Stored on this device only, so the official app is not affected. | Settings → Playback → Stream auto-play → **Stream selection** → **Smart auto-play** | Off |

### Library

| Feature | Where | Default |
|---|---|---|
| **Library Calendar** — show release date of ongoing series in the library. | Library screen → **calendar icon toggle** | — |
| **Switch library source** — tap the source name in the Library tab to switch between Nuvio and your connected trackers, or to connect a new one, without opening Settings. | Library screen → tap the selected source name | — |
| **Cloud library as posters** — Library → Cloud shows your debrid and WebDAV files as posters with artwork, grouped per title, or as the plain file list. Files are matched to titles by their name. Opening a poster shows that title's details with only its cloud files as sources; a single file plays right away. Long-press a poster or file to fix or remove the matched title. | Library → Cloud → **Show as posters** / **Show as list** toolbar button | Posters |
| **Cloud library sort and filters** — sort the Cloud library by date added or title, and filter it by type, genre, year and watched. | Library → Cloud → chips above the list | Newest first |
| **Cloud as a stream source** — cloud files matched to a title also appear as a **Cloud** source in its stream list. | — | Always on when a cloud provider is connected |
| **WeTrakr Library** — browse your WeTrakr lists as a Library source once WeTrakr is connected. | Library screen → source picker → **WeTrakr** | — |
| **AniList Library** — browse your AniList anime lists as a Library source once AniList is connected. | Library screen → source picker → **AniList** | — |
| **PublicMetaDB Library** — browse your PublicMetaDB lists as a Library source once PublicMetaDB is connected. | Library screen → source picker → **PublicMetaDB** | — |

### Downloads

| Feature | Where | Default |
|---|---|---|
| **Wi-Fi-only downloads** — downloads wait for Wi-Fi unless you allow mobile data. The switch sits at the top of the Downloads screen, not in Settings. | Downloads screen → **Allow mobile data** | Off (Wi-Fi only) |
| **Custom download location** — pick any folder to save downloads to (a folder you grant via Storage Access Framework on Android, or via the Files app on iOS) instead of the app's private storage. | Downloads screen → **gear icon** → **Download Location** | Internal storage |
| **Background downloads (iOS)** — a download keeps transferring after you leave the app, instead of stalling the moment it's backgrounded. Doesn't survive a full force-quit. | — | Always on |
| **Smart Downloads** — auto-delete watched episodes when you leave the player and auto-download the next episode on Wi-Fi while you watch a series, keeping the same release group. Choose when the next episode starts downloading and which addons and plugins it may use. | Settings → Downloads → **Smart Downloads** | Off |
| **Release details for batch downloads** — when picking a source for a season download, each release shows its quality, size and other details. | Details page → season download | Always on |
| **Downloads continue in the background** *(iOS)* — downloads run in the app and hand off to the system's background session when you leave it, so they keep going. | — | Always on |
| **Legacy download** *(iOS)* — write downloads straight into the downloads folder like the original Nuvio, for installs where finished background downloads fail to save. Downloads pause when the app goes to the background. | Settings → Downloads → **Legacy download** | Off |

### Tracking

| Feature | Where | Default |
|---|---|---|
| **AniList** — connect your AniList account to sync anime watch progress, watched episodes, list status (Watching, Planning, Completed, Paused, Dropped, Rewatching) and scores. AniList can also be the source for Continue Watching and the Library. Titles are matched to AniList through IMDb, MAL, Kitsu and AniDB IDs. Connected per profile. | Settings → Tracking → **AniList** → **Connect AniList** | Not connected |
| **WeTrakr** — connect your WeTrakr account to sync lists, watch history, ratings, scrobbles and Continue Watching. WeTrakr can also be the source for the Library (Planning, Watching, Waiting, Watched, Paused, Dropped). | Settings → Tracking → **WeTrakr** → **Connect WeTrakr** | Not connected |
| **PublicMetaDB** — connect with your own PublicMetaDB API key to sync scrobbles, ratings, personal lists and watched history. PublicMetaDB can also be the source for the Library. | Settings → Tracking → **PublicMetaDB** | Not connected |
| **Sign in with a code** — device-code sign-in for **Trakt** and **SIMKL**, for when the browser redirect will not come back, especially for installation within LiveContainer. Shows a code to enter on any other device. | Settings → Tracking → provider card → **Connect with code** | — |

### Navigation & settings

| Feature | Where | Default |
|---|---|---|
| **Floating nav bar on iPad and tablets** — the jelly floating pill, with inline labels on tablets. | Settings → Layout → navigation bar style | — |
| **Blurred bottom sheets** *(Android)* — bottom sheets blur the screen behind them, as on iOS. | — | Always on |
| **Nav bar at the top** — move the floating nav bar to the top of the screen. | Settings → Layout → navigation bar → **Position** | Bottom |
| **DNS over HTTPS** — pick an encrypted DNS provider for all of Nuvio's connections (addons, metadata, images, sync, trackers and the ExoPlayer engine). The rest of the device keeps its own DNS. libmpv and web sign-in pages still use the system DNS. | Settings → Advanced → **DNS** | System default |
| **WebDAV servers** — add WebDAV servers (for example debrid WebDAV or NzbDAV) and browse their files in the Cloud library. Read-only and stored on this device only. | Settings → Integrations → **WebDAV** | None |
| **Plugin provider test** — run plugin providers against a title of your choice, the same way a source search does, to see which ones return streams. | Settings → Plugins → **Test providers** | — |
| **In-app updates on iOS** — a banner offers new GitHub releases, downloads the IPA inside the app and hands it to your sideloading app through the share sheet. Interrupted downloads resume. | Update banner → **Download**, then **Install** | — |
| **Private debug logs** — API keys inside addon links are replaced with `[hidden]` before a log line is stored, so logs are safer to share. | — | Always on |

### iOS look and feel

| Feature | Where | Default |
|---|---|---|
| **Morphed Liquid Glass tab bar** — shrinks to a compact pill, with native drag-across-tabs and the system glass highlight (requires an **iPhone on iOS 26 or newer**). | Settings → Layout → **Liquid Glass tab bar** | Morphed |
| **Launch animation in your icon colour** — the animated launch screen matches the app icon you picked. | Follows the chosen app icon | Always on |
| **Skia graphics engine** — rebuild graphics engine for animated artwork rendering with shared codecs and bounded memory. Fixed crash on large animated collection, support animated avatar and badge. Imgur `.gifv` links play as GIF, and a collection card falls back to its static cover when the animation can't load. | — | — |
| **Bundle CJK Font** — fixed Chinese subtitle rendering | — | — |
| **Subtitles in Picture in Picture** — text subtitles keep showing in Picture in Picture and the mini player. | — | Always on |
| **Dolby Vision in Picture in Picture** — Dolby Vision Profile 5 videos keep their colours in Picture in Picture instead of turning purple and green. | — | Always on |

### Performance

- **Faster startup** *(Android)* — saved data is loaded in the background while the splash screen is up.
- **Instant home** — the last home screen is saved per profile and shown on the next launch while fresh rows load.
- **Lighter Live TV** — channels load only when you open Live TV, sources download in parallel, and the guide is cached for up to 6 hours.
- **Smoother artwork colours** — dynamic background and details-page colours appear without a dark first frame and blend straight from one hero to the next.
- **Faster details** — movie and show details open sooner.
- **Smoother scrolling** — home, shelves and grids scroll with fewer dropped frames.
- **Lower memory on iPhone** — long sessions and 4K HDR / Dolby Vision playback use less memory, so iOS is less likely to close the app.
- **Lighter subtitle switching** *(iOS)* — the bundled CJK font is no longer copied into memory on every subtitle change, so switching subtitles during 4K playback no longer stutters or gets the app closed.
- **Instant addon switching** — picking an addon chip on the stream screen shows its streams right away; Smart Streams ranking follows once it is ready.
- **Lighter iOS playback polling** — the audio track list is reused until the tracks really change.
- **Lighter background work during playback** — memory caches are freed on memory warnings and before scraping and playback, the metadata cache is capped, background metadata work waits while a player is open, and plugin scraping is bounded in time and concurrency.
- **Libass rendering off the main thread** *(Android, ExoPlayer)* — ASS/SSA subtitles render on their own thread for less stutter with heavy styled subtitles.
- **Faster Cloud library** — WebDAV files show right away from the saved list, and servers checked recently are not scanned again.
- **Lighter plugin searches** — leaving a stream search drops the providers still waiting, and a provider that times out stops before the next one starts.

---

## Build from source

```bash
git clone https://github.com/luqmanfadlli/NuvioMobile-Enhanced.git
cd NuvioMobile-Enhanced
git checkout enhanced
```

### Android

Requires Android Studio and the Android SDK.

```bash
./gradlew :androidApp:assembleFullDebug        # sideload flavour
./gradlew :androidApp:assemblePlaystoreDebug   # store flavour
```

### iOS

Requires macOS and Xcode.

```bash
env NUVIO_IOS_DISTRIBUTION=full xcodebuild \
  -project iosApp/iosApp.xcodeproj \
  -scheme iosApp \
  -configuration Debug \
  -sdk iphonesimulator \
  -derivedDataPath build/ios-derived-full-simulator \
  CODE_SIGNING_ALLOWED=NO \
  build
```

## Staying in sync

This fork tracks `upstream/cmp-rewrite` and merges upstream releases as they land. If you are working on the fork:

```bash
git remote add upstream https://github.com/NuvioMedia/NuvioMobile.git
git fetch upstream
git merge upstream/cmp-rewrite
```

---

## Credits

Nuvio is built by [NuvioMedia](https://github.com/NuvioMedia) — all credit for the app itself belongs to them and its
contributors. This repository only adds to their work. If you enjoy Nuvio, [support the upstream project](https://nuvio.tv/support).

SportsHub and the channel groups are adapted from ideas and code in
[Nuvio + IPTV Mobile](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile) by homelessbrian (GPL-3.0).

## License

[GNU General Public License v3.0](./LICENSE) — same as upstream.
