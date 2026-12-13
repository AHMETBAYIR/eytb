package dev.eytb.data

import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.time.Instant

/**
 * `StreamInfoItem.uploadDate` → `Instant?` — **tahmin yok.**
 *
 * Var olma sebebi: extractor'ın tarih alanı iki durumda gelir ve biri "bilinmiyor":
 *
 * 1. Alan hiç yok (`null`) — canlı yayın, tarihsiz liste öğesi, ayrıştırılamayan metin
 *    ("önce" olmayan bir şey, başka dil, boş dize). Bu extractor'ın `TimeAgoParser`'ı
 *    tanımadığı biçimi zaten `null`'a düşürüyor; biz de tahmin etmiyoruz.
 * 2. Alan var: `DateWrapper` (`v0.27.1`) anı kendi taşıyor — `LocalDateTime` alan kurucusu
 *    bile anı bölge varsayımıyla çözüyor. Yani burada mutlak an **uydurulmuyor**,
 *    extractor'ın verdiği an aynen geçiyor.
 *
 * `runCatching` savunmacı: `getUploadDate()` platform tipi (`DateWrapper!`) ve `instant`
 * alanı da platform tipi; extractor sürüm yükseltmesinde bu alanlar değişirse liste
 * çekme **çökmemeli**, yalnızca tarih `null` kalmalı (fail-closed'ın veri tarafındaki
 * karşılığı: bilinmeyen alan uydurulmaz). Bugünkü sürümde `instant` boş dönmüyor —
 * bu bir sürüm yükseltmesi sigortası, ölçülmüş bir durum değil.
 *
 * Yaklaşıklık (`isApproximation()`) **taşınmaz**: "3 gün önce" metninden çözülmüş bir
 * tarih de gerçek bir andır ve göreli biçimlendirme için yeterlidir (`:gate`'te
 * `uploadedAtText`). Kesinlik iddiası taşımadığımız için `:index-room`'daki
 * `uploaded_precise` sütunu da yazılmıyor.
 */
internal fun uploadedAtOf(item: StreamInfoItem): Instant? {
    val date = runCatching { item.uploadDate }.getOrNull() ?: return null
    return runCatching { date.instant }.getOrNull()
}
