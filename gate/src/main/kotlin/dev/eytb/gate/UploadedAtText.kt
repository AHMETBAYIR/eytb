package dev.eytb.gate

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Yayın tarihinin **göreli** metni — tek yer.
 *
 * ## Kaynak (ADR-0005)
 *
 * Merdiven Flow'un `utils/FormatUtils.formatRelativeSpan`'ından (`yıl → ay → hafta → gün →
 * saat → dakika → şimdi`); Flow GPL-3.0, eytb GPL-3.0. **Kod kopyalanamadı**: Flow
 * `android.icu.text.RelativeDateTimeFormatter` kullanıyor ve [dev.eytb.gate] bilinçli olarak
 * Android tipsiz (270 JVM testi buna dayanıyor). Bu yüzden eşikler `java.time` ile aynı
 * sırada yeniden yazıldı ve metin `RelativeDateTimeFormatter` yerine sabit Türkçe şablonlarla
 * üretiliyor (cihaz diline göre değişmiyor).
 *
 * ## Neden mutlak tarih YOK (ölçülmüş hata)
 *
 * İlk sürüm 30 günden eskisini "d MMM yyyy" ile yazıyordu. Cihazda 23 Nisan 2005 tarihli bir
 * video **"12 Ara 2005"** göründü: extractor'ın tarihi eski videolarda sayfa metninden göreli
 * olarak çözülüyor ve **gün/ay yaklaşık**. Yanlış bir gün yazmak, hiç yazmamaktan kötüdür —
 * bu yüzden kova ay/yıl göreline döndü ("21 yıl önce"), ki YouTube da böyle yazıyor.
 * Kural: **yaklaşık olabilecek bir değeri kesin gibi göstermeyiz.**
 *
 * ## Neden `:gate`'de
 *
 * Metin, [VideoSummary]'nin bir alanından türüyor ve o DTO burada yaşıyor; `:app` onu görüyor,
 * `:index-room` da ([dev.eytb.gate.VideoSummary]) onu üretiyor. Biçim iki yerde yazılırsa kanal
 * satırı ile arama sonucu farklı yaş söyler.
 *
 * **Saat enjekte edilir** (`now`): "3 gün önce" ifadesi çağrıldığı ana göre değişir.
 * `Instant.now()` burada çağrılmaz, çünkü o zaman test sabit bir anla koşamaz ve
 * sınırlar (59/60 sn, 23/24 sa, 6/7 gün, 29/30 gün) yalnızca "genelde doğru" olurdu.
 *
 * Kurallar:
 * - `uploadedAt == null` → **`null`**: alan hiç gösterilmez. "bilinmiyor" yazılmaz;
 *   künye tarihsiz kalır (ticket 22). Boş string yerine `null` dönüyor ki çağıran
 *   Compose'da boş bir `Text` bırakmak zorunda kalmasın.
 * - 60 sn altı: "az önce" — **ileri tarihler de** buraya düşer (saat sıçraması, prömiyer
 *   tarihi): "-3 dk önce" yazmak yerine en yakın gerçeği söyler.
 * - 60 sn – 60 dk: "12 dk önce" · 1 sa – 24 sa: "3 sa önce" · 1 gün – 7 gün: "2 gün önce"
 *   · 7 gün – 30 gün: "1 hafta önce" · 30 gün – 1 yıl: "2 ay önce" · 1 yıl ve sonrası:
 *   "21 yıl önce". Mutlak tarih hiç yazılmaz (yukarıdaki ölçülmüş hata).
 * - Sınırlar **dahil-değil** üstten: tam 60 sn "1 dk önce", tam 24 sa "1 gün önce",
 *   tam 7 gün "1 hafta önce", tam 30 gün "1 ay önce", tam 365 gün "1 yıl önce".
 *
 * Bölge ve `now` enjekte edilir; testler ikisini de sabitler, böylece koştuğu makinenin saat
 * dilimine bağlı olmaz.
 */
fun uploadedAtText(
    uploadedAt: Instant?,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): String? {
    if (uploadedAt == null) return null

    val elapsed = Duration.between(uploadedAt, now).seconds

    return when {
        elapsed < MINUTE -> "az önce"
        elapsed < HOUR -> "${elapsed / MINUTE} dk önce"
        elapsed < DAY -> "${elapsed / HOUR} sa önce"
        elapsed < WEEK -> "${elapsed / DAY} gün önce"
        elapsed < MONTH -> "${elapsed / WEEK} hafta önce"
        elapsed < YEAR -> "${elapsed / MONTH} ay önce"
        else -> "${elapsed / YEAR} yıl önce"
    }
}

/** Kısayol: özetin kendi tarihi. Tarih yoksa `null` (alan gösterilmez). */
fun VideoSummary.uploadedAtText(
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): String? = uploadedAtText(uploadedAt, now, zone)

private const val MINUTE = 60L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR
private const val WEEK = 7 * DAY
private const val MONTH = 30 * DAY
private const val YEAR = 365 * DAY
