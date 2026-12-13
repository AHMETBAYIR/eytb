package dev.eytb.playback

import dev.eytb.policy.BudgetKey
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TrustedClock
import java.time.Instant

/**
 * **Güvenilir saat**'in diske yazılan hâli. `TrustedClock.Anchor`'ın `Long` karşılığı:
 * `Instant`/`Duration` serileştirmesi bir biçim kararıdır, onu burada açıkça veriyoruz.
 */
data class AnchorRecord(
    val trustedMs: Long,
    val elapsedMs: Long,
    val bootCount: Int,
    val wallOffsetMs: Long,
) {

    fun toAnchor(): TrustedClock.Anchor = TrustedClock.Anchor(
        trusted = Instant.ofEpochMilli(trustedMs),
        elapsed = java.time.Duration.ofMillis(elapsedMs),
        bootCount = bootCount,
        wallOffset = java.time.Duration.ofMillis(wallOffsetMs),
    )

    companion object {
        fun from(anchor: TrustedClock.Anchor): AnchorRecord = AnchorRecord(
            trustedMs = anchor.trusted.toEpochMilli(),
            elapsedMs = anchor.elapsed.toMillis(),
            bootCount = anchor.bootCount,
            wallOffsetMs = anchor.wallOffset.toMillis(),
        )
    }
}

/**
 * Bir **profil**in bir **bütçe penceresi** döngüsünün kalıcı hâli.
 *
 * Bugünkü defterin tamamı **tek** satır kümesi: toplam, kanal başına dakika, kanal başına
 * dakika kırpıntısı ve o anki saat çıpası. Eski döngüler yazılmaz: bütçe döngüyle
 * sıfırlandığı için geçmiş bir döngünün dakikaları bir karar girdisi değildir.
 *
 * `profile` alanı ADR-0006'nın taşıyıcısı: satırlar `profile_id` ile anahtarlanır, iki
 * çocuk birbirinin süresini görmez. Alan sonradan eklendiği için **göç** gerekir
 * (`:app/SqliteBudgetJournal`, v1 → v2): mevcut kurulumun dakikaları `default` profiline
 * devredilir, sessiz sıfırlama yok.
 *
 * `channelMinutes` **eksik olabilir**: toplam − Σ kanal = kanal bilinmeyen süre (feed'de
 * gezinme). `carryMillis`'te ise `""` anahtarı kanal bilinmeyen kırpıntıyı taşır.
 */
data class BudgetSnapshot(
    val profile: ProfileId,
    val cycleStartMs: Long,
    val totalMinutes: Long,
    val channelMinutes: Map<String, Long> = emptyMap(),
    val carryMillis: Map<String, Long> = emptyMap(),
    val anchor: AnchorRecord,
) {

    /** Kanal bilinmeyen süre: toplamdan kanal dakikaları çıkınca kalan. */
    val channelLessMinutes: Long
        get() = totalMinutes - channelMinutes.values.sum()
}

/**
 * Kalıcılığın **tek** arayüzü. Tek metot çifti olması bilinçli: defter ile saat çıpası
 * **ayrı yazılamaz** (T08 §2, `docs/research/ticket-08-budget-accounting.md`).
 *
 * Ayrı yazılırsa iki yazma arasındaki bir ölüm iki yönde de yanlış sonuç verir: defter
 * yazıldı/saat yazılmadı ise saat eski çıpadan kurulur ve *zaman* kaybolur; tersi ise
 * defter boş kalır ve dakikalar affedilir. İkisi de bütçe sınırını sessizce kaydırır.
 *
 * Sözleşme: **[write] tek bir atomik işlemdir** — ya hepsi görünür, ya hiçbiri.
 */
interface BudgetJournal {

    /**
     * Diskte ne varsa — **profil başına** bir satır kümesi. Hiç yazılmadıysa boş liste.
     *
     * Liste, tek satır değil: iki çocuğun dakikaları aynı anda diskte durur ve uygulama
     * açılırken ikisi de deftere geri oynatılır. Yalnız aktif profili okumak, diğerinin
     * dakikalarını süreç ömrü boyunca kaybetmek olurdu.
     */
    fun read(): List<BudgetSnapshot>

    /** [snapshot]'ın tamamını tek işlemde yazar; yalnız o profilin eski döngülerini budar. */
    fun write(snapshot: BudgetSnapshot)

    /** Bir profilin bütün satırlarını siler — **profil silindiğinde** (ADR-0006). */
    fun delete(profile: ProfileId)
}

/**
 * Defteri ve dakika kırpıntısını kaldığı yerden kurar, sonra düzenli olarak tek işlemde
 * yazar. `:app`'in açılış sırasının tek sahibi burasıdır.
 *
 * ## Neden geri yükleme `BudgetLedger`'a "tekrar oynatma" ile yapılıyor
 *
 * `BudgetLedger`'ın kalıcı API'si yok ve **olmayacak**: defterin işi toplamak, diske
 * yazmak değil (sınıf KDoc'u). Kanallı satırlar `record(key, minutes, channel)` ile geri
 * oynatılır; kanal bilinmeyen süre (toplam − Σ kanal) kanalsız `record` ile eklenir.
 * Böylece geri yükleme sonrası defter **birebir** aynı: toplam da kanal dağılımı da.
 *
 * ## Neden flush **bütün** profilleri yazar
 *
 * Her profilin kendi **program penceresi** var, yani kendi döngü çıpası. Yalnız aktif
 * profili yazmak, profil değiştirildiğinde eski profilin son dakikalarını bellekte bırakır
 * — süreç ölürse o dakikalar kaybolur (bir sınırı sessizce affetmek). Profil sayısı küçük
 * (bir avuç çocuk), yazma maliyeti 60 s'de bir birkaç `INSERT`.
 *
 * ## Flush
 *
 * 60 s. Bu sayı yazma sıklığı değil **kayıp sınırı**dır: süreç flush'tan hemen sonra
 * öldürülürse en fazla 60 s yazılmamış olur. Daha sık yazmak pil/maliyet getirir, daha
 * seyrek yazmak çocuğa force-stop başına 60 s'den fazla kazandırır.
 *
 * ## Kırpıntı neden de yazılıyor
 *
 * Yalnızca tam dakikalar yazılsaydı kayıp 60 s (flush) + 59 s (kırpıntı) ≈ 2 dk olurdu ve
 * "force-stop bütçeyi geri verir" iddiası dakikalar mertebesinde kalırdı. Kırpıntı çıpayla
 * aynı yazmaya girince kayıp **tek bir flush** ile sınırlı kalır.
 *
 * Saftır (Android tipi yok, depo enjekte edilir) — kurallar JVM testinde kanıtlanır;
 * SQLite uyarlaması `:app`'tedir.
 */
class BudgetPersister(
    private val journal: BudgetJournal,
    private val ledger: BudgetLedger,
    private val meter: UsageMeter,
    private val anchorOf: () -> TrustedClock.Anchor,
    /** Profilin **bütçe penceresi** döngüsünün başlangıcı; penceresi yoksa `null`. */
    private val cycleOf: (ProfileId, Instant) -> Instant?,
    /** Yazılacak profiller (tercihen sıralı). Defterde verisi olanlar ayrıca eklenir. */
    private val profiles: () -> List<ProfileId>,
) {

    /** Açılışta bir kez: her profilin defteri + kırpıntısı kaldığı yerden. */
    fun restore(snapshots: List<BudgetSnapshot>) {
        for (snapshot in snapshots) {
            val cycle = BudgetKey(snapshot.profile, Instant.ofEpochMilli(snapshot.cycleStartMs))

            var channelSum = 0L
            for ((rawId, minutes) in snapshot.channelMinutes) {
                if (minutes <= 0L || rawId.isBlank()) continue
                ledger.record(cycle, Minutes(minutes), ChannelId(rawId))
                channelSum += minutes
            }

            // Kanal bilinmeyen süre. Bozuk bir kayıtta (Σ kanal > toplam) negatif çıkar:
            // dakika **uydurmak** yerine hiçbir şey eklenmez; kanal satırları zaten duruyor.
            val channelLess = snapshot.totalMinutes - channelSum
            if (channelLess > 0L) ledger.record(cycle, Minutes(channelLess))

            meter.seedCarry(
                profile = snapshot.profile,
                rows = snapshot.carryMillis.mapKeys { (rawId, _) ->
                    if (rawId.isBlank()) null else runCatching { ChannelId(rawId) }.getOrNull()
                },
            )
        }
    }

    /**
     * Her profilin o anki hâlini ve saat çıpasını **tek** yazmaya verir.
     *
     * `false` = yazılacak döngü yok (hiçbir profilin penceresi yapılandırılmamış): o zaman
     * yazmak, `null` anahtarlı bir satır uydurmak olurdu.
     */
    fun flush(now: Instant): Boolean {
        var wrote = false
        for (profile in targets()) {
            if (flushOne(profile, now)) wrote = true
        }
        return wrote
    }

    /** Defterde verisi olan ama listede olmayan profil (ör. yeni silinmiş) yazılmaz. */
    private fun targets(): List<ProfileId> = (profiles() + ledger.profiles()).distinct()

    private fun flushOne(profile: ProfileId, now: Instant): Boolean {
        val cycleStart = cycleOf(profile, now) ?: return false
        val key = BudgetKey(profile, cycleStart)

        val total = ledger.consumedIn(key)
        val perChannel = ledger.perChannel(key)
        val channelSum = perChannel.values.fold(0L) { acc, minutes -> acc + minutes.value }

        val snapshot = BudgetSnapshot(
            profile = profile,
            cycleStartMs = cycleStart.toEpochMilli(),
            totalMinutes = total.value,
            channelMinutes = perChannel.mapKeys { it.key.value }.mapValues { it.value.value },
            carryMillis = meter.pendingMillis(profile)
                .mapKeys { (channel, _) -> channel?.value ?: NO_CHANNEL }
                .mapValues { it.value },
            anchor = AnchorRecord.from(anchorOf()),
        )

        // Teşhis değil, sözleşme kontrolü: kanal toplamı genel toplamı aşamaz.
        check(channelSum <= total.value || snapshot.channelMinutes.isEmpty()) {
            "kanal toplamı ($channelSum dk) genel toplamı (${total.value} dk) aşıyor"
        }

        journal.write(snapshot)
        return true
    }

    companion object {
        /** Kanal bilinmeyen satırın anahtarı. `ChannelId` boş olamadığı için çakışmaz. */
        const val NO_CHANNEL: String = ""
    }
}
