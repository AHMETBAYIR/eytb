/*
 * eytb — GPL-3.0. Uygulama içi güncelleyicinin saf mantığı (ADR-0034).
 *
 * Bu dosya **Android tipi içermez**: sürüm karşılaştırma, GitHub Releases API yanıtı
 * ayrıştırma, indirme adresi izin listesi, SHA256SUMS çözümleme ve SHA-256 karşılaştırma
 * JVM birim testleriyle emülatörsüz doğrulanır. Ağ ve kurulum Android tarafında
 * (`AppUpdates.kt`) kalır.
 */

package dev.eytb

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** `github.com` üzerindeki bu deponun release varlık indirme yolu — tek sabit. */
private const val RELEASE_DOWNLOAD_PREFIX = "/AHMETBAYIR/eytb/releases/download/"

/** Yüklü sürümle karşılaştırılan yayın sonucu. */
internal sealed interface UpdateCheck {
    data class UpToDate(val current: String) : UpdateCheck
    data class Available(val info: UpdateInfo) : UpdateCheck
    data class Error(val message: String) : UpdateCheck
}

/**
 * İndirilebilir doğrulanmış yayın bilgisi.
 *
 * `version` baştaki `v` olmadan sürümdür (`0.10.3`); `apkName` GitHub varlık adıdır
 * (`eytb-0.10.3.apk`), `apkUrl`/`sumsUrl` izin listesinden geçmiş indirme adresleridir.
 */
internal data class UpdateInfo(
    val version: String,
    val apkName: String,
    val apkUrl: String,
    val sumsUrl: String,
    val notesShort: String? = null,
    val size: Long = 0L,
)

internal class UpdateException(message: String) : Exception(message)

/**
 * **Günlük güncelleme denetimi** (2026-12-16): günde en fazla bir kez. [lastCheckDay]
 * saklanan son denetim günü (`YYYY-MM-DD`, politika yereli), [today] bugünkü yerel gün.
 * Farklıysa (ya da hiç denetlenmediyse) denetim zamanı gelmiştir.
 */
internal fun updateCheckDue(lastCheckDay: String?, today: String): Boolean =
    lastCheckDay != today

/**
 * Güncelleme **popup'ı** bugün gösterilsin mi? Günlük denetimde yeni sürüm bulunduysa ve
 * bugün henüz popup gösterilmediyse gösterilir — günde en fazla bir popup.
 */
internal fun updatePromptDue(lastPromptDay: String?, today: String): Boolean =
    lastPromptDay != today

/** Sürüm adı: `vX.Y.Z` / `X.Y.Z`, boşsa `null`. */
internal fun normalizeVersion(tag: String): String? =
    tag.trim().removePrefix("v").removePrefix("V").takeIf { it.isNotEmpty() && it.any(Char::isDigit) }

/**
 * Noktalı sayısal sürüm karşılaştırması: negatif → `a < b`, sıfır → eşit, pozitif → `a > b`.
 *
 * Baştaki `v` yok sayılır; eksik parça `0` sayılır (`1.2` == `1.2.0`); sayısal olmayan
 * sonek (ör. `-beta`) atılır. Böylece `0.9.9 < 0.10.0` sayısal olarak doğru çıkar.
 */
internal fun compareVersions(a: String, b: String): Int {
    val left = versionParts(a)
    val right = versionParts(b)
    val count = maxOf(left.size, right.size)
    for (i in 0 until count) {
        val l = left.getOrElse(i) { 0L }
        val r = right.getOrElse(i) { 0L }
        if (l != r) return if (l < r) -1 else 1
    }
    return 0
}

private fun versionParts(raw: String): List<Long> {
    val trimmed = raw.trim().removePrefix("v").removePrefix("V")
    if (trimmed.isEmpty()) return emptyList()
    return trimmed.split('.').map { part ->
        part.takeWhile { it.isDigit() }.toLongOrNull() ?: 0L
    }
}

/**
 * İndirme adresi izin listesi (ADR-0034): yalnız **https**, host tam `github.com`, yol
 * `/AHMETBAYIR/eytb/releases/download/…`. API JSON'undan gelen adresler de buradan geçer;
 * başka depo, http, kullanıcı bilgisi, sorgu/parça veya `..` kabul edilmez.
 */
internal fun isAllowedReleaseUrl(url: String): Boolean {
    val parsed = runCatching { URI(url) }.getOrNull() ?: return false
    if (parsed.scheme != "https") return false
    if (parsed.host != "github.com") return false
    if (parsed.rawUserInfo != null) return false
    if (parsed.port != -1 && parsed.port != 443) return false
    if (parsed.rawQuery != null || parsed.rawFragment != null) return false
    val path = parsed.path ?: return false
    if (!path.startsWith(RELEASE_DOWNLOAD_PREFIX)) return false
    if (path.length <= RELEASE_DOWNLOAD_PREFIX.length) return false
    if (path.contains("..")) return false
    return true
}

/** GitHub `/releases/latest` yanıtını [UpdateCheck]e çevirir; bozuk/eksik yanıt çökmez. */
internal fun parseLatestReleaseJson(json: String, currentVersion: String): UpdateCheck {
    if (json.isBlank()) return UpdateCheck.Error("Güncelleme yanıtı boş.")
    val root = runCatching { JsonParser.`object`().from(json) }.getOrNull()
        ?: return UpdateCheck.Error("Güncelleme yanıtı anlaşılamadı.")
    val draft = runCatching { root.getBoolean("draft", false) }.getOrNull() ?: false
    if (draft) return UpdateCheck.Error("Yayın taslak olarak işaretli; güncelleme sunulmaz.")
    val prerelease = runCatching { root.getBoolean("prerelease", false) }.getOrNull() ?: false
    if (prerelease) return UpdateCheck.Error("Yayın ön sürüm olarak işaretli; güncelleme sunulmaz.")

    val tag = runCatching { root.getString("tag_name") }.getOrNull()?.trim().orEmpty()
    val version = normalizeVersion(tag)
        ?: return UpdateCheck.Error("Yayın sürümü okunamadı.")
    if (!isSafeVersionName(version)) {
        return UpdateCheck.Error("Yayın sürümü geçersiz.")
    }
    if (compareVersions(version, currentVersion) <= 0) return UpdateCheck.UpToDate(currentVersion)

    val rawAssets = runCatching { root.getArray("assets") }.getOrNull()
        ?: return UpdateCheck.Error("Yayında varlık listesi yok.")
    val assets = rawAssets.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val name = runCatching { obj.getString("name") }.getOrNull()?.trim().orEmpty()
        val url = runCatching { obj.getString("browser_download_url") }.getOrNull()?.trim().orEmpty()
        val size = runCatching { obj.getLong("size", 0L) }.getOrNull() ?: 0L
        if (name.isEmpty() || url.isEmpty() || !isSafeApkOrSumName(name)) null else ReleaseAsset(name, url, size)
    }

    val preferredName = "eytb-$version.apk"
    val apk = assets.firstOrNull { it.name == preferredName }
        ?: assets.filter { it.name.endsWith(".apk", ignoreCase = true) }.singleOrNull()
        ?: return UpdateCheck.Error("Yayında uygun APK bulunamadı.")
    val sums = assets.firstOrNull { it.name == "SHA256SUMS" }
        ?: return UpdateCheck.Error("Yayında SHA256SUMS dosyası yok; güncelleme doğrulanamaz.")
    if (!isAllowedReleaseUrl(apk.url) || !isAllowedReleaseUrl(sums.url)) {
        return UpdateCheck.Error("Yayın varlık adresi izin verilen GitHub Releases adresine uymuyor.")
    }
    if (apk.size < 0L || sums.size < 0L) {
        return UpdateCheck.Error("Yayın varlık boyutu geçersiz.")
    }
    val notes = shortenNotes(runCatching { root.getString("body") }.getOrNull())
    return UpdateCheck.Available(
        UpdateInfo(
            version = version,
            apkName = apk.name,
            apkUrl = apk.url,
            sumsUrl = sums.url,
            notesShort = notes,
            size = apk.size,
        ),
    )
}

/** Kısa ad: aynı ayrıştırma. */
internal fun parseLatestRelease(json: String, currentVersion: String): UpdateCheck =
    parseLatestReleaseJson(json, currentVersion)

internal fun isSafeVersionName(version: String): Boolean =
    version.isNotBlank() &&
        ".." !in version &&
        version.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }

private data class ReleaseAsset(val name: String, val url: String, val size: Long)

/** Varlık adı dizin kaçışı içeremez; SHA256SUMS sabit, APK `.apk` bitmeli. */
private fun isSafeApkOrSumName(name: String): Boolean {
    if (name.isBlank() || name.contains('/') || name.contains('\\') || name.contains("..")) return false
    return name == "SHA256SUMS" || name.endsWith(".apk", ignoreCase = true)
}

internal const val NOTES_LIMIT = 400

/** Release notunun ilk ~400 karakteri; satır sonları tek boşluğa katlanır. */
internal fun shortenNotes(body: String?): String? {
    val cleaned = body?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    if (cleaned.isEmpty()) return null
    if (cleaned.length <= NOTES_LIMIT) return cleaned
    return cleaned.take(NOTES_LIMIT).trimEnd() + "…"
}

/**
 * `sha256sum` çıktısından `assetName` satırını çıkarır: `<64 hex>  <ad>` veya
 * `<64 hex> *<ad>`; CRLF, fazla boşluk ve büyük/küçük harf toleranslı. Bulunamazsa `null`.
 */
internal fun parseSha256Sums(text: String, assetName: String): String? {
    for (raw in text.trimStart('\uFEFF').lineSequence()) {
        val line = raw.trimEnd('\r')
        if (line.isBlank()) continue
        val match = SHA256_LINE.matchEntire(line) ?: continue
        val hash = match.groupValues[1]
        val name = match.groupValues[2].trim()
        if (name == assetName) return hash.lowercase(Locale.ROOT)
    }
    return null
}

private val SHA256_LINE = Regex("""^\s*([0-9a-fA-F]{64})\s+\*?(.+?)\s*$""")

/** Sabit zamanlıya yakın karşılaştırma; hex büyük/küçük harf toleranslı. */
internal fun verifySha256(expectedHex: String, actualHex: String): Boolean {
    val expected = expectedHex.trim().lowercase(Locale.ROOT)
    val actual = actualHex.trim().lowercase(Locale.ROOT)
    if (!isHexSha256(expected) || !isHexSha256(actual)) return false
    return MessageDigest.isEqual(
        expected.toByteArray(Charsets.US_ASCII),
        actual.toByteArray(Charsets.US_ASCII),
    )
}

private fun isHexSha256(value: String): Boolean =
    value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

/** Bayt dizisinin SHA-256 özeti, küçük harf 64 hex. */
internal fun sha256Hex(bytes: ByteArray): String =
    bytesToHex(MessageDigest.getInstance("SHA-256").digest(bytes))

/** Dosyanın SHA-256 özeti, küçük harf 64 hex (16 KB tamponla akış). */
internal fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return bytesToHex(digest.digest())
}

internal fun bytesToHex(bytes: ByteArray): String {
    val digits = "0123456789abcdef"
    val out = CharArray(bytes.size * 2)
    for (i in bytes.indices) {
        val v = bytes[i].toInt() and 0xFF
        out[i * 2] = digits[v ushr 4]
        out[i * 2 + 1] = digits[v and 0x0F]
    }
    return String(out)
}
