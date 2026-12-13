# Pinchflat: how a channel gets fully enumerated and indexed — and what survives the switch to NewPipeExtractor

**Status.** Research note. No application code written or changed. `/tmp` not used.
**Pins.** `references/pinchflat` @ `67d8bd5` (2025-12-16), `references/yt-dlp` @ `c404ebb` (2026-12-12),
`references/newpipeextractor` @ `f2db882` (**dev HEAD, not the pinned v0.27.1** — line numbers may shift;
the API shape is confirmed by our own compiling caller, ticket 29).
**Answering:** ticket 29 (full-index paging), ticket 26 (search over *all* videos), ticket 06 (local index).

---

## TL;DR

1. **Pinchflat never uses `--flat-playlist`.** Its index is a *full extraction* — one `yt-dlp` process per
   source, one JSON object per video, every video resolved. There is no `--playlist-end`, no `--dateafter`,
   no `--break-on-reject` anywhere in the repo (grepped: zero hits). "Fast index" does **not** mean flat;
   it means **RSS**.
2. **Two tiers, two jobs.** A 10-minute RSS poll (`Feeds`) supplies freshness; a 1–30-day full walk supplies
   completeness. The tier that is cheap is also the tier that misses back-catalogue.
3. **The stop condition is derived, not stored.** Every re-index *regenerates* a yt-dlp download-archive from
   the DB — the 50 videos ranked 21st–70th newest — and runs with `--break-on-existing`. The sweep wall
   therefore **floats**, and the 20 newest are re-read every time. No date watermark, no "last video id"
   (TubeArchivist has no watermark either; the difference is that Pinchflat's bound *moves* — §8).
4. **A sweep never deletes.** Rows are only removed when the parent removes the source. Vanished, filtered,
   members-only and blocked videos stay in the index, distinguishable. yt-dlp's placeholder *titles* are the
   one exception — those are rejected at insert and never enter the index.
5. **The transferable core is three rules**: the DB is the source of truth for "known"; the stopping point is
   a *parameter of the run*, not an invariant; and the index stores exactly the fields the download/play
   filters need, so every decision after indexing is a local SQL query.

---

## 1. Enumeration: the exact command

One call per source, from `SlowIndexingHelpers.setup_file_watcher_and_kickoff_indexing/2`
(`lib/pinchflat/slow_indexing/slow_indexing_helpers.ex:130-148`):

```elixir
command_opts =
  [output: DownloadOptionBuilder.build_output_path_for(source)] ++
    DownloadOptionBuilder.build_quality_options_for(source) ++
    build_download_archive_options(source, was_forced)
```

which lands in `MediaCollection.get_media_attributes_for_collection/3`
(`lib/pinchflat/yt_dlp/media_collection.ex:25-59`):

```elixir
all_command_opts = [:simulate, :skip_download, :ignore_no_formats_error, :no_warnings] ++ command_opts
output_template  = YtDlpMedia.indexing_output_template()   # "%(.{id,title,live_status,original_url,
                                                           #   description,aspect_ratio,duration,
                                                           #   upload_date,timestamp,playlist_index,filename})j"
```

rendered by `CommandRunner.run/5` (`lib/pinchflat/yt_dlp/command_runner.ex:33-52`) into:

```
yt-dlp <original_url> --simulate --skip-download --ignore-no-formats-error --no-warnings
       --print-to-file "<template>" <tmpfile>
       [--break-on-existing --download-archive <generated>] [--sleep-requests N --sleep-interval N ...]
       --windows-filenames --quiet --cache-dir <tmp>/yt-dlp-cache
```

`--ignore-no-formats-error` exists because a channel's newest entry can be an unreleased premiere
(`media_collection.ex:26-28`).

**Why this matters:** `--flat-playlist` is *opt-in* in yt-dlp and defaults to off —
`options.py:502-510`, `dest='extract_flat', default=False`, help text "Fully extract the videos of a
playlist (default)". Pinchflat never passes it. So each `--simulate` run pays yt-dlp's per-video
extraction cost (a `player`/`next` request per video), which is precisely why the module is called
**slow** indexing. Our `StreamInfoItem` is the flat object Pinchflat deliberately avoids: ~1 request per
30 items instead of ~1 per item, but with no description, no exact timestamp, no duration.

**Which channel tab?** Pinchflat passes the user's `original_url` verbatim and never appends `/videos`,
`/shorts` or `/streams`. yt-dlp resolves the channel page and enumerates **the tab the page marks as
`selected`** — `_extract_selected_tab` + `_extract_from_tabs`, `yt_dlp/extractor/youtube/_tab.py:656-681`.
For a bare `@handle` or `/channel/UC…` URL that is the **Videos** tab. Consequence: Shorts and past
livestreams are only indexed if they also appear in Videos; Pinchflat's own comment concedes the
shorts heuristic "WILL return false positives" (`yt_dlp/media.ex:145-155`). One tab, best effort.

**Source identity** is resolved by a *second, tiny* call — `playlist_end: 1`, print
`%(.{channel,channel_id,playlist_id,playlist_title,filename})j`
(`media_collection.ex:72-99`). Channel vs playlist is decided by
`playlist_id == channel_id` (`sources.ex:221-239`). So the "channel" record we hold in eytb (`UC…`) is
the same artefact, obtained for free from `ChannelInfo.getInfo`.

## 2. The two index paths

| | Slow index | Fast index |
|---|---|---|
| File | `slow_indexing/media_collection_indexing_worker.ex` | `fast_indexing/fast_indexing_worker.ex` |
| Queue | `:media_collection_indexing` | `:fast_indexing` |
| Input | full channel walk (yt-dlp) | RSS / Data API, ≤15 ids |
| Trigger | on add, then `index_frequency_minutes` | on add if `fast_index`, then 10 min |
| Purpose | completeness + metadata refresh | freshness |

Fast index (`fast_indexing_helpers.ex:44-82`): fetch recent ids →
`https://www.youtube.com/feeds/videos.xml?channel_id=UC…` (`youtube_rss.ex:54-58`), or
`playlistItems` on the `UC→UU` uploads playlist if an API key is set (`youtube_api.ex:46-50`) → set-diff
against `media_items.media_id` for that source → *for each new id*, a single-video `get_media_attributes`
call → insert. So freshness costs 1 + N requests, not a sweep.

**What marks a video "known"?** Exactly one thing: **a row in `media_items`**, unique on
`(source_id, media_id)` (`media_item.ex:120`, upsert at `media.ex:135-149`). There is no `known` column,
no separate index table. Everything else is derived:
`downloaded` = `media_filepath IS NOT NULL`; `pending` = the SQL predicate in
`media_query.ex:127-137` (not downloaded, not prevented, after cutoff, matches shorts/livestream/duration/
title-regex prefs); `other` = indexed but neither (`media_item_table_live.ex:187-210`) — i.e. the UI already
has an explicit "indexed but excluded" bucket.

## 3. Incremental refresh: no watermark

`build_download_archive_options/2` + `get_media_items_for_download_archive/1`
(`slow_indexing_helpers.ex:194-243`):

```elixir
MediaQuery.new()
|> where(^MediaQuery.for_source(source))
|> order_by(desc: :uploaded_at)
|> limit(50)
|> offset(20)
|> Repo.all()
|> Enum.map_join("\n", fn mi -> "youtube #{mi.media_id}" end)   # -> tmpfile
...
[:break_on_existing, download_archive: archive_file]
```

Read that carefully — it is the whole mechanism:

* The archive is **rebuilt from the DB on every pass**. yt-dlp's archive file is treated as a *scratch
  artefact*, never as history. Nothing is appended, nothing accumulates, nothing can rot. (`--simulate`
  does not record archive entries anyway, so this is also the *only* design that works.)
* `--break-on-existing` stops the *playlist loop* the first time it meets an archived id —
  `YoutubeDL.py:1657-1674`: `in_download_archive(info_dict)` sets `break_opt='break_on_existing'` and
  raises `ExistingVideoReached` **before** the entry is emitted. Note this happens inside
  `process_video_result`, independent of download/simulate.
* Because the archive is offset by 20, the wall sits roughly at the **21st–70th newest** video. The 20
  newest are *not* in the archive, so they are re-extracted every pass and their metadata (title, duration,
  live status) is refreshed.
* `limit(50)` exists so the archive stays non-empty even if the video you were using as a landmark was
  deleted. The source comment calls the numbers "arbitrary, independent, and vibes-based" — correct, and
  the *shape* is what matters, not 50/20.
* Skipped entirely for playlists (`collection_type: :playlist`), for a first-ever pass
  (`last_indexed_at: nil`), and for a forced run (`was_forced`) — those are full sweeps.

`download_cutoff_date` is **not** part of the sweep: it only appears in SQL
(`media_query.ex:38-44`, `:123-132`). Adding a channel whose cutoff is 2020 still enumerates the entire
back catalogue, then filters locally. `last_indexed_at` is scheduling only, never a filter or a watermark.

## 4. Rejected vs missing

* **Nothing is pruned by a sweep.** `Media.delete_media_item/2` is called from exactly one place in
  `lib/` — source deletion (`sources.ex:146`). No code path deletes rows because a sweep did not see them.
* **Filtered** (shorts/livestream/duration/title-regex/cutoff) → row exists, `pending` false, visible in
  the `other` bucket. The index stays *complete w.r.t. the channel* while the download set stays *restricted*.
* **Members-only / unavailable / sign-in-walled**: yt-dlp's download error is matched against
  `"Video unavailable" | "Sign in to confirm" | "This video is available to this channel's members"`
  (`downloading/media_download_worker.ex:125-145`) → returns `{:ok, :non_retry}` (no Oban retry) and the
  message is written to `media_items.last_error` (`downloading/media_downloader.ex:34-48`). The row is kept
  and *stays pending*, so the next slow index re-enqueues it — a deliberate "retry next sweep" with no
  dedicated backoff. (Wart: it will be retried forever if it never becomes downloadable.)
* **Vanished videos** simply stop being seen. Their row survives, `last_error` may be set from a download
  attempt, and `--break-on-existing` still crosses them because the archive contains 50 candidates.
* **One real hole:** YouTube answers for region-blocked/members-only entries with a placeholder title
  `"youtube video #…"`, and the changeset *rejects* that title
  (`media_item.ex:117-119`, `~r/^(?!youtube video #)/`, issue #549; test at
  `test/pinchflat/slow_indexing/slow_indexing_helpers_test.exs:272-293`). Those videos are **not indexed at
  all** — the one place where "index everything" yields to "index only what YouTube tells us about".

## 5. Scheduling and rate limiting

* `index_frequency_minutes` default **1440** (`source.ex:79`); with `fast_index` on, it is forced to
  **43200** (30 days, `source.ex:138-141`) and fast index runs every **10 minutes**
  (`source.ex:144-147`). Freshness by poll, completeness by rare deep walk.
* **Reschedule relative to completion**, not to a wall clock (`media_collection_indexing_worker.ex:36-53`):
  a 60-minute job that takes 30 minutes runs every 90. Soft intervals that always walk forward; jobs can
  never overlap, which is the actual rate-limit control.
* Duplicate suppression: Oban `unique: [period: :infinity, states: [:available, :scheduled, :retryable]]`
  on both workers, plus an explicit `Tasks.delete_pending_tasks_for(source, worker,
  include_executing: true)` before every kickoff (`slow_indexing_helpers.ex:39-49`) so a re-add cancels the
  in-flight sweep rather than stacking behind it.
* Per-request pacing: `--sleep-requests/--sleep-interval/--sleep-subtitles` set to
  `extractor_sleep_interval_seconds` (default **0**, `settings/setting.ex:39`) with **+0–50 % jitter**
  (`command_runner.ex:139-152`, `number_utils.ex:45-52`), plus optional `--limit-rate`.
* Concurrency: `YT_DLP_WORKER_CONCURRENCY` default **2**, applied *per queue*
  (`config/runtime.exs:45,52-60`). The README's advice is literally "set to 1 if you're getting IP limited".
* A persistent `--cache-dir` is reused across all runs (`command_runner.ex:104-113`) — yt-dlp amortises
  player/config fetches between invocations. **NewPipeExtractor has no equivalent; this is a real loss.**

## 6. What is stored, and what search can answer offline

`media_items` (`media/media_item.ex:20-100`), captured at **index** time: `media_id`, `title`,
`description`, `original_url`, `uploaded_at` (from `timestamp`, falling back to `upload_date`), `duration_seconds`,
`livestream` (from `live_status`), `short_form_content` (from `/shorts/` in URL or duration≤180 ∧ aspect≤0.85),
`playlist_index`, `predicted_media_filepath`, `upload_date_index`, `source_id`, `uuid`. Captured at **download**
time: file paths, `media_size_bytes`, `media_downloaded_at`, subtitle paths. System/user: `last_error`,
`prevent_download`, `prevent_culling`, `culled_at`.

Search is fully local: SQLite **FTS5** over `(title, description)`, maintained by insert/update/delete
triggers, tokenizer migrated `porter` → **`trigram`**
(`priv/repo/migrations/20240210051038_add_search_field_to_media_items.exs`,
`20240523183003_change_media_items_search_index_tokenizer.exs`), queried via `Media.search/2` →
`MediaQuery.matching_search_term/2` with `snippet()` highlighting (`media_query.ex:187-203`). The network
is touched **zero** times to answer a search; `description` at index time is what makes that tolerable.

---

## 7. Translation to our stack

### 7.1 What survives the tool change

| Pinchflat mechanism | Survives? | Our form |
|---|---|---|
| Two-tier cadence (cheap poll + rare deep walk) | yes | `FeedInfo` RSS every ~15 min + cursor sweep every N days (ticket 05 §D5) |
| DB row = "known"; upsert on `(source, videoId)` | yes | Room `@PrimaryKey`/unique index on `(channelId, videoId)` |
| Stopping point is a **run parameter**, derived each pass, not stored | yes | persist a *sweep position*, re-derive the wall per sweep |
| Never delete rows a sweep did not see | yes, and we *must* | a sweep is normally partial; deletion would be index rot |
| Index stores what filters need, decide afterwards | yes | store duration/isShort/uploadDate/liveState so the gate and search have local answers |
| Filter (shorts/live/duration) as SQL over the index | yes | but ours is the **policy engine**, and it must not be an index field (ADR-0001: decide at play time) |
| `break-on-existing` meaning "stop at the wall" | yes, **re-implemented** | compare each item's `videoId` against a local `Set` of ids already seen in a *previous completed sweep*; stop when hit |
| Metadata refresh of the newest N | yes, **and it fits us better** | because we re-visit the 20 newest by page position, no dates needed |
| Rate control by serialize-per-source + jitter | yes | one sweep at a time per channel, 3–4 channels concurrent, sleep 200–800 ms + jitter between pages |
| `--cache-dir` | **no** | we pay the visitor-data/player warm-up every process; amortise by keeping one `StreamingService` alive |

### 7.2 What is yt-dlp-only (do not try to port)

* `--download-archive <file>` + `--break-on-existing` and the archive *file format* `youtube <id>`;
  `ExistingVideoReached`. We replace the mechanism, not the flag.
* `--simulate --skip-download --print-to-file "%(...)j"`: full per-video extraction in a single process.
  NewPipeExtractor has no "resolve these 500 entries and give me their full metadata" call; it has a page
  of flat items and a separate per-video call. Never index descriptions on our side, or a 500-video channel
  becomes 500 extractions.
* `--playlist-items 0`, `--playlist-end 1`, `%()j` output templates, `--ignore-no-formats-error`,
  `--windows-filenames`, `--restrict-filenames`, `--parse-metadata`.
* `predicted_media_filepath` — Pinchflat couples indexing to yt-dlp's output template so it can predict the
  final path. We have no download path at index time; drop the concept.
* `aspect_ratio`-based shorts detection. Our `StreamInfoItem.isShortFormContent()` is **always false** on
  the channel feed (documented in `NewPipeContentSource.kt:40-43`), so `isShort` is tri-state `null`.
  Never derive it; only the Shorts tab (a +1 request per channel, ticket 05 open question 4) may say `true`.
* Cookie files and `--sleep-requests` (we pace in Kotlin, not in a subprocess).

### 7.3 NewPipeExtractor: the concrete paging sequence

```
1  ChannelInfo.getInfo("https://www.youtube.com/channel/UC…")        // 1 request, also yields tabs
2  tab = info.tabs.first { it.contentFilters.contains("videos") }     // <List<ListLinkHandler>>
3  tabInfo = ChannelTabInfo.getInfo(service, tab)                     // fetchPage() inside: 1 request
4     items      : List<InfoItem>   -> filterIsInstance<StreamInfoItem>()
5     nextPage   : Page?
6     errors     : List<Throwable>  -> degraded-but-use-page
7  loop: page = ChannelTabInfo.getMoreItems(service, tabHandler, page)
8     -> page.getItems() / page.getNextPage() / page.getErrors()
9  stop when nextPage == null, item budget reached, or the cursor stops advancing
```

* `ChannelTabExtractor` is a `ListExtractor<InfoItem>`; `ChannelTabInfo` wraps it into
  `relatedItems` + `nextPage`. `InfoItemsPage` lives as `ListExtractor.InfoItemsPage`
  (`ListExtractor.java:73-135`: `getItems`, `getNextPage`, `hasNextPage`, `getErrors`).
* `getPage(Page)` needs only **`Page.body`** (a JSON body containing `continuation`) and **`Page.ids`**
  (channel name, channel URL, verified status — used to fill items that omit their channel). See
  `YoutubeChannelTabExtractor.java:175-201`. The `Page.url` is a **constant**,
  `YOUTUBEI_V1_URL + "browse?prettyPrint=false"` (`:526-545`) — it is not an identity, it is a template.
* So: the tab *handler* must be reconstructed from `channel/UC…` + `["videos"]`
  (`YoutubeChannelTabLinkHandlerFactory`), not from `Page.url`.
* Within one channel paging is strictly serial (continuation tokens chain); concurrency belongs *across*
  channels (3–4). Page size ≈ 30 items (unverified; ticket 05 open question 1).

### 7.4 State we must persist per channel

```
channels         channelId (UC…, validated startsWith "UC"), title, avatarUrl,
                 tabFilter = "videos"          // the TAB IDENTITY, never its URL
                 syncState  = idle|sweeping|backoff|terminated
                 sweepStartedAt, itemsSeen, nextAttemptAt, consecutiveFailures
                 lastCompletedSweepAt, lastOutcome = completed | partial_budget | partial_error
                 newestVideoIdSeen               // for RSS diffing only, NOT a stop rule

channel_cursor   channelId, sweepSeq, pageSeq, tab ("videos"),
                 token BLOB, ids TEXT(3),       // == Page.body + Page.ids, resume in 1 request
                 lastItemVideoId, lastItemSeenOrder   // the sweep wall, by POSITION not by date
                 // deliberately NOT saved: the tab LinkHandler (~800 KB raw JSON, ticket 05 §D2)
                 // deliberately NOT saved: Page.url

videos           videoId, channelId, title, durationSeconds?, uploadedAt?, isShort (tri-state),
                 liveState?, thumbUrl, firstSeenAt, lastSeenAt, seenInSweepSeq, lastParseDegraded
                 unique(videoId, channelId)     // upsert; re-seeing refreshes, never duplicates
```

Why `lastItemSeenOrder` and not `uploadedAt`: a channel tab is newest-first, so *position* is the natural
ordinal and it is exactly what a cursor sweep hands us for free. Our `uploadDate` is approximate
("3 days ago", `isApproximation`) — Pinchflat can sort by `uploaded_at` because yt-dlp gives it a real
timestamp in the same pass; we cannot. Keeping the wall positional means the wall **does not depend on a
field we do not trust**, which is the property that actually makes Pinchflat's trick work.

Reindex policy (the direct transfer of `limit(50) offset(20)`): a sweep stops after `K` consecutive
already-seen ids (e.g. `K = 60`), but **always re-reads the first page or two** (the newest ~60 items) even
if they are known, so titles/durations/live-states get refreshed. Forced sweep = ignore the wall entirely.

### 7.5 Vanished / inaccessible videos, per our `ContentSource`

| Situation | Pinchflat's answer | Ours |
|---|---|---|
| Video absent from a sweep | row kept, never deleted | keep row; a row missing from a sweep is **not** evidence of deletion |
| Members-only / unavailable at download | `last_error` set, non-retry, row kept, retried next pass | row kept, marked `unavailable` on the *next* attempt; never auto-deleted; the gate refuses at play time anyway |
| Placeholder title `"youtube video #…"` | rejected at insert → **not indexed** | we get no title at all from a flat item for these; skip the id and record it as `rejected` rather than guessing |
| Channel gone / terminated | not modelled (yt-dlp just errors the job) | ticket 05 §C already models `ChannelNotFound` / `ChannelTerminated`; keep the allowlist row, hide the items, never silently prune |
| Partial page (`getErrors()` non-empty) | n/a | accept the page, mark rows `degraded`, **do not** advance the wall past a degraded page |

The rule that ties it together: **absence is never a delete signal.** A partial sweep that prunes is how
these indexes rot; that is exactly what ticket 29's last checkbox ("kısmi kalır ve bunu söyler") is defending.

---

## 8. The one thing Pinchflat does that scanner-style tools get wrong

Not rate limiting, not dedupe, and **not** the absence of a watermark — read the companion note
(`docs/research/indexing-tubearchivist.md`): TubeArchivist has no watermark either; it reads a bounded
window of the newest 50 per tab and lets its own DB act as the skip-set. Both tools refuse the naive
"remember the last video id / cutoff date" design. The difference is *how the bound is chosen*, and that is
where Pinchflat is right:

> **A sweep is bounded per run, but the boundary is derived from the index it is updating, and the newest
> items are re-read every run — so bounded partial runs compose into an arbitrarily deep index.**

Concretely:

* **The bound is data-driven, not configuration-driven.** TA's 50 is a setting; Pinchflat's wall is computed
  from `order_by(desc: :uploaded_at) |> limit(50) |> offset(20)`. Deepen the index and the wall moves deeper
  on its own; there is no second code path (TA needs a repair tool with `limit=None` for the back catalogue).
* **The 20-item offset is the anti-staleness device.** The items nearest the wall are the ones whose titles
  get edited, whose premieres go live, whose durations change — highest change probability, right where a
  naive scanner stops reading. Pinchflat always re-reads the 20 newest and stops *behind* them.
* **The boundary cannot rot.** There is no stored "last seen" to go stale, and the 50-candidate archive
  survives deletion of any single landmark. If a sweep dies at item 40 of 900, the next pass re-derives the
  same wall from the DB and simply continues; a partial run can never write itself down as authoritative.
* **Completeness is never claimed from the bound.** "There might be more" is `hasNextPage()`;
  "we reached the end" is `nextPage == null` **and** an error-free last page. Pinchflat's `last_indexed_at`
  is scheduling only — it is never a claim that the channel was walked to the end.

For eytb this collapses to one invariant worth pasting into ticket 29:

> The sweep position is persisted so a run can **resume**; it is never consulted to decide that a run is
> **complete**. Completeness is only claimed when `nextPage == null` and the last page had no errors.

---

## 9. Note on the known bug (not chased)

The second page fails because `NewPipeContentSource.kt:77` rebuilds the tab link handler from the *cursor's
URL*:

```kotlin
val handler = service.channelTabLHFactory.fromUrl(cursor.url) as ListLinkHandler
```

`cursor.url` is the persisted `Page.url`, i.e. `https://www.youtube.com/youtubei/v1/browse?prettyPrint=false`,
and `LinkHandlerFactory.fromUrl` rejects it on the `acceptUrl`/`getId` path (`linkhandler/LinkHandlerFactory.java:72-86`,
`"URL not accepted: "`; the concrete `getId` that throws is named in the companion note's §10). The URL is a
constant template, not an identity (`YoutubeChannelTabExtractor.java:543`);
`getPage(Page)` only reads `Page.body` and `Page.ids`. Rebuilding from `channel/UC…` + `["videos"]`
(`channelTabLHFactory.fromQuery`) removes the failure by construction. That is the shape of the fix, not the
fix itself — per ticket 29 this stays with the implementation agent; `indexing-tubearchivist.md` §10 carries
the one-liner.

## 10. Citations

| Claim | Location |
|---|---|
| Index command options | `references/pinchflat/lib/pinchflat/yt_dlp/media_collection.ex:29` |
| Index output template | `.../yt_dlp/media.ex:106-110` |
| Rendered flags, cache dir, sleep+jitter | `.../yt_dlp/command_runner.ex:33-52, 104-113, 139-152` |
| No `--flat-playlist` default | `references/yt-dlp/yt_dlp/options.py:502-510` |
| Tab "selected" semantics | `references/yt-dlp/yt_dlp/extractor/youtube/_tab.py:656-681` |
| `--break-on-existing` semantics | `references/yt-dlp/yt_dlp/YoutubeDL.py:1657-1674` |
| Generated archive, offset | `.../slow_indexing/slow_indexing_helpers.ex:194-243` |
| Slow index order of operations | `.../slow_indexing/media_collection_indexing_worker.ex:36-96` |
| Fast index (RSS/API) | `.../fast_indexing/fast_indexing_helpers.ex:44-82`, `youtube_rss.ex:54-58`, `youtube_api.ex:46-50` |
| Frequencies | `.../sources/source.ex:79, 138-147` |
| `pending()` / cutoff / search SQL | `.../media/media_query.ex:38-44, 127-137, 187-203` |
| Non-retryable download errors | `.../downloading/media_download_worker.ex:125-145` |
| Placeholder-title rejection | `.../media/media_item.ex:117-119`; `test/.../slow_indexing_helpers_test.exs:272-293` |
| Only source deletion removes rows | `.../sources/sources.ex:146` |
| FTS trigram migration | `.../priv/repo/migrations/20240523183003_*.exs` |
| Concurrency default 2 | `.../config/runtime.exs:45, 52-60` |
| NewPipe page/cursor API | `references/newpipeextractor/.../ChannelTabInfo.java:64`, `ListExtractor.java:73-135`, `YoutubeChannelTabExtractor.java:175-201, 526-545` |
| Our current cursor rebuild | `data-extractor/src/main/kotlin/dev/eytb/data/NewPipeContentSource.kt:58-90` |
