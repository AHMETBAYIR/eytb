package dev.eytb

/**
 * **Profil silmenin** dokunduğu depolar ve **sırası** (parite #13) — [ResetStore]'un kardeşi.
 *
 * ## Neden ayrı bir liste
 *
 * Silme `AppContainer.deleteProfile` içinde elle sıralanmış çağrılardı: yeni bir depo
 * eklendiğinde onu unutmak **derleme hatası değil**, sessiz veri kalıntısıydı (bu yüzden
 * `FeedVisitStore.forget` yazıldı ama hiç çağrılmadı). Liste burada tek yerde duruyor;
 * `AppContainer`'daki `when` **ifade** olduğu için eksik dal derlemeyi kırar, `ProfileDeletePlanTest`
 * de her satırın bir dalı olduğunu kaynaktan doğrular.
 *
 * ## Sıra: **veri önce, ayar sonra**
 *
 * Silme yarıda kesilirse (süreç ölür, disk dolar, bir depo istisna atar) geriye kalan şey
 * **sahipsiz veri** olmalı: bir geçmiş satırı, bir dakika kaydı, bir dosya. Zararsızdır —
 * profili olmayan bir satırı hiçbir ekran göstermez ve sıfırlama zaten hepsini siler.
 *
 * Ters sıra **ölçülen bir hataydı**: ayar gittiyse ve veri kaldıysa, kalan satırlar
 * hiçbir profile bağlı olmadığı (profil kimliği yeniden kullanılmaz: ADR-0006) için
 * **hiçbir zaman** silinmez. Dahası profil listeden düşerken bütçe/geçmiş satırları
 * kalırsa ekran "silindi" der, disk "duruyor" der.
 *
 * ## Neden `PARENT` burada bir depo gibi duruyor
 *
 * Çünkü silinmesi gereken **son** şey o: `prof_<id>_*` anahtarları, kanal tavanları,
 * profil sırası ve aktif profil. Bir satır olarak durduğu sürece "ayarları unutmuşuz"
 * ihtimali test edilebilir; serbest bir kod bloğu olsaydı test edilemezdi.
 */
enum class ProfileStore(
    /**
     * `AppContainer`'daki depo tipinin **adı** — tamlık testinin çapası (Türkçe metin
     * değil: `dump`/test çıktısında kararlı kalsın).
     */
    val storeClass: String,
    /** `dump`/log satırında okunan kısa ad. */
    val label: String,
) {
    /** Güvenilir saat defteri (bellek) — kullanılan dakikaların oturum içi türevi. */
    LEDGER("BudgetLedger", "süre defteri (bellek)"),

    /** Kullanılan dakika sayacı (bellek, defterden hidratlanır). */
    METER("UsageMeter", "kullanılan dakika sayacı"),

    /** Kalıcı dakika defteri + güvenilir saat çıpası. */
    BUDGET("SqliteBudgetJournal", "günlük süre defteri"),

    /** İzleme geçmişi. */
    WATCH("SqliteWatchJournal", "izleme geçmişi"),

    /** Yerel oynatma listeleri (ticket 21) — bir içerik yolu, kuyruk kapıdan geçer. */
    PLAYLISTS("SqlitePlaylistStore", "yerel listeler"),

    /** Kapının reddettiği denemeler (ticket 18). */
    AUDIT("SqliteDenialLog", "denetim kaydı"),

    /**
     * **"Son feed ziyareti" damgası** (ticket 13). Bu satır tam olarak bu yüzden var:
     * `FeedVisitStore.forget` vardı, çağrılmıyordu, yani silinen profilin "gördüm" anı
     * hiçbir yere bağlı olmadan kalıyordu.
     */
    FEED_VISITS("FeedVisitStore", "yeni video işaretleri"),

    /** İndirilen dosyalar + bellekteki kütüphane/kapı/ilerleme kayıtları (ticket 27). */
    DOWNLOADS("LocalLibrary", "indirilen dosyalar"),

    /**
     * **Ayarlar** — her zaman **en son** ([ProfileDeleteRunner] bunu yapısal olarak
     * garanti eder, enum sırasına bırakmaz). Silindikten sonra profil yoktur: bu adımdan
     * sonra kalan veri sahipsizdir, ama kalan **ayar** olamaz.
     */
    PARENT("ParentStore", "profil ayarları (allowlist, bütçe, pencere, tavanlar)"),
}

/**
 * Silme adımlarını **sırayla** koşturur. Tek kural: [ProfileStore.PARENT] en sonda.
 *
 * Sıra enum sırasına bırakılmadı — enum'a `PARENT`'ı ortaya koyan bir düzenleme
 * derlemeyi kırmaz, sessizce yanlış sıra üretirdi. Burada `PARENT` çağrı döngüsünden
 * **çıkarılıp** en sona konuyor.
 */
object ProfileDeleteRunner {

    /** Veri adımları: [ProfileStore.entries] eksi [ProfileStore.PARENT], enum sırasıyla. */
    val dataSteps: List<ProfileStore>
        get() = ProfileStore.entries.filter { it != ProfileStore.PARENT }

    fun run(delete: (ProfileStore) -> Unit) {
        for (step in ProfileStore.entries) {
            if (step == ProfileStore.PARENT) continue
            delete(step)
        }
        // Ayar en son. Buraya ancak yukarıdaki adımların **hepsi** döndüyse gelinir.
        delete(ProfileStore.PARENT)
    }
}
