/*
 * Kaynak: Flow (GPL-3.0), data/model/ContentDeduplication.kt:3-16
 * (`distinctByNonBlankKey` / `mergeDistinctByNonBlankKey`) ve
 * data/paging/FeedTabPagingSource.kt:55,78 (`DistinctKeyTracker` ile sayfa birleştirme).
 * eytb'ye uyarlanmıştır: `PagingKey` soyutlaması yok, anahtar doğrudan video kimliği.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

import dev.eytb.gate.VideoSummary

/**
 * Kanal sekmesinde **sayfa birleştirmesi** — saf hesap, Android'siz test edilir.
 *
 * ## Neden gerekli
 *
 * YouTube imleci (`UploadsCursor`) sayfa sınırında **örtüşük** öğe döndürüyor: yeni video
 * yayınlandığında ofset kayıyor ve ikinci sayfanın başı, birinci sayfanın sonundaki videoyu
 * tekrar getiriyor. Düz `list + page` birleştirmesi aynı satırı iki kez listeye koyuyordu.
 * Sonuç yalnız "iki kez görünen video" değil: `LazyVerticalGrid` satırları **kimlikle**
 * anahtarlıyor (`key = { it.videoId.value }`), aynı anahtar iki kez verilince çalışma
 * zamanı hatası alınıyor. Yani tekrar, kozmetik değil çökme sınırı.
 *
 * ## Kurallar (Flow'un `distinctByNonBlankKey`'i ile aynı)
 *
 * - **İlk gelen kazanır**, sonraki kopyalar atılır: sıra imlecin sırasıdır, yeniden
 *   sıralama yapılmaz (ikinci bir sıralama kuralı iki farklı liste demek olurdu).
 * - **Kimliksiz satır diye bir şey yok**: `VideoId` boş değeri kabul etmiyor
 *   (`require(value.isNotBlank())`), yani burada ikinci bir süzgeç yazmak ölü kod olurdu.
 */
internal object ChannelVideoMerge {

    /** Yeni sayfayı eldeki listeye kat; tekrarları ayıkla (ilk gelen korunur). */
    fun append(existing: List<VideoSummary>, incoming: List<VideoSummary>): List<VideoSummary> {
        val seen = HashSet<String>(existing.size + incoming.size)
        val merged = ArrayList<VideoSummary>(existing.size + incoming.size)
        for (video in existing + incoming) {
            if (seen.add(video.videoId.value)) merged += video
        }
        return merged
    }
}
