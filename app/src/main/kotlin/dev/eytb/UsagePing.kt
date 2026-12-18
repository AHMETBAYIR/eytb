package dev.eytb

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonWriter
import java.net.URI
import java.security.SecureRandom

/**
 * **Anonim kullanım sayacı** (ADR-0041, 2026-12-18) — ürün sahibi kararı: ebeveyn ekranındaki
 * anahtar **varsayılan açık**; kapatılırsa hiçbir şey gönderilmez.
 *
 * Gönderilen tek şey: cihazda rastgele üretilmiş 128-bit kurulum kimliği (`id`), uygulama
 * sürümü (`version`/`versionCode`) ve Android API seviyesi (`api`). Video/kanal/geçmiş/
 * profil/PIN/cihaz kimliği/reklam kimliği **yoktur**; IP sunucu kodu tarafından okunmaz ve
 * saklanmaz. Günde en fazla bir istek; arka plan bileşeni/zamanlayıcı yok.
 */
internal object UsagePing {

    /** Yapılandırılmış uç nokta (yayın derlemesinde `-PeytbUsagePingUrl=...`). */
    fun endpoint(): String = BuildConfig.USAGE_PING_URL.trim()

    /** Yalnız HTTPS; boş ya da geçersiz adresle ağa çıkılmaz. */
    fun endpointUsable(endpoint: String): Boolean {
        val trimmed = endpoint.trim()
        if (!trimmed.startsWith("https://")) return false
        return runCatching { URI(trimmed) }.getOrNull()?.host?.isNotBlank() == true
    }

    /**
     * Gönderim kararı: anahtar açık + çevrimdışı değil + uç nokta geçerli + bugün
     * gönderilmemiş. Gün politika yerelidir (`YYYY-MM-DD`, ADR-0012).
     */
    fun shouldSend(
        enabled: Boolean,
        offline: Boolean,
        endpoint: String,
        lastDay: String?,
        today: String,
    ): Boolean = enabled && !offline && endpointUsable(endpoint) && lastDay != today

    /** Reinstall'da yeni 128-bit rastgele kimlik; cihaz kimliğinden türetilmez. */
    fun newInstallId(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        val hex = CharArray(32)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xff
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0f]
        }
        return String(hex)
    }

    fun isValidInstallId(id: String): Boolean = id.length == 32 && id.all { it in "0123456789abcdef" }

    /** Whitelist'li yük — başka alan eklemek gizlilik sözleşmesini bozar. */
    fun payloadJson(
        installId: String,
        versionName: String,
        versionCode: Long,
        androidApi: Int,
    ): String {
        require(isValidInstallId(installId)) { "kurulum kimliği 32 hex olmalı" }
        val obj = JsonObject()
        obj.put("id", installId)
        obj.put("version", versionName)
        obj.put("versionCode", versionCode)
        obj.put("api", androidApi)
        return JsonWriter.string(obj)
    }
}
