# Five Android YouTube clients, source-level: which one eytb forks

**Status.** Research note. No application code was written or wired in. `AGENTS.md`, `docs/agents/`
and the two prior research notes were read, not touched.
**Checked:** 2026-12-12 (UTC). Repo metrics from the GitHub REST API on that date; every structural
claim carries a `path:line` from a shallow clone under `references/` (commit pinned per project) or
a `gh api` response.
**Decision this feeds:** fork vs build-on, and *which* base — judged on **cleanest policy seam +
lowest upstream-tracking cost**, not on stars. The licence question is settled elsewhere: all five
are GPL-3.0 and GPL-3.0-or-later for eytb has been accepted. Nothing below re-litigates it.

**Prior work not repeated here.** `docs/research/unofficial-yt-clients.md` established the
extraction landscape (InnerTube clients, PO tokens, SABR, Piped/Invidious collapse, Data API
limits) and `docs/research/parental-control-oss.md` established the enforcement model (everything we
need is in-app, zero Android permissions; the policy JSON schema). This note uses their conclusions
and only corrects them where the source disagrees (§8).

---

> **Correction (2026-12-12, appended after independent verification).** §TL;DR(1)(d), §2 and §3
> claimed LibreTube is a "Compose + Media3" codebase and therefore the easiest shell to replace.
> **That is false.** `references/libretube` contains no `androidx.compose` dependency, no Compose
> plugin and no `@Composable` function anywhere; its UI is 95 XML layouts + 56 Fragments +
> ViewBinding + Navigation Component + Material Components 1.14.0. The `setContent` hits that may
> have suggested Compose are `viewBinding.setContent(view)` (an AndroidX ViewBinding idiom). Only
> **Flow** is a genuine Compose codebase (842 files, 2 191 `@Composable`, 6 XML layouts) and
> **WizeStream** likewise has 0 `@Composable` in `:app` despite Compose entries in its version
> catalog. The fork verdict survives on its **seam argument alone** (§1.2(a)): `MediaServiceRepository`
> is real, is 15 methods, and the `instance` getter is a one-line decorator point — independently
> re-verified. Do not repeat the Compose claim downstream.

---

> **Correction 2 (2026-12-12, verified in source by the UI/UX research pass).**
> §2.3 recorded Flow's daily budget as "none". **That is false.** Flow ships a full
> wellbeing subsystem: `data/wellbeing/DailyLimitPolicy.kt`, `DailyLimitStore.kt`,
> `ui/screens/settings/wellbeing/{DailyLimitRows,TimesUpScreen,WatchTimeCard}.kt`,
> `notification/DailyLimitGuard.kt` — a daily limit plus a week chart.
>
> What it lacks is a **gate**: `TimesUpScreen.kt:78-83` calls `guard.extend()` from
> `keepWatching()` with **no authentication of any kind** — one tap buys fifteen more minutes
> (`DailyLimitGuard.kt:88-93`: "Keep watching: exactly fifteen more minutes from now").
> That is an honour system for self-disciplined adults, i.e. exactly the failure mode
> ADR-0001 exists to prevent. Flow is still the wrong base for us, for a sharper reason.
>
> Also corrected here: LibreTube is **not** a plain Views shell — `themes.xml:3` inherits
> `Theme.Material3Expressive.Light.NoActionBar` with tonal button styles, and its home has
> five sections including Trending with a region picker. Smallest codebase ≠ smallest
> surface to delete. And `references/newpipe` is now **KMP** (`settings.gradle.kts:25-27`:
> `:app`, `:desktopApp`, `shared`), so ADR-0002's upstream-tracking assumption has changed
> shape — a future extractor bump must be re-checked against that layout.

---

1. **Verdict: fork `libre-tube/LibreTube`.** Not because it is the most featureful — it is the
   *least* featureful for our purpose — but because it is the only candidate where (a) the data
   source sits behind **one Kotlin interface** (`MediaServiceRepository`, 15 content methods,
   `api/MediaServiceRepository.kt:16-49`) that a policy decorator can wrap, (b) the extractor is a
   **versioned external dependency we bump in one line** rather than a vendored tree we merge, and
   (c) the measured upstream churn is the lowest of the five — 208 changed files and
   +2 213/−1 033 lines over the 52 days 2026-10-21 → 2026-12-12, i.e. ~1.4× less than NewPipe,
   ~8× less than WizeStream and ~11× less than PipePipe on the same window.
   It is also the smallest codebase (38 109 non-test `.kt` lines), so a parental shell has less
   surface to sit on than in the other candidates. **Correction (2026-12-12, verified by hand):
   LibreTube is NOT a Compose codebase** — see the correction block above.
2. **Runner-up: fork `InfinityLoop1308/PipePipe`.** It is the only one of the five that enforces a
   content filter **below the UI**, inside the extractor's item collector
   (`InfoItemsCollector.applyBlocking`, `PipePipeExtractor/.../InfoItemsCollector.java:179`), driven
   by a `FilterConfig` pushed into every `StreamingService` at startup
   (`PipePipeClient/.../util/ServiceHelper.java:321-346`). That is the shape we want. It loses on
   tracking cost: three repos to keep in sync, 240 commits/90 d in the client, ~19 k added lines per
   52 days, and **its own `master` gitlink currently points at a commit that no longer exists**, so
   `git clone --recursive` of PipePipe fails today (verified, §4.3).
3. **`teamnewpipe/NewPipe` is the best *build-on* partner and the third choice as a fork.** Its
   extractor is a Maven release dependency (`gradle/libs.versions.toml:78`, `v0.27.1`) — the
   cheapest extraction-upgrade story of all — but it has no filter machinery of any kind, and its
   list pipeline is Views + `RecyclerView` + `InfoListAdapter`, which is more surface to retro-fit
   than LibreTube's XML/Fragment shell.
4. **`wizdom13/WizeStream` is a trap that looks like a shortcut.** It already has a PIN-gated Kids
   Mode, multi-profile, a content-blocking system with an allowlist field, learning mode, local
   recommendations and a sync layer — i.e. ~60 % of eytb, already written. It is also 1 266-of-1 267
   commits by one person, ships a release every 1–2 days, **vendors 81 546 lines of extractor inside
   the app module** (`app/build.gradle.kts:411`), and its blocking runs at *adapter* level and is
   fail-**open** by construction (`ContentBlockingHelper` treats the allowlist as an exemption, not a
   restriction). Forking it means merging over the fastest-moving branch in the comparison with the
   most conflicts per commit.
5. **`Flow-Tube/Flow` is the most impressive and the worst fork target.** 176 454 lines, 2 220 of
   3 001 commits in 90 days by one author, a hand-rolled InnerTube client ported from Metrolist, and
   YouTube.js's solver bundle run through QuickJS. Its filter machinery (`AiListMatcher`,
   `FeedExclusions`) is genuinely close to what we need — but it is applied at **58 call sites in
   21+ files**, including inside card composables, so "fail closed" is not achievable by patching a
   seam; it is a refactor.
6. **The decisive structural fact is not in any README**: four of the five consume the extractor in
   four *different* ways — Maven release (NewPipe), JitPack commit of a thin own fork (LibreTube),
   git submodule of a hard fork (PipePipe), vendored source tree (WizeStream) — and Flow has no
   extractor dependency at all. Since extraction is the only part of this product that *must* keep
   working, that choice is the fork decision.

---

## 1. Method

* Read first, per instructions: `AGENTS.md`, `docs/research/unofficial-yt-clients.md` (782 lines),
  `docs/research/parental-control-oss.md` (734 lines, §8.3 policy model). No claim below repeats
  their evidence; §8 lists the four places where the source now disagrees with them.
* Reused the existing clones: `references/{newpipe,newpipeextractor,youtubei-js,piped-backend,invidious,yt-dlp}`.
* Added, all `--depth 1`, under `references/` only (never the repo root):
  `flow` (77 MB), `wizestream` (94 MB), `libretube` (26 MB), `pipepipe` (16 MB) **plus** its two
  code submodules `pipepipe/PipePipeClient` and `pipepipe/PipePipeExtractor`. The wiki submodule was
  not fetched (docs, not code).
* Commit pins used for every quote:
  `newpipe@a3e8fde` (2026-12-08), `libretube@21f3528` (2026-11-29), `flow@1ee128f` (2026-12-11),
  `pipepipe@84ab76c` (2026-12-08) + `PipePipeClient@7cdb1ff` (2026-12-10) +
  `PipePipeExtractor@39dd1d5` (2026-12-09), `wizestream@1b598b2` (2026-12-11),
  `newpipeextractor@f2db882` (2026-12-11).
* Churn was measured over an identical **52-day window (2026-10-21 → 2026-12-12)** using the GitHub
  `compare` API (`files`, `additions`, `deletions`) and, for PipePipe's client submodule, a
  `git fetch --deepen=400` followed by `git log --numstat`. GitHub caps `compare` at 300 files, so
  "300 files" in a row means "at least 300".
* Bus factor was measured by summing `commit.author.name` across every page of
  `commits?since=2026-09-13`, not by quoted contributor counts.
* Everything I could not verify in source is marked **(unverified)**.

---

## 2. Comparison table

### 2.1 Questions 1–3: data route, UI, policy seam

| | **NewPipe** | **LibreTube** | **PipePipe** | **WizeStream** | **Flow** |
|---|---|---|---|---|---|
| **1. Extractor, exactly** | `com.github.TeamNewPipe:NewPipeExtractor` **release `v0.27.1`** — `gradle/libs.versions.toml:78`, `:160` | `com.github.libre-tube:NewPipeExtractor` **commit `894ae97`** (their own thin fork) — `gradle/libs.versions.toml:14`, `:64`, `app/build.gradle.kts:169` | **Own hard fork as a git submodule**, gitlink pinned to fork tag `v5.6.2` (`60fbf00e`, 2026-12-03); client is a git submodule too; 53 370 lines vs upstream 41 193 (+30 %) | **Vendored source tree inside `:app`** (81 546 lines of `org.schabi.newpipe.extractor` + Bitchute/Rumble); `UPSTREAM.md` declares baseline "NewPipe tag `v0.28.8`"; `app/build.gradle.kts:330,411` | **None — hand-rolled InnerTube in Kotlin**, ported from Metrolist: `innertube/InnerTube.kt`, `innertube/YouTube.kt` (2 748 lines), client matrix in `innertube/models/YouTubeClient.kt`; n/sig via YouTube.js's solver bundle in QuickJS (`app/src/main/assets/solver/{meriyah,astring,yt.solver.core}.js`, `utils/cipher/CipherDeobfuscator.kt:15`) |
| **2. UI architecture** | Views/Fragments + `RecyclerView` + `InfoListAdapter` (`fragments/list/BaseListFragment.java`, `info_list/InfoListAdapter.java`) | **Views/Fragments + XML — no Compose at all.** 95 `res/layout` XMLs, 56 Fragment classes, `viewBinding` (`app/build.gradle.kts:48`), Navigation Component + safeargs (`libs.versions.toml:51-52,92`), Material Components `1.14.0`, Media3 1.9.2, Coil 3.4.0; Room + DataStore. **0** hits for `@Composable` and for `androidx.compose` repo-wide | Views/Fragments (NewPipe lineage) + **mid-migration to Compose** (`info_list/ComposeItemUiHelper.kt`); ExoPlayer | Views/Fragments (NewPipe lineage), Material 3 theming, **no `@Composable` in `:app`** (0 hits, 199 XML layouts) | **Compose only**, Compose BOM 2026.11.00, Media3 1.11.0, Hilt, Ktor, Room |
| **3. One seam, or many?** | **Three candidate chokepoints, each one file**: `ExtractorHelper` (static facade, 358 lines), `BaseListInfoFragment.handleResult/handleNextItems`, `InfoListAdapter.addInfoItemList` | **One interface**: `MediaServiceRepository` (`api/MediaServiceRepository.kt:16`), `instance` at `:45`; 63 references, all via `.instance`. **Two bypasses**: `repo/LocalFeedRepository.kt` uses `NewPipeExtractorInstance.extractor` directly | **Best: below the UI.** `InfoItemsCollector.applyBlocking` (`:179`) is the single filter function; `FilterConfig` is pushed into every service at startup and read by 28 collector call sites (9 for YouTube) | **Worst kind: adapter + 246 guards.** Blocking is applied when binding `InfoListAdapter(activity, target)`; Kids Mode is 246 hand-placed `KidsMode.*` checks across 48 files | **Scatter.** `FeedExclusions` (58 references, 21+ files) + `AiListMatcher` invoked from card composables (`ui/components/shared/card/VideoCardLookups.kt:52-59`, `VideoCardState.kt:143,192`) |

**Seam rating** (how close to "one place to enforce, impossible to bypass"):

| Base | Rating | Why |
|---|---|---|
| PipePipe | ●●●●○ | Filter is inside extraction, below every screen; a new screen cannot leak unless it builds its own collector |
| LibreTube | ●●●○○ | One interface, but the impl is hard-wired (`instance` returns a **new** object per call) and one repository reaches past it |
| NewPipe | ●●○○○ | `ExtractorHelper` is a genuine facade, but per-method typing (`Single<SearchInfo>`, `Single<InfoItemsPage<…>>`) means ~13 small adapters, and the UI drains items through a different path (`InfoListAdapter`) |
| WizeStream | ●○○○○ | Two parallel mechanisms (adapter blocking, 246 kids-mode guards), both above the data layer |
| Flow | ○○○○○ | Filtering is a per-surface concern by design |

### 2.2 Questions 4–5: upstream-tracking cost and maintenance

| | **NewPipe** | **LibreTube** | **PipePipe** | **WizeStream** | **Flow** |
|---|---|---|---|---|---|
| **4a. How it consumes its base** | Extractor as a **release** dep; app on branch `dev`, releases tagged from it; extractor bumped 6× in 90 d (`2026-10-22, 10-22, 11-04, 11-04, 11-07, 11-10`) | Extractor as **JitPack commit** of their own fork (`libre-tube/NewPipeExtractor`, created 2025-04-08, head pushed 2026-11-14, pinned commit 2026-09-22); bumped 6× since 2026-07-13. Piped kept only for **auth/sync**, not content (`api/RetrofitInstance.kt:17,36`) | **Submodule pinned to a release tag** in both code repos; upstream NewPipeExtractor changes arrive as merged commits (90 d authors include upstream names `James Aidan Harper`, `Priveetee`) | **Manual import** of upstream tags into the vendored tree; `UPSTREAM.md` requires recording the upstream tag per merge; baseline `v0.28.8` = **one release behind** NewPipe `v0.29.3` | **None.** No upstream relationship; the extractor was ported from Metrolist, which is itself an InnerTune descendant |
| **4b. Churn we would merge against (2026-10-21 → 2026-12-12)** | 99 commits, **≥300 files, +3 169 / −3 231** | **58 commits, 208 files, +2 213 / −1 033** ← lowest | Client: 240 commits/90 d; window churn **1 042 file changes, +24 554 / −18 661** (code-only 432 files, +19 397 / −14 506), plus extractor 107 commits/90 d | **941 commits, +17 396** across the first 300 files; per-release: v1.64.0→v1.65.0 = 80 commits / 249 files / +10 191 in 2 days | **2 687 commits** in the same 52 days (v3.0.0→v3.0.5 alone = 250 commits, 86 k added lines over 300 capped files) |
| **4c. Does the API it exposes break?** | Yes, on extractor minors: `v0.27.0` (2026-11-07) is an explicit **Breaking** release — Java 11→17, `PoTokenProvider.getAndroidClientPoToken/getIosClientPoToken/getWebEmbedClientPoToken` removed, 8 `YoutubeParsingHelper` methods removed | Same class of breakage, but *we* choose when: it is our line to bump | Own fork: upstream breakage lands when we merge their merge | Own vendored tree: breakage is invisible until we import, then it is a tree-wide conflict | No external API |
| **5a. Bus factor (90 d authorship, summed)** | 180 commits / 1 063 contributors, but **83 by `Ida Delphine` + 28+10 by `TobiGr`** — 3 people carry 2/3 | 196 commits / 647 contributors; **47 by `Bnyro` + 44 by `FineFindus`** — 2 people carry half. `FineFindus` is also the committer on `libre-tube/NewPipeExtractor` (SABR, n-sig), i.e. app and extractor fork share an author | **Client: 91 of 240 by `InfinityLoop1308`; extractor: 77 of 107 by the same person** | **1 266 of 1 267 by `WizDom13`** | **2 220 of 3 001 by `AE` (= A-EDev)**, 80 by the Weblate bot |
| **5b. Is extraction actually being fixed?** | Yes — NewPipeExtractor 109 commits/90 d, latest `2026-12-11` "`[YouTube] Fix parsing Shorts view count in channels`"; extractor release 2026-11-10 | Yes, through the JitPack pin + their fork's SABR work (`[YouTube] Allow extraction of SABR-only streams`, 2026-08-19; `[Youtube] Update n-sig parsing`, 2026-09-07) | Yes, heavily: SABR buffer budgets (`2026-11-26`), remote PO-token decoder self-hosting (`2026-11-25`), DRC audio (`2026-12-06`), BiliBili SponsorBlock endpoint death (`2026-12-05`) | Yes, but by import: `2026-12-09` perf commits on the vendored parser | Yes, by hand: client matrix incl. `ANDROID_VR`, `VISIONOS`, `TVHTML5`, `IPADOS` with per-client attestation platform |
| **Release cadence** | v0.29.0 07-22, v0.29.1 08-15, v0.29.2 11-07, v0.29.3 11-10 | v31.4 05-28, v32.0 08-20, v32.1 08-20; nightly 09-02 — **slowest** | v5.5.0 10-21, v5.6.0 11-20, v5.6.2 12-03 | v1.62.0 12-05, v1.63.0 12-06, v1.64.0 12-08, v1.65.0 12-10 — **every 1–2 days** | v3.0.0 10-17, v3.0.5 11-16 |
| **Code size (non-test `.kt`+`.java`)** | 92 156 | **38 109** ← smallest | 114 163 (+ 53 370 extractor) | 145 644 (incl. 81 546 extractor) | 176 454 ← largest |

### 2.3 Questions 6–7: what we want / what we would rip out

| Feature (verified in source, not README) | **NewPipe** | **LibreTube** | **PipePipe** | **WizeStream** | **Flow** |
|---|---|---|---|---|---|
| Shorts identified per item | via extractor `isShortFormContent` | **`StreamItem.isShort`** (`api/obj/StreamItem.kt:31`) — already modelled in the UI's own type | `isShortFormContent` + `FilterConfig.blockShorts` (`InfoItemsCollector.java:189`) | `isShortFormContent` | `SearchPagingSource` `shortsEnabled` gate, `data/shorts/ShortsFeedRepository.kt` |
| Channel allowlist | — | — | **channel-id blocklist** (`filterConfig.getChannelIdSet()`), not an allowlist | **`allowed_channels_key`** exists — but as an *exemption* (`ContentBlockingHelper.java:545`) | **AI channel list + `allowed` exemptions** (`AiListRepository.kt:36-41`) |
| Search restriction | none (search always available) | chip filter only (`SearchResultFragment.kt:59-61` → `searchQHFactory.fromQuery`) | keyword/channel filters apply to results | **Kids Mode blocks the whole search UI for YouTube** (`KidsMode.kt:33`, `MainFragment.java:476,863`, `SearchFragment.java:722`) | none |
| Age-restricted/paid handling | extractor exceptions (`AgeRestrictedContentException`, `PaidContentException`) | `ContentAvailability` mapped in `NewPipeMediaServiceRepository` | `blockPaidContent` + `requiresMembership()` in the filter | inherits extractor exceptions + blocking rules | own mapping in `innertube/pages/` |
| Local subs/history, no Google login | **yes** (Room + Takeout CSV/zip import) | **yes** (Room; `LocalFeedRepository`) | **yes** | **yes** | **yes** |
| Offline downloads | **yes** — `streams/Mp4FromDashWriter`, `WebMWriter` | **yes** — `services/DownloadService.kt`, `PlaylistDownloadEnqueueService.kt` | **yes** (playlist downloads, resume) | **yes** | **yes** (`data/download/`, Media3 muxer dependency) |
| SponsorBlock | **no** (0 files) | **yes** (25 files) + DeArrow + RYD | **yes** (28 files) + RYD + original titles | **yes** (55 files) + DeArrow | **yes** (62 files) + DeArrow + RYD |
| Sleep timer (budget building block) | **no** | `ui/tools/SleepTimer.kt` | `sleep/SleepTimerService.java` | `player/Player.kt` + `PlayerLifecycleController.kt` | `player/SleepTimerManager.kt` |
| PIN / kid mode | — | — | — | **`profiles/KidsMode.kt`** — 4–8 digit PIN, PBKDF2 (`ITERATIONS = 120_000`), 5 failures → 30 s lockout, per-profile enable | `applock/AppLock.kt` — device credential only, **not** a parent PIN |
| Multi-profile | — | — | — | **`profiles/ProfileManager.kt` (575 lines)** | **`data/profile/ProfileRepository.kt`** — create/rename/delete, switch restarts the process (per-profile data slices) |
| Daily budget / schedule windows | **none** | none | none | none | none |
| **7. Rip-out list** | kiosk/trending surfaces (unfiltered), comments, multi-service (SoundCloud/Bandcamp/PeerTube/MediaCCC) | **Piped auth/login** (`PipedAuthApi`, `RetrofitInstance.kt:17` `pipedapi.kavin.rocks`), LibreTube sync server (`LIBRETUBE_SYNC_SERVER_URL`), DeArrow submit, RYD proxy | **Google account login** (`util/LoginSessions.kt:78` → `accounts.google.com`), 2 non-YouTube services (BiliBili, NicoNico), danmaku/live chat, plugin loader | **11 non-YouTube services** (bandcamp, bilibili, bitchute, media_ccc, niconico, odysee, peertube, rss, rumble, soundcloud, vimeo), cast, libp2p device sync, plugin loader, learning mode, dearrow | **discord presence** (`discord/DiscordPresenceController.kt`), Shazam-style music recognition (`data/recognition/shazam/`), 5 lyric providers, casting, TV UI, music mode, `sync2/` |
| Analytics SDKs to strip | none (0 Firebase/Sentry/Crashlytics refs) | **none** (0) | none (0) | none (0) | none (0) — but 6 third-party service integrations act as network side-channels |

---

## 3. Policy seam: the exact injection points

Below, "P1–P4" are the four hooks eytb needs (allowlist, Shorts ban, search restriction, budget).

### 3.1 PipePipe — the cleanest seam of the five, and it already exists

Filter settings are read in the app and **pushed into the extractor's service objects** before any
extraction happens:

```java
// references/pipepipe/PipePipeClient/app/src/main/java/org/schabi/newpipe/util/ServiceHelper.java:321-346
FilterConfig filterConfig = new FilterConfig(
    new ArrayList<>(sharedPreferences.getStringSet(context.getString(R.string.filter_by_keyword_key) + "_set", new HashSet<>())),
    new ArrayList<>(sharedPreferences.getStringSet(context.getString(R.string.filter_by_channel_key) + "_set", new HashSet<>())),
    new ArrayList<>(sharedPreferences.getStringSet(context.getString(R.string.filter_by_channel_id_key) + "_set", new HashSet<>())),
    sharedPreferences.getBoolean(context.getString(R.string.filter_shorts_key), false),
    sharedPreferences.getBoolean(context.getString(R.string.filter_paid_contents_key), false)
);
...
    s.setFilterConfig(filterConfig);
    s.setCommentsFilterConfig(commentsFilterConfig);
    s.setFilterTypes(blockingFields);
```

and applied in one function on the collector that every extractor drains into:

```java
// references/pipepipe/PipePipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/InfoItemsCollector.java:179-201
public void applyBlocking(FilterConfig filterConfig) {
    if (filterConfig == null) { return; }
    Iterator<I> iterator = itemList.iterator();
    while (iterator.hasNext()) {
        I item = iterator.next();
        boolean shouldRemove = false;
        if (filterConfig.isBlockShorts() && item instanceof StreamInfoItem && ((StreamInfoItem) item).isShortFormContent()) {
            shouldRemove = true;
        }
        if (!shouldRemove && filterConfig.isBlockPaidContent() && item instanceof StreamInfoItem && ((StreamInfoItem) item).requiresMembership()) {
            shouldRemove = true;
        }
        ...
        final String key = ServiceScopedId.of(item.getServiceId(), uploaderId);
        if (key != null && filterConfig.getChannelIdSet().contains(key)) { shouldRemove = true; }
```

(the channel test is `:212-214` in the same file.)

* **P1 allowlist** — add a `mode` to `FilterConfig` and invert the `channelIdSet` test in this one
  method: `if (allowlistMode && !allowed.contains(key)) shouldRemove = true;`. Every list on every
  screen inherits it, *including* the "no items ⇒ load more" path, because filtering happens before
  pagination bookkeeping.
* **P2 Shorts** — already implemented (`:189`), exactly the field eytb wants.
* **P3 search restriction** — search results go through the same collector
  (`search/SearchExtractor.java:116`): `collector.applyBlocking(getService().getFilterConfig())`.
  Blocking search *entirely* is a UI change, not an extractor one.
* **P4 budget** — not extractor business; the player is `Player`/`PlayerService` in the client fork
  (NewPipe lineage, so `player/PlayerService.java` + a `SleepTimerService` to model on).
* **Cost of the seam**: one method in a repo we own (`PipePipeExtractor`), ~60 lines, plus a config
  field. **Risk**: 28 `applyBlocking` call sites — a future upstream extractor path that forgets the
  call silently bypasses policy. Mitigation: make `InfoItemsCollector` constructor-time config the
  only way to build a collector.

### 3.2 LibreTube — one interface, and that is the whole argument

```kotlin
// references/libretube/app/src/main/java/com/github/libretube/api/MediaServiceRepository.kt:16-49
interface MediaServiceRepository {
    fun getTrendingCategories(): List<TrendingCategory>
    suspend fun getTrending(region: String, category: TrendingCategory): List<StreamItem>
    suspend fun getStreams(videoId: String): Streams
    suspend fun getComments(videoId: String): CommentsPage
    ...
    suspend fun getSearchResults(searchQuery: String, filter: String): SearchResult
    suspend fun getChannel(channel: ChannelIdentifier): Channel
    suspend fun getChannelTab(data: String, nextPage: String? = null): ChannelTabResponse
    ...
    companion object {
        val instance: MediaServiceRepository
            get() =  NewPipeMediaServiceRepository()      // ← hard-wired, new object per access
    }
}
```

Every content read in the app goes through `.instance` (63 references). The seam for eytb is a
**decorator implementing this interface**, plus changing `instance` to return it:

* **P1 allowlist** — in the decorator, filter `List<StreamItem>` by `uploaderUrl` (channel id via
  `toID()`), `SearchResult.items` by `ContentItem`, and `Channel`/`ChannelTabResponse` bodies.
  Fail-closed is a two-line predicate; unmapped item types are dropped rather than passed.
* **P2 Shorts** — `StreamItem.isShort` (`api/obj/StreamItem.kt:31`) is already on the type, so it is
  the same predicate. LibreTube has *no* Shorts screen at all (no `ui/…/shorts` directory), which is
  a bonus: there is no second surface to police.
* **P3 search restriction** — the `filter: String` argument already reaches
  `searchQHFactory.fromQuery(searchQuery, listOf(filter), null)`
  (`api/NewPipeMediaServiceRepository.kt:391-397`); the decorator can force `"videos"` or refuse.
* **P4 budget** — `services/AbstractPlayerService.kt:54`
  (`abstract class AbstractPlayerService : MediaLibraryService(), MediaLibrarySession.Callback`) is
  the single superclass of `OnlinePlayerService` and `OfflinePlayerService`; a budget counter there
  covers both playback paths and cannot be skipped by the UI.
* **The catch**: `repo/LocalFeedRepository.kt` builds the subscriptions feed by calling
  `NewPipeExtractorInstance.extractor` (2 references) **outside** the facade, so the decorator alone
  is not sufficient — that file must go through it (a 2-line change, but it must be done).

### 3.3 NewPipe — three chokepoints, all one file each

```java
// references/newpipe/app/src/main/java/org/schabi/newpipe/util/ExtractorHelper.java:77-90
public static Single<SearchInfo> searchFor(final int serviceId, final String searchString,
                                           final List<String> contentFilter,
                                           final String sortFilter) {
    checkServiceId(serviceId);
    return Single.fromCallable(() ->
            SearchInfo.getInfo(NewPipe.getService(serviceId), ...));
}

public static Single<InfoItemsPage<InfoItem>> getMoreSearchItems(... Page page) {
    checkServiceId(serviceId);
    return Single.fromCallable(() ->
            SearchInfo.getMoreItems(NewPipe.getService(serviceId), ...), page));
}
```

The UI drains the results through exactly two methods of one base class:

```java
// references/newpipe/app/src/main/java/org/schabi/newpipe/fragments/list/BaseListInfoFragment.java:203-207, 227-233
public void handleNextItems(final ListExtractor.InfoItemsPage<I> result) {
    super.handleNextItems(result);
    currentNextPage = result.getNextPage();
    infoListAdapter.addInfoItemList(result.getItems());
...
public void handleResult(@NonNull final L result) {
    super.handleResult(result);
    ...
    infoListAdapter.addInfoItemList(result.getRelatedItems());
```

and every adapter insert funnels through `InfoListAdapter.addInfoItemList` (`:126`).
* **P1/P2** — either a `Predicate<InfoItem>` applied inside `ExtractorHelper`'s ~13 list methods
  (keeps pagination honest, ~150 lines of wrapper in one file), or a filter inside
  `addInfoItemList` (one line of change, but pagination sees unfiltered pages and can loop).
  The first is right; it is also the file least likely to conflict, because upstream changes it
  rarely.
* **P3** — search is a fragment (`fragments/list/search/SearchFragment.java`); removing the entry
  points is UI work.
* **P4** — `player/PlayerService.java:54` (`extends MediaBrowserServiceCompat`) is the same seam
  LibreTube has, one class higher in the hierarchy.

### 3.4 WizeStream — two mechanisms, both above the data layer

```kotlin
// references/wizestream/app/src/main/java/org/schabi/newpipe/profiles/KidsMode.kt:13-46
object KidsMode {
    internal const val PREFERENCES = "wizestream_kids_mode"
    private const val PIN_HASH = "pin_hash"
    private const val ITERATIONS = 120_000
    @JvmStatic
    fun isEnabled(context: Context, profileId: String): Boolean =
        preferences(context).getStringSet(PROFILES, emptySet()).orEmpty().contains(profileId)
    @JvmStatic
    fun isSearchAllowed(context: Context, serviceId: Int): Boolean =
        serviceId != ServiceList.YouTube.serviceId || !isEnabled(context)
```

```java
// references/wizestream/app/src/main/java/org/schabi/newpipe/util/ContentBlockingHelper.java:491-511
public boolean isBlocked(@Nullable final InfoItem item) {
    if (!enabled || item == null) { return false; }
    ...
    if (item instanceof StreamInfoItem) {
        final StreamInfoItem stream = (StreamInfoItem) item;
        if (blockedVideoUrls.contains(normalize(stream.getUrl()))) { return true; }
        if (isAllowedChannel(stream.getServiceId(), stream.getUploaderUrl())) { return false; }   // ← allow = exempt
        return isBlockedChannel(...) || containsKeyword(stream.getName()) || ...
```

* The blocking model is **deny-list + exemptions**. `allowed_channels_key` makes an item
  *escape* blocking; it never restricts. Inverting that to fail-closed means rewriting `Rules` and
  re-auditing the ~30 places that ask `isBlocked`.
* Kids Mode is **246 call sites in 48 files**, each a manual UI guard. That is the honest cost
  curve of "kid mode in an existing NewPipe-shaped app", and it is exactly what we must not repeat.
* PIN: real PBKDF2 (120 000 iterations, per-profile), with lockout — the best PIN implementation of
  the five, and directly reusable *as code* (GPL, same licence) if we fork anything NewPipe-shaped.

### 3.5 Flow — 58 call sites, including inside card composables

```kotlin
// references/flow/app/src/main/java/io/github/aedev/flow/data/recommendation/FeedExclusions.kt:23-62
class FeedExclusions(
    val suppressedVideoIds: Set<String> = emptySet(),
    val blockedChannelIds: Set<String> = emptySet(),
    ...
    val ai: AiListMatcher = AiListMatcher.NONE,
) {
    fun hides(video: Video): Boolean =
        video.id in suppressedVideoIds || video.featuresAnyChannel(blockedChannelIds) || (hideMembersOnly && video.isMembersOnly)
    fun hidesFromRecommendations(video: Video): Boolean =
        hides(video) || ... || ai.blocks(video)
```

```kotlin
// references/flow/app/src/main/java/io/github/aedev/flow/ui/components/shared/card/VideoCardLookups.kt:52-59
/** [verdict] over the current matcher, re-run when the matcher or [keys] change. */
fun rememberAiVerdict(key: ...) {
    ...
    return remember(lookup, *keys) { derivedStateOf { verdict(lookup.current) } }.value
```

Filtering happens **while drawing cards**. There is no single ingest point: `FeedExclusions` has 58
references across 21+ files (`ui/screens/home/HomeFeedSession.kt`, `data/paging/SearchPagingSource.kt`,
`data/shorts/ShortsFeedRepository.kt`, `player/PlayerRelatedVideosPolicy.kt`,
`ui/screens/player/PlaybackLoadController.kt`, …). A fail-closed allowlist here is a refactor of the
recommendation pipeline, not a patch. The good news: the *concept* (a matcher with BLOCK/WARN
verdicts, exemptions, and a hide-counting sink) is exactly the right abstraction, and
`AiListMatcher.verdict(channelId, handle)` is a ready-made allowlist predicate — worth reimplementing
(~150 lines) anywhere.

---

## 4. Fork cost

### 4.1 What our diff would look like (independent of base)

| Component | LOC (est.) | Notes |
|---|---|---|
| `PolicyEngine` (allowlist predicate, Shorts, search mode, schedule, budget accounting) — **no extractor types in its public API** | 900–1 400 | pure Kotlin, unit-testable, portable to another base later (the escape hatch the first report recommended) |
| Seam adapter for the chosen base | 150–500 | PipePipe: 1 method + config; LibreTube: 15-method decorator + 1 bypass; NewPipe: ~13 small wrappers |
| Parent UI (PIN entry, channel picker, budget/schedule editor, audit log) | 1 300–2 200 | Compose only on Flow; Views/Fragments on LibreTube/NewPipe/PipePipe/WizeStream |
| Budget enforcement in the player service | 200–350 | `AbstractPlayerService` (LibreTube) / `PlayerService` (NewPipe, PipePipe, WizeStream) / Media3 service (Flow) |
| **Total** | **~2 500–4 500** | 6.6 %–11.8 % of LibreTube (38 k), 4.9 %–8.7 % of NewPipe (92 k), 1.4 %–2.6 % of Flow (176 k) |

### 4.2 What an upstream release costs us, per base

| Base | Upgrade action | Merge pain | Evidence |
|---|---|---|---|
| **LibreTube** | `git merge upstream/master` (58 commits, 208 files per 52 d). Extraction updates are **independent of that merge**: bump `newpipeextractor = "…"` in `gradle/libs.versions.toml:14` | **Lowest.** Conflicts concentrate in `api/`, `ui/screens/`, `repo/` — we *add* a decorator file and a policy package rather than editing hot files | churn table §2.2 |
| **NewPipe** | `git merge upstream/dev` (99 commits, ≥300 files, +3 169/−3 231 per 52 d). Extractor likewise a one-line bump | Low–medium. Two files we must edit (`ExtractorHelper.java`, `BaseListInfoFragment.java`) are cold upstream; the risk is the UI, which is the largest Java/Fragment surface of the five | idem |
| **PipePipe** | **Three** merges: root, `PipePipeClient`, `PipePipeExtractor`; plus submodule pointer churn on every commit. Their client is mid Java→Kotlin migration, so `VideoDetailFragment` alone moved 3 096 + 3 070 lines in 52 days | **High.** ~19 k added lines per 52 days in the client, against a 3-repo structure | `git log --numstat` on the client submodule |
| **WizeStream** | Manual import of upstream NewPipe tags **into the vendored extractor**, per `UPSTREAM.md` | **Highest per conflict**: our policy code would sit next to 145 k lines that move 10 k lines per *release*, released every 1–2 days. Already one baseline behind (`v0.28.8` vs `v0.29.3`) | `UPSTREAM.md`, release dates |
| **Flow** | Nothing to merge — and nothing to lean on | **Unmergeable, not cheap.** 2 687 commits in 52 days from one author; if we fork we diverge permanently and own the extractor | `compare` API |

### 4.3 PipePipe's release blocker (verified)

```
$ git submodule update --init --depth 1 PipePipeClient
fatal: remote error: upload-pack: not our ref 889b111ebf2f13d2c7b1160ec0d8ee7f0b312ef1
$ gh api repos/InfinityLoop1308/PipePipeClient/commits/889b111e...
{"message":"No commit found for SHA: 889b111ebf2f13d2c7b1160ec0d8ee7f0b312ef1","status":"422"}
```

`PipePipe@84ab76c` (2026-12-08, the current `master`) records gitlinks
`PipePipeClient → 889b111e` (unresolvable) and `PipePipeExtractor → 60fbf00e` (resolvable, = tag
`v5.6.2`). The **release tag** `v5.6.2` records `PipePipeClient → bd446b96`, which *is* resolvable.
So: `git clone --recursive` of `master` fails; of `v5.6.2` it works. Before forking PipePipe we would
have to pin `v5.6.2` and fix the submodule ourselves — and treat "the maintainer force-pushed the
client branch" as a recurring hazard for our own pins.

### 4.4 What a NewPipe release actually breaks

From the extractor's own release notes for `v0.27.0` (2026-11-07), the last minor:

> **Breaking** — target and source compatibility Java versions increased from 11 to 17 …
> `YoutubeParsingHelper.isHooktubeURL` removed … Following methods are removed because poToken for
> ANDROID and IOS clients cannot be generated anymore: `YoutubeStreamExtractor.forceFetchIosClient`,
> `YoutubeParsingHelper.getAndroidUserAgent`, `PoTokenProvider.getAndroidClientPoToken`,
> `PoTokenProvider.getIosClientPoToken`, `PoTokenProvider.getWebEmbedClientPoToken`, …

That is the shape of the risk: not an API we call, but a **PO-token surface being deleted** when
YouTube kills a client family. Any policy layer must not depend on extractor internals — which is
the same conclusion as the first report's "keep the policy engine free of `org.schabi.newpipe`
types", now with dated evidence.

---

## 5. Per-project verdicts

### 5.1 NewPipe — the reference, and a fine *build-on* target

Fork score: **3/5.** Take it if we want the most battle-tested player/download/DB code and are
willing to write the seam. Its extractor-as-release-dependency is the cheapest extraction story in
the table, and `ExtractorHelper` is a compact, rarely-touched facade. Against it: no filter, no PIN,
no profiles, Views/Fragments everywhere, and the most active upstream (180 commits/90 d, 1 063
contributors) — every UI change we make is a future conflict.

### 5.2 LibreTube — the recommended fork

Fork score: **4/5.** Smallest (38 k), cleanest layering, lowest churn, Views + Media3, one data
facade, extractor bump = one line, zero analytics. Against it: no policy machinery to inherit, the
facade factory is hard-wired and not injected, one repository bypasses it, and upstream's last stable
release is 4 months old (v32.1, 2026-08-20) with ~196 commits unreleased — which is a *delivery* risk
for LibreTube, not an *extraction* risk for us.

### 5.3 PipePipe — the runner-up and the seam to copy

Fork score: **3.5/5.** The only project with enforcement below the UI, and the only one whose
maintainer is visibly solving the 2026 extraction problems (SABR budgets, remote PO-token decoder,
DRC audio). Against it: three repos, a broken gitlink on master, ~19 k lines of churn per 52 days,
and a mid-migration Java→Kotlin client that churns hardest in the very file a parental shell would
edit (`VideoDetailFragment` moved 3 096 + 3 070 lines in 52 days). It is, however, the **cheapest
fork to prune**: `PipePipeExtractor/…/services/` holds only `bilibili`, `niconico` and `youtube`.

### 5.4 WizeStream — most features, worst merge

Fork score: **2/5.** It has the product we want (Kids Mode PIN, profiles, blocking, learning mode,
local recs, sync) and the worst possible structure for us to own: a vendored 81 k-line extractor
inside the app, 1 266/1 267 commits by one person, releases every other day, and a blocking model
that is fail-open. Also worth recording plainly: **its plugin API is not a policy hook.** Per
`docs/plugins.md`, plugins are *streaming-service* implementations distributed as signed `.ppp`
archives; they add services and kiosks, they cannot intercept the YouTube feed.

### 5.5 Flow — best product instincts, unusable as a base

Fork score: **1.5/5.** `AiListMatcher` (BLOCK/WARN + exemptions + hide counting) and `FeedExclusions`
are the closest existing abstractions to a parental filter anywhere in the five, and multi-profile
with process-restart switching is real. But: 176 k lines, 58 filter call sites, a home-grown
extractor ported from Metrolist, 2 220/3 001 commits by one author, no upstream to merge with, and
the most third-party integrations to strip (Discord, Shazam-style recognition, five lyric providers).

---

## 6. Why not "build on" instead of fork

"Build-on" would mean: our own app + `com.github.TeamNewPipe:NewPipeExtractor`. That is exactly what
LibreTube *is* (see §3.2) — and what PipePipe and WizeStream chose not to do. The comparison says a
fork is right for one reason only: **the player and the local data layer are the expensive part, and
all five already have them.** Reusing `AbstractPlayerService` + Media3 + Room + a downloads pipeline
is 10–20 k lines we do not write; a from-scratch app is 6–12 months before the first parental
feature. Since GPL is accepted, fork.

What a fork must *not* inherit is the extractor plumbing choice: pick a base whose extraction is a
dependency we bump (LibreTube, NewPipe), not a tree we merge (WizeStream) or own outright (Flow).

---

## 7. eytb için öneri

**Karar: `libre-tube/LibreTube` çatallanır (fork). İkinci sıra: `InfinityLoop1308/PipePipe`.**

Gerekçe üç maddede:

1. **Tek dikiş yeri var.** Tüm içerik `MediaServiceRepository` arayüzünden geçiyor
   (`api/MediaServiceRepository.kt:16`, `instance` `:45`, 63 çağrı). Ebeveyn politikası bu arayüzü
   saran bir *decorator* olarak yazılır: allowlist `StreamItem.uploaderUrl`, Shorts
   `StreamItem.isShort` (`api/obj/StreamItem.kt:31`), arama `getSearchResults(query, filter)`.
   Tek istisna `repo/LocalFeedRepository.kt`'nin extractor'a doğrudan gitmesi — o da 2 satır.
   Bütçe sayacı `AbstractPlayerService` (`services/AbstractPlayerService.kt:54`) içinde, yani hem
   çevrimiçi hem çevrimdışı oynatmada ve UI'dan atlanamaz.
2. **Yükseltme maliyeti en düşük.** 2026-10-21 → 2026-12-12 aralığında 58 commit / 208 dosya /
   +2 213 / −1 033 satır — beş adayın en azı. Dahası çıkarım (extraction) bizim merge'imizden
   bağımsız: `libs.versions.toml:14`'teki `newpipeextractor` pinini tek satırda yükseltiriz.
   NewPipe'ta da aynı avantaj var; PipePipe'ta üç repoyu, WizeStream'de gömülü 81 k satırlık ağacı,
   Flow'da ise tek yazarlı 2 687 commit'i merge etmek gerekir.
3. **Kod tabanı en küçük** (38 109 satır, Views/XML + Media3 1.9.2, Room, DataStore, hiç
   analytics yok). Ebeveyn kabuğu ekran *değiştirir*, ekran *dövüşmez*.

**Ama PipePipe'ın dikiş yerini kopyalayacağız:** politikayı UI'ın *altında* uygulamak
(`InfoItemsCollector.applyBlocking`, `PipePipeExtractor/.../InfoItemsCollector.java:179`) ve
`FilterConfig`'i servis kurulumunda *push* etmek (`ServiceHelper.java:321-346`) doğru mimari.
LibreTube'da bunun karşılığı decorator; ama decorator'ı "fail-closed + bilinmeyen tip = engelle"
kuralıyla yazmak zorunlu, çünkü LibreTube'da hazır hiçbir filtre altyapısı yok.

**Yapılmayacaklar:**

* **WizeStream'i çatallamak** — ürünün %60'ı hazır görünüyor ama (a) engelleme modeli fail-open
  (`allowed_channels_key` sadece muafiyet, `ContentBlockingHelper.java:545`), (b) Kids Mode 48
  dosyada 246 elle konmuş kontrolden oluşuyor, (c) extractor `:app` içine gömülü
  (`app/build.gradle.kts:411`), yani her upstream extractor değişikliği ağaç çakışması. Üstelik
  `UPSTREAM.md` baseline'ı `v0.28.8` — NewPipe bugün `v0.29.3`.
* **Flow'u çatallamak** — 58 filtre çağrı noktası, kart composable'ı içinde filtreleme, tek yazarlı
  3 001 commit/90 gün, ve Metrolist'ten port edilmiş kendi extractor'ı. Ürün hissi en iyi olan
  aday, bakım maliyeti en yüksek olan.
* **PipePipe'ı olduğu gibi çatallamak** — `master`'ın gitlink'i (`889b111e`) uzakta yok; `git clone
  --recursive` bugün hata veriyor. `v5.6.2` etiketi çalışıyor, ama bu "kontrolsüz force-push"
  davranışının bizim pinlerimiz için de süreceğini gösteriyor.
* **Extractor'ı çatallamak** — gerek yok. NewPipeExtractor/LibreTube pinini yükseltmek yeterli;
  `v0.27.0` örneği (PO-token API'sinin silinmesi) politika katmanının extractor tiplerine
  dokunmaması gerektiğinin kanıtı.

---

## 8. Where this contradicts the two earlier notes

These are corrections with dates, not disputes about method.

1. **"LibreTube — data route: **Piped API** + its own NewPipeExtractor fork for local feed"**
   (`unofficial-yt-clients.md`, comparison table and §1.1) is now **inverted**. All content reads go
   through `NewPipeMediaServiceRepository` (`api/NewPipeMediaServiceRepository.kt:391-435`), i.e. the
   extractor. Piped survives only as (a) object shapes (`PipedStream`, `PipedConfig`), (b) optional
   auth/sync (`PipedAuthApi`, `RetrofitInstance.kt:17` `pipedapi.kavin.rocks`), (c) importers. The
   practical consequence is large: LibreTube no longer inherits Piped's instance-death failure mode
   for *content*, only for *login/sync*.
2. **The `894ae97` pin is not a NewPipeExtractor commit** — it is a commit of
   `libre-tube/NewPipeExtractor` (fork created 2025-04-08, Maven coordinate
   `com.github.libre-tube:NewPipeExtractor`, `gradle/libs.versions.toml:64`). The first note's
   sentence is right in spirit; the coordinate matters if we ever try to resolve it ourselves.
3. **Flow's data route is neither Piped nor youtubei.js "the library".** It is a Kotlin InnerTube
   client ported from **Metrolist** (`utils/cipher/CipherDeobfuscator.kt:15`) that executes
   **YouTube.js's solver bundle** (`app/src/main/assets/solver/{meriyah,astring,yt.solver.core}.js`)
   through QuickJS (`quackjs` 0.1.4, `gradle/libs.versions.toml`). So MIT-licensed YouTube.js code
   *is* in Flow's APK, bundled as JS assets — relevant to licence notices (`unofficial-yt-clients.md`
   §2.4 discusses youtubei.js only as a library we might link).
4. **PipePipe's health numbers in the first note understate the work and hide a blocker.** The root
   repo shows 19 commits/90 d because it holds only scripts and submodule pins; the real code is
   `PipePipeClient` (240 commits/90 d, 114 163 lines) and `PipePipeExtractor` (107 commits/90 d,
   53 370 lines). And as of 2026-12-12 `master`'s client gitlink is unresolvable (§4.3).
5. **WizeStream's "1,037 contributors" is a fork artifact, and its "independent identity" is
   thinner than `UPSTREAM.md` implies**: the app module *contains* a 81 546-line copy of the
   NewPipeExtractor tree (`app/build.gradle.kts:330,411`), baseline tag `v0.28.8`.
6. Nothing in the earlier notes about **analytics** holds: I re-checked with word-boundary patterns
   after an initial false-positive sweep — **none of the five bundles Firebase, Crashlytics, Sentry,
   Bugsnag, Amplitude or Mixpanel** (0 hits in `app/` and 0 in Gradle files for all five). The
   earlier note's claim that NewPipe has no SponsorBlock also still holds (0 files in
   `references/newpipe/app/src/main/java`).

---

## 9. Open questions the parent-control design still has to answer

These are the ones this comparison *creates* or *sharpens*; §8.4 of `parental-control-oss.md`
already lists the policy-model questions (PIN recovery, fail-closed store, L1 escape guard, L2
Device Owner) and they stand.

1. **What is the unit of policy enforcement — extraction or render?** PipePipe shows extraction works
   (`applyBlocking`). If eytb chooses render-time (Flow, WizeStream route), we inherit "a new screen
   is a new bug". Recommend: *extraction-level for lists, plus a fail-closed decorator at the data
   facade as belt-and-braces*, and a test that enumerates every method returning items.
2. **Does the allowlist also gate the *player*?** A channel URL can be reached by intent, deep link,
   share sheet, notification, queue item or "related" from a permitted video. Every entry point must
   resolve to a channel id before playback; that is a resolver, not a filter.
3. **What happens to a channel that gets renamed/re-uploaded?** Policy is on `UC…` ids (correct), but
   the parent UI shows names — we need a refresh path that keeps ids stable when the display name
   changes (and a rule for channels that vanish).
4. **Whose clock is the budget on?** All five already avoid wall-clock for internals (Flow's
   `AwayClock` explicitly uses `elapsedRealtime` "so that changing the phone's time can't shorten
   it", `applock/AppLockPolicy.kt:26-31`). We need the same for budgets plus a reboot anchor and a
   multi-profile split.
5. **Do we keep downloads?** Offline playback bypasses every server-side check but is the easiest
   thing to police (it is our own queue). Decide whether downloads count against the budget while
   playing offline, and whether the parent can pre-approve a downloaded set.
6. **SponsorBlock/DeArrow: yes or no?** Four of five have them; both add third-party network calls
   and, for SponsorBlock, a `CC BY-NC-SA` data licence that the first note flagged as a commercial
   blocker. DeArrow is user-generated titles — a moderation surface for a child app.
7. **What do we do with the non-YouTube services we fork in?** PipePipe has 2 (BiliBili, NicoNico),
   NewPipe 4, WizeStream **11** (it ships Odysee, Vimeo and RSS extractors too) — measured from the
   `services/` directories, not the READMEs. Removing them is cheap at fork time and expensive at every future merge. Decide
   once: hide them behind a build flag (keeps merges clean) rather than deleting the code.
8. **Does the parent UI replace the app, or sit beside it?** All five are single-activity apps with a
   bottom bar; a PIN-gated parent *mode* (WizeStream's `KidsMode.requiresParentAccess` pattern) is a
   smaller diff than a second app, but a child holding a device with a "Settings" tab is exactly the
   tamper surface `parental-control-oss.md` §4 describes.

---

## 10. Sources

**Primary — GitHub REST API, 2026-12-12** (`gh api`): `repos/{owner}/{repo}` for licence, stars,
`pushed_at`, `created_at`, `open_issues_count`; `commits?since=2026-09-13&per_page=100&page=n` for
90-day counts and authorship sums; `releases` / `releases/tags/{tag}` for versions and dates;
`compare/{a}...{b}` for churn (300-file cap noted); `contributors?per_page=1&anon=1` (Link header)
for contributor counts; `git/trees/{tag}` and `git/trees/{sha}` for submodule gitlinks;
`commits/{sha}` used to prove `889b111e` does not exist (HTTP 422).

**Primary — clones under `references/`** (all `--depth 1`), with the pins in §1:
`newpipe`, `libretube`, `flow`, `pipepipe` (+ `pipepipe/PipePipeClient`, `pipepipe/PipePipeExtractor`),
`wizestream`, and the pre-existing `newpipeextractor`.

**Files quoted most** (line numbers as of the pins above):
`newpipe/gradle/libs.versions.toml:78,160`;
`newpipe/app/src/main/java/org/schabi/newpipe/util/ExtractorHelper.java:77,139,200`;
`…/fragments/list/BaseListInfoFragment.java:203,227`; `…/info_list/InfoListAdapter.java:126`;
`…/player/PlayerService.java:54`.
`libretube/gradle/libs.versions.toml:14,64`; `libretube/app/build.gradle.kts:169`;
`libretube/app/src/main/java/com/github/libretube/api/MediaServiceRepository.kt:16,45`;
`…/api/NewPipeMediaServiceRepository.kt:391,432`; `…/api/obj/StreamItem.kt:23,31`;
`…/api/RetrofitInstance.kt:17,36`; `…/repo/LocalFeedRepository.kt:31-39`;
`…/services/AbstractPlayerService.kt:54`.
`pipepipe/.gitmodules`; `pipepipe/PipePipeClient/app/src/main/java/org/schabi/newpipe/util/ServiceHelper.java:321-346`;
`pipepipe/PipePipeClient/…/util/LoginSessions.kt:78`;
`pipepipe/PipePipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/InfoItemsCollector.java:127,179`;
`…/extractor/StreamingService.java:592`; `…/search/SearchExtractor.java:116`.
`wizestream/UPSTREAM.md`; `wizestream/app/build.gradle.kts:330,411`;
`wizestream/app/src/main/java/org/schabi/newpipe/profiles/KidsMode.kt:13,21,33`;
`…/profiles/ProfileManager.kt`; `…/util/ContentBlockingHelper.java:26,491,545`; `wizestream/docs/plugins.md`.
`flow/app/src/main/java/io/github/aedev/flow/innertube/models/YouTubeClient.kt:105,113,115`;
`…/innertube/InnerTube.kt`; `…/innertube/YouTube.kt`;
`…/utils/cipher/CipherDeobfuscator.kt:15,24`; `…/data/recommendation/FeedExclusions.kt:23`;
`…/data/contentfilter/aislist/AiListMatcher.kt:30`;
`…/ui/components/shared/card/VideoCardLookups.kt:52`; `…/app/src/main/assets/solver/*.js`;
`flow/gradle/libs.versions.toml` (quackjs 0.1.4).

**Secondary:** `AppLockPolicy.kt:26-31` (Flow, `AwayClock` on `elapsedRealtime`);
extractor release notes `v0.27.0` (2026-11-07) and `v0.27.1` (2026-11-10).

---

## 11. Verification notes (read before trusting a number)

1. **No extractor was executed.** Nothing here is a claim that any client plays video today; the
   earlier note already established that as the open verification step. All claims are about *code
   structure and repository state*.
2. **Churn measured through GitHub `compare` is capped at 300 files.** LibreTube's 208 is a true
   count (below the cap). NewPipe "≥300", PipePipe "1 042 file changes" (measured locally with
   `git log --numstat`, not `compare`), WizeStream "first 300 files", Flow "first 300 files".
   The LibreTube-vs-others gap is large enough that the cap cannot invert it.
3. **PipePipe's numbers come from its submodules, not the root repo.** The root's 19 commits/90 d is
   misleading on its own; §2.2 uses client+extractor.
4. **`git clone --depth 1` cannot prove that a *branch* contains a commit**, so the "`889b111e` does
   not exist" claim rests on two independent checks: `git fetch --depth 1 origin 889b111e` →
   `upload-pack: not our ref`, and the REST API's 422 "No commit found for SHA".
5. **The 52-day window (2026-10-21 → 2026-12-12) was chosen** because it is the shortest window that
   contains at least one release of every project and stays under 100 API pages for Flow.
6. **Seam ratings are my judgement**, stated as such; the underlying facts (call-site counts: 58 for
   `FeedExclusions`, 246 for `KidsMode`, 28 for `applyBlocking`, 63 for `.instance`) are measured
   with `grep -c` on the pinned trees and are the numbers to argue with.
