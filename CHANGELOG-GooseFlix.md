# GooseFlix app changelog

Every build released from the `gooseflix` branch (what Scuffed installs and publishes), newest first. The version is the release title, as the app shows it. Each entry lists the fork's own changes, then what came in from upstream Wholphin in that build. Generated from the commits between release builds; update it when you ship (see FORK.md, Shipping).

Builds before v1.0.9-63 (2026-10-14) were released from the session branch `claude/tender-johnson-wqvwci`; see the git history and FORK.md for that period.

## Unreleased (2026-12-20)
- Home: stale-while-revalidate main-menu cache scoped by `(serverId, userId)` with tiered background revalidation, instant cold-start/resume rendering, offline fallback, and focus-safe Option 1 Recently Added prepending (immediate prepend on unfocused rows, subtle `"N new"` pill on focused rows with auto-commit on blur or Left at tile 0)
- Fork fixes for upstream sync: initialize `CardInterfacePreferences` defaults for existing `v1.1.2-136+` GooseFlix installs when unset (`AppUpgradeHandler`), and keep fork-only `TitleValueText` in `GameDetailPage.kt` after upstream cleanup (#2352)
- From upstream Wholphin (main through `b4d635dd`):
  - Translations 2026-12-19 (#2368)
  - Align playback controls text & add play method indicator (#2336)
  - Open trailers in any YouTube client and choose the app in settings (#2276)
  - Fix starting playback from URL intents (#2354)
  - Code cleanup (#2352) & several bug fixes (#2353)
  - Fixes & improvements to Seerr discover grid pages (#2335)
  - Update Gradle to v9.9.3 (#2183), compileSdk 37.1, AGP 9.5.3, and dependencies (#2327, #1987, #2240)
  - Customize card overlays (#2281)
  - Add settings to override detected AVC & HEVC levels (#2320)
  - Option to add filtered & sorted library to the home page (#2297)
  - Fix Home row requests continuing after Home reloads (#2196)
  - Fix end time and remaining time shown before playback is loaded (#2037)
  - Load launcher images when server is on http instead of https (#2162)
  - Add experimental option to direct play DOVIInvalid Dolby Vision files (#2065)
  - Handle letter position for descending sort in collection view (#2019)
  - Fix slideshow images not filling screen (#2305)

## v1.1.2-138 (2026-12-10)
- Franchises: hide clock, fix portrait initials bleed, refresh on return (GooseFlix #1782)
- Franchises: native watch-guide screen backed by Scuffed (GooseFlix #1779)

## v1.1.2-136 (2026-12-09)
- Documentation only, no app changes: FORK.md (shipping, Scuffed's install and publish flow,
  Google Play, the server pieces the app uses, upstream sync lessons), CLAUDE.md, HANDOFF.md and
  this changelog.

## v1.1.2-135 (2026-12-09)
- Identify: fill from the folder name, no ids, search on open

## v1.1.2-134 (2026-12-09)
- Identify: re-match a movie or show from the app (admins)

## v1.1.2-133 (2026-12-05)
- Search: combined results ask for titles and episodes separately
- Reviews: darker focused card, likes on the right of the date line

## v1.1.2-131 (2026-12-05)
- Reviews: keep the original text sizes, readable from the couch
- Reviews: smaller see-through cards, source and score pills, aligned row

## v1.1.2-129 (2026-12-05)
- Reviews: the episode page's row goes after the header item, not inside it
- Reviews at the bottom of details pages (Trakt, TMDB, AniList)
- Default maximum bitrate 5 Mbps

## v1.1.2-126 (2026-11-29)
- Failover: the backup sign-in through Quick Connect, approved by Scuffed
- Failover to the backup server (jellybean) and back
- From upstream Wholphin:
  - Fix playlist play all button (#2299)
  - Show collections that contain the current item (#2282)
  - Show tv seasons in collections (#2272)
  - Give the played-percent bar a track and the watched badge colour (#2089)
  - Prefer hardware video decoders when computing max resolution (#2024)
  - Remove AFTKRT from Known Defects after successful testing (#2106)
  - Fix missing background on user interface language dialog (#2253)
  - Show favorite tv seasons (#2245)
  - Only report AV1 support for hardware decoders (#2200)
  - Fix remembered subtitles not applied on next episode (#2229)
  - Require Android 7 or newer (#2197)
  - Update Jellyfin SDK for Jellyfin 12 (#2170)

## v1.1.1-110 (2026-11-23)
- Hold Back for about a second to go Home and reload it

## v1.1.1-109 (2026-11-21)
- Subtitles: a [Forced] tag or forced flag counts for the avoided "forced"

## v1.1.1-108 (2026-11-20)
- Details: the ratings line uses the full width instead of wrapping
- Player: picking a type in Settings > Skipping opens its choices
- Details: the ratings line wraps instead of running off the edge

## v1.1.1-105 (2026-11-20)
- Player: per-show skip choices in Settings > Skipping
- Ratings display: Metacritic, Metacritic users, Letterboxd, Trakt

## v1.1.1-103 (2026-11-19)
- Logs: crash reports and sent logs fit the server's limit; failures say so
- Library: fix the crash when choosing the Rating sort

## v1.1.1-101 (2026-11-19)
- Library: sort by any rating (IMDb, RT, MAL, ...) from the GooseFlix plugin

## v1.1.1-100 (2026-11-17)
- Playback: preload the next episode, segments on the progress bar, skips to the end
- Personal rows: mood rows show just the mood's name

## v1.1.1-98 (2026-11-17)
- Home: corner spinner goes once the top rows are in; six rows at a time

## v1.1.1-97 (2026-11-16)
- Home: save added rows where the layout came from
- Personal rows: one card per title

## v1.1.1-95 (2026-11-16)
- Home: "Don't recommend", movie and show Because you watched, six moods, 30 requests

## v1.1.1-94 (2026-11-15)
- Home: Recordings and Video Games stay below the personal rows
- My requests: backdrop and overview for the focused card
- Games: don't crash controller detection before Android 10
- Home: fix personal rows crashing the home load on Android 11
- My requests: read Scuffed's one-call endpoint, with download progress
- My requests: long-press to remove; new requests show at once; one round

## v1.1.1-88 (2026-11-15)
- Home: fetch the library list once per load; time home loads
- Home: My requests above the seasonal row; cached for 10 minutes
- Home: My requests row (the user's own Seerr requests)
- Home: personal rows from the GooseFlix server plugin (hidden without it)
- Home: hide a Recently added row while its library is away
- Subtitle keywords apply whatever the audio language
- Subtitle keywords also apply to a series' remembered track choice
- Fix style
- Translated using Weblate (Polish)
- Translated using Weblate (French)
- Translated using Weblate (Estonian)
- Translated using Weblate (Turkish)
- Translated using Weblate (Portuguese)
- Translated using Weblate (German)
- Translated using Weblate (Chinese (Traditional Han script))
- Translated using Weblate (Italian)
- Translated using Weblate (Russian)
- Translated using Weblate (Hungarian)
- Translated using Weblate (Swedish)
- Added translation using Weblate (Japanese)
- Translated using Weblate (Hebrew)
- Translated using Weblate (Spanish)
- Translated using Weblate (Serbian)
- Translated using Weblate (Indonesian)
- Translated using Weblate (Slovak)
- From upstream Wholphin:
  - Fix adding Seerr server if plugin is not installed (#2179)
  - Minor bug fix (#2167)
  - Fix HDHomeRun Live TV direct playback by including the live stream ID (#2163)

## v1.0.9-109 (2026-11-01)
- Player menu opens on Skip during an intro
- Nav drawer: Live TV first, ahead of Favorites and Discover
- Nav drawer settings: Reset to default order; no save without a change
- Nav drawer: Video Games below the libraries
- Recently Added: new seasons show as their show; MDBList lookups expire
- From upstream Wholphin:
  - Update dependencies (#2157)
  - Allow play/pause from untrusted media controllers (#2145)
  - Can Select Artist or Album Artist to be displayed on Music > Artists Page (#2127)
  - Request audio focus for video playback so background music pauses (#2151)
  - Fixes to `v1.0.9` (#2072)
  - Change max bitrate during playback (#2097)
  - Convert Dolby Vision profile 7 to 8.1 on devices without a profile 7 decoder (#2017)
  - Add detected HDR info to debug page (#2140)
  - Auto-configure Discover from Wholphin server plugin (#2134)
  - Show album artist under album name on album cards (#2117)
  - Fix: VLC doesn't restart playback from the beginning as expected (#2050)
  - Add Fire OS voice command permission for MediaSession (#2076)
  - Update playlist details to match library grid (#2113)
  - Show warning for future unsupported server version (#2115)
  - Rename music "Top Rated Unwatched" row to "Top Rated" (#2118)
  - Update Gradle to v9.8.2 (#2103)
  - Update serialization to v1.12.0 (#2104)
  - Update Github Actions (#2083)
  - Add support for server plugin (#1384)
  - Better handling for Seerr request permissions & minor discover UI tweaks (#2084)
  - Fix experimental settings for AC3 surround sound (#2101)
  - Include image tags in item image URLs (#2031)
  - Improve track persistence for series & episodes (#1802)
  - Inherit parent view options and sort for sub-folders (#2045)
  - New user preference to force enable or disable common HDR and Dolby Vision formats (#1644)
  - Updates to session restoration (#1905)
  - Update Gradle to v9.8.1 (#1818)
  - Update dependency org.openapi.generator to v7.26.0 (#2058)
  - Update actions/upload-artifact digest to cf430e0 (#2056)
  - Update Kotlin to v2.4.21 (#2057)

## v1.0.9-68 (2026-10-28)
- Home page: show it once the top row loads, fill the rest in as they finish
- Ratings: show MDBList on the home header, and the server's when MDBList has none
- Guide: up/down moves the highlight on the same press as the header

## v1.0.9-63 (2026-10-14)
- First build from the gooseflix branch
