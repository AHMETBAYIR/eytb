package dev.eytb

import java.time.Instant

/**
 * **Tüm veriyi sıfırla** (ticket 45) — unutulan PIN'in tek çıkışı.
 *
 * ## Neden bir *liste*, ayrı ayrı `delete` çağrıları değil
 *
 * Sıfırlamanın tek işi "her şeyi sil" ise, eksik bırakılan tek depo **verinin hayatta
 * kalması** demektir — kozmetik değil, gizlilik hatası: çocuk "sıfırladım" dedikten sonra
 * geçmişini ya da listesini görmeye devam eder. Bu yüzden depolar burada, **tek** yerde
 * sayılır ([ResetStore]) ve silme `when` ile **exhaustive** yapılır
 * ([AppContainer.wipeStore]): dokuzuncu depo eklenip plana yazılmazsa derleme kırılır.
 * Derleyicinin görmediği yeri `ResetPlanTest` görüyor: `AppContainer` kaynağındaki her depo
 * yapıcısı planla **karşılaştırılır**; eşleşmezse test kırmızı olur.
 *
 * ## Sıfırlama, profil silme **değil**
 *
 * Ticket 44 "son profil silinemez" der: silme, var olan bir kurulumdan tek çocuğu çıkarır.
 * Sıfırlama kurulumun **kendisini** geri alır (`setup_done` de gider), yani sonunda profil
 * sayısı sıfırdır ve uygulama ilk kurulumdadır. İki kural çelişmiyor çünkü aynı işi
 * yapmıyorlar: `:policy/ProfileDeletion` yalnız *silme* yolunu bağlar; sıfırlama o yoldan
 * geçmez ve onu gevşetmez.
 */
enum class ResetStore(
    /**
     * `AppContainer`'daki depo tipinin **adı** — tamlık testinin çapası. Türkçe metin
     * değil: `dump`/test çıktısında kararlı kalsın.
     */
    val storeClass: String,
    /** Onay ekranındaki düz Türkçe satır. Veli ne kaybettiğini okurken bunu görüyor. */
    val label: String,
) {
    /** Profiller (allowlist, bütçe, pencere, tavanlar), PIN kaydı, görünüm tercihleri. */
    PARENT("ParentStore", "profiller ve sınırlar (allowlist, bütçe, pencere, PIN)"),

    /** Kullanılan dakikalar + güvenilir saat çıpası. */
    BUDGET("SqliteBudgetJournal", "günlük süre defteri (kullanılan dakikalar)"),

    WATCH("SqliteWatchJournal", "izleme geçmişi"),
    PLAYLISTS("SqlitePlaylistStore", "yerel listeler"),

    /** Kapının reddettiği denemeler. */
    AUDIT("SqliteDenialLog", "denetim kaydı"),

    /** Yerel arama indeksi (türetilebilir önbellek, ama kişisel arama izi taşır). */
    INDEX("EytbIndexDatabase", "arama indeksi"),

    /** Kanallar sekmesinin son video anları. */
    SNAPSHOTS("ChannelSnapshotStore", "kanal listeleri (son videolar)"),

    /** "Yeni videolar" karşılaştırma noktası. */
    FEED_VISITS("FeedVisitStore", "yeni video işaretleri"),

    /**
     * Oynatma arızası sayacı (ticket 77): son 7 günün tür başına sayısı.
     *
     * Sıfırlamada gider çünkü "bu hafta 3 kez kodek hatası" cümlesi **bu cihazın**
     * geçmişidir; `op reset` yeni bir cihaz gibi davranmalı. Kimlik taşımadığı için
     * sızması bir gizlilik sorunu değil, yalnız yanlış bir cümle olurdu.
     */
    FAILURE_COUNTS("PrefsFailureCountStore", "oynatma arıza sayacı"),
}

/** Bir deponun sıfırlama sonucu — [ResetReport.failed] için. */
data class ResetOutcome(val store: ResetStore, val wiped: Boolean)

/** Sıfırlamanın makbuzu. Sayılar `dump`/log kanıtı; istisna yok. */
data class ResetReport(
    val stores: Int,
    val files: Int,
    val failed: List<ResetStore>,
    val at: Instant,
)

/**
 * Planın **yürütücüsü** — sıra ve kapsam burada, silme işi çağıranda.
 *
 * Kısa devre yok: bir depo başarısız olsa da kalanlar denenir. "İlk hata hepsini durdursun"
 * davranışı, yarısı silinmiş bir kurulum bırakırdı ve kalan yarısı hâlâ okunabilirdi.
 */
object ResetRunner {

    fun run(wipe: (ResetStore) -> Boolean): List<ResetOutcome> =
        ResetStore.entries.map { ResetOutcome(store = it, wiped = wipe(it)) }
}

/** Sıfırlamanın **kararı** ve metinleri — `:policy` metinsiz kalır (bkz. `ProfileDeleteTexts`). */
object ResetPlan {

    /** Yazılı onay. Büyük harf, Türkçe I: `sifirla`/`Sıfırla` **reddedilir**. */
    const val CONFIRM_TEXT = "SIFIRLA"

    /** Depo olmayan ama silinen şey: indirilen dosyalar (bütün profiller). */
    const val DOWNLOADS_LABEL = "indirilen dosyalar (video kopyaları)"

    /** Bir sonraki açılışa bırakılan işaret ve o açılışta loglanan tek satır. */
    const val MARKER_FILE = "veri-sifirlandi.marker"
    const val LOG_LINE = "veri sıfırlandı"

    /** Onay ekranının listesi: sekiz depo + indirilen dosyalar. */
    fun labels(): List<String> = ResetStore.entries.map { it.label } + DOWNLOADS_LABEL

    sealed interface Confirmation {
        data object Confirmed : Confirmation

        /** [typed] yazıldı ama eşleşmedi: hiçbir şey silinmedi (fail-closed). */
        data class Refused(val typed: String) : Confirmation
    }

    /** Tek kural: tam olarak [CONFIRM_TEXT]. Boşluk/küçük harf **kabul edilmez**. */
    fun decide(typed: String): Confirmation =
        if (typed == CONFIRM_TEXT) Confirmation.Confirmed else Confirmation.Refused(typed)
}
