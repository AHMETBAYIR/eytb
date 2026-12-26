# Release runbook

Operating procedure for shipping `dev.eytb`. Research and rationale live in
`docs/research/ticket-11-distribution.md`; this file is the part you do with your hands.
Where a claim below came from a command that was actually run in this repository, the
command and its output are quoted.

Language policy: commands and engineering notes are English, user-facing text is
Turkish first (the product's users are Turkish-speaking) with an English mirror.

Read the invariants in Appendix A before changing anything here. If a step and an
invariant disagree, the invariant wins and this file is wrong.

---

## 1. One-time setup

### 1.1 The build environment

```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
./gradlew :app:assembleDebug          # must be green before anything else
./gradlew :canary:run                 # must print "RESULT: PASS" and exit 0
```

Two machine facts that decide where a release may be built:

* On **this** device (aarch64 Termux) `~/.gradle/gradle.properties` contains
  `android.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2`. A
  different `aapt2` compiles `resources.arsc` differently, so an APK built here is
  **not** the APK F-Droid rebuilds. A release built on this phone can never receive
  F-Droid's signature copy.
* The SDK's own binaries are x86_64 and cannot even start here:

  ```
  $ "$ANDROID_HOME/build-tools/36.0.0/zipalign"
  bash: .../zipalign: cannot execute binary file: Exec format error
  ```

  (`apksigner` in the same directory does run — it is a shell script around a jar.)

**Rule: release builds and release signing happen on an x86_64 machine without the
aapt2 override** (CI container or VM). This device is for development, canary runs and
throwaway signature drills. Signing must not happen in CI (see 1.4).

### 1.2 Generate the release key — once, offline

```bash
mkdir -p ~/.eytb-keys && chmod 700 ~/.eytb-keys
keytool -genkeypair -v \
  -keystore ~/.eytb-keys/eytb-release.jks \
  -alias eytb \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=eytb, O=eytb, C=TR"
```

* `-validity 10000` is ~27 years. Android requires the signing certificate to outlive
  the app: when it expires, users can no longer upgrade in place.
* This is the only identity `dev.eytb` will ever have. Android refuses an in-place
  update whose signing certificate differs from the installed one. There is no
  "re-key" operation that saves existing users.

### 1.3 Where the key lives

| Copy | Where | Notes |
|---|---|---|
| 1 | Password manager, as an **attachment** | recoverable from any device you can log in from |
| 2 | Offline USB stick in a drawer, inside an age/GPG encrypted file | survives account lockout |
| 3 | Encrypted cloud object | survives the house |

* The keystore file is `~/.eytb-keys/eytb-release.jks`, mode `600`, **outside the
  repository**. `.gitignore` also refuses `*.jks`, `*.keystore` and
  `keystore.properties` so a stray copy in the tree cannot be committed.
* Passwords: two distinct secrets (keystore and key), stored in the password manager,
  never in the repo, never in shell history. Pass them to `apksigner` as environment
  variables (see 2.3) so they never appear in `ps` or `~/.bash_history`.
* Publish the **certificate** — never the key. `apksigner verify --print-certs` prints
  the SHA-256 digest; that digest goes into the README, every release note, and both
  copies of the F-Droid metadata (`AllowedAPKSigningKeys`).

As of 2026-12-13 the key exists and has been used once for real:

* keystore `~/.eytb-keys/eytb-release.jks`, alias `eytb`, RSA 4096, valid until 2054-04-30
* certificate SHA-256 `dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03`
* secrets in `~/.eytb-keys/passwords.env` (mode 600, outside the tree) **and** in the owner's
  password manager — the value itself is written nowhere else

`docs/release/signing.md` is the page you open when you sign: build steps, the measured
`apksigner` output, where each copy of the fingerprint belongs, and the seven things only a
human can do.

### 1.4 What is lost if the key is lost — say it plainly

**A lost signing key ends the update path for every installed copy. There is no
recovery.** Not "difficult": impossible. Android will not install an APK signed by a
different certificate over an existing one, so there is no way to hand users a fix.

The three remaining options, all of them bad:

1. **Reinstall with a new certificate.** Every user uninstalls first, which deletes the
   PIN, the channel allowlist, the budget ledger and the downloads. Only survivable if
   an **Export / Import settings** screen exists — which is why it is a v1 requirement,
   not a nice-to-have (`android:allowBackup="false"` already removed every other
   recovery path).
2. **New application id.** A second app; old installs are orphaned forever.
3. **Rotation.** Only possible *while the old key still exists* (`apksigner rotate`,
   APK Signature Scheme v3). With `minSdk 26`, devices on API 26–27 cannot change
   signing certificates at all. **Plan for no rotation.**

Consequences that follow from this, and are not negotiable:

* Never distribute an APK whose signature F-Droid will not also publish.
* Never sign "just to get something out" with a throwaway key: the first signature is
  the permanent identity.
* Never put the key on a GitHub Actions secret. A compromised repository plus a CI key
  equals a malicious update signed by us, and reproducible builds would not catch it —
  F-Droid verifies source against binary, and the attacker would own the source. Sign
  locally, upload the APK, let CI produce only *unsigned* artifacts.

A **separate** key signs the F-Droid repository index (`fdroid init`). Losing that one
is a much smaller event: users re-add the repository. Back it up too, and keep it off
the web host.

---

## 2. Signing a release APK

Order is fixed: **`zipalign` first, `apksigner` second. Never re-align after signing.**

### 2.1 Prove the extractor before you build

```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
./gradlew --no-daemon :canary:run
```

It must print `RESULT: PASS` and the extractor version you intend to ship. If it does
not, stop and read section 4. There is no exception to this step.

### 2.2 Build and sign in one step (the measured path)

`app/build.gradle.kts` applies the repository's `signing.gradle.kts`, which reads the key
from the environment and lets AGP align and sign during `assembleRelease`:

```bash
. ~/.eytb-keys/passwords.env   # EYTB_KEYSTORE, EYTB_KEY_ALIAS, both secrets
./gradlew --stop               # a daemon keeps the environment it was started with
./gradlew --no-daemon clean :app:assembleRelease
```

Output: `app/build/outputs/apk/release/app-release.apk` — **already aligned and signed**
(13.1–13.5 MB for versionCode 1 when measured on 2026-12-13; the size and the APK digest
vary between runs because the dex split does — see §6.3 — its existence will not). The build prints one line naming the keystore and the certificate SHA-256, so
the fingerprint is visible in the log you will paste into the release note.

With no `EYTB_KEYSTORE_PASSWORD` in the environment the same command prints a SKIPPED line
and produces `app-release-unsigned.apk` instead. A password that is present but wrong is a
**build failure**, not a skip — deliberately, because an APK signed by another certificate
cannot be installed over the previous one. Full semantics and the exact output:
`docs/release/signing.md` §1–§2.

Building from a dirty tree is not a release: AGP embeds VCS information, so the file
would claim a revision that does not describe it.

### 2.3 Align first (only for an artefact built elsewhere)

Use §2.3–§2.4 only when the APK was built on another machine — the CI produces **unsigned**
APKs on purpose, because the key must never be in CI. Order is fixed: `zipalign` first,
`apksigner` second, never the other way round.

```bash
zipalign -p -f 4 \
  app/build/outputs/apk/release/app-release-unsigned.apk \
  eytb-<X.Y.Z>-aligned.apk
```

### 2.4 Sign

```bash
export EYTB_KS_PASS='…'      # from the password manager, this shell only
export EYTB_KEY_PASS='…'

apksigner sign \
  --ks ~/.eytb-keys/eytb-release.jks --ks-key-alias eytb \
  --ks-pass env:EYTB_KS_PASS --key-pass env:EYTB_KEY_PASS \
  --out eytb-<X.Y.Z>.apk eytb-<X.Y.Z>-aligned.apk

unset EYTB_KS_PASS EYTB_KEY_PASS
```

Use `apksigner`, never `jarsigner`: `jarsigner` produces only the v1 (JAR) scheme, which
is not what modern devices verify. The APK §2.2 produces has v2 and v3 signatures and no
v1 — expected at `minSdk 26`, and what `apksigner verify --verbose` should show.

### 2.5 Verify before publishing

```bash
apksigner verify --verbose eytb-<X.Y.Z>.apk | head -6
apksigner verify --print-certs eytb-<X.Y.Z>.apk | grep SHA-256
```

Expect `Verifies`, `v2 scheme: true`, `v3 scheme: true`, and the SHA-256 digest you
published. A digest you do not recognise means you used the wrong keystore — stop and
find out why before uploading.

### 2.6 Why never `zipalign` after `apksigner`

`zipalign` rewrites the ZIP and drops the APK Signing Block, which is where the v2/v3
signatures live. Measured in this repo's release APK on 2026-12-12:

```
$ zipalign -p -f 4 eytb-signed.apk eytb-zipaligned-after-sign.apk   # exit 0, no warning
$ apksigner verify --print-certs eytb-zipaligned-after-sign.apk
DOES NOT VERIFY
ERROR: JAR signer DRILL.RSA: JAR signature META-INF/DRILL.SF indicates the APK is
       signed using APK Signature Scheme v2 but no such signature was found. Signature stripped?
ERROR: ... v3 but no such signature was found. Signature stripped?
```

`zipalign` exits **0** while destroying the signature. If you aligned after signing,
re-sign from the *unsigned, aligned* file — do not "fix" the tampered one.

### 2.7 Smoke test on the real tablet

```bash
adb install -r eytb-<X.Y.Z>.apk
```

Then, by hand: play a video from an allowlisted channel; open a video from a channel
that is not on the list and confirm it is **refused**; shorten the budget and confirm
playback stops with the "budget spent" message; put the tablet in airplane mode and
play a downloaded video. This is the product's real acceptance test — the canary proves
extraction, only a human proves the gate.

---

## 3. Bump and ship: the only change is the extractor version

Expected human time: **15–20 minutes**. If it takes longer than that, the rhythm will
decay, and the rhythm is the product. A release is *the commit tagged `vX.Y.Z` whose
built APK carries that versionCode/versionName* — nothing more.

### 3.1 Decide the version

`versionCode = MAJOR*10000 + MINOR*100 + PATCH`, written as a literal integer, and
`versionName = MAJOR.MINOR.PATCH`. An extractor bump is a **PATCH**: `v0.1.1` → `101`.

Two rules that break users if ignored:

* `versionCode` only ever increases. Android and F-Droid both refuse an update that
  does not go up, so the release would look shipped and reach nobody. The canary gate
  in `.github/workflows/canary.yml` fails the build when the pin moves without a bump.
* The changelog filename **is** the versionCode: `fastlane/metadata/android/<locale>/changelogs/101.txt`.
  No padding, no prefix.

Current state of the tree: `versionCode = 1` with `versionName = "0.1.0"`, and the
changelog file is `changelogs/1.txt`. Whatever the first public APK carries, adopt the
formula from the next release onward and keep the four numbers (tag, versionName,
versionCode, changelog filename) in agreement. Because nothing has been released yet,
changing versionCode now costs nothing; after the first download it is permanent.

### 3.2 Check the upstream tag exists as a JitPack artifact

```bash
TAG=v0.28.0     # the upstream tag you intend to ship
curl -sS -o /dev/null -w '%{http_code}\n' \
  "https://jitpack.io/com/github/TeamNewPipe/NewPipeExtractor/$TAG/NewPipeExtractor-$TAG.pom"
```

`200` means the tag is built and servable. Anything else means JitPack has not built it
(multi-module commit builds are broken upstream — always use a **tag**, never a commit).

### 3.3 Change exactly one dependency line

`gradle/libs.versions.toml`:

```toml
newpipeExtractor = "v0.28.0"
```

That file is the only place the extractor version may live (ADR-0002). Nothing else in
`[versions]` moves in a patch release.

### 3.4 Bump the version, in `app/build.gradle.kts`

```kotlin
versionCode = 101
versionName = "0.1.1"
```

Literals. F-Droid scrapes these files and never runs build code, so a computed version
number breaks its update checker.

### 3.5 Write both changelogs, before you tag

```bash
$EDITOR fastlane/metadata/android/tr/changelogs/101.txt
$EDITOR fastlane/metadata/android/en-US/changelogs/101.txt
```

Maximum 500 characters, plain language, and say which extractor the release carries
(support asks "which extractor are you on?" and needs a definite answer). These files
must be **inside the tagged commit**; F-Droid reads metadata from the latest tagged
version, not from `master`.

### 3.6 Regenerate dependency verification metadata

A new extractor jar is a new checksum; without regeneration the build fails on
purpose. Do it in the same commit as the bump:

```bash
./gradlew --write-verification-metadata sha256 \
  :app:assembleRelease :app:assembleDebug :canary:run \
  :policy:test :gate:test :auth:test :data-index:test :data-extractor:test
git diff --stat gradle/verification-metadata.xml   # review: only the extractor should move
```

Section 5 explains what to look at and when to refuse, including why a generation run
on a warm cache is not proof that a fresh CI runner will pass.

### 3.7 Prove it, then commit

```bash
./gradlew --no-daemon :canary:run \
  :policy:test :gate:test :auth:test :data-index:test :data-extractor:test
git status --porcelain        # the five files above, nothing else
git add -A && git commit -m "release: eytb 0.1.1 (extractor v0.28.0)"
```

The canary now proves the *new* extractor — that is the entire point of the release.

### 3.8 Build, sign, tag, publish

Run section 2 on the release machine, then:

```bash
git tag -a v0.1.1 -m "eytb 0.1.1"
git push origin HEAD --tags

git archive --format=tar.gz --prefix=eytb-0.1.1/ -o eytb-0.1.1-src.tar.gz v0.1.1
sha256sum eytb-0.1.1.apk eytb-0.1.1-src.tar.gz > SHA256SUMS
```

Upload `eytb-0.1.1.apk`, `eytb-0.1.1-src.tar.gz` and `SHA256SUMS` to the GitHub release.
The source tarball next to the binary is the GPL-3.0 §6(d) obligation, and the release
body carries the changelog, the extractor version and the signing fingerprint.

### 3.9 Our F-Droid repository

```bash
cp eytb-0.1.1.apk <repo>/fdroid/repo/dev.eytb_101.apk
cd <repo>/fdroid && fdroid update      # verifies the APK against AllowedAPKSigningKeys
fdroid deploy
```

Then verify from a phone: F-Droid client → update offered → install in place. If the
update is not offered, the versionCode did not increase — that is the failure mode this
whole section exists to prevent.

### 3.10 After publishing

Update the README "Download" block if the extractor version appears there. Keep the
last three APKs (`ArchivePolicy: 3`). Never delete the source tarball of a version that
was ever downloadable.

---

## 4. When the canary stays red for a week

This is the hard case, and it is an **operating** question, not a technical one. The
canary is the project's only sensor; a red canary is not a build gate someone forgot to
fix.

### 4.1 What we never do

* Never ship a version that does not turn the canary green.
* Never edit the canary assertion to make it pass. A green lie is worse than a red truth.
* Never tell users to reinstall. Reinstalling deletes the PIN, the allowlist and the
  budget, and fixes nothing.
* Never publish a "fix" that has not played a video.

### 4.2 Timeline and owner actions

| Day | Action |
|---|---|
| 0 | Reproduce locally: `./gradlew --no-daemon :canary:run` at the shipped commit. Read the failure: `ContentNotAvailable`, `403`, empty stream list, or a `pot=` line. Classify: upstream extraction / YouTube client change / our environment. |
| 1 | Open a dated issue titled with the symptom. Put a one-paragraph status at the top of the README **Download** section — that is the canonical status page and it needs no release. |
| 7 | Post a dated update: what changed, what did not, link to any upstream issue. Say plainly that no update exists yet. |
| 14 | If a candidate upstream fix only partially works, ship it as a **clearly labelled beta**: GitHub prerelease only, never the stable repo, never the F-Droid repo. |
| 30 | If playback is still broken and upstream is silent, invoke the ADR-0002 fallback threshold ("NewPipeExtractor dark for a quarter, or ≥2 consecutive months of unfixed playback regressions"). That is an architecture decision, not a release decision. |

### 4.3 What users are told

Paste-ready, short, non-technical, no blame, and nothing that makes it worse.

Turkish:

> **Oynatma şu anda çalışmıyor — bu sizin yaptığınız bir şey değil.**
> YouTube kendi tarafında bir şeyi değiştirdi. Uygulama güvenli; ayarlarınız, kanal
> listeniz ve indirmeleriniz yerinde ve kaybolmayacak. Yeniden kurmak işe yaramaz ve
> kurulumunuzu siler, lütfen yapmayın. YouTube ile konuşan üst kaynak kütüphanenin
> düzelmesini bekliyoruz; şu an kurulacak düzeltilmiş bir sürüm yok. Sürüm çıktığında
> burada duyuracağız ve gerçekten video oynatmadıkça "düzeltme" yayınlamayacağız.

English:

> **Playback is currently broken — this is not something you did.**
> YouTube changed something on their side. The app is safe and your settings, allowlist
> and downloads are unchanged and will not be lost. Reinstalling will not help and will
> erase your setup, so please don't. We are waiting on the upstream library that talks to
> YouTube; there is no fixed version to install yet. We will post an update here as soon
> as there is one, and we will not publish a "fix" until it actually plays a video.

Two product-specific facts belong in the same message, because both are true and both
reduce harm:

* The content gate is fail-closed, so an extraction outage shows up as **refusal**, not
  as wrong content. Tell parents: "the app will refuse rather than show something it
  cannot verify."
* **Downloads still play** during an outage (they are local files). This converts a
  total outage into a partial one and is a real reason not to reinstall.

### 4.4 Do we ship a "degraded" build? No.

The decision, and why:

* An APK cannot fix an extraction outage. Every release must carry a green canary; a
  "degraded" build would be the one exception to the only rule the project has.
* A build whose only diff is a status message costs a versionCode, a signature, two
  changelogs and a repository update, and delivers no capability.
* Any automatic update ping or "canary is red" flare shipped inside the app is the
  `Tracking` anti-feature by F-Droid's own definition ("checking for updates without
  your knowledge or permission"). The app currently declares only `NonFreeNet`; that
  stays true.

  > **Note (2026-12-16, ADR-0034 addendum):** since 0.12.0 the app **does** check for updates
  > once a day, by product-owner decision — only while it is in the foreground, with no
  > scheduled job. F-Droid is no longer a target (AGENTS.md); if it became one again, this
  > would fall under `Tracking` and the decision would have to be revisited. The parent-card
  > text and the README state the daily check explicitly.

What we ship instead is **text**, in three places that already exist: the README status
paragraph (canonical), the release notes of the last good version, and — if we are listed
on f-droid.org — a note in the fdroiddata description. That last one has a trap: a
fdroiddata `description.txt` **overrides** the fastlane description, so it has to be
removed again once the outage is over, or the two texts silently diverge.

Changing the refusal *wording* inside the app ("can't verify this video" versus "YouTube
is having problems") is a code change with support consequences; it belongs in the next
ordinary patch release, not in a fire drill, and it cannot be released while the canary
is red anyway.

### 4.5 When do we stop publishing?

Immediately, and only in one sense: **no new version ships while the canary is red.**
That starts on day 0, not day 7. What does *not* stop:

* the daily canary (it is the only signal; a silent sensor is worse than a red one),
* the availability of the last good APK (pulling it strands users on a worse path and
  breaks the GPL source offer),
* the repository and its signing key.

Day 7 is when the *communication* becomes a standing item rather than a same-week fix;
day 14 is when a partial fix may go out as a beta in a separate channel; day 30 is the
architecture threshold.

---

## 5. Dependency verification metadata

`gradle/verification-metadata.xml` pins the SHA-256 of every artifact the build resolves.
It exists because the extractor comes from **JitPack**, an on-demand build service: the
same tag can be rebuilt, so `v0.27.1` today is not provably the `v0.27.1` of tomorrow.
A checksum is not a signature — it proves the bytes did not change after we accepted
them, not who built them. That residual risk is what makes this file necessary.

### 5.1 Regenerating it

Only after an intentional dependency change, and in the **same commit** as the change:

```bash
./gradlew --refresh-dependencies --write-verification-metadata sha256 \
  :app:assembleRelease :app:assembleDebug :canary:run \
  :policy:test :gate:test :auth:test :data-index:test :data-extractor:test

git diff gradle/verification-metadata.xml
```

Two things were learned by doing this, and both matter for CI:

* **Include `:app:assembleRelease`.** Verified on 2026-12-12: generating from
debug/test tasks alone looks fine and then `:app:assembleRelease` fails with 26
unverified artifacts (`org.apache:apache:15`, `commons-codec:1.10`, `groovy:3.0.22`,
`com.android.tools.external.com-intellij:intellij-core:31.13.2`, `lint-*`, …) because
the release and lint configurations resolve tooling the debug build never touches.
That alone took the file from 516 to 530 components.
* **Include `--refresh-dependencies`, and prove the result the same way.** A warm
Gradle cache hides artifacts a fresh CI runner must still resolve. Measured here: after
a clean-looking generation (530 components) a forced re-resolution failed on
`org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.8.0` — a buildscript classpath POM that
had never been fetched locally because an older cached resolution won. Regenerating
with `--refresh-dependencies` produced 532 components; then
`./gradlew --refresh-dependencies :app:assembleDebug :app:assembleRelease :canary:run`
was green twice in a row (1m40s, then 47s). If that command is not green on a cold
cache, this file is not finished.
* **A Gradle *plugin* is a dependency too.** When `:index-room` added KSP for Room, the
build stopped at configuration time with `Error resolving plugin [id:
'com.google.devtools.ksp'] … Dependency verification failed`, before any of our code
was compiled. Plugin markers are recorded by
`./gradlew --refresh-dependencies --write-verification-metadata sha256 help` — run that
first after adding a plugin, then the full task set above. The component count is not
a target (it was 608 once these modules and KSP/Room landed); what matters is that the
cold-cache build is green with the file, unchanged, in the tree.

### 5.2 When verification fails and you did not change anything: stop

`Dependency verification failed` on an unchanged build means the artifact bytes changed
under a pinned version — a rebuilt JitPack tag, a mirror serving something else, or a
genuine compromise. Do **not** regenerate to make it pass; that erases the only record
of what you had. Instead: compare the upstream tag's commit, read
`build/reports/dependency-verification/…/dependency-verification-report.html`, and
prefer moving to a new upstream tag whose bytes you hash once.

The mechanism works; measured on 2026-12-12 by flipping the extractor jar's digest to
zeros:

```
* What went wrong:
Execution failed for task ':data-extractor:compileKotlin'.
> Dependency verification failed for configuration ':data-extractor:detachedConfiguration1'
  One artifact failed verification: NewPipeExtractor-v0.27.1.jar
    (com.github.TeamNewPipe:NewPipeExtractor:v0.27.1) from repository maven
  This can indicate that a dependency has been compromised. Please carefully verify the checksums.
```

Restoring the correct digest made the same command green again.

### 5.3 What to add to a review

A verification-metadata diff for a routine extractor bump should touch exactly one
component (`com.github.TeamNewPipe:NewPipeExtractor` plus anything upstream genuinely
changed). A diff that adds a new group is a new dependency, and a new dependency in this
project needs its own argument — Media3's `cast`/`ffmpeg` artifacts are permanent no's.

---

## 6. Before the fdroiddata merge request

The recipe draft is `metadata/dev.eytb.yml`; its TODOs are the checklist. Preconditions:

1. **Three months of public history.** F-Droid's inclusion policy asks for it. The first
   commit is 2026-12-12, so a request before ~2027-03 is premature — and our own repo has
   no such rule, so publishing there matters more than being listed.
2. **`buildToolsVersion = "36.0.0"`** — AGP 9.5 requires Build Tools ≥ 36.0.0 (minimum and
   default), so F-Droid's buildserver must have 36.0.0 installed; the local override note in
   `gradle.properties` explains why this is pinned. (The old 35.0.0 pin was removed in the
   AGP 9 migration, 2026-12-26.)
3. **A reproducible build proven locally**, not assumed: build the same tagged commit
   twice in a clean container and compare the SHA-256 of the *unsigned* APK. Without it,
   `Binaries` + `AllowedAPKSigningKeys` cannot work, and dropping them means F-Droid signs
   with its own key and locks out everyone who installed ours. Measured 2026-12-13 on the
   reference phone, this is **not** satisfied yet: two builds of the same tree produced the
   same byte size (13,075,110) and different digests (`63c29ec9…`, `0d45286e…`). Do not open
   the MR expecting `Binaries` to verify until a clean x86_64 container reproduces byte for
   byte.
4. **A real fingerprint** in `AllowedAPKSigningKeys` (lowercase hex, no colons) from
   `apksigner verify --print-certs`. The draft carries a `<TODO:` marker on purpose.
5. **Metadata inside the tag**: the fastlane tree, `NOTICE`, and the changelog file for
   that versionCode. `fdroid lint dev.eytb` and `fdroid rewritemeta dev.eytb` before
   opening the MR (run inside a checkout of fdroiddata, not here).

The description in `fastlane/` is what users read. It states the two limits plainly — the
app depends on YouTube, a non-free network service, and the PIN protects the app, not the
device. Do not soften either sentence to get through review; both are the reason the
software can be trusted.

---

## 7. Runtime audit — what the shipped APK may contain

The feed's promise is structural, not a policy: **no third-party analytics/crash SDK, no
account, no ads**. Since ADR-0041 there is one first-party, default-on, opt-out **anonymous
usage counter** (random install id + version + Android API once a day; no content/channel/
history/profile/PIN/device id/ad id; server code does not read/store IP). It is direct
`HttpURLConnection` POST code to the configured `USAGE_PING_URL` — no SDK, no WorkManager,
no background scheduler. Ticket 11 asks for the rest to be provable, so here is the audit,
measured on the release build of 2026-12-13 (versionCode 1). Run it again before tagging; it
takes a minute and it is the only thing standing between a dependency bump and a false claim
in the store description.

### 7.1 Permissions the release APK actually requests

```bash
f=app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml
grep -o 'uses-permission[^/]*' "$f" | sort -u
```

Measured:

```
uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"
uses-permission android:name="android.permission.FOREGROUND_SERVICE"
uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"
uses-permission android:name="android.permission.INTERNET"
uses-permission android:name="android.permission.POST_NOTIFICATIONS"
uses-permission android:name="android.permission.WAKE_LOCK"
uses-permission android:name="dev.eytb.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
```

Six real permissions plus the signature-level permission AndroidX generates for itself.
What is **absent** matters more than what is present: no `AD_ID` (it would only arrive with
an ads or measurement SDK, and §7.2 shows none is on the classpath), no
`REQUEST_INSTALL_PACKAGES` (the app is not a self-updater), no `READ/WRITE_EXTERNAL_STORAGE`,
no `GET_ACCOUNTS`, no location, no contacts, no `READ_PHONE_STATE`. If any of those appears,
the answer is not a comment in the manifest — it is removing the dependency that pulled it in.

### 7.2 No third-party analytics, crash-reporting or account SDK on the runtime classpath

```bash
./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath \
  | grep -Ei 'firebase|crashlytics|play-services|analytics|sentry|bugsnag|appcenter|instabug|datadog|amplitude|mixpanel'
```

Measured: **no output** out of 702 resolved configuration lines. The runtime classpath is
Media3, AndroidX/Room/Compose, the extractor and its own transitive jars — nothing that
phones home. `allowBackup="false"` in the manifest, so the app's state is not copied off the
device either.

### 7.3 The debug surfaces do not ship

`app/src/debug` holds the debug bridge (an exported broadcast receiver) and the download
probe screen. Both must be absent from a release APK, and this is how you check that instead
of assuming it:

```bash
APK=app/build/outputs/apk/release/app-release.apk
for d in $(unzip -l $APK | awk '/\.dex$/{print $4}'); do
  printf '%s main=%s debug=%s\n' "$d" \
    "$(unzip -p $APK $d | strings | grep -c 'dev/eytb/MainActivity')" \
    "$(unzip -p $APK $d | strings | grep -c 'dev/eytb/debug/DebugBridge')"
done
```

Measured on the signed 4-dex release APK: `dev/eytb/MainActivity` present (control), 
`dev/eytb/debug/DebugBridge` **0 in every dex**; the same grep against `app-debug.apk` finds
31 hits, so the check is sensitive, not vacuous. The merged release manifest contains no
`DebugBridge`, `ProbeActivity` or `DownloadProbe` component either.

### 7.4 Licence and attribution

* `LICENSE` is the GPLv3 text; the app is **GPL-3.0, exactly v3** — no automatic upgrade
  to later versions (ADR-0005). `metadata/dev.eytb.yml` says `GPL-3.0-only`; the fastlane
  descriptions say GPL-3.0; the 75 adapted Flow-file headers say `eytb GPL-3.0`. All of them
  must keep saying the same thing.
* `NOTICE` names every bundled component and every project whose code was adapted, and
  `docs/ATTRIBUTION.md` is the detailed record (file → file, with line counts).
* Before tagging, confirm the two agree with the dependency list you are actually shipping:

  ```bash
  grep -rn "or later" --include=*.md --include=*.txt --include=*.yml --include=*.kts . \
    | grep -v '^./references/' | grep -v '/build/'
  ```

  Hits are only acceptable where the sentence is about an **upstream** project's own licence
  (NewPipeExtractor is `GPL-3.0-or-later`). A hit that describes eytb is a bug: ADR-0005 fixed
  the licence at v3 and the copied Flow/LibreTube code forces it. `docs/research/` keeps the
  pre-ADR-0005 analysis, including this phrase, on purpose — that is a record, not a claim.

---

## Appendix A — invariants

1. `zipalign` before `apksigner`. **Never** align after signing; `zipalign` exits 0 while
   stripping the v2/v3 signature.
2. `versionCode` is a literal, only increases, and equals the changelog filename.
3. Tags are `vMAJOR.MINOR.PATCH` and end in a digit (`UpdateCheckMode: Tags .*[0-9]$`).
4. No release from a dirty tree, and no release whose canary is not green.
5. No release built with `android.aapt2FromMavenOverride` set.
6. The signing key never enters the repository and never enters CI.
7. Only one signer for `dev.eytb` exists, and F-Droid publishes that signature or nothing.
8. The certificate fingerprint is `dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03`
   and it never changes. An APK with a different digest is not ours (`docs/release/signing.md`).
9. eytb is **GPL-3.0, exactly v3**. A later-version clause describes upstream projects only
   (ADR-0005).
10. No third-party analytics, no crash reporting, no account, no ads. The only outgoing
    non-YouTube/non-update request is the ADR-0041 anonymous usage ping (opt-out, HTTPS,
    random id + version + API only); prove no SDK/extra endpoint with §7, do not assume it.

## Appendix B — command index

```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk

./gradlew :app:assembleDebug                  # dev build
./gradlew :canary:run                         # the sensor; must print RESULT: PASS
./gradlew :app:assembleRelease                # signed if EYTB_KEYSTORE_PASSWORD is set,
                                              # otherwise app-release-unsigned.apk + one log line
. ~/.eytb-keys/passwords.env                  # then ./gradlew --stop, then assembleRelease
./gradlew :app:signingReport                  # fingerprint, independent of apksigner
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk   # expected fingerprint
apksigner verify --verbose app/build/outputs/apk/release/app-release.apk       # v2 true, v3 true

zipalign -p -f 4 <unsigned>.apk <aligned>.apk  # 1. align
apksigner sign --ks … --out <signed>.apk <aligned>.apk   # 2. sign
apksigner verify --print-certs <signed>.apk    # 3. verify + fingerprint
./gradlew --write-verification-metadata sha256 --refresh-dependencies \
  :app:assembleRelease :app:assembleDebug :canary:run \
  :policy:test :gate:test :auth:test :data-index:test :data-extractor:test
