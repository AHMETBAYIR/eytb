# Release signing — the identity of `dev.eytb`

This is the page you open when you sign. `docs/release-runbook.md` is the wider
release procedure; where the two disagree, the runbook's Appendix A invariants win.

Everything below marked **measured** was run in this repository on 2026-12-13; the
commands and their real output are quoted. What is marked **human** is a step the
software cannot do for you.

---

## 0. The facts

| Item | Value | Measured by |
|---|---|---|
| applicationId | `dev.eytb` | `app/build.gradle.kts` |
| versionCode / versionName | `1` / `"0.1.0"` (literals) | `app/build/outputs/apk/release/output-metadata.json` |
| keystore | `/data/data/com.termux/files/home/.eytb-keys/eytb-release.jks` (mode `600`, directory mode `700`, **outside the repository**) | `ls -l ~/.eytb-keys` |
| key alias | `eytb` | `keytool -list` |
| store type | JKS | `signing.gradle.kts` |
| key | RSA 4096, self-signed, `SHA384withRSA`, validity 10000 days (~27 years), valid until **Thursday, 30 April 2054** | `./gradlew :app:signingReport` |
| certificate DN | `CN=eytb, O=eytb, C=TR` | `apksigner verify --print-certs` |
| **certificate SHA-256** | `dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03` | `apksigner verify --print-certs`, `:app:signingReport` |
| certificate SHA-1 | `51d386cdf441f713d7bbaa7a3c2949bedd5040a1` | same |
| signed APK (debug machine) | `app/build/outputs/apk/release/app-release.apk` — 13,075,110–13,485,666 bytes across runs (dex splitting varies), last build APK SHA-256 `d144e589a651ccb632bc647ae3a4da9fc861fcb59da66f9fe0ca1349bacd0f74` | `sha256sum` |
| signature schemes | v2 `true`, v3 `true`, v1 `false` | `apksigner verify --verbose` |

The **certificate SHA-256 is permanent** and is the value the world compares. The APK
SHA-256 above is one build on one machine and changes with every rebuild. Measured
2026-12-13: four builds of the same tree produced `63c29ec9…`, `0d45286e…`, `61948a9b…`,
`d144e589…`, and the size moved between 13,075,110 and 13,485,666 bytes because the dex
split itself varies (4 or 5 `classesN.dex`). So the APK digest is only meaningful inside a
`SHA256SUMS` file next to one specific release, and a reproducible build is **not yet**
satisfied — that is an explicit precondition for F-Droid (`docs/release-runbook.md` §6.3).

Why JKS and not PKCS12 (`keytool` prints a deprecation warning for JKS): JKS keeps the
keystore password and the key password as two independent secrets, which is what
`docs/release-runbook.md` §1.3 requires. PKCS12 stores a single password for both.

---

## 1. How the build gets the key

`app/build.gradle.kts` applies `signing.gradle.kts` (repository root). That script reads
the environment — nothing is committed, nothing is hard-coded:

| Variable | Meaning | Default |
|---|---|---|
| `EYTB_KEYSTORE` | path to the `.jks` | `$HOME/.eytb-keys/eytb-release.jks` |
| `EYTB_KEY_ALIAS` | key alias | `eytb` |
| `EYTB_KEYSTORE_PASSWORD` (or `EYTB_KS_PASS`) | keystore secret | — **required** |
| `EYTB_KEY_PASSWORD` (or `EYTB_KEY_PASS`) | key secret | the keystore secret |

Two behaviours, and the difference between them is the point:

* **No password in the environment** → release signing is skipped, the build prints one
  line and produces `app-release-unsigned.apk`. A contributor without the key can still
  build. Measured:

  ```
  $ ./gradlew :app:assembleRelease          # nothing exported
  eytb: release signing SKIPPED — no EYTB_KEYSTORE_PASSWORD (or EYTB_KS_PASS) in the
  environment, so :app:assembleRelease produces an UNSIGNED APK. …
  BUILD SUCCESSFUL
  $ ls app/build/outputs/apk/release/*.apk
  app/build/outputs/apk/release/app-release-unsigned.apk
  ```

* **Password present but the keystore or the alias is wrong** → the build **fails**. That
  is deliberately not a skip: an APK signed by a different certificate cannot be installed
  over an existing install, so a release that quietly lost its signature is worse than no
  release.

### The daemon trap (this one costs 20 minutes if you do not know it)

A running Gradle daemon keeps the environment it was **started** with. Export the
password in your shell, run `assembleRelease`, and you can still see the SKIPPED line
from a daemon that was started before the export. Fix:

```bash
./gradlew --stop     # once, then build again
```

---

## 2. Build a signed APK and prove it

```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
. ~/.eytb-keys/passwords.env      # exports EYTB_KEYSTORE, EYTB_KEY_ALIAS, both secrets
./gradlew --stop                  # see the daemon trap above
./gradlew :app:assembleRelease

apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
./gradlew :app:signingReport      # second, independent opinion
```

Measured output (2026-12-13):

```
$ apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v3.2 scheme (APK Signature Scheme v3.2): false
Verified using v4 scheme (APK Signature Scheme v4): false
Verified for SourceStamp: false
Number of signers: 1

$ apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
V3.0 Signer: certificate DN: CN=eytb, O=eytb, C=TR
V3.0 Signer: certificate SHA-256 digest: dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03
V3.0 Signer: certificate SHA-1 digest: 51d386cdf441f713d7bbaa7a3c2949bedd5040a1
V3.0 Signer: certificate MD5 digest: 0e294ab52feec24899d47ab3a922fc3a

$ ./gradlew :app:signingReport
Variant: release
Config: release
Store: /data/data/com.termux/files/home/.eytb-keys/eytb-release.jks
Alias: eytb
SHA-256: DB:A0:B0:10:E7:9D:DE:3D:61:88:8C:42:E7:4F:DA:AB:41:8C:C4:C0:2A:64:37:C0:F8:32:ED:BE:91:51:3B:03
Valid until: Thursday, April 30, 2054
```

Two independent tools, one fingerprint. A digest you do not recognise means the wrong
keystore was used — stop and find out why before uploading anything.

**AGP does the aligning and the signing.** `zipalign` runs before `apksigner` inside the
build and the result is aligned. Never run `zipalign` on a signed APK afterwards: it exits
0 while stripping the v2/v3 signing block (`docs/release-runbook.md` §2.6, measured). For
the same reason never use `jarsigner` — it only produces the v1 JAR scheme, which is
exactly the scheme this APK does not have.

### Which machine

An APK built **on this phone** uses the Termux `aapt2` override and a different
`resources.arsc`; it will never be byte-identical to the CI/F-Droid rebuild
(`docs/release-runbook.md` §1.1). The APK produced here is a *signature drill* and proof
that signing works. The **distributed** artifact must be built on x86_64 without
`android.aapt2FromMavenOverride`, with the same key — the fingerprint stays identical,
which is the only thing users can check.

---

## 3. Where the password is

* The two secrets are in `~/.eytb-keys/passwords.env`, mode `600`, outside the repository
  (`umask 077`, one shell-sourceable line per variable). The **values are not written in
  this file, in any ticket, in the repository, or in a chat log** — that is the whole
  point of the file existing.
* `.gitignore` already refuses `*.jks`, `*.keystore` and `keystore.properties`, so a stray
  copy in the tree cannot be committed. `~/.eytb-keys/` is outside the tree entirely.
* The password is never passed on a command line (`apksigner -ks-pass env:…`-style
  indirection, or the environment), so it does not appear in `ps` output or shell history.
  `keytool` was invoked the same way, with `-storepass:env` / `-keypass:env`.
* The CI workflow never signs. There is no signing secret in GitHub Actions and there must
  not be one: a compromised repository plus a CI key is a malicious update signed by us.

---

## 4. What only a human can do

Do these in order. The first three are about not losing the key; nothing in the repository
can do them for you.

1. **Put the keystore in the password manager** as a file attachment, and one more copy on
   an offline stick (encrypted). Two independent copies, not two copies on this phone.
2. **Put both passwords in the password manager** and verify you can read them back from a
   different device. Then decide about `~/.eytb-keys/passwords.env`: keeping it is what
   makes this phone able to sign, deleting it is what makes a stolen phone not able to.
   The password manager copy is mandatory either way.
3. **Decide whether this key is the permanent identity — now.** Nothing has been published
   (`versionCode 1`, no downloads exist), so replacing the key today costs nothing. Once
   the first APK is downloadable, the fingerprint below is permanent: a new key means every
   user uninstalls and loses the PIN, the allowlist, the budget and the downloads. If you
   want the definitive key generated on an offline x86_64 machine, that is the last
   moment — and `docs/release-runbook.md` §1.4 is the argument for doing it.
4. **Publish the fingerprint.** It goes in the README download block, in every release
   body, and in `metadata/dev.eytb.yml` (`AllowedAPKSigningKeys`) — the last one is already
   filled in with the value above. Users are told to compare it before installing.
5. **Build the artefact you distribute on x86_64**, not here (§2 "Which machine"), and
   attach to the GitHub release: the APK, the `vX.Y.Z` source tarball (GPL-3.0 §6(d)) and
   `SHA256SUMS`.
6. **Sign only what the canary has proven.** `.github/workflows/canary.yml` runs daily,
   `.github/scripts/canary-pin-gate.sh` fails the run when the extractor pin moved without
   a green canary or without a versionCode bump. No green canary, no tag, no signature.
7. **Never align after signing, never use `jarsigner`, never put the key in CI** (§2).

---

## 5. If the key is lost

There is no recovery. Android will not install an APK signed by another certificate over
an existing one, so there is no way to ship a fix to existing installs. The three
remaining options (reinstall with a new certificate, a new applicationId, key rotation
while the old key still exists) and their cost are in `docs/release-runbook.md` §1.4.
Today this is a safe failure — nothing is published, so nothing can be stranded. That
stops being true at the first download.

---

## 6. Where the fingerprint must appear

| Place | Field | State |
|---|---|---|
| this file | §0 table | ✅ `dba0b010…513b03` |
| `metadata/dev.eytb.yml` | `AllowedAPKSigningKeys` | ✅ filled in |
| release body / README "Download" | free text | pending the first public release (no README in the tree yet) |
| our own F-Droid repo config | `AllowedAPKSigningKeys` | pending; the repo does not exist yet (`docs/release-runbook.md` §3.9) |

The value is lowercase hex, no colons, no spaces — that is the format F-Droid's
`AllowedAPKSigningKeys` accepts. `:app:signingReport` and `keytool` print it uppercase
with colons; convert, do not retype.
