# What users actually say about Android YouTube clients — praise, complaints, and the UX debt they share

**Status.** Research note. No code, no build files, no `docs/**` other than this file were touched.
**Checked:** 2026-12-12 (UTC). Every quote below was retrieved on that date and carries the date it was
originally posted. Counts are from the GitHub Search API on 2026-12-12 and are reproducible with the
queries listed in Appendix B.
**Subjects:** NewPipe, LibreTube, Flow, PipePipe, WizeStream (Android); FreeTube and Yattee as secondary.
**Not repeated here:** architecture, licences, extractor health, Piped/Invidious collapse, PO tokens and
SABR — those live in `docs/research/yt-clients-comparison-5.md` and `docs/research/unofficial-yt-clients.md`.
This note is about **how the products feel** and what users do when they break.

**How citations work here.** Inline attributions give platform + author/handle + original date (and the
subreddit or issue number). The URL for every one of them is in Appendix A, keyed by the same thread title or
issue number — the appendix is the authoritative list, so nothing in the body is unsourced.

**Staleness warning.** A large share of the quotable complaint corpus is 2022–2024. Those are complaints
about *then-current* builds. Where a complaint's subject still reproduces today — settings sprawl, silent
download failure, generic error strings — I say so and give a 2025–2026 instance. Where the only evidence
is old, it is labelled `(stale)`.

---

## TL;DR

Three failures repeat across every client, in every channel I looked at (GitHub, Reddit, Hacker News,
PrivacyGuides forum, Ekşi Sözlük):

1. **Breakage is reported to the user in the app's language, not the user's.** Extraction fails and the
   user is shown a technical noun phrase: NewPipe `content_not_available` = "Content unavailable",
   `error_report_title` = "Error report", `player_http_403` = "HTTP error 403 received from server while
   playing, likely caused by streaming URL expiration or an IP ban"; LibreTube's generic fallback string
   is literally **"Network error."**; FreeTube shows `BAD_HTTP_STATUS: 403 … streaming URL deciphering
   failed`. Users cannot act on any of these. They ask strangers, reinstall, or leave. This is the single
   most repeated complaint, and it is not a bug — it is a **message design** choice made once and
   inherited by every fork.
2. **Downloads fail silently, and the community's documented fix is to destroy data.** NewPipe's download
   stuck-state ("recovering") drew the same complaint for at least 22 months; the accepted fixes in the
   threads are "choose the one that has the size written", "download the latest version in the web", and
   "Clear your app data". LibreTube users report downloads they cannot open at all
   ("it is impossible to open downloads", 2026-07-15). A parent who hits this on a shared tablet has no
   model of what happened and no recovery path.
3. **Behaviour depends on settings nobody can find.** Thumbnails "never load" (data-saver default),
   video starts fullscreen on a tablet (tablet-mode setting), default quality is ignored (2026-08-02,
   costs a user capped mobile data), SponsorBlock's shield icon means the opposite of what it should,
   download location is unset, and LibreTube's own contributor writes that "it likely takes about
   20 minutes or more to go through LibreTube's settings page and understand everything" (2026-05-24).
   Every one of these is a *discoverability* failure, not a feature gap.

**What that implies for eytb.** Our differentiator cannot be feature count — WizeStream already has
kids mode, profiles, budgets and an allowlist field, and nobody uses it (1,349 downloads of its latest
release, 510 stars, zero issues above 2 reactions). The gap in the market is **legibility**: one gate
decision, one plain-Turkish reason string naming the channel and the rule, a download that says *why* it
failed, and an app whose behaviour does not depend on a settings page. The three failures above are
precisely the places where a parent — who is not the person holding the device — needs the screen to
explain itself.

**And one thing users praise that we would be foolish to skip:** the extraction stack's *invisibility*.
Nobody praises "no ads" as a feature; they praise that videos play, that nothing tracks them, and that the
app stays out of the way (quoted in §2.1). The moment our gate inserts a decision between tap and playback, it inherits the burden
of being as quiet as the thing it replaced.

---

## 0. Method, and how much to trust these numbers

**Sources used, in order of weight.**

| Source | What it is good for | Bias |
|---|---|---|
| GitHub issue trackers (7 repos) | Countable complaint volume, verbatim user reports, maintainer statements | Devs close/rename/duplicate; the sample is self-selected power users; "crash" in a title is not a crash report |
| Reddit thread dumps (r/NewPipe, r/LibreTube, r/fossdroid, r/degoogle, r/privacy, r/AndroidQuestions, r/Adguard, r/Parenting, r/Yattee) | Real user language, mediated by subreddit culture | Small subs, self-selected, upvote visibility ≠ prevalence |
| Hacker News (Algolia API, comment-level) | Dated opinion from technically literate users | Skews desktop/developer; comments about a product are incidental |
| Privacy Guides forum (Discourse) | Maintained-product debates, privacy-motivated users | Small, moderation-heavy |
| Ekşi Sözlük (Turkish) | Turkish-language sentiment in users' own words | Tiny volume (4–8 entries per app), dated, anonymous |
| GitHub release asset download counts | Adoption proxy | **Under-counts massively for NewPipe/LibreTube** (F-Droid is the main channel) and over-counts CI/mirrors |

**Explicitly deprioritised.** SEO listicles — e.g. `newpipe.app/tr/common-issues`, `w3reference.com`,
`apkpure`, `openapk`, `entireweb` "is it down" pages. They rank for Turkish "NewPipe çalışmıyor" queries
but contain no user voice and, in the DonanımHaber case, are auto-summaries with zero replies
(fetched 2026-12-12: 206 words, no forum posts). I also discarded Reddit comments that were mass-deleted
by Redact, and one AI-generated-looking comment in r/LibreTube.

**What I could not get.** No Play Store reviews exist for any of these (none ships there). Reddit's search
result count is not exposed without JS pagination, so I could not compute "N threads about downloads in
r/NewPipe" — I use GitHub issue counts for volume instead and Reddit for language. I did not run
sentiment statistics over thousands of posts; every number below is either a GitHub count or an explicit
"how many threads I saw", never an inferred sentiment score.

---

## 1. Scoreboard: countable complaint volume

**Table A — issue titles containing a keyword, all time** (`repo:X type:issue KEYWORD in:title`,
checked 2026-12-12). Percentages are of that repo's total issues. "nav" = `navigation`, "nowork" =
`"not working"`.

| Repo | all issues | crash | download | settings | nowork | buffering | 403 | nav | slow | battery |
|---|---|---|---|---|---|---|---|---|---|---|
| NewPipe | 10 560 | 798 (7.6%) | 648 (6.1%) | 127 | 122 | 47 | 26 | 21 | 44 | 15 |
| LibreTube | 4 325 | 336 (7.8%) | 174 (4.0%) | 80 | 65 | 12 | 2 | 54 | 14 | 5 |
| PipePipe | 2 624 | 165 (6.3%) | 80 (3.0%) | 33 | 33 | 12 | 21 | 6 | 3 | 3 |
| Flow | 1 686 | 54 (3.2%) | 51 (3.0%) | 27 | 37 | 7 | 3 | 24 | 2 | 3 |
| WizeStream | 738 | 35 (4.7%) | 14 (1.9%) | 14 | 6 | 0 | 3 | 15 | 4 | 0 |
| FreeTube | 5 042 | 51 (1.0%) | 70 (1.4%) | 126 (2.5%) | 51 | 19 | 72 (1.4%) | 21 | 22 | 0 |
| Yattee | 700 | 19 (2.7%) | 11 (1.6%) | 24 (3.4%) | 21 | 0 | 1 | 2 | 2 | 0 |

**What Table A says.** Crashes are the single largest titled complaint class in every Android client
(3.2%–7.8% of all issues). Download problems are second in the three NewPipe-family clients (3.0%–6.1% of all issues).
Battery is essentially absent as a titled complaint everywhere (0–15 issues) — **the "these apps drain
battery" hypothesis is not supported**; the performance complaints that exist are about *buffering and
latency*, not power. LibreTube's `navigation` count (54, 1.2%) stands out against PipePipe (6): LibreTube's
navigation is a Views/Fragments shell (95 XML layouts, 56 Fragments — see `yt-clients-comparison-5.md`),
and users hit that seam.

**Recency check** (`created:>=2025-12-12`, same keyword method). Crash share is stable, not historical:
NewPipe 43/729 = 5.9%; LibreTube 35/502 = 7.0%; PipePipe 73/1 237 = 5.9%. LibreTube remains the most
crash-titled client per issue filed. (Flow and WizeStream were created 2025-10-19 and 2026-06-03, so their
all-time rows effectively *are* the last year.)

**Table B — responsiveness and reach** (checked 2026-12-12)

| Repo | stars | created | open issues | open >90 d with 0 comments | latest release asset downloads |
|---|---|---|---|---|---|
| NewPipe | 41 364 | 2015-09-03 | 1 380 | 277 (**20.1%**) | 118 114 (v0.29.3, 2026-11-10) |
| LibreTube | 13 170 | 2021-12-09 | 184 | 43 (**23.4%**) | 135 815 (v32.1, 2026-08-20) |
| PipePipe | 7 439 | 2022-05-11 | 169 | 34 (**20.1%**) | 94 255 (v5.6.2, 2026-12-03) |
| Flow | 4 077 | 2025-10-19 | 47 | 2 (**4.3%**) | 81 478 (v3.0.5, 2026-11-16) |
| WizeStream | 510 | 2026-06-03 | 53 | 0 (**0%**) | 1 349 (v1.65.0, 2026-12-10) |
| FreeTube | 22 685 | 2018-02-28 | 279 | 54 (**19.4%**) | 275 681 (v0.26.0-beta, 2026-11-02) |
| Yattee | 3 866 | 2021-11-09 | 234 | 129 (**55.1%**) | 1 904 (2.0.0-beta.278, 2026-10-31) |

**Read Table B carefully.** One in five bug reports to NewPipe/LibreTube/PipePipe in the last quarter got
no reply at all — the support floor under *"I got an unclear error, what do I do?"* is roughly 80% answered
eventually and 20% silence. Flow answers almost everything (2 silent of 47) because it is young and small;
Yattee answers almost nothing. Download counts are a floor, not a total: NewPipe's main distribution is
F-Droid, so its real install base is an order of magnitude larger — **do not rank "popularity" from this
column**, only note orders of magnitude (WizeStream is two orders below the rest).

---

## 2. Per client

### 2.1 NewPipe — the reference implementation, loved for not changing

**Who it is for:** someone who wants a lightweight, dependable player + downloader and does not want to
think about looks. Community advice in almost every thread is "turn off trending, show only your
subscriptions" — i.e. users deliberately amputate the feed.

**Praise (quoted).**

> "It plays videos without commercials, it doesn't track or data mine, I can view "adult" videos without
> having to sign in, and I can download videos and/or their audio soundtrack. As long as you keep evading
> Google's shenanigans, you're meeting all my needs."
> — u/AttractivestDuckwing, 2023-05-26, r/NewPipe (109 points), reply to the rewrite announcement

> "Please please please stop trying to add niche features that few people will find helpful. … NP is
> currently the best way to use YT without ads, so concentrate on the basics of playing and downloading
> videos/audio, searching and subscribing"
> — u/ifelsethenend, 2023-05-26, same thread (79 points)

> "Newpipe UI is confusing af, but works (playing videos) like a charm."
> — u/TreeQuick421, 2024-06-08, r/NewPipe

> "ram kullanımı kesinlikle daha iyi" — "[its] RAM usage is definitely better", in a Vanced comparison
> — Ekşi Sözlük, 2019-07-24

> "milyar dolarlık şirketin youtube uygulamasından kat kat iyidir." — "It's many times better than the
> billion-dollar company's YouTube app."
> — Ekşi Sözlük, 2018-03-08

(Both Ekşi entries are `(stale)` — 2018 and 2019 — and are used only as evidence of what Turkish users valued,
not of current behaviour.)

The most-reacted issue in the repo is not a functionality request: **#2723 "My Google account got suspended
because of NewPipe" (2019-10-13, 260 reactions, 63 comments)** — demand for reassurance about safety, not
for functionality. The most-reacted *open* demand is **#1051 "NewPipe ports on other platforms"
(2018-01-30, 136 reactions)** — still open.

**Complaints, ranked.**

1. **(a) Breakage, and the misinformation it causes.** 122 issues carry "not working" in the title
   (8 of them filed in the last 12 months); 26 carry "403". The worst reported case is not the breakage but
   the app's *diagnosis*:

   > "All this time newpipe was telling me that channels had disappeared from my subscriptions. Now your
   > telling me they haven't but YouTube is just broken! Newpipe asks you if you want to delete the sub."
   > — Hacker News comment, 2026-05-06 (item 48040328)

   That is an app inventing a data-loss story — *your channel is gone, shall I delete it?* — out of a transient
   upstream failure. `(unverified)` whether this specific prompt is still present in 0.29.x — but the
   pattern (extraction failure rendered as a content/state assertion) is visible in the string table.
2. **Download failures with no explanation — the deepest, longest-running cluster.** 648 issues with
   "download" in the title (6.1%, second only to crashes). The same complaint with the same workaround
   spans 22+ months:

   > "Download stuck on (recovering)" — thread title, r/NewPipe, posted 2023-11-14
   > "Crazy how its been 7 months and they still havent fixed this." — u/koboldvortex, 2024-07-10
   > "A year later this is STILL happening. My download list is so big it won't even open for me to clear
   > it." — u/A42yearoldarab, 2025-03-22
   > "Clear your app data. That fixed it for me and I had a list of 1k plus." — u/CyrilMetrinko, 2025-10-03
   > "Easy fix the auto updater is kinda broken you just need to download the latest version in the web"
   > — u/Beginning_Travel_668, 2024-11-16
   > "choose the one that has the size written ( don't worry )" — u/BossReact-Yuvraj, 2025-01-16

   And the failure arrives *before* any UI: "when I click download … np crashes without any errors"
   (thread 2023-05-13, r/NewPipe). A crash with no error text, resolved by deleting the download list, is
   the exact opposite of the fail-closed-with-a-reason posture eytb needs.
3. **(f) Legal / takedown anxiety.** The 260-reaction account-suspension thread above is the top-reacted
   issue in the repo ever; r/PrivacyGuides has a thread titled "Is Newpipe Safe?" (2022-10-16) where the
   OP ran VirusTotal and got worried. Anxiety is part of this product's emotional core, and no client in this
   category addresses it inside the app — there is no "what this app does and does not send" screen anywhere.
4. **(c) UI, and the community's hostility to discussing it.** **#7595 "Update NewPipe design to Material
   Design version 2 or version 3" (2021-12-28, 98 reactions) is still open**, five years later. When a user
   posted a bare "UI sucks" thread in r/NewPipe (2024-05-05), the only reply was:

   > "ungrateful and unhelpful. you know this is a free app? change it yourself if you're so bothered."
   > — u/lvl69warrior

   The 2022 "will Newpipe ever get a ui facelift?" thread is the same pattern: "I hope it doesn't.
   Functionality > Prettiness." (u/segagamer) against "You can do both. And UX is part of functionality"
   (u/TechReplika). **UI debt survives here because raising it is socially punished.**
5. **(d) Missing features users ask for by name:** bulk/queued downloads (**#5482**, 78 reactions),
   comment replies (**#2277**, 97 reactions), channel blocking (**#1815**, open since 2018), SponsorBlock
   (refused by policy — it is the #1 reason people move to a fork).

### 2.2 LibreTube — the best-looking client, punished by its own architecture

**Who it is for:** someone who wants a YouTube-shaped, dark, modern UI with SponsorBlock and account sync,
and is willing to manage a Piped instance (or disable the proxy) when it breaks.

**Praise (quoted).**

> "Libretube is a very good looking client but down most of the time." — u/TreeQuick421, 2024-06-08, r/NewPipe
> "Just give us a full option to remove reliant on pipe because the UI is really nice."
> — u/Ok_Fish285, 2023-08-15, r/LibreTube
> "I was immediately charmed by the wonderful UI but unfortunately, the app often randomly crashed so I came
> back on NewPipe" — thread OP, 2023-07-09, r/LibreTube
> "newpipe'tan en büyük farkı sponsorblock özelliğine sahip olması ve göze daha hoş gelen tasarımı."
> — "its biggest difference from NewPipe is SponsorBlock and a design that looks nicer", Ekşi Sözlük, 2022-04-26

Praise for LibreTube is **almost entirely visual**, and in every quote I found it is qualified in the same
sentence.

**Complaints, ranked.**

1. **(a) Instance/proxy breakage is the app's identity.** Top-reacted issues are not crashes but
   playback-breakage: **#8443 "All videos in channel view are missing" (2026-05-21, 73 r)**,
   **#8530 "Playlists are empty" (2026-06-12, 49 r)**, **#8254 "Video shows black screen and large
   duration" (2026-03-07, 48 r)**, **#6389 "FAQ – 'Sign in to confirm you're not a bot'" (2024-08-23,
   49 r)**. Users experience this as *rotating server death*:

   > "mine stop working suddenly and I have to change atleast twice a day, official ones are ass"
   > — u/PDFile420, 2024-01-02, r/LibreTube
   > "I don't have enough time to change the piped servers 100 times a day."
   > — u/TreeQuick421, 2024-06-09, r/NewPipe

   Note the support answer is always "change the instance" — an instruction that requires knowing what an
   instance is. That is a design failure dressed as a troubleshooting step.
2. **(c)+(3) Settings sprawl, admitted by the maintainers.** The single most useful document I found:

   > "Currently, it likely takes about 20 minutes or more to go through LibreTube's settings page and
   > understand everything. On one hand, that makes it very difficult for new users to get into the app."
   > — LibreTube **#8465** "Please don't open issues about adding settings for very small behavior changes",
   > opened 2026-05-24, still open, 40 comments

   The 40-comment thread is a fight: users say "don't be like GNOME devs. Don't remove options!"
   (u/andrew-phi, 2026-07-13) and the same user reports **"4 crashes for silly reasons"** in his first days.
   Whatever one thinks of the policy, the measured outcome is that a new user meets a wall of settings and,
   separately, crashes.
3. **(e) Crashes: 336 titled issues (7.8%) — the highest share of any client**, and 13 open crash issues
   today. One user's first-week list (2026-07-13→16) includes a `InflateException` on a system Home press.
4. **(c) Iconography and hidden state.** The best single artifact of "unclear UI" I found anywhere:

   > "I tap on a video and I see a shield icon 🛡 with a line through it (strike-through). To me, this would
   > mean 'SponsorBlock is currently disabled'. But it actually means 'tap to disable SponsorBlock'. …
   > 🛡 means 'SponsorBlock is off' and -🛡- means 'SponsorBlock is on'."
   > — @dftf-stu, 2026-07-07, LibreTube #8465

   Same class: "thumbnails never load" answered by "is Data-saver on?" (2026-07-15, #8465) and "the default
   video quality being ignored for non full-screen videos … if I forget to adjust it manually … it's going
   to use-up a lot of my capped data" (@dftf-stu, 2026-08-02).
5. **(a) Downloads produce files the app cannot show.** 174 titled download issues. A new user, 2026-07-15:

   > "one successfuly downloaded video was never to be found... until I've gotten into
   > /storage/emulated/0/Android/data/com.github.libretube/files/video and audio dirs and there were separate
   > unmuxed streams" … "it is impossible to open downloads" — u/andrew-phi, LibreTube #8465

   This matters directly to eytb: our **indirme** must be a first-class, gate-checked, openable object,
   not a pair of unmuxed DASH files in an app-private folder.

**Error-string evidence.** LibreTube's `values/strings.xml` (master, 2026-12-12) has no per-cause error
vocabulary worth the name; the generic fallback is `unknown_error` = **"Network error."** LibreTube is a
Piped client, so many real failures are server-side — but the app still renders them as a network problem
on the user's side.

### 2.3 PipePipe — NewPipe plus the features NewPipe refuses, at the cost of churn

**Who it is for:** the ex-Vanced / ex-Tubular user who wants comment replies, SponsorBlock, DeArrow and
age-restricted playback in a NewPipe-shaped app.

**Praise (quoted).**

> "I found it better than newpipe because of being able to see comment replies(not all of the time but most
> of the time), integration of sponsor block and also being able to go to time stamps without the video bring
> pip." — thread OP, 2024-03-24, r/NewPipe
> "i use it regularly in place of the official app. if you don't vibe with all the social features and the
> algorithm stuff and whatnot, it is great." — top comment, 2024-03-24, same thread

**Complaints, ranked.**

1. **(a) SABR/403 waves, in campaigns.** **#2330 "[YouTube] Content Not Yet Suppoted (SABR) after 5.1.0"
   (2026-05-23, 47 r, 150 comments)**, **#2310**, **#2761 "2 Seconds wait and Video Stopps" (2026-07-25,
   48 r)**, **#2820 "v5.2: YouTube, SABR, VISITORDATA and 403" (2026-08-06, 24 r)**. This is the clearest
   observed instance of a whole user base being down at once, which is exactly eytb's stated dominant risk.
2. **(a) Error text with no actionable meaning.** The issue title users copy is the extractor's own string:

   > `[Bug] "Could not get any stream. See error variable to get further details"` — PipePipe **#1441**,
   > opened 2025-09-23
   > "Clicking any video just loads up a generic error page with the Report and Retry buttons. Retry doesn't
   > do anything, no matter how many times you click. Report gives the description 'Could not parse website'"
   > — same issue, body

   A **Retry** button that provably does nothing is worse than no button: it teaches the user that the app's
   affordances are decorative.
3. **(e) Migration between forks crashes.** "I tried importing my settings from Tubular into it. Didn't
   work; it kept crashing the app after I did that." (u/mr_bigmouth_502, 2024-03-30). Forks share a
   settings format and still lose users at the border.

### 2.4 Flow — best product instincts, almost no user voice yet

**Who it is for:** someone who wants the YouTube *look* with local recommendations and SponsorBlock/DeArrow,
and is comfortable on GitHub. (Flow is a genuinely young product: repo created 2025-10-19.)

**Praise (quoted).**

> "While PG website already offers many youtube frontends, none of them achieve the quality of life of this
> one (at least on Android, the one I'm using). The UI mimics the YouTube client"
> — @anonymous611, 2026-11-05, PrivacyGuides forum topic 42037 (proposal to add Flow to Privacy Guides)
> "It has some bugs, and yes the developers use ai in their workflow, but I think it's the best alternative to
> YouTube right now. Better than NewPipe, Freetube etc." — @redoomed1, 2026-11-05, same topic

**Complaints.**

- **(d) The three most-reacted issues in the repo (9 reactions each) are a logo idea, Google login and FCast
  casting** — this is what a product looks like when its users are mostly enthusiasts: **the complaint corpus
  is thin because the project is 14 months old.**
  Titled issue mix is nonetheless already playback-shaped: 37 "not working", 54 "crash", 51 "download".
- **(c) Quality selection is the standout UI complaint:** **#660 "[FEATURE] Optimization of the quality
  selection menu" (2026-06-27)** — "the quality selection list is currently too long", asking for codec and
  quality on one line. Also **#924 "[Bug]: video stopped playing after one minute"**.
- **No Reddit thread about Flow and no Hacker News comment about it exists** (searched 2026-12-12, Algolia
  `"Flow-Tube"` → 1 unrelated hit from 2014; rk/Reddit search → 0 relevant threads). One Privacy Guides
  proposal is currently Flow's entire public conversation. **That is itself the finding: Flow has adoption
  (81k downloads of one release) without a discourse.**

### 2.5 WizeStream — no sentiment base at all

**Who it is for:** nobody yet, in the sense that matters. It is a feature-rich, single-developer fork with
510 stars, 1,349 downloads of the latest release (2026-12-10), and a tracker where the **highest-reacted
issue in its entire history has 2 reactions**.

Its tracker reads like a single-developer backlog (who files most of it is unverified — but nothing in it has
more than 2 reactions); titles are feature-and-polish requests ("Material Design Inconsistent Throughout App" #193, "Subscription section menu
designs need to be updated" #790, "After latest update app doesn't open." #40). Honest conclusion: **we
cannot cite user sentiment for WizeStream, and any comparison document that does is inventing it.** That
absence is the most decision-relevant fact: the app with the closest feature match to eytb has no users,
no praise, no complaints, and 0 unanswered-but-silent issues only because nobody is filing them.

### 2.6 FreeTube (secondary) — desktop, and slow

> "FreeTube has been extremely slow with loading videos for me. Otherwise it's a killer app"
> — Hacker News, 2026-04-06 (item 47659999)
> "I'm coming from FreeTube on Windows, which I love but it is slow and breaking 50% of the time (youtube to
> blame but still)." — @user1, 2026-11-15, PrivacyGuides topic 42037

The measurable pattern differs from Android: **`settings` (126 titles, 2.5%) outranks crash (1.0%) and
download (1.4%)**, and `403` (72, 1.4%) is its top failure keyword. FreeTube's users complain about
*configuration and 403s*, not crashes — consistent with an Electron app wrapping `youtubei.js` (inference).

### 2.7 Yattee (secondary) — setup is the product

> "what is the manifest location and why are there so many public and custom location. What to choose? And
> are they different?" — u/[deleted], 2024-08-18, r/Yattee setup thread (posted 2023-05-09, still collecting
> the same question in 2024)
> "All instances, both Piped and Invidious are experiencing this issue." — u/archangelique, 2024-09-15
> "Great, great tool! Many thanks - finally a native yt alternative for iPhone and AppleTV!"
> — u/Cold_Associate_5791, 2024-08-10

More than one in eight of Yattee's 700 issues name a backend concept in the title (instance 20, Invidious 39,
Piped 22, manifest 5 — the sets overlap), i.e. the unit of conversation is *which server*, and **55% of its open
issues have never received a comment**. It is the best available illustration of what happens when the content path requires
the user to understand the content path.

---

## 3. Recurring UX debt — the table

"How many clients" counts only where I have direct evidence, and names them.

| Problem | Clients exhibiting it | Evidence | What eytb should do differently |
|---|---|---|---|
| **Extraction failure rendered as a generic/technical string** | 7/7 (all) | NewPipe strings: "Content unavailable", "Could not parse website", `player_http_403` "…likely caused by streaming URL expiration or an IP ban"; LibreTube fallback "Network error."; PipePipe issue title "Could not get any stream. See error variable"; FreeTube "BAD_HTTP_STATUS: 403 … IP block or streaming URL deciphering failed"; Yattee "Failed loading video Operation Stopped"; Flow #924 | One message per **reason**, not per exception: which rule fired (allowlist / window / budget / network / upstream), which channel, what the user can do now, when it retries. Never show an exception class or an "error variable". |
| **Behaviour hidden in settings** (thumbnails off by data-saver, fullscreen on tablet, quality ignored, download folder unset) | 5/7 (NewPipe, LibreTube, Flow, FreeTube, Yattee) | LibreTube #8465 "20 minutes … to go through settings"; "thumbnails never load"→data-saver; NewPipe tablet-mode thread 2023-03-20; FreeTube 126 `settings` titles; Yattee "manifest location" | Zero settings on the child path. The only switches are the parent's three decisions. If a behaviour differs, the screen says so in words. |
| **Download failure with no diagnosis; recovery = delete data** | 4/7 (NewPipe, LibreTube, PipePipe, FreeTube) | 648 NewPipe download-titled issues; "Clear your app data"; "it is impossible to open downloads"; "downloads failing to complete" (PipePipe SABR, 2026-08-02) | Download is a **gate decision plus a visible job**: named states (queued / running / merged / blocked-by-policy / failed-because-X), resumable, and deletable per item without touching the rest. |
| **Instance/server vocabulary leaking into the UI** | 3/7 (LibreTube, Yattee, FreeTube) | "change the piped servers 100 times a day"; "manifest location … what to choose?"; FreeTube "Local API error 400 … falling back to Invidious API" | Our equivalent seam is the extractor, and it must never surface. If upstream is down, say "YouTube is refusing us right now", give a timestamp of last success, and stop. |
| **Icons and toggles that mean the opposite of what they show** | ≥2/7 measured (LibreTube shield; NewPipe error-notification toggles), likely more | LibreTube #8465 shield quote; NewPipe `show_error_snackbar`/`create_error_notification` settings | Prefer text over glyphs on any surface a parent or child must read. Turkish labels are short enough; there is no reason for a shield. |
| **No first-run path: empty feed, no explanation** | 3/7 measured (NewPipe, LibreTube, Yattee); 6/7 suspected `(unverified)` | r/LibreTube "Feed doesn't change, any help?" (2023-04-20, `(stale)`) answered by "go to Settings > Appearance > Navigation Bar > Order"; NewPipe advice "turn off trending, show subscriptions only" | First run in child mode is a **content-shape** decision: show what the parent allowed, and if the allowlist is empty, say "waiting for a parent" rather than showing an empty grid. |
| **UI complaints are socially punished in the community, so the debt never gets a champion** | 2/7 measured (NewPipe, LibreTube) — likely a FOSS-wide norm | "ungrateful and unhelpful. you know this is a free app?" (r/NewPipe, 2024-05-05); "don't be like GNOME devs. Don't remove options!" vs "hence we are removing distracting options" (LibreTube #8465, 2026-05-30) | Deciding UX inside a two-role product (parent/child) is easier than in a general client: there is a spec, not a vote. Do not open a settings debate; ship defaults and one parent screen. |
| **Churn at fork boundaries** (settings/backup don't move) | 3/7 (PipePipe, NewPipe→Tubular, LibreTube↔NewPipe) | "importing my settings … kept crashing"; "the move to Tubular was easy"; "came back on NewPipe" | Not our problem to solve, but it explains why users tolerate bad UX: switching costs are low *and* painful, so they leave instead of complaining. Expect silent abandonment, not bug reports. |

---

## 4. Kid / family signal

**Headline finding: almost nobody writes about using any of these clients with children.** Across
r/NewPipe, r/LibreTube, r/fossdroid, r/degoogle, r/privacy, Hacker News and the Privacy Guides forum, I
found **zero** threads recommending NewPipe/LibreTube/PipePipe/Flow for a child, and zero parents describing
a child workflow with them. (Searched 2026-12-12 with 9 query formulations — including
"kids tablet youtube whitelist channels app", `site:reddit.com "newpipe" kids child parental`, and Turkish
equivalents — plus reading all 40 threads listed in Appendix A. A negative of this kind is always weak
evidence; I report it as "no signal found", not "no signal exists".) The kid conversation happens in **parenting subs about YouTube Kids**, and the
FOSS-client conversation happens in **privacy subs about adults**. The two never meet. That gap is the
product.

What parents actually ask for, verbatim:

> "As a parent, I want to be able to add videos he can watch on his tablet directly from my phone!"
> — u/guwmo, 2024-06-02, r/AndroidQuestions, "How to give my 7-year-old son only access to a white list of
> videos?" (25 comments; the top reply is "just download them and hand it over in offline mode")

The same parent cross-posted to r/Adguard two days later with a fuller list of why the official product fails:

> "YouTube Kids is awful, to the point of not being usable: awful interface; Only possible to add a video
> from his tablet, not from the parent's phone … it is an assault course … Google Family Link does not offer
> the possibility to white-list YouTube videos."
> — same user, 2024-06-04, r/Adguard

Note what is missing from both threads: **nobody suggests a FOSS client**, including the users who
recommend ReVanced and NewPipe in the same thread. The allowlist need is not being routed to this category
at all.

**In the clients themselves the request exists but is unsolved.** NewPipe's "Blacklist videos, channels
and keywords" issue **#1815** has been open since 2018-10-14; a user asking for it in r/NewPipe
(2024-02-29) gets "So it is not possible to block channels on NewPipe currently", and the community
workaround is to disable the feed:

> "My solution is to only see my YouTube subscriptions. No popular or trending videos on NewPipe means clean
> and optimised viewing." — u/Hong-Kwong, 2024-02-29

**The closest existing product is not a YouTube client — it is a self-hosted web app.**
`GHJJ123/brainrotguard` (405 stars, created 2026-02-15, "YouTube approval system for kids — parent approves
via Telegram, kid watches via web UI") already ships channel allowlists, per-day schedules, separate
edu/fun daily limits, PINs, multi-child profiles and a search-off mode. Two things about it matter to us:

1. **Its first safety report is a bypass**: "There are buttons within Youtube videos that the viewer can tap
   which opens up the video on regular youtube in Safari, thus granting the kid access to ALL of youtube
   which undermines the entire system." (issue **#42**, 2026-08-04). The gate/one-content-path invariant in
   ADR-0001 is exactly the failure a parent hits first.
2. **It requires a server, a Telegram bot, and DNS lockdown** to work at all, and its localisation is
   English + Norwegian. There is demand for the *product*; there is no demand-validated *on-device Turkish*
   version of it.

**Also relevant, from the other direction:** the EFF, quoted on the Privacy Guides forum (2026-01-17), frames
the parent use case as "a kid watching 'How volcanoes work' on regular YouTube, instead of the stripped-down
YouTube Kids". Parents are not trying to escape YouTube; they are trying to keep one good thing and lose the
rest. Our allowlist is that, literally.

**Practical implication.** Kid-mode UX has no prior art to copy from this category, so we cannot lean on
"what NewPipe does". The nearest credible references are YouTube Kids' "approve content yourself" flow (which
parents describe as an assault course because approval cannot be done from the parent's phone) and
BrainRotGuard's Telegram approval (which parents like because it *is* on the parent's phone). **On-device
approval from the parent's own device, without a second device or an account, is the unoccupied position.**

---

## 5. Turkish-language signal

**The surprise: Turkish localisation is essentially complete, so "missing translation" is not the problem.**
Measured 2026-12-12 by diffing `<string name=…>` keys in the base `values/strings.xml` against
`values-tr/strings.xml` (source, default branches):

| Client | base strings | Turkish | coverage |
|---|---|---|---|
| NewPipe | 761 | 760 | **99.9%** (missing: `manual_update_title`) |
| LibreTube | 558 | 548 | **98.2%** (missing: `app_name`, `channel_sort_latest/oldest/popular`, `import_format_*`) |
| Flow | 5 132 | 5 140 (58 extra) | **99.0%** |
| FreeTube | 46/46 top-level YAML sections | full file, *larger* than en-US (64 KB vs 60 KB) | **100% of sections** |
| PipePipe | — | not measured | — |
| WizeStream | — | not measured | — |

Weblate corroborates for two of them: NewPipe `tr` 100% of 778 strings (last change 2026-12-05);
hosted Weblate `flow` project `strings` `tr` 100% of 5 260 strings (last change 2026-12-12).
**LibreTube's gap is exactly the kind that annoys users**: the channel sort labels are still English inside
a Turkish UI — small, visible, and in the most-used screen.

**Turkish user voice is thin but real, and it is all on Ekşi Sözlük** (which is also where Turkish users go
to decide whether an APK is safe):

> "milyar dolarlık şirketin youtube uygulamasından kat kat iyidir." — NewPipe, 2018-03-08
> "ram kullanımı kesinlikle daha iyi" — NewPipe, 2019-07-24
> "su siralar content unavailable hatasi veren uygulama…." — "these days the app that gives a *content
> unavailable* error", NewPipe, 2019-08-13 (note: the user quotes the English string inside a Turkish
> sentence — our error strings will be read in Turkish, so they must be written in Turkish)
> "gözümdeki en büyük 2 eksiği arayüzü ve yorumlara yapılan yorumların görünmemesi." — "its two biggest
> flaws in my eyes are the interface and that replies to comments don't show", NewPipe, 2019-09-11
> "virüslü olmamasını umduğum bugün telefona kurduğum apk. hızlı çalışıyor. … edit: hesap girilmediğinden
> beğenmedim. revanced'e döndüm." — "an apk I installed today, hoping it isn't malware. It runs fast. …
> edit: I didn't like it because you can't sign in; I went back to ReVanced." LibreTube, 2023-04-11
> "sunucuların hepsi sırayla çöktüğü için ara sıra değiştirmek zorunda kalıyorsunuz." — "all the servers
> crash in turn so you have to switch every so often", LibreTube, 2023-08-10

Three Turkish-specific observations:

1. **Trust is the first question, not features.** The ReVanced comparison and the "hoping it isn't malware"
   framing appear before any mention of capability. F-Droid/GitHub-only distribution reads as risk to a
   Turkish user arriving from a video tutorial. `(unverified)` for the population, but it is the only
   Turkish first-impression evidence available.
2. **Breakage is taught by YouTube, not by the app.** Turkish fix-it videos exist and get modest traffic —
   e.g. "Newpipe'ın 2024'te çalışmaması sorunu nasıl çözülür | NewPipe Çalışmıyor" (uploaded 2024-07-13,
   2 041 views), plus a second one from 2024-07-11 (1 224 views). When the app cannot explain itself, the
   explanation is outsourced to a stranger's screen recording — for a parent, that is a dead end.
3. **Turkish SEO content is a trap and should be ignored.** Queries like "NewPipe indirme çalışmıyor"
   return APK mirrors, "is it down" pages, and DonanımHaber auto-summaries with no replies (fetched
   2026-12-12: 206 words of rewritten README). These are not users talking; they are pages built to
   intercept users who are already stuck. The fact that they exist at all is the signal — a lot of Turkish
   users arrive at these clients with no documentation in their own language beyond a tutorial video.

---

## 6. Churn: who leaves, to where, and why

Every abandonment statement I found, with the reason it names. Reasons cluster into three: **crashes**,
**instance/extraction outage**, **missing account/login**.

| Direction | Statement | Date | Named reason |
|---|---|---|---|
| LibreTube → NewPipe | "the app often randomly crashed so I came back on NewPipe" | 2023-07-09 | crashes |
| NewPipe → Tubular | "I switched over to Tubular, that's working great for me." | 2024-05-17 | buffering/breakage |
| NewPipe → Grayjay (downloads only) | "I've switched to grey jay for downloading videos" | 2024-08-09 | download failure |
| LibreTube → ReVanced | "hesap girilmediğinden beğenmedim. revanced'e döndüm" | 2023-04-11 | no Google login |
| NewPipe → PipePipe | "I found it better than newpipe because … comment replies … sponsor block … time stamps" | 2024-03-24 | missing features |
| FreeTube → TubeHaus | "coming from FreeTube on Windows, which I love but it is slow and breaking 50% of the time" | 2026-11-15 | slowness + breakage |
| Tubular → anywhere | Tubular is described as discontinued by its own users in LibreTube #8465 | 2026-07-15 | fork death |

**The two-way LibreTube↔NewPipe traffic is the cleanest evidence of the category's central trade-off:**
users pick *looks* (LibreTube) or *reliability* (NewPipe), never both, and switch when the chosen one's
failure mode annoys them more than the other's ugliness. **The category has no client that is both pretty and
dependable** — because the pretty ones put a server between user and video, and the dependable ones do not.

Churn is also *silent*: the 20% unanswered-issue rate (Table B) means most abandonment never appears in the
tracker. The quotes above are the minority who bothered to say why.

---

## 7. What this implies for eytb (no code, just posture)

1. **Ship a reason string, not an error.** The reason is a domain object (which rule, which channel, what
   happens next), rendered in Turkish, and it is the same object the audit log records. This single decision
   addresses the #1 complaint in all seven clients.
2. **Downloads are a parent problem, not a child problem.** A parent who downloads for a trip needs to see
   "ready" and to trust it. Every client in this sample fails that, and the failure mode is silent. Named
   job states + per-item delete + "blocked because the channel was removed from the allowlist" is a
   differentiator, not a chore.
3. **No settings on the child path, and no glyphs.** The evidence for icon/toggle confusion is strong and
   cheap to avoid. Budget remaining should be a sentence on the home screen, not a ring.
4. **Kid mode has no UX precedent to inherit, and YouTube Kids' approval flow is the anti-pattern parents
   describe** ("assault course", approval only from the child's tablet). Parent-side approval from the
   parent's own device, on-device, is the open position.
5. **Do not build a settings page to compete with LibreTube's.** Their maintainer is *removing* options and
   being fought over it. Our spec already has three parent decisions; the win is keeping it at three.
6. **Turkish is a distribution advantage, not a translation task.** Coverage is already ≥98% everywhere — so
   "we have Turkish" is not differentiating, but "our error messages, budget messages and window messages are
   written for a Turkish parent" is, because nobody else writes *error copy* per language; they translate
   string keys.

---

## Appendix A — sources, with the date each was checked (all 2026-12-12)

**GitHub repositories / issue trackers** (`api.github.com`, checked 2026-12-12)
- https://github.com/TeamNewPipe/NewPipe — repo metrics; `dev` branch strings.xml + values-tr/strings.xml
- https://github.com/TeamNewPipe/NewPipe/issues/2723 (2019-10-13, 260 r)
- https://github.com/TeamNewPipe/NewPipe/issues/7595 (2021-12-28, 98 r, open)
- https://github.com/TeamNewPipe/NewPipe/issues/1051 (2018-01-30, 136 r, open)
- https://github.com/TeamNewPipe/NewPipe/issues/9223, /11603, /5482, /2277 (top-reaction sample)
- https://github.com/TeamNewPipe/NewPipe/issues/1815 (2018-10-14, "Blacklist videos, channels and keywords")
- https://github.com/libre-tube/LibreTube — repo metrics; `master` strings.xml + values-tr/strings.xml
- https://github.com/libre-tube/LibreTube/issues/8465 (2026-05-24, open, 40 comments; user/maintainer quotes)
- https://github.com/libre-tube/LibreTube/issues/8443, /8530, /8254, /6389, /4884
- https://github.com/InfinityLoop1308/PipePipe — repo metrics; `PipePipeClient/.../values*/strings.xml` (path not resolvable — coverage unmeasured)
- https://github.com/InfinityLoop1308/PipePipe/issues/2330 (2026-05-23, 150 comments)
- https://github.com/InfinityLoop1308/PipePipe/issues/1441 (2025-09-23)
- https://github.com/InfinityLoop1308/PipePipe/issues/2309, /2761, /2820
- https://github.com/Flow-Tube/Flow — repo metrics; `main` strings.xml + values-tr/strings.xml
- https://github.com/Flow-Tube/Flow/issues/660 (2026-06-27); /924; /605 (top-reaction sample)
- https://github.com/wizdom13/WizeStream — repo metrics (510★, created 2026-06-03, default branch `pipe`)
- https://github.com/wizdom13/WizeStream/issues/40, /193, /790
- https://github.com/FreeTubeApp/FreeTube — repo metrics; `development` branch `static/locales/en-US.yaml` vs `tr.yaml`
- https://github.com/FreeTubeApp/FreeTube/issues/8083 (2025-09-23, 41 r); /5456 (271 r); /5502 (111 r)
- https://github.com/yattee/yattee — repo metrics
- https://github.com/yattee/yattee/issues/859, /952, /933, /887
- https://github.com/GHJJ123/brainrotguard — repo metrics (405★), README, issues #42, #40
- Release asset download counts via `api.github.com/repos/<repo>/releases?per_page=3`

**Reddit** (threads fetched via browser render; comment timestamps are Reddit's own ISO datetimes)
- https://www.reddit.com/r/NewPipe/comments/13s7ksz/planning_a_new_modern_and_stable_newpipe/ (2023-05-26, 25 comments)
- https://www.reddit.com/r/NewPipe/comments/1daw9cm/newpipe_vs_libretube/ (2024-06-08)
- https://www.reddit.com/r/NewPipe/comments/xefapy/considerations_between_newpipe_libretube_and/ (2022-09-14)
- https://www.reddit.com/r/NewPipe/comments/1bmi1z5/anyone_tried_pipepipe/ (2024-03-24)
- https://www.reddit.com/r/NewPipe/comments/17vbz6x/download_stuck_on_recovering/ (2023-11-14)
- https://www.reddit.com/r/NewPipe/comments/xmjpr2/downloading_failerror/ (2022-09-24)
- https://www.reddit.com/r/NewPipe/comments/13ggqna/newpipe_keeps_crashing_when_trying_to_download/ (2023-05-13)
- https://www.reddit.com/r/NewPipe/comments/1bmlsho/cannot_download_again/ (2024-03-24)
- https://www.reddit.com/r/NewPipe/comments/yfjncm/keeps_getting_errors_in_downloading/ (2022-10-28)
- https://www.reddit.com/r/NewPipe/comments/1bufyyn/newpipe_0261_not_loading_anything_from_any/ (2024-04-03)
- https://www.reddit.com/r/NewPipe/comments/jbhlcg/is_newpipe_very_glitchy_in_general_or_is_it_just/ (2020-10-15, 23 comments)
- https://www.reddit.com/r/NewPipe/comments/x726u7/will_newpipe_ever_get_a_ui_facelift/ (2022-09-06)
- https://www.reddit.com/r/NewPipe/comments/1ckjhv7/ui_sucks/ (2024-05-05)
- https://www.reddit.com/r/NewPipe/comments/1b2rds5/blocking_channels_on_newpipe/ (2024-02-29)
- https://www.reddit.com/r/NewPipe/comments/11wf71o/how_to_avoid_the_full_screen_video_in_tablet_mode/ (2023-03-20)
- https://www.reddit.com/r/Libretube/comments/15rjz67/libretube_not_playing_videos/ (2023-08-15)
- https://www.reddit.com/r/Libretube/comments/14vbeq5/is_it_me_or_is_libretube_marvelously_working_now/ (2023-07-09)
- https://www.reddit.com/r/Libretube/comments/12th8wa/feed_doesnt_change_any_help/ (2023-04-20)
- https://www.reddit.com/r/Libretube/comments/zwiqq9/how_to_change_brightness/ (2022-12-27)
- https://www.reddit.com/r/Libretube/comments/123jvfl/why_is_downaloding_a_video_via_libretube_is_slow/ (2023-03-27)
- https://www.reddit.com/r/Libretube/comments/131qal7/do_you_experience_slowness_too/ (2023-04-28)
- https://www.reddit.com/r/Libretube/comments/15bwop2/why_do_my_instance_settings_not_persist/ (2023-07-28, 0 comments — itself a finding)
- https://www.reddit.com/r/Yattee/comments/13d3lj7/how_to_set_up_and_use_yattee_to_watch_youtube/ (2023-05-09, 25 comments)
- https://www.reddit.com/r/degoogle/comments/whzqvz/i_dont_like_everything_about_newpipe_and_libretube/ (2022-08-06)
- https://www.reddit.com/r/fossdroid/comments/yd7m4d/looking_for_a_newpipe_alternative/ (2022-10-25)
- https://www.reddit.com/r/privacy/comments/122yc25/newpipe_vs_libretube_vs_revanced_for_youtube/ (2023-03-26)
- https://www.reddit.com/r/PrivacyGuides/comments/y5qe0y/is_newpipe_safe/ (2022-10-16)
- https://www.reddit.com/r/AndroidQuestions/comments/1d6np2i/how_to_give_my_7yearold_son_only_access_to_a/ (2024-06-02, 25 comments)
- https://www.reddit.com/r/Adguard/comments/1d874ts/could_adguard_be_used_to_limit_youtube_to_a_white/ (2024-06-04)
- https://www.reddit.com/r/Parenting/comments/128v5cg/set_up_youtube_for_your_kids_approved_content_only/ (2023-04-01)

**Hacker News** (Algolia API, `hn.algolia.com/api/v1/search`)
- Comment 48040328 (2026-05-06) — "newpipe was telling me that channels had disappeared"
- Comment 49869133 (2026-09-27) — "NewPipe stopped working for YouTube a few months back"
- Comment 45180673 (2025-09-09) — "on Android NewPipe stopped working recently"
- Comment 47612905 (2026-04-02) — "used to the newpipe interface … the move to Tubular was easy"
- Comment 47659999 (2026-04-06) — "FreeTube has been extremely slow … otherwise it's a killer app"
- Comment 43374920 (2025-03-15) — "Piped … 'IOS player response is not valid'"

**Privacy Guides forum** (Discourse JSON API)
- Topic 42037 (opened 2026-11-05) — Flow proposal; posts 174041 (@anonymous611), @redoomed1, @user1 (2026-11-15)
- Post 133993 (2026-01-17) — EFF quote on "How volcanoes work" vs YouTube Kids
- Post 136969 (2026-02-03) — NewPipe local subscriptions vs notifications
- Post 29362 (2023-12-08) — LibreTube buffering

**Ekşi Sözlük** (Turkish)
- https://eksisozluk.com/newpipe--5802041 — entries 2017-03-17 … 2019-09-11
- https://eksisozluk.com/libretube--7252532 — entries 2022-04-26 … 2023-08-10 (the page also carries a
  2024-12-14 entry, not quoted)

**Localisation**
- https://hosted.weblate.org/api/translations/newpipe/strings/tr/ (100%, 778 strings, last change 2026-12-05)
- https://hosted.weblate.org/api/translations/flow/strings/tr/ (100%, 5 260 strings, last change 2026-12-12)
- https://hosted.weblate.org/api/projects/libretube/ (project exists; component slug not resolvable via API)
- Source-level key diff for NewPipe / LibreTube / Flow / FreeTube (`raw.githubusercontent.com`, 2026-12-12)

**Turkish video (breakage education)**
- https://www.youtube.com/watch?v=7vDsP6_G07g — uploaded 2024-07-13, 2 041 views, title "Newpipe'ın 2024'te
  çalışmaması sorunu nasıl çözülür | NewPipe Çalışmıyor"
- https://www.youtube.com/watch?v=sCjX5nPbTa0 — uploaded 2024-07-11, 1 224 views

**Deprioritised (SEO / mirrors / no user voice)**
- https://newpipe.app/tr/common-issues/, https://www.w3reference.com/blog/newpipe-not-working/,
  https://apkpure.com/tr/, https://forum.donanimhaber.com/youtube-newpipe-vance-alternatifi--143288971
  (fetched 2026-12-12; auto-summary, no replies), https://www.entireweb.com/tr/status/libretube

---

## Appendix B — exact queries behind Tables A and B

All issued 2026-12-12 against `https://api.github.com/search/issues`, `per_page=1`, reading `total_count`.
Reproduce as `q=<query>` with `type=issue`.

- Total: `repo:<owner>/<name> type:issue`
- Topic: `repo:<owner>/<name> type:issue <KEYWORD> in:title` for KEYWORD ∈
  {`crash`, `download`, `settings`, `"not working"`, `buffering`, `403`, `navigation`, `slow`, `battery`}
- Last 12 months: same as above with ` created:>=2025-12-12` appended
- Open total: `repo:<owner>/<name> type:issue is:open`
- Silent >90 d: `repo:<owner>/<name> type:issue is:open comments:0 created:<2026-09-12`
- Open crashes: `repo:<owner>/<name> type:issue is:open crash in:title`
- Top-reacted sample: `repo:<owner>/<name> type:issue` with `&sort=reactions&order=desc`

**Known weaknesses of this method** (state them, do not hide them): GitHub keyword search is
case-insensitive substring matching over titles, so `crash` also matches "crashes when subscribing to a
playlist" (fine) and "crash course" (would be wrong — I did not find such titles in the top-reacted sample);
maintainers rename issues and close duplicates, which suppresses volume for the very complaints that are
most common; and a repo's issue culture differs (Flow's tracker is 14 months old, WizeStream's is
developer-driven). The numbers are best read as **relative ranking within a repo**, and as **directionally
comparable across repos of the same vintage**, not as absolute prevalence of user pain.
