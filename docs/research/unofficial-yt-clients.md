# Unofficial YouTube clients — landscape, data routes, licensing, and a route for eytb

**Status.** Research note. No application code was written and nothing was wired in.
**Checked:** 2026-12-12 (UTC). All repo stats come from the GitHub REST API on that date; all
source quotes come from shallow clones under `references/` (commit pinned per section) or from
`raw.githubusercontent.com` at `master`/`main` on that date.
**Decision this feeds:** which extraction route eytb builds on, and what licence eytb itself must carry.

**Interpretation used.** "Parent-controlled unofficial YouTube client": a child device runs a client
that can only reach channels/titles the parent allowed, cannot search freely, and stops after a
daily budget. Everything below is judged against *that* product, not against a general-purpose
YouTube front-end.

---

## TL;DR

1. **The only extraction stack with real engineering depth today is InnerTube reverse engineering
   plus proof-of-origin (PO) tokens.** NewPipeExtractor (GPL-3.0-or-later, 102 contributors,
   109 commits in the last 90 days, commit `f2db882`, 2026-12-10) uses the `WEB` client for
   metadata and the `VISIONOS` client for streams (`ClientsConstants.java:15-40`), deobfuscates
   signature/`n` params by running YouTube's player JS in Rhino
   (`extractor/build.gradle.kts:89`, `YoutubeJavaScriptPlayerManager.java:19-25`), and leaves PO-token
   generation to a pluggable interface (`PoTokenProvider.java`).
2. **The self-hosted backend route has degraded badly in 2026.** I probed every Piped API instance
   in the project's own list: **2 of 15** served streams. Invidious's official instance list is down
   to **10 entries, 4 clearnet**; of those 4, three return 403 and the fourth flaps
   `{"error":"Companion is starting..."}` between 200 and 500. Invidious can no longer extract
   streams by itself: its only `player()` implementation proxies to **Invidious Companion**
   (`src/invidious/yt_backend/youtube_api.cr:460-472`), a separate TypeScript service built on
   youtubei.js. Raw probe log: `references/_scratch/2026-12-12-instance-probe.txt`.
3. **Licensing is decidable, and one project decides it.** NewPipeExtractor is
   GPL-3.0-or-later; linking it makes eytb a combined work that must be GPL-3.0-or-later
   (FSF FAQ `#GPLInProprietarySystem`: "You cannot incorporate GPL-covered software in a
   proprietary system"). That forecloses a closed/commercial eytb *only while the extractor is in
   the binary*. AGPL (Piped, Invidious, FreeTube, Clipious, Materialious, Yattee) only binds us if
   we *run a modified version as a network service* (§13).
4. **The official Data API route is ToS-clean but product-incompatible.** Its Developer Policies
   forbid background playback, audio-only, offline copies and player modification
   (`developer-policies` §III.E "Audiovisual Content", §III.I), and `videos.list` returns no playable
   URLs at all — playback must be the embedded player. The API terms also say plainly:
   "You must not reverse engineer undocumented YouTube API services", which is the whole third-party
   ecosystem in one sentence. Quota is *not* the blocker for one family (10,000 units/day
   with `videos.list`/`playlistItems.list` at 1 unit; `search.list` has its own 100-calls/day
   bucket) — the banned features are.
5. **Recommendation: (a) a NewPipeExtractor-based native Android client, GPL-3.0-or-later, shipped
   outside Google Play**, with the parental policy as our own thin layer over extractor primitives
   (`StreamInfoItem.isShortFormContent`, `uploaderUrl`, `ContentAvailability`,
   `AgeRestrictedContentException`), and an extraction seam so a future commercial variant can move
   to a self-hosted, permissively-licensed extractor service. The largest risk is not legal: it is
   extraction breakage plus the fact that no YouTube-scraping client can ship on Play
   (`play.google.com/...?id=org.schabi.newpipe` → HTTP 404, checked 2026-12-12).

---

## Comparison table

Health columns: **last commit** = last commit on default branch; **90d** = commits on default branch
since 2026-09-13; **contributors** = GitHub contributor count *including anonymous commits*
(`?anon=1`), so it is a bus-factor proxy, not an authorship claim.

| Project | Kind | Language | Licence (SPDX) | Data route | Health (last commit / 90d / contributors / latest release) | What we'd borrow | Reusable code? |
|---|---|---|---|---|---|---|---|
| **NewPipeExtractor** | extraction library | Java 21 (`extractor/build.gradle.kts:61`) | `GPL-3.0-or-later` (headers say "or later"; GitHub says `GPL-3.0`) | InnerTube `youtubei/v1/*` (`WEB` for metadata, `VISIONOS` id 101 for streams), Rhino-run player JS for `sig`/`n`, optional PO token | 2026-12-10 / 109 / 102 / v0.27.1 (2026-11-10) | the whole extraction concern; `PoTokenProvider` seam; DASH manifest synthesis; `sp` search filters; `isShortFormContent` | **Only** in a GPL-3.0-or-later combined work |
| **NewPipe** | Android client | Kotlin/Java | `GPL-3.0-or-later` | via NewPipeExtractor | 2026-12-07 / 180 / 1,063 / v0.29.3 (2026-11-10) | foreground `PlayerService` + `MediaSessionCompat`; audio-only mode; offline muxers (`Mp4FromDashWriter`); local subscriptions & history | Only in a GPL work (same licence, so yes) |
| **LibreTube** | Android client | Kotlin | `GPL-3.0` | **Piped API** + its own NewPipeExtractor fork for local feed (`libre-tube/LibreTube gradle/libs.versions.toml:14`), Media3 1.9.2 | 2026-11-28 / 196 / 647 / v32.1 (2026-08-20) | Media3 integration, SponsorBlock client, PO-token generator on top of `PoTokenProvider` | Only in a GPL work |
| **SkyTube** | Android client | Kotlin | `GPL-3.0` | own NewPipeExtractor fork (`io.github.skytubeteam:extractor:2026-12-06`) | 2026-12-06 / 127 / 296 / v3.006 (2026-12-03) | older, simpler UI; useful as a second data point on extractor pain | Only in a GPL work |
| **Piped (frontend)** | web UI | Vue/TS | `AGPL-3.0` | talks to Piped-Backend | 2026-12-01 (bot) / 12 / 341 / no GitHub releases | API shape, instance-switching model | Only in an AGPL work |
| **Piped-Backend** | API server | Java 21 (ActiveJ, `build.gradle:64`) | `AGPL-3.0` (repo LICENSE; **no per-file headers**) | **NewPipeExtractor fork** (`build.gradle:19`) | **2026-05-29 / 0 / 21 / no releases** — dormant ~6.5 months | the single-choke-point filtering idea | Only in an AGPL work, source must be offered to network users |
| **Clipious** | Android client | Kotlin | `AGPL-3.0` | Invidious API | **archived**, 2025-09-13 / 0 / 117 / 1.22.15 (2025-09-13) | negative evidence: Invidious-client class is dead | Only in an AGPL work |
| **Invidious** | server | Crystal | `AGPL-3.0-or-later` (per source headers) | InnerTube `browse`/`next`/`search`; **streams only via Companion** | 2026-12-12 / 95 / 356 / v2.20261114.0 | `/api/v1` JSON contract; proxy/companion split; region & filter params | Only in an AGPL work |
| **invidious-companion** | extraction sidecar | TypeScript (youtubei.js) | `AGPL-3.0` | InnerTube player + PO tokens | 2026-11-27 / — / 46 / `release-master` (2025-11-20) | the "Crystal for logic, Node for extraction" split | Only in an AGPL work |
| **Materialious** | web/desktop/mobile UI | Vue + Electron/Capacitor | `AGPL-3.0` | Invidious API | 2026-12-10 / 720 / 75 / 1.19.12 (2026-12-10) | descendent of Clipious; shows the same backend dependency | Only in an AGPL work |
| **FreeTube** | desktop app | Electron + Vue | `AGPL-3.0-or-later` | **youtubei.js** + `bgutils-js` (BotGuard) + Shaka | 2026-12-11 / 560 / 853 / v0.26.1-beta (2026-12-11); no non-prerelease in last 40 releases | the most complete "app against InnerTube directly" feature set | Only in an AGPL work (its deps are MIT) |
| **Yattee** | iOS/tvOS/macOS | Swift | `AGPL-3.0` | Invidious + Piped + own | commits 2026-10-31 (build 278), but last GitHub release **v1.5.1 (2024-01-28)** | Swift/iOS is out of scope for eytb | Only in an AGPL work |
| **youtubei.js** | library | TypeScript | **`MIT`** | InnerTube; n/sig deciphering via AST analysis, no JS engine | 2026-11-18 / 72 / 84 / v18.3.0 (2026-10-23) | `Player.ts` decipher technique; `Session.po_token`; client matrix | **Yes, freely** |
| **yt-dlp** | extractor (CLI/library) | Python | **`Unlicense`** (repo/pip) — **PyInstaller builds are GPLv3+** (`README.md:141-149`) | InnerTube with a *client matrix* (`tv_samsung,visionos` default), PO-token policy, SABR handling | 2026-12-12 / 139 / 1,770 / 2026.12.06 | the empirical map of which clients still work; `gvs_pot_required()` policy logic | Yes (source). Do not ship its binaries in a closed app |
| **SponsorBlock** (ext/server) | client + API | TS / Rust | ext `GPL-3.0`, server `AGPL-3.0`; **data+API `CC BY-NC-SA 4.0`** | HTTP API | ext 2026-12-09, server 2026-12-11 | segment lookup by `videoID[0:4]`; category-based skipping | API yes (attribution); **data is non-commercial** |

---

## 1. Landscape and data routes

### 1.1 Native Android

**NewPipe** is the reference implementation and the only one whose extraction is first-party.
Route: InnerTube only. `YoutubeParsingHelper.java:94` defines
`YOUTUBEI_V1_URL = "https://www.youtube.com/youtubei/v1/"`, `:100` the non-web variant
`youtubei.googleapis.com`. Its client constants are the entire strategy in 20 lines:

```java
// references/newpipeextractor/.../youtube/ClientsConstants.java:15-21
static final String WEB_CLIENT_ID = "1";
static final String WEB_CLIENT_NAME = "WEB";
static final String WEB_HARDCODED_CLIENT_VERSION = "2.20260805.01.00";
// :37-40
static final String VISIONOS_CLIENT_ID = "101";
static final String VISIONOS_CLIENT_NAME = "VISIONOS";
static final String VISIONOS_CLIENT_VERSION = "1.04";
```

`YoutubeStreamExtractor` fetches **streams** through the visionOS client
(`fetchVisionOsClient`, `YoutubeStreamExtractor.java:929`) and **metadata/thumbnails** through the
`WEB` client (`fetchWebClientMetadataAndSetThumbnails`, `:949`), explicitly tolerating WEB failure
because "it is not compulsory to play contents" (`:975-978`). Signature and throttling-parameter
deobfuscation still exists for HTML5 clients and runs YouTube's own player JS inside Mozilla Rhino
(`extractor/build.gradle.kts:89-90`; `YoutubeJavaScriptPlayerManager.java:19-25`).
PO tokens are **not** implemented in the extractor at all — they are an interface
(`PoTokenProvider.java:9-20`) that the app fills in: NewPipe runs BotGuard in an offline `WebView`
(`app/src/main/java/org/schabi/newpipe/util/potoken/PoTokenWebView.kt:42,72-79`), LibreTube
implements the same interface from Kotlin
(`app/src/main/java/com/github/libretube/api/poToken/PoTokenGenerator.kt`).

That architecture is the honest answer to "how brittle is it": a *hard-coded client identity* plus
*a JS engine* plus *a WebView attestation*, re-verified every few months.

**LibreTube** is a hybrid: the UI and most requests go to a Piped API instance, but it also embeds a
NewPipeExtractor fork for local feed loading and for its PO-token generator
(`libre-tube/LibreTube gradle/libs.versions.toml:14`, `LocalFeedRepository.kt`, `PoTokenGenerator.kt`). Practical
implication: LibreTube inherits *both* failure modes — Piped instance death and extractor breakage.

**SkyTube** is the oldest surviving Android client, now on its own extractor fork
(`io.github.skytubeteam:extractor:2026-12-06`, `SkyTubeTeam/SkyTube app/build.gradle:212`). Useful mainly as a second
data point: same route, same class of bugs, smaller team.

Other names surfaced by search but not investigated in depth (note the ecosystem churn, and that
several are InnerTune/Metrolist forks of unclear provenance): `Flow`, `LastWave`, `newtube`,
`Litube`, `tubhaus`, `playlet` (Roku), `InnerTune` (YouTube Music). Star counts here are inflated by
recency, not by longevity — `detoxdroid`-style one-off repos appear and vanish.

### 1.2 Backend/frontend splits

**Piped.** `Piped-Backend` is Java on ActiveJ and — critically — does **not** write its own
extractor; it depends on a personal fork of NewPipeExtractor:

```gradle
// references/piped-backend/build.gradle:19
implementation 'com.github.FireMasterK:NewPipeExtractor:c83884eb5d2e9f077348acec3a2d9e9dc920ae91'
```

Health is the story: **last commit 2026-05-29, zero commits since 2026-09-13** (checked
2026-12-12), 21 contributors, no GitHub releases. The frontend has 12 commits in 90 days, all bot
dependency bumps on 2026-12-01. Probing the project's own instance list for
`/streams/dQw4w9WgXcQ` gave **2/15** working (private.coffee, ducks.party); 3 hosts no longer
resolve in DNS, 2 return Cloudflare 525, 1 returns 410 Gone, the rest 502/timeout
(`references/_scratch/2026-12-12-instance-probe.txt`). One long-time host now serves the literal
body `Piped has shutdown` at its instances page (fetched 2026-12-12).

**Invidious.** Crystal, and structurally different: it does its own InnerTube `browse`/`next`/
`search`/`get_transcript` calls (`src/invidious/yt_backend/youtube_api.cr:344-560`) but **cannot
produce stream URLs** any more. The only definition of `player()` in the tree proxies to Companion
and returns `nil` when none is configured:

```crystal
# references/invidious/src/invidious/yt_backend/youtube_api.cr:460-472
def player(video_id : String)
  data = { "videoId" => video_id }
  if CONFIG.invidious_companion.present?
    return self._post_invidious_companion("/youtubei/v1/player", data)
  else
    return
  end
end
```

It also carries the same defensive check NewPipe added in 2022 — YouTube swapping in a different
player response — and cites NewPipe's issue in the comment:

```crystal
# references/invidious/src/invidious/videos/parser.cr:145-152
if id != response.dig?("videoDetails", "videoId")
  # YouTube may return a different video player response than expected.
  # See: https://github.com/TeamNewPipe/NewPipe/issues/8713
  raise InfoException.new("The video returned by YouTube isn't the requested one. ...")
```

`invidious-companion` is TypeScript, "based on youtube.js" (repo description), AGPL-3.0. So the
surviving Invidious architecture is exactly the one this project has to consider: **web framework in
one language, stream extraction delegated to a youtubei.js service.** And it is not stable: the one
working clearnet instance in my sample alternated 200/500 within three minutes, 500 body
`{"error":"Companion is starting. Please switch backends, or try again"}`.

Public-instance supply is the hard number: `api.invidious.io/instances.json` (2026-12-12) returns
**10 entries — 4 clearnet, 2 Yggdrasil, 2 I2P, 2 Tor**. Of the 4 clearnet, 3 answered 403
(`Endpoint disabled`, `{"error":"access_denied"}`, Cloudflare 403). Compare with the dozens of
public instances Invidious had in 2023 — the network has collapsed, not shrunk.

**Clipious** (Kotlin, Invidious client) is **archived** (`archived: true`, last commit 2025-09-13),
which is the strongest available signal that "Android client against a public Invidious" is no
longer a viable product shape. **Materialious** survives as the AGPL successor with a web/Electron/
Capacitor shell and the same backend dependency.

### 1.3 Desktop/other

**FreeTube** (Electron/Vue, AGPL-3.0-or-later) is the most feature-complete "app talks InnerTube
directly" implementation, and its dependency list is the recipe:

```
youtubei.js, bgutils-js, googlevideo, shaka-player, @seald-io/nedb
```
(`package.json`, checked 2026-12-12). `bgutils-js` (MIT) is the BotGuard/PO-token generator;
`googlevideo` handles signed URL assembly. Note its release channel: the newest 40 releases are all
prereleases, latest `v0.26.1-beta` (2026-12-11), and `/releases/latest` 404s — FreeTube now ships
betas continuously.

**Yattee** (Swift, iOS/tvOS/macOS) is interesting only as a cautionary case: 267 commits in 90 days
but the last GitHub *release* is v1.5.1 from 2024-01-28; distribution moved to an AltStore source
(build 278, 2026-10-31). Commit activity is not availability.

### 1.4 Extraction and transport libraries (the part that actually matters)

**NewPipeExtractor** — InnerTube + Rhino + optional PO tokens, as quoted above. Two more design
decisions worth stealing:

* **DASH manifests are synthesised, not downloaded.** YouTube hands you per-format URLs with
  `SegmentBase`-ish metadata, not an MPD. The extractor builds one:
  `dashmanifestcreators/YoutubeProgressiveDashManifestCreator.java` (plus `YoutubeOtfDashManifestCreator`
  for live/DVR), with a `ManifestCreatorCache`. Any Media3/ExoPlayer UI needs this.
* **Search restriction is a YouTube parameter, not post-filtering.**
  `YoutubeSearchQueryHandlerFactory.java:44-52` maps `videos` → `sp=EgIQAfABAQ%3D%3D` and `all` →
  `sp=8AEB`, sent as `params` on `/search` (`YoutubeSearchExtractor.java:94-101`). `type=video`
  already removes Shorts and channels at the source.

**youtubei.js** — MIT, and the only mature library in this space that is *permissive*. Two things
matter:

```ts
// references/youtubei-js/src/core/Player.ts:36
* Represents YouTube's player script. This is required to decipher signatures.
// :91-113  builds a matcher for the "nsig" function and extracts it via AST analysis
const nsigFunctionName = 'nsigFunction';
...
if (!result.exported.includes(nsigFunctionName)) {
  Log.warn(TAG, 'Failed to extract n/sig decipher function.');
}
```

It does **not** embed a JS engine: it parses YouTube's player JS with `meriyah`, extracts the
`nsig` function as an AST, and interprets it (`src/utils/javascript/`). That is a genuinely better
technique than shipping Rhino, if you are writing your own extractor. It also models attestation
explicitly — `Session.po_token`: "an attestation token generated by BotGuard/DroidGuard"
(`src/core/Session.ts:213-215`) — and leaves generation to the app (`bgutils-js` in FreeTube).

**yt-dlp** — Unlicense for the repo, but its published binaries are GPLv3+ because PyInstaller
bundles GPL code (`README.md:141-149`). Its value for us is as **the empirical map of the current
surfaces**:

* Client matrix, default `tv_samsung,visionos`, with 15 clients available (`README.md:1867`).
* It has a *policy engine* for PO tokens, not just a flag: `GVS_PO_TOKEN_POLICY`,
  `gvs_pot_required(pot_policy, is_premium_subscriber, player_token_provided)`, and a `pot` query
  parameter appended to the googlevideo URL (`yt_dlp/extractor/youtube/_video.py:3604-3672`).
* It detects being pushed onto SABR (server-side adaptive bitrate) streams:
  `'YouTube is forcing SABR streaming for this client'` and
  `'YouTube may have enabled the SABR-only streaming experiment'` (`_video.py:3634-3639`).

**SponsorBlock** — outside the video stack but relevant: the player asks
`sponsor.ajay.app/api/skipSegments/<videoID[0:4]>` and filters by `videoID`. Client extension is
GPL-3.0, server AGPL-3.0, but **the API and database are licensed CC BY-NC-SA 4.0**
(SponsorBlock wiki, "Database and API License", fetched 2026-12-12). LibreTube integrates it
(`SponsorBlockSettings.kt`); NewPipe deliberately does not (no `SponsorBlock` reference in the
cloned tree).

### 1.5 What breaks, how often — dated evidence

| Date | Event | Evidence |
|---|---|---|
| 2020-10-23 | RIAA DMCA notice against youtube-dl; GitHub removes the repo | `github/dmca/2020/10/2020-10-23-RIAA.md` |
| 2020-11-16 | GitHub reinstates it | `github/dmca/2020/11/2020-11-16-RIAA-reversal.md`; GitHub blog "youtube-dl is back" |
| 2022-03-13 | YouTube Vanced shuts down after legal pressure from Google (cease-and-desist, not DMCA) | The Verge / 9to5Google, 2022-03-13; Wikipedia "YouTube Vanced" |
| 2022-07-31 | YouTube starts returning a *different* player response for third-party clients ("The following content is not available on this app") | NewPipe issue #8713 (closed, 16 comments) |
| 2025-02-26 | `web` client restricted to SABR-only formats | yt-dlp issue #12482, still **open**, 44 comments |
| 2026-05-29 | Last real commit in Piped-Backend | GitHub API, default branch |
| 2026-09-14 | PO-token enforcement observed on the VISIONOS client → 403s mid-playback | NewPipe issue #13824, **open**, 14 comments |
| 2026-11-16 | Instance-level 403 waves ("all invidious instances i tried were blocked for several minutes") | Invidious issue #6155 (closed) |
| 2026-11-25 | Invidious SABR follow-up, incl. adopting a browser-extension relay (`LuanRT/ytc-bridge`) for PO tokens | Invidious issue #6179, **open** |
| 2026-12-12 | 2/15 Piped APIs and 1/4 Invidious APIs served streams in my probe | `references/_scratch/2026-12-12-instance-probe.txt` |

Cadence as a proxy for "how much churn per month": yt-dlp shipped 7 releases between 2026-03-17 and
2026-12-06 (roughly every 5–6 weeks, with bursts); NewPipe shipped 6 between 2026-05-23 and
2026-11-10 (~monthly). Both projects are essentially *release trains against YouTube changes*, not
feature projects.

### 1.6 Client-side patterns worth copying (for an Android-ish app)

| Concern | What the good clients do | Citation |
|---|---|---|
| Playback | NewPipe: bundled ExoPlayer 2.19.1 (NewPipe `gradle/libs.versions.toml:27`, local clone). LibreTube: **Media3 1.9.2** (LibreTube `gradle/libs.versions.toml:26`) — prefer Media3 for a new app | as cited |
| DASH vs progressive | Synthesise an MPD from per-format URLs; cache it. Progressive (itag 18 and friends) as the low-effort fallback | `dashmanifestcreators/*`, `ManifestCreatorCache` |
| Audio-only / background | Foreground service + `MediaSessionCompat` (`player/PlayerService.java:98`), started via `startForegroundService` from the detail screen (`VideoDetailFragment.java:1196`) | NewPipe |
| Offline | Download the video+audio streams separately and mux locally: `app/.../streams/Mp4FromDashWriter.java`, `WebMWriter.java`, driven by `us.shandian.giga.get.DownloadMission` | NewPipe |
| SponsorBlock | Query `/api/skipSegments/<hash prefix>`, filter by category, seek in `onPositionDiscontinuity`/tick | LibreTube `SponsorBlockSettings.kt`; API docs |
| Subscriptions **without Google login** | Entirely local: `local/subscription/SubscriptionManager.kt` + `SubscriptionImportWorker`, importing the app's own `.json` export, channel URLs, or a **Google Takeout** `subscriptions.csv`/`.zip` (`app/src/main/res/values/strings.xml:525-539`) — i.e. the *parent* exports once, the child never logs in | NewPipe |
| Watch history | Local table + retention policy: `local/history/HistoryRecordManager.kt` | NewPipe |
| PO token | Optional, pluggable, computed in a network-disabled `WebView` running `po_token.html` | `PoTokenWebView.kt:42,72-79` |

The `WebView` detail is worth internalising: `webViewSettings.blockNetworkLoads = true` — BotGuard
runs offline against a bundled HTML payload. That is what makes in-app attestation tolerable
privacy-wise; it is also why an Android app (which has a WebView) has an easier time than a
pure-JVM backend.

### 1.7 Where a parental filter can actually hook in

All of the following are real fields/paths in the cloned code, not aspirations:

1. **Channel allowlist at item level.** Every list result is a `StreamInfoItem` carrying
   `uploaderUrl` / `uploaderName` (`StreamInfoItem.java:37,45`) — allowlist on the *channel id*
   (`UC…`) parsed from `uploaderUrl`, never on display name.
2. **Shorts blocking.** `StreamInfoItem` has `shortFormContent` (`StreamInfoItem.java:49`) and the
   extractor sets it per item type (`YoutubeReelInfoItemExtractor.java:88`,
   `YoutubeShortsLockupInfoItemExtractor.java:132`, `YoutubeStreamInfoItemExtractor.java:434`).
   Additionally, restricting search to `type=video` (`sp=EgIQAfABAQ%3D%3D`) removes the Shorts shelf
   at the source.
3. **Recommendations.** `getRelatedItems()` (`YoutubeStreamExtractor.java:756`) is just another
   item list → same allowlist predicate. Cheapest policy: **do not show recommendations at all**;
   show only the allowlisted channel's own uploads (`YoutubeChannelTabExtractor`).
4. **Restricted / sign-in-required content.** The extractor classifies it for us:
   `AgeRestrictedContentException` ("This age-restricted video cannot be watched anonymously",
   `YoutubeStreamExtractor.java:879-884`), `PaidContentException` (members/payment, `:903-912`),
   `GeographicRestrictionException`, `AccountTerminatedException`, and
   `ContentAvailability.{MEMBERSHIP,…}` (`ContentAvailability.java`). For a child app these are
   *features*: map every one of them to "not allowed" instead of trying to work around them.
5. **Comments.** Never requested (`getComments()` is a separate call). Hiding comments costs nothing
   because we simply do not call it.
6. **Daily time budget.** Not extractor business: a foreground `PlayerService` is the natural place
   to accumulate watched seconds and to stop playback; `PlayerService` already owns the session
   lifecycle, so a budget check there cannot be bypassed by the UI.

**Does a self-hosted Piped/Invidious backend make filtering easier?** On paper yes — one choke point,
one place to patch, config lives with the parent, and the child client never sees a disallowed item.
In practice, the 2026 data argues against it: the backend you would self-host is the one with
**0 commits since 2026-05-29** (Piped-Backend) or the one that needs a **second service** for every
stream (Invidious + Companion), both subject to instance-level 403/PO-token waves. You would be
gaining a clean filtering seam and buying a distributed-systems problem plus a permanent sysadmin
job. Note also the licence consequence: a *modified* Piped/Invidious reachable by users over the
network triggers AGPL §13, so "patch the backend to filter" means **publishing your filter**.

---

## 2. Licence analysis

### 2.1 Where each project actually stands

| Project | SPDX | How I determined it | Note |
|---|---|---|---|
| NewPipeExtractor | `GPL-3.0-or-later` | file headers: "either version 3 of the License, or (at your option) any later version" (`ContentAvailability.java:1-22`); GitHub reports `GPL-3.0` | treat as **or-later**; that only helps us (GPLv3 text is the floor) |
| NewPipe | `GPL-3.0-or-later` | headers ("License: GPL-3.0+", `PlayerService.java:1-18`) | |
| LibreTube / SkyTube | `GPL-3.0` | repo `LICENSE`, GitHub API | |
| Piped / Piped-Backend | `AGPL-3.0` | `piped-backend/LICENSE`; Piped frontend repo licence | **no per-file headers in the backend at all** (`grep -rl "GNU Affero" src` → 0 hits), so only the repo-level LICENSE governs; no "or later" clause found |
| Invidious / Companion | `AGPL-3.0-or-later` | `src/invidious.cr:1-8` header | `LICENSE` itself is the plain AGPL text |
| Clipious / Materialious / Yattee | `AGPL-3.0` | GitHub API | |
| FreeTube | `AGPL-3.0-or-later` | `package.json` | |
| youtubei.js | `MIT` | `LICENSE`, `package.json` | no per-directory exception found |
| yt-dlp | `Unlicense`; **binaries GPLv3+** | `LICENSE`; `README.md:141-149` | the trap is the binary, not the source |
| SponsorBlock ext / server | `GPL-3.0` / `AGPL-3.0` | GitHub API | |
| SponsorBlock data + API | **`CC BY-NC-SA 4.0`** | SponsorBlock wiki, "Database and API License" | **non-commercial**; permission available on request |
| bgutils-js | `MIT` | GitHub API | PO-token generation, permissive |
| shaka-player | `Apache-2.0` | GitHub API | if we need a JS player |

**Source-available-but-not-OSI / ambiguous:** I found none among the projects above — every one is a
recognised OSI licence. The ambiguities that *do* exist:

* **Piped-Backend mixes licences in effect**: AGPL repo licence, AGPL frontend, but a GPL-3.0
  extractor linked in. That combination is legal *because* AGPL §13 paragraph 2 explicitly permits
  linking with GPLv3 code, and the result must be conveyed under AGPL. It is not a "Piped is
  partially GPL" situation.
* **yt-dlp is dual in practice** (Unlicense source / GPLv3+ PyInstaller artifact). If a component of
  ours ever bundles a yt-dlp binary, that component is GPLv3+.
* **SponsorBlock data is the only non-commercial item in the whole stack.** Everything else is
  copyleft-or-permissive; this one is an actual commercial-use blocker.

### 2.2 NewPipeExtractor is GPL-3.0 — what that does to eytb

Confirmed: GPL-3.0 (or-later). The consequence is not subtle and does not depend on whether we
"link" dynamically or statically:

> "You cannot incorporate GPL-covered software in a proprietary system. The goal of the GPL is to
> grant everyone the freedom to copy, redistribute, understand, and modify a program. If you could
> incorporate GPL-covered software into a nonfree system, it would have the effect of making the
> GPL-covered software nonfree too."
> — FSF GPL FAQ, `#GPLInProprietarySystem`

And on the boundary:

> "If the main program dynamically links plug-ins, and they make function calls to each other and
> share data structures, we believe they form a single combined program…"
> — FSF GPL FAQ, `#GPLPlugins`

Applied to eytb:

* **Android app + `implementation("com.github.TeamNewPipe:NewPipeExtractor")`** → one combined work.
  eytb must be distributed under GPL-3.0-or-later: full corresponding source, licence notices,
  no additional restrictions. On Android this is a non-issue technically — we are not a "User
  Product" in the anti-tivoization sense, and Google Play does not prohibit GPL apps. **A closed or
  commercially-licensed eytb that ships the extractor is not permitted, at all**, unless we obtain a
  separate licence from the copyright holders (TeamNewPipe has no such programme; several hundred
  contributors would have to agree).
* **What is *not* infected**: our own source files remain ours. Being GPL when shipped does not
  transfer copyright, so we may later reuse our own code in a differently-licensed product, as long
  as that product contains no GPL-derived code. This is the key to keeping optionality: **keep the
  parental policy engine free of any extractor type in its public surface.**
* **The "arms length" escape hatch** the FAQ describes (separate processes, plain data exchange) is
  exactly what a backend split is. A GPL extractor running as a *separate program* that our app
  talks to over a socket is a different legal posture than linking it. That is route (b)/(b′), and
  it is the only way to keep the client non-GPL while still using NewPipeExtractor.

### 2.3 Piped and Invidious are AGPL-3.0 — self-host vs link

The AGPL's network clause, verbatim:

> "if you modify the Program, your modified version must prominently offer all users interacting
> with it remotely through a computer network (if your version supports such interaction) an
> opportunity to receive the Corresponding Source of your version by providing access to the
> Corresponding Source from a network server at no charge…"
> — AGPL-3.0 §13 (https://www.gnu.org/licenses/agpl-3.0.txt, local copy
> `references/_scratch/agpl-3.0.txt:540-551`)

Precise consequences:

* **Self-host unmodified, call it over HTTP** → you are a *user*, not a distributor. No obligation to
  publish anything; the upstream project's source is already public. The client that talks to it is
  a separate program exchanging JSON over a network — not a derivative work (same reasoning as
  `#GPLInProprietarySystem`'s arms-length paragraph). **A closed-source eytb client can talk to an
  unmodified self-hosted Piped/Invidious.**
* **Self-host *modified* (e.g. our channel allowlist inside Piped), let users reach it over the
  network** → §13 triggers. We must offer the Corresponding Source of *our modified version* to
  those users, from a network server, at no charge. Not "publish on GitHub when we feel like it";
  offer it to the people interacting with the service. Our app-side code stays ours.
* **Link Piped/Invidious code into the eytb app** → AGPL-3.0 combined work, strictly worse than GPL:
  it is GPL plus a §13 duty that triggers the moment the program itself serves other users over a
  network. An on-device player app may never trigger §13, but we would be one feature ("let the
  other parent connect to my device") away from it. Do not do this.
* The AGPL text also contains the compatibility clause that legitimises Piped's construction:
  "you have permission to link or combine any covered work with a work licensed under version 3 of
  the GNU General Public License into a single combined work" (§13, paragraph 2,
  `references/_scratch/agpl-3.0.txt:553-556`).

So: **self-hosting buys us a permissive client at the price of publishing any server-side
customisation.** If our filtering is "configuration on top of an unmodified backend" (e.g. an
allowlist enforced by a tiny *separate* MIT proxy in front of it, which is our own code), we keep
even that.

### 2.4 The permissive alternatives

* **youtubei.js — MIT.** Link it, embed it, ship it in a closed app; keep the copyright notice.
  Caveat: it is a TypeScript library for Node/Deno/browsers. It is not directly usable from Kotlin;
  using it on Android means a JS runtime (J2V8/QuickJS) or a sidecar process — real work, and a
  second runtime to keep alive.
* **yt-dlp — Unlicense.** Public-domain dedication: no conditions at all on the source. Two
  practical caveats: (i) its binaries are GPLv3+ (see above), so the way to use it in a closed
  product is *pip-installed source on a server we control*, not a vendored executable; (ii) it is a
  CLI/extractor, not a streaming API — a client would talk to a thin service around it.
* **bgutils-js / shaka-player — MIT / Apache-2.0.** Fine to bundle; both are JavaScript, so they
  imply a WebView or JS engine on the client.

### 2.5 What this means in one line

**If eytb links NewPipeExtractor, eytb is GPL-3.0-or-later. If eytb talks to a separate
extraction service, eytb can be MIT/Apache, and the service is either AGPL (Piped/Invidious-derived,
publish modifications) or Unlicense (yt-dlp, publish nothing).** There is no route where eytb links
the best extractor *and* stays closed. That is the landmine.

---

## 3. Legal / ToS risk, plainly

Not legal advice; this is a reading of the published documents with dates.

### 3.1 The consumer ToS

YouTube's Terms of Service (fetched 2026-12-12) prohibit, verbatim:

> "access, reproduce, download, distribute, transmit, broadcast, display, sell, license, alter,
> modify or otherwise use any part of the Service or any Content except: (a) as expressly authorized
> by the Service; or (b) with prior written permission from YouTube and, if applicable, the
> respective rights holders"

> "circumvent, disable, fraudulently engage with, or otherwise interfere with any part of the Service
> (or attempt to do any of these things), including security-related features or features that
> (a) prevent or restrict the copying or other use of Content or (b) limit the use of the Service or
> Content"

> "access the Service using any automated means (such as robots, botnets or scrapers) except (a) in
> the case of public search engines, in accordance with YouTube's robots.txt file; or (b) with
> YouTube's prior written permission"

Every non-API client in this document is, straightforwardly, in breach of all three. The relevant
question is not "is it allowed" (it is not) but "what has actually happened to projects doing it".

### 3.2 What the API terms forbid

YouTube API Services Developer Policies (fetched 2026-12-12) contain a clause that settles the whole
debate about "which unofficial route is safer" — §III.D "Accessing YouTube API Services", subsection
"Undocumented Services":

> "You must not use undocumented APIs without express permission. You must access data from YouTube
> API services only according to the means stipulated in the authorized documentation… You must not
> reverse engineer undocumented YouTube API services or otherwise attempt to derive the underlying
> source code of these API services."

That is InnerTube, the `youtubei/v1` endpoints, the player JS, PO tokens — i.e. every route except
(d). It is a contract term, not a statute, but it is the term Google would point at.

On top of that, §III.I "Additional Prohibitions" forbids anything that is a substitute for YouTube:

> "use YouTube API Services to create, offer, or act as a substitute for, or substantially similar
> service to, any YouTube Applications. API Clients must not mimic or replicate YouTube's core user
> experiences by recreating features or process flows unless they add significant independent value…"

and, decisively for a *player* app, kills the features a parental client most wants (§III.I for the
player restrictions, §III.E "Audiovisual Content" for offline):

> "create, include, or promote features that play content, including audio or video components, from
> a background player, meaning a player that is not displayed in the page, tab, or screen that the
> user is viewing"
> "separate, isolate, or modify the audio or video components of any YouTube audiovisual content…"
> "modify, build upon, or block any portion or functionality of a YouTube player"
> "download, import, backup, cache, or store copies of YouTube audiovisual content without YouTube's
> prior written approval, make content available for offline playback"

Also relevant to a child-directed product, §III.J "Child-Directed API Clients" imposes explicit
obligations: COPPA/GDPR compliance, **notifying Google that the client is child-directed**, and no
personalised ads. That is a real, named compliance chore — and it means a parental app is *visible*
to Google by design if it uses the API.

### 3.3 Documented enforcement history

* **2020-10-23 — RIAA v. youtube-dl.** DMCA §1201 notice to GitHub, which removed the repository.
  Notice text: "In light of the above noted copyright infringements and anticircumvention
  violations, we ask that you immediately take down and disable access to the youtube-dl source code
  at all of its locations" (`github/dmca/2020/10/2020-10-23-RIAA.md`). Reversed 2020-11-16 after
  GitHub's review (`github/dmca/2020/11/2020-11-16-RIAA-reversal.md`; GitHub blog "youtube-dl is
  back").
* **2022-03-13 — YouTube Vanced.** Shut down after a cease-and-desist from Google over distributing
  pre-built patched application files (The Verge and 9to5Google, both 2022-03-13; Wikipedia summary).
  Note the shape: it was not the *client behaviour* that was attacked but *shipping modified
  binaries/APKs*.
* **2023–2026 — ReVanced/Morphe.** Several DMCA notices in `github/dmca` (`2023/09/2023-09-22-revanced`,
  `2024/04/2024-04-18-revanced-magisk-module`, `2026/03/2026-03-12-morpheapp`,
  `2026/05/2026-05-12-revanced`). Read them: these are **inter-developer licence disputes**
  ("ReVanced Manager is an Android application… licensed under GPLv3 and includes commits authored
  by [private]"), not Google enforcement. Useful mainly as a warning that the patcher ecosystem
  litigates itself.
* **No DMCA notice against NewPipe, NewPipeExtractor, Invidious, Piped or FreeTube** appears in
  `github/dmca` (searched by name, 2026-12-12). Their survival mechanism is boring and effective:
  **no binaries of YouTube's own client, no ads removed from a downloaded APK, no hosted service
  that Google must route around** — except Invidious/Piped, whose hosted instances got blocked at
  the network level (403 waves, issue #6155) rather than at law.
* **Distribution channels tell the same story.** NewPipe and LibreTube are on F-Droid (HTTP 200),
  and both return **404 on Google Play** for their canonical package ids (checked 2026-12-12).
  Whatever the formal reason, the practical fact is: a scrapes-YouTube client does not ship on Play.

### 3.4 The Data API in numbers (and why the numbers are not the problem)

From the official Quota Calculator (fetched 2026-12-12):

* Default allocation: **10,000 units/day combined**, plus **separate buckets of 100 `search.list`
  calls/day and 100 `videos.insert` calls/day**; quotas reset at midnight Pacific.
* Costs: `videos.list` 1, `playlistItems.list` 1, `channels.list` 1, `commentThreads.list` 1,
  `captions.download` 200, `search.list` 1 (but capped by its own 100/day bucket).

Single-family reality check: refresh 20 allowlisted channels via their uploads playlists = ~20 units;
batch `videos.list` (50 ids per call) = 1 unit each. ~25 units per full refresh → **~400 refreshes
per day**, and the child's own searches are capped at 100/day by the separate bucket. So for *one
family*, quota is comfortable.

The problem is not quota; it is that **the Data API returns no stream URLs** (`videos.list` response
contains `thumbnails`, `contentDetails`, `statistics`, `status`, `liveStreamingDetails` — no
googlevideo URLs; checked in the reference docs on 2026-12-12), so playback must go through the
embedded/IFrame player, and the policies above then forbid background playback, audio-only, offline
copies and any player modification. A parental app on the Data API is a WebView around the official
player: allowed, ad-carrying, foreground-only, online-only.

### 3.5 Risk ranking of the routes

| Route | ToS status | Shut-down risk | Durable? |
|---|---|---|---|
| Official Data API + embedded player | compliant (with §III.J child obligations) | **low** — but the product is crippled | yes, and it is the only "durable" one by Google's definition |
| NewPipeExtractor in our app | breach of ToS §"automated means"/"circumvent" | **medium**: no DMCA precedent against extractors, but Play distribution is closed and YouTube's technical countermeasures (PO tokens, SABR) can break playback any week | technically durable only while we keep up; legally it is a tolerated grey zone |
| Self-hosted Piped/Invidious | breach, plus you become the party running a service | **medium-high**: instance-level 403 waves are documented; you are a visible host | the underlying projects are in decline (Piped dormant; Invidious needs a second service) |
| Thin InnerTube client (youtubei.js-style) | breach | same as NewPipeExtractor, but with us owning the breakage | weakest: we inherit the arms race without the team |

*Inferred, flagged as inference:* Google's enforcement pattern since 2020 targets (i) redistribution
of modified YouTube binaries, (ii) large hosted proxies, and (iii) ad-blocking at scale — not small
open-source clients. That is an observation about enforcement, not a legal safe harbour.

---

## 4. What I cloned and read

`references/` is gitignored; nothing here is committed. Sizes are `du -sh`.

| Slug | Repo | Commit (depth 1) | Size | Why |
|---|---|---|---|---|
| `newpipeextractor` | TeamNewPipe/NewPipeExtractor | `f2db882` (2026-12-10) | 151 MB | the extraction stack we would actually depend on |
| `newpipe` | TeamNewPipe/NewPipe | `a3e8fde` (2026-12-07) | 52 MB | client patterns: player service, downloads, local subs/history, PO-token WebView |
| `youtubei-js` | LuanRT/YouTube.js | `77703fa` (2026-11-18) | 14 MB | the MIT reference for InnerTube + n/sig deciphering without a JS engine |
| `piped-backend` | TeamPiped/Piped-Backend | `6d0ad06` (2026-05-30) | 1.3 MB | AGPL backend shape; its NewPipeExtractor dependency |
| `invidious` | iv-org/invidious | `9169a97` (2026-12-11) | 11 MB | the Companion split; `/api/v1` contract |
| `_scratch/` | — | — | <1 MB | yt-dlp raw files inspected at `master`; instance probe script + log; corpus fetch artifacts |

yt-dlp was **not** cloned (65 MB and fully readable per-file): I read
`yt_dlp/extractor/youtube/_video.py`, `_base.py`, `README.md`, `LICENSE`, `version.py` from
`raw.githubusercontent.com/yt-dlp/yt-dlp/master` at version `2026.12.06`, saved under
`references/_scratch/ytdlp/` in the upstream layout so the line numbers in this document resolve.

Small excerpts quoted above are for evidence only. No file from any clone was copied into a
`docs/` or production path.

---

## 5. The four routes, scored

Scoring 1 (bad) – 5 (good), from eytb's perspective.

| Criterion | (a) NewPipeExtractor Android | (b) self-hosted Piped/Invidious + thin client | (c) thin youtubei.js-style client | (d) Data API |
|---|---|---|---|---|
| Licence freedom for eytb | 1 — app must be GPL-3.0-or-later | 4 — client can be MIT; **modified backend must publish** | 5 — MIT lib, our code anything | 5 |
| Extraction depth we inherit | 5 — 102 contributors, monthly releases, PO-token + visionOS + Rhino already solved | 2 — Piped dormant; Invidious needs Companion (2 services) | 2 — we re-implement the arms race | n/a — no streams at all |
| Engineering effort for us | 4 — plus we may legally reuse NewPipe's GPL player/download code | 2 — ops: two services, keys, updates, 403 waves | 1 — highest | 3 — trivial to fetch metadata, then you hit the wall |
| Fits parental filtering | 5 — allowlist/Shorts/age-gate primitives already exist | 5 — one choke point | 4 | 2 — filtered metadata, but playback is the official player |
| Distribution | 2 — sideload/F-Droid only (Play 404 for peers) | 2 — same, plus "why does my kid's app have a server?" | 2 | 4 — Play-shippable |
| Survives YouTube churn | 3 — we ride a maintained project | 1 — we ride a declining one | 1 | 5 — by definition |

### 5.1 Recommendation

**Take (a): a native Android client built on NewPipeExtractor, licensed GPL-3.0-or-later,
distributed as signed APKs / an F-Droid repo — not via Google Play.**

Why this and not the others:

* **It is the only route where the hardest problem is already solved by someone else.** Stream
  extraction in 2026 means: a client identity that YouTube still tolerates (visionOS), signature and
  `n`-param deobfuscation, and BotGuard PO tokens. NewPipeExtractor has all three behind a small
  surface, with 109 commits in 90 days and people who have been doing this since 2017. Route (c)
  asks us to re-derive that from YouTube's obfuscated JS; route (b) asks us to run a declining
  backend; route (d) cannot play video without embedding YouTube's own player.
* **The parental layer is small and already expressible.** Allowlist on `uploaderUrl`, drop
  `shortFormContent`, map `AgeRestrictedContentException`/`Membership`/`PaidContent` to "blocked",
  never call comments, and put the time budget in the player service. No extraction work needed.
* **GPL is an acceptable price *for this product*.** eytb is a family utility; there is no
  monetisation story that survives contact with YouTube's ToS anyway. Being GPL also *unlocks*
  reuse: with a GPL app we may legally lift NewPipe's `PlayerService`, its DASH muxers and its
  subscription/history plumbing instead of re-inventing them.
* **Keep the escape hatch.** Put the policy layer (allowlist evaluation, budget accounting, audit
  log) in a module whose public API exposes only our own types — no `org.schabi.newpipe` types. That
  module stays our copyright, so if licensing or breakage forces a move to (b′), we take it with us
  unchanged.

What would change my mind: (i) a hard commercial requirement → switch to a **thin MIT client + a
self-hosted extraction service around yt-dlp (Unlicense)**, not Piped/Invidious, because that is the
only combination with zero copyleft *and* an actively maintained extractor; (ii) NewPipeExtractor
going dark for a quarter, or ≥2 consecutive months of unfixed playback regressions → same fallback.

### 5.2 What we would *not* do

* Do not filter by display name — channel ids only.
* Do not attempt age-restricted bypass (that is the one thing every project has stopped doing, and it
  is the exact behaviour that draws DMCA §1201 arguments).
* Do not integrate SponsorBlock if eytb could ever be commercial (`CC BY-NC-SA 4.0` data).
* Do not build a public instance of anything. Instance operators are the ones who get 403s and
  letters.

---

## eytb için öneri

**Seçilen rota: (a) — NewPipeExtractor tabanlı yerel Android istemci, GPL-3.0-or-later, Play Store
dışında dağıtım.**

Gerekçe, üç cümlede: (1) 2026 sonunda zor olan tek şey çıkarım (extraction) ve bunu çözmüş tek
olgun yığın NewPipeExtractor — visionOS istemcisi, Rhino ile imza/`n` çözümü, `PoTokenProvider`
arayüzü ve ayda bir yayın temposu. (2) Ebeveyn denetimi katmanı bu yığının üstünde küçük kalıyor:
`uploaderUrl` ile kanal allowlist'i, `isShortFormContent` ile Shorts engeli, `AgeRestrictedContentException`
/ `ContentAvailability.MEMBERSHIP` / `PaidContentException` durumlarını "izin yok" olarak eşlemek,
yorumları hiç çağırmamak, günlük kotayı `PlayerService` içinde saymak. (3) Self-hosted Piped/Invidious
rotası teoride daha temiz bir filtre noktası veriyor ama pratikte çöküyor: Piped-Backend 2026-05-29'dan
beri tek commit bile almadı, 15 Piped API'sinden 2'si, 4 Invidious API'sinden 1'i (kesintili) yayın
akışı döndürdü (2026-12-12 ölçümü) ve Invidious artık akış için ikinci bir servise (Companion)
muhtaç.

**Lisans sonucu (net):** NewPipeExtractor'ı uygulamaya *link ettiğimiz* anda eytb tek bir birleşik
eser olur ve GPL-3.0-or-later altında dağıtılmak zorundadır — tam kaynak, lisans bildirimleri, ek
kısıt yok. Kapalı kaynak ya da ticari lisanslı bir eytb, extractor ikili dosyanın içinde olduğu
sürece **hukuken mümkün değil**. Kendi yazdığımız dosyaların telif hakkı bizde kalır; bu yüzden
ebeveyn politikası modülünü `org.schabi.newpipe` tiplerinden bağımsız tutarsak, ileride (b′) rotasına
(MIT istemci + Unlicense yt-dlp servisi) taşınabilir. Piped/Invidious'a *ağ üzerinden* bağlanmak
istemciyi GPL/AGPL bulaşığından korur; ama **değiştirilmiş** bir Piped/Invidious'u kullanıcıya
sunmak AGPL §13 gereği o değişikliğin kaynağını sunma yükümlülüğü doğurur — yani "sunucuda
filtreleyeyim" demek "filtremi yayınlayayım" demektir.

**En büyük risk:** hukuk değil, kırılganlık ve dağıtım. YouTube'un 2025–2026 hamleleri (SABR'a zorlama,
PO-token zorunluluğu, istemci bazlı 403 dalgaları) bir istemciyi haftalar içinde oynatamaz hale
getirebilir; ve bu tür bir uygulama Play Store'a çıkamaz (NewPipe ve LibreTube paket kimlikleri Play'de
404 dönüyor). Yani proje ayakta kalmak için *bakım temposuna* ve *APK/F-Droid dağıtımına* mahkûm.

**Açık kararlar (spec için):**
1. Dağıtım: sadece APK + F-Droid mi, yoksa yanına küçük bir güncelleme sunucusu mu? Play dışı olduğu
   için güncelleme kanalını baştan tasarlamak gerek.
2. Ticari niyet var mı? Varsa rota baştan (b′) olmalı; GPL'li (a) ile başlayıp sonra kapatmak
   mümkün değil.
3. Ebeveyn tarafı nerede çalışacak: cihaz üzerinde yerel yapılandırma mı (çocuk cihazda kilitli
   ayar dosyası), yoksa aile içi küçük bir sunucu mu? İkincisi filtreyi merkezîleştirir, ama
   "sunucu" yükünü de getirir.
4. Politika modeli: yalnızca kanal allowlist'i mi, yoksa video/oynatma listesi düzeyinde izin mi?
   Allowlist tek başına "kanalın her videosu" demektir — kanalın 10 yıllık arşivi çocuğa açılır.
5. Kota/ayar: günlük süre, saat aralığı, "tek seferde en fazla N video" — hangisi zorunlu, hangisi
   opsiyonel?
6. Reklam/SponsorBlock: reklam sorunu yok (extractor resmi oynatıcıyı hiç kullanmadığı için reklam
   isteği de hiç oluşmuyor); SponsorBlock eklenirse veri lisansı (CC BY-NC-SA 4.0) ticari kullanımı
   kapatır — bu karar ticari niyetle birlikte verilmeli.
7. Yaş/giriş gerektiren içerik: hepsini "izin yok" olarak sabitlemek (önerilen) mi, yoksa istisna
   mekanizması mı?
8. Dil/çoklu çocuk profili ve denetim kaydı (ebeveynin ne izlendiğini görmesi) — yerel mi, dışa
   aktarılabilir mi?

---

## Sources

Primary (fetched 2026-12-12 unless noted):

* S1 GitHub REST API: `repos/{owner}/{repo}` for all projects in the table (licence, stars,
  `pushed_at`, `archived`, `open_issues`); `commits?since=2026-09-13` for 90-day counts;
  `releases` for versions/dates; `contributors?per_page=1&anon=1` (Link header) for counts.
* S2 Clones: `references/newpipeextractor` @ `f2db882`, `references/newpipe` @ `a3e8fde`,
  `references/youtubei-js` @ `77703fa`, `references/piped-backend` @ `6d0ad06`,
  `references/invidious` @ `9169a97` (file paths and line numbers as quoted).
* S3 yt-dlp `master` @ 2026.12.06, saved locally under `references/_scratch/ytdlp/` with the
  upstream layout — `README.md:141-149,1867,1884`,
  `yt_dlp/extractor/youtube/_video.py:3604-3672`.
* S3b **Not cloned, read from `raw.githubusercontent.com`:** LibreTube (`gradle/libs.versions.toml`,
  `app/src/main/java/com/github/libretube/{api/poToken/PoTokenGenerator.kt,repo/LocalFeedRepository.kt,
  ui/preferences/SponsorBlockSettings.kt}`), SkyTube (`app/build.gradle`, `gradle` deps), FreeTube
  (`package.json`). These citations are upstream paths, not local files.
* S4 YouTube Terms of Service — https://www.youtube.com/t/terms (static text via
  `https://www.youtube.com/static?template=terms`).
* S5 YouTube API Services Developer Policies — https://developers.google.com/youtube/terms/developer-policies
  (§III.E audiovisual content, §III.G distribution, §III.I additional prohibitions, §III.J
  child-directed clients).
* S6 YouTube Data API Quota Calculator — https://developers.google.com/youtube/v3/determine_quota_cost
  (10,000 units/day; separate 100-call buckets for `search.list` and `videos.insert`).
* S7 YouTube Data API `videos` resource — https://developers.google.com/youtube/v3/docs/videos.
* S8 GNU AGPL-3.0 §13 — https://www.gnu.org/licenses/agpl-3.0.txt:540-556.
* S9 FSF GPL FAQ — https://www.gnu.org/licenses/gpl-faq.html#GPLInProprietarySystem and `#GPLPlugins`.
* S10 `github/dmca` — `2020/10/2020-10-23-RIAA.md`, `2020/11/2020-11-16-RIAA-reversal.md`,
  `2023/09/2023-09-22-revanced.md`, `2026/03/2026-03-12-morpheapp.md`,
  `2026/05/2026-05-12-revanced.md`.
* S11 Vanced shutdown: The Verge 2022-03-13
  (https://www.theverge.com/2022/3/13/22975890/youtube-vanced-app-discontinued-shutting-down-legal-reasons);
  9to5Google 2022-03-13 (https://9to5google.com/2022/03/13/youtube-vanced-shutting-down/).
* S12 Issues: NewPipe #8713 (2022-07-31), NewPipe #13824 (2026-09-14, open),
  Invidious #6155 (2026-11-16), Invidious #6179 (2026-11-25, open),
  yt-dlp #12482 (2025-02-26, open).
* S13 SponsorBlock database/API licence — https://github.com/ajayyy/SponsorBlock/wiki/Database-and-API-License
  ("CC BY-NC-SA 4.0"), and https://wiki.sponsor.ajay.app/w/API_Docs.
* S14 Instance lists: https://api.invidious.io/instances.json;
  https://raw.githubusercontent.com/TeamPiped/documentation/main/content/docs/public-instances/index.md.
* S15 Probe log produced for this note: `references/_scratch/2026-12-12-instance-probe.txt`
  (script `references/_scratch/probe.sh`).

## Method limits (read this before trusting a number)

1. **Contributor counts** come from `?anon=1`, which includes commits with no linked account. They
   overstate "bus factor" for projects with squash-merged PRs and understate it for projects whose
   maintainers commit as bots. Use them for order-of-magnitude only.
2. **Instance probing ran from one network (mobile, aarch64 Android/Termux).** Three Piped hosts did
   not resolve in DNS at all, which is host-side; but a `000`/timeout could in principle be local
   filtering. The three `STREAMS_OK`/`403` results are unambiguous server responses. The Invidious
   "flapping" observation (200 → 500 → 200 → 500 within minutes) is real but is one instance.
3. **`last commit` is the default branch's newest commit**, which for FreeTube is `development` and
   for NewPipe is `dev` — both are pre-release branches.
4. **FreeTube "no stable releases"** means: among the 40 most recent GitHub releases, none is marked
   non-prerelease, and `/releases/latest` returns 404. It does not mean no stable build exists
   elsewhere.
5. **I did not execute any extractor.** No `gradlew` run, no APK built, no live extraction test of
   NewPipeExtractor from this device. Every "it works / it doesn't" claim about extraction code is a
   claim about the code and the issue tracker, not about my own run. Building and running the
   extractor against a live video is the obvious next verification step.
6. **Legal statements are readings of published texts**, with the exact clause quoted, not legal
   advice. The one thing I would want a lawyer for is whether shipping a GPL extractor in an
   *app-store-distributed* Android app raises anything beyond GPL §6 (it should not — no "User
   Product" hardware lock).
