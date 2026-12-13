/*
 * Release signing for dev.eytb — environment half.
 *
 * The signing key never enters this repository, so neither do its passwords
 * (docs/release-runbook.md §1.3, docs/release/signing.md). This script resolves
 * them and hands the result to app/build.gradle.kts through the project extra
 * property `eytbReleaseSigning`; nothing is ever written to disk here.
 *
 *   EYTB_KEYSTORE           .jks path        default: $HOME/.eytb-keys/eytb-release.jks
 *   EYTB_KEY_ALIAS          key alias        default: eytb
 *   EYTB_KEYSTORE_PASSWORD  keystore secret  (EYTB_KS_PASS is accepted as well)
 *   EYTB_KEY_PASSWORD       key secret       default: the keystore secret
 *
 * Two behaviours, and the difference between them is the point:
 *
 *   * No password in the environment -> release signing is SKIPPED and this
 *     script says so in one line. A contributor who does not hold the key can
 *     still run ./gradlew :app:assembleRelease and gets an unsigned APK.
 *   * Password present but the keystore cannot be opened, or has no key under
 *     the alias -> the build FAILS. That is not a skip: an APK signed by a
 *     different certificate cannot be installed over an existing install
 *     (Android refuses the update), so a release that quietly lost its signature
 *     is worse than no release at all.
 *
 * The SHA-256 printed on the signed path is the value that must appear in
 * docs/release/signing.md, metadata/dev.eytb.yml (AllowedAPKSigningKeys) and
 * every release note. It is the same digest `apksigner verify --print-certs`
 * reports, because it hashes the certificate itself, not the keystore.
 *
 * AGP types are deliberately absent: a script plugin applied with
 * `apply(from = ...)` is compiled without the Android plugin on its classpath.
 * The five lines that need those types live in app/build.gradle.kts.
 */

import java.io.File
import java.security.KeyStore
import java.security.MessageDigest

val eytbKeystorePath: String =
    System.getenv("EYTB_KEYSTORE")?.takeIf { it.isNotBlank() }
        ?: "${System.getProperty("user.home")}/.eytb-keys/eytb-release.jks"
val eytbKeyAlias: String =
    System.getenv("EYTB_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "eytb"
val eytbStorePassword: String? =
    System.getenv("EYTB_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
        ?: System.getenv("EYTB_KS_PASS")?.takeIf { it.isNotBlank() }
val eytbKeyPassword: String? =
    System.getenv("EYTB_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
        ?: System.getenv("EYTB_KEY_PASS")?.takeIf { it.isNotBlank() }
        ?: eytbStorePassword

/** SHA-256 of the signing certificate as lowercase hex — the F-Droid fingerprint format. */
fun eytbCertificateSha256(keystore: File, alias: String, storePassword: String): String {
    val keyStore = KeyStore.getInstance(keystore, storePassword.toCharArray())
    val certificate = keyStore.getCertificate(alias)
        ?: throw GradleException(
            "eytb: $keystore has no key under alias '$alias'. Set EYTB_KEY_ALIAS to the " +
                "alias the keystore was created with (docs/release/signing.md).",
        )
    return MessageDigest.getInstance("SHA-256")
        .digest(certificate.encoded)
        .joinToString("") { byte -> "%02x".format(byte) }
}

if (eytbStorePassword == null) {
    logger.lifecycle(
        "eytb: release signing SKIPPED — no EYTB_KEYSTORE_PASSWORD (or EYTB_KS_PASS) in the " +
            "environment, so :app:assembleRelease produces an UNSIGNED APK. " +
            "The signed path is documented in docs/release/signing.md. " +
            "If you did export it in this shell, the running Gradle daemon still has the " +
            "environment it was started with: ./gradlew --stop, then build again.",
    )
} else {
    val keystore = rootProject.file(eytbKeystorePath)
    if (!keystore.isFile) {
        throw GradleException(
            "eytb: EYTB_KEYSTORE_PASSWORD is set but there is no keystore at $keystore. " +
                "Refusing to build a release that would silently lose its signature: point " +
                "EYTB_KEYSTORE at the key, or unset the password to build unsigned " +
                "(docs/release/signing.md).",
        )
    }

    val fingerprint = try {
        eytbCertificateSha256(keystore, eytbKeyAlias, eytbStorePassword)
    } catch (failure: Exception) {
        throw GradleException(
            "eytb: cannot open $keystore with the password from the environment " +
                "(${failure.javaClass.simpleName}: ${failure.message}). A release signed by " +
                "the wrong key cannot be installed over the previous one, so this build " +
                "stops here. See docs/release/signing.md.",
            failure,
        )
    }

    extra["eytbReleaseSigning"] = mapOf(
        "storeFile" to keystore,
        "storePassword" to eytbStorePassword,
        "keyAlias" to eytbKeyAlias,
        "keyPassword" to (eytbKeyPassword ?: eytbStorePassword),
    )

    logger.lifecycle(
        "eytb: release signing ENABLED — keystore $keystore, alias '$eytbKeyAlias', " +
            "certificate SHA-256 $fingerprint",
    )
}
