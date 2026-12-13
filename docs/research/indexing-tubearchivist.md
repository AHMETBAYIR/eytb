# Enumerating every video of a channel: the TubeArchivist method, and what survives the tool change

**Status.** Research note. No code, build file, ADR or `.scratch` issue was touched.
**Date:** 2026-12-12.
**Read:** `references/tubearchivist` = `788b457` (shallow, `main`), and `references/newpipeextractor` = `f2db882`, `build.gradle.kts:14` → `v0.27.1`.
**Question:** how does TubeArchivist enumerate *all* videos of a channel and index them, and which of that method transfers to a NewPipeExtractor-only client like ours?

Path shorthand:

- `TA/` = `references/tubearchivist/backend/`
- `NE/` = `references/newpipeextractor/extractor/src/main/java/org/schabi/newpipe/extractor/`

---

## TL;DR

1. **TubeArchivist does not walk a channel to the end.** It reads a **bounded window** — the newest *N* items of each tab — and lets yt-dlp paginate inside that window. Default *N* = 50 (`TA/appsettings/src/config.py:74-76`). The only exhaustive path is a repair tool, not the normal refresh (`TA/appsettings/src/reindex.py:557-573`, `limit=None`).
2. **Continuation tokens are never touched.** Zero occurrences of the string `continuation` in the whole Python backend. yt-dlp owns paging; TubeArchivist owns *"which ids are new"*.
3. **The archive is the index, not a file.** `get_indexed()` loads every `youtube_id` from ElasticSearch into a `to_skip` set (`TA/download/src/queue.py:62-70`); that set is the dedupe. No `--download-archive`, no `--break-on-existing`, no watermark.
4. **Completeness is a per-tab item count, never a claim about the channel.** "Is there more?" is answered by whether the *N*-th item was reached, and the UI reports `Found N videos to add to the queue.`
5. **For us, everything except "let yt-dlp paginate" survives** — and the replacement is `InfoItemsPage.getNextPage()` + `extractor.getPage(page)`, not URL re-parsing. See §8; the second-page bug is a one-line misuse, see §10.

---

## 1. Enumeration: a bounded window per tab, three tabs

The whole remote-read surface is one function, `TA/channel/src/remote_query.py:94-134`:

```python
# TA/channel/src/remote_query.py:118-131
obs: dict[str, bool | str] = {
    "skip_download": True,
    "extract_flat": True,
}
vid_type = vid_type_enum.value
if limit is not None:
    obs["playlist_items"] = f":{limit_amount}:1"
url = f"https://www.youtube.com/channel/{channel_id}/{vid_type}"
channel_query, _ = YtWrap(obs, config).extract(url)
```

- **URL form: the tab URL.** `/videos`, `/streams`, `/shorts` — never the bare channel URL. The three values are `VideoTypeEnum` (`TA/video/src/constants.py:8-16`), and the same three drive `channel_tabs` on the channel document (`TA/channel/src/index.py:117-135`, probing each tab with `limit=1`).
- **`playlist_items: ":N:1"`** is the window: items 1..N of that tab. Defaults 50/50/50 (`TA/appsettings/src/config.py:74-76`), overridable per channel via `subscriptions_*_channel_size` overwrites (`TA/channel/src/remote_query.py:16-46`, key list at `TA/channel/src/index.py:274-282`); `0` means "skip this tab".
- **`extract_flat: True` + `skip_download: True`** is what makes it cheap: one yt-dlp "playlist" walk, entries are id/title/duration/channel-ish, no per-video request.
- **`playlist_items` unset** (`limit=None`) is the full walk: yt-dlp follows continuations internally until the tab ends. Used by `ChannelFullScan` only (`TA/appsettings/src/reindex.py:560-565`), which repairs `vid_type` mismatches and **does not download** — it just prints `no remote match found` for local videos missing remotely (`TA/appsettings/src/reindex.py:570-573`).
- Playlists are a separate, always-full walk: `/playlists?view=1&sort=dd&shelf_id=0` with `extract_flat` (`TA/channel/src/index.py:217-231`), then per-playlist `YoutubePlaylist.update_playlist()`.

Sub-note on the environment yt-dlp runs in — this is what the extractor would replace regardless: `TA/download/src/yt_dlp_base.py:29-45` (`quiet`, `socket_timeout: 10`, `extractor_retries: 3`, `retries: 10`, on-disk `cachedir`), plus cookies (`:66-76`) and a PO-token provider via `extractor_args` (`:78-96`).

## 2. Completeness: there is no completeness test

TubeArchivist never asserts "I have all 500 videos". Concretely:

- No `--download-archive` file, no `--break-on-existing`, no `--dateafter`, no "last known video id" watermark anywhere in the backend (greps for `break_on_existing`, `archive` in the yt-dlp sense return nothing relevant).
- The *only* signal is `len(entries)` vs the window *N*: if a tab returns fewer than *N* items, the tab is exhausted **as of that window**. Nothing distinguishes "channel has 12 videos" from "channel has 12 shown and 400 hidden below".
- **A video that disappears** stays in the index untouched. The sweep simply does not produce it; `_parse_entry` is only ever additive. Pruning happens elsewhere and only on refresh failure: `video.deactivate()` → `active: false` (`TA/common/src/index_generic.py:68-80`, called at `TA/appsettings/src/reindex.py:345-348`).
- **Members-only** is not modelled at all. `members`/`membership` in the codebase is TubeArchivist's own paid platform (`TA/appsettings/src/membership.py`), not YouTube. A members-only video is simply absent from an anonymous flat listing, so it never enters the pipeline — no error, no marker. What *is* filtered: `live_status in ("is_upcoming", "is_live")` and id mismatches (redirects/premium) — `TA/download/src/queue.py:356-372`.
- **Unavailable/private videos** surface only at download time as a `DownloadError`, which is logged and skipped (`TA/download/src/yt_dlp_base.py:98-113`, `:148-160`).

**Consequence for us:** "have everything" is a *scan receipt*, not an inference. That matches what ticket 05 already concluded about total video count being unavailable (`docs/research/ticket-05-channels.md`, TL;DR #7).

## 3. Incremental refresh: re-walk the window, diff against the index

A second run does the same bounded walk and discards what it already knows:

```python
# TA/download/src/queue.py:62-70
def get_indexed(self):
    data = {"query": {"match_all": {}}, "sort": [{"published": {"order": "desc"}}]}
    self.all_videos = IndexPaginate("ta_video", data).get_results()
    for video in self.all_videos:
        self.to_skip.append(video["youtube_id"])
```

- `get_download()` adds every id already in `ta_download` — pending **and** ignored (`TA/download/src/queue.py:43-60`) — so a failed or ignored video is not re-queued every sweep.
- The skip check is a set membership test: `if video_id in self.to_skip: return None` (`TA/download/src/queue.py:246`).
- **State persisted per channel** (`ta_channel` doc, `TA/channel/src/index.py:66-76`): `channel_id`, `channel_name`, `channel_description`, `channel_subs`, `channel_tags`, `channel_tabs`, `channel_active`, `channel_last_refresh` (unix ts), `channel_subscribed`, `channel_overwrites`, three art URLs.
- **Metadata aging is a separate loop, not part of the sweep** (`TA/appsettings/src/reindex.py`): everything published in the last 3 days is always refreshed (`:95-113`), everything with `vid_last_refresh` older than the interval (default 90 days, `:78`) is refreshed (`:116-125`), and `ta_video`/`ta_channel`/`ta_playlist` each get a Redis reindex queue (`:41-58`). This is how "views/likes change" is handled without re-fetching during discovery.
- Index enumeration uses PIT + `search_after`, 500 docs per page (`TA/common/src/es_connect.py:144-170`).

So: **the sweep is O(window), and it is re-run in full every time.** There is no checkpoint to resume from mid-window; the diff against the local index is what makes re-running cheap in *effect*.

## 4. Dedupe / identity

- Durable key: the **11-char video id**, used as the ES document id (`_doc/{youtube_id}`, `TA/common/src/index_generic.py:26`) and as the `to_skip` key. Uploads are idempotent `PUT`s.
- Channel identity: the **24-char `UC…` channel id**. Handles are resolved to it once and cached in Redis (`channel:handlesearch:<handle>`), then reused: `TA/common/src/urlparser.py:124-160`. Bare ids are validated by length — 11 = video, 24 = channel, else playlist (`:111-122`).
- **Handle/name changes** do not touch video identity at all. On refresh, the channel doc is rebuilt and pushed down onto every video's embedded `channel` sub-object with one `_update_by_query` painless script — `sync_to_videos()` (`TA/channel/src/index.py:160-173`), so a rename is one bulk operation, not N writes from the sweep.

## 5. Metadata

Two tiers, deliberately:

- **Discovery tier** (what the sweep stores, from the flat entry — `TA/download/src/queue.py:356-398`): `youtube_id`, `title`, `channel_id`, `channel_name`, `channel_indexed`, `duration` (formatted string), `published` (from `timestamp`/`upload_date`), `vid_thumb_url` (last `thumbnails[]` entry or `thumbnail`), `vid_type`, `timestamp` (enqueue time). Nothing here costs an extra request.
- **Full tier** (at download time, one request per video): `YoutubeVideo.build_json()` — `process_youtube_meta`, `_add_channel`, `_add_stats`, `add_file_path`, `add_player`, `add_streams`, optional RYD/SponsorBlock (`TA/video/src/index.py:161-187`).
- `extract_flat` config (default **False**, `TA/appsettings/src/config.py:79`) selects the *non-flat* discovery path, `_parse_video()` = one yt-dlp extraction **per new video during the sweep** (`TA/download/src/queue.py:313-344`). That is the expensive mode; the flat mode is the cheap one.
- Known videos are never re-fetched by the sweep; only the reindex loop touches them, gated by `vid_last_refresh` / 3-day recency (§3).

## 6. Failure behaviour

- **Per-call resilience**: `retries: 10`, `extractor_retries: 3`, `socket_timeout: 10` (`TA/download/src/yt_dlp_base.py:29-36`). `ExtractorError` → `(None, err)` and the channel is skipped; network loss → `ConnectionError("lost the internet, abort!")`; bot-detection string match → randomised sleep then abort (`:134-160`).
- **Rate limiting**: `rand_sleep()` between channels and videos — `random.randrange(0.5*S, 1.5*S)` with `S = sleep_interval` default **10** s (`TA/common/src/helper.py:44-51`, `TA/appsettings/src/config.py:83`).
- **Resumability**: because the work queue is `ta_download` in ES, a stopped or crashed sweep loses nothing already queued. `is_stopped()` is checked between channels/videos (`TA/download/src/queue.py:227` (+ `:147`, `:287`), `TA/download/src/yt_dlp_handler.py:62-66`); the download task retries itself up to 3 times and re-walks the pending list rather than re-scanning YouTube (`TA/task/tasks.py:125-152`).
- **Reporting**: `send_progress()` lines plus a task return string. Nothing is added → `update_subscribed` returns `None` (`TA/task/tasks.py:97-116`); some added → `f"Found {added} videos to add to the queue."`. There is **no "sweep incomplete" state** — a stderr traceback plus an un-changed `channel_last_refresh` is the whole signal.

---

## 7. What survives the change of tool

| Part of the method | Survives on NewPipeExtractor? | Why |
|---|---|---|
| One **content path per kind of item**, driven by a tab, not by the channel home | **Yes** | `ChannelTabExtractor` + `ChannelTabs.VIDEOS/SHORTS/LIVESTREAMS`; `NE/channel/tabs/ChannelTabInfo.java:31-70` |
| **Bounded window** ("newest N of this tab") rather than exhaustive walk | **Yes, and it matters more** | `InfoItemsPage.hasNextPage()` makes the bound explicit and cheap; NE exposes no `playlist_items` equivalent, so the bound must be *your* decision |
| **Opaque cursor**, never a page number | **Yes — forced** | `getNextPage()` returns a `Page` whose `body` is the inner-tube continuation; ticket 05 §2 already established page numbers are impossible |
| **Local index as the dedupe set** (`to_skip` by video id) | **Yes** | Pure client-side; `:data-index` / `index-room` is exactly this |
| **Identity = 11-char video id, channel = 24-char `UC…`** | **Yes** | `StreamInfoItem.getUrl()` → id; channel id must be taken from the player response (ticket 05 §8) |
| **Name change ⇒ one bulk write to the embedded channel object** | **Yes** | Our index owns the channel copy; nothing extractor-specific |
| **Two metadata tiers: cheap discovery, full fetch on demand** | **Yes, but the sources differ** | We have no `extract_flat`; the analogue is *list-page item fields only* vs `StreamInfo.getInfo()` |
| **Re-run the whole window, diff against the index** | **Yes** | Same shape, cheaper: NE gives ~20-30 items/page |
| **`playlist_items: ":N:1"` windowing** | **No** | yt-dlp-only. Replace with "stop after N items, keep the cursor" |
| **Continuation handling (delegated to yt-dlp)** | **No** | Must be implemented explicitly — §8 |
| **`extract_flat:True` cheap listing** | **No direct equivalent** | NE's `StreamInfoItem` from a channel tab *is* the cheap tier (title, duration, thumbs, uploader, relative date); `isShortFormContent` is unreliable there (ticket 05 TL;DR #5) |
| **`--cachedir`, `extractor_args`, PO-token provider, cookie jar** | **No** | yt-dlp knobs. NE has `Downloader`/`NewPipe.init` and `getYouTubeHeaders()`; there is no PO-token plumbing |
| **`rand_sleep` 10 s, retries 10/3** | **Translatable policy, not code** | Same idea, our own backoff |
| **"Deactivate, never delete" on refresh failure** | **Yes** | The right default for us: a transient parse failure must not evict a child's video from the allowlist index |

## 8. The NewPipeExtractor paging call sequence (concrete)

The paging contract in this version is: **an extractor instance + a `Page` object**. The `Page` carries `url` (an opaque marker), `ids` (channel-context strings) and `body` (the continuation POST payload) — `NE/Page.java:12-30`. Crucially, `getPage()` **posts `page.getBody()` and never fetches `page.getUrl()`**:

```java
// NE/services/youtube/extractors/YoutubeChannelTabExtractor.java:176-200
public InfoItemsPage<InfoItem> getPage(final Page page) ... {
    if (page == null || isNullOrEmpty(page.getUrl())) {
        throw new IllegalArgumentException("Page doesn't contain an URL");
    }
    final List<String> channelIds = page.getIds();
    ...
    final JsonObject ajaxJson = getJsonPostResponse("browse", page.getBody(),
            getExtractorLocalization());
```

and the `Page` handed back is built at `NE/services/youtube/extractors/YoutubeChannelTabExtractor.java:526-546`:

```java
return new Page(YOUTUBEI_V1_URL + "browse?" + DISABLE_PRETTY_PRINT_PARAMETER, null,
        channelIds, null, body);
```

`Page.getUrl()` is therefore literally `https://www.youtube.com/youtubei/v1/browse?prettyPrint=false`, and `ids` = `[channelName, channelUrl, verifiedStatus]`.

Recommended sequence for `channelUploads`:

1. **Page 1** — resolve the channel, then take the videos tab handler *from the channel response* (no extra request for the tab: `YoutubeChannelExtractor` installs a `ReadyChannelTabListLinkHandler` holding the already-parsed `tabRenderer`, `NE/services/youtube/extractors/YoutubeChannelExtractor.java:432-443`, and `VideosTabExtractor.onFetchPage()` is a no-op at `:574`):
   ```kotlin
   val info = ChannelInfo.getInfo(channelUrl(channel))            // 1 request
   val tab  = info.tabs.first { it.contentFilters.contains("videos") }  // ReadyChannelTabListLinkHandler
   val page1 = ChannelTabInfo.getInfo(service, tab)                // 0 extra requests
   // page1.relatedItems, page1.nextPage, page1.errors
   ```
2. **Page 2..N** — reuse the *same link handler*, pass the `Page` back:
   ```kotlin
   val pageN = ChannelTabInfo.getMoreItems(service, handler, page)
   ```
   `ChannelTabInfo.getMoreItems` is `service.getChannelTabExtractor(linkHandler).getPage(page)` (`NE/channel/tabs/ChannelTabInfo.java:64-70`) — it deliberately does **not** call `fetchPage()`, so no tab re-fetch, and `getPage()` touches neither `jsonResponse` nor `channelHeader`.
3. **Termination** — `!page.hasNextPage()` (`NE/ListExtractor.java:123-125`, `Page.isValid` = url-or-ids non-empty). `hasNextPage()` false ⇔ the tab ended.
4. **Partial pages** — `page.getErrors()` non-empty means items were dropped; that is our `degraded` flag, and it must *not* be treated as "end of channel".
5. **Ordering / early stop** — items arrive newest-first per tab; there is no server-side `playlist_items`, so "newest N" is a client-side `take(N)` plus "keep the cursor, don't walk further".

The one thing the sequence must **not** do is call `service.channelTabLHFactory.fromUrl(...)` on `page.getUrl()` — that is the bug in §10.

## 9. State to persist per channel

Modelled on `ta_channel` + `ta_download`, minus what we don't need:

| Field | Why |
|---|---|
| `channelId` (`UC…`, 24 chars) **+ `handle`/`resolvedFrom`** | identity; handles rename, ids don't. yt-dlp resolves handle→id once and caches it (`TA/common/src/urlparser.py:124-160`) — we need the same cache |
| `channelName`, `channelThumbUrl` | rendered without a request |
| `tab` (`videos`) and tab presence | `channel_tabs` analogue; a channel with no Shorts tab must not be probed forever |
| **`cursorUrl` + `cursorIds` + `cursorToken` (bytes)** | the resumable continuation. `UploadsCursor` in `gate/…/ContentSource.kt:150-154` already has exactly these three fields |
| `scannedThroughVideoId` / `oldestIndexedAt` | our watermark: "we have contiguous coverage back to here". TubeArchivist gets this for free from `channel_size`; we get it from actually walking |
| `lastSweepStartedAt` / `lastSweepCompletedAt` (+ `sweepStatus`) | the scan receipt §2 says is the only honest completeness signal |
| `knownVideoIds` (or just the index) | the `to_skip` set |
| `excludedVideoIds` (upcoming/live/premiere, parse failures) | `ta_download` `ignore` analogue; stops re-queueing the same dud every pass |
| per-video `metadataFetchedAt` | drives the 3-day / 90-day refresh tiers (§3) |

Do **not** persist the videos-tab `tabRenderer` fast path — it is an in-memory optimisation only.

## 10. The second-page bug: cause and fix

**Cause.** `data-extractor/src/main/kotlin/dev/eytb/data/NewPipeContentSource.kt:77` rebuilds the tab handler from the *cursor URL*:

```kotlin
val handler = service.channelTabLHFactory.fromUrl(cursor.url) as ListLinkHandler
```

`cursor.url` is `page.getUrl()` (see `toCursor`, `:179-183`), i.e. `https://www.youtube.com/youtubei/v1/browse?prettyPrint=false`. `fromUrl` → `ListLinkHandlerFactory.fromUrl` (`NE/linkhandler/ListLinkHandlerFactory.java:32-41`) → `getId` → `YoutubeChannelLinkHandlerFactory.getId` — which only accepts channel URLs → `ParsingException: URL not accepted`. The URL was never meant to be re-parsed; `getPage()` only requires it to be non-empty (`YoutubeChannelTabExtractor.java:178-180`).

**Fix path: yes**, and it is one line. Rebuild the handler from **query**, not from the continuation URL:

```kotlin
val handler = service.channelTabLHFactory
    .fromQuery("channel/${channel.value}", listOf(VIDEOS_TAB), "") as ListLinkHandler
val page = ChannelTabInfo.getMoreItems(
    service, handler, Page(cursor.url, null, cursor.ids, null, cursor.token),
)
```

`fromQuery` goes through `YoutubeChannelTabLinkHandlerFactory.getUrl` → `"https://www.youtube.com/" + id + "/videos"` (`NE/services/youtube/linkHandler/YoutubeChannelTabLinkHandlerFactory.java:46-51`), so the id needs the `channel/` prefix — the same form `YoutubeChannelTabExtractor.getUrl()` uses (`:96-104`). Better still, **store the tab name in the cursor** and build `listOf(cursor.tab)` so the same code serves shorts/streams later. Keep the `Page(...)` construction exactly as is: `body` must be preserved byte-for-byte (it is the POST payload) and `ids` must keep all three entries or `channelName`/`channelUrl` silently become `null` (`YoutubeChannelTabExtractor.java:236-253`).

Cheapest alternative if the cursor never leaves a single process: keep the `ListLinkHandler` in a per-channel map and skip rebuilding entirely.

## 11. Single biggest risk for a 500-video channel

**The walk is a serialised chain of ~20-25 InnerTube POSTs per 500 videos, with no server-side bound, no resumable position inside a sweep, and no way to tell "tab ended" from "page degraded".** TubeArchivist never feels this because its default window is 50 items per tab (`config.py:74-76`) — its 500th video is discovered by the *pass* that happens to reach it, not by an exhaustive walk. If eytb walks to the end, one throttled or mis-parsed page at video 300 makes the remaining 200 invisible, and `errors` is the only evidence. Mitigation: persist the cursor after **every** page (§9), treat `errors` as `degraded` not `done`, and mirror the 10 s randomised inter-request sleep.
