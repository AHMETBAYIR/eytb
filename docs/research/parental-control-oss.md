# Parental control in open source: what actually enforces, what it costs, and what eytb needs

Research date: 2026-12-12. Author: research sub-agent.
Scope: **one app** (an unofficial YouTube client with a parent-controlled mode), not a
whole-device parental suite.

Every claim below is tagged:

- `[src: path:line]` — read in a clone under `references/` (primary, verified).
- `[doc: URL]` — official Android/Google documentation (primary).
- `[fd: pkg]` — F-Droid index metadata (`index-v1.json`, downloaded 2026-12-12).
- `(inferred)` — my reading, not directly evidenced.

---

## TL;DR

1. **Almost none of what a parental-control app fights for applies to us.** These apps need
   `AccessibilityService` / overlays / `DevicePolicyManager` because they must police *someone
   else's* app. eytb renders its own feed: a channel allowlist, a Shorts ban and a time budget are
   filtering in our own data layer, with **zero** special permissions. The only genuinely cross-app
   requirement is "stop the child opening the official YouTube app".
2. **Device Owner is the only mechanism that can hide another app, block our uninstall, or pin the
   launcher — and it is practically unobtainable** for a normal install. Every serious project
   studied defaults to a non-DO path and treats DO as optional/advanced
   `[src: references/detoxdroid/.../AppSuspender.kt:18]`.
3. **Licensing is the hard constraint on velocity.** The two most instructive repos
   (DetoxDroid, Curbox) are **GPL-3.0**; the kiosk one is **AGPL-3.0**. Curbox's README explicitly
   claims that *porting, even to another language*, makes your project GPL-3.0-or-later
   `[src: references/curbox/Readme.md:142]`. Essentially all of it must be **read, not copied**.
   Only a handful are safely copyable: ScreenTime (**Unlicense**), Headwind MDM agent and Rethink
   (**Apache-2.0**), and Acutis (**MIT** on paper — but it ships no license file, so the notice
   cannot legally be reproduced yet).
4. **The interesting reusable asset is design knowledge, not code**: DetoxDroid's
   "budget window anchored at schedule open" semantics, its anti-clock-cheat `TrustedClock`, its
   Settings-tamper guard, and its bcrypt-in-Keystore PIN; Curbox's per-day limit arrays, its
   YouTube node-ID map, and its **two-app guard split** (a tiny Device-Owner companion protects the
   visible app). The clearest *anti-pattern* is Curbox's lock password: unsalted SHA-256 in plain
   SharedPreferences, which a 4-digit PIN survives for about a millisecond.
5. **Two things should change our scope**: (a) drop "uninstall protection" and "whole-device
   enforcement" from v1 — they require DO; (b) decide explicitly whether we care that the official
   YouTube app exists on the same phone. If yes, that is a separate, opt-in Android "escape guard",
   not the core product.

---

## Comparison table

| Project (repo) | License (SPDX) | Enforcement mechanism | Tamper resistance | What we'd borrow | Reusable code? |
|---|---|---|---|---|---|
| **DetoxDroid** `flxapps/DetoxDroid` | **GPL-3.0-only** `[fd: com.flx_apps.digitaldetox]` | `AccessibilityService` (window-state + scrolled) + `SYSTEM_ALERT_WINDOW` block/wait screens; optional **Device Admin → Device Owner** for `setApplicationHidden`; **Shizuku** shell to suspend apps; grayscale via `WRITE_SECURE_SETTINGS` | Best-in-class for non-DO: bcrypt(12) passphrase in `EncryptedSharedPreferences`, `TrustedClock` (clock-cheat), settings-tamper guard that kicks the child out of Settings, boot receiver, watchdog | The whole *policy shape*: groups + schedule rules + budget window + steps (wait / gray / lock / scroll-break); the tamper guard; the trusted clock | **No.** Read-only. |
| **Curbox** `nethical6/curbox` (aka `curbox-app/curbox-android`) | **GPL-3.0-or-later** `[src: references/curbox/Readme.md:140]` | `AccessibilityService` (`typeAllMask`) + custom UI-hiding overlay with a small scripting DSL; Room for usage; JSON-in-DataStore for config; **no INTERNET permission** | No PIN in the main app (self-control threat model), but a **second app**, `neth.iecal.curbox.antiuninstall`, takes Device Owner and enforces the real lock: `setUninstallBlocked`, `setUserControlDisabledPackages` (no force-stop), `DISALLOW_SAFE_BOOT`, ADB off; password = **unsalted SHA-256 in plain SharedPreferences** `[src: …/antiuninstall/…/Lock.kt:22,81-83]` | The **YouTube-specific** part: reel/short detection scripts keyed by `com.google.android.youtube:id/...`, "hide feed, allow search results", per-day limit arrays; the **two-app guard split** | **No** (and the author says porting still taints you) |
| **WebView Kiosk** `nktnet1/webview-kiosk` | **AGPL-3.0-or-later** `[src: references/webview-kiosk/README.md:105]` | Real Device Owner via **Shizuku/shell** (`settings put secure user_setup_complete 0` + `dpm set-device-owner`) or managed-device provisioning; `startLockTask` + `setLockTaskPackages` | DO is genuine lock-down: allowlist, status bar, no exit | The one-time-DO activation recipe; the honest warning that lock task ≠ screen pinning | **No — worst case license.** |
| **Headwind MDM agent** `h-mdm/hmdm-android` | **Apache-2.0** `[src: references/hmdm-android/LICENSE:1]` | Full DPC: `PROVISIONING_MODE_FULLY_MANAGED_DEVICE`, kiosk launcher, policies pushed by a server | DO-grade (device-wide) | How a *server* models policies and pushes them; `AppRestrictionUpdater` | **Yes**, with NOTICE + attribution |
| **ScreenTime** `markusfisch/ScreenTime` | **Unlicense (public domain)** `[src: references/screen-time-fisch/UNLICENSE:1]` | `PACKAGE_USAGE_STATS` measurement only; **no enforcement** | n/a — not its job | Minimal, correct usage ledger schema (`screen_events(_from,_duration)`) `[src: .../Database.kt:193]` | **Yes**, freely |
| **Dhizuku** `iamr0s/Dhizuku` | **GPL-3.0-only** `[fd: com.rosan.dhizuku]` | Proxies an *existing* Device Owner's powers to other apps | None of its own | Confirms DO powers can be shared, not manufactured | No |
| **PlugBrain** `msbelaid/PlugBrain` | **GPL-3.0-only** `[fd: app.plugbrain.android]` | `AccessibilityService` + `SYSTEM_ALERT_WINDOW` + `PACKAGE_USAGE_STATS` (manifest-verified) | Math-challenge delay before opening a blocked app | "Earned access" friction as a release valve | No |
| **Acutis Firewall** `phasnox/acutis_firewall_android` | MIT **stated in README only** — *no LICENSE file in repo* `[src: …/README.md:182]` | `VpnService` local DNS blocklist + daily limits; `BIND_DEVICE_ADMIN` for uninstall friction | Device-admin registration blocks uninstall until deactivated; optional DO for "genuinely unremovable" | Its honest public write-up of what a non-DO child can still do | Yes (MIT), but **get the license text first** |
| **Rethink** `celzero/rethink-app` | **Apache-2.0** `[src: LICENSE]` | `VpnService` firewall/DNS | n/a | Proof that VPN-based filtering is a whole-device instrument | Yes, but oversized for us |
| **Sentry** `x13a/Sentry` | **GPL-3.0-only** `[fd: me.lucky.sentry]` | `DeviceAdminReceiver` + notification listener; "enforce security policies" | Ships device-admin hardening checks (manifest + summary only; behaviour not read) | Anti-tamper checklist ideas | No |
| **NextDNS Manager** `doubleangels/nextdnsmanager` | **GPL-3.0-only** `[fd: com.doubleangels.nextdnsmanagement]` | **Control plane only** — configures a cloud DNS profile; no on-device enforcement | Server-side | The "parent device = control plane, child device = data plane" split | No |

Not studied in depth (surveyed, real, but no source read): `cr1437/Shizako` (Apache-2.0, Shizuku
privilege shim), `siesta5787/kid-phone-server` (GPL-3.0, self-hosted admin server for DO phones),
`marcus67/little_brother` (GPL-3.0, Linux/Android family time), `TristanIsrael/NSParentalControl`
(GPL-3.0). They are listed so the next researcher does not re-discover them.

---

## 0. Scope and method

**Question.** For a single app that shows YouTube content under a parent's rules, which
enforcement mechanisms are actually needed, which are over-engineering, and what may we legally
copy?

**Discovery.** Not from memory. I ran `rk doctor` and `rk search` (github + browser backends), then
queried GitHub's `topic:parental-control`, `topic:screen-time`, `topic:app-blocker`,
`topic:digital-wellbeing`, `topic:kid-mode`, `topic:device-owner`, `topic:device-policy-manager`,
`topic:accessibility-service`, then cross-checked every candidate against the **F-Droid index**
(5 116 apps, `license` + `sourceCode` per app), then cloned the six most instructive.

A finding about the search landscape itself: `rk search`'s general/browser backend returns almost
exclusively commercial SEO pages ("9 Best Parental Control Apps for Android, Tested in 2026") for
this topic. The productive sources were the GitHub API and the F-Droid index; the SEO pages were
treated as noise and discarded, and no claim here rests on one.

**Why F-Droid as the cross-check.** Its index carries a per-app `license` field written by the
maintainer in the build recipe, i.e. an independent second opinion on the SPDX id. I used it to
separate `-only` from `-or-later` (the LICENSE file alone cannot tell you: GPLv3's own appendix
contains the words "or any later version", so counting that phrase is a trap — I checked).

**Falsifiers.** If DO were obtainable without a computer/factory reset, the recommendation flips
towards kiosk. If a channel allowlist could be enforced on the official YouTube app without
accessibility, the "escape guard" disappears. Neither held (see §6).

**Out of scope.** YouTube API/ToS compliance of an unofficial client (`NewPipe`/`Piped` are already
in `references/` for that thread), and iOS (no comparable API surface at all).

---

## 1. The one distinction that decides everything: in-app vs cross-app

Every mechanism below exists to answer the question *"how do I stop a third-party app from doing
something?"*. eytb answers a different question: *"what does my own renderer draw?"*

| Requirement | Needs Android permission? | Where it lives |
|---|---|---|
| Channel allowlist, hide Shorts, filter search results, max video length | **No** | our data/UI layer |
| Daily time budget, schedule windows | **No** (own foreground time) | our process + local DB |
| PIN-gated parent mode | **No** | our app (Keystore) |
| Block *another* app (official YouTube, browser) | accessibility / usage-stats+overlay / DO | Android only |
| Block our own uninstall | **DO only** | Android only |
| Lock the child into our app | **DO only** (real lock task) | Android only |

The three bottom rows are exactly the rows where the reviewed projects spend most of their code —
and they are the rows we can defer. This is the central finding: **the hard part of the domain is
not the hard part of our product.**

---

## 2. Enforcement mechanisms, source by source

### 2.1 AccessibilityService — the workhorse

Three of the studied apps use it as the primary enforcement surface.

DetoxDroid subscribes to window-state and scroll events and needs window content to judge what is
in front:

```xml
<!-- references/detoxdroid/app/src/main/res/xml/accessibility_service_config.xml -->
android:accessibilityEventTypes="typeViewScrolled|typeWindowStateChanged"
android:accessibilityFlags="flagDefault|flagRequestFilterKeyEvents|flagReportViewIds"
android:canRetrieveWindowContent="true"
android:notificationTimeout="100"
```

The service's event handler is a dispatch table over event types — content changes go to the website
monitor, scrolls feed the doom-scroll breaker and the usage tracker, window-state changes go through
the tamper guard first and only then to the "app opened" logic
`[src: references/detoxdroid/.../DetoxDroidAccessibilityService.kt:434-479]`.

Two things are worth stealing conceptually:

1. **Focus is not reliable from events alone.** A screenshot preview or an edge panel from another
   package steals focus, and closing it returns to the app underneath *with no event*. DetoxDroid
   therefore polls `focusedApp()` after the windows "hold still" (`checkLockedAppInFront`,
   `[src: .../DetoxDroidAccessibilityService.kt:490-520]`). Anyone building a foreground-dependent
   budget needs this correction or the counter leaks.
2. **Node identity is app-version-specific.** Curbox maintains a hardcoded map of YouTube view IDs,
   including the ReVanced and Morphe forks:

```kotlin
// references/curbox/app/src/main/java/neth/iecal/curbox/hardcoded/ReelAppConfig.kt:276
"com.google.android.youtube" to ReelAppData(
    scriptSource = youtubeScript("com.google.android.youtube"),
    ...
"app.revanced.android.youtube" to ReelAppData(...),
"app.morphe.android.youtube" to ReelAppData(...),
```

and its script reads the channel name off the Shorts player so it can count per author:

```kotlin
# references/curbox/.../ReelAppConfig.kt:119-121
channel = page.find(descContains="Go to channel")
author = "?"
if channel != null and channel.desc != null { author = channel.desc }
```

This is the strongest evidence for a general point: **filtering inside someone else's YouTube app
is possible but is a permanent maintenance tax on private view IDs.** We would only pay it if we
chose to police the official app instead of replacing it.

### 2.2 Overlay / blocking activity

Both DetoxDroid and Curbox draw their own screen over the blocked app: a full-screen overlay
service with `SYSTEM_ALERT_WINDOW`, or a `WaitBeforeOpeningActivity` /
`DeviceAdminRevokedWarningActivity` launched on top
`[src: references/detoxdroid/app/src/main/AndroidManifest.xml:88-112]`. DetoxDroid deliberately uses
`launchMode="singleInstance"` so dismissing the screen returns to the *held-back app*, not to a
random DetoxDroid screen.

Curbox goes further and draws **holes** in the overlay to keep parts of the UI usable — a
"hide the feed, keep the search results" mode:

```kotlin
// references/curbox/.../UiHiderSamples.kt:162-201 (id = "yt_video_everything_except_results")
feed = null
for list in findAll(id="com.google.android.youtube:id/results") { if list.visible { feed = list } }
...
draw(feed.left, feed.top, feed.width, holeTop - feed.top)
```

Conceptually this is what our renderer does for free with a `filter {}`.

### 2.3 Device Admin vs Device Owner — two very different powers

`DeviceAdminReceiver` alone is *weak*: it makes uninstall require deactivating the admin first
`[doc: developer.android.com/work/device-admin — "To uninstall an existing device admin app, users
need to first unregister the app as an administrator."]`, and it gives you an `onDisableRequested`
hook to show a scary warning `[src: .../DetoxDroidDeviceAdminReceiver.kt:78-87]`. Nothing more.

Device **Owner** is what actually enforces:

```kotlin
// references/detoxdroid/.../DetoxDroidDeviceAdminReceiver.kt:33-42
fun setUninstallBlocked(context: Context, blocked: Boolean) {
    if (!isGranted(context)) return          // isGranted == isDeviceOwnerApp(...)
    dpm.setUninstallBlocked(null, context.packageName, blocked)
}
```

confirmed by the framework reference: `setUninstallBlocked` "can be called by a device owner,
profile owner, or by a delegate given the DELEGATION_BLOCK_UNINSTALL scope"
`[doc: developer.android.com/reference/android/app/admin/DevicePolicyManager#setUninstallBlocked]`.
So does `setApplicationHidden` (hides an app from the launcher and blocks launching it) and
`setLockTaskPackages` `[doc: same page]`.

DetoxDroid's own code documents the ladder and its cost:

```kotlin
// references/detoxdroid/.../DisableAppsFeature.kt:52-54, 113-116
enum class DisableAppsMode { DEACTIVATE, BLOCK, SUSPEND }
...
* How a locked app is kept out of reach. By default [DisableAppsMode.BLOCK], because
* [DisableAppsMode.DEACTIVATE] requires the DEVICE_ADMIN permission, which has to be granted by
* the user from the computer using adb.
```

and the Shizuku path exists precisely because DO is out of reach:

```kotlin
// references/detoxdroid/.../AppSuspender.kt:15-20
* Suspends and releases apps through the package manager's shell interface, over Shizuku.
* A suspended app is greyed out in the launcher and cannot be started: the system shows a dialog
* instead. Unlike deactivating an app it needs no device owner, which most phones cannot give,
```

That last comment — *"which most phones cannot give"* — is the single most important sentence in
this whole corpus.

### 2.4 How DO is actually obtained (and why it is a trap)

WebView Kiosk ships the cleanest description of the only two routes:

```kotlin
// references/webview-kiosk/.../activation/OwnerActivation.kt:113-137
val original = settings("get", "secure", "user_setup_complete").requireSuccess()
...
if (original == "1") {
    restoreSetup = true
    settings("put", "secure", "user_setup_complete", "0").requireSuccess()
    refresh()
}
val result = command(listOf("dpm", if (profileOwner) "set-profile-owner" else "set-device-owner", ...))
```

It runs through **Shizuku** (shell UID), which itself requires ADB pairing or root, and it needs a
private-API `forceUpdateUserSetupComplete` for the workaround. The managed path is the other route:
`PROVISIONING_MODE_FULLY_MANAGED_DEVICE` during first-boot provisioning
`[src: references/hmdm-android/.../ui/MdmChoiceSetupActivity.java:111]`, i.e. factory reset +
QR/NFC.

DetoxDroid reduces it to a shell script the parent runs once from a computer:

```bash
# references/detoxdroid/install/install_linux.sh:71-72
platform-tools/adb shell pm grant com.flx_apps.digitaldetox android.permission.WRITE_SECURE_SETTINGS
platform-tools/adb shell "dpm set-device-owner com.flx_apps.digitaldetox/.system_integration.DetoxDroidDeviceAdminReceiver"
```

**Verdict for us:** DO is a *documented advanced setup*, never a requirement. Note it also silently
breaks things (DetoxDroid has to re-enable the system backup service after taking ownership,
`[src: .../DetoxDroidDeviceAdminReceiver.kt:44-65]`).

### 2.5 UsageStats polling

`PACKAGE_USAGE_STATS` is a *user-granted* special access, not a runtime permission: "declaring the
permission implies intention to use the API and the user of the device still needs to grant
permission through the Settings application" `[doc: developer.android.com/reference/android/app/usage/UsageStatsManager]`.
PlugBrain is the studied app that combines it with accessibility. As sole enforcement it is weaker
than accessibility (granularity is seconds and it does not stop playback), so for a cross-app guard
I would not choose it.

For *our own* app it is unnecessary — we know when we are foreground.

### 2.6 VPN / DNS filtering

`VpnService` is a whole-device instrument: "There can be only one VPN connection running at the same
time. The existing interface is deactivated when a new one is created" and "User action is required
the first time an application creates a VPN connection"
`[doc: developer.android.com/reference/android/net/VpnService]`. Acutis (`VpnService` +
`BIND_DEVICE_ADMIN`) and Rethink (pure `VpnService`) both use it; NextDNS Manager is control-plane
only.

For eytb this is a **trap**: filtering at the DNS layer cannot express "this channel is allowed".
Blocking `youtube.com`/`googlevideo.com` kills our own client as well, and taking the single VPN slot
breaks any other VPN the family uses. Content filtering is the one requirement we genuinely do
**not** inherit.

### 2.7 Lock task / kiosk

Lock task mode is the only "child cannot leave" primitive, and it is DPC-gated: "Only apps that have
been allowlisted by a device policy controller (DPC) can run when the system is in lock task mode",
and the docs are explicit that screen pinning is **not** a substitute because "the person using the
device can exit the mode whenever they want"
`[doc: developer.android.com/work/dpc/dedicated-devices/lock-task-mode]`. WebView Kiosk implements
it with `setLockTaskPackages` + `startLockTask`
`[src: references/webview-kiosk/.../DeviceOwnerManager.kt:372]`,
`[src: .../utils/lockTaskUtils.kt:305-310]`.

---

### 2.8 The two-app guard split (the most transferable architectural idea)

Curbox solves "DO is unobtainable and my app is the one being tampered with" by splitting into two
apps: the visible blocker, and a tiny `antiuninstall` companion that is the Device Owner and lends
its rights to the main app:

```kotlin
// references/curbox/antiuninstall/.../Protection.kt:57-62 (doc comment)
 * While locked, blocks uninstalling, force stopping and clearing Curbox and this app, starting
 * in safe mode, erasing the phone from Settings, other users, and USB debugging if the user
 * chose that. Lifts all of it while unlocked. Lends Curbox this app's rights either way.
```

with the rights handed over only after a signature check (`isTrustedCurbox` compares signing
certificates, `[src: …/Protection.kt:42-51]`) and a developer-signed, one-time "escape key" for
support (`[src: …/antiuninstall/…/EscapeKey.kt:13-24]`).

Two consequences for us: (1) if we ever want DO powers, the DO does **not** have to live in the app
the child uses — a companion guard is a cleaner blast radius; (2) the escape-key idea (a
support-issued, per-device, single-use unlock) is a better answer to "parent forgot the PIN" than
either a hard reset or a fail-open policy.

---

## 3. Tamper resistance: what works, what is theatre

| Attack (by the child) | Best non-DO answer | Verdict |
|---|---|---|
| **Force-stop the app** | Without DO: device admin greys out Force stop in Settings (vendor claim, `[src: …/acutis README.md:70]` — unverified) + watchdogs + boot receiver. With DO: `dpm.setUserControlDisabledPackages` stops it outright `[src: …/curbox/antiuninstall/…/Protection.kt:77-86]`. None of it makes the app unkillable — Curbox says so plainly: "None of these make the app truly un killable, they only make it very hard to kill and quick to recover" `[src: references/curbox/.../ServiceProtectionConfig.kt:5]` | Friction only. For us: dying is *fail-closed* (no app → no video), so this matters much less than for a device blocker. |
| **Turn off accessibility in Settings** | Two independent tricks. (a) *Guard the screen*: DetoxDroid recognises Settings/package-installer windows and fires `GLOBAL_ACTION_BACK` + `GLOBAL_ACTION_HOME`, then shows a warning `[src: .../CommitmentPasswordTamperGuard.kt:77-97]`, matching a hardcoded OEM Settings package list `[src: .../CommitmentPasswordTamperGuard.kt:36-49]`. (b) *Turn it back on*: with `WRITE_SECURE_SETTINGS` (one `pm grant`), write `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` and `ACCESSIBILITY_ENABLED` directly `[src: .../AccessibilityServiceController.kt:10-16,50-67]`; Curbox's guard does the same `[src: …/antiuninstall/…/Protection.kt:118-146]` | (b) is the better half: silent self-healing, no OEM list. Both are fragile and a Play-policy minefield. |
| **Uninstall** | Only `setUninstallBlocked` (DO). Device admin adds one "deactivate first" step `[doc: device-admin page]`. DetoxDroid is honest: "Without the device admin DetoxDroid can be uninstalled" `[src: .../CommitmentPasswordFeature.kt:512]` | Hopeless without DO. Do not promise it. |
| **Change the system clock to reset a budget / skip a lockout** | `TrustedClock`: within one boot follow `SystemClock.elapsedRealtime` (immune to wall-clock changes); across reboots anchor on the wall clock *minus accumulated offsets*, and never move backwards `[src: .../util/TrustedClock.kt:11-20,56-70]`, fed by an `ACTION_TIME_CHANGED` receiver `[src: .../ClockChangedReceiver.kt:12-15]` | Works, offline, cheap. **Borrow the idea.** |
| **Reboot** | `RECEIVE_BOOT_COMPLETED` + re-arm `[src: references/detoxdroid/app/src/main/AndroidManifest.xml:56-58]` | Works for a normal app. |
| **Safe mode** | Nothing outside DO. With DO, `UserManager.DISALLOW_SAFE_BOOT` blocks it — and the code says why it is needed: "Safe mode skips downloaded apps, so neither Curbox nor this guard would run there" `[src: …/curbox/antiuninstall/…/Protection.kt:88-89]` | Hopeless without DO. Accept, document. |
| **Clear app storage** | Acutis claims "clearing storage over adb is detected" `[src: …/README.md:70]` (not verified) | Only meaningful with a server-side or DO-side copy of the policy. |
| **Factory reset** | With DO: `DISALLOW_FACTORY_RESET` from Settings, but Curbox's comment is honest about the limit — "A reset from recovery mode can't be blocked" `[src: …/Protection.kt:89-90]`. The same block handles safe mode and extra users (`DISALLOW_ADD_USER`, `DISALLOW_USER_SWITCH`, `[src: …/Protection.kt:87-101]`). Without DO: nothing. | Out of scope. |
| **Turn on USB debugging / ADB** | Curbox optionally flips the global ADB setting as part of the same lock (`blockAdb` flag, `[src: …/antiuninstall/…/Lock.kt:37-44]`) — needs `WRITE_SECURE_SETTINGS`, not DO | Works, but the child can hold Vol-Down at boot; treat as speed bump. |

The pattern: **non-DO tamper resistance is a real but bounded set of three primitives** —
(1) device-admin friction on uninstall/force-stop, (2) a self-defending accessibility service,
(3) a monotonic clock. Everything stronger is DO.

---

## 4. Gating the parent UI

**DetoxDroid is the good example.** A "commitment password" hashed with bcrypt cost 12 and stored
in an `EncryptedSharedPreferences` file whose master key lives in `AndroidKeyStore`:

```kotlin
// references/detoxdroid/.../features/CommitmentPasswordFeature.kt:400
val hash = BCrypt.hashpw(password, BCrypt.gensalt(12))
// ...:415-417
val hash = getEncryptedPrefs(context)?.getString(KEY_PASSWORD_HASH, null) ?: return false
val valid = BCrypt.checkpw(password, hash)
```

and the Keystore wrapper is written defensively — Tink keys and Keystore keys can drift apart, so an
undecryptable store is *discarded* rather than crashing `[src: .../data/EncryptedPrefs.kt:11-26,50-66]`.
Session unlocking, attempt counters, a recovery worker and a lockout all sit on top
`[src: .../CommitmentPasswordFeature.kt:42-60,452-477]`.

Three lessons, one of which is a **bug class to avoid**:

1. bcrypt/argon2 + Keystore-wrapped store is the right shape; never store a PIN in plain `SharedPreferences`.
2. Rate-limit attempts with the *monotonic* clock, otherwise "change time forward" defeats the lockout
   (DetoxDroid routes its lockout through `TrustedClock`, `[src: .../TrustedClock.kt:11-14]`).
3. **Fail-closed, not fail-open, when the credential store is lost.** Discarding an unreadable store
   is correct for DetoxDroid *because it also keeps the device admin*; if the only copy of "is this
   the parent?" is the discarded store, discarding it silently hands the device to the child. Our
   design must make "no PIN on record" mean **locked**, with a parent-held recovery code, not
   "unlocked".

**Negative examples are instructive.** The main Curbox app (1.7k★; its README claims millions of
users; on Play and F-Droid) has **no parent gate at all** — no PIN, no password, no biometrics. Same
for PlugBrain, whose release valve is a maths challenge and which is aimed at the user, not at a
parent (per its listing). That is coherent: their threat model is **self-binding**, not an
adversarial other person. Code borrowed from that family silently imports the wrong threat model.

Curbox *does* grow a real lock — in a **separate companion app** (`antiuninstall/`), and this is the
concrete insecure-credential pattern the brief asked for:

```kotlin
// references/curbox/antiuninstall/src/main/java/neth/iecal/curbox/antiuninstall/Lock.kt:22, 43, 81-83
private fun prefs(context: Context) = context.getSharedPreferences("lock", Context.MODE_PRIVATE)
...
.putString(KEY_PASSWORD, if (mode == Mode.PASSWORD) hash(password) else "")
...
private fun hash(password: String): String =
    MessageDigest.getInstance("SHA-256").digest(password.toByteArray())
        .joinToString("") { "%02x".format(it) }
```

Why this is unsafe, precisely: **no salt** (identical PINs ⇒ identical hashes; a precomputed table
covers all 4–6 digit PINs), **no work factor** (one SHA-256 is nanoseconds, so the search space is
trivially exhausted offline), and **not Keystore-wrapped** (the file is readable by anything that can
read app-private storage — root, a debug build, a backup). It is compared with `==`, and there is no
attempt counter on the password path (`[src: .../Lock.kt:52-53]`). For a parental lock whose adversary
holds the device, this is a lock made of paper.

So: I found **no plaintext PIN** in any studied repo. The two real-world failure modes are
(a) fail-open-on-store-loss and (b) fast, unsalted hashing that looks like security in review. Both
are cheap to avoid: a slow KDF (bcrypt/argon2id), a per-install salt, and a fail-closed policy.

---

## 5. Data models: concrete shapes

### 5.1 DetoxDroid — groups, schedule rules, budget windows

A rule group is a named set of subjects plus a schedule and a set of "steps":

```kotlin
// references/detoxdroid/.../rules/RuleGroup.kt:102-136
var name: String
var isEnabled: Boolean
var budgetMs: Long            // NO_BUDGET = -1
var budgetPeriod: BudgetPeriod // HOUR | DAY
var waitBeforeOpeningMs: Long
var grayAfterMs: Long
var scrollBreakAfterMs: Long
var locks: Boolean
```

Schedules are a compact string, human-readable and trivially serialisable:

```kotlin
// references/detoxdroid/.../feature_types/SupportsScheduleFeature.kt:89-107
data class FeatureScheduleRule(val daysOfWeek: List<DayOfWeek>, val start: LocalTime, val end: LocalTime)
// "MONDAY|TUESDAY|WEDNESDAY,00:00,08:00"; end < start means it spans midnight
```

The subtle, genuinely valuable idea is the **budget window**: a 30-minute budget on a group that is
only *on* between 10:00 and 22:00 does not count what was watched at breakfast — the window opens
when the schedule opens, not at midnight:

```kotlin
// references/detoxdroid/.../rules/BudgetWindow.kt:9-14
* The stretch of time a group's budget is counted over. It is not the calendar day: a budget of
* "30 minutes between 10:00 and 22:00" starts counting at 10:00, so what was used at breakfast,
* when the group was not even on, does not count against the evening.
```

And the conflict rule when several groups cover one app is stated explicitly: "an app locks when any
covering group locks it, waits for the longest wait, turns gray when any group says so, and gets its
scroll break at the shortest time" `[src: .../rules/Rules.kt:27-33]`. That is a complete, testable
composition semantics we would otherwise have to invent.

### 5.2 Curbox — per-weekday limits, JSON config, Room ledger

```kotlin
// references/curbox/.../data/models/AppBlocker.kt:53-71
data class AppTimeConfig(...)          // allowed hours as intervals
data class AppUsageConfig(... val dailyLimits: LongArray = LongArray(7) { 0 })  // 0=Sunday
```

Config objects are Gson blobs inside `DataStore` (`[src: .../utils/DataStore.kt:50-71]`), while usage
is a Room table keyed by `(date, packageName)` with an hourly histogram string:

```kotlin
// references/curbox/.../data/db/AppUsageEntity.kt
@Entity(tableName = "app_usage_stats", primaryKeys = ["date", "packageName"])
data class AppUsageEntity(val date: String, val packageName: String, val totalTime: Long = 0L, val hourlyUsage: String, ...)
```

### 5.3 ScreenTime — the minimal honest ledger

One table, no policy, no app names: `screen_events(_id, _from, _duration)`
`[src: references/screen-time-fisch/app/src/main/kotlin/.../database/Database.kt:193-196]`, queried
through an interval merger. If we only need "how long was the app in the foreground today", this is
enough, and the code is public domain.

### 5.4 Server-driven (Headwind MDM) and control-plane-only (NextDNS)

Headwind's agent reads a JSON policy bundle from its server and applies it through `DevicePolicyManager`
(`AppRestrictionUpdater`), i.e. the parent device is a web console, not an app. NextDNS Manager is
purely a config client. **Neither solves local-first sync**; the closest OSS attempt is
`kid-phone-server` (self-hosted parent UI for a DO phone), still server-dependent.

### 5.5 Multi-child / multi-profile

None of the local-first projects model multiple children: DetoxDroid and Curbox are
single-owner-by-construction ("rule groups" are *our* categories, not *our kids*). Curbox ships a
sync **seam** but no sync: `data/sync/SyncProvider.kt` defines `signUp`/`signIn`/
`sendPasswordReset` and the only implementation returns `unsupported()`
`[src: references/curbox/.../data/sync/SyncProvider.kt:125-130]`, which is why it can claim "fully
offline" and still grow a cloud later. Only the MDM-shaped projects (Headwind, `kid-phone-server`) do
profiles, and they do it with server users. **We should assume we are inventing the multi-child
model**, and the cheapest correct one is a list of policy documents keyed by profile id, all on one
device, exported as a file/QR.

---

## 6. Android floor and distribution reality

**Works in a normal sideloaded app, no special setup:**

- own-UI filtering, own time accounting, own PIN gate;
- `SYSTEM_ALERT_WINDOW` (user toggle), `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`;
- `PACKAGE_USAGE_STATS` (user toggle in Settings) `[doc: UsageStatsManager]`;
- `AccessibilityService` (user enables it manually; the *system* can disable it at will).

**Works but is a one-time computer/ADB job:**

- `WRITE_SECURE_SETTINGS` via `pm grant` (DetoxDroid uses it for grayscale) `[src: install_linux.sh:71]`;
  with it, an app can also **silently re-enable its own accessibility service** and flip the global
  ADB toggle off `[src: .../AccessibilityServiceController.kt:10-16]`;
- `dpm set-device-owner` `[src: install_linux.sh:72]`, or via Shizuku
  `[src: webview-kiosk/.../OwnerActivation.kt:113-137]`;
- suspending other apps via Shizuku `[src: detoxdroid/.../AppSuspender.kt:15-20]`.

**Requires Device Owner (factory reset or the ADB route above):**

- hiding/disabling another app, blocking our own uninstall, real lock task, blocking safe mode,
  global HTTP proxy / always-on VPN.

**One-time DO caveat worth recording:** taking ownership has side effects — Android turns off the
system backup service for a DO and DetoxDroid has to re-enable it explicitly
`[src: .../DetoxDroidDeviceAdminReceiver.kt:44-65]`.

**Play policy vs sideload.** Google restricts accessibility use: apps targeting Android 12+ must
complete a declaration form, and "autonomous" automation is prohibited while *deterministic,
rule-based* automation ("if trigger X, perform action Y") is allowed
`[doc: support.google.com/googleplay/android-developer/answer/10964491]`. Curbox ships on Play and
F-Droid with an accessibility-based blocker, and DetoxDroid ships on F-Droid only. Since we would
sideload, Play policy is a **distribution-strategy risk, not an engineering blocker** — but it also
means an accessibility-based escape guard would make a future Play listing hard, and that should
inform where the guard sits in the architecture (optional module, off by default).

---

## 7. License analysis

### 7.1 The distinction that matters

- **Reading a repo to learn architecture is always fine.** Copyright protects expression, not ideas,
  algorithms, data-model shapes or API usage. Nothing in §2–§5 is encumbered.
- **Copying code is a licensing event.** GPL-2.0/3.0 code makes our whole distributed app GPL;
  AGPL-3.0 adds §13 so that *network users* must be offered the source; Apache-2.0/MIT/BSD are
  permissive (attribution only); Unlicense/CC0 are public domain.
- **Rewriting in another language does not launder GPL.** A line-by-line translation is a derivative
  work. Curbox's maintainer states the same position in the README: *"If you use, adapt or port any
  of it, even into another language or platform, your project must also be released under
  GPL-3.0-or-later with its source code available"* `[src: references/curbox/Readme.md:142]`. That is
  the author's assertion, not statutory text — but the safe engineering rule is the same.
- **Comments, doc prose and resource strings are copyrightable too.** Paraphrasing DetoxDroid's
  excellent comments into our code is fine; pasting them is not.

### 7.2 Per project

| Project | SPDX (verified) | If we copied code into eytb |
|---|---|---|
| DetoxDroid | `GPL-3.0-only` — GPLv3 text, no "or later" grant in README or headers; F-Droid agrees | eytb becomes GPL-3.0-only, source must be offered to every recipient |
| Curbox | `GPL-3.0-or-later` — README states it explicitly | eytb becomes GPL-3.0 (v3 satisfies "or later"); source required |
| WebView Kiosk | `AGPL-3.0-or-later` | GPL + §13 network clause; worst option for anything that might get a backend |
| Headwind MDM agent | `Apache-2.0` | keep LICENSE + NOTICE, state changes; patent grant included; fine for a closed app |
| ScreenTime | `Unlicense` (public-domain dedication) | no obligations at all; keep the notice as courtesy |
| Acutis Firewall | MIT **but no LICENSE file in the repo** — only a README sentence | MIT requires shipping the copyright notice + permission text; we cannot comply until the author provides it. Ask before copying. |
| Rethink | `Apache-2.0` | as Apache above |
| PlugBrain, Sentry, Dhizuku, NextDNS Manager | `GPL-3.0-only` | as GPL above |

### 7.3 The trap inside the most useful repo

The single most useful artefact for a YouTube-scoped blocker is Curbox's node-ID scripts — and it is
the *most* encumbered code in the corpus (GPL-3.0-or-later, explicit anti-porting statement). The
facts it encodes are not protected: `com.google.android.youtube:id/reel_recycler` is an observable
property of Google's app, not Curbox's expression. **A clean-room script of our own, written against
observed node IDs, is legitimate; copying their DSL text, their comments or their helper structure is
not.** Record in `docs/research/` when we infer something *from* a GPL repo so provenance is auditable.

### 7.4 The pre-existing `references/` (already in the repo before this task)

These are the YouTube-client side and they constrain the product just as hard:

| Repo | License | Consequence |
|---|---|---|
| `TeamNewPipe/NewPipe` | GPL-3.0-or-later `[src: references/newpipe/README.md:151]` | any client built on it is GPL |
| `TeamNewPipe/NewPipeExtractor` | GPL-3.0 | same |
| `TeamPiped/Piped-Backend` | AGPL-3.0 `[src: references/piped-backend/LICENSE:1]` | §13 obligations if we ever self-host it |
| `LuanRT/YouTube.js` | MIT `[src: references/youtubei-js/LICENSE:1]` | the only permissive option in the set |

**Practical policy for this repo (proposal):** eytb's own code stays license-clean by default; GPL
dependencies are a product decision made once, explicitly, and recorded as an ADR — because choosing
NewPipe means eytb is GPL, forever, and that decision should not be made by accident in a `build.gradle`.

---

## 8. eytb için öneri

### 8.1 Çekirdek karar

**Politika motoru uygulamanın içinde; sistem izinleri yalnızca "kaçış" senaryosu için.**

Çocuğun gördüğü akışı biz çiziyoruz. Bu yüzden kanal allowlist'i, Shorts yasağı, arama filtresi ve
günlük süre bir *filtre/ledger* problemi; engelleme (blocking) problemi değil. Bu, ürünün %90'ını
izin istemeyen, platformdan bağımsız (Flutter/web dâhil) kod hâline getirir.

### 8.2 Üç katman, artan maliyetle

| Katman | Ne yapar | Maliyet | Varsayılan |
|---|---|---|---|
| **L0 — in-app** | Tüm politika: kanal allowlist, Shorts yok, arama filtresi, süre bütçesi, saat pencereleri, PIN'li ebeveyn modu | 0 izin, 0 sistem API'si | **açık, zorunlu** |
| **L1 — escape guard (Android, opsiyonel)** | `AccessibilityService` ile `com.google.android.youtube` / tarayıcı öne geldiğinde BACK+HOME + "bu uygulama kapalı" ekranı; `ClockChangedReceiver` ile saat hilesi tespiti; boot'ta yeniden kurulum | Bir izin (kullanıcı elle açar), OEM kırılganlığı, Play politikası riski | kapalı, "gelişmiş" |
| **L2 — cihaz sahibi (Android, ileri düzey)** | `setApplicationHidden` ile resmî YouTube'u gizle, `setUninstallBlocked`, `setUserControlDisabledPackages` (force-stop yok), `DISALLOW_SAFE_BOOT`, lock task | Bir kez ADB/Shizuku + hesapsız cihaz; fabrika ayarlarına dönüş riski | dokümante edilmiş kurulum, asla şart değil. İstersen DO'yu **ayrı bir küçük koruma uygulamasında** tut (Curbox deseni) |

**Yapılmayacaklar (over-engineering):** VPN/DNS filtreleme (tek VPN slotu; kanal bazlı ifade edilemez
ve kendi istemcimizi de öldürür), `UsageStatsManager` ile ön plan polling'i (gecikmeli, oynatmayı
durdurmaz), uninstall koruması vaadi (DO'suz imkânsız), safe-mode savunması (imkânsız), OEM başına
Settings paket listesi bakımı (L1'in içinde kabul edilen kırılganlık).

### 8.3 Politika veri modeli (YouTube-only)

```jsonc
{
  "schemaVersion": 1,
  "profileId": "child-1",
  "revision": 7,                       // monoton; cihazlar arası çakışma çözümü
  "content": {
    "mode": "allowlist",               // allowlist | denylist | open
    "channels": [
      { "channelId": "UCxxxxxxxxxxxxxxxxxxxxxx",   // kimlik: ID, handle değil
        "handle": "@example", "title": "Example", "addedAt": "2025-12-12" }
    ],
    "deniedChannels": ["UCyyyyyyyyyyyyyyyyyyyyyy"],
    "denyShorts": true,
    "denyLive": false,
    "denyComments": true,
    "maxVideoMinutes": 25,
    "search": { "mode": "withinAllowlist", "denyQueries": ["prank", "challenge"] }
  },
  "budget": { "dailyMinutes": 60, "perChannelMinutes": { "UCxxx…": 20 } },
  "schedule": [
    { "days": ["MON","TUE","WED","THU","FRI"], "from": "16:00", "to": "19:30" },
    { "days": ["SAT","SUN"], "from": "09:00", "to": "12:00" },
    { "days": ["SAT","SUN"], "from": "14:00", "to": "18:00" }
  ],
  "budgetWindow": { "anchor": "scheduleOpen", "period": "day" },
  "parent": {
    "pinHash": "argon2id$v=19$m=65536,t=3,p=1$…",   // veya bcrypt cost>=12
    "recoveryCodeSealed": "…",                        // Keystore ile sarılmış, ebeveynde
    "failedAttempts": 0, "lockedUntilElapsedMs": 0    // monoton saat üzerinden
  },
  "enforcement": { "escapeGuard": false, "deviceOwner": false }
}
```

Ledger ayrı ve ekleme-only: `{ "day": "2025-12-12", "usedMs": 1234000, "byChannel": {...} }`,
**zaman damgası + süre** olarak yazılır (ScreenTime'ın `_from/_duration` deseni), böylece süreç
ölürse sayaç şişmez.

Tasarım notları:

- **Bütçe penceresi takvim günü değil, programın açıldığı an** (DetoxDroid `BudgetWindow`). Sabah
  izlenen video akşam bütçesini yemesin.
- **Saat hilesi:** `elapsedRealtime` + reboot çapası + duvar saati offset'i (`TrustedClock` deseni);
  geriye giden saat "yeni gün" sayılmaz.
- **Çoklu çocuk:** politika dokümanı listesi, `profileId` ile; v1'de cihazlar arası aktarım QR/kod ile
  (sunucu yok). Sunucu istenirse sonradan `revision` alanı çakışma çözümü için hazır.
- **PIN fail-closed:** şifreli store kaybolursa uygulama "kilitli"ye düşer, "açık"a değil; kurtarma
  kodu ebeveynde. (DetoxDroid'in store'u atma davranışı DO + device admin sayesinde güvenli; bizde
  aynı davranış açık kapı bırakır.)

### 8.4 Açık kararlar (spec'e taşınacak)

1. **Resmî YouTube uygulaması cihazda kalacak mı?** Cevap "evet" ise L1 birinci sınıf özellik olur ve
   OEM/Play maliyetini kabul ediyoruz; "hayır" ise L1 v2'ye ertelenir. Bu tek soru mimariyi belirliyor.
2. **Lisans yönü:** eytb kendi kodunda permissively-licensed mı kalacak, yoksa NewPipe/NewPipeExtractor
   (GPL-3.0) üzerine mi kurulacak? İkincisi tüm ürünü GPL yapar → ADR gerekli.
3. **Platform:** Android native (L1/L2 mümkün) mi, Flutter (L0 + platform kanalları) mı, web (yalnızca
   L0) mi? L1/L2 yalnızca Android'de var; L0 her yerde aynı.
4. **Süre ölçümü kimin:** yalnızca ön plan süresi mi, yoksa oynatma süresi mi (duraklatma sayılmaz)?
   Çocuk için adil olan ikincisi; sayaç karmaşıklığı artar.
5. **Şifreleme:** Argon2id (yeni bağımlılık) mi bcrypt-12 (DetoxDroid'in kanıtlanmış yolu) mı?
6. **Politika kimliği:** kanal ID (`UC…`) zorunlu mu, handle ile ekleme yapılıp ID'ye çözümleme mi?
   Handle'lar değişiyor; ID'ye çözümleme çevrimdışı çalışmaz.
7. **Şifre sıfırlama:** kurtarma kodu (cihazda, Keystore'lu) mi, geliştirici imzalı tek kullanımlık
   "kaçış anahtarı" (Curbox `EscapeKey` deseni) mi, yoksa "ebeveyn PIN'i unutursa uygulama sıfırlanır ve
   çocuk erişim kazanır" gibi fail-open bir politika mı? Öneri: kurtarma kodu + gerekirse kaçış anahtarı;
   asla fail-open.
8. **L2 dağıtımı:** yalnızca doküman + `adb` script mi, yoksa Shizuku entegrasyonu (kullanıcıya
   "cihaz sahibi yap" düğmesi) mu? İkincisi Shizuku bağımlılığı getirir; üçüncü seçenek DO'yu ayrı bir
   koruma uygulamasında tutmak (blast radius küçülür, mağaza iki APK olur).

---

## Sources

Primary:

- F-Droid index v1 (`https://f-droid.org/repo/index-v1.json`), downloaded 2026-12-12 — 5 116 apps with
  per-app `license` and `sourceCode`.
- Cloned at `references/`: `flxapps/DetoxDroid`, `nethical6/curbox`, `nktnet1/webview-kiosk`,
  `h-mdm/hmdm-android`, `iamr0s/Dhizuku`, `markusfisch/ScreenTime` (all `--depth 1`).
- Fetched manifests / LICENSE files (not cloned): `msbelaid/PlugBrain`, `phasnox/acutis_firewall_android`,
  `celzero/rethink-app`, `x13a/Sentry`, `doubleangels/nextdnsmanager`.
- Android docs: `developer.android.com/reference/android/app/admin/DevicePolicyManager`,
  `.../reference/android/net/VpnService`, `.../reference/android/app/usage/UsageStatsManager`,
  `.../work/dpc/dedicated-devices/lock-task-mode`, `.../work/device-admin`,
  `support.google.com/googleplay/android-developer/answer/10964491`.

Secondary (used only as leads): the project READMEs of Acutis and Curbox for vendor claims, and
`support.google.com/youtubekids/thread/73612494` as evidence that "allow only these channels" is an
unmet user need on the official app.

## Verification notes (skill §8)

1. **Least supported claim:** that a device-admin registration greys out *Force stop* in Settings
   (`[src: acutis README:70]`, vendor claim). The *uninstall* half is documented by Android; the
   force-stop half I did not verify on a device.
2. **What a sceptic would say is missing:** no runtime measurements (battery/latency of an
   accessibility guard), and no test of `dpm set-device-owner` on a real account-bearing phone.
3. **Non-independence:** F-Droid's license field and the repos' LICENSE files are not fully
   independent (the maintainer writes both), which is why `-only` vs `-or-later` was resolved from the
   README/source grants where they exist.
4. **What could invalidate this in 30 days:** an Android release restricting accessibility service
   self-healing or `QUERY_ALL_PACKAGES`; a Curbox/DetoxDroid relicense; a change to Google's Play
   accessibility declaration.
5. **Most likely error:** treating "in-app filtering is free" as if it also covered *discovering*
   content when the child types a channel name into search — that part still needs a policy decision
   (deny search entirely vs filter results), not code.
