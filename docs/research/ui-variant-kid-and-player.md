# Kid-facing UI and player layout: what the evidence actually supports

**Status.** Research note, 2026-12-12. No code touched, no commit. This note exists to **subtract**:
normal density, neutral visual language, adult-usable. Each answer reads as "does the 6–9-year-old
case force a change?"; most answers are *no*. Claims cite a fetched source `[Kn]` or `path:line` in
the clones under `references/`; inferences are `(unverified)`; where I could not read a number there
is no number. Pins as in `yt-clients-ui.md` (NewPipe `a3e8fde`, LibreTube `21f3528`, Flow `1ee128f`,
WizeStream `1b598b2`).

**TL;DR.** (1) **Normal density is defensible** — 48 dp is already ≈ 9 mm, and the only child-HCI
guidance that touches size asks for *forgiveness* (out-of-bounds hits, spacing, edge avoidance), not
scale `[K1 #48,52,53]`. (2) The measured age cliff is at **7**, and it is about **gestures/drag**, not
row heights — children do not even obey Fitts' law `[K3]`. (3) Kid-app harm concentrates in
**autoplay, time pressure, purchase pressure**, not typography `[K8]`. (4) Player: `1×` pill in the
bottom bar (2 taps) + **visible ±10 s buttons**; double-tap-only seek is what the child framework
tells you to avoid `[K1 #44]`.

## Part 1 — Kid-facing UI

**1. Touch accuracy — keep 48 dp; stop shrinking and stop hugging the edge.** General guidance:
48×48 dp ≈ 9 mm, ≥ 8 dp apart, 7–10 mm ideal `[K5]`; NN/g 1 cm `[K6]`; the W3C summary's 20 mm
optimum is a kiosk result and explicitly not transferable `[K7]`. Children: the MTAGIC synthesis
(6 studies, 116 children) publishes recommendations but **no normative mm-per-age** `[K2]`; the
Fitts'-law study (30 children, 4–10) gives the useful boundary — movement time falls and throughput
rises with age (p<.05), 4–6s are worse at drag than tap while 7–10s are not, and children's targeting
**does not obey Fitts' law** `[K3]`, so there is no model behind "make it 25 % bigger". What the
framework asks is *forgiveness*: `#52` enlarge the active area so slightly out-of-bounds touches
count (2–11); `#53` more spacing between clickables (2–7); `#48` accept 10 mm aim offsets and taps up
to 5 s (2–11); `#14` no small targets at screen edges (2–11).
→ **Keep 48 dp rows, ≥ 8 dp gutters, ≥ 16 dp edge inset, whole row as the target, 10 mm of aim slop
budgeted. No size multiplier.**

| Guideline | General | For children | Our decision |
|---|---|---|---|
| Touch target | 48×48 dp ≈ 9 mm `[K5]` | no mm normalisation; enlarge hit area `[K1 #52]` | 48 dp, unchanged |
| Spacing | ≥ 8 dp `[K5]` | more, to absorb aim error `[K1 #53]` | 8–12 dp; never two 48 dp icons touching |
| Edge placement | free | avoid `[K1 #14]` | ≥ 16 dp inset in player |
| Aim error | ~0 | 10 mm offset `[K1 #48]` | one action per row, whole row clickable |
| Double tap | fine | avoid ≤ 5 y / longer delay `[K1 #44]` | never the only way to seek |
| Text size | body 14–16 sp | ≥ 14 pt for 7–11 `[K1 #7]` | nothing a child must read below 14 sp |
| Bottom nav | 3–5 items | not measured; depth is the failure `[K1 #17]` | 3 items, icon + label |

**2. Text size vs density — a clause that always loses.** The only child-reading number in the
framework is a *floor*: 14 pt minimum so 7–11-year-olds read faster, and serif is reported as less
readable `[K1 #7, #8]`. I found no primary source asking for body text above ordinary app sizes.
Material bodyMedium 14 sp / bodyLarge 16 sp already sits on the floor.
→ **Keep platform typography, widen the title/body step, and audit that no child-facing string sits
in 11–12 sp — 12 sp captions are the only real defect we have.**

**3. Cognitive load — depth is the problem, not the bar.** `[K1]` is direct: `#17` avoid hierarchical
menus, children 2–11 struggle with them; `#18` give a way to reverse children's actions (2–7); `#22`
less technical wording (2–7); `#23` careful with *select/pinch/zoom* (2–7); `#41` avoid "left/right of
the screen" (2–7); `#38` no in-app tutorials (7–11). I found **no** study showing a 6-year-old cannot
use a bottom nav bar; the evidence is about nesting and labelling. A labelled Material bar satisfies
`#13` and `#1`/`#20`; the ten-icon top bar every OSS player ships satisfies none. "A 6-year-old can
use a bottom bar" remains an inference from `#17`, not a measurement `(unverified)`.
→ **3 destinations with icon+label, ≤ 2 levels deep, no sheet-inside-a-sheet.**

**4. Colour and visual noise — neutral is the evidence-backed choice.** `[K1 #4, #5]` (2–7): avoid
many colours or shades and complex backgrounds; `#6` foreground clearer than background; `#15, #16`
(2–11) animated hotspots distract and elements should not carry extraneous animation or sound. The
counter-argument — saturated colour and motion grab attention — is true and is the problem: salience
pulls the eye off the task `[K1 #15]`.
→ **Stock Material colour roles, no mascot, no illustration, no confetti; motion only for state
change, ≤ 200 ms.**

**5. Reading level (Turkish) — write for a decoder.** Turkish is a transparent orthography and formal
literacy starts in grade 1, so a 6-year-old is a slow decoder or pre-literate `[K14]`. Ateşman's index
tops out at *"90–100 = grade 4 and below"* `[K12]`, so it can only reject long sentences, never
certify child safety. Rule: one action per sentence, present tense, ≤ 6 words, numbers ≤ 10 spelled
out, none of our own vocabulary (*bütçe, program penceresi, allowlist, kapı, yetki, doğrulama* are
parent words). Our copy already breaks this:
`app/src/main/kotlin/dev/eytb/DenyTexts.kt:22-24` ends `OUTSIDE_SCHEDULE` with **"Program penceresi
dışındasın."**

| Situation | Today / bad | Good |
|---|---|---|
| Budget exhausted | "Bugünlük izleme süren doldu." (`DenyTexts.kt:18-20`) | "Bugünlük süre bitti. Yarın yine izleyebilirsin." |
| Outside schedule | "Şu an izleme saati değil… Program penceresi dışındasın." (`:22-24`) | "Şimdi izleme saati değil. Saat 17.00'de açılır." |
| Channel not allowed | "Bu video artık izinli listede değil." (`:26`) | "Bu video izinli kanallarda yok." |

**6. What kid apps get wrong — this is where the risk actually is.** In apps used by 160 children
aged 3–5, **only 20 % had no manipulative design features**: parasocial pressure, *fabricated time
pressure*, navigation constraints, attractive lures, purchase pressure, ad pressure — autoplay is
counted among those features `[K8]`. Accidental purchase is a regulator-level failure: the FTC's
2014 order made Apple refund ≥ $32.5 M for children's in-app charges and require explicit consent
`[K9]`. And a 6-year-old cannot feel time passing: at 4.5 the judgement of "how fast time went" tracks
emotion/arousal, not elapsed duration; only around 8–9 does it resemble adults' `[K11]`, and symbolic
progress indicators are flagged for the youngest `[K1 #35]`. Under-5 guidance centres on co-viewing
and non-fast-paced content `[K10]`.
→ **No autoplay, no post-video suggestion a child can hit, no purchase outside the PIN, and remaining
time as minutes *plus* a shrinking bar — never a bar alone.**

## Part 2 — Player layouts in the OSS clients

| | Skip interval | Auto-hide | Speed: taps from player | Gestures (default) | Player UI size |
|---|---|---|---|---|---|
| **NewPipe** | 10 s default, 5–30 s setting; **no on-screen ±button** (`settings_keys.xml:36,47-55`; centre is prev/play/next, `player.xml:545-590`) | **2000 ms** touch, 7000 dpad (`ui/VideoPlayerUi.java:103-104`) | **3**: tap → top-bar `1.0x` text button (`player.xml:210`) → inline `PopupMenu` item (`ui/VideoPlayerUi.java:194,213`) | double-tap L/R seek, 550 ms window (`gesture/BasePlayerGestureListener.kt:194`); vertical volume/brightness (`MainPlayerGestureListener.kt:71-112`); no pinch, no scrub drag | 3 943 lines `player/ui/*` + 831 `player.xml` |
| **WizeStream** | 10 s default, 5–30 s (`settings_keys.xml:46-64`); centre prev/prev-chapter/play/next-chapter/next (`player.xml:1033-1110`) | **2000 ms** / 7000 dpad (`player/ui/VideoPlayerUi.java:104-105`) | **3**, same top-bar speed text + popup (`player.xml:314`) | inherited NewPipe set + AB-repeat | 10 936 lines `player/ui/*` + 1 509 `player.xml` |
| **LibreTube** | 10.0 s default, user setting (`helpers/PlayerHelper.kt:266-272`); **visible** rewind/forward printing the increment (`exo_styled_player_control_view.xml:136,166`; `ui/views/CustomExoPlayerView.kt:558-573`) | **2000 ms**, ExoPlayer timeout disabled (`CustomExoPlayerView.kt:215,512-518,1469-1476`) | **4 on two nested surfaces**: tap → ⋮ options sheet → speed row → speed sheet (`CustomExoPlayerView.kt:612-622,908-912`; `PlaybackOptionsSheet.kt:38-48`) | double-tap seek (pref), vertical volume/brightness, pinch zoom (pref, `CustomExoPlayerView.kt:1293-1302`) | 2 300 lines `player/*` + 1 480 view + 333 layout |
| **Flow** | 10 s default, user setting (`PlayerGestureModifier.kt:58`, `PlayerPreferences.kt:2100`); prev/play/next + frame step, no ±button (`controls/PlayerTransportControls.kt:49-95`) | **3000 ms** (`screens/player/effects/PlayerControlsAutoHideEffects.kt:9`); optional idle strip, off by default (`PlayerIdleProgressStrip.kt:19-24`) | **2** *if* the `1×` pill is on — default **off** (`PlayerOverlayPreferences.kt:11`, `PlayerBottomBar.kt:216-222`, `VideoStageControls.kt:176`) | double-tap seek; 90 s drag-scrub, 2 s cancel, 5 s haptics (`PlayerDragGestures.kt:28-37`); vertical volume/brightness; hold-to-boost 0.5×→4× (`PlayerSpeedBoost.kt`); pinch zoom | 20 510 lines `ui/components/videoplayer` + 16 643 `ui/screens/player` |

Only LibreTube puts skip buttons on screen; everyone else makes seeking a gesture, and Flow's top bar
carries ten toggle icons (`controls/VideoPlayerTopBar.kt:170-345`).

### Recommended player — standard Material, no kid theme, ~250–300 Compose lines

**Controls visible** (auto-hide 3 s, Flow's value; 2 s is too fast for a slow tapper `[K1 #48]`):

- **Top row** — back at the start, one ellipsised title line (16 sp), nothing else. No cast, PiP,
  sponsorblock, queue or settings gear; set-and-forget belongs in parent settings.
- **Centre** — `−10 s` · play/pause (56–64 dp, the only oversized control) · `+10 s`, with the number
  drawn inside the icon (LibreTube's `seek_button_forward` shape) so the child reads "10", not an
  arrow. This is the evidence-backed part: an explicit button means skipping does not need a 550–800 ms
  double tap `[K1 #44]`, and it keeps the control off the edge `[#14]`.
- **Bottom row** — time pill that toggles to remaining on tap (`PlayerBottomBar.kt:190-201`), the
  scrub bar (full width, ≥ 32 dp vertical slop around it), then exactly two trailing items: **`1×`**
  and fullscreen.
- **Speed** — the `1×` pill is always shown, never conditional. One tap opens **one** sheet with six
  chips (0.75 / 1 / 1.25 / 1.5 / 1.75 / 2) plus reset: **2 taps, one surface, no nesting** — cheaper
  than all four clients above and it deletes their settings-page detour.
- **Hidden state** — nothing, by default; if the budget needs a presence, Flow's 2 dp idle progress
  line at the video's bottom edge, draw-only and not touchable (`PlayerIdleProgressStrip.kt:19-24`).
- **Gestures** — optional accelerators only. Double-tap seek and vertical-brightness may exist;
  **nothing may exist only as a gesture** — that single rule is most of the difference between a
  6-year-old and an adult succeeding.

Cost: scrim + tap-reveal 30, auto-hide effect 20, top row 40, transport 60, bottom row + slider 70,
speed pill + sheet 70, state wiring 40 → **≈ 280 lines**.

## Ne yapmayacağız

Kid-friendly-looking patterns the evidence does not support:

1. **Oversized "kid mode" targets (56–64 dp rows).** No guideline normalises a size; the framework asks
   for out-of-bounds tolerance and spacing `[K1 #52, #53]`. Same for **body type above the platform
   default** — there is a 14 pt floor, not a target `[K1 #7]`.
2. **Cartoon palette, mascot, illustrations, bubble shapes, jumbo-icon bottom bars.** Our evidence
   says *fewer* colours, simpler backgrounds, shorter labels `[K1 #4, #6]`; nothing recommends adding
   any of it, and it makes an adult's app worse.
3. **Animated hotspots, bouncing icons, reward characters, applause** `[K1 #15, #16, #33]`.
4. **Autoplay, "up next" cards, countdown-to-next.** Prolongation feature `[K8]`, against
   paediatric guidance `[K10]`.
5. **A dismissible time-up dialog with "Devam et".** Flow ships exactly that, unauthenticated
   (`references/flow/.../TimesUpScreen.kt:78-83,134-148`); the child is both the user and the
   dismisser of the limit.
6. **A bare progress bar as the only representation of time left** `[K1 #35]`, `[K11]`.
7. **In-app tutorials / first-run coach marks** `[K1 #38]`.
8. **Purchase or upgrade surfaces outside the PIN**, and a PIN dialog that remembers the last entry
   `[K9]`.
9. **Left/right, swipe, pinch and long-press wording in child copy** `[K1 #23, #41, #44]`, and
   long-press as the only route to anything (tap budget 5 s `[#48]`).
10. **A ten-icon player toolbar at 8 dp gaps.** 48 dp each does not save it: at a 10 mm aim error the
    neighbour is the target `[K1 #48, #53]`.

**Sources** (fetched 2026-12-12, indexed in the local `rk` corpus). `[K1]` Soni, Aloba, Morga,
Wisniewski, Anthony, *TIDRC framework*, IDC'19 — recommendation table with age bands. `[K2]` Anthony
et al., *Physical dimensions of children's touchscreen interactions*, IJHCS 128 (2019), abstract only.
`[K3]` *Children's interaction with touchscreen devices: validity of Fitts' law*, Hum. Behav. Emerg.
Technol. (2021-10-20), 30 children 4–10. `[K5]` Google, *Touch target size*, Android a11y help. `[K6]`
NN/g, *Touch Targets on Touchscreens*. `[K7]` W3C WAI mobile a11y TF, *Summary of Research on Touch/
Pointer Target Size*. `[K8]` Radesky et al., *Prevalence and
Characteristics of Manipulative Design in Mobile Applications Used by Children*, JAMA Netw Open
2022;5(7):e2217641. `[K9]` FTC press release, 2014-01, Apple ≥ $32.5 M refunds. `[K10]` AAP, *Media and
Young Minds*, Pediatrics 138(5):e20162591 (2016). `[K11]` Droit-Volet et al., Front. Psychol.
14:1160047 (2023). `[K12]` Ateşman, *Türkçede okunabilirliğin ölçülmesi*, Dil Dergisi 58:71–74 (1997),
bands via okunabilirlikindeksi.com. `[K14]` *The Role of Early Literacy Skills in Beginning to Read in
Turkish*, Participatory Educ. Research (2023-03-30).
