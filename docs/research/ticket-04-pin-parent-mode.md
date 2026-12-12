# Ticket 04 — PIN, **ebeveyn modu** ve yeniden kilitlenme

Research date: 2026-12-12. Author: research sub-agent for `.scratch/eytb-v1/issues/04-ebeveyn-modu-pin.md`.
Scope: how the parent gate is built — KDF, secret storage, attempt limiting, re-lock, PIN entry UI,
and whether "parent mode is open" survives process death. No code was written or changed; no gradle
was run.

Every claim is tagged:

- `[src: path:line]` — read in a clone under `references/` (primary, verified today).
- `[doc: URL]` — Android developer docs / library docs, fetched today (2026-12-12).
- `[mvn]` — Maven Central / dl.google.com artifact metadata, fetched today.
- `[measured]` — I ran it on this device today (method in §1.1).
- `(inferred)` — my reading, not directly evidenced.
- `(unverified)` — I could not check it; do not build on it.

---

## TL;DR — recommendation

1. **KDF: PBKDF2-HMAC-SHA256 from `javax.crypto`, 600 000 iterations, 16-byte random salt,
   32-byte output, parameters stored next to the hash.** Zero dependencies, and
   `PBKDF2withHmacSHA256` is listed at exactly **API 26+** in the Android reference `[doc:
   developer.android.com/reference/javax/crypto/SecretKeyFactory, table "PBKDF2withHmacSHA256 | 26+"]`
   — our floor is the day it appeared.
   *Condition:* if the team wants bcrypt anyway, use `at.favre.lib:bcrypt:0.10.2` (Apache-2.0,
   repo pushed 2025-03-30 `[mvn]`), **never** `org.mindrot:jbcrypt:0.4` (last release 2014) that
   DetoxDroid uses `[src: references/detoxdroid/app/build.gradle.kts:196]`. But §1.5 explains why
   this buys nothing.

2. **PIN length: 6 digits, not 4.** The spec does not fix a length; 6 digits is 100× the offline
   work at zero runtime cost (§1.3, §5.4). This is the single highest-value change in this ticket.

3. **Store: plain app-private `SharedPreferences`, no encryption.** A password hash is not a
   secret; `EncryptedSharedPreferences` is **deprecated in `androidx.security:security-crypto`
   1.1.0, released 2025-07-30**, with the migration note "Use `android.content.SharedPreferences`
   instead" `[doc: developer.android.com/reference/androidx/security/crypto/EncryptedSharedPreferences]`.
   Keep a tiny "setup completed" marker in a **second** prefs file so partial loss fails *closed*.

4. **Rate limiting: persistent counter, incremented *before* the KDF runs, 5 free attempts, then a
   doubling cooldown capped at 30 min; deadline kept in trusted-clock time so a process kill or a
   wall-clock change does not reset it** (§3). Ladder: 30 s, 1 m, 2 m, 5 m, 10 m, 30 m, 30 m, …

5. **Re-lock: `ProcessLifecycleOwner` ON_STOP starts an "away" clock on
   `SystemClock.elapsedRealtime()`; on ON_START, away > 60 s ⇒ locked.** No services, no alarms, no
   polling (lazy check at resume). A foreground playback service cannot hold parent mode open
   because `ProcessLifecycleOwner` only composes *activities* `[doc:
   developer.android.com/reference/androidx/lifecycle/ProcessLifecycleOwner]`.

6. **Parent-mode state lives in memory only.** Process death ⇒ locked. Never in `SavedStateHandle`,
   never in `rememberSaveable` (both are written to disk by the system).

7. **PIN UI: a real `BasicTextField` (so TalkBack and hardware keyboards work) plus a 48 dp
   keypad.** `FLAG_SECURE` on the window: yes, but for the Recents/screenshot reason, not for the
   PIN (§5.2).

8. **The thing that must be written down in the product, not just the code: none of this survives
   `Settings → Apps → eytb → Storage → Clear data`.** Clearing app data removes the PIN, the
   allowlist *and* the budget, and the child can then create his own PIN. The 4-digit PIN is not
   the weak point — the escape hatch is (§1.4, §6.3). This is a scope statement for v1, not a bug
   we can fix without Device Owner.

9. **Spec corrections** (details in §1.5, §2.1, §5.4): (a) "bcrypt cost ≥ 12 in Keystore-backed encrypted
   preferences" names an API path that is now deprecated and a cost factor whose justification does
   not hold for 10 000 possibilities; (b) the spec says "PIN" without a length, which is where the
   real entropy decision lives.

---

## 1. Hash vs KDF at `minSdk 26`

### 1.1 Measured cost on this device

Method: benchmark programs in `$HOME/.cache/eytb-r` (outside the repo, deleted after this report),
JDK 21.0.13.1 AArch64, `java -XX:+UseSerialGC`, best of 5. Device: OnePlus `PJZ110`, 8 cores, max
3.53 GHz / 4.32 GHz (Snapdragon 8 Elite class), Android API 36. **This is a 2026 flagship, so these
are lower bounds for a mid-range phone; ART will also be slower than this JVM.** The one real
Android data point I could cite is the at.favre README's Galaxy S8+ (2017 flagship, Android 8,
ART) figure, which lands ~1.7× above my flagship JVM number for the same cost factor — that ratio
is a usable derating hint.

| Operation | This device, JVM `[measured]` | Pinned to a slower core `[measured]` | Galaxy S8+, ART `[src: at.favre README:281-285]` |
|---|---|---|---|
| PBKDF2-HMAC-SHA256, 600 000 iters | **69–71 ms** | 163 ms (noisy) | – |
| PBKDF2-HMAC-SHA256, 210 000 iters | 27–29 ms | 126 ms (noisy) | – |
| bcrypt cost 12 | **256 ms** | 387 ms | 438 ms |
| bcrypt cost 13 | 513 ms | 775 ms | – |
| bcrypt cost 14 | 1 025 ms | 1 553 ms | 1 768 ms |

Both bcrypt libraries measured identical to the millisecond (256 vs 257 ms at cost 12), which
matches upstream's own claim that `at.favre` and jBCrypt share the same core
`[src: at.favre README:291-292]`. The BC row in that README is also a warning: BouncyCastle is
"slower on Android interestingly" — do not assume a JVM benchmark transfers.

Practical guidance for a **2026 mid-range phone** (Snapdragon 6/7-series, Dimensity 7xxx):
expect roughly **1.5–3×** the flagship numbers `(estimate; unverified — I have no mid-range device
and cannot run ART here)`, i.e.

- PBKDF2-HMAC-SHA256 @ 600 000: **~110–220 ms** — acceptable for a keypad unlock.
- bcrypt cost 12: **~400–800 ms** — still acceptable, but you are now paying 2 dependencies and a
  visible keyboard delay for nothing (§1.5).

Tuning rule to write into the code comment: *the verify path must stay under ~400 ms on the
cheapest device we support, and the parameters must be stored with the hash so they can be raised
later* — because you cannot re-hash a PIN you do not know: "it is unfortunately NOT possible to
increase the cost-factor of a calculated bcrypt hash without knowing the original password"
`[src: at.favre README:265-267]`. Re-hash opportunistically at each successful unlock.

### 1.2 Availability, weight, maintenance

| | PBKDF2-HMAC-SHA256 | bcrypt `at.favre.lib:bcrypt:0.10.2` | bcrypt `org.mindrot:jbcrypt:0.4` | Argon2id `com.lambdapioneer.argon2kt:1.6.0` |
|---|---|---|---|---|
| Dependency | **none** (`javax.crypto`) | 2 jars: bcrypt (40.6 KB) + `at.favre.lib:bytes:1.5.0` (81 KB) `[mvn]` | 1 jar (17.4 KB) `[mvn]` | 1 AAR (376 KB) containing `classes.jar` 34 KB + `libargon2jni.so`/`libargon2native.so` for 4 ABIs — **244 KB of native code for arm64 alone** `[mvn: AAR contents]` |
| `minSdk 26` | yes, and 26 is the *first* API level with it `[doc: SecretKeyFactory table]` | yes (bytecode targets Java 7 "to be compatible with most Android versions" `[src: at.favre README:13]`) | yes | not stated in the README; JNI library `(unverified)` |
| Last release | platform | 0.10.2, 2023-02-12 `[mvn]`; repo pushed 2025-03-30, open issues 9 `[GitHub API]` | 0.4, 2014 `[mvn]`; upstream project dormant | 1.6.0, 2024-09-06 `[mvn]` |
| License | platform | Apache-2.0 | ISC-style source header (no LICENSE metadata on GitHub: `NOASSERTION`) | MIT `[src: argon2kt README:14]` |
| F-Droid build impact | none | none | none | NDK build of a C library inside a GPL app; `.so` reproducibility must be handled |
| Verdict | **choose** | acceptable, unnecessary | do not copy DetoxDroid here | overkill (§1.5) |

Two Android-specific footnotes:

- **No Argon2 in the platform.** On this JDK 21, `SecretKeyFactory.getInstance("Argon2")` throws
  `NoSuchAlgorithmException` and the only providers are the SUN family `[measured]`; Android's JCA
  has no Argon2 either, and bundling BouncyCastle for it would add an 8.5 MB `bcprov-jdk18on` jar
  `[mvn: content-length 8 492 458]` plus the usual Android provider-conflict risk. Argon2 in
  practice means a native library.
- **PBKDF2's char[]→bytes encoding differs by provider.** For a numeric PIN (ASCII digits) every
  encoding agrees, so this hazard is nil *for this product* — worth one comment in the code so
  nobody generalises the class to passphrases.

### 1.3 What 10 000 possibilities actually means

Arithmetic, using the mid-range estimate of ~250 ms per guess (bcrypt-12 or PBKDF2-600k on ART):

| PIN space | candidates | worst case @ 250 ms | average | worst case with the §3 limiter (30 min cap) |
|---|---|---|---|---|
| 4 digits | 10⁴ | **42 minutes** | 21 min | ~208 days (average ~104) |
| 6 digits | 10⁶ | **69 hours** (2.9 days) | 1.4 days | ~57 years (average ~28.5) |

On this flagship's measured 71 ms (PBKDF2-600k): 4 digits = **11.8 minutes**, 6 digits = 19.7 hours.

Three consequences, stated plainly:

- **The whole 4-digit space fits in a coffee break on the same phone that holds the hash.** Any
  KDF whose per-guess cost is compatible with a pleasant unlock (≤ 500 ms) leaves the total under
  an hour. To push a 4-digit space past 30 days you would need ~260 s per guess — a
  non-starter for a keypad.
- **Therefore the KDF is not the security decision here; it is a "do not be embarrassing in review"
  decision.** bcrypt-12 at 400–800 ms on a mid-range phone does not outperform PBKDF2-600k in any
  way that matters for a 4-digit PIN.
- **The GPU-hardness argument (Argon2, scrypt) does not apply.** Memory hardness exists to stop an
  attacker who has a *breach dump* and a GPU farm, by making each of millions of guesses expensive.
  Here the candidate set is bounded by 10⁴ and the hash never leaves the device; the attacker's
  computer *is* the phone, and there is no farm. Paying for `.so` files and an NDK build to protect
  a 13.3-bit secret is misdirected effort — the same effort spent on the limiter and on PIN length
  is worth orders of magnitude more.

### 1.4 What the real defence is

Ranked by how much they actually buy, with the realistic adversary in mind: **a child who has the
tablet, no root, no dev tools, and no patience**.

1. **Re-lock timing** (§4). An open parent screen left behind is the attack that actually happens.
2. **The persistent limiter** (§3). Turns 10⁴ guesses from 40 minutes into ~3 months of tapping.
3. **The PIN's at-rest inaccessibility** — and here the answer is *not* encryption: it is
   `android:allowBackup="false"`, which eytb already sets `[src: app/src/main/AndroidManifest.xml:7]`,
   plus the Linux UID sandbox. A non-root child cannot read another app's private files at all; the
   hash is never exfiltrated to a second device because there is no backup.
4. **PIN length** (§5.4) — free, and the only lever that changes the offline arithmetic.
5. **Not leaking the PIN through the UI** — no echo, no keypad highlight in a recording, no log
   line, no `rememberSaveable` (§5, §6).

What is *not* a defence, and should not be sold as one: the KDF choice, Keystore-wrapping the hash,
and `FLAG_SECURE`. Each is cheap enough to keep, none changes the outcome.

### 1.5 Verdict on the spec's bcrypt

The spec line is: "PIN: bcrypt özeti (cost ≥ 12) Keystore destekli şifreli tercihlerde"
`[src: .scratch/eytb-v1/spec.md]`. Two problems, one of which is a real defect:

- **The cost factor ≥ 12 is overkill for the wrong reason** (see §1.3). It costs a dependency, a
  longer keypad wait, and 2 jars in a GPL app whose selling point is a small reproducible build —
  in exchange for zero reduction in a determined attacker's total work.
- **The storage half is now a deprecated API path** (§2), which is a genuine correctness problem
  for a fresh codebase in 2026.
- bcrypt is not *wrong* (OWASP still lists it for legacy systems at work factor ≥ 10 `[doc:
  cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html]`); it is simply the
  option with the worst weight-to-benefit ratio for a numeric PIN.

If we keep a dependency, keep the *maintained* one. DetoxDroid's choice —
`org.mindrot:jbcrypt:0.4` `[src: references/detoxdroid/app/build.gradle.kts:196]` — is a 2014
artifact; copy the design idea from that repo, not the build file.

---

## 2. Where the secret lives

### 2.1 `EncryptedSharedPreferences` is deprecated. Verified today.

- `androidx.security:security-crypto` **1.1.0** is the latest release; Maven metadata
  `lastUpdated 2025-07-30` `[mvn: dl.google.com/.../security-crypto/maven-metadata.xml]`, and the
  release notes give the date: "**July 30, 2025** — `androidx.security:security-crypto:1.1.0` …
  released" `[doc: developer.android.com/jetpack/androidx/releases/security]`.
- The release notes for **1.1.0-beta01 (June 4, 2025)** contain: "**Deprecated all APIs in favour of
  existing platform APIs and direct use of Android Keystore.**" `[doc: same page]`
- The API reference pages now say, per class:
  - `EncryptedSharedPreferences`: "Deprecated in 1.1.0. This class is deprecated. **Use
    `android.content.SharedPreferences` instead.**" `[doc: .../androidx/security/crypto/EncryptedSharedPreferences]`
  - `EncryptedFile`: "Deprecated in 1.1.0. … Use `java.io.File` instead."
  - `MasterKey`: "Deprecated in 1.1.0. … Use `javax.crypto.KeyGenerator` with `AndroidKeyStore`
    instance instead." `[doc: .../androidx/security/crypto/MasterKey]`

So: **it works at `minSdk 26`** (the library has no floor above 26; exact floor `(unverified)`),
it still functions, and adopting it in a new app in 2026 means adopting a deprecated dependency on
day one with no forward maintenance. DetoxDroid pinned the 2023-era `1.1.0-alpha06`
`[src: references/detoxdroid/app/build.gradle.kts:193]`, which is where most of the OSS ecosystem is
stuck — that is *not* an argument for following it.

Google's replacement guidance is not "use another Jetpack wrapper": it is **existing platform APIs
plus direct Android Keystore use**.

### 2.2 What `EncryptedSharedPreferences` actually protects — honestly

It encrypts the preference *file* with a Tink keyset, itself wrapped by an AES-GCM key in
`AndroidKeyStore`. It therefore protects against:

- the file being read **without** the device's Keystore: an offline disk image of a powered-off
  phone, a file copied out of a backup, a bug-report zip, a stray `adb pull`;
- a *restored* backup that carries the file to another device whose Keystore never held the key.
  DetoxDroid documents exactly this drift and its symptom, `AEADBadTagException`, and how it
  "throws the store away" `[src: references/detoxdroid/.../data/EncryptedPrefs.kt:11-25,44-66]`.

It does **not** protect against:

- **the running app's own process.** Any code running as eytb's UID — including anything root
  arranges, and including a debug build — can ask the Keystore for the same key and decrypt. There
  is no user-presence requirement on a plain Keystore AES key, so the TEE is a transparent service,
  not a second barrier `(inferred from the Keystore model)`.
- **a rooted or unlocked-and-debuggable device**, which is the only environment in which an
  attacker can reach the file in the first place.
- shoulder-surfing, screenshots, or the child simply using the app.

The honest one-sentence version for a README: *encryption at rest protects the file, not the
device.*

### 2.3 The alternatives, ranked for eytb

**Option A — plain app-private `SharedPreferences`, no encryption. Recommended.**
Rationale: what we store is a *hash*, i.e. a value whose only purpose is to be readable by whoever
must verify against it. Encrypting it protects no secret; the confidentiality of a PIN hash is not
a security property. The realistic at-rest threats are already closed by `allowBackup="false"`
`[src: app/src/main/AndroidManifest.xml:7]` plus the UID sandbox. It also removes the single ugliest
failure mode in this whole design (§2.4).

**Option B — manual Keystore AES-GCM, ~40 lines, zero dependencies.** `KeyGenerator` with
`KeyGenParameterSpec` (`AES/GCM/NoPadding`, 256-bit, `setRandomizedEncryptionRequired(true)`),
store `iv || ciphertext`. This is literally what the deprecation message tells you to do. Take it
**only if** we later store something that is a real secret (e.g. a sealed recovery code, or an
allowlist we decide should be private from a sibling). Do **not** set
`setUserAuthenticationRequired(true)`: keys with that authorization are "permanently and
irreversibly invalidated once the secure lock screen is disabled … or forcibly reset"
`[doc: developer.android.com/reference/android/security/keystore/KeyPermanentlyInvalidatedException]`
— a parent changing the tablet's unlock pattern would brick parent mode into "clear app data", and
if the child knows the device credential it buys nothing anyway.

**Option C — Tink directly.** `com.google.crypto.tink:tink-android` is what security-crypto wraps
[doc: security-crypto `build.gradle` in AOSP, dependency `com.google.crypto.tink:tink-android:1.8.0`].
Using it without the deprecated wrapper means writing `AndroidKeysetManager` plumbing for a 60-byte
value. It is the right tool for streaming/file crypto, oversized for this.

### 2.4 The failure mode that makes encryption actively worse here

An encrypted store can become *unreadable*: restored file without the key, Keystore invalidation,
OEM keystore bugs. DetoxDroid's answer is to delete the store and continue
`[src: references/detoxdroid/.../EncryptedPrefs.kt:50-65]`. That is safe **for DetoxDroid only
because it also holds Device Admin** — the researched note already flags this: "if the only copy of
'is this the parent?' is the discarded store, discarding it silently hands the device to the child"
`[src: docs/research/parental-control-oss.md §4, point 3]`.

For eytb the equivalent rule must be: **credential state that cannot be read means LOCKED, never
"first run"**. Which leads to a second, cheaper design: keep two independent markers —

- `pin.xml` → the PIN record;
- `setup.xml` → `completed=true`.

If the record is missing/corrupt but `completed` is set → render a "PIN verisi okunamadı, verileri
silmekten başka çıkış yok" screen (allowed by the spec: no recovery). If both are missing, it is a
genuine first run. This costs nothing, survives partial corruption, and avoids the encrypted-store
shield only to be defeated by its own exception path.

---

## 3. Rate limiting that survives a restart

### 3.1 Where the counter lives

App-private storage (the prefs file above), **not** memory, **not** `SavedStateHandle`, **not** the
lock state of a Composable. Three scalars:

```
failedCount: Int            // monotonic until a successful unlock
lockedUntilTrustedMs: Long  // in trusted-clock time, not wall time
windowStartedTrustedMs: Long // optional: reset failedCount after ~7 quiet days
```

`failedCount` must be written **before** the KDF runs, and refunded on success. That is the
"increment-then-refund" pattern; it closes the window where a child kills the process mid-verify to
avoid being counted. Use `commit()` (synchronous) for that write, off the main thread, so an
immediate process death cannot lose it `(inferred from SharedPreferences `apply()` semantics: an
`apply()` still queued when the process dies is lost)`.

The counter must also gate **PIN change** (`old PIN` goes through the same limiter). First-run PIN
*creation* is not limited — there is nothing to protect yet, and the child re-running first-run
setup after clearing data is a separate problem (§6.3).

### 3.2 The clock the deadline lives in

Not `System.currentTimeMillis()`. DetoxDroid routes its lockout through `TrustedClock`, whose
whole point is "setting the phone's date or time forward doesn't bring it any closer"
`[src: references/detoxdroid/.../util/TrustedClock.kt:11-20]`; within a boot it follows
`elapsedRealtime`, and across reboots it anchors on the wall clock minus accumulated manual offsets,
never moving backwards `[src: …/TrustedClock.kt:52-73]`.

eytb already has the pure half of this, and it now carries the persistence model too, not just a
`wallNow`/`monotonicNow` seam plus a recorded `ClockAnomaly`: `:policy/TrustedClock` exposes a
persistable `Anchor(trusted, elapsed, bootCount, wallOffset)`, a `fromAnchor(...)` constructor and
`anchor()`, and its KDoc demands `SystemClock.elapsedRealtime()` rather than `nanoTime` precisely
because `nanoTime` stalls in deep sleep `[src: policy/src/main/kotlin/dev/eytb/policy/TrustedClock.kt:21-46,56-62,105-131]`.
**The PIN limiter and the budget ledger must share that one anchor** — two clock truths is how you
get a lockout that disagrees with the budget after a reboot. (Shape for comparison: DetoxDroid
persists the same triplet — trusted instant + `elapsedRealtime` + boot identifier
(`Settings.Global.BOOT_COUNT`, readable without a permission)
`[src: references/detoxdroid/.../TrustedClock.kt:25-29]`.)

Honest residual hole: **a forward wall-clock change made while the device is off cannot be
distinguished from real elapsed time after a reboot.** Both implementations bridge a reboot from the
wall clock and only forbid going *backwards* — DetoxDroid via `maxOf(wall - wallOffset, anchor)`
`[src: …/TrustedClock.kt:60-64]`, eytb via `bridged = Duration.between(wallReference, wall).coerceAtLeast(ZERO)`
`[src: policy/.../TrustedClock.kt:72-78]`. So a child can power off, set the clock ahead, reboot and
cut the cooldown short by at most the amount he dialled in — at the cost of a ~45 s reboot, which is
itself longer than the first rungs of the ladder. Accept it, document it.
(Backward changes are the safe direction: the clock stalls, the wait gets *longer* — fail-closed.)

### 3.3 Concrete numbers

- **5 free attempts** before any wait. A 6-digit PIN typed by a tired parent at night is worth
  more than three attempts.
- Ladder after that, each rung persisted: **30 s, 1 min, 2 min, 5 min, 10 min, 30 min, then 30 min**
  (cap). Aims: the first rung is shorter than the parent's patience for a genuine typo storm; the
  cap keeps a legitimate parent out for at most half an hour.
- Cost to an attacker who taps forever: (10⁴ − 5) × 30 min ≈ **208 days** worst case (≈104 days
  average) for 4 digits; with 6 digits, ~57 years. Compare with no limiter: 42 minutes.
- Reset rules: on a successful verify; on PIN change (which itself requires the old PIN); and
  optionally after ~7 days with no failures (a parent who mistyped once a week ago should not be
  two rungs up the ladder).
- Do not use a *fixed* per-attempt sleep instead of a ladder. WebView Kiosk's dialog does exactly
  that — a 1 s delay on failure, recomputed from `System.currentTimeMillis()` in the UI
  `[src: references/webview-kiosk/.../ui/components/auth/CustomAuthPasswordDialog.kt:120-138]` —
  it does not survive the screen closing, and 1 s/guess leaves the 4-digit space at 2.8 hours.

### 3.4 Not punishing the parent

- Show the exact remaining time (`Kalan: 4:32`), not "try later".
- Announce the ladder **once, at PIN creation**: "5 yanlış denemeden sonra bekleme başlar" — an
  informed parent is not surprised.
- The lockout must not reset on rotation, on theme change, or on `onSaveInstanceState`: it is read
  from disk on every render, so this is a property of the design, not of the UI.
- The countdown must be derived from the persisted deadline on every frame, never from a
  `CountDownTimer` that stops when backgrounded — a parent who backgrounds the app for 10 minutes
  must come back to a finished countdown, not to a frozen one.
- Because 5 attempts + a 30 min cap is deliberately forgiving, a genuine parent almost never
  reaches the cap. If support requests say otherwise, lengthen the *free* attempts, not the cap.

---

## 4. Re-lock policy

### 4.1 The correct signal on API 26+

**`ProcessLifecycleOwner` (artifact `androidx.lifecycle:lifecycle-process`, 19.8 KB AAR
`[mvn]`), not `Activity.onStop`.** The docs are precise: it is "the composite of all of your
Activities", and "`ON_PAUSE`, `ON_STOP` events will be dispatched with a delay after a last activity
passed through them. This delay is long enough to guarantee that `ProcessLifecycleOwner` won't send
any events if activities are destroyed and recreated due to a configuration change"
`[doc: developer.android.com/reference/androidx/lifecycle/ProcessLifecycleOwner]`; that delay is
**700 ms** in the implementation `[src: AOSP androidx-main, ProcessLifecycleOwner.kt:69,112]`.

Why this and not per-activity `onStop`:

- One source of truth, regardless of how many activities eytb grows (player, settings, permission
  screens).
- Configuration changes and theme switches do not fire it, so a rotation cannot lock or unlock
  anything.
- A system dialog that pauses but does not stop the activity does not count as "away" — which is
  what you want when the parent taps a link that opens a dialog.
- It is **independent of services and of the foreground state**, which is exactly the property §4.4
  needs.

Flow — the other client our ADR-0002 compares against — ships this exact shape for its app lock:
`ProcessLifecycleOwner.get().lifecycle.addObserver(this)` in `install()`
`[src: references/flow/app/src/main/java/io/github/aedev/flow/applock/AppLock.kt:47-59]`, an
`AwayClock` keyed on `SystemClock.elapsedRealtime()` with "only the first leave counts"
`[src: references/flow/.../applock/AppLockPolicy.kt:18-43]`, `onStop → away.left(now())` and
`onStart → lockIfAwayTooLong()` `[src: …/AppLock.kt:93-104]`, and `now()` = `SystemClock.elapsedRealtime()`
`[src: …/AppLock.kt:117]`. Two details worth copying: it **locks at the first start of the process**
("It locks at the first start of the process", `[src: …/AppLock.kt:22-26]`), i.e. it does not
persist "unlocked"; and it treats a trip to the phone's credential screen as *not* leaving the app,
with a flag that "lasts one trip out and back"
`[src: …/AppLock.kt:68-100]` — irrelevant to us (no biometrics in v1) but a good hint for any future
external prompt.

**Do not** add an `ACTION_SCREEN_OFF` receiver. Screen-off already drives the activity to stopped on
stock Android, so ON_STOP covers it, and the 60 s window handles the parent who sets the tablet down
and walks away.

### 4.2 Timeout

- **60 s default, not configurable in v1.** Flow's default is 0 with 0/1/5/15 options
  `[src: references/flow/.../applock/AppLockPolicy.kt:13-16]`; ours needs to be larger because the
  parent's own workflow (adding a channel by URL, spec user story 3) requires leaving the app to
  copy a link.
- Rationale for 60 s: short enough that a child who picks up the tablet after the parent left has
  to do it within a minute; long enough for a copy/paste round trip. If real usage disagrees, go to
  2 minutes — never beyond.
- The check is **lazy, at ON_START**. Nothing runs while backgrounded: no alarm, no service, no
  polling. That is both battery-friendly and Doze-proof.

### 4.3 Interaction with a future foreground playback service

- `ProcessLifecycleOwner` composes **activities**, not services `[doc: as quoted in §4.1]`, so a
  running `MediaSessionService` (Media3, `dataSync`/`mediaPlayback` per spec) cannot keep the
  process "started" and therefore cannot keep parent mode unlocked. This is a structural property,
  not a policy we have to remember to enforce — good.
- The dangerous path is the opposite one: tapping the playback notification starts the activity
  again, and if the parent screen happened to be the last visible screen, the child lands there.
  Which is why the re-lock decision must be evaluated **on ON_START, before any parent screen
  renders**, and why the away clock must not be reset by player activity starting. Both follow from
  "away is a process-level fact, not a screen-level one".
- If PiP is ever added (ticket 07 does not require it), copy Flow's treatment: entering PiP counts
  as *leaving* (starts the away clock) but closing PiP does not restart it
  `[src: references/flow/.../AppLock.kt:88-90` and `AppLockPolicy.kt:18-27]`.

### 4.4 What must not happen

- A notification action, a media button or a deep link must never be able to *enter* parent mode;
  they can only enter child mode.
- "Lock now" must exist as an explicit control in the parent UI (costs one line; lets a parent
  hand the tablet back immediately instead of waiting 60 s).
- Do not lock on every composition or on every navigation *into* parent screens — the parent is
  navigating; lock on leaving.

---

## 5. PIN entry UI

### 5.1 Accessibility and input

- **Put the real input in a `BasicTextField`/`OutlinedTextField` and let the keypad write into it.**
  That gives TalkBack a proper editable field, gives hardware and Bluetooth keyboards a path, and
  makes `imeAction = Done` work. WebView Kiosk's Compose auth dialog does this with
  `KeyboardType.NumberPassword` chosen because the configured password is all digits
  `[src: references/webview-kiosk/.../ui/components/auth/CustomAuthPasswordDialog.kt:159,180-185]`.
  Use `PasswordVisualTransformation()` on the field (same file, line 178) so the digits never render.
- **Do not rely on auto-submit** if the parent may pick a length. With a fixed 6 digits auto-submit
  is defensible; with an explicit "Giriş" button it is also fine and kinder to TalkBack (whose user
  may want to review). Pick explicit confirm in v1.
- Keypad: 3×4 grid of `Button`/`FilledTonalButton` with text labels `0-9`, one "Sil" (backspace),
  one "Giriş". Android's accessibility guidance: "each interactive UI element have a focusable area,
  or touch target size, of at least 48dpx48dp" — and "many built-in Material components like
  `Button`, `IconButton` … already enforce this minimum size. However, when creating custom
  interactive elements, you need to set the size yourself"
  `[doc: developer.android.com/guide/topics/ui/accessibility/apps, "Use large, simple controls"]`.
- Announce state changes, not just errors: put a polite live region on the dot/length row
  ("3 hane girildi") and an assertive one on the error line ("PIN yanlış. 2 deneme kaldı.").
  The lockout start is the announcement that matters most.
- Do not broadcast each keypress as a 250 ms highlight *and* keep it in the accessibility tree as a
  state change — TalkBack users get a double announcement.

### 5.2 Screen recording: is `FLAG_SECURE` needed here?

Documented effect: "Window flag: treat the content of the window as secure, preventing it from
appearing in screenshots or from being viewed on non-secure displays"
`[doc: developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_SECURE]`.

Honest assessment for *this* screen:

- The PIN digits never render (dots only), so a screenshot of the field leaks nothing but a length.
- The **keypad can leak**: if the pressed key flashes, a recording reveals the sequence. That is a
  UI decision, and the cheap fix is either "no highlight" or FLAG_SECURE.
  A screen recorder needs the child to obtain the MediaProjection consent dialog, then hand the
  tablet to the parent — a 12-year-old can do that. So: not theatre, but not the main risk either.
- Below Android 13 there is no way to hide only the Recents thumbnail; `FLAG_SECURE` is the only
  tool, and it takes the screenshots with it. From Android 13, `Activity.setRecentsScreenshotEnabled(false)`
  hides the Recents snapshot **without** blocking screenshots
  `[doc: developer.android.com/reference/android/app/Activity#setRecentsScreenshotEnabled(boolean)]`.
  Flow implements exactly this split: `setRecentsScreenshotEnabled(!hide)` on TIRAMISU and later,
  `FLAG_SECURE` below it `[src: references/flow/.../applock/RecentsPreview.kt:12-30]`.

Recommendation: **set `FLAG_SECURE` on the whole activity, unconditionally, in v1**, plus a
"no keypress highlight" keypad. Unconditional beats state-driven because the failure mode of a
forgotten `clearFlags` is silent, and the cost for a kids' app (no screenshots, no casting of the
feed) is acceptable. If child-mode screenshots ever matter, switch to `on TIRAMISU+:
setRecentsScreenshotEnabled(false); below: FLAG_SECURE` on the parent screens only.

### 5.3 Lockout countdown

- Read the persisted deadline, render `mm:ss`, drive the ticks with a coroutine `while (isActive)
  { delay(1000) }` that re-reads the clock each tick (never decrements a local counter).
- Disable the numeric keys while locked (`enabled = false` on the whole grid so TalkBack says
  "disabled"), keep "Sil" enabled (harmless), and replace "Giriş" with the countdown.
- Announce at the transition, then do not announce every second (accessibility etiquette): announce
  at start, at 60 s remaining, at 10 s, and at "açıldı".
- DetoxDroid's lockout handling is the anti-pattern to avoid: on lockout it simply closes the entry
  dialog `[src: references/detoxdroid/.../commitment_password/CommitmentPasswordViewModel.kt:229-235]`
  with no remaining-time feedback — the parent is left guessing whether the PIN was wrong or the
  app broke.

### 5.4 4-digit vs 6-digit: what it costs the UX

| | 4 digits | 6 digits |
|---|---|---|
| space | 10 000 | 1 000 000 |
| offline, 250 ms/guess, average | 21 min | 1.4 days |
| extra taps per unlock | – | 2 (~0.5 s) |
| setup friction | baseline | 2 more taps, once |
| memorability | familiar (bank card) | slightly worse, still trivial with a pattern |

The unlock cost is *two taps, a couple of times a day*. The security cost of staying at 4 digits is
a factor of 100 in the only number that matters when the hash is on the device. There is no
trade-off here worth negotiating: **6 digits, minimum and fixed (no 4-digit option)**. If a parent
wants something easier, that is a request for the product to be weaker, not for a shorter PIN.

One thing a length limit buys: with a fixed 6 there is no "how many digits?" ambiguity, so the UI
can show exactly 6 placeholders and the record never has to store a length.

---

## 6. Persisting "parent mode is open"

### 6.1 Recommendation: in memory only

Hold it in one application-scoped object:

```kotlin
class ParentSession(private val clock: MonotonicClock) {
    private val _unlocked = MutableStateFlow(false)   // never persisted
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()
    private var awaySinceMs: Long? = null             // ON_STOP
    fun onProcessStart() { _unlocked.value = false }
    fun onStop() { if (awaySinceMs == null) awaySinceMs = clock.now() }
    fun onStart(timeoutMs: Long) { /* away > timeout ⇒ lock */ }
    fun unlock() { awaySinceMs = null; _unlocked.value = true }
}
```

Rules:

- Never `rememberSaveable`, never `SavedStateHandle`, never a prefs key. Both of the first two are
  serialised into the *saved instance state*, which the system writes to disk when it kills the
  process `(inferred from the activity saved-state mechanism)` — that would be "persisting parent
  mode" by accident, and it is exactly the accident that is easy to ship.
- Process start ⇒ locked, always, before the first frame. Flow states the same rule in prose:
  "It locks at the first start of the process" `[src: references/flow/.../applock/AppLock.kt:22-26]`,
  and keeps its `sessionUnlocked` in memory in the analogous case
  `[src: references/detoxdroid/.../features/CommitmentPasswordFeature.kt:86-89]`.
- Configuration change ⇒ still unlocked (the process survived); rotation must not lock the parent.

### 6.2 Why not persist, and what the consequence is

Persisting "open" across process death means persisting *either* a boolean *or* a deadline:

- A persisted **boolean** makes "process death" a permanent unlock: force-stop, crash, low-memory
  kill, or a reboot leaves parent mode open with no re-authentication. That is a security
  regression for a feature whose entire purpose is "the child who picks this up later cannot reach
  the settings".
- A persisted **deadline** must be expressed in a clock that survives reboots. That is the trusted
  clock (§3.2), which after a reboot is wall-clock-derived and therefore *child-adjustable forward*.
  You would be spending a security property to save the parent one PIN entry.

The consequence of the in-memory choice is one annoyance and it points the safe way: an edit in
progress is lost if Android kills the process, and the parent re-enters the PIN. For a settings
screen that is acceptable; do not design around it.

### 6.3 What *should* be on disk

- the PIN record (§2.4) and the `setup.completed` marker;
- the attempt counter and the integrity-locked deadline (§3);
- nothing else that could imply "parent is here".

Two related facts to put in the README and in the setup screen, because a normal person will assume
the opposite:

1. **`Clear data` is a full reset** of the PIN, allowlist, budget and history. The app cannot detect
   it (everything it could have written is gone), and `allowBackup="false"` means it cannot be
   restored either `[src: app/src/main/AndroidManifest.xml:7]`. The researched note reaches the same
   conclusion for the whole category: "Clear app storage … Only meaningful with a server-side or
   DO-side copy of the policy" `[src: docs/research/parental-control-oss.md §3]`.
2. **Uninstall is unblocked** without Device Owner (out of scope) — so the honest promise is "the
   child cannot get past the gate from inside the app", not "the child cannot get past the gate".

This is the misunderstanding a normal person will have, in one sentence: *"the PIN protects the
settings"* — in fact it protects them from a child who uses the app, and not at all from a child who
uses Android Settings.

---

## eytb için öneri

Proposed shape. No full code, just the seams and the numbers.

### Modules

- **`:auth` (new, pure Kotlin/JVM, no Android types — same rule as `:policy`).** Contains:
  - `PinRecord` — `alg`, `iterations`, `salt`, `hash`, serialised as
    `pbkdf2-sha256$v1$it=600000$<salt-b64>$<hash-b64>`;
  - `PinHasher` — PBKDF2-HMAC-SHA256 (600 000 iters, 16-byte `SecureRandom` salt, 32-byte output),
    `MessageDigest.isEqual` comparison; `javax.crypto` exists on both JVM and Android, so the tests
    need no emulator;
  - `AttemptLimiter` — pure state machine over `(failedCount, lockedUntil)` with the ladder in
    constant form (`FREE_ATTEMPTS = 5`, `LADDER_MS = [30s, 1m, 2m, 5m, 10m, 30m]`, cap 30 min);
  - `RelockPolicy` — pure: `shouldLock(awayAt, now, timeoutMs)`;
  - interfaces `PinStore` and `AttemptStore` implemented by `:app`; both methods take the trusted
    `Instant` as a parameter (no clock abstraction of its own — the caller passes
    `TrustedClock.tick().instant`), so the limiter stays testable with a fake `Instant`.
  Alternative: put all of it in `:policy` if we would rather not add a module. Do not put it in
  `:app`: the whole point of the repo's test strategy is that this logic is verifiable without
  Android `[src: .scratch/eytb-v1/spec.md, "Test kararları"]`.
- **`:app`** gets the thin adapters: `PrefsPinStore` (two prefs files), `PrefsAttemptStore`
  (`commit()` on increment), a flush hook that writes `:policy.TrustedClock.anchor()` on every change
  and feeds it back through `fromAnchor(...)` at startup (this half already exists from ticket 08 —
  the limiter only has to *use* that clock, not build persistence), `ParentSession` (in-memory),
  `ProcessLifecycleOwner` observer, and the Compose screens.

### Behaviour, concretely

1. **First run** (no marker, no record): a setup screen — "PIN belirle (6 hane)", confirm, then the
   ladder explanation, then channel selection. This screen is the only place a PIN can be created
   without an existing PIN.
2. **Cold start**: child mode, always. Parent mode requires the PIN.
3. **Gate**: `BasicTextField` (numeric, password visual transform) + 48 dp keypad + explicit "Giriş".
   `FLAG_SECURE` on the activity. Errors announce remaining attempts. Lockout shows `mm:ss` from
   the persisted deadline.
4. **On every attempt**: `limiter.guard()` → if locked, refuse without running the KDF; else
   `store.increment()` (commit) → `PinHasher.verify()` → success: `limiter.reset()` + unlock;
   failure: `limiter.penalise()` (persist).
5. **On ON_STOP**: start the away clock (elapsedRealtime). **On ON_START**: away ≥ 60 s ⇒ lock, then
   render. Lock now button in parent UI.
6. **PIN change**: old PIN through the same limiter, then write a fresh record with fresh salt and
   the current parameters; reset the counter.
7. **Lost/unreadable record**: a "locked, no way in" screen that explains the only exit is
   `Clear data`. No first-run fallback.
8. Keep `allowBackup="false"` and add a comment saying *why* (no PIN/allowlist restoration).

### Tests worth naming (in the repo's style)

- `PIN 600000 iterasyonla dogrulanir` with a fixed vector — proves the record format is stable.
- `yanlis_pin_sayaci_surec_olu_ve_dirilince_korunur` — limiter over a fake store, simulate kill.
- `saat_ileri_alinsa_da_bekleme_kisalmaz` (within a boot) and `reboot_sonrasi_bekleme_uzar_degil_kisalir_iddiasi_yok`
  (documenting the residual hole).
- `arka_planda_60_saniyeden_uzun_kalinca_ebeveyn_modu_kapanir` / `…kisa_kalinca_kapanmaz`.
- `surec_olumu_ebeveyn_modunu_kapatir`.
- `pin_kaydi_yoksa_ve_kurulum_isaretliyse_uygulama_kilitli_kalir` — the fail-closed test that the
  researched note demands `[src: docs/research/parental-control-oss.md §4, point 3]`.
- `deneme_artirmasi_dogrulamadan_once_yazilir` (increment-then-refund).

---

## Open questions

1. **PIN length**: is 6 acceptable to the product owner? The spec is silent, and this is the one
   decision that changes the offline arithmetic by 100×. (Recommendation: 6, fixed.)
2. **Cooldown cap**: 30 min (kinder to a legitimate parent, ~208 days to exhaust 4 digits) or 1 h
   (harsher, ~1.1 years)? Neither is a security difference; it is a support-ticket difference.
3. **`:auth` as its own module, or fold into `:policy`?** The repo currently has 4 modules; a fifth
   for ~300 lines may not be worth it.
4. **Does the app warn the parent, in the first-run flow, that clearing app data resets everything?**
   I would say yes, in one sentence, because the alternative is a support mail that reads like a
   security bug.
5. **Should the setup screen offer an export of the allowlist** (a file the parent can re-import) to
   soften a data-clear reset? That is a v2 feature with its own security story (the export contains
   no secret, so it is safe) — but it also gives the child a way to see the allowlist.
6. **Is a "device credential" fallback ever acceptable** (e.g. the tablet's own PIN) to shorten the
   lockout? No for v1 — the child usually knows the tablet's PIN, and auth-bound Keystore keys are
   destroyed by any lock-screen change (§2.3). Confirm this stays out.
7. **`FLAG_SECURE` app-wide or parent-only?** App-wide is one line and cannot be forgotten; it also
   kills child-mode screenshots and casting. I recommend app-wide for v1, revisit if a user asks.
8. **Does the lockout apply across a PIN change** (i.e. can a parent in a 30-min cooldown change the
   PIN)? Recommendation: no — the cooldown is the point.
9. **Autofill / IME**: should the PIN field be excluded from autofill and from third-party IME
   suggestions? Cheap (`importantForAutofill=no`-equivalent + `KeyboardType.NumberPassword`);
   confirm before someone ships a keyboard that learns the PIN.
10. **Language of the PIN screens**: the UI strings in `:app` are Turkish; the ladder explanation
    needs a short, calm sentence. Worth a design pass, not an engineering decision.

---

## Sources (all fetched 2026-12-12)

**Android docs**

- `developer.android.com/reference/javax/crypto/SecretKeyFactory` — algorithm table with API levels
  (`PBKDF2withHmacSHA256 | 26+`, `PBKDF2withHmacSHA1 | 10+`).
- `developer.android.com/jetpack/androidx/releases/security` — `security-crypto:1.1.0` released
  **July 30, 2025**; "Deprecated all APIs in favour of existing platform APIs and direct use of
  Android Keystore" (under 1.1.0-beta01, June 4, 2025).
- `.../reference/androidx/security/crypto/EncryptedSharedPreferences` — "Deprecated in 1.1.0 …
  Use `android.content.SharedPreferences` instead."
- `.../reference/androidx/security/crypto/EncryptedFile`, `.../MasterKey` — same deprecation,
  "Use `java.io.File`" / "Use `javax.crypto.KeyGenerator` with `AndroidKeyStore`".
- `developer.android.com/reference/androidx/lifecycle/ProcessLifecycleOwner` — composite-of-activities
  semantics, delayed ON_PAUSE/ON_STOP.
- `android.googlesource.com/platform/frameworks/support` (androidx-main),
  `lifecycle-process/.../ProcessLifecycleOwner.kt:69,112` — `TIMEOUT_MS = 700`.
- `.../reference/android/view/WindowManager.LayoutParams#FLAG_SECURE` — "preventing it from appearing
  in screenshots or from being viewed on non-secure displays".
- `.../reference/android/app/Activity#setRecentsScreenshotEnabled(boolean)` — hides the Recents
  snapshot only.
- `.../reference/android/security/keystore/KeyPermanentlyInvalidatedException` — auth-bound keys are
  "permanently and irreversibly invalidated once the secure lock screen is disabled … or forcibly
  reset".
- `developer.android.com/guide/topics/ui/accessibility/apps` — 48dpx48dp touch targets, content
  descriptions.
- `cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html` — Argon2id 19 MiB/t=2;
  bcrypt work factor ≥ 10 (legacy); PBKDF2-HMAC-SHA256 600 000 iterations.

**Artifact metadata**

- `repo1.maven.org`: `at.favre.lib:bcrypt` 0.10.2 (2023-02-12, jar 40 575 B, depends on
  `at.favre.lib:bytes:1.5.0`, jar 81 013 B); `org.mindrot:jbcrypt` 0.4 (jar 17 429 B);
  `com.lambdapioneer.argon2kt:argon2kt` 1.6.0 (2024-09-06, AAR 376 311 B, `.so` for 4 ABIs);
  `org.bouncycastle:bcprov-jdk18on` 1.87 (jar 8 492 458 B); `org.bouncycastle` 1.83 also checked.
- `dl.google.com/dl/android/maven2`: `androidx.security:security-crypto` 1.1.0 (lastUpdated
  2025-07-30, Tink 1.8.0 transitive); `androidx.lifecycle:lifecycle-process` 2.11.1 (AAR 19 824 B;
  latest is 2.12.0-alpha07).

**In-repo references (read-only)**

- `references/detoxdroid/app/build.gradle.kts:192-196` — security-crypto 1.1.0-alpha06 + jbcrypt 0.4.
- `references/detoxdroid/.../features/CommitmentPasswordFeature.kt:42-47` (the design comment),
  `:63-64` (3 attempts / 5 min), `:86-89` (in-memory session flag), `:397-436` (hash/verify,
  `BCrypt.hashpw(pw, gensalt(12))`, lockout via `TrustedClock.sync()`).
- `references/detoxdroid/.../data/EncryptedPrefs.kt:11-25,44-66,74-81` — AEADBadTag drift and
  "throw the store away"; `MasterKey` + `EncryptedSharedPreferences.create`.
- `references/detoxdroid/.../util/TrustedClock.kt:11-20,25-29,52-73` — elapsedRealtime + boot count +
  wall offset; the forward-jump caveat.
- `references/detoxdroid/.../commitment_password/CommitmentPasswordViewModel.kt:229-235` — lockout
  closes the dialog with no remaining time.
- `references/curbox/antiuninstall/.../Lock.kt:22,52-53,81-83` — unsalted SHA-256 in plain
  SharedPreferences, `==` compare (the anti-pattern; cite, do not copy).
- `references/flow/app/src/main/java/io/github/aedev/flow/applock/AppLock.kt:22-26,47-59,88-90,93-104,117`
  — ProcessLifecycleOwner + elapsedRealtime + PiP + lock-at-process-start.
- `references/flow/.../applock/AppLockPolicy.kt:13-16,18-43` — delays 0/1/5/15; `AwayClock`.
- `references/flow/.../applock/RecentsPreview.kt:12-30` — `setRecentsScreenshotEnabled` ≥ 33,
  `FLAG_SECURE` below.
- `references/webview-kiosk/.../ui/components/auth/CustomAuthPasswordDialog.kt:120-138,159,180-185`
  — UI-only 1 s delay as the "rate limit" (insufficient), `NumberPassword`.
- `docs/research/parental-control-oss.md` §3 (clear-data/DO table), §4 (fail-closed store, the
  Curbox hash), §8.3.
- `app/src/main/AndroidManifest.xml:7` — `android:allowBackup="false"`.
- `policy/src/main/kotlin/dev/eytb/policy/TrustedClock.kt:21-46,56-62,72-78,105-131` — pure clock;
  `Anchor` + `fromAnchor` + `anchor()`; `elapsedRealtime` (not `nanoTime`) requirement; the reboot
  bridge that only forbids going backwards. (Line numbers from the working tree as of 2026-12-12;
  the file is being modified by the ticket-08 implementation.)
- `.scratch/eytb-v1/spec.md` — the PIN line and the test-decision section.

**Measurements** — §1.1; JDK 21.0.13.1 on aarch64, OnePlus `PJZ110`, API 36, 2026-12-12. Benchmark
sources and jars lived in `$HOME/.cache/eytb-r`, outside the repo, and were deleted afterwards.

## Verification notes

1. **Least supported claims**: (a) the mid-range derating of 1.5–3× — I had no mid-range device and
   the ticket forbids running the app, so that row is an estimate; (b) that a rooted process running
   as the app's UID can use a non-auth-bound Keystore key — it follows from the Keystore model but I
   did not test it; (c) `PBKDF2withHmacSHA256` timing on ART (Conscrypt) — measured on a JVM, not
   on Android.
2. **What a sceptic should attack first**: the 60 s re-lock window (is it the right number for the
   parent workflow?) and the decision to store the hash *unencrypted*. The second is defensible
   (a hash is not a secret) but it is unusual enough that it should be an ADR line, not a comment.
3. **What could invalidate this in 30 days**: a new `androidx.security` release that un-deprecates or
   replaces the crypto APIs; an Android release that changes process-lifecycle semantics for media
   apps; Google shipping a platform PIN primitive.
4. **Not checked on purpose**: Play policy (we do not ship there), biometrics (out of scope by
   decision), Device Owner paths (out of scope for v1).
