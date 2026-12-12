# Ticket 07 — Playback on Media3: DASH-only streams, background service, resume, error mapping

**Status.** Research note. No application code written, no build file touched, no Gradle run.
**Checked:** 2026-12-12 (UTC). **Today's stable Media3: `1.11.1`.**
**Feeds:** `.scratch/eytb-v1/issues/07-feed-ve-oynatici.md`, ADR-0001 (fail-closed gate), ADR-0002
(thin app on a versioned extractor), spec §"Çocuk: izleme" (stories 17–22, 27–28) and §"Sınırın kendisi" (29–36).

**Method.** Three kinds of evidence, each labelled where it appears:

* **Read**: the repo (`AGENTS.md`, `GLOSSARY.md`, ADR-0001/0002, `spec.md`, issue 07, the two prior
  research notes, `:gate`/`:policy` sources) and `references/` (`libretube` 1.9.2, `flow` 1.11.0,
  `wizestream` 1.11.1, `newpipe` 2.19.1 ExoPlayer **2**, `newpipeextractor` v0.27.1). Every structural
  claim below carries `path:line`.
* **Library sources**: I read the Media3 `1.11.1` source jars straight from Google's Maven
  (`media3-exoplayer`, `-session`, `-common`, `-datasource`, `-ui`, `-ui-compose`,
  `-ui-compose-material3`, `-exoplayer-dash`) plus the release notes page. Citations of the form
  `media3-session:1.11.1 androidx/media3/session/X.java:NN` are reproducible with that jar.
* **Measured**: a headless JVM probe (plain `javac`/`java`, JDK 21, no Gradle, no emulator) that ran
  NewPipeExtractor v0.27.1 exactly as `canary/` does and printed the parsed stream parameters, then
  issued real HTTP range requests. Same method as `docs/research/extractor-spike.md`; scratch lived in
  `~/.cache/eytb-res/` (outside the repo) and was deleted afterwards. Numbers below are from
  2026-12-12 15:04–15:10 UTC.

---

## TL;DR

| Decision | Choice | Why (one line) |
|---|---|---|
| Media3 version | **1.11.1** (stable, 2026-09-10). Do not ship `1.12.0-rc01` yet (RC since 2026-11-25) | Verified current on Google Maven on 2026-12-12; 1.12 raises Gradle minSdk to 24 (our 26 is fine either way) |
| audio+video pairing | **Two one-representation DASH sources, merged with `MergingMediaSource(true, true, video, audio)`** — each from `YoutubeProgressiveDashManifestCreator` in the extractor we already depend on | The extractor's own MPD URL **does not exist** (`getDashMpdUrl()` = "", measured); raw `ProgressiveMediaSource` on a googlevideo URL is the throttled path; `MergingMediaSource` is **not** deprecated |
| Why not HLS-only | HLS is real today (`getHlsUrl()` → 200, `VOD`, `ENDLIST`, 144p–2160p ladder, measured) — keep it as the **last fallback**, not the primary | Single `MediaItem`, zero merging, but nobody in `references/` uses it as primary and our canary does not assert it |
| Why not muxing | **No.** Muxing is a download concern (spec: Media3 `Transformer`, else NewPipe `Mp4FromDashWriter`). Playback needs no muxer | Two renderers, one timeline |
| Background | `MediaSessionService` + `MediaSession` + **built-in `DefaultMediaNotificationProvider`**. No `PlayerNotificationManager` | Media3 starts/updates/stops the FGS itself, including the `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK` argument |
| Compose surface | **`PlayerView` (media3-ui) inside `AndroidView`** for v1 | `media3-ui-compose` exists but is `@UnstableApi` (one overload `@ExperimentalApi`) **and** drags Compose BOM `2026.05.00` against our `2025.10.01` |
| Resume | **Room**, same row as watch history, written by a **~10 s tick while playing** + on pause/end/task-removed | Flow/LibreTube save event-only; with **günlük bütçe** a killed process must not refund minutes, so a ticker is required anyway |
| Stream expiry | **6 h** (`expire` = now + 21598 s, measured twice, on audio, video and HLS). Never persist URLs; re-resolve through the gate on every play/resume | A resume the next day is always a *re-extraction*, never a stale URL |
| Auto-advance | **Structurally impossible**: one `MediaSource`, no timeline. Later queues only via a gate-calling `MediaSource.Factory` | `ConcatenatingMediaSource` *is* deprecated (see §1.4) |
| Manifest | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, service with `foregroundServiceType="mediaPlayback"` | Exact list in §"Manifest" |

---

## 1. Playing separate audio + video tracks

### 1.1 What the extractor actually hands us (measured, not assumed)

`docs/research/extractor-spike.md` established "DASH-only, no muxed stream". Two of its consequences
needed pinning down before choosing an API. Probe, video `jNQXAC9IVRw` and `aqz-KE-bpKQ`:

```
video=jNQXAC9IVRw  muxed=0  videoOnly=5   audio=5   hls=true
DASH MPD URL       (null/empty)                       <-- getDashMpdUrl() returns ""
audio url          206 audio/mp4  content-range: bytes 0-1023/117526   mime=audio/mp4 itag=139
                    expire=1797098869  ttl=21598s = 6.00h   has_pot=false  has_sig=true
videoOnly url      206 video/mp4  content-range: bytes 0-1023/433081    mime=video/mp4 itag=133
                    expire=1797098869  ttl=21598s = 6.00h
ranges (jNQ)       video init=0-738 index=739-806   audio init=0-731 index=732-787
durations (jNQ)    audio dur=19.133  video dur=18.933   (≈200 ms apart)
HLS master         (jNQ) 200 application/vnd.apple.mpegurl, 22 lines, audio group "233"/"234", VTT subs
                   (aqz) 200, ladder 144p 240p 360p 480p 720p 1080p 1440p 2160p
HLS media playlist (jNQ) 200, VOD, #EXT-X-ENDLIST, TARGETDURATION 7, 11 lines
                   (aqz) 200, VOD, #EXT-X-ENDLIST, 251 lines
aqz ladder         18 video rungs (MP4/AVC **and** WebM/VP9 incl. 2160p60 itag 315), 5 audio rungs
extraction         1.6–1.9 s
```

Four facts that decide §1:

1. **There is no DASH manifest URL.** `StreamExtractor.getDashMpdUrl()` defaults to `""`
   (`references/newpipeextractor/.../stream/StreamExtractor.java:293-295`) and YouTube does not
   override it (no `getDashMpdUrl` in `services/youtube/`). The premise "the extractor also gives us an
   MPD URL" is **false for v0.27.1**; any design that starts from `mpdUrl` starts from nothing.
2. **The single-track URLs are plain range-served files, not segments.** `206` + `content-range:
   bytes 0-1023/117526` on a URL carrying `mime=audio/mp4`, `clen`, `dur`, `sig`/`lsig`. So yes, you
   *can* hand them to `ProgressiveMediaSource` — the format is never the problem. Throughput is (next).
3. **The extractor exposes the SIDX byte ranges** (`getInitStart/End`, `getIndexStart/End` on
   `VideoStream`/`AudioStream`, `.../stream/VideoStream.java:394-424`), so a *from-scratch* MPD could
   be built. But we don't have to: the extractor publishes a generator (§1.3).
4. **HLS exists, is VOD, and is one URL.** `getHlsUrl()` is non-empty for both videos, the master
   playlist is `200`, the media playlist is `#EXT-X-PLAYLIST-TYPE:VOD` with `#EXT-X-ENDLIST` (11 lines
   for the 19 s clip, 251 for the 10-minute film), and the 4K film's HLS ladder covers 144p–2160p. This
   is a genuinely playable single-`MediaItem` source
   today. It is also the surface *no one in `references/` trusts*: NewPipe's `StreamExtractor`
   javadoc says the frontend has no HLS support and asks to be proven wrong
   (`StreamExtractor.java:297-303`); LibreTube uses HLS only as the last fallback, behind a custom
   parser (`libretube/.../services/OnlinePlayerService.kt:313-322`) that only adds audio *role flags*
   for dubs (`libretube/.../util/YouTubeHlsPlaylistParser.kt:33-60`).

### 1.2 The four options, priced

| | Approach | Cost | Risk |
|---|---|---|---|
| **(a)** | Feed the extractor's MPD URL to `DashMediaSource` | none | **Impossible**: the URL does not exist (§1.1.1) |
| **(a′)** | Generate an MPD ourselves (`SegmentBase`+`indexRange`) and feed it to `DashMediaSource` | ~200 lines XML builder, plus a byte-range correctness story | Doable (ranges are present), but it is exactly what LibreTube's `DashHelper.kt:28-219` and Flow's `AdaptiveDashManifest.kt` already do at ~200 lines each; the ladder also has to be filtered for HDR/codec support |
| **(b)** | Two `ProgressiveMediaSource`s + `MergingMediaSource` | ~10 lines | **YouTube throttles sequential progressive GETs** — Flow's `ProgressiveDashManifest` exists only to avoid "one throttled GET" (`flow/.../resolver/ProgressiveDashManifest.kt:15-18`), and NewPipe's data source has a flag documented as "must be *not* enabled on streams which are using a `ProgressiveMediaSource`, as it will break playback for them" (`newpipe/.../datasource/YoutubeHttpDataSource.java:160-173`) |
| **(b′)** | **One-representation MPD per track** (`YoutubeProgressiveDashManifestCreator`) → two `DashMediaSource` → `MergingMediaSource` | ~30 lines, no XML by hand | Depends on one public extractor helper staying public; no other risk observed — this is NewPipe's production path |
| **(c)** | Mux to one MP4 at play time | days | Wrong layer entirely; introduces a mandatory mux delay before first frame |

**(b′) is the recommendation.** It is not my invention: it is verbatim what NewPipe does for exactly
this stream shape — `YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(url, itagItem,
duration)` (`.../dashmanifestcreators/YoutubeProgressiveDashManifestCreator.java:80-108`), called at
`newpipe/.../player/resolver/PlaybackResolver.java:455-470`, with an explicit fallback to
`ProgressiveMediaSource` when manifest generation throws. Flow independently builds the same
one-representation manifest (`flow/.../resolver/ProgressiveDashManifest.kt`,
`AdaptiveDashManifest.kt:35-36` requires `indexStart >= 0 && indexEnd > indexStart`).

The helper is **in our dependency, on the public API**, and it consumes `ItagItem` — which we must
*not* leak into `:gate` (see the closing section).

### 1.3 API shape in current Media3 (1.11.1)

```
// per track, from the extractor (no network beyond the extraction we already did)
YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(url, itagItem, durationSeconds): String  // MPD text
DashManifestParser().parse(baseUri, ByteArrayInputStream(mpdText)): DashManifest
DashMediaSource.Factory(dataSourceFactory).createMediaSource(manifest, mediaItem): DashMediaSource
    // media3-exoplayer-dash:1.11.1 androidx/media3/exoplayer/dash/DashMediaSource.java:345
MergingMediaSource(true /*adjustPeriodTimeOffsets*/, true /*clipDurations*/, videoSource, audioSource)
    // media3-exoplayer:1.11.1 .../source/MergingMediaSource.java:157
exoPlayer.setMediaSource(mergingSource, startPositionMs)   // ExoPlayer.java:1578
```

Two details that bite:

* `clipDurations = true` matters here: the measured audio is 19.133 s and the video 18.933 s. The
  4-arg `MergingMediaSource(true, true, …)` is what Flow uses for the same pairing
  (`flow/.../resolver/VideoPlaybackResolver.kt:183`) and what `MergingMediaSource` documents as
  "clip the durations … to match the shortest" (`MergingMediaSource.java:141-150`).
* Merging requires **equal period counts**; each generated MPD has exactly one period, so fine
  (`MergingMediaSource.java:47-50`).

`DashMediaSource` and `MergingMediaSource` are `@UnstableApi`, so the playback module needs
`@OptIn(UnstableApi::class)` — that is normal for every Media3 player in `references/`.

### 1.4 Deprecations: what is actually deprecated

The brief said "`MergingMediaSource` is deprecated in some versions". **It is not.** In 1.11.1 it is
`@UnstableApi` and otherwise unannotated (`MergingMediaSource.java:50-58`), all four constructors are
public (`:110,:123,:136,:157`), and it appears in the *current* release notes as a fix target: 1.12.0
"Fix bug that tracks are reset too often when using `MergingMediaSource`" and 1.11.0 "Report
`MediaSourceEventListener` events from secondary sources in `MergingMediaSource`" (release notes
2026-11-25 / 2026-08-05). So: actively maintained, not deprecated.

What **is** deprecated, and is probably the source of the confusion:

| Symbol | Status in 1.11.1 | Replacement |
|---|---|---|
| `ConcatenatingMediaSource` | `@Deprecated` (`.../source/ConcatenatingMediaSource.java:60`) | `ConcatenatingMediaSource2`, or better: `Player.setMediaItems` / `setMediaSources` |
| `MediaItem.Builder.setSubtitles` | `@Deprecated` (`common/MediaItem.java:426`) | `setSubtitleConfigurations` |
| `MediaItem.Builder.setLive{Target,MinOffset}Ms` | `@Deprecated` (`MediaItem.java:507-520`) | `setLiveConfiguration(...)` |
| `Callback.onPlaybackResumption(session, controller)` (2-arg) | `@Deprecated` (`session/MediaSession.java:2048-2057`) | the 3-arg `onPlaybackResumption(..., isForPlayback)` (`:2105-2108`), whose default delegates back to the deprecated one |
| `PlayerNotificationManager` | not deprecated, but **not the recommended path** (`media3-ui`) | `MediaSessionService`'s built-in `MediaNotification.Provider` |
| `ExoPlayer.summary` / `MediaItem.localConfiguration` | not deprecated | — |

One more thing to know before designing a queue: `DefaultMediaSourceFactory` asserts
`checkNotNull(mediaItem.localConfiguration)` (`.../source/DefaultMediaSourceFactory.java:534`) — a
`MediaItem` without a URI is an NPE at `prepare()`, not a silent skip. That is a *feature* for §6.

---

## 2. Background playback + notification

### 2.1 Minimal correct setup (1.11.1)

**Service** — extend `MediaSessionService`, override `onGetSession(ControllerInfo)` to return the one
session (`MediaSessionService.java:338`). Nothing else is mandatory.

**Session** — `MediaSession.Builder(context, exoPlayer).setId("eytb").setCallback(cb)
.setSessionActivity(pendingIntentToPlayerActivity).build()` (`MediaSession.java:321,340,304,550`).
`setSessionActivity` is what makes the notification tap land in our player screen — for eytb that
screen must itself go through the gate, so this is a security-relevant line, not cosmetics.

**Notification** — do *not* write one. `MediaSessionService` posts and updates a `MediaStyle`
notification itself via `MediaNotification.Provider`; the default provider is fine and only needs
localisation:

```
DefaultMediaNotificationProvider.Builder(this)
  .setNotificationId(N)
  .setChannelId(CHANNEL_ID)              // channel created by the provider, API 26+
  .setChannelName(R.string.playback_channel_name)
  .build()
setMediaNotificationProvider(provider)   // protected final, @UnstableApi (MediaSessionService.java:891)
```

It ships play/pause/prev/next actions (`DefaultMediaNotificationProvider.java:66-78`), and you
override the four drawables by *resource name* (`media3_icon_play`, `media3_icon_pause`,
`media3_icon_previous`, `media3_icon_next`, `media3_notification_small_icon`) — no code.

**Foreground service:** you never call `startForeground()` yourself.
`MediaNotificationManager.startForeground` calls
`ContextCompat.startForegroundService(...)` and then `Util.setForegroundServiceNotification(..., ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, "mediaPlayback")`
(`media3-session:1.11.1 .../MediaNotificationManager.java:532-542`). Consequences:

* The type is passed **explicitly**, so the manifest declaration is not optional (§2.3).
* `startForeground` happens when playback starts, i.e. **the crash, if the manifest is wrong, happens
  on the first play, not at launch**.
* `MediaSessionService` keeps itself in the foreground for `DEFAULT_FOREGROUND_SERVICE_TIMEOUT_MS =
  600_000` after pause/stop/error (`MediaSessionService.java:186,660`). So "process alive 10 min after
  pause" is library behaviour — and, importantly, "watched time" must key off `Player.isPlaying`,
  never off service liveness.

**Audio focus and routing** are the app's job, not the session's:
`ExoPlayer.Builder.setAudioAttributes(AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_MOVIE), handleAudioFocus = true)`
(`ExoPlayer.java:811`) and `setHandleAudioBecomingNoisy(true)` (`:858`). `setWakeMode(C.WAKE_MODE_NETWORK)`
(`:839`) costs `WAKE_LOCK`; the FGS already keeps the CPU alive while playing, so take it only if
screen-off playback tests show stalls.

**Task removal:** the default `onTaskRemoved` keeps playing if `isPlaybackOngoing() && isAnySessionPlaying()`,
otherwise pauses and stops (`MediaSessionService.java:753-767`). For story 18 ("sound continues when I
switch apps") that is already correct; for "swipe away from recents" you may override and always call
`pauseAllPlayersAndStopSelf()` (`:715`).

### 2.2 What the player service must *not* do

NewPipe's `PlayerService` shows the anti-pattern: it extends `MediaBrowserServiceCompat`, keeps the
notification by hand, and carries comments about `startForegroundService()` being called without a
following `startForeground()` forcing a crash
(`newpipe/.../player/PlayerService.java:115-168`). LibreTube's manifest shows the shape that works
with Media3 (`libretube/app/src/main/AndroidManifest.xml:417-425`).

### 2.3 minSdk 26 vs targetSdk 36 — exact failure modes

Verified against the Android 14 behaviour-change page (fetched 2026-12-12):

| Omission | What fails, when |
|---|---|
| No `android:foregroundServiceType` on the service | `MissingForegroundServiceTypeException` **from `startForeground()`** — first play crashes. ("If an app that targets Android 14 doesn't define types for a given service, the system will raise `MissingForegroundServiceTypeException` upon calling `startForeground()`") |
| Type declared, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` not declared | `SecurityException` on `startForeground()`. ("If you call `startForeground()` without declaring the appropriate foreground service type permission, the system throws a `SecurityException`") |
| `FOREGROUND_SERVICE` not declared | FGS refused since API 28 — also called out in Media3's own javadoc: "Apps targeting SDK_INT >= 28 must request the permission, FOREGROUND_SERVICE" (`MediaSessionService.java:816-818`, repeated at `:849`) |
| `POST_NOTIFICATIONS` not granted (API 33+) | Playback continues; the **notification is invisible** (it still shows in the system Task Manager). Story 18 silently breaks. Must be requested at runtime, before the first play |
| `targetSdk 35+` starting the FGS from `BOOT_COMPLETED` | Not allowed for `mediaPlayback` (FGS type reference, fetched 2026-12-12). eytb has no boot playback, so this is only a "don't add it later" note — hence **no** `RECEIVE_BOOT_COMPLETED` |

`mediaPlayback` has **no runtime prerequisites** in the type table (unlike e.g. `camera`), so nothing
extra to request at runtime besides `POST_NOTIFICATIONS`.

Media3 also exposes `MediaSessionService.Listener.onForegroundServiceStartNotAllowedException()`
(API 31+, `MediaSessionService.java:170-178`) for the case where playback is asked to start while the
app is in the background (Android 12+ FGS launch restriction). eytb only starts playback from its own
foreground UI, but the listener should be wired to a user-visible message rather than a crash.

---

## 3. Compose integration: `PlayerView` vs `media3-ui-compose`

### 3.1 What exists in 1.11.1

`media3-ui-compose` and `media3-ui-compose-material3` **do exist** and first appeared at 1.11.0
(Maven metadata, checked 2026-12-12). Contents (sources read):

* `androidx.media3.ui.compose.PlayerSurface(player, modifier, surfaceType)` — `@UnstableApi`
  (`ui-compose:1.11.1 .../compose/PlayerSurface.kt:57`), internally an `AndroidView` wrapping a
  `SurfaceView`/`TextureView`, with a SurfaceSyncGroup workaround on API 34 (`:90-105`).
* `androidx.media3.ui.compose.ContentFrame(player, modifier, surfaceType, contentScale, …)` —
  `@UnstableApi` (`.../compose/ContentFrame.kt:57`).
* `androidx.media3.ui.compose.material3.Player(player, modifier)` — `@UnstableApi`
  (`ui-compose-material3:1.11.1 .../material3/Player.kt:61`); the **customisable** overload
  (`topControls`/`centerControls`/`bottomControls`/`errorOverlay`) is `@ExperimentalApi` with a
  literal `TODO: b/490015547 - Move to stable/unstable` in the source (`Player.kt:100`).
* State holders: `rememberPlaylistState`, `rememberCurrentMediaItemState`, `rememberErrorState`,
  `rememberPresentationState`; plus `MiniController`, `ProgressSlider`, `ErrorText`, `ErrorOverlay`.

### 3.2 The blocking problem is dependency coupling, not quality

`media3-ui-compose-material3:1.11.1`'s POM imports **Compose BOM `2026.05.00`** and
`kotlinx-coroutines-guava 1.9.0`. This repo pins `composeBom = "2025.10.01"`
(`gradle/libs.versions.toml:9`). Gradle will resolve the *newer* concrete Compose artifacts that
media3's POM brings while the rest of the app stays on the 2025.10 BOM — the classic mixed-Compose
runtime failure. Adding `media3-ui-compose` therefore implies bumping the Compose BOM (current is
`2026.12.00`), which is a separate, testable change with its own risk (Material3 major/minor drift).

`media3-ui:1.11.1` (the Views module) depends on media3-common, `kotlin-stdlib`, `annotation` and
`recyclerview 1.3.0` — **zero Compose dependencies**. It composes cleanly with the existing BOM.

### 3.3 Recommendation

**v1: `PlayerView` inside `AndroidView`,** driven by a `MediaController` (the `Player` interface), not
by `ExoPlayer` directly. `PlayerView` is the stable, "familiar player" surface (story 17), gives the
controller, time bar, buffering spinner, subtitle view and surface handling for free, and adds no
Compose coupling. The `media3-ui-compose` path becomes attractive once we (a) bump the BOM, and (b)
accept `@UnstableApi` churn on the *one* file that also holds PiP — but nothing in the design below
depends on which one we pick, because both consume a `Player`.

Known pitfalls, each with a mitigation:

| Pitfall | Mitigation |
|---|---|
| `AndroidView`'s `factory` lambda identity changing → view recreated mid-playback | Build the factory once (`remember`), pass the *controller* through `update = { it.player = controller }` |
| Releasing the player in a composable that leaves the composition (rotation) kills background playback | The player lives in the **service**; the composition only holds a `MediaController` and must not stop playback in `onDispose` |
| `PlayerView.player` left set after the view dies → leaks the surface | `DisposableEffect` releasing the controller and nulling `player`, *not* releasing the service session |
| `SurfaceView` does not participate in Compose transforms (no `graphicsLayer` rotation/scale/rounded clip) | Keep decorative transforms off the video; if a transform is genuinely required, `surface_type="texture_view"` (documented alternative, `PlayerView.java:157-165`), at extra GPU cost |
| `SurfaceView` inside a `LazyColumn`/scrolling sheet | Never. Player screen is a fixed full-screen destination |
| PiP later | `android:supportsPictureInPicture="true"` + `configChanges="orientation|screenSize|smallestScreenSize|screenLayout"` on the activity, `setPictureInPictureParams` with the video aspect ratio from `PresentationState`/`videoSize`; keep `SURFACE_TYPE_SURFACE_VIEW`. PiP with Compose navigation works but the player destination must survive the activity's `onPictureInPictureModeChanged` (details **unverified** — must be tested on device) |
| Rotation recreating the activity and re-extracting streams | Player state (and the resolved source) lives in the service; the activity only re-attaches a controller |

---

## 4. Resume position

### 4.1 What the two closest analogues do

* **LibreTube**: saves on `onIsPlayingChanged(false)`, on `STATE_ENDED`, and 50 ms after
  `onDestroy`; writes to Room via the user-data repository
  (`libretube/.../services/AbstractPlayerService.kt:79-110,454-458,497-511`;
  `.../helpers/PlayerHelper.kt:834-855`). No timer.
* **Flow**: an explicit design note — "Saves where podcasts and other long tracks stop, on the
  player's own events: a pause, leaving the track, and the service going away. **No timer runs**"
  (`flow/.../player/MusicResumeTracker.kt:22-25`), plus a continue-watching rule of 3 % ≤ position ≤
  90 % (`flow/.../data/local/ContinueWatchingRule.kt:27-28`, used at `:9,:14`).

Event-only saving is *fine when resume is a nicety*. **It is not fine for eytb**, because of ADR-0001
plus the **günlük bütçe**: a process killed 40 minutes into a video would lose both the position and
40 minutes of consumption, i.e. killing the app refunds budget. The spec forbids that class of bypass
(§"Sınırın kendisi"). So the ticker is not a resume feature; it is the budget's integrity mechanism,
and resume rides along for free.

### 4.2 Recommendation

* **Store in Room**, one row per `videoId` in the watch-history table that the spec already requires
  ("İzleme geçmişi tutulur ve yalnızca izin verilen içerikten oluşur"), shaped
  `(videoId, channelId, title, thumb, durationMs, positionMs, watchedSecondsInCycle, updatedAt)`.
  DataStore is the wrong container: it is a single small document, and we need per-video rows plus the
  atomic pairing of position with consumed seconds. DataStore stays for policy config (PIN, allowlist,
  budget, schedule) where it already belongs.
* **Cadence:** while `isPlaying`, one coroutine reading `currentPosition` every **10 s** and writing
  `(positionMs, watchedDeltaSeconds)` in **one transaction**. Plus an immediate flush on
  `PAUSED`, `STATE_ENDED`, `onPositionDiscontinuity` (media-item change), `onTaskRemoved`, and
  `onDestroy`. 10 s bounds both the loss (≤10 s of position) and the budget leak (≤10 s of time);
  it is also ~360 writes/hour, which Room handles without journal pressure.
* **Never** persist stream URLs or `MediaItem`s. Persist `videoId` + position only; the URL is
  rebuilt through the gate at play time (§5.3).
* **Restore** with `setMediaSource(source, startPositionMs)`, and — for the notification/system
  play-after-death path — implement
  `MediaSession.Callback.onPlaybackResumption(session, controller, isForPlayback)` returning
  `MediaItemsWithStartPosition` (`session/MediaSession.java:2105-2108`). Its default delegates to the
  deprecated 2-arg overload, which fails with `UnsupportedOperationException` (`:2048-2057`), so **by
  default a dead process cannot be resurrected from the notification** — a safe default; if we
  implement it, the resolution inside must go through the gate (it is an entry surface, story 30).
* **Rounding trap:** `PolicyEngine.recordWatch(watched: Minutes)`
  (`policy/src/main/kotlin/dev/eytb/policy/PolicyEngine.kt:97-104`) takes whole minutes and
  `BudgetLedger.record` ignores `Minutes.ZERO` (`BudgetLedger.kt:22-24`). A 10 s tick would therefore
  record nothing forever. The ticker must accumulate seconds and call `recordWatch` with whole minutes
  as they accrue, keeping the sub-minute remainder in the same Room row (or `:policy` should move to
  seconds — an open question, §"Open questions").

---

## 5. Error handling that never looks like permission

### 5.1 What Media3 reports

`Player.Listener.onPlayerError(PlaybackException e)`; `e.errorCode` / `e.errorCodeName`
(`common/PlaybackException.java:468`) plus `cause`. Relevant codes for us (same file):

| Code | Constant | Our reading |
|---|---|---|
| 2001 / 2002 | `ERROR_CODE_IO_NETWORK_CONNECTION_FAILED` / `…_TIMEOUT` | **Network** — retry-able, say "bağlantı yok" |
| 2004 | `ERROR_CODE_IO_BAD_HTTP_STATUS` | Needs the HTTP status (below) |
| 2005 | `ERROR_CODE_IO_FILE_NOT_FOUND` | Fetch gone (404) — treat like expired |
| 3002 | `ERROR_CODE_PARSING_MANIFEST_MALFORMED` | Our generated MPD or the extractor drifted — technical, not permission |
| 4004 / 4005 | `ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES` / `…_UNSUPPORTED` | Codec rung too heavy (a 2160p60 VP9 on an arm64 tablet is the realistic case) — pick a lower rung |
| **−4** | **`ERROR_CODE_PERMISSION_DENIED`** | **Trap.** This is "a command was not allowed", *not* our gate. It must never reach the "izin yok" UI |
| −105 | `ERROR_CODE_PARENTAL_CONTROL_RESTRICTED` | Same trap, and the name actively misleads. Never map to policy denial |
| −102 | `ERROR_CODE_AUTHENTICATION_EXPIRED` | Unused (no accounts), but *not* URL expiry — do not fold it in |
| 1003 | `ERROR_CODE_TIMEOUT` | Network/timeout |

### 5.2 Distinguishing "network" from "URL expired"

Googlevideo answers an expired/invalid signature with **403** (and 410 for removed content). Media3
funnels any non-2xx through `HttpDataSource.InvalidResponseCodeException`, which carries
`public final int responseCode` and always sets `ERROR_CODE_IO_BAD_HTTP_STATUS`
(`media3-datasource:1.11.1 .../HttpDataSource.java:413-460`, thrown at
`.../DefaultHttpDataSource.java:400-406`). The class is **package-private**, so the status must be
obtained one of two ways:

1. **Preferred:** our own `HttpDataSource.Factory` decorator that catches `HttpDataSourceException`,
   reads the message/`cause` chain, and rethrows a *domain* exception (`StreamExpired`, `StreamGone`)
   before ExoPlayer wraps it. This keeps classification in one tested place.
2. Pragmatic fallback: match `errorCode == 2004` and look for `"Response code: 403"` /
   `"Response code: 410"` in `e.message`/`cause.message`. String matching on a third-party message is
   brittle — acceptable only as a stopgap.

The *expiry also throws before Media3 ever sees it*: `StreamInfo.getInfo()` / `getAudioStreams()` go
through the extractor's own HTTP stack, so an expired or 403-ing URL surfaces as
`HttpErrorException`/`ContentNotAvailableException` from the gate, not as a `PlaybackException`. Both
paths must end in the same "yeniden çözümle" state.

### 5.3 Quantifying `expire`

Measured twice, on two videos, on audio, video-only and the HLS manifest:

```
expire=1797098869   now=1797077271   ttl=21598 s = 6.00 h     (jNQXAC9IVRw)
expire=1797098884   now=1797077286   ttl=21598 s = 6.00 h     (aqz-KE-bpKQ)
HLS  …/expire/1797099027/…          now=1797077427 → 21600 s = 6.00 h
```

**Six hours, uniformly.** Audio and video of the same video share the exact expiry second. The
`expire` value is inside the signature (`sparams=…,expire,…`), so it cannot be edited and re-signed;
the URL is simply dead afterwards.

What that means concretely:

* **Resuming "tomorrow" is always a re-extraction**, never a stored URL. A resume must be: read
  `videoId` + `positionMs` → `gate.streams(videoId)` → build a fresh source → `setMediaSource(src,
  positionMs)`.
* A playback session longer than 6 h is impossible anyway (battery/budget), but a *paused* session that
  is resumed after midnight is not: pause at 21:00, resume at 07:00, and the already-prepared URLs are
  stale. Two options: (i) treat any `expire - now < 0` as expired and re-resolve before resuming;
  (ii) proactively refresh when `expire - now < 30 min`. Since the streams are re-resolved at every
  play anyway (§4.2), the only thing needed is a guard on *resume after pause* — cheap and testable.
* **Never log or persist URLs** — they are signed, short-lived credentials for one video.
* Because the TTL is fixed at 6 h, we can test the expiry path deterministically: build a
  `VideoStreams` with `expire = now - 1` in a unit test and assert the mapping.

### 5.4 Error → UI mapping (the invariant)

Playback failures must never render as a permission outcome. Therefore the playback module exposes
**three disjoint states**, each with its own copy and its own colour:

| State | Source | UI (tr) |
|---|---|---|
| `Refused(reason: DenyReason)` | `ContentDenied` from `:gate` — `CHANNEL_NOT_ALLOWED`, `OUTSIDE_SCHEDULE`, `BUDGET_EXHAUSTED`, … | "Bu videoyu şu an izleyemezsin" + the specific reason + "ne zaman devam" (stories 22–23). Never a generic "hata" |
| `Unavailable(cause)` | extractor failure, 403/410, unsupported codec, malformed manifest | "Video şu an oynatılamıyor" + **"tekrar dene"**. Explicitly *not* a lock icon, not the parent-mode PIN sheet |
| `NetworkUnavailable` | 2001/2002/1003 | "İnternet yok" + otomatik yeniden deneme |

`ContentDenied` is a `RuntimeException` (`gate/src/main/kotlin/dev/eytb/gate/GatedContentSource.kt`),
which is exactly the wrong shape to let reach the player: it would be swallowed as a prepare error and
rendered as "technical failure". It must be caught at the service boundary and converted to `Refused`
*before* the player is touched (see the architecture section).

Two rules to write into the code review checklist: (1) no `PlaybackException` code is ever mapped to
`Refused`; (2) `Refused` is only ever constructed from a `DenyReason`.

---

## 6. Related videos and playlists: making auto-advance impossible

### 6.1 What Media3 gives you, and why we must not use it yet

Auto-advance is a property of the **player's timeline**, not of the UI: put N items in
`player.setMediaItems(...)`, and at the end of item *i* Media3 transitions to *i+1*
(`MEDIA_ITEM_TRANSITION_REASON_AUTO`), fires `onMediaItemTransition`, and prepares it. Adding items
we have not gated is therefore one `setMediaItems` away from a bypass of ADR-0001 — precisely the
"related video" hole the ADR was written about.

`ConcatenatingMediaSource` (the old way to glue sources) is `@Deprecated` in 1.11.1
(`.../source/ConcatenatingMediaSource.java:60`); its replacement is `ConcatenatingMediaSource2` or the
player's own playlist. Either way, the risk profile is identical: whatever is in the list will play.

### 6.2 The structural fix

Three layers, each of which alone would prevent the bypass, so a mistake in one is caught by the
others:

1. **One source, no timeline.** v1 calls `exoPlayer.setMediaSource(merged, startMs)` — a single
   `MediaSource` with a single period. There is no next item, therefore **no auto-advance is
   reachable**: the player cannot invent a successor. "Next video" is an explicit user tap that
   re-enters the gate.
2. **Media items carry no URL.** If a queue is ever added, `MediaItem`s built by the UI hold only
   `mediaId = videoId` and `MediaMetadata`; the URI never crosses the session boundary. The service
   installs a `MediaSource.Factory` (`ExoPlayer.Builder.setMediaSourceFactory`,
   `ExoPlayer.java:656`) whose `createMediaSource(item)` *only* knows how to answer `mediaId` — by
   calling `gate.streams(videoId)`. A `MediaItem` with a foreign URI hits
   `checkNotNull(localConfiguration)` in the default factory
   (`DefaultMediaSourceFactory.java:534`) and, in ours, is rejected outright. A controller therefore
   cannot inject a URL, and a queued item cannot skip the gate.
3. **Controller-side resolution is refused.** `MediaSession.Callback.onAddMediaItems`
   (`session/MediaSession.java:1958`) / `onSetMediaItems` (`:1970`) are where a `MediaController`
   (in-process UI, Bluetooth, Android Auto, a malicious app if the service were exported) asks the
   service to load something. Returning a failed future for anything that is not "the video the
   parent-approved session already resolved" closes that door. `onPlaybackResumption`
   (`:2105`) is the *resume from notification after process death* surface and must, if implemented,
   run the identical gate call — story 30 is exactly this.

Playlist/related surfacing itself stays where the spec put it: `gate.related(video)` already filters
by allowlist (`GatedContentSource.related`), so the UI may show those items; the player must treat the
list as *navigation targets*, never as a queue. If a playlist is ever played as a playlist, the list
handed to the player must be the **gate-filtered** output, and each item must still resolve through
layer 2 — belt and braces, because a future refactor could pass the unfiltered list by mistake.

Tests that pin this down (JVM, no emulator): (a) a fake `MediaSource.Factory` receives only
`mediaId`s the gate allowed; (b) a `MediaController`-originated `setMediaItems` with a URL-bearing item
is refused; (c) after `STATE_ENDED`, no prepare of a second item occurs (player has one period).

---

## eytb için öneri

Aşağısı, uygulayıcının yazacağı kodu tarif eder; hiçbir parçası bu raporda yazılmadı.

**Modül sınırı.** Yeni bir `:playback` Android modülü: servis, oturum, kaynak kurucu, hata eşleyici,
saat/tick defteri. `:gate` değişmez (yalnızca DTO genişler, aşağıya bak), `:policy` değişmez.
`:data-extractor` (bugün henüz yok, `gate/build.gradle.kts` yorumunda adı geçiyor) `ContentSource`'u
NewPipeExtractor üzerinde uygular ve `StreamInfo` → `VideoStreams` eşlemesini yapar; `:app` yalnızca
Compose ekranları + bir `MediaController` tutar. Kural: `:app` içinde `ExoPlayer`, `MediaSource` veya
extractor tipi **geçmez**; bunlar `:playback`'in içinde kalır.

**Oynatma akışı.** Kullanıcı feed'de bir videoya dokunur → oynatıcı ekranı açılır, `:app` servise
"şu videoyu hazırla" der (özel komut ya da servis üzerinde bir `suspend` fonksiyon) → servis IO
thread'inde `gate.streams(videoId)` çağırır. `Allowed` ise: `VideoStreams`'ten iki adet tek
representation'lı DASH kaynağı üretir (extractor'ın `YoutubeProgressiveDashManifestCreator`'ı ile
MPD metni, `DashManifestParser` ile parse, `DashMediaSource.Factory` ile kaynak), `MergingMediaSource`
ile birleştirir ve `setMediaSource(kaynak, resumeMs)` yapar. `Denied` ise oynatıcıya **hiç
dokunmaz**: reddi gerekçesiyle (`DenyReason`) oturum ekstrasına yazar, ekran bunu gösterir. Üçüncü
durum — extractor/ağ hatası — ayrı bir "şu an oynatılamıyor" durumudur ve **asla** ret gibi
görünmez. Kaynak üretimi başarısız olursa sırayla: (1) iki `ProgressiveMediaSource` + merge,
(2) tek `HlsMediaSource` (`getHlsUrl()`); her adım denenmiş ve hata kaydedilmiş olarak.

**Arka plan.** `PlaybackService : MediaSessionService`, tek `MediaSession`, gömülü
`DefaultMediaNotificationProvider` (kanal adı ve id ile). Uygulama `startForeground` çağırmaz;
Media3 oynatma başlarken çağırır. Bildirim eylemleri (oynat/duraklat/ileri/geri) varsayılan gelir.
`onTaskRemoved` varsayılanı yeterli; "recents'ten kaydırınca dursun" istenirse
`pauseAllPlayersAndStopSelf()`. Ses odağı `setAudioAttributes(..., handleAudioFocus = true)` ve
`setHandleAudioBecomingNoisy(true)` ile uygulama tarafında açılır.

**Kompozisyon.** `PlayerView` + `AndroidView`, `player = MediaController`. `AndroidView`'un
`factory`'si `remember` ile bir kez kurulur, `update` yalnızca controller'ı bağlar; `onDispose`
controller'ı bırakır, **oynatmayı durdurmaz** (oynatma servisin işi). `media3-ui-compose` bu sürümde
`@UnstableApi` ve Compose BOM'u 2026.05.00'a çekmeyi zorunlu kılıyor; BOM yükseltmesi ayrı bir iş
olarak duruyor. PiP sonraki tur: activity'ye `supportsPictureInPicture` + `configChanges`, video
oranı `videoSize`'dan.

**Devam.** Konum Room'da, izleme geçmişi satırının içinde. Oynatma sırasında 10 saniyede bir **tek
transaction'da** (konum, tüketilen saniye) yazılır; duraklatma, bitiş, `onTaskRemoved`, `onDestroy`
ek floş noktalarıdır. Bu ticker'ın asıl gerekçesi devam değil **günlük bütçe**: süreç öldürülünce
tüketim kaybolursa uygulamayı öldürmek bütçeyi geri verir (ADR-0001'in yasakladığı sınıf). URL asla
kalıcılaştırılmaz; `expire` altı saat olduğu için her devam bir yeniden çözümlemedir.

**Hata eşlemesi.** Üç ayrı durum: `Refused(DenyReason)` (yalnızca `ContentDenied`'dan), `Unavailable`
(403/410, extractor hatası, codec yetersizliği, bozuk manifest), `NetworkUnavailable` (2001/2002/1003).
`ERROR_CODE_PERMISSION_DENIED (-4)` ve `ERROR_CODE_PARENTAL_CONTROL_RESTRICTED (-105)` dahil hiçbir
`PlaybackException` kodu `Refused`'a eşlenmez — bu, kod incelemesinde aranacak iki kuraldan biri.
Bütçe oynatma sırasında biterse bu da `Refused(BUDGET_EXHAUSTED)`'dır ama "hata" değil "durunca ne
olacağını söyleyen" bir mesajdır (hikâye 22).

**İleri video.** Oynatıcıya tek `MediaSource` verilir; zaman çizelgesinde ikinci öğe yoktur, dolayısıyla
otomatik ilerleme **yapısal olarak** imkânsızdır. Bir kuyruk eklenirse: `MediaItem`'lar yalnızca
`videoId` taşır, URI sunucu tarafında (serviste) `MediaSource.Factory` içinde `gate.streams` ile
üretilir; `onAddMediaItems`/`onSetMediaItems` yabancı öğeleri reddeder; `onPlaybackResumption`
uygulanırsa aynı kapıdan geçer.

---

## `:gate` içindeki `VideoStreams` şeklini bozan şeyler

Bugünkü hâli (`gate/src/main/kotlin/dev/eytb/gate/ContentSource.kt`):
`VideoStreams(videoId, channelId, title, durationSeconds, audioUrl, videoUrl)`.

1. **Tek ses + tek video, seçim bilgisi yok.** Ölçüm: 5 (ve 4K videoda 18) video rung'u, 5 ses rung'u,
   MP4/AVC ve WebM/VP9 karışık. Hangi rung'un seçildiği ve *neden* seçildiği (codec, yükseklik, fps,
   itag) DTO'da yok; seçim `:data-extractor`'a sıkışır ve oynatıcı neyi oynattığını bilemez. Bir
   "kalite tavanı" (ör. ≤720p, AVC) politikası DTO'da temsil edilemiyor.
2. **`hlsUrl` yok.** Tek `MediaItem`'lık yedek yol (bugün gerçekten çalışıyor) DTO'da taşınmıyor.
3. **MPD üretmek için gereken alanlar yok.** `YoutubeProgressiveDashManifestCreator` `ItagItem`
   istiyor; `ItagItem`/`Stream` **extractor tipi** olduğu için `:gate`'e giremez (`gate/build.gradle.kts`
   bilinçli olarak extractor'sız ve Android'siz). Bu yüzden DTO, extractor'dan bağımsız alanlar taşımalı:
   `itag`, `mimeType`, `codecs`, `bitrate`, `width/height/fps`, `initStart/initEnd/indexStart/indexEnd`,
   `approxDurationMs`. Ölçüm bu alanların hepsinin extractor'dan **gerçekten geldiğini** doğruladı
   (`init=0-738 index=739-806` vb.).
4. **`expire`/`extractedAt` yok.** URL'nin altı saatlik ömrü DTO'da görünmüyor; "süresi geçmiş URL" ile
   "ağ hatası" ayrımı ancak 403 alındıktan sonra yapılabiliyor. `validUntil: Instant` eklenirse
   yenileme önleyici olabilir.
5. **API senkron ve ağ yapıyor.** `fun streams(video: VideoId): VideoStreams` bloklar; ölçülen
   extraction süresi 1.6–1.9 s ve içinde 6 HTTP çağrısı var. `MediaSource.Factory.createMediaSource`
   senkron çalışır (ve genelde ana thread'de çağrılır), `setMediaItem` + `prepare()` yolu da öyle.
   Bu yüzden ya `streams` `suspend` olmalı ya da servis kaynağı **önce** IO'da çözüp sonra
   `setMediaSource` çağırmalı. Aksi hâlde ilk kare 2 saniyelik bir ANR adayıyla başlar.
6. **`ContentDenied` bir `RuntimeException`.** Oynatıcı sınırında yakalanmazsa prepare hatasına dönüşür
   ve "teknik arıza" gibi görünür — yani izin reddi, izin olmayan bir şeye benzer; bu, ADR-0001'in
   istediğinin tam tersi. Ret, oynatıcıya girmeden ayrı bir duruma çevrilmeli (bkz. §5.4).
7. **`Minutes` granülerliği.** `recordWatch(Minutes)` tam dakika alıyor ve `Minutes.ZERO` kaydı yok
   sayılıyor; 10 saniyelik tick'lerle bütçe hiç ilerlemez. Ya ticker dakikaları biriktirip
   `recordWatch`'u tam dakikada çağırmalı, ya `:policy` saniyeye geçmeli.

Bunların hiçbiri `:gate`'in *karar* mantığını değiştirmiyor; yalnızca taşıdığı veriyi genişletiyor.

---

## Manifest ve izinler (tam liste)

```xml
<!-- zaten var -->
<uses-permission android:name="android.permission.INTERNET" />

<!-- arka planda oynatma: targetSdk 34+ zorunlu -->
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />

<!-- API 33+: bildirim görünür olsun diye runtime'da istenir -->
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<!-- yalnızca setWakeMode(C.WAKE_MODE_NETWORK) kullanılırsa -->
<uses-permission android:name="android.permission.WAKE_LOCK" />
```

```xml
<service
    android:name=".playback.PlaybackService"
    android:exported="false"
    android:foregroundServiceType="mediaPlayback">
    <intent-filter>
        <action android:name="androidx.media3.session.MediaSessionService" />
    </intent-filter>
</service>
```

`exported` notu: Media3'ün kendi javadoc örneği `android:exported="true"`
(`session/MediaSessionService.java:88-96`), LibreTube ise `false` ile yayınlıyor
(`libretube/app/src/main/AndroidManifest.xml:417-420`). Öneri: **`false`** (en az yetki; kapı zaten
tek yol). Bluetooth/Android Auto kontrolü istenirse `true` yapılır — o durumda `onConnectAsync` ile
`ControllerInfo.packageName` doğrulaması ve `onAddMediaItems` reddi zorunlu hâle gelir.
`(unverified: exported=false ile bazı OEM SystemUI'larında bildirim kontrolünün çalışmadığı raporları;
cihazda doğrulanmalı)`

Activity (PiP sonraki tur):
`android:supportsPictureInPicture="true"`, `android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout"`.

Eklenmemesi gerekenler: `RECEIVE_BOOT_COMPLETED` (targetSdk 35+ `mediaPlayback` FGS'i boot'tan
başlatamaz), `FOREGROUND_SERVICE_DATA_SYNC` (indirme ticket'ının işi), `SYSTEM_ALERT_WINDOW`,
`MODIFY_AUDIO_SETTINGS` (gerekmiyor — Media3 audio focus'u `AudioManager` üzerinden yönetir).

---

## Open questions

1. **Kalite politikası.** Tek rung mu (önerilen: ≤720p AVC + 128 kbps AAC), yoksa çok-rung'lu üretilmiş
   MPD (uyarlanabilir kalite)? İkincisi `AdaptiveDashManifest` benzeri ~200 satır demek. Ölçüm şunu
   gösterdi ki 4K videoda 18 rung var ve en tepesi 2160p60 VP9 — tablette bunu seçmemek gerek.
2. **HLS birincil mi?** Bugün çalışıyor ve tek `MediaItem`; ama canary onu doğrulamıyor, `references/`
   içinde kimse birincil kullanmıyor. Canary'ye HLS assertion'ı eklenirse yeniden değerlendirilebilir.
3. **`:policy` saniye granülerliği.** 10 s tick + tam dakika muhasebesi mi, yoksa `Minutes` → `Seconds`
   göçü mü? İkincisi `:policy` testlerini de etkiler.
4. **`exported`**, ve gerekiyorsa `onConnectAsync` paket allowlist'i.
5. **Media3 1.12.0** çıktığında: `media3-ui-compose` `@ExperimentalApi` notu kalkıyor mu, `MergingMediaSource`
   bir kez daha dokunuluyor mu? Sürüm yükseltmesi tek satır (ADR-0002 ruhu), doğrulaması canary +
   cihaz testi.
6. **PiP + SurfaceView** davranışı cihazda doğrulanmalı (`(unverified)`).
7. **HLS/`expire` sonrası 403** cevabının tam kodu cihazda doğrulanmalı; `expire` alanı imza içinde
   olduğu için yapay olarak test edilemiyor (imza da bozulur). Test için `expire = now - 1` taşıyan
   sahte bir `VideoStreams` yeterli.

---

## Ek: bu raporun sınırları

* Gradle çalıştırılmadı, hiçbir build/proje dosyası değiştirilmedi. Ölçüm için `~/.cache/eytb-res/`
  altında geçici jar + probe dosyaları oluşturuldu ve **silindi**; repoya hiçbir şey yazılmadı.
* Media3 1.12.0 yalnızca `rc01` olarak mevcut (2026-11-25); tüm API iddiaları **1.11.1** kaynak
  jar'larına dayanıyor.
* `references/` yalnızca okundu; hiçbir kod kopyalanmadı, aşağıdaki dosyalar yalnızca *iddia kaynağı*
  olarak anıldı.
