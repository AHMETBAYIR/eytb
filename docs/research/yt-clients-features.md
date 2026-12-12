# Open-source YouTube clients, feature by feature: what they ship, what we should ship

**Status.** Research note, 2026-12-12. No application code was written, no build file touched, no
commit made. Scope: an evidence-based **feature inventory** of the five clients cloned under
`references/`, then four product answers for eytb v1, then a build/later/never table.

**What this does not redo.** Extraction routes, licences, health/churn and the fork-vs-build decision
are settled in `docs/research/unofficial-yt-clients.md`, `docs/research/yt-clients-comparison-5.md`
and `docs/research/parental-control-oss.md`; playback mechanics in `ticket-07-playback.md`; downloads
in `ticket-09-10-downloads.md`. Nothing below re-derives any of that. Where this note contradicts an
earlier one, the Corrections section says so with a date.

**Evidence rule.** A cell is `●` only if code proves it, `◐` if it exists but is limited, and `○` if
absent. Every `●`/`◐` carries a `path:line`; a README or string resource alone is never enough —
where only a string or docs claim exists the cell says *claimed only*. Inferences are `(unverified)`.

---

## TL;DR

1. **The table stakes are smaller than the feature lists suggest.** Background audio, resume
   position, a queue, quality selection, speed, subtitles and a manual "mark as watched" exist in
   **all five** (§A, §B). Any of those missing makes a client feel broken, and all are cheap:
   resume is a 16-line entity in LibreTube (`L: db/obj/WatchPosition.kt`, 16 lines) and a 84-line
   entity in NewPipe (`N: database/stream/model/StreamStateEntity.kt`, 84 lines).
2. **Four features are universal *and* poisonous for us**: an unfiltered related rail, an autoplay
   chain, an in-app search box that reaches all of YouTube, and a YouTube-curated trending/kiosk
   surface. All five ship all four (§C; Flow's is Explore destinations, after YouTube retired the
   trending browse ids — `F: innertube/pages/explore/ExploreDestinations.kt:4-16`). They are exactly the four surfaces `.scratch/eytb-v1/spec.md` puts out of
   scope, and Answer 2 shows they are not merely out of scope — each one is a **structural violation**
   of ADR-0001 rather than a policy gap that a filter could close.
3. **Nobody constrains "related" to a channel set.** The rail is YouTube's own list in all five;
   Flow is the only one that filters it at all, and only by the *viewer's* deny-list
   (`F: player/FeedExclusionsSource.kt`, `F: data/recommendation/FeedExclusions.kt:23`). For eytb the
   related rail must be rebuilt from allowlisted channels — nothing here can be copied.
4. **One client has a daily time budget — a self-imposed one.** Flow's Wellbeing page
   (`F: data/wellbeing/DailyLimitPolicy.kt`, 101 lines; `F: notification/DailyLimitGuard.kt`,
   179 lines) counts playing time on `elapsedRealtime`, pauses playback at the limit, warns 5 minutes
   before, and refuses to hand out a fresh day when the clock is moved back
   (`DailyLimitPolicy.rollover`). The switch lives in ordinary Settings behind no lock, there is no
   PIN and no schedule window, and "keep watching" grants 15 free minutes after a 30-second wait. This **corrects**
   `yt-clients-comparison-5.md` §2.3 ("Daily budget / schedule windows: none" for all five) — see Corrections.
   It is the shape to copy and the mechanism to refuse.
5. **WizeStream's Kids Mode is not a content control at all, by its own admission.** Its summary
   string reads: *"Disable YouTube search and hide subscription actions in this profile. A parent PIN
   protects settings and switching profiles. **This does not filter video content.**"*
   (`W: res/values/kids_mode.xml:4`). Content filtering is a separate feature — present, but empty of rules on a fresh install — whose
   allowlist field is an *exemption* list, not a restriction (`W: res/values/allowed_channels_strings.xml`).
   Answer 4 gives the precise anatomy and four distinct fail-open mechanisms.
6. **No client can post a comment; two can *read* YouTube live chat.** Comment reading and reply
   threads are universal, commenting is absent everywhere (0 code hits in all five). YouTube live chat
   is read-only in Flow (a full InnerTube chat panel, `F: data/repository/LiveChatRepository.kt`) and
   in WizeStream (it records the chat to disk, `W: player/LiveChatRecorder.kt`); PipePipe's live chat
   is BiliBili danmaku. Nobody can *send* a message on any surface.

---

## Path roots and legends

| Prefix | Root under `references/` |
|---|---|
| `N:` | `newpipe/app/src/main/java/org/schabi/newpipe/` |
| `L:` | `libretube/app/src/main/java/com/github/libretube/` |
| `F:` | `flow/app/src/main/java/io/github/aedev/flow/` |
| `P:` | `pipepipe/PipePipeClient/app/src/main/java/org/schabi/newpipe/` |
| `W:` | `wizestream/app/src/main/java/org/schabi/newpipe/` |

A `res/` path after a prefix means that repo's `app/src/main/res/`, e.g. `N: res/xml/video_audio_settings.xml:8`
is `references/newpipe/app/src/main/res/xml/video_audio_settings.xml:8`.

Client column order everywhere: **N** = NewPipe, **L** = LibreTube, **F** = Flow, **P** = PipePipe,
**W** = WizeStream. Pins: `newpipe@a3e8fde`, `libretube@21f3528`, `flow@1ee128f`,
`pipepipe/PipePipeClient@7cdb1ff`, `wizestream@1b598b2`.

Status: `●` present in code · `◐` partial/limited · `○` absent.

---

## A. Playback

| Feature | N | L | F | P | W | Evidence |
|---|:-:|:-:|:-:|:-:|:-:|---|
| Background audio (media session + foreground service) | ● | ● | ● | ● | ● | N: `player/ui/BackgroundPlayerUi.java`, manifest `foregroundServiceType="mediaPlayback"` (`references/newpipe/app/src/main/AndroidManifest.xml:75`) · L: `L: services/OnlinePlayerService.kt`, manifest `:420-423` (`MediaSessionService`) · F: `references/flow/app/src/main/AndroidManifest.xml:246,259` (`MediaLibraryService`) · P: `references/pipepipe/PipePipeClient/app/src/main/AndroidManifest.xml:86` · W: `references/wizestream/app/src/main/AndroidManifest.xml:193` (`MediaLibraryService`) |
| Picture-in-Picture (system) | ○ | ● | ● | ○ | ● | L: `references/libretube/app/src/main/AndroidManifest.xml:44` `supportsPictureInPicture="true"`, `L: compat/PictureInPictureParamsCompat.kt:11` · F: `F: player/PictureInPictureHelper.kt:210` · W: `W: MainActivity.java:316` `nativePipController.updatePictureInPictureParams()`, manifest `references/wizestream/app/src/main/AndroidManifest.xml:76`. **N/P**: no `supportsPictureInPicture` anywhere; both ship an in-app popup player instead (`N: player/PlayerType.kt` `POPUP`, `N: player/ui/PopupPlayerUi.java`) — this is *not* PiP |
| Quality, manual | ● | ● | ● | ● | ● | N: `N: player/ui/VideoPlayerUi.java:1156` `buildQualityMenu()`, `:1366` `player.setPlaybackQuality` · L: `L: ui/views/CustomExoPlayerView.kt:1011,1019` (auto entry + selection dialog) · F: `F: ui/components/videoplayer/settings/PlayerSettingsPages.kt:39` `PlayerSettingsQualityPage`, `F: ui/components/videoplayer/settings/PlayerQualitySummary.kt:12` · P: `P: player/PlayerMenuController.kt:59,92` (`qualityPopupMenu`) · W: `W: player/ui/VideoPlayerUi.java:1482` |
| Quality, auto / default resolution | ● | ● | ● | ● | ● | L: `L: constants/PreferenceKeys.kt:49` `DEFAULT_RESOLUTION`, `:50` `DEFAULT_RESOLUTION_MOBILE` · N: `N: res/xml/video_audio_settings.xml:8` `default_resolution_key` · P: `P: res/values/settings_keys.xml` resolution keys · W: `W: res/xml/video_audio_settings.xml` |
| Playback speed | ● | ● | ● | ● | ● | N: `N: player/PlayQueueActivity.java:473` `PlaybackParameterDialog` · L: `L: constants/PreferenceKeys.kt:47` `PLAYBACK_SPEED`, `:152` `custom_playback_speed` · F: `F: data/local/PlayerPreferences.kt` playback-speed keys · P: `P: res/values/settings_keys.xml:336` · W: `W: res/values/settings_keys.xml` |
| Subtitles: manual tracks | ● | ● | ● | ● | ● | N: `N: util/StreamItemAdapter.java:161` (`SubtitlesStream`) · L: `L: ui/views/CustomExoPlayerView.kt:956` builds the track list · F: `F: player/LocalCaptionSource.kt` · P: `P: util/StreamItemAdapter.java:149` · W: `W: player/ui/VideoPlayerUi.java:1712` |
| Subtitles: auto-generated flagged | ● | ● | ● | ● | ● | N: `N: util/StreamItemAdapter.java:161-162` appends `caption_auto_generated` · L: `L: helpers/PlayerHelper.kt:613` `subtitle.autoGenerated`, `:70` `ROLE_FLAG_AUTO_GEN_SUBTITLE` (sorts auto last) · P: `P: util/StreamItemAdapter.java:149` · W: inherits the same adapter |
| Subtitle styling (size/colour/edge) | ● | ● | ● | ● | ● | N: `N: player/ui/VideoPlayerUi.java:1480` `CaptionStyleCompat`, `N: res/xml/appearance_settings.xml:55` `caption_settings_key` · L: `L: helpers/PlayerHelper.kt:120` `getCaptionStyle()`, `res/xml/player_settings.xml:104` `captions_size` slider · F: `F: ui/components/videoplayer/subtitle/Media3SubtitleOverlay.kt:146` · P: `P: player/PlayerTracksController.kt:43` · W: `W: player/ui/VideoPlayerUi.java:1712` |
| Audio-only mode | ● | ● | ● | ● | ● | N: `N: player/Player.java:239` `isAudioOnly`, `:367` `audioPlayerSelected()` · L: `L: constants/PreferenceKeys.kt:19` `AUDIO_ONLY_MODE` · F: `F: player/AudioOnlyMode.kt` · P: `P: player/Player.java:171`, `P: player/resolver/SourceResolver.kt:50` · W: `W: player/video/PlayerVideoSurface.kt:382` |
| Sleep timer | ○ | ● | ● | ● | ● | L: `L: ui/tools/SleepTimer.kt` (138 lines) + `L: ui/sheets/SleepTimerSheet.kt` (104) · F: `F: player/SleepTimerManager.kt` (167) · P: `P: sleep/SleepTimerService.java:15` (119), manifest `:85` · W: `W: res/menu/menu_play_queue.xml:29` `action_sleep_timer`. **N: 0 code hits** |
| Queue + autoplay | ● | ● | ● | ● | ● | N: `N: player/playqueue/PlayQueue.java`, `N: res/xml/video_audio_settings.xml:169` `autoplay_key` — default `autoplay_wifi_key`, i.e. **autoplay on Wi-Fi is the default** (`N: res/values/settings_keys.xml:93`) — and `:177` `auto_queue_key`, default `false` · L: `L: ui/sheets/PlayingQueueSheet.kt`, `L: constants/PreferenceKeys.kt:44` `AUTOPLAY` · F: `F: player/AutoplayCountdownController.kt`, `F: player/MusicQueuePlanner.kt` · P/W: NewPipe lineage `player/playqueue/` |
| Resume position | ● | ● | ● | ● | ● | N: `N: database/stream/model/StreamStateEntity.kt:30`, `N: local/history/HistoryRecordManager.kt:271` `saveStreamState` / `:222` `loadStreamState` · L: `L: db/obj/WatchPosition.kt` (16 lines), `PreferenceKeys.kt:52` `WATCH_POSITIONS` · F: `F: data/local/ContinueWatchingRule.kt:29` (resume + finished rule) · P: `P: database/stream/model/StreamStateEntity.java` · W: `W: database/stream/model/StreamStateEntity.kt:16` (`PLAYBACK_FINISHED_END_MILLISECONDS`) |
| Seek gestures (double-tap, swipe, pinch) | ● | ● | ● | ● | ● | N: `N: player/gesture/MainPlayerGestureListener.kt`, `DoubleTapListener.kt` · L: `res/xml/player_settings.xml:11` `player_swipe_controls`, `:24` `player_pinch_control`, `:31` `double_tap_seek`, `:48` `seek_increment`; `PreferenceKeys.kt:62` `SEEK_INCREMENT` · F: `F: ui/components/videoplayer/gesture/`, `F: ui/components/videoplayer/motion/` · P: `res/xml/gesture_settings.xml` · W: `W: player/gesture/MainPlayerGestureListener.kt`, `SingleFingerGestureClassifier.kt` |
| Aspect / zoom (fit, fill, zoom) | ● | ● | ● | ● | ● | N: `N: views/ExpandableSurfaceView.java:9-10` `RESIZE_MODE_FIT`/`ZOOM` · L: `L: ui/views/CustomExoPlayerView.kt:122` `resizeModePref` ← `PreferenceKeys.kt:63` `PLAYER_RESIZE_MODE` · F: `F: ui/tv/player/TvPlayerScreen.kt:287` + `F: ui/components/videoplayer/subtitle/SubtitleArea.kt:16` (mode 0/1/2) · P: `P: views/ExpandableSurfaceView.java:14` · W: `W: views/ExpandableSurfaceView.kt:9` |
| HLS / DASH fallback | ● | ● | ● | ● | ● | N: `N: player/resolver/PlaybackResolver.java:16,19,232` (DASH + HLS + live DASH) · L: `L: services/OnlinePlayerService.kt:317,322` `HlsMediaSource` / `APPLICATION_M3U8`; also `L: util/YouTubeHlsPlaylistParser.kt` · F: `F: player/resolver/` (`TEST` asserts `MimeTypes.APPLICATION_M3U8` in `EnhancedPlayerManagerStreamsTest.kt:207`) · P: `P: player/resolver/MediaSourceBuilder.kt:28` (`SabrDashMediaSource`) · W: DASH + HLS for Vimeo (`app/src/androidTest/.../VimeoPlaybackIntegrationTest.kt:50`) |
| SponsorBlock skip | ○ | ● | ● | ● | ● | N: **0 hits** · L: `res/xml/sponsorblock_settings.xml`, `L: helpers/PlayerHelper.kt:506` `getSponsorBlockCategories()`, `:528` skip check · F: `F: data/repository/SponsorBlockRepository.kt` · P: `res/xml/sponsor_block_settings.xml` + `references/pipepipe/PipePipeClient/app/src/main/java/us/shandian/giga/get/SponsorBlockChapters.kt:13` · W: `W: sponsorblock/…` (833 hits incl. tests), `W: player/ui/SponsorBlockContributionMenu.kt` |
| DeArrow titles/thumbnails | ○ | ● | ● | ● | ● | N: **0 hits** · L: `L: util/DeArrowUtil.kt:11` + `PreferenceKeys.kt:130` `DEARROW`, `:129` `CONTRIBUTE_TO_DEARROW` · F: `F: data/repository/DeArrowRepository.kt`, `F: data/repository/DeArrowBrandingPolicy.kt` · P: `res/xml/dearrow_settings.xml`, `P: util/dearrow/DeArrowVideoId.kt:12` · W: `W: dearrow/DeArrowService.java:44` |

**Reading the block.** Background audio, quality, speed, subtitles, audio-only, queue, resume,
gestures, aspect and HLS/DASH are universal — they are what "a video client" means in 2026, and they
are all Media3/extractor plumbing rather than product decisions. The three genuine differentiators
in this group are **PiP (3/5), sleep timer (4/5) and the SponsorBlock/DeArrow pair (4/5)**. Note the
negative result: NewPipe, the reference implementation of the whole family, has **no** sleep timer,
**no** SponsorBlock and **no** DeArrow — proof that none of them is load-bearing for a working client.

---

## B. Library

| Feature | N | L | F | P | W | Evidence |
|---|:-:|:-:|:-:|:-:|:-:|---|
| Subscriptions (local, no account) | ● | ● | ● | ● | ● | N: `N: local/subscription/SubscriptionManager.kt`, `N: database/subscription/SubscriptionEntity.kt` · L: `L: db/obj/LocalSubscription.kt` · F: `F: data/local/dao/SubscriptionGroupDao` refs, `F: di/DatabaseModule.kt:89` · P: `P: local/subscription/SubscriptionManager` · W: `W: local/subscription/…`, `W: profiles/ProfileManager.kt` (per-profile) |
| Subscription **groups / folders** | ● | ● | ● | ● | ● | N: `N: database/feed/model/FeedGroupEntity.kt`, `N: database/feed/model/FeedGroupSubscriptionEntity.kt` · L: `L: db/obj/SubscriptionGroup.kt:14`, `L: ui/sheets/ChannelGroupsSheet.kt:21`, `L: ui/sheets/EditChannelGroupSheet.kt`, `L: constants/PreferenceKeys.kt:154` `SELECTED_CHANNEL_GROUP` · F: `F: di/DatabaseModule.kt:89-91` `provideSubscriptionGroupDao`, `F: ui/screens/subscriptions/SubscriptionGroupDialogs.kt` · P: `P: settings/tabs/Tab.java:675` `ChannelGroupTab`, `P: local/subscription/item/FeedGroupCardItem.kt` · W: `W: views/SubscriptionSplitButton.kt:49`, `W: local/subscription/FeedGroupIcon.kt:45` |
| Playlists, **local** | ● | ● | ● | ● | ● | N: `N: local/playlist/LocalPlaylistManager.kt`, `LocalPlaylistFragment.java` · L: `L: db/obj/LocalPlaylist.kt`, `L: db/obj/LocalPlaylistItem.kt`, `L: ui/fragments/PlaylistFragment.kt` · F: `F: widget/playlist/PlaylistWidgetSource.kt:51` · P: `P: local/playlist/` · W: `W: local/playlist/` + `W: local/playlist/smart/SmartPlaylistsDialog.kt` |
| Playlists, **remote** (YouTube playlists saved locally) | ● | ● | ● | ● | ● | N: `N: local/playlist/RemotePlaylistManager.kt`, `N: local/bookmark/BookmarkFragment.java` (tab id `ITEM_ID_BOOKMARKS`, `MainActivity.java:286`) · L: `L: db/obj/PlaylistBookmark.kt` · F: playlists via InnerTube `F: data/local/` · P: `P: local/playlist/RemotePlaylistManager` · W: `W: local/playlist/` |
| "Watch later" as a real list | ○ | ○ | ● | ○ | ○ | F: `F: data/repository/PlaylistRepository` `WATCH_LATER_ID`, used at `F: widget/playlist/PlaylistWidgetSource.kt:112-113` (`R.string.watch_later`). **N/L/P/W: `watch_later` appears only as a *feed-group icon* choice** (`N: local/subscription/FeedGroupIcon.kt:45`) — not a list |
| History, local | ● | ● | ● | ● | ● | N: `N: local/history/HistoryRecordManager.kt` · L: `L: db/obj/WatchHistoryItem.kt`, `L: ui/fragments/WatchHistoryFragment.kt` · F: `F: data/local/ViewHistory` (used by `ContinueWatchingRule`) · P: `P: local/history/HistoryRecordManager.java` · W: `W: database/history/dao/StreamHistoryDAO.kt` |
| History, remote / synced | ○ | ◐ | ○ | ○ | ◐ | L: `L: repo/LibreTubeSyncServerUserDataRepository.kt` syncs watch history to the project's **own** sync server (opt-in, `PreferenceKeys.kt:38-40`) — not YouTube · W: device-to-device profile sync (`W: res/xml/device_sync_settings.xml:4`), no account. N/F/P: none |
| Import/export — NewPipe JSON | ● | ● | ○ | ● | ● | N: `N: settings/export/ImportExportManager.kt:18` + `local/subscription/workers/SubscriptionExportWorker.kt:95` · L: `L: enums/ImportFormat.kt:7` `NEWPIPE` · P: `P: local/subscription/SubscriptionsImportExportHelper.kt:34` · W: `W: settings/NewPipeDataMigrationManager` (tests) |
| Import — YouTube Takeout / CSV | ● | ● | ● | ○ | ○ | N: `N: res/values/strings.xml:530` `import_youtube_instructions` (Takeout import) · L: `L: helpers/ImportHelper.kt:93` "import subscriptions from Google/YouTube Takeout", `L: enums/ImportFormat.kt:9-10` `YOUTUBECSV`, `YOUTUBEJSON` · F: `F: data/local/YouTubeTakeoutImporter.kt:35` ("all-in-one Google Takeout import") · P: import/export is NewPipe-format + own (`SubscriptionsImportExportHelper`) · W: `W: database/history/dao/StreamHistoryDAO.kt:564` Takeout markers only |
| Import — OPML / FreeTube / Piped | ○ | ● | ○ | ○ | ○ | L: `L: enums/ImportFormat.kt:8,11,12` `FREETUBE`, `PIPED`, `URLSORIDS`. NewPipe: `import_from` menu exists (`SubscriptionFragment.kt:127`) but only its own formats + Takeout |
| "Mark as watched" | ● | ● | ● | ● | ● | N: `N: info_list/dialog/StreamDialogDefaultEntry.java:141` `MARK_AS_WATCHED`, `N: local/history/HistoryRecordManager.kt:72` `markAsWatched` · L: `L: ui/sheets/PlayingQueueSheet.kt:160`, `L: repo/LocalUserDataRepository.kt:259` · F: `F: data/local/PlayerPreferences.kt:4503` `setWatchedThreshold` + watched state · P: `P: info_list/dialog/StreamDialogDefaultEntry.java:142` · W: `W: info_list/dialog/StreamDialogDefaultEntry.java:248` |
| Download queue with progress | ● | ● | ● | ● | ● | N: `references/newpipe/app/src/main/java/us/shandian/giga/get/DownloadMission.java` (giga), `res/xml/download_settings.xml` · L: `L: services/DownloadService.kt:396` `MAX_CONCURRENT_DOWNLOADS`, `L: db/obj/Download.kt` · F: `F: data/video/VideoDownloadManager.kt`, `F: data/video/downloader/work/DownloadNotifier.kt` · P/W: giga `Mission` + `MissionAdapter` |
| Storage management (usage, delete-all) | ◐ | ◐ | ● | ◐ | ◐ | F: `F: data/video/VideoDownloadManager.kt:525` "Get total storage used by downloads" · L: `L: ui/fragments/DownloadsFragment.kt:322,423` delete-all / delete-watched · N/P/W: per-item delete + storage location choice (`N: res/xml/download_settings.xml:8-18` `storage_use_saf`), **no usage total** (0 code hits) |

**Reading the block.** Local-first library data is universal; remote sync is not, and the two
attempts (LibreTube sync server, WizeStream device sync) are *self-hosted*, not YouTube accounts.
The two most-opinionated rows are **"Watch later" (only Flow)** and **FreeTube/OPML/Piped import
(only LibreTube)**: neither is table stakes, and both are cheap to add later because they are
pure data adapters.

---

## C. Discovery

| Feature | N | L | F | P | W | Evidence |
|---|:-:|:-:|:-:|:-:|:-:|---|
| Trending / kiosks | ● | ● | ◐ | ● | ● | N: `N: MainActivity.java:295` ("Kiosks"), `N: util/KioskTranslator.kt` · L: `L: ui/fragments/TrendsFragment.kt`, `L: constants/PreferenceKeys.kt:17` `TRENDING_CATEGORY` · **F: no Trending page anymore** — replaced by 7 Explore destinations because the trending browse ids return HTTP 400 on every InnerTube client (probed 2026-09-18) and `charts.youtube.com` answers 429 since 2026-10-08: `F: innertube/pages/explore/ExploreDestinations.kt:4-16` · P: `P: MainActivity.java:310` `service.getKioskList().getAvailableKiosks()` · W: `W: util/StreamCacheLifetime.kt:5` (`KioskInfo`) |
| Search filters — type (video/channel/playlist) | ● | ● | ● | ● | ● | N: `N: fragments/list/search/SearchFragment.java:990-1000` (`contentFilter`, hint shows active filter) · L: `L: ui/fragments/SearchResultFragment.kt:52-56` filter chip group · F: `F: innertube/pages/search/SearchResultsPage.kt:27` `filterGroups` · P: `P: fragments/list/search/SearchFilterDialog.kt` · W: `W: fragments/list/search/SearchFilterDialog.java` |
| Search filters — date / duration / sort | ○ | ○ | ● | ● | ● | F: `F: innertube/pages/search/SearchResultsPage.kt:61` `SearchFilterGroup` (YouTube's own groups incl. upload date/duration) · P: `P: fragments/list/search/filter/SearchFilterUI.java` + `SearchFilterLogic.java` · W: `W: fragments/list/search/SearchFilterDialog.java`, `SearchFilterPresets.kt`, `RememberedSearchFilters.kt`. **N/L**: content-type only; N plumbs a `sortFilter` (`ExtractorHelper.java:79`) but exposes no date/duration UI |
| Search suggestions / typeahead | ● | ● | ● | ● | ● | N: `N: fragments/list/search/SuggestionListAdapter.kt:31`, `N: error/UserAction.kt:22` `GET_SUGGESTIONS` · L: `L: ui/fragments/SearchSuggestionsFragment.kt`, `PreferenceKeys.kt:34` `SEARCH_SUGGESTIONS` · F: `F: innertube/pages/search/SearchSuggestionsPage.kt` · P: `P: settings/SettingMigrations.java:85-89` (suggestion-type migration) · W: `W: fragments/list/search/…` (and **blocked in Kids Mode**, `W: util/ExtractorHelper.java:241`) |
| Channel tabs (videos / shorts / live / playlists) | ● | ● | ● | ● | ● | N: `N: util/ChannelTabHelper.java:28,58,86,108` (`ChannelTabs.SHORTS`…) · L: `L: api/obj/ChannelTab.kt` + `L: api/NewPipeMediaServiceRepository.kt:5-6` `getChannelTab` · F: `F: innertube/pages/channel/ChannelTabKind` · P: `P: util/ChannelTabHelper.java:24` · W: `W: util/ChannelTabHelper.java` |
| Related rail, filtered to a channel set | ○ | ○ | ◐ | ○ | ○ | No client restricts related to an allowlist. F is the only one that filters at all, and only by the viewer's own hide-list: `F: player/FeedExclusionsSource.kt` ("What the viewer hid, so autoplay picked outside the player screen skips it too"), `F: data/recommendation/FeedExclusions.kt:23` (`suppressedVideoIds`, `blockedChannelIds`) |
| Related rail, toggleable | ● | ● | ● | ● | ● | N: `N: res/xml/content_settings.xml` `show_next_video_key` · L: `PreferenceKeys.kt:46` `RELATED_STREAMS` + `res/xml/general_settings.xml` `related_streams_toggle` · P/W: inherit `show_next_video_key` |
| Shorts: dedicated player/feed | ○ | ○ | ● | ○ | ○ | F only: `F: data/shorts/`, `F: ui/screens/shorts/`, `F: player/shorts/` |
| Shorts: identified & filterable | ◐ | ● | ● | ● | ◐ | L: `L: enums/ContentFilter.kt:8` `SHORTS`, `L: ui/sheets/FilterSortBottomSheet.kt:72,101`, `L: workers/NotificationWorker.kt:104` (Shorts notifications opt-in). P: extractor-side `blockShorts` (`InfoItemsCollector` in the submodule). W: persisted `isShortFormContent` (`W: database/stream/model/StreamEntity.kt:91`) + a local-recommendation shorts toggle (`W: fragments/list/kiosk/KioskFragment.java:376`). **N: treated as ordinary videos** (only a channel tab) |
| Live streams | ● | ● | ● | ● | ● | N: `N: fragments/detail/VideoDetailFragment.java:1551-1554` (`AUDIO_LIVE_STREAM`/`LIVE_STREAM`) · L: `L: db/obj/WatchHistoryItem.kt:26` `isLive`, `L: ui/fragments/PlayerFragment.kt:254` · F: full live handling + `F: ui/screens/player/LiveChatController.kt` · P: `P: database/stream/dao/StreamDAO.kt:15-16` · W: `W: QueueItemMenuUtil.java:52` (`isLiveTv`), `W: player/LiveChatRecorder.kt` |
| Premieres / upcoming | ● | ● | ● | ◐ | ● | N: `N: local/feed/FeedFragment.kt:263` `feed_show_upcoming` · L: `L: ui/fragments/SubscriptionsFragment.kt:69` `SHOW_UPCOMING_IN_FEED`, `L: repo/LocalFeedRepository.kt:174` `ContentAvailability.UPCOMING` · F: `F: notification/UpcomingVideoReminderWorker.kt:94-100` (per-profile reminder ids) · W: `W: database/stream/model/StreamEntity.kt:96` `STREAM_UPCOMING_STATUS`. **P**: no `UPCOMING` handling found (`filter_future_items_key` filters them out instead) |

**Reading the block.** Discovery is where the five are most alike and where eytb must diverge hardest:
every one of them ships a YouTube-curated discovery surface (a trending/kiosk tab, or Flow's Explore
destinations that replaced its Trending page), YouTube's typeahead, YouTube's channel tabs and
YouTube's related rail, all unfiltered. The only row any of them *filters* is Shorts, and only
LibreTube does it as a first-class user-facing switch.

---

## D. Social / comments

| Feature | N | L | F | P | W | Evidence |
|---|:-:|:-:|:-:|:-:|:-:|---|
| Comments, read | ● | ● | ● | ● | ● | N: `N: fragments/list/comments/CommentsFragment.java`, `N: res/xml/content_settings.xml` `show_comments_key` · L: `L: ui/fragments/CommentsMainFragment.kt`, `CommentsSheet.kt` · F: `F: innertube/pages/` comments + `F: data/community/PostCommentsLoader.kt:31` · P: `P: fragments/list/comments/CommentsFragment.java` · W: `W: fragments/list/comments/CommentsFragment.java` |
| Comments, post | ○ | ○ | ○ | ○ | ○ | **0 code hits for `postComment`/`sendComment` in all five.** (Flow has `data/community/PostCommentsLoader.kt` — that is *reading* community-post comments.) Comment posting is a uniform absence in this family |
| Comment replies (thread) | ● | ● | ● | ● | ● | N: `N: error/UserAction.kt:28` `REQUESTED_COMMENT_REPLIES` · L: `L: ui/fragments/CommentsRepliesFragment.kt:29` · F: `F: innertube/pages/renderer/CommunityPostsPage.kt:145` reply renderer · P: `P: views/SuperScrollLayoutManager.java:123` (reply/expand rows) · W: `W: MainActivity.java:1832` (replies fragment on the back stack) |
| Comment sorting / filters | ● | ● | ● | ● | ● | N: sort in comments header (`N: fragments/list/comments/CommentsFragment.java`), `P: res/xml/filter_settings.xml` comment keyword/user/min-likes filter · W: `W: res/xml/content_blocking_settings.xml` `comment_filter_keywords_key`, `comment_filter_authors_key`, `comment_filter_min_likes_key` (a *comment* filter, kids-relevant) |
| Live chat, read (YouTube) | ○ | ○ | ● | ○ | ◐ | F: full InnerTube chat — `F: data/repository/LiveChatRepository.kt`, `F: ui/screens/player/LiveChatController.kt`, `F: ui/components/videoplayer/sheet/FlowLiveChatBottomSheet.kt`, TV sheet `F: ui/tv/player/TvPlayerSheets.kt:181` · W: records the chat stream to disk rather than showing a live panel (`W: player/LiveChatRecorder.kt`, `references/wizestream/app/src/main/java/us/shandian/giga/ui/adapter/MissionAdapter.java:260`) · P: BiliBili **danmaku**, a different product (`P: views/BulletCommentsView.java`, `P: cast/CastReceiver.kt:233`) · N/L: none |
| Likes displayed | ● | ● | ● | ● | ● | N: like count via extractor in `N: fragments/detail/VideoDetailFragment.java` · L: `L: MainActivity`/detail binding · F: `F: innertube/` like counts · P/W: same |
| Dislikes displayed | ○ | ◐ | ● | ◐ | ○ | F: real Return-YouTube-Dislike fetch `F: innertube/InnerTube.kt:1211` (`returnyoutubedislikeapi.com`), model `ReturnYouTubeDislikeResponse` · L: **local only** — `PreferenceKeys.kt:107` `LOCAL_RYD` ("local_return_youtube_dislikes"), `L: helpers/PlayerHelper.kt:334` `localRYD`: a self-counted dislike, no network · P: `show_dislike_key` is an *account* dislike button (`P: settings/AdvancedSettingsFragment.java:100` re-inits services → needs YouTube cookies) · N/W: absent |

**Reading the block.** Comments in this family are a **read-only, unmoderated, unbounded text
surface**. That matters for Answer 2: eytb's domain model (GLOSSARY) has no term for moderating text, and
the İçerik kapısı is defined over *videos and channels*. Turning comments on would mean inventing a
second policy layer that ADR-0001..0004 do not describe.

---

## E. Customization

| Feature | N | L | F | P | W | Evidence |
|---|:-:|:-:|:-:|:-:|:-:|---|
| Themes: light / dark / follow system | ● | ● | ● | ● | ● | N: `N: util/ThemeHelper.java:88` + `res/xml/appearance_settings.xml` `theme_key`, `night_theme_key` · L: `PreferenceKeys.kt:27` `THEME_MODE`, `res/xml/appearance_settings.xml` `theme_toggle` · F: `F: ui/theme/ThemeCatalog.kt:28` · P: `P: info_list/PipePipeComposeTheme.kt:37` · W: `W: App.kt:23` |
| Theme: pure black (OLED) | ○ | ● | ● | ◐ | ◐ | L: `PreferenceKeys.kt:28` `PURE_THEME` · F: theme catalog entries · (N: night theme only; P/W: theme packs / Material 3 theming rather than a pure-black switch) `(unverified for W)` |
| Theme: dynamic colour (Material You) | ○ | ● | ● | ○ | ● | L: `L: helpers/ThemeHelper.kt:17,27` `DynamicColors.isDynamicColorAvailable()` · F: `F: ui/theme/ThemeCatalog.kt:28` `ThemeMode.MATERIAL_YOU` · W: `W: App.kt:23-24` `DynamicColors`/`DynamicColorsOptions` |
| Accent colour picker | ○ | ● | ● | ○ | ◐ | L: `PreferenceKeys.kt:29` `ACCENT_COLOR`, `res/xml/appearance_settings.xml` `accent_color` · F: theme catalog · W: `res/xml/theme_pack_settings.xml` |
| List vs grid | ● | ● | ● | ● | ● | N: `res/xml/appearance_settings.xml` `list_view_mode_key` (`list_view_mode`); giga missions grid/list `references/newpipe/app/src/main/java/us/shandian/giga/ui/fragment/MissionsFragment.java:244-252` · L: `L: constants/PreferenceKeys.kt:30-31` `GRID_COLUMNS_PORTRAIT`/`LANDSCAPE`, `grid` pref · F: Compose lists/grids throughout · P/W: `MissionsFragment` grid/list + NewPipe lineage list mode |
| Card size / density | ◐ | ● | ● | ◐ | ◐ | L: grid columns are the density control (`grid`, `grid_landscape`) · F: Compose layout density + `LocalDensity.fontScale`-aware rows (`F: ui/components/library/DownloadRows.kt:281`) · others: item layout variants only |
| Feed content toggles | ● | ● | ● | ● | ● | N: `N: res/xml/content_settings.xml` — `show_comments_key`, `show_next_video_key`, `show_description_key`, `show_meta_info_key`, `show_channel_tabs_key`, `feed_update_threshold_key`, `feed_use_dedicated_fetch_method_key`, `feed_fetch_channel_tabs_key` · L: `PreferenceKeys.kt:133-137` (`HIDE_WATCHED_FROM_FEED`, `SHOW_UPCOMING_IN_FEED`, feed filters/sort) · F: `F: ui/screens/settings/content/` · P/W: inherit NewPipe's content settings |
| Default start tab / nav items | ● | ● | ● | ● | ● | N: `res/xml/content_settings.xml` `main_page_content_key` · L: `PreferenceKeys.kt:21` `START_FRAGMENT`, `:20` `NAVBAR_ITEMS`, `res/xml/appearance_settings.xml` `navbar_items` · P: `P: settings/tabs/ChooseTabsFragment.java:211` (tab picker) · W: `W: settings/tabs/HomeTabPresentation.kt:90`, `SidebarVisibility.kt:54` |
| App language override | ● | ● | ● | ● | ● | N: `res/xml/content_settings.xml` `app_language_key`, `app_language_android_13_and_up_key` · L: `PreferenceKeys.kt:14` `LANGUAGE` · F: `F: ui/screens/settings/region/LanguageRegionScreen.kt` · P/W: NewPipe lineage `app_language_key` |
| Content language / region | ● | ● | ● | ● | ● | N: `content_language_key`, `content_country_key` · L: `PreferenceKeys.kt:15` `REGION` · F: `LanguageRegionViewModel` (`hl`/`gl`) |
| Thumbnail quality / data saver | ● | ◐ | ● | ● | ● | N: `image_quality_key` (`res/xml/content_settings.xml:99`, `values/settings_keys.xml:1510`) · F: `F: data/local/PlayerPreferences.kt:583-584` `THUMBNAIL_QUALITY_WIFI`/`_CELLULAR` · P: `P: res/values/settings_keys.xml:1473` · W: `W: res/xml/content_settings.xml:213` · L: `data_saver_mode_key` only (`res/xml/general_settings.xml`), no thumbnail-quality choice |

**Reading the block.** Customization is uniformly rich and uniformly *self-directed*: every knob here
exists for an adult who wants their client to feel a certain way. For a child product most of this is
dead weight (Answer 2), but three rows are accessibility-adjacent and worth keeping: language override,
content region and thumbnail data-saver.

---

## F. Privacy / safety (including the parental question)

| Feature | N | L | F | P | W | Evidence |
|---|:-:|:-:|:-:|:-:|:-:|---|
| Works with no account | ● | ● | ● | ◐ | ● | N/L/F/W: fully local by default. **P is the exception**: Google login exists (`P: util/LoginSessions.kt:78` → `accounts.google.com`) and unlocks remote subscriptions/history. L keeps *optional* Piped auth + own sync server (`PreferenceKeys.kt:36-43`) |
| All state stays on device | ● | ◐ | ◐ | ◐ | ● | L: optional sync server (`L: repo/LibreTubeSyncServerUserDataRepository.kt`) · F: `F: sync2/store/ServerStore.kt` (sync2) + `F: ui/screens/settings/scrobbling/` (external scrobblers) · P: Google account · W: device-to-device only |
| Analytics / crash reporting / ad SDKs | ○ | ○ | ○ | ○ | ○ | Re-verified at these pins: 0 Firebase/Crashlytics/Sentry/Bugsnag/Amplitude/Mixpanel refs under `app/` for all five. (Consistent with `yt-clients-comparison-5.md` §8.6; not re-derived here) |
| Third-party network side-channels | ○ | ● | ● | ● | ● | SponsorBlock + DeArrow in L/F/P/W (§A); F adds `returnyoutubedislikeapi.com` (`F: innertube/InnerTube.kt:1211`), scrobbling and sync2. N is the only one with **no** extra endpoints |
| Age-gate / restricted-mode handling | ● | ◐ | ● | ● | ● | N: `show_age_restricted_content` toggle + `AgeRestrictedContentException` mapping (`N: error/ErrorInfo.kt:232,352`), `hideAgeRestrictedContent()` (`N: fragments/detail/VideoDetailFragment.java:1429`), and YouTube "Restricted Mode" cookies (`N: DownloaderImpl.java:110`, setting `content_settings.xml` `youtube_restricted_mode_enabled`) · P: same cookie path (`P: DownloaderImpl.java:368`) · W: same (`W: DownloaderImpl.java:181-190`) · L: maps `ContentAvailability` and **treats UNKNOWN as available** (`L: api/NewPipeMediaServiceRepository.kt:132-134`) · F: classifies refusals (`F: player/stream/PlayabilityVerdict.kt:51,89`) — reporting, not blocking |
| **Kid mode** | ○ | ○ | ○ | ○ | ● | W only: `W: profiles/KidsMode.kt:13` |
| **Parent PIN** | ○ | ○ | ◐ | ○ | ● | W: `W: profiles/KidsMode.kt:21,77-108` (PBKDF2 120 000, 16-byte salt, 4–8 digits, 5 fails → 30 s) · F: `F: applock/AppLockPolicy.kt` = **device credential** app lock (biometric/screen lock), not a parent PIN, and it unlocks the whole app rather than a mode |
| **Content blocking** | ○ | ○ | ◐ | ● | ● | W: `W: util/ContentBlockingHelper.java:491` (`isBlocked`), 594 lines, per-surface `Target` enum `:218-225` · P: extractor-side `FilterConfig` blocking keywords/channels/Shorts/paid (`PipePipeExtractor/.../InfoItemsCollector.java:179`) — the only filter **below the UI** · F: viewer-curated hide list (`F: data/recommendation/FeedExclusions.kt:23`) `(unverified whether P's filters are meant as parental)` |
| **Per-child profiles** | ○ | ○ | ● | ○ | ● | W: `W: profiles/ProfileManager.kt` (575 lines, per-profile prefs/DB slice) · F: `F: data/local/ProfileRepository` (switch restarts the process) |
| **Screen-time limit (daily budget)** | ○ | ○ | ● | ○ | ○ | F only: `F: data/wellbeing/DailyLimitPolicy.kt` (101), `F: notification/DailyLimitGuard.kt` (179), `F: data/wellbeing/DailyLimitStore.kt` (81), UI `F: ui/screens/settings/wellbeing/` (`TimesUpScreen.kt`, `DailyLimitRows.kt`, `WatchTimeCard.kt`) |
| **Schedule window (allowed hours)** | ○ | ○ | ○ | ○ | ○ | **0 hits for schedule/bedtime/curfew in all five.** Nothing in this family can express "only 16:00–19:00" |

---

## G. Accessibility

| Feature | N | L | F | P | W | Evidence |
|---|:-:|:-:|:-:|:-:|:-:|---|
| Content descriptions / screen-reader labels | ◐ | ◐ | ● | ◐ | ● | Counts of `android:contentDescription` in `res/layout`: N 58, L 14, P 67, W 189; Flow 789 in Compose source. The spread is a proxy, not a verdict: L's 14 is low for 95 layouts (`(unverified)` whether Compose-semantics or TalkBack testing compensates) |
| Explicit accessibility plumbing | ◐ | ◐ | ● | ◐ | ● | N: `N: player/helper/PlayerHelper.java:19` `CaptioningManager` only · F: `F: widget/.../TurntableWidget.kt:144` `contentDescription` strings, many Compose semantics · W: several deliberate fixes, e.g. `W: views/WavySeekBar.kt:29` ("native touch, keyboard, thumb, and accessibility remain intact"), `W: views/ReplayHeatmapView.kt:35` `IMPORTANT_FOR_ACCESSIBILITY_NO` |
| Font-scale aware layout | ○ | ○ | ◐ | ○ | ◐ | No client has a font-scale *setting* (Android's system setting applies). F measures `LocalDensity.current.fontScale` in row layout (`F: ui/components/library/DownloadRows.kt:281,346-352`) · W re-lays-out groups on `fontScale` change (`W: local/subscription/GroupRowsRecyclerView.kt:94`). N/L/P: 0 hits |
| High-contrast mode | ○ | ○ | ○ | ○ | ○ | 0 hits for `highContrast`/`HIGH_CONTRAST` in all five. All rely on the system |
| Captions default-on | ◐ | ● | ◐ | ◐ | ◐ | L: `L: constants/PreferenceKeys.kt:60` `DEFAULT_SUBTITLE` + `res/xml/player_settings.xml:114` "default subtitle language" · N/P/W: caption *style* settings and a manual track picker only — no "always on" default · F: subtitle style/overlay (`Media3SubtitleOverlay`), default-on `(unverified)` |

**Reading the block.** Accessibility in this family is *incidental*: it comes from Android/Compose
defaults and the odd deliberate fix, never from a settings surface. That is actually good news for
eytb: we do not inherit a11y debt, and we also inherit no a11y strategy — nothing to copy, nothing
to rip out. The one row worth stealing is LibreTube's `DEFAULT_SUBTITLE`.

---

## What the matrix says before we answer

* **Universal (5/5) → table stakes, not features:** background audio, quality (manual+auto), speed,
  subtitles (manual+auto+style), audio-only, queue, resume, gestures, aspect, HLS/DASH, local
  subscriptions, subscription groups, local+remote playlists, local history, NewPipe-format
  import/export, mark-as-watched, download queue, trending, type-filtered search, suggestions,
  channel tabs, related (unfiltered), live, comments(read)+replies, likes, themes, list/grid, feed
  toggles, default tab, language override, content region.
* **Rare (1–2/5) → opinionated choices, each with a cost:** Watch later (F), OPML/Piped import (L),
  Shorts player (F), SponsorBlock/DeArrow absent (N), PiP absent (N,P), sleep timer absent (N),
  kid mode + PIN + profiles (W), content blocking below the UI (P), daily limit (F), pure-black +
  dynamic colour (L,F).
* **Never (0/5) → tells us something structural:** comment posting, schedule windows, any
  channel-allowlist-restricted surface, any playback-time gate keyed to a channel, and — the one that
  matters most — **any enforcement of content policy at the player**. Not one of the five checks a
  policy before producing a stream URL. That is precisely the gap ADR-0001 was written to close.

---

# Answer 1 — The minimum viable feature set for a child's daily client

Ranked by "if this is missing, the app is unusable **for a child on a normal day**". The evidence
column says which client proves the feature is real and cheap.

### Tier 0 — without these it is not an app (5 features)

| # | Feature | Why it is unusable without it | Cheap? |
|---|---|---|---|
| 1 | Feed of allowlisted channels' recent videos | A child who cannot see a list without typing cannot start. Universal (5/5). | Derived from the local index we already build (ADR-0003) |
| 2 | Playback that works with DASH-separated tracks | VISIONOS/DASH-only means muxed URLs are not a fallback (ticket 07). | Settled in `ticket-07-playback.md` |
| 3 | Fail-closed content gate (single decorator) | Without it there is no product (ADR-0001). No client has this — it is our only genuinely new component. | ~150–500 LOC on top of a `ContentSource` |
| 4 | Daily budget + schedule window on a trusted clock | This *is* the product (spec u9–u11, u14). 0/5 clients can express a schedule; 1/5 has a budget, self-imposed (Answer 4). | PolicyEngine (ticket 08) |
| 5 | PIN-gated parent mode: child mode is the default surface, parent mode re-locks | Otherwise the child allowlists their own channels (ADR-0004). WizeStream proves the PIN itself is ~120 lines. | `ticket-04-pin-parent-mode.md` |

### Tier 1 — needed by the end of week one, or the child stops using it (6 features)

| # | Feature | Why within a week | Evidence that it is cheap |
|---|---|---|---|
| 6 | **Resume position** | Every client has it; a child who loses their place in a 12-minute video twice will not come back. | L: 16-line entity (`db/obj/WatchPosition.kt`); N: 84-line entity + 3 DAO methods |
| 7 | **Remaining-time indicator + non-scolding stop screen** | Spec u21–u22. Flow's limit produces a "Time's up" page and a 5-minute warning — the only worked example in the corpus. | `F: ui/screens/settings/wellbeing/TimesUpScreen.kt:52-88`, `DailyLimitPolicy.shouldWarn` |
| 8 | **Watch history, filtered** | u20, and it is the substrate for #9. | N/L/P/W all have the DAO; filtering is ours |
| 9 | **"Watch again" list** | The kid-facing answer to autoplay (see Answer 2, trap 2). Flow derives it from history in 29 lines. | `F: data/local/ContinueWatchingRule.kt` (29 lines) |
| 10 | **Offline download with one tap + progress + delete** | u24–u26. 5/5 clients have the queue; giga's `Mission` machinery is battle-tested. | `ticket-09-10-downloads.md` |
| 11 | **Background audio + notification controls** | u18. 5/5. Media3 gives it once the service is right. | `ticket-07-playback.md` §2 |

### Tier 2 — nice, defer past v1 (the rest)

Quality selection, playback speed, subtitles + default subtitle, sleep timer, PiP, seek gestures,
aspect/zoom, subscription groups, remote playlists, import/export, mark-as-watched (a child does not
need it if #7 exists), profile switching, theme customisation, search filters.

**What is conspicuously *absent* from all three tiers:** related videos, autoplay, comments,
trending, in-app YouTube search, notifications, cast. That is not an oversight; it is Answer 2.

---

# Answer 2 — The traps

Five features that exist in *every* client and would actively damage a parent-controlled product.
Each is a **structural** problem, not a policy gap: you cannot close it with a filter, because the
feature's whole purpose is the thing we forbid.

### Trap 1 — The unfiltered "related" rail

* **Ubiquitous:** 5/5 render YouTube's related list; 5/5 let you hide it
  (`show_next_video_key`, `RELATED_STREAMS`) but none lets you *restrict* it. Flow filters by the
  viewer's deny-list only (`F: data/recommendation/FeedExclusions.kt:23`) — a hide-list, not a gate.
* **Why it hurts us concretely:** the rail is a list of channels the parent did not approve, ranked
  by an engine optimised for watch time, whose entire function is to leave the allowlist. Under
  ADR-0001 a row that names an un-allowlisted channel is not "an unfiltered recommendation", it is a
  **rendered object the parent forbade**. The only correct rail is one built from allowlisted
  channels' uploads — i.e. our own query over the local index, not YouTube's `related`.
* **Cost of refusing:** the rail looks thin with 5 channels. That is the honest UX of a bounded
  product, and spec u27 already asks for it ("ilgili videoların yalnızca izin verilen kanallardan
  çıkması"). In v1, hide the rail; add the allowlist-built rail in v2 once the index is warm.

### Trap 2 — Autoplay chains

* **Ubiquitous:** every client has a queue, and it is **on by default**: NewPipe's `autoplay_key`
  defaults to `autoplay_wifi_key` — "autoplay the next video when on Wi-Fi" —
  (`N: res/xml/video_audio_settings.xml:169`, `N: res/values/settings_keys.xml:93`); only its second
  switch, `auto_queue_key` (append related videos to the queue), defaults to `false` (`:177`).
  LibreTube keys its own `AUTOPLAY` pref (`L: constants/PreferenceKeys.kt:44`), Flow ships
  `AutoplayCountdownController` + a countdown setting.
* **Why it hurts us concretely:** the budget is denominated in *minutes the child chose to spend*.
  Autoplay spends them without a decision, so the ledger records time that no one authorised, and the
  stop screen arrives in the middle of a video the child did not pick. Worse, it chains *across
  channels*, which is exactly the mechanism Trap 1 uses — an autoplay queue built from YouTube's next
  video is an allowlist bypass with a UI.
* **Cost of refusing:** the child must tap once more per video. That is the feature.

### Trap 3 — Comments and live chat

* **Ubiquitous to read, impossible to post:** 5/5 read comments and threads, 0/5 can post. Live chat
  is read-only where it exists: Flow has a full YouTube chat panel, WizeStream records the chat
  stream to disk, and PipePipe's is BiliBili danmaku (a different product).
* **Why it hurts us concretely:** the İçerik kapısı is defined over videos and channels (GLOSSARY).
  A comment is neither: our policy vocabulary cannot express "this comment is allowed", so enabling
  comments means shipping the one surface the gate provably cannot see. It is also the only place a
  stranger can address the child directly inside our app. WizeStream's own answer is a *separate*
  comment filter with its own keyword/author/min-likes settings
  (`W: res/xml/content_blocking_settings.xml`) — evidence that once you accept comments you must build
  a second policy engine, which is a different product.
* **Cost of refusing:** zero for the child (comments are not watched by young children; the parent
  who wants them wants a different app).

### Trap 4 — Trending / kiosks

* **Ubiquitous:** 5/5 (`N: MainActivity.java:295`, `L: ui/fragments/TrendsFragment.kt`,
  `P: MainActivity.java:310`, W kiosk cache, and Flow's Explore destinations — which exist *because*
  YouTube retired the trending browse ids, `F: innertube/pages/explore/ExploreDestinations.kt:4-16`).
* **Why it hurts us concretely:** a trending tab is *by definition* a list of channels not in the
  allowlist. It cannot be filtered into compliance — filtering it leaves an empty screen, so the
  feature is either absent or a violation. It also imports the "what is popular today" pressure that
  the product exists to remove.
* **Cost of refusing:** one fewer tab.

### Trap 5 — Subscription *discovery* (in-app channel search + a subscribe button)

* **Ubiquitous:** channel search exists in all five, and in every one the "subscribe" action sits one
  tap away from any search result (`N: local/subscription/SubscriptionManager.kt`,
  `W: local/subscription/ChannelSubscriptionActions.kt:55`, `W: local/subscription/StreamSubscriptionActions.kt:68`).
* **Why it hurts us concretely:** "subscribe" is *the parent's verb* in our model
  (spec u1–u8: only ebeveyn modu edits the allowlist). Exposing the action in child mode means the
  child can extend the allowlist — the exact failure WizeStream guards with 11
  `isSubscriptionAllowed` call sites (`W: fragments/list/channel/ChannelFragment.java:601,619,771,877`),
  i.e. a manual guard per surface, which is the pattern we rejected (Answer 3).
* **Cost of refusing:** the child cannot add a channel; that is the product.

### Honourable mention — new-video notifications

LibreTube ships a `NotificationWorker` (`L: workers/NotificationWorker.kt:98-105`). It is a pull back
into the app *and* a bypass surface (spec u30 treats notifications as an attack path). Do not build
it; the feed already answers "anything new?" when the child opens the app.

---

# Answer 3 — Which small features punch above their weight for a kid audience

Ranked by (perceived benefit to a child) ÷ (lines of code), with the code that proves the price.

1. **Resume position — the single best ratio in this corpus.** 16 lines of entity in LibreTube, 84 in
   NewPipe, and it converts "I lost my place, I'm done" into "it remembered". A child watching the
   same 40-minute video across three days is the *normal* case, not the edge case.
   `L: db/obj/WatchPosition.kt`, `N: database/stream/model/StreamStateEntity.kt:30`.
2. **"Watch again" / continue-watching list — 29 lines.** Take the history we already must keep
   (u20), apply a start/finish rule, sort by recency: Flow's rule is exactly that
   (`F: data/local/ContinueWatchingRule.kt`; used by `F: widget/recent/RecentlyPlayedSource.kt:45`).
   This is the *replacement* for autoplay, and it is a list the child controls.
3. **Big, single-purpose tap targets.** This is a design constraint, not a feature — and the
   evidence for it is negative: every client's list rows carry long-press menus
   (`show_hold_to_append_key`, `StreamDialogDefaultEntry` with ~15 actions per item). A kid-targeted
   row has *one* action: play. That means deliberately *not* porting
   `N: info_list/dialog/StreamDialogDefaultEntry.java` — the cheapest feature here is the menu we
   do not build.
4. **One-tap offline + a progress the child can read.** All five have the queue; the differentiator
   is that the button is on the video (not behind a download sheet) and that progress is a number, not
   a spinner. Spec u25 asks for exactly this; `ticket-09-10-downloads.md` prices it.
5. **The remaining-time chip + the stop screen.** Not a "feature" in the competitors' sense — it is
   the product's voice. Flow's `TimesUpScreen` is the only reference implementation in the corpus
   (`F: ui/screens/settings/wellbeing/TimesUpScreen.kt:52-88`): today's total, the limit it hit, one
   Close, one Keep watching. Copy the shape, refuse the mechanism (no free extension).
6. **Captions default-on.** Only LibreTube has a default-subtitle setting
   (`L: constants/PreferenceKeys.kt:60`). For 6–9-year-olds still reading, captions are a comprehension aid; it is
   one preference and one extractor field.

**What is *not* a cheap win, despite looking like one:**

* **Sleep timer.** Tempting (4/5 have it, 100–170 lines each) but it is redundant for us: the
  **günlük bütçe already ends the session**, and it ends it with the right message. A sleep timer is
  for an adult who fell asleep with headphones on. Defer; the budget is the feature.
* **PiP.** It keeps the video visible *outside* the app, which is a UX nicety for adults and a way to
  watch while doing something else for a child. It also adds a second lifecycle for the ledger. Later.
* **SponsorBlock / DeArrow.** Both are cheap to port and both are wrong here: DeArrow replaces titles
  and thumbnails with *user-generated* ones — untrusted metadata entering a product whose premise is
  that a human vetted the channel. SponsorBlock adds a third-party call and a `CC BY-NC-SA` data
  dependency. Both are already out of scope in the spec; this note adds the reason.

---

# Answer 4 — What WizeStream's kid mode actually does, and what "fail-open" means here

WizeStream is the only client in the corpus with a parent PIN, so it deserves a precise reading. It
has **two independent mechanisms** that are commonly conflated:

* **Kids Mode** (`W: profiles/KidsMode.kt`) — a boolean per profile, PIN-gated.
* **Content Blocking** (`W: util/ContentBlockingHelper.java`, 594 lines) — a separate feature with its
  own switch (`W: res/xml/content_blocking_settings.xml:5` `content_blocking_enabled_key`).

### 4.1 What Kids Mode blocks (verified)

| Blocked | Evidence |
|---|---|
| YouTube search — at the extractor facade, not the UI | `W: util/ExtractorHelper.java:107,125,146,413,432` throw `kids_mode_search_disabled`; `:241` blocks suggestions too |
| Search entry points in the UI | `W: fragments/MainFragment.java:476,863`; `W: fragments/list/search/SearchFragment.java:722,1206`; `W: util/NavigationHelper.java:448,471,806` |
| Subscription mutations | `isSubscriptionAllowed` × 11: `W: info_list/dialog/InfoItemDialog.java:479`, `W: fragments/list/channel/ChannelFragment.java:601,619,771,877`, `W: fragments/list/BaseListFragment.java:362`, `W: local/subscription/{Stream,Channel}SubscriptionActions.kt:68,55`, `ChannelFeedRefreshMenu.kt:234` |
| Subscription group edits / colour / transfer | `W: local/subscription/SubscriptionGroupActions.kt:35,70,149`, `GroupColorPreferences.kt:35`, `GroupProfileTransfer.kt:39` |
| Settings (whole screen), profile switching, profile rename/delete | `W: settings/SettingsActivity.java:174`; `W: profiles/ProfileManager.kt:40,49,118,133`; `W: MainActivity.java:775` (profile switcher asks the PIN first) |
| Plugin management, NSFW plugin choices | `W: plugin/PluginManager.kt:108`, `PluginNsfwPreferences.kt` |
| Tab / sidebar customisation, channel-section edits | `W: settings/tabs/SidebarVisibility.kt:54`, `HomeTabPresentation.kt:90`, `ChannelSectionPreferences.kt:38`, `ChannelSectionDialog.kt:19` |
| Service visibility changes | `W: util/ServiceVisibility.kt:144` → `ACCESS_DENIED` |

Volume, for honesty: **85 `KidsMode.*` call sites across 47 files** at this pin (28
`requiresParentAccess`, 18 `isSearchAllowed`, 16 `isEnabled`, 11 `isSubscriptionAllowed`, the rest
PIN plumbing). The earlier note's "246 call sites" counted something broader; the file count (47 vs
48) agrees. Either way the shape is the same: **one manual guard per surface.**

### 4.2 What it does *not* do

1. **It does not filter content — by its own description.**
   `W: res/values/kids_mode.xml:4`: *"Disable YouTube search and hide subscription actions in this
   profile. A parent PIN protects settings and switching profiles. **This does not filter video
   content.**"* The home/kiosk feed keeps rendering whatever YouTube offers; only search and the
   subscribe/edit actions are removed.
2. **It does not gate playback.** `W: fragments/detail/VideoDetailFragment.java` contains **zero**
   references to `KidsMode` or to blocking; `W: RouterActivity.java` likewise. A share-sheet link, a
   notification, a deep link or an external `ACTION_VIEW` therefore plays any video the extractor can
   resolve, in kids mode, with the PIN set.
3. **It has no time limit and no schedule.** 0 hits for daily limit / bedtime / curfew / screen time
   in `wizestream/app/src/main`. `learning_settings.xml` is study aids (notes, reminders, difficulty),
   not a budget.
4. **It does not survive app-data-clear** — same as every in-app control, and the same caveat ADR-0004
   already documents for us.

### 4.3 What "fail-open" means here, precisely — four mechanisms

"Fail-open" is not a rhetorical label; it is four separate decisions in `ContentBlockingHelper`:

1. **"Enabled" means "apply rules", and a fresh install has no rules ⇒ allow.**
   `isBlocked` starts with `if (!enabled || item == null) return false;`
   (`W: util/ContentBlockingHelper.java:492-494`), and `getRules` computes `enabled` from the
   content-blocking switch (`default true`, `W: res/xml/content_blocking_settings.xml:8`) **AND** the
   per-surface multi-select (`:18`, all seven targets pre-selected). But the rule sets themselves are
   empty on a fresh install (`blocked_videos_key`, `blocked_channels_key`, `blocked_keywords_key`,
   `allowed_channels_key`, `W: util/ContentBlockingHelper.java:48-56`), and the switch can be turned
   off outright. So the security-relevant statement is not "it is disabled by default" — it is
   **"Kids Mode never enables, forces or validates content blocking"**: `KidsMode.kt` contains no
   reference to `ContentBlockingHelper`, the two features are orthogonal settings, and with no rules
   the app restricts nothing. Additionally, `enabled` is a *per-target* value, so deselecting one
   surface (say `RELATED_ITEMS`) removes it from filtering without touching any rule.
2. **Unknown identity ⇒ allow.** `isAllowedChannel` requires a non-blank URL
   (`:545-547`), and `isBlockedChannel` only matches a blank-URL item against an explicit
   *blocked name* rule (`:549-556`). An item with no uploader URL and a title with no blocked keyword
   is **not** blocked. "I cannot tell whose this is" resolves in the item's favour.
3. **The allowlist is an exemption, not a restriction.** `allowed_channels_summary` says so in the
   app's own words: *"Channel exceptions to keyword, channel, and AiSList hiding rules."*
   (`W: res/values/allowed_channels_strings.xml`). And `isBlocked` returns `false` on a match
   (`:505,517,533`) — membership *removes* blocking. There is no expression in this model for
   "only these channels"; that inverse rule does not exist in the code.
4. **Enforcement is render-time and per-surface.** Blocking runs where a list row is bound
   (`W: info_list/InfoListAdapter.java:186`, `W: local/feed/FeedItemFilter.kt:24`,
   `W: recommendations/LocalRecommendations.kt:368`, `W: local/playlist/smart/SmartPlaylistsDialog.kt:208`,
   `W: fragments/list/chat/LiveChatFragment.kt:353`) and only for the surfaces selected in
   `content_blocking_targets_key` (`Target` enum: `SEARCH, KIOSKS, RELATED_ITEMS, CHANNEL_PAGES,
   SUBSCRIPTIONS, REMOTE_PLAYLISTS, COMMENTS`, `W: util/ContentBlockingHelper.java:218-225`). Nothing
   in the player path consults it.

And a fifth, structural one: **`isBlocked` takes an `InfoItem`.** A video being played is a
`StreamInfo`, which is not an `InfoItem`. The type signature itself makes "this video may not play"
inexpressible — which is why Answer 4.2 item 2 is not a missing call but a missing concept.

### 4.4 The one thing worth stealing

The PIN. `W: profiles/KidsMode.kt:21,77-108` is the cleanest of the corpus: PBKDF2-HMAC-SHA256 (SHA-1
fallback below API 26), 120 000 iterations (`:21`), 16-byte `SecureRandom` salt, 256-bit output,
algorithm stored alongside the hash, `MessageDigest.isEqual` for comparison, 4–8 digits, 5 failures
→ 30 s lockout (`:101-103`), and `parentAccess` held as a `@Volatile` in-memory flag that resets when
the process dies. It is *weaker* than ADR-0004 on two axes we already decided — no escalating ladder
(30 s every 5 failures, `:102-103`), and `retryAfterMillis` compares against
`System.currentTimeMillis()` (`:108`), so moving the device clock forward clears the wait. Our
6-digit / 600 000-iteration / escalating-counter-before-verify design stands; the file is still the
cleanest reference for the encoding.

---

# eytb v1 için önerilen özellik seti

Legend: **ŞİMDİ** = v1 kapsamı · **SONRA** = v1 sonrası eklenebilir; hiçbir ADR/güvenceyi
bozmaz, yalnızca bugün gerekmiyor · **ASLA** = yapılmayacak, çünkü bir değişmezi (ADR-0001…0004,
spec "Kapsam dışı", AGENTS.md lisans kuralı, gizlilik duruşu) doğrudan bozar.

| Özellik | Karar | Tek satır gerekçe |
|---|---|---|
| Allowlist kanallarının son videolarından feed | **ŞİMDİ** | Spec u15; tek başlangıç yüzeyi, yerel indeksten gelir (ADR-0003) |
| Media3 oynatma, ayrı DASH ses/video | **ŞİMDİ** | VISIONOS DASH-only, muxed fallback yok (`ticket-07-playback.md`) |
| İçerik kapısı: tek `ContentSource` + decorator, ret=ret | **ŞİMDİ** | ADR-0001; beş istemcinin hiçbirinde oynatma anında politika yok (matriste tek satırı bile yok) |
| `PolicyEngine`: allowlist + program penceresi + bütçe | **ŞİMDİ** | Saf Kotlin, Android'siz test (ticket 02/08) |
| Güvenilir saat: monoton + duvar saati çıpası, sıçrama kaydı | **ŞİMDİ** | Spec u35; Flow'un `elapsedRealtime` yaklaşımı doğrular (`F: notification/DailyLimitGuard.kt`) |
| PIN ebeveyn modu, varsayılan çocuk modu, yeniden kilitlenme | **ŞİMDİ** | ADR-0004; WizeStream PIN'i ~120 satır (Answer 4.4) |
| Kaldığı yerden devam | **ŞİMDİ** | Spec u19; en iyi maliyet/algı oranı (Answer 3.1), 16–84 satır |
| İzleme geçmişi (yalnızca allowlist içeriği) | **ŞİMDİ** | Spec u20; "tekrar izle" listesinin tabanı |
| Kalan süre göstergesi + azarlamayan duruş ekranı | **ŞİMDİ** | Spec u21–u22; Flow'un `TimesUpScreen` şekli, mekanizması değil |
| Tek dokunuşla indirme + ilerleme + silme | **ŞİMDİ** | Spec u24–u26; giga/Mission olgun (`ticket-09-10-downloads.md`) |
| İndirmenin de bütçeden düşmesi, allowlist'ten çıkınca oynamaması | **ŞİMDİ** | Spec u31/u33; indirme bir yetki değil (GLOSSARY) |
| Arka planda ses + bildirim kontrolleri | **ŞİMDİ** | Spec u18; Media3 servisi doğru kurulunca bedava |
| Yerel arama indeksi (allowlist içi) | **ŞİMDİ** | ADR-0003; YouTube `search` endpoint'ine çağrı yok |
| "Tekrar izle" / devam listesi | **ŞİMDİ** | Autoplay'in yerine geçen tek özellik; Flow'da 29 satır (Answer 3.2) |
| İlgili videolar: **v1'de hiç gösterilmez** | **ŞİMDİ (gizle)** | YouTube'un rail'i allowlist dışı kanal listesidir (Answer 2, trap 1) |
| İlgili videolar: allowlist kanallarından yeniden inşa | **SONRA** | Spec u27; indeks ısındıktan sonra aynı kapıdan geçen kendi sorgumuz |
| Kalite seçimi (elle + otomatik) | **SONRA** | 5/5 var, ama veri tasarrufu ayarıyla da çözülür; oynatmayı engellemez |
| Altyazı: kanal seçimi + varsayılan altyazı açık | **SONRA** | Erişilebilirlik; LibreTube `DEFAULT_SUBTITLE` tek satır (§G) |
| Oynatma hızı | **SONRA** | Pahalı değil (5/5) ama çocuk için faydası düşük; spec "varsayılan dışı hız"ı kapsam dışı sayıyor |
| Uyku zamanlayıcısı | **SONRA** | Bütçe oturumu zaten bitiriyor; uyku zamanlayıcısı yetişkin özelliği (Answer 3) |
| PiP | **SONRA** | Uygulama dışında izleme; deftere ikinci bir yaşam döngüsü ekler (Answer 3) |
| Çoklu çocuk profili | **SONRA** | Bir değişmezi bozmaz ama profil başına allowlist/bütçe ayrı bir tasarım gerektirir; spec v1'de kapsam dışı |
| İçe aktarma (NewPipe JSON / Takeout) | **SONRA** | Ebeveyn kurulumunu hızlandırır; veri adaptörü, politika değil (ADR-0003'ü etkilemez) |
| Abonelik grupları | **SONRA** | 5/5 var ama v1 allowlist'i küçük; gruplama sonra anlamlı |
| Otomatik oynatma (autoplay / kuyruk zinciri) | **ASLA** | Bütçeyi karar verilmeden harcar, kanallar arası zincir = allowlist bypass (Answer 2, trap 2) |
| Yorumlar, yorum yanıtları, canlı sohbet | **ASLA** | Kapının sözlüğünde metin yok; ikinci bir politika motoru gerekir (Answer 2, trap 3), spec kapsam dışı |
| Trending / kiosk sekmeleri | **ASLA** | Tanımı gereği allowlist dışı kanal listesi; filtrelenince boş ekran (Answer 2, trap 4) |
| Uygulama içi kanal arama + "abone ol" | **ASLA** | Abone olmak ebeveynin fiili; çocuk modunda allowlist'i çocuk genişletir (Answer 2, trap 5) |
| Yeni video bildirimleri | **ASLA** | Bypass yüzeyi (spec u30) + uygulamaya geri çeken dürtü (Answer 2, honourable mention) |
| SponsorBlock | **ASLA** | Spec kapsam dışı; üçüncü taraf çağrı + `CC BY-NC-SA` veri bağımlılığı (Answer 3) |
| DeArrow başlık/görsel | **ASLA** | Kullanıcı üretimi metadata; kanalı insan denetlemiş olma öncülünü bozar (Answer 3) |
| Google hesabı / YouTube abonelik senkronu | **ASLA** | Spec kapsam dışı; gizlilik duruşu (u39) hesapsızlık üzerine kurulu |
| Uzak geçmiş/abonelik senkronu (kendi sunucumuz dahil) | **ASLA** | Sunucu bileşeni yok (spec "Kapsam dışı"); tüm durum cihazda kalır |
| Chromecast / Android TV / Wear / iOS | **ASLA** | `media3-cast` lisans gereği yasak (AGENTS.md); diğerleri spec'te kapsam dışı |
| Analytics / çökme raporlama | **ASLA** | u39: yapısal olarak hiç bulunmamalı (5/5 istemcide de yok) |

---

## Corrections to earlier notes (dated 2026-12-12)

1. **`yt-clients-comparison-5.md` §2.3, row "Daily budget / schedule windows", says "none" for all
   five. That is now false for Flow.** Flow ships a daily watch-time limit: policy
   `F: data/wellbeing/DailyLimitPolicy.kt` (15-minute steps, default 120, 5-minute warning, 15-minute
   "keep watching" extension, day rollover that refuses a fresh day when the clock moves back),
   enforcement `F: notification/DailyLimitGuard.kt` (counts on `elapsedRealtime`, pauses the video,
   shorts and music players), storage `F: data/wellbeing/DailyLimitStore.kt` (plain DataStore), UI
   `F: ui/screens/settings/wellbeing/`. It remains true that **no** client has a *schedule window*,
   and true that none of this is parent-locked: the switch lives in normal Settings, there is no PIN,
   and "keep watching" costs a 30-second wait. The comparison's conclusion (nothing to fork for
   budget enforcement) survives; its factual row does not.
2. **The "246 `KidsMode` call sites" figure should be quoted as 85 call sites across 47 files** at
   `wizestream@1b598b2` (`rg -o 'KidsMode\.[A-Za-z]+' app/src/main`). The *argument* (manual guards
   per surface) is unchanged and now has a per-surface table (Answer 4.1).
3. **"WizeStream blocking is above the data layer" needs one refinement:** its search/subscription
   guards are *inside* `ExtractorHelper` (`W: util/ExtractorHelper.java:107-146`), i.e. below the UI —
   the same place NewPipe's facade sits. The blocking of *items* is render-time. So the accurate
   statement is: **two mechanisms, one of which is below the UI and one of which is at the adapter**,
   and neither gates playback.

## Open questions this note does not close

1. **Does any client's related rail ever respect a channel set?** Verified: no (§C). Whether Flow's
   `PlaybackLoadController` + `FeedExclusions` covers *all* related paths (58 call sites) was not
   re-audited here; the earlier note's "scatter" finding stands.
2. **What does a "nice" related rail look like with 5 allowlisted channels?** Not answerable from
   source; it is a design question for `ticket-07-playback.md` §6.2.
3. **Is WizeStream's blocking switch intended as a parental control at all?** Its strings describe it
   as content blocking with exemptions, not as a kids feature. The intent is `(unverified)`; the
   behaviour is verified.
4. **TalkBack reality of each app.** Content-description counts are a proxy; no client ships an
   accessibility test suite. Any a11y claim about these apps is `(unverified)` beyond the code shape.

## Sources

Primary: the five pinned clones under `references/` (`newpipe@a3e8fde`, `libretube@21f3528`,
`flow@1ee128f`, `pipepipe/PipePipeClient@7cdb1ff`, `wizestream@1b598b2`), read with `rg`/`read`;
every claim above carries its own `path:line`. Files quoted most:
`wizestream/app/src/main/java/org/schabi/newpipe/profiles/KidsMode.kt`,
`…/util/ContentBlockingHelper.java`, `…/util/ExtractorHelper.java`,
`…/res/values/kids_mode.xml`, `…/res/values/allowed_channels_strings.xml`;
`flow/app/src/main/java/io/github/aedev/flow/data/wellbeing/DailyLimitPolicy.kt`,
`…/notification/DailyLimitGuard.kt`, `…/data/local/ContinueWatchingRule.kt`,
`…/player/FeedExclusionsSource.kt`;
`libretube/app/src/main/java/com/github/libretube/constants/PreferenceKeys.kt`,
`…/ui/tools/SleepTimer.kt`, `…/db/obj/WatchPosition.kt`, `…/enums/ImportFormat.kt`;
`references/newpipe/app/src/main/res/xml/content_settings.xml`,
`…/local/history/HistoryRecordManager.kt`, `…/player/ui/VideoPlayerUi.java`.

Secondary (not re-derived): `docs/research/yt-clients-comparison-5.md`,
`docs/research/unofficial-yt-clients.md`, `ticket-07-playback.md`, `ticket-09-10-downloads.md`,
`docs/adr/0001..0004`, `GLOSSARY.md`, `.scratch/eytb-v1/spec.md`.
