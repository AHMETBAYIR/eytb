# Ticket 11 — Distribution, signing and the update rhythm

**Date:** 2026-12-12 · **Scope:** operations research, no code changes · **Question:** how does
`eytb` reach a family's tablet, and how does it keep working after YouTube breaks it?

**Evidence base.** F-Droid documentation fetched 2026-12-12 from `f-droid.org/en/docs/…`
(site build banner: *F-Droid 2026-12-10, fdroid-website 2.575*). Android documentation fetched
2026-12-12 from `developer.android.com`. Peer repositories read locally:
`references/newpipe` @ `a3e8fde` (2026-12-07), `references/libretube` (shallow clone, default
branch), `references/pipepipe`, `references/wizestream`. F-Droid build recipes fetched from
`gitlab.com/fdroid/fdroiddata/-/raw/master/metadata/…` on the same day. Anything I could not
verify is explicitly marked **(unverified)**. Policy changes; all F-Droid claims are dated.

> **Superseded in one respect (2026-12-13).** This document was written while eytb's licence
> was still `GPL-3.0-or-later`. ADR-0005 settled it on **GPL-3.0, exactly v3**, because the
> copied Flow/LibreTube code is v3-only — so every place below that describes *eytb's own*
> licence now reads `GPL-3.0` (F-Droid identifier `GPL-3.0-only`). Statements about *upstream*
> projects' licences (NewPipeExtractor is `GPL-3.0-or-later`) are facts and stay as they are.
> Signing status is measured and documented in `docs/release/signing.md`; the fingerprint is in
> `metadata/dev.eytb.yml`.

---

## TL;DR — the recommended distribution path

1. **Sign `dev.eytb` with our own key, starting at versionCode 1.** Android only allows in-place
   updates signed by the same certificate; the first signature is a permanent identity decision.
   F-Droid's own guide says: "one can't easily switch to them later because Android doesn't allow
   updates with a different signing key, meaning users would have to reinstall" (*Submitting…
   Quick Start Guide*, fetched 2026-12-12). The rule that follows is not "only one signer ever"
   (F-Droid can ship a second one, §1.1c) but: **never distribute an APK whose signature F-Droid
   will not also publish.**
2. **Primary channel: our own F-Droid-compatible binary repo** (`fdroidserver`, static hosting,
   `AllowedAPKSigningKeys` pinned to our certificate), **plus GitHub Releases carrying the
   identical APK**. Same signer on both, so they are interchangeable for users.
3. **f-droid.org is a discovery channel, not the primary one.** Submit after the project has
   ≥3 months of public history and a reproducible build, in the *exclusively developer-signed*
   mode (`Binaries` + `AllowedAPKSigningKeys`), so f-droid.org hands out our APK and a fresh
   install there updates from our repo without a wipe. Never let f-droid.org be the only source:
   its build cycle is measured in days, which is exactly the latency `eytb` cannot afford when the
   extractor breaks.
4. **No in-app APK installer in v1.** It requires `REQUEST_INSTALL_PACKAGES`, it makes the app a
   self-updater, and F-Droid's inclusion policy only tolerates it as *opt-in* consent that
   "clearly explains to users that they're choosing to bypass F-Droid's checks". A manual
   "Check for updates" link is enough; anything automatic and default-on is the `Tracking`
   anti-feature by F-Droid's definition.
5. **Declare `NonFreeNet`.** It is not optional framing; NewPipe and LibreTube both carry it with
   the reason "Depends on Youtube…" in fdroiddata. `Tracking`, `Ads`, `NonFreeDep`,
   `TetheredNet` do **not** apply.
6. **GPL-3.0 is satisfied structurally**: tag → source tarball at the same download
   location as the APK → `NOTICE` + About screen → no extra terms. F-Droid's own rebuild is
   additional evidence, not a substitute for our obligation.

| Decision | Value | Why (one line) |
|---|---|---|
| APK signer | eytb release key (RSA-4096, ~27 y validity) | The one signer we control; F-Droid can copy it, never the reverse |
| Repo signature | separate repo-index key (`fdroid init`) | F-Droid repos are identified by their index key |
| Primary update channel | our own F-Droid repo | hours, not days; no "unknown sources" per update |
| Secondary | GitHub Releases (same APK) | bootstrap + verifiability + GPL source location |
| f-droid.org | later, developer-signature publishing | discovery; accept the build-cycle lag |
| versionName | `MAJOR.MINOR.PATCH` | patch = extractor-only bump |
| versionCode | `MAJOR*10000 + MINOR*100 + PATCH` | monotonic, human-derivable, scrapable as a literal |
| Anti-feature | `NonFreeNet` only | talks to YouTube by design, no analytics, no ads |
| In-app updater | none in v1 | security + policy cost exceeds benefit |
| Play Store | excluded | no YouTube-scraping client ships there (see `unofficial-yt-clients.md` §3.3) |

---

## 1. Release signing that actually works

### 1.1 What F-Droid does today (2026-12-12)

F-Droid is not one policy but three shipping modes. Read them as a menu, because they decide
whether our own signed APK is even usable by F-Droid users.

**(a) Default — F-Droid signs with its own key.** From *FAQ – App Developers* (fetched
2026-12-12): "Packages not setup for reproducible builds are signed by F-Droid keys. F-Droid will
generate a new key for each app that is included." And: "if an app is also distributed in an APK
signed by the developer … then the F-Droid APK will have a different signature." The same page
spells out the consequence: "the user would have to take the additional step of uninstalling and
reinstalling the app … the app's private data is removed … so the user will probably want to
export that first, and re-import it afterwards."

**(b) Exclusively developer-signed.** *Reproducible Builds* (fetched 2026-12-12): "everything in
the metadata should be the same as normal, with the addition of the `Binaries` or `Builds.binary`
directive … and `AllowedAPKSigningKeys` … In this case, F-Droid will never attempt to publish APKs
signed by F-Droid. If `fdroid publish` can verify that the downloaded APK matches the one built
from the fdroiddata recipe, the downloaded APK will be published. Otherwise F-Droid will skip
publishing this version."

**(c) Both.** Same doc: "This approach allows publishing both APKs signed by the (upstream)
developer and APKs signed by F-Droid … This requires extracting and adding (upstream) developer
signatures to fdroiddata. These signatures are then later copied to the unsigned APK built from
the fdroiddata recipe." *Security Model* adds the part that matters for us: "At any time, the
developer's own signatures may be added to their app(s) in f-droid.org once reproducible builds
have been achieved. Additionally, releases signed by the f-droid.org key will continue to be
shipped. In the official F-Droid client app, the developer's own signature is the default for
fresh installs."

Reproducible builds are **not** an inclusion requirement — same FAQ: "Are reproducible builds
required? No. But we do consider them best practice." They are, however, the *only* route to modes
(b) and (c), and therefore the only route to shipping our own signature through f-droid.org.

One nuance worth getting right, because it changes the recommendation: in mode (c) two signatures
*do* coexist under one package id, and that is not a conflict. index-v2 records the signer per APK,
the client only offers an update whose certificate matches the one installed, and "the developer's
own signature is the default for fresh installs" (*Security Model*). Each user stays in their own
signature lineage; nobody uninstalls. Mode (b) is simply the cleaner variant for a new app that has
no pre-existing F-Droid-signed users.

### 1.2 The "we signed it ourselves **and** submitted to F-Droid" conflict

There is no rule against doing both. The conflict is physical, and it happens on the child's
tablet:

* Android refuses an update whose signing certificate differs from the installed one. F-Droid's
  FAQ states the mechanism: "The Android OS requires that for an app to be upgraded in place, it
  bears the same signature as the currently installed version."
* So if a parent installs our GitHub APK and later installs the f-droid.org build, Android refuses
  the update; the workaround is uninstall → reinstall → **data loss**. For `eytb` that data is the
  PIN, the channel allowlist, the budget ledger and the downloads — everything the product is.
  `app/src/main/AndroidManifest.xml` currently sets `android:allowBackup="false"`, so there is not
  even an ADB/cloud backup fallback.
* In the default mode, therefore, "we ship our own signed APK" and "f-droid.org ships its own
  signed APK" are both legitimate, but they are **two products that happen to share a package
  name**. Users cannot cross between them without a wipe.

The fix is mode (b) or (c): make F-Droid ship *our* signature. That is the only configuration in
which the sentence "install it from GitHub or from F-Droid, whichever you prefer" is true. It is
also why this decision cannot be deferred: if we ship an F-Droid-signed build first and only later
produce a reproducible one, every existing user is locked into F-Droid's key.

### 1.3 Recommendation for a small GPL project

**Own key from versionCode 1; own repo + GitHub now; f-droid.org later in mode (b), falling back
to (c) if the maintainers prefer to keep their own signer as well.**

Reasoning:

* Mode (a) buys nothing for a project whose selling point is *shipping a fix within hours*.
  F-Droid's build cycle is documented as batch-based: "it may take a few days to make it into the
  repository as the build process has several steps and runs only once a day" (*FAQ – App
  Developers*); "This build process is not running on a schedule, a cycle is started after the
  previous one has been published" (*Submitting… Quick Start Guide*). Both fetched
  2026-12-12. If mode (a) is the only channel, an extractor break lasts as long as F-Droid's
  queue, not as long as our fix takes.
* Mode (a) also means we have **no key at all**. That sounds like a benefit (nothing to lose) and
  is actually a dependency: we can never hand a user a build ourselves, and we can never migrate
  off f-droid.org without another wipe.
* Modes (b)/(c) cost one hard engineering task — byte-identical builds (section 2) — and buy an
  upgrade path for every user regardless of which build they installed, with no wipe. That is
  precisely what a non-technical parent needs.
* Both peer projects are reproducible on F-Droid's verification server today: LibreTube v32.1
  (versionCode 72, `compileSdk 36`, Gradle 9.4.1 wrapper) verified 2026-10-19; NewPipe 0.28.8
  (versionCode 1013) verified 2026-10-14 (`verification.f-droid.org/packages/…`, fetched
  2026-12-12). A Kotlin/Compose app of this shape is demonstrably reproducible; the risk is our
  toolchain, not the platform.

What we should **not** do: publish a debug-signed or locally-signed APK "just to get something
out", and only later decide the identity. That is the one irreversible mistake in this ticket.

### 1.4 Key management for a one-person project

Generate once, offline, and never in CI if it can be avoided:

```
keytool -genkeypair -v -keystore eytb-release.jks -alias eytb \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=eytb, O=eytb, C=TR"
```

* **Validity.** Android's signing guide (fetched 2026-12-12): "If you plan to support upgrades for
  an app, ensure that your app signing key has a validity period that exceeds the expected lifespan
  of that app. A validity period of 25 years or more is recommended. When your key's validity
  period expires, users will no longer be able to seamlessly upgrade." 10000 days ≈ 27 years.
* **Passwords.** Distinct keystore and key passwords; both in a password manager, not in the repo,
  not in shell history. `keystore.properties` stays outside version control (the `keystore.properties`
  pattern is Android's own recommendation; LibreTube uses exactly it and gitignores it).
* **Backups: 3-2-1.** (i) the keystore file in the password manager as an attachment; (ii) an
  age/GPG-encrypted copy on a USB stick in a drawer; (iii) an encrypted copy in cloud storage.
  Additionally, store the *certificate* (not the key) and its SHA-256 fingerprint in the README and
  on the download page so users and F-Droid can verify identity.
* **Where it lives.** Not on a GitHub Actions secret if avoidable. A secret plus a compromised
  repository equals a malicious update signed by us, which reproducible builds would *not* catch
  (F-Droid verifies source ↔ binary, and the attacker would own the source). For a single
  maintainer, sign locally on a machine that is not the build phone, upload the APK, and let CI
  produce only *unsigned* artifacts for testing.
* **Publish the fingerprint.** `apksigner verify --print-certs app-release.apk` → SHA-256 digest.
  Put it in README, in the release notes, and as `AllowedAPKSigningKeys` in both our repo metadata
  and the fdroiddata MR. Example of the practice: NewPipe's README publishes
  `CB:84:06:9B:…` and tells users to compare it.

**If the key is lost**, the honest answer is: there is no recovery. Android's docs are explicit —
"If you lose or misplace your key, you will not be able to publish updates to your existing app.
You cannot regenerate a previously generated key" (fetched 2026-12-12). Options, all bad:

1. **Reinstall** — same application id, new certificate. Every user must uninstall; every parent
   loses the allowlist and budget history unless the app has an export. This is the least-bad path
   and it is only survivable if export/import exists.
2. **New application id** — a second app in the store, old installs orphaned, reviews and links
   reset.
3. **Rotation** — only possible *while the old key still exists*: APK Signature Scheme v3 carries a
   proof-of-rotation record (Android 9+, `apksigner rotate`). With `minSdk 26` we would also have to
   keep signing with the old certificate for API 26–27 devices, because "Devices running Android
   8.1 (API level 27) or lower don't support changing the signing certificate"
   (`developer.android.com/about/versions/pie/android-9.0`, fetched 2026-12-12). Plan for no
   rotation.

**Consequence for the product, not just ops:** the ability to uninstall safely is a v1 feature.
`eytb` needs an explicit *Export / Import settings* (allowlist + schedule + budget state; never the
PIN hash) before the first public release. Without it, key loss, a channel switch, or a signed-APK
mistake costs a family its configuration, and there is no support channel that can fix it.

**Separate key:** the F-Droid repo index key (`fdroid init`) is a second key with a smaller blast
radius. A repo is "defined by having unique signing key" (*Security Model*), so losing it means
users must re-add the repository, not uninstall the app. Back it up too; keep it off the web server.

---

## 2. Reproducible builds

### 2.1 Is it required?

No. F-Droid's *FAQ – App Developers* (fetched 2026-12-12) says it plainly: "Are reproducible builds
required? No. But we do consider them best practice and hope you'll consider trying to make your
app reproducible."

But the *Quick Start Guide* adds the trap that makes this a first-release decision: "unfortunately,
one can't easily switch to them later because Android doesn't allow updates with a different signing
key, meaning users would have to reinstall. So we mainly encourage their use for new apps."

For us the requirement is conditional but sharp: **we need reproducibility if we want one signature
across GitHub and f-droid.org.** If we are willing to run our own repo forever and never be on
f-droid.org, we can skip it. That is a worse product decision (section 5).

### 2.2 What in *this* build breaks it

The current build is small and Java/Kotlin-only, which is the good case — F-Droid's docs note
"Apps completely written in Java and/or Kotlin tend to be unaffected" by embedded build paths and
NDK issues. The problems are all in the toolchain, not the code.

| # | Item | Today | Effect | Action |
|---|---|---|---|---|
| 1 | `android.aapt2FromMavenOverride` in `~/.gradle/gradle.properties` | points at Termux's aapt2 | **Fatal.** A different aapt2 binary compiles/links resources differently; `resources.arsc` bytes differ → no signature copy, no reproducible build | Never set for release. Build releases in a clean environment (CI container / x86_64 VM) where the Maven aapt2 runs |
| 2 | `buildToolsVersion = "35.0.0"` hard-coded in `app/build.gradle.kts` | a local workaround for the Termux SDK | The build now depends on that exact build-tools being installed or auto-downloadable wherever it runs; and signatures made by `apksigner` from build-tools ≥ 35.0.0-rc1 are, per F-Droid's docs, "unverifiable" by `apksigcopier` (fdroidserver#3299, still stated on the page fetched 2026-12-12) | Remove the constant, use AGP's default; if a pin is unavoidable, keep it out of the committed file. Sign with an `apksigner` that F-Droid documents as compatible, and *test with `apksigcopier`* |
| 3 | Signing tool | Termux `apksigner` in `$PATH` (`apksigner --version` → `0.9`, i.e. no usable version signal) | Signing procedure is not pinned; different ZIP alignment/signature block layout | Pin the absolute path to a known `build-tools/<ver>/apksigner`; use `apksigner`, never `jarsigner` (v1 only) |
| 4 | `local.properties` | gitignored, `sdk.dir=…` | Harmless for the APK bytes, but AGP ≥ 8.3 embeds VCS info (`META-INF/version-control-info.textproto`, including the revision). Building from a dirty tree means the APK no longer corresponds to the revision it claims | Build only from a clean checkout at the tag; never ship an APK built from a dirty tree |
| 5 | Gradle wrapper | `gradle-9.2.1-bin.zip`, **no `distributionSha256Sum`** | Version *is* honoured by F-Droid (buildserver symlinks `gradle` → `gradlew-fdroid`, a wrapper reimplementation that downloads the official distribution and verifies it against F-Droid's Gradle transparency log), but our own CI/download is unverified | Add `distributionSha256Sum` (NewPipe pins it) so local, CI and F-Droid all use the same, verified distribution |
| 6 | JitPack extractor | `com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` | JitPack is an on-demand build service; an artifact is not checksum-pinned in our tree, and no `verification-metadata.xml` exists | Pin the tag (already done), and add Gradle dependency verification so a swapped jar fails the build. JitPack **is** an allowed source for F-Droid ("trusted Maven repositories … Maven Central, Google Maven, OSS Sonatype, OSS JFrog, **JitPack.io** and Clojars", *Inclusion Policy*, 2026-12-12) |
| 7 | `org.gradle.parallel=true`, `org.gradle.caching=true` | enabled | Rarely affects `.dex` ordering; F-Droid documents CPU-count sensitivity as a known (rare) cause | Keep, but compare rebuilds on a 1-core and multi-core machine once; drop `parallel` if diffs appear |
| 8 | R8 / minify | `isMinifyEnabled = false` | *Good* — R8 is a documented source of non-determinism | Keep minify off for v1; if enabled later, re-test reproducibility |
| 9 | PNG crunching | default | aapt2's PNG optimiser is "not deterministic" per F-Droid's docs | Only if diffs show `res/*.png`; then disable the cruncher or pre-optimise and commit PNGs |
| 10 | `versionCode` / `versionName` | literals in `app/build.gradle.kts` (`1`, `"0.1.0"`) | F-Droid scrapes these; computed version numbers break its update checker | Keep them literal; if they ever move to `libs.versions.toml`, add `UpdateCheckData` |
| 11 | Signing key handling | n/a | Not part of reproducibility, but signing *after* `zipalign` and using v2/v3 changes bytes outside the ZIP entries | Let `apksigner` do alignment; do not re-zipalign after signing |

Explicitly checked, currently benign:

* **ZIP timestamps.** AGP zeroes them: F-Droid's docs note "starting with Gradle Android Plugin
  v2.2.2, timestamps in the APK file's ZIP metadata are automatically zeroed out." We must not
  reintroduce one (no build-time `BuildConfig` timestamp, no generated file with a date).
* **ZIP entry ordering and `@aar` resolution order.** Non-deterministic ZIP ordering was an Android
  Studio bug fixed in AGP 7.1+ (we are on 8.13.2); dependency/AAR ordering only becomes visible if
  resolution order changes, which a clean build from a pinned catalog avoids. This is the "sensitive
  to sort order" class the docs warn about, and it is the reason to compare two clean builds rather
  than trusting the first one.
* **D8.** We are not minifying, so only dexing runs; F-Droid documents CPU-count sensitivity as rare
  (see row 7) — test once on a 1-core machine.
* **NDK.** None. "Anything built using the NDK will be much more sensitive" does not apply.
* **`:canary`'s `processResources`.** Not in the APK. JUnit 5 does not ship either.
* **`local.properties`.** Gitignored and supplied by the builder; F-Droid writes its own.

### 2.3 Pin list (make these explicit and machine-checked)

* Gradle wrapper: version **and** `distributionSha256Sum`.
* AGP 8.13.2, Kotlin 2.2.20, Compose BOM 2025.10.01 — already pinned in `gradle/libs.versions.toml`;
  keep that file the only place versions live (it is also the single line the extractor bump edits).
* `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26` — literal.
* Build-tools: let AGP choose, or pin one version that F-Droid's buildserver ships; do not pin a
  version that only exists on the author's phone.
* JitPack artifact: tag + Gradle verification metadata.
* JDK: 17 or newer. We run the build on 21 with bytecode target 17; Gradle 9.2.1, AGP 8.13 and
  Kotlin 2.2 all accept JDK 17, and NewPipe builds on Gradle 9.9.1 with an explicitly installed
  `openjdk-17-jdk-headless` on the buildserver (its fdroiddata recipe, fetched 2026-12-12). So
  F-Droid's default JDK should suffice — confirm with the first test build rather than pinning a
  JDK version in the recipe.
* The commit being built: full 40-char hash in F-Droid metadata, and a clean tree.

### 2.4 Strip list

* `android.aapt2FromMavenOverride` from any release environment.
* `local.properties` from the release checkout (F-Droid creates its own).
* Signing material (`*.jks`, `keystore.properties`) from the repo and from CI artifacts.
* `build/`, `.gradle/`, `.kotlin/` from the release build (build from a fresh clone).
* Any release built from a dirty working tree.

### 2.5 How to know it worked

1. Rebuild the same commit twice on two machines (or locally twice in a clean container) and compare
   `sha256sum` of the **unsigned** APK.
2. Compare our signed APK against an F-Droid rebuild with `apksigcopier` / `diffoscope`
   (F-Droid recommends exactly these tools on *Reproducible Builds*).
3. Only then ask fdroiddata maintainers for mode (b) — or (c) if they prefer to keep an
   F-Droid-signed build alongside ours. If step 2 fails, stay in our own repo; do not ship a second
   signer.

Open risk, flagged: the current `fdroidserver` provisioning script (fetched 2026-12-12) installs SDK
platforms only up to `android-33` and build-tools up to `33.0.0`; `compileSdk 36` therefore depends
on the production buildserver image being ahead of that script or on AGP's SDK auto-download during
the build (the build does have network: Gradle itself is downloaded at build time). LibreTube's
`compileSdk 36` builds reproduce on the verification server, so this is solvable — but our
`buildToolsVersion` pin is an extra constraint that peer projects do not impose on the buildserver.
**(unverified:** the production image's exact package list.)

---

## 3. Versioning and the release runbook

### 3.1 Scheme

* `versionName = MAJOR.MINOR.PATCH`, e.g. `0.1.0`, `0.1.1`, `0.2.0`.
* `versionCode = MAJOR*10000 + MINOR*100 + PATCH`, written as a literal integer:
  `0.1.0 → 100`, `0.1.1 → 101`, `0.2.0 → 200`.
* Rules:
  * **PATCH** = extractor bump or bug fix; no UI change required.
  * **MINOR** = new screens/features.
  * **MAJOR** = a change that breaks the settings model (needs migration).
  * `versionCode` only ever increases; a build that is not a release never reaches users.
* Tags: `v<versionName>`, always the same shape (F-Droid's update checker uses a regex; a changing
  prefix breaks detection). Use `UpdateCheckMode: Tags .*[0-9]$` — the tag must end in a digit.
* The tag, `versionName`, `versionCode` and `fastlane/.../changelogs/<versionCode>.txt` must agree.
  F-Droid scrapes build files and "do[es] not run any build code, so do not use time-based
  versioning or any other sort of calculating your version at build time" (*FAQ – App Developers*,
  2026-12-12).

### 3.2 What "a release" means when the only change is a dependency bump

A release is **the commit that is tagged `vX.Y.Z` and whose built APK has versionCode/Name matching
that tag**, nothing more. An extractor bump is a normal PATCH release whose diff is:

```
gradle/libs.versions.toml        (one line: newpipeExtractor = "v0.x.y")
app/build.gradle.kts             (versionCode, versionName)
fastlane/metadata/android/en-US/changelogs/<versionCode>.txt   (new file)
fastlane/metadata/android/tr/changelogs/<versionCode>.txt      (new file, optional → falls back)
CHANGELOG.md                     (optional, human-readable)
```

There is no separate "dependency release" concept. The release notes and the About screen say the
extractor version, so support can ask "which extractor are you on?" and get a definite answer.

### 3.3 Automated vs human

**Automate (CI):**
* daily `:canary:run` (already exists) + a second video probe (Blender `aqz-KE-bpKQ`) so one
  region/one video cannot produce a false red;
* on tag push: `:app:assembleRelease` **unsigned** artifact + `:policy:test`/`:gate:test`;
* version consistency check: tag `vX.Y.Z` ↔ `versionName` ↔ `versionCode` ↔ changelog file exists;
* fastlane metadata lint (length limits, file presence), like WizeStream's
  `.github/workflows/fastlane-metadata.yml`;
* source tarball generation (`git archive`) and `sha256sum` of every artifact;
* publishing the APK to our F-Droid repo (`fdroid update` + `fdroid deploy`) can be automated once
  the repo key handling is decided.

**Keep human:**
* deciding *whether* a red canary is upstream breakage, our config, or a YouTube experiment;
* the smoke test on a real tablet (install, play an allowlisted video, confirm a non-allowlisted one
  is refused, confirm the budget stops playback) — this is the product's real acceptance test;
* writing the changelog in language a parent understands;
* signing (offline key) and tapping "publish";
* the fdroiddata MR and the conversation with maintainers.

The whole patch-release path should be ≈15–20 minutes of human time. If it is not, the rhythm will
decay — and the rhythm is the product.

### 3.4 When the canary is red for a week

The canary is not a build gate that someone forgot to fix; it is the only sensor the project has.
Rules:

1. **Never** ship a version that does not turn the canary green. Never edit the assertion to make it
   pass. (Ticket 01 already says this: "Canary kırmızıyken release akışı duruyor.")
2. **Never** ship a release built from an extractor bump that is unverified — that is how a working
   app becomes a broken app for every family at once.
3. Day 0: reproduce locally with the pinned tag (`./gradlew :canary:run`), read the failure
   (`ContentNotAvailable`, 403, empty stream list, `pot=` present). Classify it: upstream extraction
   vs. YouTube client change vs. our environment.
4. Day 1: open a pinned issue titled with the date and symptom, and put a one-paragraph status at the
   top of the README (the canonical status page; it needs no release). If we are listed on
   f-droid.org, the same note can go into the fdroiddata description via MR — but note that a
   fdroiddata `description.txt` *overrides* the fastlane description, so it has to be removed again
   once the outage is over, or the two texts silently diverge.
5. Day 7: post a dated status update with what changed since. If there is an upstream issue, link it.
   Say plainly that no update exists yet.
6. Day 14: if there is a candidate fix that only partially works, ship it as a **clearly labelled
   beta** in a separate release channel (prerelease on GitHub, not our stable repo), never to the
   stable channel.
7. Day 30: if playback is still broken and upstream shows no movement, invoke the ADR-0002 fallback
   threshold from `docs/research/unofficial-yt-clients.md` ("NewPipeExtractor going dark for a
   quarter, or ≥2 consecutive months of unfixed playback regressions") — that is an architecture
   decision, not a release decision.

**What we tell users** (paste-ready; short, non-technical, no blame, no instructions that make it
worse). English:

> **Playback is currently broken — this is not something you did.**
> YouTube changed something on their side. The app is safe and your settings, allowlist and
> downloads are unchanged and will not be lost. Reinstalling will not help and will erase your
> setup, so please don't. We are waiting on the upstream library that talks to YouTube; there is no
> fixed version to install yet. We will post an update here as soon as there is one, and we will not
> publish a "fix" until it actually plays a video.

Turkish:

> **Oynatma şu anda çalışmıyor — bu sizin yaptığınız bir şey değil.**
> YouTube kendi tarafında bir şeyi değiştirdi. Uygulama güvenli; ayarlarınız, kanal listeniz ve
> indirmeleriniz yerinde ve kaybolmayacak. Yeniden kurmak işe yaramaz ve kurulumunuzu siler, lütfen
> yapmayın. YouTube ile konuşan üst kaynak kütüphanenin düzelmesini bekliyoruz; şu an kurulacak
> düzeltilmiş bir sürüm yok. Sürüm çıktığında burada duyuracağız ve gerçekten video oynatmadıkça
> "düzeltme" yayınlamayacağız.

Two extra points specific to this product:

* Because the content gate is fail-closed (ADR-0001), an extraction outage shows up as *refusal*,
  not as wrong content. Say that to parents: "the app will refuse rather than show something it
  cannot verify." That is the safety story, and it is true.
* Downloads still play offline during an outage (they are local files). Mention it; it converts a
  total outage into a partial one and is a real reason not to reinstall.

---

## 4. F-Droid / Fastlane metadata

### 4.1 Where F-Droid reads from

F-Droid pulls app metadata from three places, in this precedence (*All About Descriptions, Graphics,
and Screenshots*, fetched 2026-12-12):

1. `metadata/<package>.yml` in fdroiddata (or in our own repo) — **overwrites everything**,
2. fastlane/Triple-T files in the app's source repo — overwrites what is in the APK,
3. the APK itself (name, icon).

Crucially: "F-Droid will only use metadata files from the latest release … fdroidserver will check
out the latest version it knows and scan the repository at the state of that version for metadata
files." So the metadata must be present **in the tagged commit**, not added later on `master`.

### 4.2 File layout (fastlane, in the app repo)

```
fastlane/metadata/android/
├── en-US/
│   ├── title.txt                    app name, ≤50 chars (optional)
│   ├── short_description.txt        ≤80 chars, mandatory, no trailing dot
│   ├── full_description.txt         ≤4000 chars, mandatory, HTML subset
│   ├── video.txt                    optional URL
│   ├── images/
│   │   ├── icon.png                 512×512
│   │   ├── featureGraphic.png       1024×500, landscape
│   │   ├── phoneScreenshots/1.png … 2+ (parent mode, feed, player, budget screen)
│   │   └── tenInchScreenshots/1.png … (this is a kids' *tablet* app — add these)
│   └── changelogs/
│       └── 100.txt                  filename == versionCode, ≤500 chars
└── tr/
    ├── title.txt
    ├── short_description.txt
    ├── full_description.txt
    └── changelogs/100.txt
```

* The fastlane tree may also live at the repo root as `metadata/<locale>/` (no `fastlane/` prefix),
  or under the declared `subdir` as `<subdir>/fastlane/metadata/android/<locale>/`. Our `subdir`
  will be `app`, so `app/fastlane/...` is valid too. Pick one location and never move it, because
  the update checker scans the repository at the latest tagged version.
* HTML in `full_description.txt` is a whitelist: `b, big, blockquote, br, cite, em, i, li, ol,
  small, strike, strong, sub, sup, tt, u, ul` plus `a href` "currently allowed, but might be removed
  without notice". `<img>`, `<script>`, `<style>`, `<iframe>` are forbidden. A newline becomes `<br>`.
* The "Latest" tab in the F-Droid client requires name, icon, summary, description, license, a
  "What's New" entry for ≥1 release, ≥1 graphic, and ≥1 translated item — so the Turkish files are
  not cosmetic.
* Screenshots are only taken from the upstream repo; fdroiddata "screenshots may not be added".

### 4.3 Turkish

Yes, supported, and it is the normal mechanism: a locale directory under
`fastlane/metadata/android/`. NewPipe ships `tr/full_description.txt`,
`tr/short_description.txt` and `tr/changelogs/*.txt` in its own repo (read locally, 2026-12-12), so
`tr` is a working locale code. The client "always prefer[s] localized metadata" and falls back to
`en-US`. Practical rule: translate `title`, `short_description`, `full_description` and *the latest*
changelog; older changelogs may stay English and will fall back cleanly. Do not add a `title.txt`
that duplicates `strings.xml` unless the app name should differ from the launcher label.

One caution: keep the `tr` description and the `en-US` description semantically identical about
permissions/anti-features. Reviewers read the English one; a mismatch is a review question.

### 4.4 `antiFeatures` — be accurate, this affects acceptance

The field lives in the **metadata YAML**, not in fastlane, and the values are a fixed vocabulary
(*Anti-Features* and *Build Metadata Reference*, fetched 2026-12-12). For `eytb`:

```yaml
AntiFeatures:
  NonFreeNet:
    en-US: Depends on YouTube for videos.
```

* **`NonFreeNet` — yes.** Definition: "the application promotes or depends entirely on a proprietary
  network service." `eytb` talks to YouTube's InnerTube endpoints; there is no way to point it at a
  free service. NewPipe and LibreTube both carry exactly this flag with "Depends on Youtube…" in
  fdroiddata (fetched 2026-12-12). Declaring it ourselves avoids a rejection round-trip.
* **`Tracking` — no, and this must stay true.** The definition explicitly includes "Checking for
  updates without your knowledge or permission" as a tracking example. So: no automatic update
  ping, no crash reporting, no analytics, no "anonymous usage". A manual, user-initiated version
  check is fine; a default-on one is not.
* **`Ads` — no.** No ad SDK, no ads.
* **`NonFreeDep` — no.** We do not require another proprietary app to run (no Google Play Services,
  no WebView BotGuard in v1 — the spike proved it is unnecessary).
* **`TetheredNet` — no.** That flag is for services that *could* be self-hosted but are pinned to one
  instance; YouTube is not self-hostable, which is what `NonFreeNet` already covers. This is the
  distinction F-Droid makes between the two flags, and applying both would be noise.
* **`NonFreeAssets` — no.** Icons/screenshots must be ours or freely licensed; do not use YouTube
  logos or channel avatars in screenshots (trademark, and F-Droid's "must not infringe third party
  rights … trademarks" clause). Blur/replace real channel art in screenshots.
* **`NoSourceSince` — no**, and it never will be: the source is a hard requirement of the project.

### 4.5 fdroiddata metadata (the MR we will send later)

```yaml
AntiFeatures:
  NonFreeNet:
    en-US: Depends on YouTube for videos.
Categories:
  - Internet
  - Multimedia
  - Online Media Player
License: GPL-3.0-only
AuthorName: <maintainer>
WebSite: https://<project site>
SourceCode: https://github.com/<org>/eytb
IssueTracker: https://github.com/<org>/eytb/issues
Changelog: https://github.com/<org>/eytb/releases
AutoName: eytb
RepoType: git
Repo: https://github.com/<org>/eytb.git

Builds:
  - versionName: 0.1.1
    versionCode: 101
    commit: <full 40-char hash>
    subdir: app
    gradle:
      - "yes"

AllowedAPKSigningKeys:
  - <sha256 of our signing cert, lowercase, no colons>
Binaries: https://github.com/<org>/eytb/releases/download/v%v/eytb-%v.apk

AutoUpdateMode: Version
UpdateCheckMode: Tags .*[0-9]$
CurrentVersion: 0.1.1
CurrentVersionCode: 101
MaintainerNotes: |
  Playback depends on NewPipeExtractor; extractor bumps are patch releases.
  No analytics, no crash reporting, no accounts. Canary: <link>.
```

Notes on the fields:

* `commit` must be the full hash — the reference says "Don't use branch name or tag name."
* `Binaries` + `AllowedAPKSigningKeys` put us in mode (b)/(c); omit `Binaries` and F-Droid signs
  itself (mode a).
* `subdir: app` matches NewPipe and LibreTube recipes, both of which build this multi-module layout.
* `gradle: - "yes"` runs the Gradle wrapper's `assembleRelease`; the buildserver replaces `gradle`
  with `gradlew-fdroid`, which downloads the distribution named in
  `gradle/wrapper/gradle-wrapper.properties` and verifies it against F-Droid's transparency log
  (`fdroidserver/buildserver/provision-gradle` + `gradlew-fdroid` README, fetched 2026-12-12).
* `fdroid lint <id>` and `fdroid rewritemeta <id>` before submitting (the docs recommend both).
* Keep `MaintainerNotes` honest: reviewers read it, and it is where the "no analytics" claim belongs.

### 4.6 Metadata gotchas that cost review cycles

* **Application id vs. domain.** Policy says "It is advised to use an Application ID that stems from
  a domain name owned by the developer", and "Any application with a duplicate android application ID
  matching another domain name will receive automatic rejection" (fetched 2026-12-12). `dev.eytb`
  reads as the domain `eytb.dev`; if we do not own it, this is a question at review time. Renaming
  after the first signature is a new app — decide now (see open questions).
* **3 months of public development.** Inclusion policy quality criterion: "The application should
  have been actively developed for at least 3 months in public, unless … the application has been
  proven to have some users / the author has been maintaining other apps on F-Droid / … only for an
  event." The repository's first commit is 2026-12-12, so an f-droid.org inclusion request before
  ~2027-03 would be premature. Our own repo has no such rule and can start immediately.
* **License field** must be an SPDX identifier F-Droid recognises: `GPL-3.0-only` for us —
  exactly v3, which is what `LICENSE`, the fastlane description and ADR-0005 say. (NewPipe
  and LibreTube use `GPL-3.0-or-later`; that is their grant, not one we can pass on now that
  v3-only code is in the combined work.)
* **Changelog filename** must be the versionCode with no padding (`101.txt`, not `0101.txt`), ≤500
  characters, at the tag.
* **Screenshots/content suitable for children.** F-Droid's mission text says decisions consider "if
  an app is suitable for all F-Droid users, including children". A parental-control app is on the
  right side of that, but screenshots of arbitrary YouTube thumbnails are not. Curate them.

---

## 5. Update delivery without Play

### 5.1 The options, honestly compared

| Channel | How a parent updates | Latency after we build | Signature | Cost / risk |
|---|---|---|---|---|
| **f-droid.org main repo** | F-Droid client, search "eytb" | days (batch build cycle) | F-Droid's key (default) or ours via reproducible builds | Lowest friction discovery; slowest; policy review first |
| **Our own F-Droid repo** | Add repo URL once, then in-client updates | minutes–hours (our `fdroid update`) | ours | We host static files + a repo key; the parent must add one URL |
| **GitHub Releases** | Browser download, "install unknown apps", tap through | minutes | ours | Most steps; easy to strand; but essential as bootstrap + source location |
| **In-app updater** | Tap "update" in app | minutes | ours | `REQUEST_INSTALL_PACKAGES`, self-update trust problem, F-Droid consent policy |
| Play Store | not available | — | — | Excluded by the product/ToS reality |

### 5.2 For a kids' tablet app, which is least likely to strand a parent?

Ranked by "a non-technical parent ends up on a working version without thinking about it":

1. **F-Droid client + our repo added once.** The client checks for updates itself, shows a
   notification, installs in place, and never asks the parent to find a web page again. Adding a repo
   is a one-time paste of a URL; if we serve it at `…/fdroid/repo/`, the F-Droid client's intent
   filter catches the link and offers to add it (`Setup an F-Droid App Repo`, fetched 2026-12-12).
2. **f-droid.org main repo.** Even less setup (search and install), but updates arrive on F-Droid's
   schedule, not ours, and only after a successful inclusion review.
3. **GitHub Releases.** Fine for the first install and for the technically confident; bad as the
   only channel because every extractor break becomes "go find the release page again".
4. **In-app updater.** Best raw latency, worst trust story, and extra permissions.

The recommendation is therefore 1 + 3 now (same APK, same signature, so they interoperate), and 2
later as discovery.

A concrete anti-stranding measure that costs nothing: a stable **"Download" section in the README**
with (i) the F-Droid repo URL, (ii) the direct APK link, (iii) the signing fingerprint, and (iv) the
sentence "if you installed from X, update from X or from the F-Droid app — never reinstall to
switch". The failure mode we are preventing is a parent who reinstalls and loses the allowlist.

### 5.3 The security cost of an in-app updater

An in-app updater means:

* `REQUEST_INSTALL_PACKAGES` in the manifest. The platform reference (fetched 2026-12-12): "Allows
  an application to request installing packages. Apps targeting APIs greater than 25 must hold this
  permission in order to use `Intent.ACTION_INSTALL_PACKAGE`." Since Android 8.0 the user-facing
  control is the **per-app "Install unknown apps"** permission (`canRequestPackageInstalls()`),
  which the parent must grant to *our* app — a permanent grant, not a one-time prompt.
* The app now downloads and executes code outside any store's verification. Our update endpoint
  becomes a high-value target: whoever controls it controls every child's device with our
  signature. F-Droid's model exists precisely to avoid this single point of trust.
* F-Droid policy: "Applications must not download additional executable binary files (e.g. add-ons,
  auto-updates, etc.) without explicit user consent. Consent means it needs to be opt-in … and
  structured in a way that clearly explains to users that they're choosing to bypass F-Droid's
  checks if they activate it" (*Inclusion Policy*, fetched 2026-12-12). A default-on updater would
  also earn `Tracking` (see §4.4).
* Peer evidence: neither NewPipe nor LibreTube declares `REQUEST_INSTALL_PACKAGES` in its manifest
  (checked locally, 2026-12-12). Both are fast-moving clients with the same breakage profile as us;
  both chose F-Droid repos instead. That is the strongest available signal about what works.

**Verdict: not worth it in v1.** If it is ever added, it must be off by default, behind a parent-PIN
screen, with a sentence that says the app will install an APK itself and that this bypasses F-Droid,
and it must verify the APK's signing certificate against the pinned fingerprint before handing it to
the installer. Anything less is worse than asking the parent to open F-Droid.

---

## 6. GPL compliance mechanics

`eytb` links NewPipeExtractor (GPL-3.0-or-later; its grant is satisfied by v3) and will contain
adapted LibreTube/Flow code (GPL-3.0 *only*). The whole app is therefore distributed under
**GPL-3.0, exactly v3** (ADR-0005), identified on F-Droid as `GPL-3.0-only`. The following is
a reading of the licence text in this repo (`LICENSE`, GPLv3) and of the upstream projects, not
legal advice. What it requires in practice:

### 6.1 What must ship

* **Corresponding Source** for the exact binary: all source, plus "the scripts used to control
  compilation and installation of the object code" (GPLv3 §1). For us that is the whole repository
  — Gradle files, `gradle/wrapper/*`, `libs.versions.toml`, the four modules. It is *not* the
  signing key, and not `local.properties`.
* **§6(d) is our mechanism**: "Convey the object code by offering access from a designated place
  (gratis or for a charge), and offer equivalent access to the Corresponding Source in the same way
  through the same place at no further charge … you maintain clear directions next to the object
  code saying where to find the Corresponding Source." A GitHub Release with the APK plus a source
  tarball of the same tag satisfies this exactly, and the tag itself is the durable pointer.
* **License text + copyright notices** (§4/§5): `LICENSE` in the repo root (present), a `NOTICE`
  file, and an in-app "About / Licenses" screen that shows the GPL-3.0 text and the third-party
  components. The About screen matters because the APK can travel without the repo.
* **Modification notices** (§5(a)): "carry prominent notices stating that you modified it, and
  giving a relevant date" — for every adapted LibreTube file.
* **No additional restrictions** (§10): no EULA, no "non-commercial", no "do not redistribute", no
  DRM that prevents running a modified build.

A **written source offer** (§6(b)) is the wrong tool here: it is for physical media, must be valid
for three years, and is strictly worse than hosting the source. Do not write "source available on
request".

### 6.2 How GitHub Releases + F-Droid satisfy it

* GitHub Release for `vX.Y.Z` carries `eytb-X.Y.Z.apk`, `eytb-X.Y.Z-src.tar.gz`
  (`git archive --format=tar.gz --prefix=eytb-X.Y.Z/ vX.Y.Z`) and `SHA256SUMS`. Same place, same
  charge, durable — §6(d) satisfied without a written offer.
* The tag in a public git repo is itself a source location; the tarball is for people who do not use
  git.
* F-Droid publishes its own source tarball and build log for the version it ships, which is *extra*
  assurance, not a substitute: the obligation is on the party conveying the binary, and we convey it
  from GitHub and from our repo.
* Our own F-Droid repo's generated index carries the APK and its listing text; the app's metadata
  `description` (which becomes that listing) must contain the source pointer, because GPLv3 §6(d)
  wants "clear directions next to the object code". Text files cannot be dropped into `repo/`
  itself — they belong in the metadata/description.

### 6.3 Attribution for the LibreTube-derived code

Facts that matter (checked locally, 2026-12-12):

* `references/libretube/README.md` states "GNU General Public License version 3 or later" — so
  GPL-3.0-or-later, compatible with our choice with no relicensing puzzle.
* The two files we plan to reuse — `app/src/main/java/com/github/libretube/api/MediaServiceRepository.kt`
  (55 lines) and `NewPipeMediaServiceRepository.kt` (520 lines) — have **no per-file copyright or
  SPDX header at all**. Only the repo-level `LICENSE` governs.
* They are not drop-in code: the implementation imports LibreTube's own model layer (`PipedStream`,
  `StreamItem`, `ChannelIdentifier`), and calls `PoTokenGenerator` — which the extractor spike proved
  is dead weight for `v0.27.1`. Our reuse will be an *adaptation*, and an adaptation is still a
  derivative work.

Therefore, when we port:

1. Add an SPDX header to each derived file:
   `SPDX-FileCopyrightText: LibreTube contributors` / `SPDX-License-Identifier: GPL-3.0-or-later`,
   plus our own copyright line for the changes.
2. Add a `NOTICE` entry naming the upstream project, URL, the exact commit we took it from, the file
   paths, and "modified for eytb on <date>". Without per-file headers upstream, this record is the
   only precise attribution that exists — treat it as required, not decorative.
3. Keep the derived files GPL-3.0; keep the app-level licence GPL-3.0 (exactly v3 — ADR-0005).
4. List NewPipeExtractor separately in NOTICE and in the About screen: it is a *dependency*, not
   copied code, but its GPL notice must accompany the APK. Same for the permissive components
   (jsoup MIT, protobuf BSD-3, Rhino MPL-2.0, kotlin-stdlib/AndroidX/Media3 Apache-2.0) — a
   generated "open source licenses" screen is the maintainable way.
5. Do not attribute in a way that implies endorsement: "based on LibreTube" is fine; LibreTube's
   name/logo in our icon is not (trademark, and F-Droid rejects infringing apps).

### 6.4 What we must not do (licence-shaped traps)

* Do not add an EULA or a "you may not redistribute" line to the README.
* Do not ship a binary without the source for *that* tag (a tarball of `master` is not the
  corresponding source of a release).
* Do not mix in code under a non-compatible licence (e.g. SponsorBlock's CC BY-NC-SA data, or a
  proprietary crash reporter) — it would end both the GPL story and F-Droid inclusion.
* Do not rely on F-Droid's source tarball as our only source offer; we distribute from GitHub too.

---

## Release runbook

Copy-pasteable prose, in order. Paths assume the repository root; `<X.Y.Z>` is the new version and
`<CODE>` its versionCode. Signing is deliberately local and manual.

1. **Confirm the canary.** `./gradlew --no-daemon :canary:run` on the machine you will build from,
   at `HEAD`. It must print the extractor version and exit 0. If it fails, stop here and follow
   §3.4 — no release.
2. **Decide the bump.** Extractor-only or bug fix → patch; new screens → minor. Compute the code:
   `MAJOR*10000 + MINOR*100 + PATCH`. Write it down; it must match everywhere.
3. **Change exactly one dependency line.** In `gradle/libs.versions.toml`, set
   `newpipeExtractor = "vX.Y.Z"` to an upstream **tag** (never a commit; multi-module JitPack commit
   builds are broken, see `docs/research/extractor-spike.md`). Nothing else in `[versions]` moves.
4. **Bump the version.** In `app/build.gradle.kts`, set `versionCode = <CODE>` and
   `versionName = "<X.Y.Z>"` as literals. Do not compute them.
5. **Write the changelog** in `fastlane/metadata/android/en-US/changelogs/<CODE>.txt` (≤500 chars,
   plain language: what changed, what to do, which extractor it carries) and the Turkish mirror in
   `fastlane/metadata/android/tr/changelogs/<CODE>.txt` if you have it. Both files must exist in the
   tagged commit.
6. **Re-run the canary and the tests.** `./gradlew --no-daemon :canary:run :policy:test :gate:test`.
   The canary now proves the *new* extractor, which is the whole point of the release.
7. **Make the tree clean.** `git status --porcelain` must print nothing. Commit the bump and the
   changelogs. An APK built from a dirty tree is not a release (and AGP embeds VCS info).
8. **Build the release APK from a clean checkout in the release environment** (no
   `android.aapt2FromMavenOverride`, standard build-tools):
   `./gradlew --no-daemon clean :app:assembleRelease`.
9. **Sign it.** With the pinned apksigner and the offline keystore:
   `apksigner sign --ks eytb-release.jks --ks-key-alias eytb --out eytb-<X.Y.Z>.apk app/build/outputs/apk/release/app-release-unsigned.apk`
   Then `apksigner verify --print-certs eytb-<X.Y.Z>.apk` and check the SHA-256 against the
   published fingerprint. Record the fingerprint in the release notes.
10. **Smoke test on the real tablet.** `adb install -r eytb-<X.Y.Z>.apk`; play a video from an
    allowlisted channel; try a video from a channel that is not allowlisted and confirm it is
    refused; exhaust/shorten the budget and confirm playback stops; play one downloaded video in
    airplane mode. If any of these fails, do not tag.
11. **Tag and push.** `git tag -a v<X.Y.Z> -m "eytb <X.Y.Z>"` then `git push origin HEAD --tags`.
    The tag must match `versionName`.
12. **Publish the GitHub Release.** Attach `eytb-<X.Y.Z>.apk`, the source tarball
    (`git archive --format=tar.gz --prefix=eytb-<X.Y.Z>/ -o eytb-<X.Y.Z>-src.tar.gz v<X.Y.Z>`), and
    `SHA256SUMS` (`sha256sum eytb-<X.Y.Z>.apk eytb-<X.Y.Z>-src.tar.gz > SHA256SUMS`). Body: the
    changelog, the extractor version, the signing fingerprint, and the link to the source tarball
    (this is the GPL §6(d) direction that must sit "next to the object code").
13. **Publish to our F-Droid repo.** Copy the APK into the repo tree under
    `repo/dev.eytb_<CODE>.apk`, run `fdroid update` (which verifies the signature against
    `AllowedAPKSigningKeys`), then `fdroid deploy`. Commit the generated `index-v2.json` /
    `index.xml` as the repo is hosted (static hosting: commit and let Pages deploy). Verify from a
    phone: F-Droid client → update available → install.
14. **Update the status surfaces.** README "Download" section already points at the repo; if the
    extractor version in the README's "currently on" line exists, bump it. Add the release to
    `CHANGELOG.md` if kept.
15. **Only if listed on f-droid.org and using developer-signature publishing:** push the new build
    block via MR (full commit hash, `Binaries` URL) or let `AutoUpdateMode: Version` pick the new
    tag. Expect the f-droid.org listing to lag; never tell users to wait for it during an outage.
16. **Housekeeping.** Keep the last 3 versions in the repo (`ArchivePolicy: 3`), prune older APKs,
    and double-check that the changelog file for `<CODE>` is in the tag (not added afterwards).
17. **If anything went wrong after publishing:** yank the GitHub release body (keep the assets for
    source-compliance), publish `CurrentVersionCode` pointing at the previous good version in our
    repo metadata, and post the §3.4 message. Do not delete the source tarball for a version that
    was ever downloadable.

---

## Metadata checklist, file by file

| Path | Required | Limit / format | Notes |
|---|---|---|---|
| `LICENSE` | yes | GPL-3.0 text | present already (repo root) |
| `NOTICE` | yes | plain text | NewPipeExtractor, LibreTube files + commit, permissive deps |
| `README.md` | yes | — | build-from-source steps, signing fingerprint, download links, source pointer |
| `fastlane/metadata/android/en-US/title.txt` | optional | ≤50 chars | omit if same as `@string/app_name` |
| `fastlane/metadata/android/en-US/short_description.txt` | **yes** | ≤80 chars, no trailing dot | e.g. "Parent-approved YouTube for kids, on your own tablet." |
| `fastlane/metadata/android/en-US/full_description.txt` | **yes** | ≤4000 chars (keep ≤3700) | HTML whitelist; state allowlist, budget, no accounts, no tracking |
| `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` | **yes** per release | ≤500 chars | must be in the tagged commit |
| `fastlane/metadata/android/en-US/images/icon.png` | yes for Latest tab | PNG, 512×512 | our own artwork |
| `fastlane/metadata/android/en-US/images/featureGraphic.png` | recommended | PNG, 1024×500 | |
| `fastlane/metadata/android/en-US/images/phoneScreenshots/1.png …` | yes for Latest tab | PNG/JPEG, 2+ | no third-party channel art |
| `fastlane/metadata/android/en-US/images/tenInchScreenshots/1.png …` | recommended | PNG/JPEG | it is a tablet app; show the tablet UI |
| `fastlane/metadata/android/tr/title.txt` | optional | ≤50 | |
| `fastlane/metadata/android/tr/short_description.txt` | recommended | ≤80 | first language of the product |
| `fastlane/metadata/android/tr/full_description.txt` | recommended | ≤4000 | semantic parity with en-US |
| `fastlane/metadata/android/tr/changelogs/<versionCode>.txt` | optional | ≤500 | falls back to en-US |
| `metadata/dev.eytb.yml` (fdroiddata MR) | yes for f-droid.org | YAML | `License: GPL-3.0-only`, `AntiFeatures: NonFreeNet`, `Builds`, `Binaries`, `AllowedAPKSigningKeys`, `AutoUpdateMode`, `UpdateCheckMode` |
| our repo: `fdroid/config.yml` | yes | YAML | `repo_url`, `repo_name`, repo keystore + passwords (never committed) |
| our repo: `fdroid/metadata/dev.eytb.yml` | yes | YAML | note: the same fields as fdroiddata minus `Builds` |
| our repo: `fdroid/metadata/dev.eytb/en-US/summary.txt` | yes | ≤80 | **different filename** from fastlane (`summary.txt`, not `short_description.txt`) |
| our repo: `fdroid/metadata/dev.eytb/en-US/description.txt` | yes | ≤4000 | **`description.txt`**, not `full_description.txt` |
| our repo: `fdroid/repo/dev.eytb_<code>.apk` + `index-v2.json` | yes | generated | `fdroid update` / `fdroid deploy` |
| `.github/workflows/fastlane-metadata.yml` | recommended | — | length/filename lint (pattern exists in `references/wizestream`) |
| `app/src/main/res/values/strings.xml` | yes | — | `app_name`; keep in sync with `title.txt` if you add one |

Vocabulary trap to avoid: the `summary.txt`/`description.txt` naming is for a **metadata directory**
(in fdroiddata or our repo). Inside the app repo's fastlane tree the names are
`short_description.txt`/`full_description.txt`. Mixing them makes `fdroid lint` fail.

---

## Open questions

1. **`dev.eytb` and the domain.** Inclusion policy advises an application id derived from a domain
   we own and auto-rejects ids that duplicate someone else's domain. `eytb.dev` does not resolve in
   DNS today (checked 2026-12-12), but non-resolution is not ownership. Decide before
   versionCode 1: register `eytb.dev`, or move to an id we control (e.g. `io.github.<user>.eytb`).
   After the first signature this becomes a new app.
2. **Is an Export/Import screen in scope for v1?** My reading: yes, it is the only disaster recovery
   for key loss, channel switch, or a signing mistake, and `android:allowBackup="false"` removes all
   other recovery paths. It changes the ticket scope; it should be decided explicitly, not by
   omission.
3. **Where does our F-Droid repo live?** GitHub Pages (zero ops, but a proprietary host and a site
   size limit), Codeberg Pages, or a small VPS. Also: does the repo index key stay on the same
   device as the APK key, or is it split?
4. **Do we ever want f-droid.org?** It requires ~3 months of public history, a successful metadata
   review, and (for a single signature) reproducibility. If the answer is no, section 2 collapses to
   "nice to have" and the runbook loses steps 15.
5. **In-app updater: never, or opt-in later?** If later, the consent screen wording and the
   certificate pinning need designing *before* the permission is added, and the F-Droid metadata
   needs `MaintainerNotes` explaining the opt-in.
6. **Canary robustness.** One 19-second 2005 video is a good immutable probe, but a single probe is
   a single point of false red/green. Add the Blender video (`aqz-KE-bpKQ`) and a second client-path
   assertion; decide what "red" means when only one of the two fails.
7. **extractor bump policy when upstream ships a breaking release.** Does a *minor* extractor bump
   with a known regression get shipped if the canary passes? Proposed rule: canary is necessary, not
   sufficient; the smoke test on the tablet is the second gate.
8. **Signing custody.** At what user count does a YubiKey/HSM for the APK key become worth the
   friction? (Proposed trigger: first non-family user, or first fork asking to be listed.)
9. **Trademark/branding.** "eytb" and the icon must not imply YouTube affiliation. Confirm the name
   and icon are ours (and check the name is not already an app on F-Droid).
10. **Takedown contingency.** The research notes record that NewPipe/LibreTube have never had a DMCA
    notice, but the project should decide now what happens if the GitHub repo or the release assets
    are taken down: a mirror of source + APKs (F-Droid's own mirrors, Codeberg mirror) is cheap
    insurance and is also a GPL durability argument.
11. **What is our "degraded but honest" UI?** Today a broken extractor surfaces as a refusal. Decide
    whether the refusal message says "can't verify this video" (true, fail-closed) or "YouTube is
    having problems" (more useful during an outage). This is a copy decision with real support
    consequences.
