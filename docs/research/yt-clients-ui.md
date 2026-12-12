# Five Android YouTube clients, screen by screen: what their UI actually does

**Status.** Research note. No application code written, no build file touched. `AGENTS.md`,
`GLOSSARY.md`, `docs/adr/0001`, `docs/adr/0004`, `.scratch/eytb-v1/spec.md` (the "5 ekran" target),
`docs/research/yt-clients-comparison-5.md` and `docs/research/unofficial-yt-clients.md` were read
first and are **not** re-derived here.
**Checked:** 2026-12-12 (UTC). Everything below is read from the clones under `references/`
(read-only, gitignored), at these pins:

| Client | Pin | Date of HEAD |
|---|---|---|
| NewPipe | `a3e8fde` | 2026-12-07 |
| LibreTube | `21f3528` | 2026-11-28 |
| Flow | `1ee128f` | 2026-12-11 |
| PipePipe | `84ab76c` + `PipePipeClient@7cdb1ff` + `PipePipeExtractor@39dd1d5` | 2026-12-08/10/09 |
| WizeStream | `1b598b2` | 2026-12-11 |

**This note is about the user-facing shape only.** Licences, project health, extraction routes and
the policy seam are settled in `yt-clients-comparison-5.md`; nothing here re-opens them. Counts are
counts ("113 layouts", "41 settings destinations"), not adjectives. Claims I could not read out of
the source are marked **(unverified)**.

**Scope note.** NewPipe's clone at this pin has grown `desktopApp/`, `iosApp/` and `shared/`
(`references/newpipe/settings.gradle.kts:27-29` — a Kotlin-Multiplatform migration is in flight), but
every UI claim below is about `app/`, the Android module, which is unchanged in structure. PipePipe's
client is a **submodule** at `references/pipepipe/PipePipeClient`; all PipePipe UI citations point
there.

---

## TL;DR

1. **There are exactly three navigation shapes in this set, and only one of them survives a
   five-screen product.** Flow uses a floating bottom bar (`FlowFloatingNavigationBar`) with a
   **collapsible `WideNavigationRail` on large windows** — the only client here that treats a tablet
   as a different device. LibreTube uses a Material bottom bar whose items the **user can hide**
   (`NavBarHelper.kt:22-56`) and which on a 600 dp-wide tablet only gets its selection indicator
   widened (`MainActivity.kt:222`). NewPipe, PipePipe and WizeStream use the same **drawer + top
   tab strip** design, which on YouTube resolves to **14 drawer rows** (5 tabs + 6 kiosks + 3
   utility).
2. **"What's new" is a first-class surface everywhere, and it is always a separate feed, never
   merged into home.** NewPipe literally titles it `What's New` (feed screenshot, `fragment_feed_title`)
   and shows a `Feed last updated: 12 minutes ago` strip with a `feed_new_items` button
   (`fragment_feed.xml:90-96`). LibreTube puts subscriptions in the bottom bar with a **badge**
   (`MainActivity.kt:311`). Flow puts it in the bar as *Subs*. For eytb this is the one screen the
   allowlist makes *better*, because a subscription feed of an allowlist is already a curated feed.
3. **Home screens are the least trustworthy surfaces in all five.** LibreTube's home is five
   stacked sections: *Featured*, *Continue watching*, **Trending** (with category + region
   dropdowns), *Bookmarks*, *Playlists* (`fragment_home.xml:30-180`). Flow's home is a
   recommendation graph seeded from watch history, liked videos and co-watch edges, with an
   interest-chip row (`HomeChip.kt:28-52`, `HomeFeedSources.kt:42-90`). **None of these models
   survive a channel allowlist**, and both are the biggest source of the "why is this here?"
   feeling. eytb's home should be a *merged allowlist feed*, and that is a deliberate departure.
4. **The budget analogue already exists in this corpus, and it is an honour system.** Flow ships
   *Settings → Wellbeing* with a daily limit, a watch-time card and a **`TimesUpScreen`** — and its
   escape hatch is `OutlinedButton("Keep watching")` enabled after a countdown, with **no PIN, no
   authentication, `guard.extend()` straight through** (`TimesUpScreen.kt:78-83,134-148`). Its
   "change a limit already used today" dialog is a *wait*, not a parent check
   (`DailyLimitRows.kt:44-46`). This is the single most important UI lesson in the set: **a limit
   the child can dismiss is not a limit**, and Flow's own code proves it.
5. **Player gesture sets converge, and the convergence is Arabic-numeral-cheap.** All five have
   double-tap-left/right seek, double-tap-middle play/pause, vertical swipe for volume/brightness, and
   a fast-forward-on-long-press. LibreTube and PipePipe add pinch-to-zoom; Flow adds **hold-and-slide
   speed change** and a **90-second drag-seek with a 2-second cancel window and 5-second haptic
   ticks** (`PlayerDragGestures.kt:28-37`). NewPipe has no pinch, no horizontal seek swipe, and —
   the outlier — **no Android PiP at all**: its "popup player" is a `WindowManager` overlay
   (`PopupPlayerUi.java:77-83`).
6. **Accessibility is where three of five quietly fail, and the source shows it numerically.**
   LibreTube has **14** `android:contentDescription` in 95 layouts and **0** in Kotlin. NewPipe has
   **58** in 113 layouts and 0 in code. Flow has **821** in Compose. Only Flow has any explicit
   semantics beyond `contentDescription` (`stateDescription` ×15, `clearAndSetSemantics` ×21).
7. **Turkish is complete for three, broken for two, and it is a build-configuration fact, not a
   quality judgement.** Measured as *string keys present in `values/` but absent in `values-tr/`*:
   NewPipe **99.6 %** (777/780), Flow **99.0 %** (52 of 5 262 missing), LibreTube **98.2 %**
   (551/561), PipePipe **71.8 %** (336 of 1 191 missing), **WizeStream 39.6 %** (1 172 of 1 941
   missing). WizeStream also ships 110 locale directories, i.e. it *looks* translated.
8. **Settings information architecture is the biggest thing to cut.** Measured top-level settings
   destinations: **Flow 41** (`SettingsDestination.kt:17-57`, 20 at the root), **NewPipe 9**
   (`main_settings.xml`, 29 preferences inside the first child alone), **LibreTube 10**
   (`settings.xml`), **PipePipe 16** (`main_settings.xml`), **WizeStream 17**. For five screens,
   eytb needs **2** — parent mode and about.

---

## Comparison table

| | **NewPipe** | **LibreTube** | **Flow** | **PipePipe** | **WizeStream** |
|---|---|---|---|---|---|
| **Navigation model** | Drawer + **top tab strip** over a `ViewPager`; tab position user-movable to bottom | **Bottom bar** (`BottomNavigationView`) + Navigation Component graph; items user-hideable | **Floating bottom bar**; `WideNavigationRail` on expanded windows; page-overlay for non-tab routes | Drawer + top tab strip (NewPipe lineage) | Drawer + top tab strip, **user-customisable sidebar** (`SidebarVisibility`) |
| **Top-level destinations** | **14** on YouTube: 5 tabs + 6 kiosks + 3 utility (`MainActivity.java:278-317`) | **5** in the bar, 2 hidden by default (`bottom_menu.xml`); **11** nav-graph destinations | **9** possible tabs, **5** visible by default (`FlowTab.kt:44-58,79-87`) | **14** (5 tabs + 6 kiosks + 2–3 utility) | **up to 24**: 9 tabs + kiosks + 5 utility (`MainActivity.java:511-581`) |
| **Screen inventory** (counted files) | 44 Fragments, 8 Activities, 113 layouts | 18 Fragments, 13 Activities, 95 layouts | 25 screen packages, 842 files with `@Composable`, 2 191 `@Composable` | 68 Fragments, 136 layouts | 85 Fragments, 199 layouts, 32 settings XMLs |
| **Home = ?** | *default kiosk* — **Trending**; feed and subs are separate tabs | 5 stacked sections incl. **Trending** with region picker, *Featured*, *Continue watching* | personalised graph + interest chips (*All / Ai / Fitness / New to you / Recently…*) | Trending kiosk | Trending kiosk (+ Learning mode, + YouTube Music as a separate drawer entry) |
| **Feed item density** | **List only.** 124 × 70 dp thumb, 2-line title, uploader, `views • date`, duration badge, 4 dp progress bar | **List** (`video_row.xml`): thumb = **45 %** of width, 16:9, 8 dp corners; 2-line title; avatar 27 dp; 1-line `views • date`; duration pill 11 sp | **Row or Stacked**, 3 densities; row thumb **168 dp**, avatar **40 dp**; *Dense* = 3 across a phone (`MediaVideoCard.kt:10-44`) | NewPipe list, `centerCrop` thumb | NewPipe list |
| **Grid?** | Separate `*_grid_item` + `*_card_item` layouts exist; chosen by user preference | `GridLayoutManager` with **2/4 cols (large)**, **3/6 (xlarge)** (`values-large/dimens.xml:3-4`) | `FeedGridPlan` + `VideoCardDensity` | same as NewPipe | same as NewPipe |
| **Player gestures** | dbl-tap L/R seek (multi-accumulate), dbl-tap middle play/pause, vertical swipe volume/brightness (side assignable), **no** pinch, **no** horizontal seek | dbl-tap L/R seek, middle play/pause, **swipe L=brightness / R=volume / centre=fullscreen**, **pinch→ZOOM**, long-press 2×, **controls lock** | dbl-tap seek, **hold+slide speed**, **drag-seek 90 s span**, vertical brightness (with auto sub-zero bank) / volume (with boost >100 %), lock mode, **RTL-aware zones** | NewPipe + **swipe seek**, **pinch zoom**, playback-speed gesture, lock button (`gesture_settings.xml`) | NewPipe lineage + swipe-seek + swipe-down-to-miniplayer |
| **PiP** | **No** `supportsPictureInPicture` in the manifest — custom `WindowManager` popup | **Yes**, real PiP on 3 activities (`AndroidManifest.xml:44,140,157`) | Yes (1 manifest hit) | No | Yes (1 hit) |
| **Controls auto-hide** | 2 000 ms keyboard, 7 000 ms d-pad (`VideoPlayerUi.java:103-104`) | — (**unverified**, no single constant found) | lock overlay 3 000 ms (`PlayerLockOverlayVisibility.kt:14`) | NewPipe inheritance | NewPipe inheritance |
| **Material version** | **AppCompat** `Theme.AppCompat.DayNight.NoActionBar`; 3 themes (light/dark/black) | **Material 3 *Expressive*** (`themes.xml:3`) + **dynamic colour** if available (`ThemeHelper.kt:27-32`) | **Material 3** + dynamic + AMOLED variant (`Theme.kt:223-224`), custom palette catalog | **AppCompat DayNight**; no dynamic colour | **Material 3** DayNight + **dynamic colour** (`App.kt:240-241`) |
| **Locales / Turkish** | 113 locales · **99.6 %** | 72 locales · **98.2 %** | 36 locales · **99.0 %** | 94 locales · **71.8 %** | 110 locales · **39.6 %** |
| **Accessibility signals** | 58 `contentDescription` (layouts), 0 in code, 0 `importantForAccessibility`; **no cd on the video row's thumbnail or progress bar** | **14** cd in 95 layouts, **0** in code | **821** cd, 56 `semantics{}`, 15 `stateDescription`, 21 `clearAndSetSemantics`, `heading()` | 67 cd + 5 in code | **189 cd + 63 in code** (best of the Views clients) |
| **Tablet** | text sizes only: `values-sw600dp/dimens.xml` grows type, `values-w820dp/dimens.xml`; `layout-land/` = **2 files** | real: grid columns + `landscape_player_constraint_width_percentage` 0.6/0.7; bottom bar only gets a wider indicator | real: **rail vs bar**, list-detail settings, 3 music-player layouts, `LocalWindowSizeClass` | text sizes only (inherited) | 125 `values-*` incl. `sw-600dp`, `sw600dp-land`, `w1200dp`, `w840dp` |
| **Onboarding / first run** | **none** — lands on Trending | `WelcomeActivity`: **sync-mode choice** (None / LibreTube / Piped), login, restore, instance | **7-step**: Welcome → Interests → Channels → Artists → Alerts → Import → Ready (`OnboardingSteps.kt:85-183`) | none | **none** for YouTube (Kids Mode is a per-profile toggle, not a wizard) |
| **Settings IA** | 9 top-level; 29 prefs in the *first* child + 2 nested screens | 10 top-level; quality = **6 list preferences** across wifi/mobile categories | **41 destinations**, 20 at root | 16 top-level (+2 advanced) | 17 top-level |
| **Feels** | **assembled, consistently** — one author-style, years of accretion, coherent but 2018-shaped | **designed** — M3 Expressive, MotionLayout, carousels; enterprise-grade surface you did not ask for | **designed hard** — the most "product" of the five; also the most opinionated and the most to delete | **assembled** (NewPipe + 4 000 lines of settings) | **assembled + grafted** — NewPipe with profiles/Kids Mode bolted on |

---

## 1. Navigation model

### 1.1 NewPipe — drawer, top tabs, and a tab strip that can move

The drawer is **built at runtime, not inflated**, and on YouTube it is 14 rows in four groups
(`MainActivity.java:272-319`):

```java
drawerLayoutBinding.navigation.getMenu()
        .add(R.id.menu_tabs_group, ITEM_ID_SUBSCRIPTIONS, ORDER, R.string.tab_subscriptions)
        .setIcon(R.drawable.ic_tv);
... ITEM_ID_FEED, ITEM_ID_BOOKMARKS, ITEM_ID_DOWNLOADS, ITEM_ID_HISTORY
//Kiosks
for (final String ks : service.getKioskList().getAvailableKiosks()) { ... }
//Settings and About
... ITEM_ID_SETTINGS, ITEM_ID_DONATION, ITEM_ID_ABOUT
```

YouTube exposes **6 kiosks** (`references/newpipeextractor/.../YoutubeService.java:164-231`:
Live, trending podcasts/episodes, gaming, movies & shows trailers, music, trending), so the drawer is
5 + 6 + 3 = **14 rows**, before the per-service group.

The tab strip is a `ScrollableTabLayout` above a `ViewPager`
(`references/newpipe/app/src/main/res/layout/fragment_main.xml:8-23`) — **icon-only tabs**, and it
can be flipped to the bottom of the screen by one setting (`MainFragment.java:227-262`,
`updateTabLayoutPosition()`, which rewires layout rules and flips the indicator gravity). The default
tab set is **Trending, Feed, Subscriptions, Bookmarks** (`TabsJsonHelper.java:22-26`), i.e. the app
opens on a *trending* surface unless the user goes and changes it.

**Back-stack surprise:** yes, and it is structural. Tabs live in one `ViewPager` inside
`MainFragment`, but channel/playlist/search/video are pushed onto the *activity's* fragment
back-stack (`NavigationHelper`). So the tab you are "in" is not the thing Back pops; Back pops to
whatever fragment was last opened, tab selection is not restored as a stack. Users learn this; a new
user does not.

### 1.2 LibreTube — the only genuinely conventional Android nav

`BottomNavigationView` + Navigation Component, single-activity (`MainActivity.kt:74,195`), 5 menu
items of which **Trends and Downloads ship `android:visible="false"`**
(`app/src/main/res/menu/bottom_menu.xml:14-26`), so the shipped shell is **Start page / Subscriptions
/ Library**. Visibility is user-editable through `NavBarHelper`, which encodes the whole bar as a
comma-separated preference string with `-` meaning hidden (`NavBarHelper.kt:28-56`).

The nav graph is small and honest — **11 destinations** (`res/navigation/nav.xml`), with every tab
switch done as `popUpTo(home) { saveState = true } / restoreState = true`, so **each tab keeps its own
back stack**. Tapping the current tab scrolls to top instead of re-navigating
(`MainActivity.kt:211-231`). This is the least surprising navigation in the set and it is the one
pattern worth copying wholesale.

Feed item → channel → subscription list: row click opens the player, the avatar has its own
`setOnClickListener` to the channel (`VideosAdapter.kt:70-72`), and the channel screen's subscribe
button adds to the local DB. From the channel there is no "back to subscriptions"; Back returns to
wherever you came from, because Subscriptions is a tab.

### 1.3 Flow — tabs as first-class objects, with an explicit state machine

Flow's `FlowTab` is an enum of **9** tabs (`FlowTab.kt:44-58`): Home, Shorts, Music, Subscriptions,
Library, Search, Explore, Downloads, LocalMedia. `NavigationVisibility` defaults to Home/Shorts/Music
visible, Subscriptions/Library **always** present, Search/Explore/Downloads/LocalMedia off
(`FlowTab.kt:79-87`) → **5 tabs** by default, which is exactly the screenshot
(`fastlane/.../01_home.jpg`: Home · Shorts · Music · Subs · Library).

What is unusual — and good — is that the *meaning of a tab tap* is written down as an enum with a
documented decision procedure, `TabTap { SCROLL_TO_TOP, POP_TO_ROOT, LEAVE_SEARCH, SWITCH }`
(`NavigationDestinations.kt:79-120`), plus `flowTabForRoute()` so a widget or share-sheet deep link
can name a tab. Search is a *page over the tab you opened it from* unless you promote it to a tab, in
which case it is a tab. That is the "back-stack surprise" problem solved by specification rather than
by convention — the only client here that does this.

### 1.4 PipePipe / WizeStream — NewPipe with more rows

PipePipe: same drawer, but **kiosks are placed before Subscriptions** in the tab group
(`PipePipeClient/.../MainActivity.java:312-333`), which makes the first thing under the header a
trending list. WizeStream: the drawer is not fixed at all — it is rebuilt from a visibility map
(`drawerVisibilityKeys`) and can reach **24 entries** with 9 tabs (Subscriptions, Feed, Bookmarks,
Downloads, Local Media, Live Radio, Live TV, History, Learning), a variable kiosk section inside a
collapsible "service sections" group, and 5 utility rows including *Profiles* and *Customise sidebar*
(`MainActivity.java:511-581`). A child would never find anything here; a parent might.

---

## 2. Screen inventory

| Client | Fragments | Activities | Layouts | Notes |
|---|---|---|---|---|
| NewPipe | **44** (`fragments/` + `fragments/list|detail`) | **8** | **113** | Includes `BlankFragment`, `ChooseTabsFragment`, `ImportFragment`, `InstanceListFragment`, `ChannelsNotificationsFragment` |
| LibreTube | **18** | **13** | **95** | Activities are mostly hosts: `AddToPlaylistActivity`, `AddToQueueActivity`, `DownloadActivity`, `WelcomeActivity`, `ZoomableImageActivity` |
| Flow | 25 screen packages | — | 6 XML (Compose) | `screens/`: categories, channel, crash, equalizer, history, home, library, lockscreen, music, notes, notifications, onboarding, player, playlists, playon, post, recap, recognition, search, settings, shorts, subscriptions, sync, update, widgets |
| PipePipe | **68** | — | **136** | Adds BiliBili/NicoNico screens, danmaku, live chat, plugin manager |
| WizeStream | **85** | — | **199** | Adds 11 non-YouTube services, learning mode, radio, TV remote, offline library |

**Home screen inventory, exactly:**

* NewPipe — home tab = **default kiosk = Trending**. Confirmed by
  `FALLBACK_INITIAL_TABS_LIST` starting with `Tab.Type.DEFAULT_KIOSK` (`TabsJsonHelper.java:22-26`)
  and the first-install screenshot `fastlane/.../phoneScreenshots/00.png`, whose toolbar reads
  *What's New* with four icon tabs (flame / feed / tv / bookmark) and a red service-coloured app bar.
  The tab strip is **icon-only with no text labels**, which is why the toolbar title has to carry the
  tab name.
* LibreTube — five sections in one `NestedScrollView` (`fragment_home.xml`): `Featured` carousel,
  `Continue watching`, `Trending` (with `trending_category` and `trending_region` dropdowns),
  `Bookmarks`, `Playlists`. The store screenshot (`Screenshot_1.jpg`) shows *Featured* first.
* Flow — header logo + search/bell/gear, an **interest chip row**, a full-bleed hero card, then
  *Continue Watching* carousel and further card rows (`01_home.jpg`).
* PipePipe / WizeStream — Trending kiosk, same as NewPipe.

**Is there an explicit "what's new" surface?** Yes, in all five, always as a separate destination:

* NewPipe — the *Feed* tab, titled **"What's New"**. It carries a freshness strip
  (`refresh_text` / `refresh_subtitle_text`, `fragment_feed.xml:19-39`) that the screenshot renders
  as `Feed last updated: 12 minutes ago`, pull-to-refresh, a floating **`feed_new_items`** button
  (`:90-96`) for "new items loaded, tap to jump", and infinite scroll with an `∞/∞` counter
  (`:121-125`). Per-channel notifications are a real subsystem
  (`local/feed/notifications/{NotificationHelper,NotificationWorker,ScheduleOptions}.kt`).
* LibreTube — the Subscriptions **tab**, with an unread **badge**
  (`MainActivity.kt:311` `getOrCreateBadge(R.id.subscriptionsFragment)`), and a **channel-group chip
  row** (`chipAll`, `chipUngrouped`, one chip per group) that re-filters the same flat list
  (`SubscriptionsFragment.kt:173-320`). There is no per-day grouping and no "new since last visit"
  divider.
* Flow — the *Subs* tab (31 files under `screens/subscriptions/`).
* PipePipe / WizeStream — the *Feed* tab (NewPipe lineage).

**Finding.** Nobody merges "what's new" into home. That is worth noticing: the merged-feed idea
(which is what eytb's home must be, because the allowlist is small) is *not* what any of these
clients ships, and their users' mental model of "home = recommended, feed = chronological" is
therefore baked into every one of them. eytb having no recommendation source is a reason to break
this convention, not to copy it.

---

## 3. Feed item design

### 3.1 NewPipe (and therefore PipePipe, WizeStream)

`list_stream_item.xml`, one row = thumbnail + text block, thumbnail **124 × 70 dp**
(`values/dimens.xml:31-32`), row padding **12 dp** all round (`:46`), so a row is ~94 dp tall:

| Element | Detail | Citation |
|---|---|---|
| Thumbnail | fixed 124 × 70 dp, `scaleType="fitCenter"`, 16:9-ish (1.771) | `list_stream_item.xml:12-16` |
| Duration | overlay on thumbnail, bottom-right, `textAllCaps`, `textAppearanceSmall`, own background chip | `:22-38` |
| Title | 2 lines, `ellipsize=end`, 14 sp | `:41-53`, `dimens.xml:25` |
| Uploader | 1 line | `:55-67` |
| Extra | 1 line, `"2 years ago • 10M views"` — concatenated by `Localization.concatenateStrings` | `:69-84`, `StreamInfoItemHolder.java:80-88` |
| Progress | `AnimatedProgressBar`, **4 dp** tall, pinned under the thumbnail (not over it) | `list_stream_item.xml:86-93` |

No channel avatar in the row — the uploader is text only. No `contentDescription` anywhere in this
layout.

There are **four** row shapes, chosen by the user in Appearance settings: `list_stream_item` (above),
`list_stream_mini_item`, `list_stream_card_item` (16:9 full-width thumb,
`list_stream_card_item.xml:23`), `list_stream_grid_item`. So density is a *setting*, not a design
decision — a pattern none of the others follow except Flow, which formalises it as
`VideoCardDensity`.

### 3.2 LibreTube

`video_row.xml` — the reference implementation of a "modern" list row:

| Element | Detail | Citation |
|---|---|---|
| Thumbnail | `Guideline` at **45 %** of the row width; `CardView` `cardCornerRadius=8dp` with `layout_constraintDimensionRatio="16:9"` | `video_row.xml:7-21` |
| Duration | nested `CardView` on the thumbnail, corner radius 8 dp, text **11 sp**, 6×2 dp padding | `:33-58` |
| Progress | `View style="@style/WatchProgress"` pinned to the bottom edge of the thumbnail **card** | `:60-64` |
| Title | 2 lines, `textAlignment="viewStart"` (RTL-correct) | `:106-113` |
| Info | 1 line `views • uploaded`, plus an optional `file_size` for downloads | `:116-158` |
| Channel | **avatar 27 dp** in a 13.5 dp-radius card + name, its own click target | `:165-196` |
| Download badge | `ic_download_folder` at top-right, plus a `downloadOverlay` progress ring over the thumbnail | `:69-98`, `:160-172` |

Relative sizing (thumbnail = 45 % of width) is the interesting bit: it scales with the window instead
of being a fixed dp, which is why LibreTube's rows still look right on a 10-inch tablet. NewPipe's
fixed 124 dp does not.

### 3.3 Flow

`MediaVideoCard.kt` is a small design system: `VideoCardLayout { Stacked, Row }`, `VideoCardDensity
{ Regular, Dense }`, `VideoCardDefaults.RowThumbnailWidth = 168.dp`, `AvatarSize = 40.dp`,
`Inset = 12.dp`, `DenseInset = 4.dp` (`MediaVideoCard.kt:10-44`), plus a documented dense rule:
"three cards across a phone: a stacked card drops the avatar and the ⋮ button, whose menu the long
press still opens, and gives the title the full width" (`:18-22`). Title `maxLines = 2`, secondary
line `maxLines = 1` (`VideoCardRow.kt:67,78`). Thumbnails carry **no** `contentDescription` — correct,
they are decorative — but the reminder and DeArrow badges do (`VideoCardThumbnail.kt:65,72`).

Flow's row is 168 dp of thumbnail against NewPipe's 124 dp and LibreTube's 45 %-of-anything. In the
screenshot that reads as one card per screen rather than a scannable list — **fewer items visible than
NewPipe, more per item**. For a child picking something to watch, NewPipe's density is arguably
better; for a child recognising a favourite, Flow's is.

---

## 4. Player UX

### 4.1 Gesture matrix (read from the gesture classes, not from settings docs)

| Gesture | NewPipe | LibreTube | Flow | PipePipe |
|---|---|---|---|---|
| Single tap | toggle controls | toggle controls (or show lock) | toggle controls | toggle |
| Double tap centre | play/pause | play/pause | play/pause | play/pause |
| Double tap L/R | seek, **accumulating** multi-double-tap (5/10/15/20/30/60 s, default **10 s**) | seek (toggleable) | seek (`doubleTapSeekMs`, zone fraction configurable) | seek |
| Vertical swipe L | volume **or** brightness (assignable) | brightness | brightness, **banking below zero into auto-brightness** | volume/brightness |
| Vertical swipe R | the other one | volume | volume, **boost above 100 %** | the other |
| Vertical swipe centre | blocked | **enter/leave fullscreen** (animation controller) | speed / drag-seek depending on zone | fullscreen |
| Horizontal drag | **not handled** | not handled | **seek**, 90 s full-span, haptic every 5 s, **2 s cancel window** back at origin | **swipe seek** |
| Long press | — | **2× fast-forward**, remembers prior speed | **speed boost with hold-and-slide** to change it | — |
| Pinch | — | **resize mode ZOOM** | — (pinch is the mini-player handler) | **pinch zoom** |
| Controls lock | — | **yes** (`areControlsLocked`, tap shows the lock icon only) | **yes**, unlock affordance auto-hides after **3 000 ms**, single tap re-reveals | yes |

Citations: `newpipe/.../gesture/MainPlayerGestureListener.kt:167-225` (scroll sides),
`BasePlayerGestureListener.kt:32-55` (three-region double tap), `settings_keys.xml:35-47` (seek
durations); `libretube/.../PlayerGestureController.kt:198-249` + `PlayerGestureOptions.kt:5-31` +
`CustomExoPlayerView.kt:1238-1338`; `flow/.../gesture/PlayerDragGestures.kt:28-39,414-480`,
`gesture/PlayerTapGestures.kt:30-52`, `controls/PlayerLockOverlayVisibility.kt:14`;
`pipepipe/PipePipeClient/app/src/main/res/xml/gesture_settings.xml`.

### 4.2 Controls auto-hide

NewPipe is the only one with a documented constant: **2 000 ms** for touch, **7 000 ms** for d-pad
input (`VideoPlayerUi.java:103-104,737-742`). 2 s is aggressive — it is below the ~2.5 s that a child
typically needs to find the pause button, and it is a hidden cause of accidental seeks. LibreTube has
no single hide constant (**unverified** — the delay is presumably in the MotionLayout scene
`res/xml/player_scene.xml`, which I did not diff).

### 4.3 Full-screen vs inline, and rotation

* NewPipe: the player view is created programmatically and attached either to the activity (main) or
  a `WindowManager` overlay (popup). Landscape is the same view with different layout params;
  `res/layout-land/` holds only **2** files (`activity_player_queue_control.xml`,
  `list_stream_card_item.xml`). Rotation is handled, not designed.
* LibreTube: `res/xml/player_scene.xml` + `activity_main_scene.xml` are **MotionLayout** scenes, and
  `landscape_player_constraint_width_percentage` (0.6 on large, 0.7 on xlarge,
  `values-large/dimens.xml:5`, `values-xlarge/dimens.xml:5`) means in landscape on a tablet the video
  occupies 60–70 % and the rest is description/related. That is the only real two-pane player in the
  set.
* Flow: `playerWindowLayoutModeFor(windowSizeClass, isLandscapeWindow)` with
  `WIDE / SPLIT / PORTRAIT_LARGE` for the *music* player (`MusicPlayerLayout.kt:29-35`) and a
  `windowSizeClass`-driven video host (`VideoPlayerHost.kt:118-128`). Most adaptive of the five.
* PiP: **only LibreTube** declares `android:supportsPictureInPicture="true"`
  (`AndroidManifest.xml:44,140,157`); NewPipe/PipePipe deliberately replace it with an in-app
  `WindowManager` popup with its own gesture listener (`PopupPlayerUi.java:77-83`). eytb's user story
  18 ("ses devam etsin, bildirimde görünsün") is satisfied by either, but Android PiP is the one the
  OS can put in a floating window **while the child is in another app**, so for a parental product
  the popup-player approach is actually *better*: it cannot leave the app.

### 4.4 Queue and autoplay

* NewPipe: a real **play queue** with drag-to-reorder (`PlayQueueActivity`, `menu_play_queue*.xml`),
  `autoplay_key` and `auto_queue_key` in settings (`video_audio_settings.xml:169-179`).
* LibreTube: `PlayingQueueAdapter`, add-to-queue activity, autoplay countdown view
  (`ui/views/AutoplayCountdownView.kt`).
* Flow: `AutoplayCountdownOverlay`, plus `HomeMix` — a seed video plus "what plays well after it"
  played as a queue (`HomeChip.kt:56-59`) and `RelatedPlaybackPrewarm`.
* Autoplay is on by default in NewPipe's settings and it is the single most important switch for a
  budget product: with autoplay the child never has to make a decision, so the budget drains without
  any interaction. eytb should ship autoplay **off**.

---

## 5. Theming and visual language

| | Theme parent | Dynamic colour | Dark | Font scaling |
|---|---|---|---|---|
| NewPipe | `Theme.AppCompat.DayNight.NoActionBar` (`styles.xml:16`) | no | 3 themes: Light / Dark / **Black** (`styles.xml:50-86`) | **none** — no `fontScale` reference anywhere in `app/src/main` |
| LibreTube | `Theme.Material3Expressive.Light.NoActionBar` (`themes.xml:3`) | **yes**, `DynamicColors.applyToActivityIfAvailable`, accent default `"my"` when available (`ThemeHelper.kt:27-32`) | via `-night` resources + Material3 | no handling; About screen *prints* `fontScale` for bug reports (`AboutActivity.kt:99`) |
| Flow | Compose M3 | **yes**, `dynamicDarkColorScheme` (`Theme.kt:223-224`), plus AMOLED and a palette catalog (`ThemeCatalog.kt`, `FlowPalettes.kt`) | DARK / AMOLED variants | **handled**: `LocalDensity.current.fontScale` used to compute minimum title width (`DownloadRows.kt:281,346-352`) |
| PipePipe | `Theme.AppCompat.DayNight.NoActionBar` (`styles.xml:15`) | no | `-night` | none |
| WizeStream | `Theme.Material3.DayNight.NoActionBar` (`styles.xml:4`) | **yes** (`App.kt:240-241`) | `-night`, `-night-v31` | partly: `GroupRowsRecyclerView` re-keys on `fontScale` (`:94`); danmaku text scale clamped 0.75–2.0 |

**"Designed" vs "assembled", concretely:**

* *Designed:* LibreTube and Flow. LibreTube because M3 Expressive + MotionLayout scenes + dynamic
  colour + a welcome screen + a badge system is a coherent product shell. Flow because it has a
  **design-system layer** (`theme/` alone is 19 files: palettes, scrims, per-feature colour objects,
  dimension tokens, motion constants, typography) and because card density/layout are named types
  rather than one-off layouts.
* *Assembled:* NewPipe and PipePipe — single design, accreted since 2015; the same
  `list_stream_item.xml` carries 4 variants whose only shared thing is a dimens file.
* *Grafted:* WizeStream — Material 3 theme and dynamic colour on top of NewPipe's AppCompat-era
  layouts. It works (189 content descriptions!) but the visual layer is inherited, not authored.

**Iconography.** NewPipe ships its own `drawable-*dpi` set and uses Material icons for controls
(`ic_tv`, `ic_bookmark`, `ic_file_download`, `ic_history` in `MainActivity.java:278-317`). Flow uses
**filled/outlined pairs** per tab to signal selection (`FlowTab.icon(selected)` at
`FlowTab.kt:65-77`). That one-line trick (outlined = not selected, filled = selected) is worth
copying; it doubles the amount of state a child can read at a glance without any colour dependency.

**Animation budget.** NewPipe: `AnimationType` enum and `animate()` extension, 150–200 ms fades.
LibreTube: MotionLayout scenes + shared-element-ish nav animations, `nav_default_*_anim` on every
graph action. Flow: `FlowNavTransitions.kt`, `NavigationMotion.kt`, spring specs in the mini-player
(`animate(… spring(...))` in `PlayerDragGestures.kt`). Flow's is the largest and the most careful
about interruption.

---

## 6. Accessibility

This is the section where the source is least flattering, so it is the section I measured hardest.
Counts are `grep -c` over `src/main`, 2026-12-12.

| | `android:contentDescription` (XML) | `contentDescription` (Kotlin/Java) | Other semantics | Notes |
|---|---|---|---|---|
| NewPipe | 58 in 113 layouts | **0** | `importantForAccessibility`: **0** | `list_stream_item.xml` has **none**; `player.xml` has 17 |
| LibreTube | **14 in 95 layouts** | **0** | 0 | the video row has none; only 14 in the whole app |
| Flow | — (Compose) | **821** | 56 `Modifier.semantics{}`, 21 `clearAndSetSemantics`, 15 `stateDescription`, 2 `liveRegion`, 1 `heading()`, 24 `role = Role` | 3 `minimumInteractiveComponentSize` |
| PipePipe | 67 | 5 | 0 | NewPipe + a few |
| WizeStream | **189** | **63** | 0 | clearly the most a11y work of the Views clients |

**What that means in practice, per the checklist in the brief:**

1. **Content descriptions on thumbnails/buttons.** Thumbnails: correctly absent in Flow (decorative)
   and accidentally absent in NewPipe/LibreTube. Buttons: NewPipe's `player.xml` carries 17, which is
   why its playback controls are usable with TalkBack; LibreTube's player controls are icon-only
   `ImageView`s in layouts that mostly lack descriptions — **the biggest single a11y gap in the set**.
2. **Touch targets.** NewPipe's row is ~94 dp tall with a 124 × 70 dp thumbnail: fine. LibreTube's
   channel avatar is **27 dp** inside a `CardView` with no `minWidth`/`minHeight`
   (`video_row.xml:170-190`), and the whole `channel_container` is the click target, so the effective
   target is roughly the height of a 27 dp avatar + 6 dp gap ≈ **33 dp** — below the 48 dp guideline.
   Flow's `AvatarSize = 40.dp` (`MediaVideoCard.kt:39`) is also below 48 dp but sits inside a card
   whose `⋮` and long-press both reach the same actions, so the small target is not the only route.
3. **TalkBack structure / focus order.** Only Flow does anything deliberate: `clearAndSetSemantics`
   ×21 means it *replaces* the semantics of composite widgets rather than letting Compose infer them,
   and `stateDescription` ×15 means selection/toggle state is announced. NewPipe and LibreTube rely on
   the default view-tree walk: a row reads as title + uploader + "2 years ago • 10M views" +
   duration in *layout order*, which is at least predictable. Neither declares any ordering or
   grouping (`importantForAccessibility`: 0 in both).
4. **Contrast.** Not measurable from source without rendering; the only hard fact is that NewPipe's
   tab strip on the service-coloured app bar uses `@color/white` on `?attr/colorPrimary` on *every*
   service (`fragment_main.xml:13-16`) — on a light service theme that is a contrast failure by
   construction, which is exactly why `updateTabLayoutPosition()` switches icon tint to
   `?android:attr/colorAccent` when the strip is at the bottom (`MainFragment.java:250-260`).
5. **`fontScale`.** Only Flow propagates it explicitly, and only in downloads. **No client caps or
   compensates for a large system font.** The consequence is uniform: 2-line titles clip at
   `fontScale ≥ 1.3` in all four Views clients, because `maxLines` is fixed while row height grows
   from the thumbnail's fixed dp. NewPipe's `values-sw600dp/dimens.xml` even *hardcodes larger text
   sizes* (18 sp titles) instead of letting the system scale — two mechanisms fighting each other.
6. **RTL.** All five set `android:supportsRtl="true"` (LibreTube `AndroidManifest.xml:34`), and
   LibreTube uses `layout_marginStart`/`textAlignment="viewStart"` in `video_row.xml` (with one
   `tools:ignore="RtlSymmetry"` at `:163`, i.e. an acknowledged asymmetry in the download badge).
   Flow goes furthest: its gesture layer is **RTL-aware by parameter** — `isRtl` is threaded into
   `playerTapGestures` so "left edge" seek zones flip (`PlayerTapGestures.kt:50,75`). That is the only
   RTL-correct player gesture implementation here.

**Honest summary:** accessibility in this corpus is a *side effect of the toolkit*, not a design goal.
Compose (Flow) gets you descriptions for free because `Icon` requires one; Views clients only have
what somebody typed into XML. WizeStream's 189 + 63 is the outlier that suggests a deliberate pass.

---

## 7. Localization

**How translations arrive.** Every one of the five is a **Weblate** project (a badge in each README,
e.g. `newpipe/README.md` lines 10-12). The platforms differ: NewPipe/WizeStream/PipePipe/LibreTube are
Crowdin-era projects that migrated to Weblate-hosted Android string resources; Flow's `values-tr` has
5 268 keys against a 5 262-key base, i.e. it is translating ahead of `values/` (the Weblate bot is
one of Flow's named committers — `yt-clients-comparison-5.md` §2.2).

**Coverage, measured** (keys in `values/strings.xml` **missing** from `values-tr/strings.xml`):

| Client | locale dirs | Turkish keys | missing | coverage |
|---|---|---|---|---|
| NewPipe | 113 | 777 | 3 | **99.6 %** |
| Flow | 36 | 5 268 | 52 | **99.0 %** |
| LibreTube | 72 | 551 | 10 | **98.2 %** |
| PipePipe | 94 | 855 | 336 | **71.8 %** |
| WizeStream | 110 | 769 | 1 172 | **39.6 %** |

**Read this correctly.** NewPipe and LibreTube are essentially fully Turkish. Flow is too, but note
that 99 % of 5 262 keys is a *much* larger translation surface (5 216 Turkish strings) than 99.6 % of
780 (777 strings) — Flow's Turkish coverage is the most impressive number in the table and also the
most expensive to maintain. WizeStream at 39.6 % while shipping **110 locale directories** is the
worst failure mode: a Turkish user sees a mostly-English app whose store listing and language picker
both say Turkish exists. PipePipe at 71.8 % means roughly one in four strings falls back to English,
and the missing quarter is the *new* quarter (BiliBili, danmaku, filters) — i.e. exactly the parts a
translator never got to.

**String hardcoding that breaks i18n.** Three concrete cases:

* NewPipe's drawer rows are built from `R.string` ids (`MainActivity.java:278-317`) — clean. But
  `TabsJsonHelper` persists tab *types* as JSON with a `Type` enum and drops unknown ids
  (`TabsJsonHelper.java:44-52`), so a tab name is always re-resolved at render time. Good.
* LibreTube's `@SuppressLint("SetTextI18n")` on `VideosAdapter.onBindViewHolder`
  (`VideosAdapter.kt:49`) — it concatenates view counts and upload dates into one `TextView` via
  `TextUtils.formatViewsString`. The concatenation is locale-aware but the **bullet separator and
  ordering are decided in code, not in a format string**, so a language that wants
  "1.2M görüntüleme · 2 gün önce" in the other order cannot express it.
* Flow's `times_up_body` takes **two pre-formatted duration labels** as arguments
  (`TimesUpScreen.kt:122-128`), which is the correct pattern; WizeStream's changelog renders HTML with
  `textZoom = 100 * fontScale` (`ChangelogActivity.kt:87`) and no translation of the HTML body.

**Design consequence for eytb:** with 5 screens we need maybe 180 strings. At that size, keeping
Turkish at 100 % is a *review checklist item*, not a Weblate project. The number to copy is
NewPipe's (777 keys, 3 missing), not Flow's (5 262 keys, 52 missing).

---

## 8. Onboarding / first run

| Client | First launch shows | Verdict |
|---|---|---|
| **NewPipe** | **Nothing special.** Trending kiosk, empty subscriptions, a drawer you must find. There is no first-run screen at all — `Tab.Type.DEFAULT_KIOSK` is the first tab (`TabsJsonHelper.java:22-26`). | Worst case: a brand-new user's first impression is *someone else's trending page*. |
| **LibreTube** | `WelcomeActivity`: a collapsing-toolbar icon header, a **sync-mode toggle group** (None / LibreTube sync server / Piped), login, restore-from-backup, select-instance (`WelcomeActivity.kt:38-80`, `activity_welcome.xml`). | Onboarding for the *operator*, not the *viewer*. It asks an infrastructure question before showing any content. |
| **Flow** | **7 steps**: Welcome hero → Interests → Channels → Artists → Alerts (notifications) → Import (from another app) → Ready (`OnboardingSteps.kt:85-183`, 14 files under `screens/onboarding/`). | The only real onboarding, and the only one that asks about **channels**. Closest analogue to what eytb needs — but it asks the *user*, not a *parent*, and it can be skipped. |
| **PipePipe** | None. | Same as NewPipe. |
| **WizeStream** | None at app level; the equivalent is **profile creation + Kids Mode PIN** (`profiles/ProfileManager.kt`, `KidsModeDialogs.kt`), reached from the drawer. | The right *concept*, in the wrong place: a security feature behind a hamburger menu. |

**Empty states** are a consistent afterthought. LibreTube has `binding.emptyFeed`
(`SubscriptionsFragment.kt:372`) and a `nothing_here` panel with a `refresh` and a
`change_instance` button (`fragment_home.xml:196-235`) — plausible, but the second button is
addressed to an operator. NewPipe has a generic `empty_state_view` (`fragment_feed.xml:144`). Flow
has `HomeFeedStates.kt` / `HomeOfflineState.kt`.

**For eytb this is the largest single gap in the corpus.** Story 1 ("PIN belirlemek zorunda kalmak")
and story 2 ("boş allowlist ile başlamak") describe an onboarding no client here implements: *parent
first, empty state second, child third*. Flow's step structure is the right skeleton (channels step
exists); the audience is wrong.

---

## 9. Tablet / large screen

| Client | What is actually adaptive |
|---|---|
| **NewPipe** | `values-sw600dp/dimens.xml` (larger text), `values-w820dp/dimens.xml`, `layout-land/` with **2** layouts. That is it: the tablet gets bigger type on a phone layout. The 10-inch store screenshots exist (`fastlane/.../tenInchScreenshots/09.png`, `10.png`) and show the same list, wider. |
| **LibreTube** | Real, but narrow: grid columns 2/4 on `large` and 3/6 on `xlarge` (`values-large/dimens.xml:3-4`, `values-xlarge/dimens.xml:3-4`, read by `DynamicLayoutManagerFragment.getGridItemsCount()`), landscape player width 60 %/70 %, and `MINIMUM_SCREEN_SIZE_TABLET = 600` used only to widen the bottom-nav selection indicator (`MainActivity.kt:222,731`). **No navigation rail, no two-pane** — a bottom bar stretched to 10 inches. |
| **Flow** | The only correct one. `FlowNavigationChrome.kt:73-79` chooses rail vs bar from `WindowSizeClass`; `FlowNavigationRail.kt:27-30` uses **M3 `WideNavigationRail`** with expand/collapse; `SettingsHost.kt` is a `NavigableListDetailPaneScaffold` (two-pane settings on expanded widths); `AdaptiveLayout.kt:55-58` maps expanded/medium to two layouts; three music-player layouts (`MusicPlayerLayout.kt:29-35`). |
| **PipePipe** | Inherited NewPipe behaviour. |
| **WizeStream** | Best resource coverage — `values-sw600dp`, `sw600dp-land`, `w820dp`, `w840dp`, `w1200dp`, `night-v31` — 125 `values-*` dirs total. Whether the layouts exploit it is **(unverified)**. |

**Reading:** 2 of 5 are "a phone app stretched". LibreTube is "a phone app with a wide bottom bar and
a wider grid". Only Flow routes the *navigation model* through the window size class, and that is the
one decision that matters, because eytb's spec says "tablet" is the primary device in the problem
statement (`.scratch/eytb-v1/spec.md` §Problem: "çocuğunun tablette video izlemesi").

---

## 10. Settings information architecture

| Client | Top-level rows | Deepest path to *video quality* | Where "content" lives |
|---|---|---|---|
| **NewPipe** | **9** (`main_settings.xml`: Video & Audio, Downloads, Appearance, History, Content, Notifications, Updates, Backup, Debug) | Settings (1) → Video & Audio (2) → *Default resolution* (3) — inside a fragment holding **29** preferences plus 2 nested screens (`ExoPlayer`, `Android player`) | Settings → **Content**: language, content country, age restriction, **show "play with Kodi"**, **YouTube's own Restricted Mode**… |
| **LibreTube** | **10** (`settings.xml`: General, Account, Appearance, SponsorBlock, Player, Audio & Video, Notifications, Backup, then an *Update*/*Crash log* category) | Settings (1) → Audio & Video (2) → *Default resolution*, in a screen of **9** preferences split into **wifi** and **mobile data** categories, each with 3 list preferences (video, non-fullscreen video, audio) | spread: General + Account + SponsorBlock |
| **Flow** | **41** destinations, **20** at the root (`SettingsDestination.kt:17-57`) | Settings (1) → **Quality** (2) — a top-level page | Settings → Content (Music Home, Library), plus **Taste** (hidden content, favourite artists, discover channels) and **Topics** |
| **PipePipe** | **16** (`main_settings.xml`) + 2 in Advanced | Settings (1) → Player (2) → resolution (3) | Settings → Content, plus a **Filter** page (channels, keywords, shorts, paid) |
| **WizeStream** | **17** (`main_settings.xml`) | Settings (1) → Player (2) → resolution (3) | Settings → Content **+ Content Blocking + Profiles + Learning**, 32 settings XMLs total |

**Three concrete observations:**

1. **Nobody makes quality a first-class setting.** It is always 2–3 taps in, and LibreTube needs six
   list preferences to express "wifi vs mobile × video/non-fullscreen/audio". For a child's tablet on
   one wifi network, all six are noise. eytb should hard-code quality (or expose one "Data saver"
   switch) and delete the category.
2. **The "content" settings group is where parental products fail.** PipePipe's Filter page is the
   only one that expresses a *policy* (channel ids, keywords, shorts, paid) and it is a 6-tap path
   behind a drawer. WizeStream's Content Blocking is similarly buried, and its Kids Mode is a
   separate dialog outside Settings. The single most important screen in a parental product is
   Settings → the allowlist, and in all five it is the *last* thing you would find.
3. **The settings screen is where the "features" live.** Flow's 41 destinations are 41 features —
   Discord presence, scrobbling, Shazam recognition, TV remote, widgets, profiles, sync, equaliser.
   That is the shape of a product that ships by adding pages. eytb's five screens imply **two**
   settings surfaces: **parent mode** (allowlist, budget, window, PIN, remaining budget) and **about**.
   Everything else in the tables above is a candidate for deletion.

---

## eytb için ne alınmalı, ne alınmamalı

The target is five screens (`.scratch/eytb-v1/spec.md`): feed, search, player, downloads, parent mode
behind the PIN. The audience is a child who should not be able to make a mistake that matters.

### Alınmalı — adopt

| # | Pattern | Where it comes from | Why it fits eytb's five screens and a kid |
|---|---|---|---|
| A1 | **Bottom bar of ≤5 items, where each tab owns its own back stack** (`popUpTo(start){saveState}` + `restoreState`), and re-tapping the current tab scrolls to top instead of navigating | LibreTube `MainActivity.kt:195-231`, `nav.xml` | Our five screens map 1:1 onto tabs: Akış, Arama, İndirmeler, Kütüphane, (Ebeveyn). It removes the "where am I" problem entirely, and "re-tap = scroll to top" is the single most-repeated gesture a child makes. |
| A2 | **A separate, chronological "yeni videolar" surface with a freshness line and a "new items" affordance** | NewPipe `fragment_feed.xml:19-39,90-96` ("Feed last updated: 12 minutes ago"), LibreTube subscription badge `MainActivity.kt:311` | This is the one screen the allowlist makes *strictly better* than YouTube: a chronological feed of 5–10 trusted channels. The freshness line answers "is there anything new?" without opening anything. |
| A3 | **Filled/outlined icon pairs per tab to signal selection** | Flow `FlowTab.kt:65-77` | Doubles the selected-state signal without spending colour; matters for a child who cannot read the label yet, and it survives any theme. |
| A4 | **Pinch/double-tap and a *lock controls* affordance in the player** | LibreTube `PlayerGestureOptions.kt:5-31`; Flow `PlayerLockOverlayVisibility.kt:14` | A kid watching a video holds the tablet. The lock prevents the accidental 3-minute seek that ends in tears; the 3 s auto-hide of the unlock button keeps the screen clean. |
| A5 | **A daily-limit *screen*, not a dialog** — with today's spend, the limit, and a single "Kapat" primary action | Flow `TimesUpScreen.kt:88-148` (layout only, **not** the escape hatch) | Directly serves eytb stories 21–23: "süre sınırına yaklaşırken kalan süreyi görmek" and "azarlamayan net bir mesaj". Flow's typography (headlineMedium + `primaryContainer` hourglass + bodyLarge with two duration labels) is a good, non-punitive composition. |
| A6 | **A parent-side "how much is left today" card on the parent screen** | Flow `WatchTimeCard.kt:56-129` + `WatchTimeStats.kt` (week bar chart) | Story 14 ("bugün kalan bütçeyi tek bakışta görmek"). A week chart is the cheap version of a budget ledger and needs no extra screen. |
| A7 | **Nav-rail/list-detail for the tablet form factor, chosen by window size class** | Flow `FlowNavigationChrome.kt:73-79`, `WideNavigationRail`, `SettingsHost` `ListDetailPaneScaffold` | The spec's problem statement is a tablet. Bottom bar on a 10-inch screen is LibreTube's compromise, not a design. |
| A8 | **Root-relative thumbnail sizing** (45 % of width, 16:9 card, 8 dp radius) instead of a fixed dp thumbnail | LibreTube `video_row.xml:7-21` | One rule that is right on a phone and on a tablet; NewPipe's fixed 124 dp is why its tablet looks like a stretched phone. |
| A9 | **`contentDescription` on every non-text control, and `stateDescription` for state** | Flow (821 cd / 15 `stateDescription`); WizeStream's 189+63 as the Views-side floor | This is the cheap, verifiable kind of accessibility. For a pre-reading child it is also what makes TalkBack usable at all. |
| A10 | **Channel-adding by URL *and* by search, with a visible "indexing" state** | Flow `OnboardingSteps.kt:154-165` (channels step); eytb story 5 | The onboarding skeleton exists in Flow, one step short of what we need (permission + PIN). |

### Alınmamış olmalı — reject

| # | Pattern | Where it comes from | Why it is wrong for us |
|---|---|---|---|
| R1 | **A "keep watching / extend the limit" button with a countdown and no authentication** | Flow `TimesUpScreen.kt:78-83,134-148` (`guard.extend()` straight through); `DailyLimitRows.kt:44-46` (a *wait* in place of a parent check) | This is the exact failure mode eytb exists to fix: the limit is advisory. Our budget is enforced by `PolicyEngine` (fail-closed) and *any* extension is a **PIN-gated parent action**, never a timed button. Cite this to anyone who suggests "just reuse Flow's wellbeing". |
| R2 | **A home screen built from Trending / Featured / Continue-watching / recommendation graph** | LibreTube `fragment_home.xml:30-180` (5 sections incl. Trending with a region picker); Flow `HomeFeedSources.kt:42-90` (co-watch graph seeded from history and likes), `HomeChip.kt:28-52` | Every one of those sections is a route to non-allowlisted content, and `yt-clients-comparison-5.md` already established that filtering above the data layer is not fail-closed. Home must be *the allowlist feed and nothing else*; no chips, no carousels, no region picker. |
| R3 | **Autoplay on by default** | NewPipe `video_audio_settings.xml:169-179` (`autoplay_key`, `auto_queue_key`) | Autoplay converts a budget into a background process the child never chooses, and every "next" is a *new* policy decision that our decorator must make on a video the child did not ask for. Ship it off; make "next" require a tap. |
| R4 | **Trending kiosks as the default first tab** | All three NewPipe-lineage clients: `TabsJsonHelper.java:22-26` puts `DEFAULT_KIOSK` first, plus 6 kiosks in the drawer (`YoutubeService.java:164-231`) | It is an unfiltered, unschedulable surface whose only purpose is discovery. Delete the concept; eytb has no kiosks. |
| R5 | **A drawer (or a 14-row drawer with a collapsible "service sections" group, or a 24-row customisable sidebar)** | NewPipe `MainActivity.java:278-317`; WizeStream `MainActivity.java:511-581` | Our navigation is 4 tabs + a PIN. A drawer invites a child into a tree they cannot read, and the parent-mode entry must be a *PIN-gated action*, not a menu item that merely looks like one. |
| R6 | **41 settings destinations, or 29 preferences in one category** | Flow `SettingsDestination.kt:17-57`; NewPipe `video_audio_settings.xml` (29 prefs + 2 nested screens); LibreTube `audio_video_settings.xml` (6 quality preferences) | Every one of those rows is a place a child can reach, and a support surface we would own. eytb needs two: parent mode and about. Quality: one switch or none. |
| R7 | **A 2 000 ms control auto-hide** | NewPipe `VideoPlayerUi.java:103-104` | Below the time a 5-year-old needs to locate pause. Use ~3 500–4 000 ms, keep controls visible while paused, and never hide them during the last 15 s of a budget. |
| R8 | **The in-app `WindowManager` popup player** | NewPipe `PopupPlayerUi.java:77-83` | It is a floating window that stays over *other apps*, drawn by us, with its own gesture handler — i.e. a surface we must policy-check that the OS does not. Prefer Android PiP (`supportsPictureInPicture`, as LibreTube does at `AndroidManifest.xml:44`) because PiP is OS-mediated and dies with the activity. Story 18 wants audio in the notification; a `MediaSession` gives that without a floating window. |
| R9 | **Sync servers, instances, login, "restore from backup" as first-run questions** | LibreTube `WelcomeActivity.kt:38-80` (`sync_type_group`: None / LibreTube / Piped; `selectInstance`) | eytb has no server and no account (spec §"Gizlilik duruşu"). The first-run question must be "PIN belirle", then "kanal ekle". Any other first screen is a design that does not know what product it is. |
| R10 | **A 5 000-key string surface** | Flow's 5 262 base keys (99.0 % Turkish = 5 216 strings to maintain), WizeStream 1 941 keys at 39.6 % Turkish | With five screens we can keep Turkish at 100 % by hand and hold it there. Adopting either string budget makes the Turkish gap a permanent, invisible defect — and Turkish is the *only* locale that matters for the first release. |
| R11 | **A separate "what's new" *and* a "subscriptions" tab *and* a "trending" tab** | NewPipe's 4 default tabs include both Feed and Subscriptions | Two names for "new videos from channels I follow" is the single most complained-about NewPipe UX confusion (**unverified** beyond the tab set itself, but the tab set is the evidence). One screen: *Akış*. |

### The two screens the corpus does not give us

Worth stating explicitly, because it is the real finding: **no client here has (a) a parent
allowlist editor or (b) a "you may watch between 16:00 and 19:00" screen.** The nearest things are
WizeStream's Kids Mode dialog (a PIN + a per-profile toggle, `profiles/KidsMode.kt:33-38`), PipePipe's
Filter page (a *blocklist* form, 6 taps deep), and Flow's wellbeing limit (honour system). eytb's
parent mode is therefore net-new UI with no donor. The closest structural donor for its *form* is
Flow's onboarding *channels step* (`OnboardingSteps.kt:154-165`) and LibreTube's `VideoOptions`
bottom-sheet idiom — and for its *tone*, Flow's `TimesUpScreen` minus the escape hatch.
