package dev.eytb

import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.time.Instant

/**
 * **Denetim kaydı satırı** — diskteki hâli (ticket 18).
 *
 * Kapının olayı (`:gate/DeniedAttempt`) zaman taşımaz; buradaki satır taşır, çünkü saati
 * bilen taraf burasıdır (**güvenilir saat**, `AppContainer.now()`). İki model yan yana
 * yaşamıyor: olay → satır dönüşümü tek yerde, [dev.eytb.SqliteDenialLog.record] içinde.
 *
 * Alan seçimleri bilinçli:
 * - **Başlık yok.** Ret anında başlık *bilinmiyor*: `streams()` reddedildiği için
 *   `VideoStreams` nesnesi hiç doğmadı. Uydurma başlık yazmak, veliye "şu videoyu denedi"
 *   diye yanlış bir cümle kurmak olurdu; ekran başlığı **geçmişten** çözer
 *   (`AppContainer.denials`) — geçmişte varsa gerçek, yoksa yalnız kimlik.
 * - **Gerekçe adı** (`DenyReason.name`) yazılıyor, cümle değil: cümle arayüz metnidir ve
 *   değişebilir; kayıt değişmemeli.
 */
data class DenialRow(
    val at: Instant,
    val video: VideoId,
    val channel: ChannelId,
    val reason: DenyReason,
)

/**
 * **Veli ekranının gördüğü** denetim satırı: depodaki kayıt + çözülebilen künye.
 *
 * Ayrı bir tür çünkü ikisi farklı şeyler: [DenialRow] **ne oldu**yu tutar (değişmez kayıt),
 * bu tür onu **nasıl anlatacağız**ı ekler (kanal adı, video başlığı). Diske yazılan model
 * tek: başlık/ad depoya girmez, her açılışta tazelenir — kanalın adı değişirse kayıt eski
 * adı göstermeye devam etmez.
 */
data class DenialView(
    val at: Instant,
    val video: VideoId,
    val channel: ChannelId,
    val channelName: String?,
    val title: String?,
    val reason: DenyReason,
)

/**
 * Denetim kaydının **bellekteki sınırlı listesi** — saf Kotlin, Android tipi yok.
 *
 * Ayrı duruyor çünkü ticket'ın iki maddesi tam burada karar veriyor: *"kayıt cihazda ve
 * **sınırlı boyutta (son N)**"* ve *"profil başına"* (ADR-0006). SQLite uyarlaması
 * (`SqliteDenialLog`) bu sınıfı kullanıyor, böylece kırpma kuralı **emülatörsüz** test
 * edilebiliyor (`:app`'in JVM testleri); disk tarafı (şema, `DELETE`) cihazda doğrulanır.
 *
 * Sıra sözleşmenin parçası: liste **en yeni önce** tutulur, kırpma **sondan** (en eski)
 * yapılır. Ters yönde bir hata, veliye en son reddedileni değil en eskisini gösteren bir
 * ekran üretirdi — ve sınır dolduğunda yeni kayıtlar sessizce düşerdi.
 *
 * İş parçacığı güvenliği: kapı yazar (oynatma/indirme iş parçacığı), arayüz ve `dump`
 * okur. Senkronize olmasa `ArrayList` bozulur ve "kayıt var/yok" iddiası çöker.
 */
class DenialCache(private val keepPerProfile: Int) {

    private val entries = ArrayList<Entry>()

    /** Profil + satır ikilisi: kırpma **profil başına**, tek düz liste yetmiyor. */
    data class Entry(val profile: ProfileId, val row: DenialRow)

    @Synchronized
    fun add(profile: ProfileId, row: DenialRow) {
        entries.add(0, Entry(profile, row))
        trim(profile)
    }

    /**
     * Açılışta diskten gelen satırlarla doldurur (**en yeni önce** gelmeli) ve kırpmayı
     * yeniden uygular: bir önceki süreç yazma ortasında ölmüşse dosya sınırın üstünde
     * kalmış olabilir.
     */
    @Synchronized
    fun replaceAll(loaded: List<Entry>) {
        entries.clear()
        entries.addAll(loaded)
        loaded.map { it.profile }.distinct().forEach { trim(it) }
    }

    @Synchronized
    fun rows(profile: ProfileId, limit: Int = keepPerProfile): List<DenialRow> =
        entries.asSequence()
            .filter { it.profile == profile }
            .map { it.row }
            .take(limit)
            .toList()

    @Synchronized
    fun count(profile: ProfileId): Int = entries.count { it.profile == profile }

    /** Profilin satırlarını siler; **silinen sayıyı** döndürür (ekran "n kayıt" diyebilsin). */
    @Synchronized
    fun remove(profile: ProfileId): Int {
        val before = entries.size
        entries.removeAll { it.profile == profile }
        return before - entries.size
    }

    /** Kırpma sonrası belleğin tamamı — diskten yazmayı doğrulamak için (`dump`, testler). */
    @Synchronized
    fun all(): List<Entry> = entries.toList()

    /** Listede duran profiller — yükleme sonrası kırpma ve teşhis için. */
    @Synchronized
    fun profiles(): Set<ProfileId> = entries.map { it.profile }.toSet()

    private fun trim(profile: ProfileId) {
        val indexes = entries.withIndex()
            .filter { it.value.profile == profile }
            .map { it.index }
        if (indexes.size <= keepPerProfile) return
        // En yeni önce: listenin **sonundaki** fazlalık en eski kayıtlardır.
        indexes.takeLast(indexes.size - keepPerProfile)
            .sortedDescending()
            .forEach { entries.removeAt(it) }
    }
}
