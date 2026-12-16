/*
 * eytb — GPL-3.0. Uygulama içi güncelleyici (ADR-0034; ADR-0014'ün "ağ kodu yok" kuralını
 * ürün sahibi kararıyla değiştirir).
 *
 * İki yüzey, tek akış: ebeveyn PIN'i arkasındaki "Güncellemeleri denetle" düğmesi ve günlük
 * denetim popup'ı (`UpdatePrompt.kt`; `AppContainer.startDailyUpdateCheck`) → sabit GitHub
 * Releases API'si (`LATEST_RELEASE_API_URL`) → kullanıcı "Güncelle"ye basarsa
 * `SHA256SUMS` + `eytb-<sürüm>.apk` indirme → SHA-256 ve imza sertifikası doğrulaması →
 * `FileProvider` ile sistem kurulum ekranı. Zamanlanmış iş/arka plan bileşeni, otomatik
 * kurulum, indirme yöneticisi veya analytics yoktur; kendiliğinden olan yalnızca **günde bir**
 * denetimdir ve yalnız uygulama ön plandayken olur.
 */

package dev.eytb

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dev.eytb.data.HttpFetcher
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Sabit GitHub Releases API adresi — başka uç nokta yok (ADR-0034). */
internal const val LATEST_RELEASE_API_URL =
    "https://api.github.com/repos/AHMETBAYIR/eytb/releases/latest"

/** Düğmenin ekrandaki birebir etiketi (ticket 81 kabulü korunur). */
internal const val UPDATE_CHECK_LABEL = "Güncellemeleri denetle"

internal const val UPDATE_SECTION_TITLE = "Güncellemeler"

internal const val UPDATE_DESCRIPTION =
    "Bu düğme sabit GitHub Releases API'sine tek istek atar; ayrıca uygulama günde bir kez, " +
        "açıldığında kendiliğinden denetler ve yeni sürüm varsa uyarır (zamanlanmış iş veya arka " +
        "plan bileşeni yoktur). İndirme yalnız \"Güncelle\"ye basınca başlar. İndirilen APK'nın " +
        "SHA-256 özeti SHA256SUMS ile ve imza sertifikası yüklü uygulamayla doğrulanır; kurulum " +
        "sistem ekranında onaylanır."

internal const val UPDATE_CHECKING = "Denetleniyor…"
internal const val UPDATE_DOWNLOAD_LABEL = "İndir ve kur"
internal const val UPDATE_VERIFYING = "Doğrulanıyor…"
internal const val UPDATE_PERMISSION_MESSAGE = "Bilinmeyen kaynaklardan kurulum izni gerekli"
internal const val UPDATE_PERMISSION_BUTTON = "İzin ayarlarını aç"
internal const val UPDATE_INSTALL_STARTED =
    "Kurulum ekranı açıldı; sistem onayından sonra uygulama güncellenecek."
internal const val UPDATE_REOPEN_BUTTON = "Kurulum ekranını yeniden aç"
internal const val UPDATE_SHA_MISMATCH =
    "İndirilen dosyanın SHA-256'sı eşleşmedi; kurulum yapılmadı."
internal const val UPDATE_SIGNER_MISMATCH =
    "İndirilen APK'nın imza sertifikası yüklü uygulamayla eşleşmiyor; kurulum yapılmadı."

/** Manifest'teki `${applicationId}.files.updates` ile aynı sonek. */
internal const val UPDATE_AUTHORITY_SUFFIX = ".files.updates"
internal const val UPDATE_DIR_NAME = "updates"

/** APK boyutu güvenlik tavanı (150 MB): bozuk/yanıtlı dev dosya diski doldurmasın. */
internal const val MAX_APK_BYTES = 150L * 1024L * 1024L

/** Kurulum sonucu — [installApk] döner, arayüz tek yerde eşler. */
internal sealed interface InstallOutcome {
    data object NeedPermission : InstallOutcome
    data object Started : InstallOutcome
    data class Failed(val message: String) : InstallOutcome
}

/** Yüklü uygulamanın `versionName` değeri; okunamazsa `0.0.0`. */
@Suppress("DEPRECATION")
internal fun currentVersionName(context: Context): String =
    runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getPackageInfo(context.packageName, 0)
        }
        info.versionName?.takeIf { it.isNotBlank() } ?: "0.0.0"
    }.getOrDefault("0.0.0")

/**
 * Sabit API'ye tek GET: `Accept`, API sürümü ve `User-Agent: eytb/<sürüm>`. Ağ hatası,
 * boş gövde ve 2xx dışı yanıt çökmez; Türkçe [UpdateCheck.Error] döner. 403/429 için
 * kimliksiz GitHub API sınırı (saatte 60) hatırlatılır.
 */
internal fun checkForUpdate(fetcher: HttpFetcher, currentVersion: String): UpdateCheck {
    val result = try {
        fetcher.execute(
            "GET",
            LATEST_RELEASE_API_URL,
            mapOf(
                "Accept" to listOf("application/vnd.github+json"),
                "X-GitHub-Api-Version" to listOf("2022-11-28"),
                "User-Agent" to listOf("eytb/$currentVersion"),
            ),
            null,
        )
    } catch (e: Exception) {
        return UpdateCheck.Error(
            "Güncelleme denetlenemedi: ağ hatası (${e.javaClass.simpleName}).",
        )
    }
    if (result.code !in 200..299) {
        val message = if (result.code == 403 || result.code == 429) {
            "GitHub API isteği reddedildi veya sınıra takıldı (HTTP ${result.code}). " +
                "Kimliksiz denetim saatte 60 istekle sınırlı; bir süre sonra yeniden dene."
        } else {
            "Güncelleme denetlenemedi (HTTP ${result.code})."
        }
        return UpdateCheck.Error(message)
    }
    if (result.body.isEmpty()) {
        return UpdateCheck.Error("Güncelleme yanıtı boş geldi (HTTP ${result.code}).")
    }
    return parseLatestReleaseJson(String(result.body, Charsets.UTF_8), currentVersion)
}

/** İndirilen APK'ların tek dizini: `filesDir/updates/` — `FileProvider` yalnız burayı açar. */
internal fun updateFilesDir(context: Context): File =
    File(context.filesDir, UPDATE_DIR_NAME)

private fun downloadFailure(message: String): Result<File> =
    Result.failure(UpdateException(message))

/**
 * `SHA256SUMS` ve APK'yı indirir, akış sırasında SHA-256 hesaplar, özeti ve imza
 * sertifikasını doğrular, geçici dosyayı atomik olarak `eytb-<sürüm>.apk` adına taşır ve
 * eski dosyaları temizler. Başarısızlıkta geçici dosya silinir; kurulum yapılmaz.
 *
 * Ağ işi çağıran tarafından IO dispatcher'da koşulmalıdır. `onProgress(indirilen, toplam)`
 * toplam bilinmiyorsa `0` verir; `onVerifying` akış bitip doğrulama başlarken çağrılır.
 */
internal fun downloadApk(
    context: Context,
    fetcher: HttpFetcher,
    info: UpdateInfo,
    updatesDir: File = updateFilesDir(context),
    onProgress: (Long, Long) -> Unit = { _, _ -> },
    onVerifying: () -> Unit = {},
): Result<File> {
    if (!isAllowedReleaseUrl(info.apkUrl) || !isAllowedReleaseUrl(info.sumsUrl)) {
        return downloadFailure("Yayın varlık adresi izin verilen GitHub Releases adresine uymuyor.")
    }
    if (!isSafeVersionName(info.version)) {
        return downloadFailure("Yayın sürümü geçersiz.")
    }
    if (info.apkName.isBlank() || info.apkName.contains('/') || info.apkName.contains('\\') ||
        info.apkName.contains("..") || !info.apkName.endsWith(".apk", ignoreCase = true)
    ) {
        return downloadFailure("Yayın APK adı geçersiz.")
    }
    if (info.size > MAX_APK_BYTES) {
        return downloadFailure("Güncelleme APK'sı güvenlik sınırından büyük (${info.size} B).")
    }

    val fileName = "eytb-${info.version}.apk"
    val tmp = File(updatesDir, "$fileName.tmp")
    val finalFile = File(updatesDir, fileName)
    val userAgent = "eytb/${currentVersionName(context)}"

    try {
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return downloadFailure("Güncelleme dizini oluşturulamadı.")
        }
        if (!updatesDir.isDirectory) {
            return downloadFailure("Güncelleme dizini kullanılamıyor.")
        }
        if (tmp.exists()) tmp.delete()

        val sumsResult = try {
            fetcher.execute(
                "GET",
                info.sumsUrl,
                mapOf(
                    "Accept" to listOf("text/plain"),
                    "User-Agent" to listOf(userAgent),
                ),
                null,
            )
        } catch (e: Exception) {
            return downloadFailure(
                "SHA256SUMS indirilemedi: ağ hatası (${e.javaClass.simpleName}).",
            )
        }
        if (sumsResult.code !in 200..299) {
            return downloadFailure("SHA256SUMS indirilemedi (HTTP ${sumsResult.code}).")
        }
        if (sumsResult.body.isEmpty()) {
            return downloadFailure("SHA256SUMS boş geldi (HTTP ${sumsResult.code}).")
        }
        val expected =
            parseSha256Sums(String(sumsResult.body, Charsets.UTF_8), info.apkName)
                ?: return downloadFailure(
                    "SHA256SUMS içinde ${info.apkName} için geçerli SHA-256 bulunamadı.",
                )

        val connection = URL(info.apkUrl).openConnection() as? HttpURLConnection
            ?: return downloadFailure("Güncelleme adresi HTTP değil.")
        connection.requestMethod = "GET"
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        connection.useCaches = false
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("User-Agent", userAgent)
        connection.setRequestProperty("Accept", "application/octet-stream")

        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L

        try {
            connection.connect()
            val code = connection.responseCode
            if (code !in 200..299) {
                runCatching { connection.errorStream?.close() }
                return downloadFailure("APK indirilemedi (HTTP $code).")
            }
            val declared = connection.contentLengthLong
            val total = when {
                info.size > 0L -> info.size
                declared > 0L -> declared
                else -> 0L
            }
            if (total > MAX_APK_BYTES || declared > MAX_APK_BYTES) {
                return downloadFailure("Güncelleme APK'sı güvenlik sınırından büyük.")
            }
            onProgress(0L, total)
            connection.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        downloaded += read
                        if (downloaded > MAX_APK_BYTES) {
                            throw UpdateException("Güncelleme APK'sı güvenlik sınırından büyük.")
                        }
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        onProgress(downloaded, total)
                    }
                }
            }
        } catch (e: UpdateException) {
            tmp.delete()
            return downloadFailure(e.message ?: "Güncelleme indirilemedi.")
        } catch (e: Exception) {
            tmp.delete()
            return downloadFailure("APK indirilemedi: ağ hatası (${e.javaClass.simpleName}).")
        } finally {
            runCatching { connection.disconnect() }
        }

        if (downloaded <= 0L) {
            tmp.delete()
            return downloadFailure("İndirilen APK boş.")
        }
        if (info.size > 0L && downloaded != info.size) {
            tmp.delete()
            return downloadFailure(
                "İndirilen dosya boyutu beklenenle eşleşmedi ($downloaded / ${info.size} B).",
            )
        }

        onVerifying()
        val actual = bytesToHex(digest.digest())
        if (!verifySha256(expected, actual)) {
            tmp.delete()
            return downloadFailure(UPDATE_SHA_MISMATCH)
        }
        if (!verifySignerMatchesInstalled(context, tmp)) {
            tmp.delete()
            return downloadFailure(UPDATE_SIGNER_MISMATCH)
        }

        if (finalFile.exists()) finalFile.delete()
        if (!tmp.renameTo(finalFile)) {
            tmp.delete()
            return downloadFailure("İndirilen APK kaydedilemedi.")
        }
        updatesDir.listFiles()?.forEach { old ->
            if (old.name != finalFile.name) runCatching { if (old.isFile) old.delete() }
        }
        return Result.success(finalFile)
    } catch (e: Exception) {
        runCatching { tmp.delete() }
        return downloadFailure(e.message ?: "Güncelleme indirilemedi (${e.javaClass.simpleName}).")
    }
}

/**
 * İndirilen APK'nın paket adı ve imza sertifikası yüklü uygulamayla aynı mı? API 28+ için
 * `GET_SIGNING_CERTIFICATES`, API 26–27 için `GET_SIGNATURES`; sertifika SHA-256'sı
 * sabit zamanlıya yakın karşılaştırılır. Hata/eksik bilgi güvenli tarafta `false`.
 */
@Suppress("DEPRECATION")
internal fun verifySignerMatchesInstalled(context: Context, apkFile: File): Boolean {
    return try {
        if (!apkFile.isFile) return false
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val own = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(flags.toLong()),
            )
        } else {
            pm.getPackageInfo(context.packageName, flags)
        }
        val ownCert = infoSignerSha256(own) ?: return false
        val archive = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
        if (archive.packageName != context.packageName) return false
        val archiveCert = infoSignerSha256(archive) ?: return false
        verifySha256(ownCert, archiveCert)
    } catch (e: Exception) {
        false
    }
}

@Suppress("DEPRECATION")
private fun infoSignerSha256(info: PackageInfo): String? {
    val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.signingInfo?.apkContentsSigners
    } else {
        info.signatures
    }
    val cert = signatures?.firstOrNull() ?: return null
    return bytesToHex(MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()))
}

/**
 * Sistem kurulum ekranını `FileProvider` URI'siyle açar. "Bilinmeyen kaynaklardan kurulum"
 * izni yoksa [InstallOutcome.NeedPermission] döner; `startActivity` çökerse [InstallOutcome.Failed].
 */
internal fun installApk(context: Context, apkFile: File): InstallOutcome {
    if (!context.packageManager.canRequestPackageInstalls()) {
        return InstallOutcome.NeedPermission
    }
    if (!apkFile.isFile) {
        return InstallOutcome.Failed("İndirilen APK bulunamadı; yeniden indir.")
    }
    return runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}$UPDATE_AUTHORITY_SUFFIX",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            // İçerik URI'si `ClipData`'ya da konur: seçici (ResolverActivity) üzerinden
            // seçilen kurucu uygulamaya (sistem paket yükleyici ya da üçüncü taraf
            // yükleyiciler) `FLAG_GRANT_READ_URI_PERMISSION` izninin aktarılması için
            // gereklidir; yalnız `data` üzerindeki URI ile bazı seçiciler izni taşımıyor
            // (2026-12-16 cihaz kanıtı: AppManager/InstallWithOptions "Permission Denial:
            // opening provider ... FileProvider" ile düştü).
            clipData = ClipData.newRawUri("apk", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        InstallOutcome.Started
    }.getOrElse { e ->
        InstallOutcome.Failed("Kurulum ekranı açılamadı: ${e.javaClass.simpleName}")
    }
}

/** `ACTION_MANAGE_UNKNOWN_APP_SOURCES` (bu paket); açılamazsa uygulama ayrıntıları. */
internal fun openInstallPermissionSettings(context: Context): Boolean =
    runCatching {
        val packageUri = Uri.parse("package:${context.packageName}")
        try {
            val primary = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(primary)
        } catch (e: Exception) {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
        true
    }.getOrDefault(false)
