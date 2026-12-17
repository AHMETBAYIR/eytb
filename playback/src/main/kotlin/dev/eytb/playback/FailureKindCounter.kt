package dev.eytb.playback

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Oynatma arızalarının **haftalık** sayacı (ticket 77) — saf JVM, Android yok.
 *
 * ## Ne sayıyor, ne saymıyor
 *
 * Yalnız üç [FailureKind] değeri sayılıyor. Sayaç **video kimliği, kanal, başlık, serbest
 * metin taşımaz**: `record` yalnız `(tür, an)` alır, dönen harita yalnız enum anahtarı taşır
 * — sayaç "bu hafta 3 kez kodek hatası" cümlesini kurar (ADR-0001'in "tek içerik yolu" ruhu).
 * Ayrıntılı arıza günlüğü (2026-12-17, tanılama raporu için video/başlık/ayrıntı) ayrı ve
 * sınırlı bir halka tamponunda yaşar: [PlaybackFailureLog].
 *
 * ## Neden sınırlı: gün kovaları
 *
 * Anlar **gün kovasına** indirgeniyor (`epochDay` → tür → sayı), ham zaman damgası listesi
 * tutulmuyor. Pencere 7 gün olduğu için [record] her çağrıda pencerenin dışına düşen
 * kovaları atıyor: depo en fazla `7 × 3` tamsayı, yani süre değil **sabit** boyut. Ham
 * damga listesi tutulsaydı sürekli arıza veren bir cihazda sınırsız büyürdü; oysa kimse
 * 8 gün önceki dördüncü denemeyi sormuyor.
 *
 * ## Hafta nedir
 *
 * "Hafta" = **kayan** son 7 gün (`at`'nin günü dahil, 6 gün geriye). Takvim haftası
 * (pazartesi sıfırlaması) bilinçli olarak seçilmedi: çocuk pazartesi sabahı bir arıza
 * görürse "bu hafta 0" yazan bir ekran yanıltıcı olurdu.
 *
 * ## Neden geçmiş/denetim kaydı değil
 *
 * Tür, **kapı kararının** değil **cihazın o anki hâlinin** adı: ağ yok, akış gelmedi,
 * kodek yetersiz. Denetim kaydı ([dev.eytb.gate.DenialRecorder]) "kim, hangi videoyu,
 * hangi politikayla reddetti" sorusunu tutar; burada ne kim isteği ne video var. Bu yüzden
 * sayaç denetim kaydına **karışmaz**, ayrı ve dar bir depoda yaşar.
 */
class FailureKindCounter(private val windowDays: Int = WINDOW_DAYS) {

    /** `epochDay` → tür → sayı. Sıralı: en eski kova ilk sırada, budama ucuz. */
    private val buckets = sortedMapOf<Long, MutableMap<FailureKind, Int>>()

    /** Pencere dışında kalan kovalar **düşürülür**; depo bu yüzden sabit boyutlu. */
    fun record(kind: FailureKind, at: Instant) {
        val day = dayOf(at)
        buckets.getOrPut(day) { mutableMapOf() }.merge(kind, 1, Int::plus)
        // Budama **yazarken**: pencere kaydıkça eski kova sessizce gider. Pencere dışı
        // kova bir daha asla okunmaz, yani tutmak yalnız yer kaplardı.
        val oldest = day - (windowDays - 1)
        buckets.keys.removeAll { it < oldest }
    }

    /**
     * [at] günü dahil son 7 günün toplamı. Yalnız **sıfır olmayan** türler döner; boş
     * harita "hiç arıza yok" demektir (ekran satırı çizilmez).
     */
    fun weekly(at: Instant): Map<FailureKind, Int> {
        val day = dayOf(at)
        val oldest = day - (windowDays - 1)
        val total = mutableMapOf<FailureKind, Int>()
        for ((bucketDay, counts) in buckets) {
            if (bucketDay < oldest || bucketDay > day) continue
            for ((kind, count) in counts) total.merge(kind, count, Int::plus)
        }
        return total
    }

    /** Tutulan kova sayısı — sınırın (`windowDays`) aşılmadığının gözlenebilir kanıtı. */
    fun bucketCount(): Int = buckets.size

    /**
     * Diske yazılabilir hâl: `gün|TÜR=2,TÜR=1` satırları `;` ile. Biçim burada, çünkü
     * kodek `:playback` içinde kalmalı — `:app` yalnız metni saklar.
     */
    fun encode(): String = buckets.entries.joinToString(";") { (day, counts) ->
        day.toString() + "|" + counts.entries.joinToString(",") { "${it.key.name}=${it.value}" }
    }

    /**
     * [encode]'un tersi. Bozuk satır **atlanır** (fail-quiet): okunamayan bir kova, "hiç
     * arıza yok" ya da uydurulmuş bir sayı üretmemeli.
     */
    fun load(encoded: String?) {
        buckets.clear()
        if (encoded.isNullOrBlank()) return
        for (row in encoded.split(';')) {
            val (dayText, countsText) = row.split('|', limit = 2).takeIf { it.size == 2 }
                ?: continue
            val day = dayText.toLongOrNull() ?: continue
            val counts = mutableMapOf<FailureKind, Int>()
            for (pair in countsText.split(',')) {
                val (name, valueText) = pair.split('=', limit = 2).takeIf { it.size == 2 }
                    ?: continue
                val kind = FailureKind.entries.firstOrNull { it.name == name } ?: continue
                val value = valueText.toIntOrNull() ?: continue
                if (value > 0) counts[kind] = value
            }
            if (counts.isNotEmpty()) buckets[day] = counts
        }
        // Diskten gelen kovalar da pencereye sıkıştırılır: cihaz bir hafta kapalı kaldıysa
        // dosyadaki eski kovalar geri gelip sayaca sızmamalı. Referans an = en yeni kova.
        val newest = buckets.keys.maxOrNull() ?: return
        val oldest = newest - (windowDays - 1)
        buckets.keys.removeAll { it < oldest }
    }

    companion object {
        /** Pencerenin adı tek yerde: KDoc, budama ve test aynı sayıyı okur. */
        const val WINDOW_DAYS: Int = 7

        private fun dayOf(at: Instant): Long =
            LocalDate.ofInstant(at, ZoneOffset.UTC).toEpochDay()
    }
}

/**
 * Sayacın **kalıcılık** arayüzü. Tek metot çifti bilinçli: sayaç diski bilmiyor, disk
 * sayacın biçimini bilmiyor ([FailureKindCounter.encode]).
 */
interface FailureCountStore {

    /** Diskteki metin; hiç yazılmadıysa `null`. */
    fun load(): String?

    /** Metnin tamamını yazar (kova sayısı sınırlı olduğu için tek yazma yeter). */
    fun save(encoded: String)

    /** Ayrıntılı arıza kayıtları (2026-12-17); yoksa `null`. Varsayılan: desteklenmiyor. */
    fun loadEvents(): String? = null

    /** Ayrıntılı arıza kayıtlarının tamamı; boyut [PlaybackFailureLog] içinde sınırlı. */
    fun saveEvents(encoded: String) {}
}

/**
 * Süreç ömürlü bağ — `PlaybackRuntime.installWatch` ile **aynı** desen: servis yazar,
 * `:app` okur, örnek tektir.
 *
 * Kurulmamışsa sayaç yalnız bellekte yaşar: bir arıza kaydı kaybolabilir, ama bu bir
 * çökme değil — kalıcılığın yokluğu. Fail-closed kuralı **içerik yolunda**; burada
 * sayılan şey bir izin değil.
 */
object PlayerFailureCounts {

    private val counter = FailureKindCounter()
    private val log = PlaybackFailureLog()

    @Volatile
    private var store: FailureCountStore? = null

    @Volatile
    private var now: () -> Instant = { Instant.now() }

    /** `:app` açılışta **bir kez** çağırır; diskten geri yükleme de burada. */
    @Synchronized
    fun install(store: FailureCountStore, now: () -> Instant) {
        this.store = store
        this.now = now
        counter.load(runCatching { store.load() }.getOrNull())
        log.load(runCatching { store.loadEvents() }.getOrNull())
    }

    /**
     * Bir arızayı say. **Ana iş parçacığından** çağrılabilir: yapılan iş bir haritaya
     * tamsayı eklemek; disk yazması tek kısa `commit` (kayıt zaten seyrek — arıza anı).
     */
    @Synchronized
    fun record(kind: FailureKind) {
        val at = now()
        counter.record(kind, at)
        store?.let { runCatching { it.save(counter.encode()) } }
    }

    /**
     * Arızayı say **ve** ayrıntılı kaydını tut (2026-12-17): rapor "hangi video, hangi
     * hata, hangi kaynak yolu" sorusunu cevaplayabilsin. [detail] imza/URL taşıyamaz
     * ([PlaybackFailureLog.sanitizeDetail] temizler); başarılı izleme kaydedilmez.
     */
    @Synchronized
    fun record(
        kind: FailureKind,
        videoId: String?,
        title: String?,
        sourcePath: String?,
        option: String?,
        positionMs: Long?,
        detail: String,
    ) {
        val at = now()
        counter.record(kind, at)
        log.add(
            PlaybackFailureEvent(
                atMs = at.toEpochMilli(),
                kind = kind,
                videoId = videoId,
                title = title,
                sourcePath = sourcePath,
                option = option,
                positionMs = positionMs,
                detail = detail,
            ),
        )
        store?.let {
            runCatching {
                it.save(counter.encode())
                it.saveEvents(log.encode())
            }
        }
    }

    /** Son 7 günün tür başına toplamı — boş harita "arıza yok". */
    @Synchronized
    fun weekly(): Map<FailureKind, Int> = counter.weekly(now())

    /** Ayrıntılı arıza kayıtları — en yeni önce, son 7 gün. */
    @Synchronized
    fun recentFailures(): List<PlaybackFailureEvent> = log.recent(now().toEpochMilli())

    /** Yalnız test/teşhis: süreç belleğini sıfırlar (disk dokunulmaz). */
    @Synchronized
    internal fun clearForTest() {
        counter.load(null)
        log.clear()
        store = null
        now = { Instant.now() }
    }
}
