/*
 * Kaynak: Flow (GPL-3.0), ui/screens/home/HomeFeedFilters.kt (166 satır)
 * eytb'ye uyarlanmıştır: paket, veri modeli (`VideoSummary`), tazelik penceresi ve
 * özellik çıkarımı. eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.index.feed

import dev.eytb.gate.VideoSummary
import java.time.Duration
import java.time.Instant

/**
 * **Tazelik penceresi**: son 30 günde yayınlanan izinli video "taze" sayılır (kural 1).
 *
 * Flow'un `FRESH_SUB_WINDOW_MS`'i 72 saatti: orada ölçü "abonelik akışına bu oturumda
 * düşen yeni yükleme" idi. Bizde ölçü başka — "bu çocuğun izinli havuzunda yeni mi" —
 * ve havuz küçük (3 kanal, ~260 video); 72 saat çoğu gün hiçbir şeyi taze yapmazdı.
 * Ticket 35 kural 1'i **30 gün** diye sabitliyor.
 */
val FRESH_WINDOW: Duration = Duration.ofDays(30)

/**
 * Havuzun **biçim** süzgeci — sıralama değil.
 *
 * Kopyalanan kural: **shorts feed'e girmez** (`isShort == true`). Flow'un
 * `filterValid`'i ayrıca `duration > 0 || isLive` istiyordu; o şart **kaldırıldı**:
 * yerel indekste süre `NULL` olabiliyor (`-1`'e eşlenir — canlı yayın, ayrıştırılamayan
 * metin) ve o satırları burada elemek, var olan videoyu **sessizce** yok saymak olurdu
 * ("sessiz kesme yok" — ticket 29). Kart süresiz çizilir, satır kaybolmaz.
 *
 * `isShort == null` ("bilinmiyor") **atılmaz**: indeksten gelen satırların çoğunda alan
 * bilinmiyor; `null`'ı shorts saymak feed'in yarısını gerekçesiz silmek olurdu.
 */
fun List<VideoSummary>.filterValid(): List<VideoSummary> = filter { it.isShort != true }

/**
 * Aynı video iki kez — kaynak kanal kanal okunduğu için liste birleştirmelerinde
 * tekrar oluşabilir. İlk görülen kazanır (sıra korunur).
 */
fun List<VideoSummary>.distinctById(): List<VideoSummary> = distinctBy { it.videoId }

/**
 * **Tazelik sınıfı** (kural 1). Üç kademe, çünkü "tarih bilinmiyor" üçüncü bir hâldir
 * ve tarihli bir videoyla aynı kefeye konamaz (ticket 22: uydurma tarih yazılmaz).
 *
 * Gelecekteki tarih (saat sıçraması, prömiyer) taze sayılır: en yakın gerçeği söylemek,
 * onu görünmez yapmaktan iyidir (`:gate/feedSections` aynı kararı veriyor).
 */
internal const val TIER_FRESH: Int = 0
internal const val TIER_OLDER: Int = 1
internal const val TIER_UNDATED: Int = 2

/** Tazelik kademesi — [TIER_FRESH], [TIER_OLDER] ya da [TIER_UNDATED]. */
fun freshnessTier(
    video: VideoSummary,
    now: Instant,
    window: Duration = FRESH_WINDOW,
): Int {
    val uploadedAt = video.uploadedAt ?: return TIER_UNDATED
    val age = Duration.between(uploadedAt, now)
    return if (age <= window) TIER_FRESH else TIER_OLDER
}

/** Kural 1'in ölçülebilir hâli: "bu video taze mi?" */
fun VideoSummary.isFresh(
    now: Instant,
    window: Duration = FRESH_WINDOW,
): Boolean = freshnessTier(this, now, window) == TIER_FRESH
