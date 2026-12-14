package dev.eytb

import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileDeletion
import dev.eytb.policy.ProfileId

/**
 * **Profiller** (ADR-0006) — profil yaşam döngüsü ve verisinin silinmesi.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Defter, ölçer,
 * depo ve süpervizör [AppContainer]'da tek örnek; burada yeniden kurulmuyor — yeni bir
 * defter bütçeyi sıfırlar, yeni bir saat saat hilesini geri getirir.
 */
internal class ProfileHolder(private val c: AppContainer) {

    /** Bütün profiller, sıralı. Açılış seçimi ve ebeveyn ekranı okur. */
    fun profiles(): List<Profile> = c.store.profiles()

    /** Silme **kararı** (yazmadan): düğme durumu ve gerekçe tek kuraldan gelir (ticket 44). */
    fun profileDeletion(id: ProfileId): ProfileDeletion = c.store.profileDeletion(id)

    fun activeProfile(): Profile = c.store.activeProfile()

    /**
     * Profil değiştir — **şifre yok** (ADR-0006). Geçiş anında etkilidir: motor, kapı ve
     * süpervizör bir sonraki kararda yeni profili okur.
     *
     * Önce yazma: eski profilin son dakikaları bellekte kalmasın (flush zaten bütün
     * profilleri yazar, ama kenarı açıkça işaretlemek kayıp penceresini kapatır).
     */
    fun switchProfile(id: ProfileId) {
        if (c.store.profile(id) == null) return
        c.flushBudget("profil değişimi")
        c.store.setActiveProfile(id)
        // Geçmiş de profille birlikte değişir: yeni profilin satırları diskten gelir, eskisi
        // bellekten bırakılır. Bu yapılmazsa şerit bir çocuğun videolarını diğerine
        // gösterirdi (ADR-0006).
        c.watch.hydrate(id)
        // **İndirmeler de profille değişir** (ticket 27): kütüphane, defter ve kapı yeni
        // profilin. Kurulum yapılmasaydı yeni profilin çocuğunun başlattığı indirme eski
        // profilin defterine yazılırdı. Süren bir iş etkilenmez: `DownloadService` kuyruğa
        // alırken `Deps`i yakalıyor.
        c.downloads.install()
        c.bump()
        // Kilit bu profile bağlı: süpervizör hemen yeniden karar versin.
        c.supervisor.poke()
    }

    /** Yeni profil; adı ebeveynden gelir. */
    fun addProfile(name: String): Profile {
        val profile = c.store.addProfile(name)
        c.bump()
        return profile
    }

    fun renameProfile(id: ProfileId, name: String) {
        c.store.renameProfile(id, name)
        c.bump()
    }

    /** Bir adım yukarı (`-1`) / aşağı (`+1`). Uçta hiçbir şey olmaz. */
    fun moveProfile(id: ProfileId, delta: Int) {
        if (c.store.moveProfile(id, delta)) c.bump()
    }

    /**
     * Profili **ve** verisini siler: ayarlar, kullanım dakikaları, dakika kırpıntısı.
     * Onay ekranı ne kaybedileceğini sayıyla söyler (ADR-0006).
     *
     * Desteklenmeyen silme **istisna değil**, dönüş değeri: son profil
     * ([ProfileDeletion.RefusedLastProfile]) ya da olmayan kimlik
     * ([ProfileDeletion.NotFound]) hiçbir depoya dokunmadan geri döner. Karar `:policy`'de
     * ([dev.eytb.policy.ProfileDeletion.decide]) — bu metot yalnız uygular, yani ikinci bir
     * giriş yolu (debug köprüsü) kuralı atlayamaz.
     */
    fun deleteProfile(id: ProfileId): ProfileDeletion {
        // **Karar önce ve yazmadan**: reddedilen silme (son profil / olmayan kimlik)
        // hiçbir depoya dokunmaz. Karar `:policy`'de; bu metot yalnız uygular.
        val decision = c.store.profileDeletion(id)
        if (decision !is ProfileDeletion.Allowed) return decision

        // **Veri önce, ayar sonra** — sıra [ProfileDeleteRunner]'da, listesi [ProfileStore]'da.
        // Yarıda kesilirse geriye sahipsiz veri kalır (zararsız); tersi sıra var olmayan bir
        // profile işaret eden ayar bırakırdı (sessiz sınır kaybı).
        ProfileDeleteRunner.run { target -> forgetProfileStore(target, id) }

        // Silinen profil aktifse bellek ondan kurtulmalı: yeni aktif profil diskten gelir.
        if (c.watch.activeProfile() == id) c.watch.hydrate(c.store.activeProfileId())
        // Bağımlılıklar yeni aktif profile göre yeniden kurulur (kütüphane + kapı).
        c.downloads.install()
        c.bump()
        c.supervisor.poke()
        return decision
    }

    /**
     * Bir deponun profil satırlarını siler. Tek yer: `ProfileStore`'a eklenen depo burada
     * dal açmazsa `ProfileDeletePlanTest` kaynağı okuyup **kırmızı** olur (eksik depo =
     * "profil silindi" diyen bir ekranda hayatta kalan veri).
     */
    private fun forgetProfileStore(target: ProfileStore, id: ProfileId) {
        when (target) {
            ProfileStore.LEDGER -> c.ledger.clear(id)
            ProfileStore.METER -> c.meter.forget(id)
            ProfileStore.BUDGET -> c.journal.delete(id)
            ProfileStore.WATCH -> c.watch.deleteProfile(id)
            // Listeler (ticket 21): atlanırsa "profil silindi, listeleri duruyor" olur — ve
            // kimlik yeniden kullanılmadığı için o satırlar hiç silinmez (ADR-0006).
            ProfileStore.PLAYLISTS -> c.playlistJournal.deleteProfile(id)
            ProfileStore.AUDIT -> c.denialLog.deleteProfile(id)
            // **Ziyaret damgası** (parite #13): `forget` vardı, çağrılmıyordu; damga kalırsa
            // silinen profilin "gördüm" anı sahipsiz durur ve hiç temizlenmez.
            ProfileStore.FEED_VISITS -> c.feedVisits.forget(id)
            // İndirmeler (ticket 27): profil başına dizin; atlanırsa megabaytlar diskte kalır.
            ProfileStore.DOWNLOADS -> c.downloads.forgetProfile(id)
            // **Ayarlar en son** ([ProfileDeleteRunner] sırası). `removeProfile` kararı
            // yeniden okur; arada bir şey değişmediyse (tek yol) sonuç zaten izinlidir.
            ProfileStore.PARENT -> c.store.removeProfile(id)
        }
    }

    /**
     * **Teşhis** (parite #13): ziyaret damgası duran profil kimlikleri. Salt okuma;
     * `dump`/`visit-keys` için. Silinen profilin damgası kalmış mı, tek bakışta okunur.
     */
    fun feedVisitProfiles(): List<String> = c.feedVisits.stampedProfiles()
}
