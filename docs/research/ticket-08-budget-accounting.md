# Ticket 08 — watching time, persistence, and the trusted clock

Research date: 2026-12-12. Feeds: `.scratch/eytb-v1/issues/08-butce-program-penceresi-saat.md`,
`.scratch/eytb-v1/issues/10-indirme-iptali-butce.md`, `.scratch/eytb-v1/spec.md` (stories 9,
10, 18, 21, 22, 33, 34, 35, 36), ADR-0001, `GLOSSARY.md`.

Scope: the policy logic in `:policy` is done and its 20 tests are green. This report is about
everything around it — **real time, real persistence, real process death** — and about the two
places where the current `:policy` API cannot express the answer.

Every claim is tagged:

- `[src: path:line]` — read in a clone under `references/` (read-only, gitignored). Design
  knowledge only; no code was copied and none is proposed to be (DetoxDroid is GPL-3.0-**only**,
  Curbox GPL-3.0-or-later — see `docs/research/parental-control-oss.md` §7).
- `[doc: URL]` — official Android/Media3/SQLite documentation, fetched 2026-12-12.
- `(inferred)` — my reasoning, not directly evidenced.
- `(unverified)` — a claim I could not confirm from a primary source.

---

## TL;DR

**The accounting rule, in one sentence:** budget is **wall-clock time during which the player is
in the playing state**, measured as `SystemClock.elapsedRealtime()` deltas between
`Player.Listener.onIsPlayingChanged` edges — never content-position deltas, never a tick counter.

Per the Media3 contract, `isPlaying()` is exactly "`getCurrentPosition` is advancing", and is
false while paused, buffering, ended, or suppressed; so this one predicate answers paused,
buffering, background-audio and seek questions without special cases
`[doc: developer.android.com/reference/androidx/media3/common/Player#isPlaying()]`.

The five decisions:

1. **Accounting is edge-based, not tick-based.** A 1 s ticker exists only to *stop* playback and
   to refresh the UI; it never adds to the ledger. OS throttling therefore delays a stop, it does
   not lose or invent minutes.
2. **Persist into Room**, in one transaction that writes the usage interval, the cycle counter and
   the clock anchor together. Not DataStore: it "does not support partial updates"
   `[doc: developer.android.com/topic/libraries/architecture/datastore]` and cannot express the
   clock/ledger consistency we need.
3. **`System.nanoTime()` is the wrong clock and must go.** Android documents that it "does not
   account for elapsed time during deep sleep" `[doc: developer.android.com/reference/java/lang/System#nanoTime()]`;
   `SystemClock.elapsedRealtime()` "includes time spent in sleep" and "is guaranteed to be
   monotonic" `[doc: developer.android.com/reference/android/os/SystemClock]`. With `nanoTime`,
   one night in doze silently shifts the whole policy clock *backwards* by hours, for the rest of
   that run — for everybody, not just cheaters (§3.1).
4. **The trusted clock gets a persisted anchor** `(trustedInstant, elapsedRealtime, bootCount,
   wallOffset)` and follows `elapsedRealtime` within a boot; the wall clock is consulted only to
   bridge a reboot, and never to rewind.
5. **One player, in one service, is the only writer.** `PlaybackService : MediaSessionService`
   owns the `ExoPlayer` and the ledger; the gate consults the same ledger but never mutates it.
   A second concurrent playback is refused with a new `DenyReason`.

The one honest concession: an offline device that a child can force-stop and reboot can be made
to hand out one extra cycle per reboot. §4 says exactly how much that is worth and what we do
about it.

---

## 1. What counts as "watched"

### 1.1 Why the naive options fail

| Approach | Over-counts | Under-counts |
|---|---|---|
| Tick every second while a player object exists | paused, buffering, ended, notification-only, screen-off with no audio (player alive, not playing) | nothing — it *always* over-counts |
| Tick while the app is foreground | background audio (story 18 explicitly wants it) | same as above |
| Position delta per tick | forward seek (a 10-minute jump bills 10 minutes) | rewind (re-watching is free), and any interval where the position stalls at a sync frame |
| `UsageStatsManager` | — | seconds granularity, and it does not stop anything (see `parental-control-oss.md` §2.5) |

### 1.2 The rule

Call it **R1**:

```
on isPlaying == true   → open interval, anchor = elapsedRealtime()
on isPlaying == false  → close interval,
                         watched = elapsedRealtime() - anchor,
                         discard if watched < MIN_BILLABLE (500 ms),
                         clamp if watched > MAX_SESSION (4 h, see §1.3.7),
                         split at any budget-cycle boundary it crosses (§1.3.3),
                         record each piece against its cycle
```

Why this and not "count the tick":

- **Paused / buffering / suppressed**: `isPlaying` is false in all three, by definition
  `[doc: Player#isPlaying()]`; audio-focus loss sets `playbackSuppressionReason` and makes
  `isPlaying` false, so a phone call is not billed. Correct without special-casing.
- **Background audio**: it is the same `Player`, still `isPlaying`, so it bills. Story 18 and the
  glossary ("izleyebileceği toplam süre") both want that. This is also the only defensible
  reading: a child listening to a 20-minute video with the screen off has consumed 20 minutes of
  the thing the parent is limiting.
- **Seek forward**: a seek changes `getCurrentPosition()`, not `elapsedRealtime()`. Jumping 10
  minutes costs 0. Detect the discontinuity anyway (`onPositionDiscontinuity` with
  `DISCONTINUITY_REASON_SEEK`, and `PositionInfo.oldPosition`/`newPosition`), but only to log and
  to sanity-check — it must not move the counter
  `[doc: developer.android.com/reference/androidx/media3/common/Player.Listener]`
  `[doc: .../common/Player.PositionInfo]`.
- **Playback speed**: R1 is a *wall-clock* rule, so speed cannot move it. At 2× the child burns
  one budget minute per real minute and gets two content-minutes; at 0.5× they get half. This is
  the correct default because "günlük bütçe" is a screen-time budget, and because the spec puts
  non-default playback speed out of scope for v1 (`spec.md`, Kapsam dışı). If speed ever ships,
  the decision to make is "wall or content", and it belongs in the glossary, not in the player.
- **OS throttling / doze**: because billing happens at the *close edge* from monotonic time, a
  delayed callback bills the whole interval. Nothing is lost. What is lost is *stop latency*
  (§5.4): the budget can overshoot by the delay, and the overshoot is billed.
- **Seek while paused, scrubbing in the thumbnail bar, split screen, PiP**: all reduce to
  "is the position advancing", and Media3 answers it.

### 1.3 Edge cases of R1, stated plainly

1. **Playback spans a cycle boundary.** Playing 19:58→20:02 with the window opening at 20:00 must
   bill 2 minutes to yesterday's cycle and 2 to today's. R1 must split intervals at cycle
   boundaries; a single "close interval" write that lands entirely in today's cycle silently moves
   2 minutes of usage into a fresh budget. This is a `:policy` requirement, not an app-layer one.
2. **Clock change mid-interval.** The interval length comes from the monotonic clock, so it stays
   right; the *instant* labels come from the trusted clock, which does not jump. Nothing to do —
   but the recorder must read both from the same `Tick`, not call `Instant.now()` anywhere.
3. **Video ends, autoplay continues.** There is no `isPlaying` edge at `STATE_ENDED` if the next
   item is queued seamlessly; the interval simply keeps running. That is correct (the child is
   still watching). `onMediaItemTransition` is not an accounting event.
4. **Process killed or crashes while playing.** No close edge ever arrives. §2.4 defines the
   recovery: bill `min(elapsedNow - elapsedAtFlush, FLUSH_INTERVAL)` if the boot identity is
   unchanged, 0 otherwise.
5. **Reboot mid-play.** The interval is gone and the wall clock cannot tell us how long the device
   was off; bill 0 (the child cannot watch a powered-off device).
6. **A skipped/duplicated local hour (DST).** A window scheduled 02:00–03:00 on a spring-forward
   day may not exist; a window entirely inside the gap can never open. On fall-back, the same
   *local* opening occurs twice — the cycle key is local identity, so it stays one cycle and the
   budget does not refresh twice. Both behaviours are correct-but-surprising; warn in parent mode
   rather than special-case (§3.4).
7. **An implausibly long interval.** Anything over `MAX_SESSION` (4 h) means the monotonic clock
   moved without us (or a bug). DetoxDroid clamps at 4 h and calls the remainder "a clock that
   moved without us, and crediting it would quietly invent hours"
   `[src: references/detoxdroid/app/src/main/java/com/flx_apps/digitaldetox/util/ForegroundTimeRecorder.kt:31-36]`.
   Do the same, and log it as an anomaly.
8. **Two players.** R1 assumes one interval source. Two players would open two intervals and bill
   twice. §5.3 makes that impossible by construction and gives `:policy` a test for it.
9. **A sub-500 ms blip.** A resume attempt that the gate immediately reverses advances the position
   by a few milliseconds. `MIN_BILLABLE` makes it cost nothing, and makes spam-tapping play
   worthless (a child who taps play every 400 ms watches nothing).
10. **Speed 0 / `playWhenReady=false` but a downloaded file being cached.** Not playing, not billed.

---

## 2. Persistence

### 2.1 What actually gets written, and how often

With R1 the write rate is set by *edges*, not by seconds:

| Event | Frequency |
|---|---|
| play/pause edge | a few per video |
| heartbeat while playing | 1 per `FLUSH_INTERVAL` (propose 15 s) |
| cycle rollover | 1 per window opening |
| clock anomaly | rare |
| gate denials (audit, story 36) | rare |

At 15 s that is 4 writes/minute, 240/hour while actively watching. Both candidate stores handle
that trivially; the interesting question is not throughput, it is *consistency and atomicity*.

### 2.2 DataStore, Room, or a plain file

| | DataStore | Room | Plain file |
|---|---|---|---|
| Docs' own framing | "ideal for small datasets and **does not support partial updates** or referential integrity" `[doc: developer.android.com/topic/libraries/architecture/datastore]` | "room for large or complex datasets, partial updates, referential integrity" `[doc: same]` | you write `fsync` + rename yourself |
| Write unit | whole document, atomically rewritten (`updateData` is one atomic read-write-modify `[doc: same]`) | one row, one transaction, WAL by default (`JournalMode.AUTOMATIC` → WAL "Otherwise", i.e. on any modern device) `[doc: developer.android.com/reference/androidx/room/RoomDatabase.JournalMode]` | whole file unless you invent an append log |
| Multi-process | single process unless you switch to `MultiProcessDataStore`; mixing the two for one file throws `IllegalStateException` `[doc: DataStore page]` | fine, SQLite | fine, but you own locking |
| Query "usage per cycle", "history per channel" | you load everything and filter in Kotlin | one `SELECT SUM` | you load everything |
| Cost model | rewrite ~1 KB every 15 s ≈ 240 rewrites/hour, serialized on DataStore's actor (`inferred`) | append-only insert + WAL frames, `synchronous=FULL` costs an fsync per commit `[doc: sqlite.org/wal.html §2.3]` (`inferred` order of magnitude: single-digit ms on eMMC/UFS) | cheapest, most foot-guns |

**Recommendation: Room.** The decisive argument is not speed, it is that the *clock anchor and the
usage it attributes must commit together*. Two stores (DataStore for the clock, a file for usage)
give a window where a kill leaves one updated and the other not, and every such window is either
forgiven usage or an invented hour. One Room transaction closes it. A secondary argument: ticket
10 and the history screen (story 20) want per-video, per-cycle rows, and ADR-0003's local index
will bring SQLite into the app anyway.

Do **not** set `android:process` on the download service. One process keeps DataStore-style
constraints moot and keeps the ledger a single in-memory object.

### 2.3 Batching

Yes, batch — but the batch interval is a *policy* number, not a performance one:

- In memory, the recorder keeps the open interval and a `pendingMs` accumulator.
- Every `FLUSH_INTERVAL` (15 s) and on every close edge, one transaction writes:
  1. the interval row(s) (`[from, to)`, split at cycle boundaries) — §7 schema;
  2. `cycle.usedMs += …` (or recompute from intervals);
  3. the clock anchor (`trustedMs`, `elapsedMs`, `bootCount`, `wallOffsetMs`);
  4. `open_since_ms` / `open_since_elapsed_ms` (the recovery marker).
- Writing only on edges instead of every 15 s is tempting and wrong: it makes the loss window
  equal to the video length (up to hours). 15 s bounds it.

### 2.4 Surviving `onStop` and process death — be explicit

Android gives no guaranteed callback before a kill. `Service.onDestroy` is not called when the
process is killed; `onTaskRemoved` fires on a swipe from recents, and Media3's default is to
**leave the service running if playback is ongoing** and stop it otherwise
`[doc: developer.android.com/media/media3/session/background-playback]`. So:

- Swipe-away while playing: nothing is lost, the service keeps playing (and if it should not, that
  is a `onTaskRemoved` policy decision, not an accounting one).
- Swipe-away while paused: the last close edge already wrote the interval. Loss 0.
- **Abrupt kill (low memory, force-stop, crash): lose at most the last flush — up to 15 s.**

Is 15 s acceptable? Yes, and here is the accounting:

- The recovery marker is written in the *same transaction* as the flush, so on the next start the
  ledger knows "a session was open at anchor X". If the boot identity still matches, bill
  `min(elapsedNow - elapsedAtAnchor, FLUSH_INTERVAL)` — which is exactly the unflushed tail,
  bounded by the flush interval. So the loss is 0 whenever the app is started again in the same
  boot.
- Only if the app is never started again in that boot does the tail go unbilled: **worst case
  15 s per kill, and the kill also ends the video.** A child cannot convert kills into budget
  without also ending playback; a determined child can save ≈15 s per kill, and a kill is
  visible in the audit log.
- Bias: prefer over-charging to under-charging (fail-closed). The recovery rule charges the tail
  even if the child was killed *while* playing and is honest about it — that is the same 15 s.

Do **not** try to make this exact with `SharedPreferences.apply()` on every edge: that buys nothing
over one Room transaction and reintroduces a second store.

### 2.5 Minimum record shape

The full schema is in §7.3. The invariant that matters here: **the ledger is append-only
intervals plus a derived counter.** Persisting intervals (not just `usedMs`) means:

- the counter can be recomputed and cross-checked on start (`SUM(intervals)` vs `usedMs`);
- the split-at-boundary rule (§1.3.1) is expressed once, in the rows;
- the parent's history (story 20) and the audit log (story 36) are the same data;
- an abandoned schema migration is detectable.

Intervals are `[from, to)` in trusted instants, the ScreenTime shape — "one table, no policy:
`screen_events(_id, _from, _duration)`" `[src: references/screen-time-fisch/app/src/main/kotlin/de/markusfisch/android/screentime/database/Database.kt:193-196]`,
which is public domain (Unlicense) and the smallest honest version of this idea.

---

## 3. Persisting the trusted clock

### 3.1 Which clock

`TrustedClock` currently uses `System.nanoTime()` (`policy/src/main/kotlin/dev/eytb/policy/TrustedClock.kt`,
`companion object { system() }`). That is a bug for this use, not a style choice:

| Source | Includes deep sleep | Survives reboot | User can move it | Verdict |
|---|---|---|---|---|
| `System.currentTimeMillis()` | n/a (wall) | yes (RTC) | **yes** | labels only |
| `SystemClock.elapsedRealtime()` | **yes** `[doc: SystemClock]` | no, resets at boot | no | **use this** for intervals and in-boot trusted advance |
| `SystemClock.uptimeMillis()` | no, "not counting time spent in deep sleep" `[doc: same]` | no | no | no |
| `System.nanoTime()` | **no** — "does not account for elapsed time during deep sleep" `[doc: java.lang.System#nanoTime()]` | no | no | **never** |
| `Settings.Global.BOOT_COUNT` | n/a | increments | no (system) `[doc: developer.android.com/reference/android/provider/Settings.Global#BOOT_COUNT]` | boot identity |
| `SystemClock.currentNetworkTimeClock()` | n/a | n/a | **no** — "the time returned by this method cannot be adjusted by the user" `[doc: SystemClock]`, API 33+ | optional *direction* check only |

Two consequences of `nanoTime` that make the current design fail for ordinary users:

- **Doze shifts the policy clock.** A phone paused mid-window, screen off, dozing for 8 hours:
  wall advances 8 h, `nanoTime` advances ~0, the comparator reports `ForwardJump(8h)` and the
  trusted instant advances by ~0. Because a jump is absorbed rather than caught up (subsequent
  ticks see matching deltas), trusted time is now 8 hours behind the wall **for the rest of the
  process's life**, and the program window opens 8 hours late in real time. Today that drift is
  erased by the next app start — which is the second bug (no persistence): the clock has no anchor,
  so a restart also forgives every cycle and every jump.
- **It can be read as "sleep is a clock attack".** The audit log fills with false positives, which
  destroys the one signal we actually want the parent to trust (story 36).

`elapsedRealtime()` fixes both: it advances during sleep, so normal use produces no anomaly at all,
and the tolerance can stay at ~2 s.

### 3.2 The persisted shape

```jsonc
clock = {
  "trustedMs":      1797000000000,  // last trusted instant, epoch ms
  "elapsedMs":      3721450,        // SystemClock.elapsedRealtime() at that instant
  "bootCount":      42,             // Settings.Global.BOOT_COUNT, -1 if unreadable
  "wallOffsetMs":   -300000,        // wall - trusted at that instant
  "zoneId":         "Europe/Istanbul", // pinned policy zone, §3.4
  "savedAtWallMs":  1797000000000
}
```

Read path:

```
if (saved.bootCount == bootCount && elapsed >= saved.elapsedMs) {
    trusted = saved.trustedMs + (elapsed - saved.elapsedMs)      // exact; wall is ignored
} else {
    trusted = max(saved.trustedMs, wallNow - saved.wallOffsetMs) // bridge; never rewinds
}
re-anchor: {trustedMs = trusted, elapsedMs = elapsed, bootCount, wallOffsetMs = wallNow - trusted}
```

That is DetoxDroid's `sync()` shape — "after a reboot it never goes back behind the last time it
knew" `[src: references/detoxdroid/app/src/main/java/com/flx_apps/digitaldetox/util/TrustedClock.kt:11-20]`,
implementation at `:56-70`, boot detection via boot count *and* an `elapsed` that went backwards
`:73` — with `elapsedRealtime` instead of `nanoTime`, and the anchor persisted on every flush.

Anchors are written on: every flush (§2.3), every anomaly, every close edge, and from the
receivers below. The write is one row, in the same transaction as usage.

### 3.3 Reboot, OS update, app update

- **Reboot**: `bootCount` changes (or `elapsed` went backwards) → the bridge branch runs. Off-time
  is credited from the wall clock minus the accumulated offset, so "device off overnight, fresh
  budget in the morning" works, and it can never move backwards. Cost: this is the one place a
  *manually moved* wall clock can enter the trusted timeline, if the move was never observed —
  §4.1.
- **OS update**: an OTA reboots. Same path. The DB and the anchor survive an app update and a
  system update (app-private storage). Register `ACTION_MY_PACKAGE_REPLACED` to re-validate the
  anchor after our own update, as DetoxDroid does
  `[src: references/detoxdroid/app/src/main/AndroidManifest.xml:205-210]`.
- **`BOOT_COUNT` unreadable** (`-1`, some OEMs / restricted): fall back to "`elapsed` went
  backwards ⇒ new boot", which is DetoxDroid's `isSameBoot` `[src: .../TrustedClock.kt:73]`.
  `(unverified)` that any shipping OEM returns -1; the fallback costs nothing.

### 3.4 Timezone, DST, locale — and why they are *not* cheats

The clock stores **instants**. `Schedule` is written in **local time**. That mismatch is where a
timezone change could turn into free budget, so the design has to pick a rule and keep it:

**Rule: the schedule has a pinned zone, persisted with the schedule, and policy always interprets
windows in that zone.**

Why not "just use the device zone":

- `PolicyEngine` currently derives the ledger key as
  `cycleStart.atZone(clock.zone).toInstant()`. Change the zone and the *same* local opening maps to
  a different instant, i.e. a different `Map` key, i.e. **a fresh budget**. A timezone flip is then
  a budget cheat: `+14:00` then `-12:00` crosses 26 hours without any real time passing.
- DST does the same thing twice a year for free: on fall-back, 20:00 local occurs twice.
- A locale change must be a non-event. It is, as long as nothing persisted is a formatted string
  — `java.time` arithmetic is locale-independent, but `"%02d:%02d".format(...)` in
  `TimeOfDay.toString()` uses the *default* locale and will emit non-ASCII digits under e.g.
  `ar-EG`. Never parse a UI string back into policy; persist epochs and ISO dates, and format with
  an explicit `Locale.ROOT`.

Concretely:

1. Persist `policyZoneId` next to the schedule. Windows are interpreted in it; all stored times
   are trusted instants.
2. A device timezone change (`ACTION_TIMEZONE_CHANGED`, and `ACTION_TIMEZONE_OFFSET_CHANGED` for
   DST/offset-only changes `[doc: developer.android.com/reference/android/content/Intent]`) does
   **not** touch the trusted clock, does **not** reset a cycle, and does **not** create an
   anomaly. It is a display concern.
3. The parent may re-pin the zone in parent mode ("use the current zone"). That rewrites
   `policyZoneId` **and carries the counter forward**: the current cycle keeps `usedMs` and
   `cycle_opened_ms = max(old, new)`. Travel can move the *window*, never the *budget*.
4. DST inside a zone is handled by the zone rules, so it needs no code — but a window inside
   02:00–03:00 can vanish on spring-forward. Warn in parent mode; do not treat it as an attempt.
5. Display of the pin: child mode should show *both* the wall time and, when they differ, why
   (story 23 needs an honest answer anyway).

---

## 4. The cheat arms race, honestly

What the design claims, attack by attack. "Holds" means: the ledger or the cycle cannot move in
the child's favour.

| Attack | Holds? | Mechanism | Residual hole |
|---|---|---|---|
| Set the clock **forward** (hours, days) | **yes**, within a boot | Trusted time advances only with `elapsedRealtime`; a wall jump is recorded as `ForwardJump` and changes nothing | After a **reboot** the bridge (wall − offset) is the only way to know the off-time, so a forward change survives to the next boot **if it was never observed**. See §4.1 |
| Set the clock **backward** | **yes** | `trusted` never decreases (`max(...)`), so usage cannot be forgiven and no cycle re-opens | The audit log gets entries for legitimate NTP corrections. Distinguish by size, not by direction |
| **Reboot** | mostly | Anchor + boot count + never-rewind; the next morning's cycle is real | One extra cycle possible per unobserved forward change + reboot (§4.1) |
| **Change the timezone** | **yes** | Pinned `policyZoneId`; instants for the ledger; zone change is not an anomaly and rewrites no counter | A parent-approved re-pin carries the counter forward, so travelling cannot refresh a budget either. Cost: travel needs a parent action |
| **Change the locale** | **yes** | Nothing persisted is locale-formatted; `java.time` is locale-free | `%02d`.format in `TimeOfDay.toString()` uses the default locale (cosmetic today, a parsing bug if it ever becomes storage) |
| **Force-stop the app** | **design-inherent** | No app ⇒ no player ⇒ no video. Enforcement stops, but so does watching | `elapsedRealtime` keeps counting during the stop, so the trusted clock is *right* on restart — the stop costs the child the interval, not the parent |
| **Clear app data / uninstall + reinstall** | **no** | — | Everything resets, including the PIN and the ledger. Same class as "PIN forgotten ⇒ app data deleted" (`spec.md`). Do not claim otherwise |
| **Root / custom ROM / editing the DB** | **no** | — | With root, the ledger, the anchor and the clock are all writable; nothing offline survives. Say so in the README rather than implying otherwise |
| **Safe mode** | **no** | — | No app, no video — fail-closed by accident, not by design |
| **Screenshot/record the video and watch it in another app** | **no** | — | Out of scope: this is not target-device policing (ADR-0001, "escape guard" out of scope) |

### 4.1 The one real hole, stated precisely

The trusted timeline is exact **within a boot** and discontinuous **across** a reboot, because the
only reference for "how long was the device off" is the wall clock we distrust. Therefore:

> A forward clock change made while eytb cannot observe it (app force-stopped — a force-stopped
> package "cannot self-start for any reason" and receives no broadcasts
> `[doc: developer.android.com/reference/android/content/Intent#ACTION_PACKAGE_UNSTOPPED]`),
> followed by a reboot, hands out **one** extra budget cycle.

Value to a child: one cycle, for a reboot plus a settings trip, each time. Mitigations, in the
order I would ship them:

1. **Observe it when we can.** `ACTION_TIME_CHANGED` (`android.intent.action.TIME_SET`) and boot
   receivers are manifest-registered and update `wallOffsetMs` before the user can reach Settings
   — DetoxDroid's exact argument `[src: references/detoxdroid/app/src/main/java/com/flx_apps/digitaldetox/system_integration/ClockChangedReceiver.kt:8-15]`,
   manifest `[src: .../app/src/main/AndroidManifest.xml:216-221]`. This defeats the attack whenever
   the app is not force-stopped.
2. **Record, don't hide.** Every anomaly is appended to the audit table and shown in parent mode
   (story 36). The parent can see "clock moved +31 h, 2 reboots".
3. **Optional, API 33+, `SystemClock.currentNetworkTimeClock()`**: "cannot be adjusted by the
   user" `[doc: SystemClock]`. Use it only as a *directional* witness — its docs also warn that
   "the accuracy of the returned times cannot be guaranteed" and that consecutive calls "could
   return times that are out of order" — so: if it is available and disagrees with the wall clock
   by more than an hour, do not accept a cycle reset. If it throws (`DateTimeException` when no
   network time is available), carry on with the wall clock. minSdk is 26, so this is a runtime
   check with a quiet fallback.
4. **Do not over-engineer.** A "suspicion budget" that freezes cycles on audit entries was
   considered and rejected: it converts a rare, visible, one-cycle hole into a frequent
   false-positive lockout for honest families whose clocks sync.

What I will not write: "the budget cannot be bypassed". What is true: **within a normal boot the
budget cannot be moved in the child's favour by any clock action; across a reboot it can be moved
by one cycle, once, and it leaves a record.**

---

## 5. Where the check runs, and where the stop happens

### 5.1 One authority

```
PlaybackService : MediaSessionService (foregroundServiceType="mediaPlayback")
  ├─ ExoPlayer          ← the only instance in the app
  ├─ MediaSession       ← the notification/Assistant/headset all control *this* player
  └─ BudgetKeeper       ← the only writer of the ledger
        ├─ gate(decide)  before playback / before every resume
        ├─ recorder      on isPlaying edges (+ 15 s flush)
        └─ 1 s ticker    → stop when exhausted / outside window; UI remaining
```

The Activity binds a `MediaController`; it never builds a player. Downloads are fetched by
`DownloadService` (`dataSync`), which never plays. `MediaSessionService` requires
`FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK` and `foregroundServiceType="mediaPlayback"`
`[doc: .../media3/session/background-playback]`.

The counter-example to avoid is in the reference corpus: LibreTube has *two* player services,
`OnlinePlayerService` and `OfflinePlayerService`
`[src: references/libretube/app/src/main/java/com/github/libretube/services/OnlinePlayerService.kt:58, OfflinePlayerService.kt:46]`,
with an `isOfflinePlayer` flag threaded through the session
`[src: .../services/AbstractPlayerService.kt:358]`. Two players means two accounting paths — exactly
the divergence ticket 10 asks us to prevent (§6).

### 5.2 Three enforcement points, one implementation

1. **Before playback** (already ADR-0001's shape): `GatedContentSource.streams()` asks the engine;
   no allowed decision ⇒ no playable URL is ever produced
   (`gate/src/main/kotlin/dev/eytb/gate/GatedContentSource.kt`). This is the *content* gate.
2. **Before every resume**: `onIsPlayingChanged(true)` is the last point where playback can be
   reversed before anything is billed (and, in practice, before a frame is drawn: the callback runs
   on the app looper ahead of the renderer). Re-check the same decision; if denied,
   `player.pause(); player.playWhenReady = false` in the same callback and publish the reason.
   This covers the notification play button, Bluetooth, Assistant and a `MediaController` from
   another app — they all reach this player. (`onPlayerCommandRequest` would be the "proper" hook,
   but it is deprecated in favour of `setAvailableCommands`
   `[doc: developer.android.com/reference/androidx/media3/session/MediaSession.Callback]`; removing
   `COMMAND_PLAY_PAUSE` when the budget is exhausted is a nice hardening but not the guarantee,
   because commands can be re-added by a stale controller. `(unverified)` for the exact Media3
   version we pin — the listener re-check works regardless.)
3. **Mid-playback**: the service's 1 s ticker re-evaluates. On `BUDGET_EXHAUSTED` or
   `OUTSIDE_SCHEDULE`: `pause()`, `playWhenReady = false`, show the message with "when it comes
   back" (stories 22/23). Same call path as (2), so there is one stop routine.

The stop must also survive the UI: it lives in the service, so closing the Activity cannot disable
it. Conversely, the UI showing "5 minutes left" is a *read* of the same value, never a copy.

### 5.3 The race, and how to make it impossible

The current `PolicyEngine` has a *read* (`decide` → `Allowed(remaining)`) and a *write*
(`recordWatch`). Two callers can both read "1 minute left" and both start. The fix is not a lock
around `decide`; it is to remove the shape that allows it:

- **One player** ⇒ one playback. Enforced by the service owning the only `ExoPlayer.Builder`
  call site; an architecture test can assert it.
- **One writer** ⇒ the ledger is mutated only inside `BudgetKeeper`, on the service's looper
  (a single-threaded actor; a `Mutex` if it must be a coroutine).
- **Reserve, don't read**: replace `decide` + `recordWatch` at playback start with a single
  `beginWatch(at)` that either returns `Allowed` *and* opens a session, or `Denied`. A second
  `beginWatch` while a session is open is `Denied(PLAYBACK_ALREADY_ACTIVE)` — a new reason, and a
  test.
- **Flush is idempotent**: intervals carry a stable id derived from `(sessionId, fromMs)`; a
  retried transaction cannot double-bill.

With those four, "two playbacks both think a minute remains" cannot be expressed: at most one
session is open, and its open interval is the only source of consumption.

### 5.4 Stop latency, and the overshoot

- While playing, ExoPlayer holds a wake lock (`setWakeMode`, as LibreTube does
  `[src: references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:419]`),
  so the ticker runs; typical overshoot ≈ 1 s.
- Under aggressive OEM background restriction the ticker can be delayed by seconds to a minute.
  The *ledger* is unaffected (edges), only the stop is late, and the late minutes are billed. That
  is the right direction: the child is stopped late, not under-charged.
- A cheap extra guard: at the *start* of each tick, if `remaining < tick interval`, start a
  `Handler.postDelayed` at exactly `remaining` (one-shot) so the stop lands on the boundary.
- When paused, no ticker runs; the next `beginWatch` re-checks. No wasted wakeups between windows.

---

## 6. Downloads

Ticket 10 requires that watching a downloaded video consumes the same budget
(`.scratch/eytb-v1/issues/10-indirme-iptali-butce.md`), and ADR-0001 already makes the download
pass the content gate ("İndirme bir yetki değildir").

It does, and not by sharing an abstraction: **by sharing the object.** A downloaded video is
played by the same `ExoPlayer` in the same service, from a `CacheDataSource`/local `MediaSource`
instead of a network `DataSource`; `isPlaying` semantics, edges and R1 are byte-for-byte identical.
The gate is consulted first (channel may have been removed), then the budget. Nothing in the
accounting path knows or cares where the bytes came from — that is the point: ticket 10's
requirement is satisfied structurally, and `source = 'download'` is only a label on the interval
row, for the parent's history.

Cases where it could diverge, and the mitigation:

| Divergence | Why it happens | Mitigation |
|---|---|---|
| **A second player for offline playback** | The LibreTube shape: an online service and an offline service `[src: .../OfflinePlayerService.kt:46]`. Offline gets its own listener and its own ledger write, or none | One service, one player; architecture test |
| **A preview player in feed/shorts** | `ExoPlayer` built in a Compose screen; no edges recorded | Previews are v1-out-of-scope; if added they must reuse the service player or be silent `MediaItem`s |
| **Playback in another process** | `android:process` on a service; in-memory ledger diverges | Do not split processes; if it ever happens, the ledger must move behind a `ContentProvider`/`AIDL` — record this as an ADR before doing it |
| **Offline + no network + ledger unavailable** (DB open fails, clock unreadable) | The only path ticket 10 names explicitly | Fail-closed: `Denied(LEDGER_UNAVAILABLE)`; no playback at all. Offline is not a reason to forgive a budget |
| **Download finished, then the channel is removed** | Ticket 10's first checkbox | Gate already covers it: `streams()` is called for the local file too, and the video never gets a playable source. The download is hidden/marked revoked in the list |
| **Watching while the download is still in progress** | Media3 can play from the cache while downloading | Same player, same path — no divergence. Worth one manual test |

---

## 7. eytb için öneri

### 7.1 Karar

**Muhasebe oynatıcının kenarlarında, kalıcılık tek bir Room işleminde, saat ise tek bir kalıcı
çıpada yaşar.** Üçü ayrı yerde durursa hiçbiri diğerine güvenemez: çocuk uygulamayı öldürdüğünde
defter ile saat farklı anları gösterir, ya dakikalar affedilir ya da saatler uydurulur.

Somut şekil:

- **Kim yazar:** yalnızca `PlaybackService` (uygulamada tek `ExoPlayer`, tek defter yazıcısı).
  `:policy` saf kalır; Android tarafı ona `ClockAnchor` ve `CycleState` verir, geri alır.
- **Ne zaman yazar:** her `isPlaying` kenarında, oynatma sürerken 15 saniyede bir (heartbeat), her
  döngü devrinde, her saat anomalisinde. Tick her saniye *çalışır* ama *yazmaz*.
- **Ne yazar:** bir aralık satırı `[from, to)` (güvenilir anlar, ms), döngü sayacı, saat çıpası ve
  "oturum açık" işareti — hepsi tek transaction'da. Aralık, döngü sınırını geçiyorsa ikiye bölünür.
- **Ölüm:** süreç ölürse en fazla bir flush (≤15 s) kaybolur; aynı boot içinde yeniden başlarsa
  açık oturumun kuyruğu `min(now − anchor, 15 s)` olarak *yazılır* (fazla yazmak, eksik yazmaktan
  iyidir). Boot değiştiyse kuyruk yazılmaz: kapalı cihaz izleme sayılmaz.
- **Saat:** `SystemClock.elapsedRealtime()` + `Settings.Global.BOOT_COUNT` + kalıcı
  `(trustedMs, elapsedMs, bootCount, wallOffsetMs)`. Boot içinde duvar saati hiç okunmaz; yalnızca
  boot köprüsünde okunur ve asla geri gitmez.
- **Saat dilimi:** program penceresi, ebeveynin kaydettiği `policyZoneId` ile yorumlanır; cihazın
  saat dilimi değişikliği ne bütçeyi ne pencereyi oynatır. Seyahat için ebeveyn modunda tek bir
  "şu anki dilimi kullan" düğmesi vardır ve o da sayacı ileri taşır, sıfırlamaz.
- **Durdurma:** oynatma servisinin içinde, `Player.Listener` + 1 s'lik ticker. Duraklatma yolu tek:
  `pause()` + `playWhenReady = false` + gerekçeli mesaj. Bildirimden, kulaklıktan veya Assistant'tan
  gelen "çal" isteği aynı `onIsPlayingChanged(true)` kapısından geçer; bütçe yoksa aynı mesaj
  döngüsünde geri duraklatılır.

### 7.2 Akış (prose)

1. `MainActivity` bir `MediaController` bağlar; video seçildiğinde `setMediaItem` + `play()`.
2. `PlaybackService` medya öğesini kurmadan **önce** **içerik kapısı** çalışır (kanal allowlist;
   ADR-0001). Kapı, `streams()` üzerinden oynatılabilir adresi üretir; karar yoksa adres hiç
   oluşmaz, dolayısıyla oynatılacak bir kaynak da yoktur.
3. Aynı yerde `BudgetKeeper.beginWatch()`: döngü belirlenir, kalan hesaplanır, oturum açılır.
   Ret gerekçeleri `DenyReason`'a eklenir (§9).
4. Oynatma başlar; `onIsPlayingChanged(true)` açık aralığı açar. 15 s'de bir flush; her flush'ta
   çıpa da yazılır.
5. Ticker her saniye `remaining`'i yeniden hesaplar: bütçe bitti ya da pencere kapandı ⇒ durdur;
   `remaining` UI'a akar (story 21).
6. Duraklatma/zil sesi/arka plan: `isPlaying` false ⇒ aralık kapanır, yazılır. Arka planda ses
   çalıyorsa `isPlaying` true kalır ⇒ yazılmaya devam eder (story 18).
7. Süreç ölürse: sonraki açılışta çıpa okunur, aynı boot ise kuyruk yazılır, döngü yeniden
   çözümlenir; boot değiştiyse köprü kurulur (§3.2).
8. Ebeveyn modu yalnızca *okur* (kalan bütçe, kullanım geçmişi, saat anomalileri) ve *yapılandırır*
   (bütçe, pencere, saat dilimi). Defteri doğrudan düzenleyen bir yol yoktur.

### 7.3 Şema taslağı (Room)

```sql
-- tek satır; hem saatin çıpası hem içinde bulunulan döngü
CREATE TABLE policy_state (
  id                INTEGER PRIMARY KEY CHECK (id = 1),
  schema_version    INTEGER NOT NULL,
  trusted_ms        INTEGER NOT NULL,   -- güvenilir an (epoch ms)
  elapsed_ms        INTEGER NOT NULL,   -- o andaki SystemClock.elapsedRealtime()
  boot_count        INTEGER NOT NULL,   -- Settings.Global.BOOT_COUNT; okunamazsa -1
  wall_offset_ms    INTEGER NOT NULL,   -- wallMs - trustedMs
  policy_zone_id    TEXT    NOT NULL,   -- ör. 'Europe/Istanbul' (sabitlenmiş)
  cycle_key         TEXT    NOT NULL,   -- ör. '2026-12-14#0'  (yerel gün + pencere sırası)
  cycle_opened_ms   INTEGER NOT NULL,   -- o pencerenin güvenilir açılış anı
  cycle_used_ms     INTEGER NOT NULL,   -- bu döngüde tüketilen
  open_session_id   TEXT,               -- null değilse: oturum açık
  open_since_ms     INTEGER,            -- oturumun güvenilir başlangıcı
  open_since_elapsed_ms INTEGER           -- kurtarma için monotonik karşılığı
);

-- ekleme-only; döngü sınırında bölünmüş aralıklar
CREATE TABLE usage_interval (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  session_id   TEXT    NOT NULL,
  cycle_key    TEXT    NOT NULL,
  from_ms      INTEGER NOT NULL,        -- [from, to), güvenilir anlar
  to_ms        INTEGER NOT NULL,
  source       TEXT    NOT NULL,        -- 'online' | 'download' | 'audio'
  video_id     TEXT,
  channel_id   TEXT
);
CREATE INDEX usage_by_cycle ON usage_interval(cycle_key);

-- denetim kaydı (story 36); asla silinmez, en eskiler budanır
CREATE TABLE clock_anomaly (
  id      INTEGER PRIMARY KEY AUTOINCREMENT,
  at_ms   INTEGER NOT NULL,
  kind    TEXT    NOT NULL,             -- 'forward' | 'backward' | 'boot_bridge' | 'long_session'
  by_ms   INTEGER NOT NULL,
  detail  TEXT
);
```

Yazma kuralı: `policy_state` + o flush'a ait `usage_interval` satır(lar)ı **tek transaction**.
Okuma kuralı: `cycle_used_ms` yalnızca hızlı yol; açılışta `SUM(usage_interval)` ile
karşılaştırılır ve tutmuyorsa büyük olan kabul edilir (fail-closed).

Yapılandırma (bütçe dakikası, pencereler, `policy_zone_id`) ayrı bir tabloda/DataStore'da
durabilir: yazılma sıklığı düşük, sorgu ihtiyacı yok.

---

## 8. Open questions

1. **Cycle semantics for a schedule with two windows a day.** `Schedule.currentCycleStart()`
   returns the *most recent* opening, so a 09:00–12:00 + 14:00–18:00 day gets **two** budget
   resets. Is that what a parent means by "günlük bütçe"? (DetoxDroid avoids this by defining the
   window as the whole active stretch, `[src: .../rules/BudgetWindow.kt:27-41]`.) If not, the cycle
   must anchor to the *first* opening of the day, and `currentCycleStart` needs a sibling.
2. **`FLUSH_INTERVAL` = 15 s.** It trades write rate against worst-case loss. 10 s or 30 s are both
   defensible; pick with a measurement on the reference device.
3. **`MAX_SESSION` = 4 h.** Inherited from DetoxDroid's clamp. If a parent configures a 5-hour
   budget, a single 4-hour interval is still implausible; keep the clamp and log it.
4. **Zone pinning vs travel.** Recommended: pinned by default, re-pin in parent mode. The
   alternative (auto-follow the device zone only while parent mode is unlocked) was rejected as
   too subtle to explain.
5. **Speed > 1×.** Out of scope in v1. If it ships, decide wall-vs-content in the glossary first.
6. **Do we want a "5 minutes left" notification** (story 21) plus the in-player banner, or only
   the banner? Affects `POST_NOTIFICATIONS` and the ticker's UI coupling.
7. **What the child is told after a stop** when the stop was caused by `OUTSIDE_SCHEDULE` while
   they were playing: exact next opening time must come from the *pinned* zone, not the device's.

---

## 9. What the current `:policy` code needs added

This is the implementable list. Ordered by "what breaks first without it".

1. **Millisecond accounting.** `Minutes` is the wrong unit for a counter that is fed every 15 s:
   `recordWatch(watched: Minutes)` cannot express 15 s without either truncating to zero forever
   (budget never falls — a total bypass) or rounding up (a 40-minute budget eaten in 40 ticks of
   59 s). Add `typealias Millis = Long` (or `Duration`) inside policy; keep `Minutes` for
   configuration and UI only; `PolicyDecision.Allowed(remaining)` becomes ms; round only for display.
   *Test:* `butce saniye cozunurlugunde tukenir`.
2. **A persisted trusted anchor instead of `wallNow()` at construction.** `TrustedClock` needs
   `TrustedClock(anchor: ClockAnchor, zone, wallNow, monotonicNow)` where
   `ClockAnchor(trustedMs, elapsedMs, bootCount, wallOffsetMs)`, plus `snapshot(): ClockAnchor`.
   Swap `System.nanoTime()` for `SystemClock.elapsedRealtime()` in `system()` — the current source
   "does not account for elapsed time during deep sleep"
   `[doc: developer.android.com/reference/java/lang/System#nanoTime()]`.
   *Test:* `derin uyku guvenilir saati geri birakmaz`.
3. **Never rewind across a reboot, and make the bridge explicit.** The constructor currently has
   no notion of a boot; add the `bootCount`/`elapsed`-went-backwards branch and `max(trusted, wall −
   offset)`. *Test:* `yeniden baslatma butceyi geri vermez`; `boot koprusu saati geri almaz`.
4. **An explicit `CycleId` and a monotonicity guard.** Replace `Instant` map keys derived ad hoc
   from local time (`cycleStart.atZone(clock.zone).toInstant()` appears twice) with a
   `CycleId(localDate, windowIndex)` + `openedAt: Instant`, and a rule: *a new cycle only if its
   opening is strictly after the stored one; otherwise keep the stored cycle.* Without this, a
   timezone change is a free budget (§3.4). *Test:* `saat dilimi degisikligi yeni dongu acmaz`.
5. **Zone injected, not owned.** `TrustedClock(zone = ...)` is a `val`, so a zone change is
   invisible to a live process; and `Tick.local` silently uses the stale zone. Either take a
   `() -> ZoneId` (pinned policy zone) or drop `Tick.local` and let the engine localise with an
   explicitly passed zone. *Test:* `yerel saat dilimi degisikligi pencereyi kaydirmaz`.
6. **Split intervals at cycle boundaries.** `recordWatch(watched, at)` writes the whole amount to
   one cycle. It must split at any opening it crosses and return per-cycle amounts.
   *Test:* `dongu sinirini gecen izleme ikiye bolunur`.
7. **One open session, atomically.** Replace the read (`decide`) + write (`recordWatch`) at
   playback start with `beginWatch(at): StartResult` and `endWatch(at)`; a second `beginWatch`
   is `Denied(PLAYBACK_ALREADY_ACTIVE)`; `endWatch` accepts intervals below `MIN_BILLABLE` and
   above `MAX_SESSION` and reports them as anomalies rather than consumption.
   *Test:* `ayni anda iki oynatma butceyi iki kez tuketemez`; `yarim saniyelik oynatma faturaya
   yazilmaz`; `dort saatten uzun oturum tuketim sayilmaz`.
8. **Stop swallowing unreachable states.** `recordWatch` returns `Minutes.ZERO` when there is no
   cycle (`?: return Minutes.ZERO`) — usage disappears silently. Return a result
   (`Recorded` / `Dropped(reason)`) and let the caller fail closed (pause + log).
   *Test:* `program penceresi yokken tuketim sessizce dusmez`.
9. **`decide` must not move the clock.** `PolicyEngine.decide` calls `clock.tick()`, which mutates
   `trusted`/`lastWall`/`lastMonotonic` — and `GatedContentSource` calls `decideChannel` once per
   feed row, so list rendering ticks the clock hundreds of times. It also contradicts the class
   doc ("yan etkisi yok"). Split: `tick()` produces a `Tick`, `decide(at: Tick)` consumes one.
   *Test:* `karar vermek saati ilerletmez`.
10. **New `DenyReason`s:** `PLAYBACK_ALREADY_ACTIVE`, `LEDGER_UNAVAILABLE`, `CLOCK_ANOMALY`
    (if the parent chooses freezing over auditing). Each must carry a message the child can
    understand (stories 22/23). *Test:* `defter okunamazsa oynatma reddedilir`.
11. **An anomaly sink.** `ClockAnomaly` is produced and dropped (`Tick.suspicious` is nobody's
    input except tests). Give the app layer a callback/port so `ForwardJump`, `BackwardJump`,
    boot bridges and clamped sessions land in `clock_anomaly` and in parent mode (story 36).
    *Test:* `saat sicramasi denetim kaydina yazilir`.
12. **Locale-proof formatting.** `TimeOfDay.toString()` uses `"%02d:%02d".format(...)`, i.e. the
    default locale. Use `Locale.ROOT`. Cosmetic today; a data-integrity bug the moment a
    formatted time is persisted or compared.
    *Test:* `saat bicimi yerel ayardan bagimsizdir`.

---

## Sources

Primary, fetched 2026-12-12:

- `developer.android.com/reference/android/os/SystemClock` — `elapsedRealtime()` "includes time
  spent in sleep", "guaranteed to be monotonic", "recommend basis for general purpose interval
  timing"; `uptimeMillis()` "not counting time spent in deep sleep";
  `currentNetworkTimeClock()` (API 33) "cannot be adjusted by the user", accuracy not guaranteed.
- `developer.android.com/reference/java/lang/System#nanoTime()` — "does not account for elapsed
  time during deep sleep".
- `developer.android.com/reference/androidx/media3/common/Player` — `isPlaying()` "whether the
  player is playing, i.e. `getCurrentPosition` is advancing"; `getCurrentPosition` /
  `getContentPosition`; `DISCONTINUITY_REASON_SEEK`, `DISCONTINUITY_REASON_SEEK_ADJUSTMENT`.
- `developer.android.com/reference/androidx/media3/common/Player.Listener` — `onIsPlayingChanged`,
  `onPositionDiscontinuity(PositionInfo, PositionInfo, reason)`, `onEvents` ("will also be called
  to report this event along with other events that happen in the same Looper message queue
  iteration").
- `developer.android.com/reference/androidx/media3/common/Player.PositionInfo` —
  `positionMs`/`contentPositionMs`.
- `developer.android.com/media/media3/session/background-playback` — `MediaSessionService`
  lifecycle; "By default, the service is left running if playback is ongoing and is stopped
  otherwise"; `FOREGROUND_SERVICE_MEDIA_PLAYBACK`.
- `developer.android.com/reference/androidx/media3/session/MediaSession.Callback` —
  `onPlayerCommandRequest` deprecated in favour of `setAvailableCommands`; `onPlaybackResumption`.
- `developer.android.com/reference/androidx/media3/exoplayer/offline/DownloadManager` —
  `@UnstableApi`, "Normally a download manager should be accessed via a `DownloadService`".
- `developer.android.com/topic/libraries/architecture/datastore` — "ideal for small datasets and
  does not support partial updates or referential integrity"; `updateData` is one atomic
  read-write-modify; single- vs multi-process constraint.
- `developer.android.com/reference/androidx/room/RoomDatabase.JournalMode` — `AUTOMATIC` ⇒
  `WRITE_AHEAD_LOGGING` on modern devices.
- `developer.android.com/reference/android/provider/Settings.Global#BOOT_COUNT` — "Boot count
  since the device starts running API level 24".
- `developer.android.com/reference/android/content/Intent` — `ACTION_TIME_CHANGED`
  (`android.intent.action.TIME_SET`), `ACTION_TIMEZONE_CHANGED`,
  `ACTION_TIMEZONE_OFFSET_CHANGED`, `ACTION_TIME_TICK` (runtime-registration only),
  `ACTION_PACKAGE_UNSTOPPED` ("a package in the stopped state cannot self-start for any reason").
- `sqlite.org/wal.html` §2.3 — WAL writes are sequential and need no disk sync unless
  `PRAGMA synchronous = FULL`; writers sync on every commit under `FULL`.

Read in `references/` (design only; DetoxDroid is GPL-3.0-**only**, so nothing is copied):

- `references/detoxdroid/app/src/main/java/com/flx_apps/digitaldetox/util/TrustedClock.kt:11-20`
  (the clock-cheat contract), `:32-43` (persisted anchor + wall offset in DataStore), `:47-50`
  (`now()` follows `elapsedRealtime` within a boot), `:56-70` (`sync()` bridge: `max(wall −
  offset, anchor)`), `:73` (boot detection by boot count **and** elapsed going backwards).
- `references/detoxdroid/app/src/main/java/com/flx_apps/digitaldetox/rules/BudgetWindow.kt:9-14`
  (the budget window is the schedule's active stretch, not the calendar day), `:27-41` (how the
  stretch is found, including rules that span midnight).
- `references/detoxdroid/app/src/main/java/com/flx_apps/digitaldetox/system_integration/ClockChangedReceiver.kt:8-15`
  (a `TIME_SET` receiver that re-syncs; comment: it runs "before the date settings can be
  reached"), manifest at `app/src/main/AndroidManifest.xml:56-58, 205-221`.
- `references/detoxdroid/app/src/main/java/com/flx_apps/digitaldetox/util/ForegroundTimeRecorder.kt:22-26`
  (`elapsedRealtime` as the session clock), `:31-36` (4 h clamp: "crediting it would quietly
  invent hours"), `:67-76` (close-and-merge), `:83-99` (snapshot including the running session),
  `:101-116` (`restore` merges persisted values *additively*, once per day), `:148-158` (a session
  open across midnight is counted for the new day from that moment, "the conservative side to err
  on").
- `references/screen-time-fisch/app/src/main/kotlin/de/markusfisch/android/screentime/database/Database.kt:193-196`
  (`screen_events(_id, _from, _duration)`; Unlicense, the minimal honest ledger).
- `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:81-88`
  (`onIsPlayingChanged` used to start/stop a position timer), `:358` (`isOfflinePlayer` threaded
  through the session), `:419` (`setWakeMode`), plus `OnlinePlayerService.kt:58` /
  `OfflinePlayerService.kt:46` — the two-player shape this report argues against.

## Doğrulama notları

1. **En zayıf iddia:** "force-stop edilmiş uygulama broadcast almaz" cümlesi `ACTION_PACKAGE_UNSTOPPED`
   dokümanına dayanıyor ("cannot self-start for any reason unless there's an explicit request to
   start a component"); boot/time-change alıcılarının bu durumda da sessiz kaldığını ayrıca
   doğrulamadım `(unverified)`. Doğruysa §4.1'deki tek döngülük açık gerçek; yanlışsa açık kapanır.
2. **Ölçülmedi:** Room'un 15 s'de bir tek transaction yazmasının gerçek maliyeti (fsync dahil) ve
   `elapsedRealtime` tabanlı kenar ölçümünün pil etkisi. Referans cihazda ölçülmeden
   `FLUSH_INTERVAL` düşürülmemeli.
3. **Sürüm bağımlı:** `setAvailableCommands` ile `COMMAND_PLAY_PAUSE`'u kaldırmanın pinlenen Media3
   sürümünde controller'lar üzerinde nasıl davrandığını doğrulamadım; bu yüzden garanti olarak
   `onIsPlayingChanged` yeniden kontrolü öneriliyor.
4. **Bağımsızlık:** DetoxDroid'in `TrustedClock` yorumu ve F-Droid lisans alanı aynı yazara ait;
   "GPL-3.0-only" sonucu LICENSE metni + F-Droid alanı + README birlikte okunarak verildi
   (`parental-control-oss.md` §7 ile aynı yöntem).
5. **En olası hata:** `Schedule.currentCycleStart`'ın "en son açılış" semantiğini (günde iki
   pencerede iki bütçe) sessizce doğru kabul etmek. §8.1 bunu açık soru olarak bırakıyor; cevap
   "hayır" ise 4. ve 6. maddeler buna göre yeniden yazılmalı.
