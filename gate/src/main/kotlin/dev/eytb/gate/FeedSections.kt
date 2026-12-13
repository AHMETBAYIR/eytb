package dev.eytb.gate

import java.time.Instant

/**
 * Feed'in iki bölümü: **son ziyaretten sonra** yayınlananlar ve geri kalanı (ticket 13).
 *
 * Sıra **korunur**: bölümleme, sıralama değil. Çağıran önce [chronological] ile tek bir
 * zaman eksenine oturtur, sonra böler; böylece iki kural ayrı ayrı test edilebilir.
 */
data class FeedSections(
    /** [since] anından **sonra** yayınlananlar — "Yeni videolar" bölümü. */
    val newVideos: List<VideoSummary>,
    /** Geri kalanı. Tarihi bilinmeyenler de burada. */
    val olderVideos: List<VideoSummary>,
) {
    val newCount: Int get() = newVideos.size
}

/**
 * Tek zaman ekseni: en yeni önce.
 *
 * Neden gerekli: kaynak kanal kanal okunuyor (`ContentSource.latestUploads`), yani ham liste
 * "kanal A'nın son 25'i, sonra kanal B'nin son 25'i"dir. Bir **akış** için bu yanlış bir
 * sıradır — ve "yeni videolar" bölümü tek bir zaman ekseni olmadan anlamsız olurdu
 * (`docs/research/yt-clients-ui.md` §A2: "chronological feed of 5–10 trusted channels").
 *
 * Kurallar:
 * - Tarihi **bilinmeyen** (`uploadedAt == null`) videolar **sonda** kalır: yeri tahmin
 *   edilmez, ama gizlenmez de (ticket 22: uydurma tarih yazılmaz).
 * - Eşitlikte **giriş sırası** korunur (`sortedByDescending` kararlı). Bu önemli: extractor
 *   tarihi çoğu kez göreli metinden **gün** çözünürlüğünde veriyor (ticket 22 notu), yani
 *   aynı günün videoları eşit tarihli geliyor ve keyfî bir ikinci anahtar eklemek sırayı
 *   her yenilemede değiştirirdi.
 */
fun chronological(videos: List<VideoSummary>): List<VideoSummary> =
    videos.sortedWith(
        compareByDescending<VideoSummary> { it.uploadedAt != null }
            .thenByDescending { it.uploadedAt },
    )

/**
 * "Yeni videolar" bölümlemesi — **son ziyaret** damgasına göre.
 *
 * Kurallar:
 * - `since == null` (**ilk ziyaret**): hiçbir şey yeni değil. Karşılaştırılacak bir "önce"
 *   yok; her şeyi yeni işaretlemek, ilk açılışı "25 yeni video" gürültüsüne çevirirdi.
 * - `uploadedAt == null`: **yeni sayılmaz**. "Yeni", zaman hakkında bir iddiadır; tarihi
 *   bilinmeyen bir video için o iddiayı kurmak yalan olurdu (ticket 22 kuralı).
 * - `uploadedAt > since`: yeni. **Tam eşitlik yeni değil** — damga "bu ana kadar gördüm"
 *   demektir, o anda yayınlanan video görülmüş sayılır.
 * - Gelecekteki tarihler (saat sıçraması, prömiyer) `since`'ten büyükse yenidir: en yakın
 *   gerçeği söylemek, onları görünmez yapmaktan iyidir.
 *
 * Bölümleme **icerik izni vermez**: iki liste de aynı kapıdan geçmiş özetlerdir
 * (ADR-0001); burada yalnız "ne zaman yayınlandı" sorusuna göre ayrılıyorlar.
 */
fun feedSections(
    videos: List<VideoSummary>,
    since: Instant?,
): FeedSections {
    if (since == null) return FeedSections(newVideos = emptyList(), olderVideos = videos)
    val (new, older) = videos.partition { video ->
        val uploadedAt = video.uploadedAt
        uploadedAt != null && uploadedAt.isAfter(since)
    }
    return FeedSections(newVideos = new, olderVideos = older)
}
