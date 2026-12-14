package dev.eytb

/**
 * **Denetim kaydı** (ticket 18) — kapının reddettiği denemeler, PIN arkasında.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Depo
 * (`SqliteDenialLog`) [AppContainer]'da tek örnek: yazan taraf içerik kapısı, okuyan taraf
 * burası; ikinci bir depo iki ayrı dosya demek olurdu.
 */
internal class AuditHolder(private val c: AppContainer) {

    /**
     * **Reddedilen denemeler** — veli özetinin ikinci yarısı (ticket 18).
     *
     * Yalnız **aktif** profilin satırları, en yeni önce. Başlık **geçmişten** çözülüyor:
     * ret anında `VideoStreams` doğmadığı için başlık kapıdan gelmiyor; geçmişte yoksa
     * `null` kalır ve ekran yalnız kimliği yazar. Uydurma başlık yazılmaz (aynı kural:
     * `VideoSummary.uploadedAt` "uydurma tarih yazılmaz").
     *
     * Bu okuma **PIN arkasındadır**: yüzeyi yalnız `ParentScreen`. Çocuk modunda çağıran
     * yok, dolayısıyla denetim kaydı çocuğa hiçbir yoldan görünmez.
     */
    fun denials(limit: Int = SqliteDenialLog.SHOWN): List<DenialView> {
        val profile = c.store.activeProfileId()
        return c.denialLog.rows(profile, limit).map { row ->
            DenialView(
                at = row.at,
                video = row.video,
                channel = row.channel,
                channelName = channelDisplayName(c.store.channelName(row.channel), row.channel.value),
                title = c.watch.row(profile, row.video)?.title,
                reason = row.reason,
            )
        }
    }

    /** Depoda tutulan deneme sayısı (ekranda gösterilenden fazla olabilir). */
    fun count(): Int = c.denialLog.count(c.store.activeProfileId())

    /**
     * **Denetim kaydını temizle** — tek düğme, yalnız aktif profil.
     *
     * Üç şeye **dokunmaz**, çünkü üçü başka dosyada: izleme geçmişi (`eytb_watch.db`),
     * bütçe (`eytb_budget.db`), listeler (`eytb_playlists.db`). Silinen satır sayısını
     * döndürür ki ekran "n kayıt silindi" diyebilsin — sessiz silme, velinin "sildim mi"
     * sorusunu cevapsız bırakırdı.
     */
    fun clear(): Int {
        val removed = c.denialLog.clear(c.store.activeProfileId())
        c.bump()
        return removed
    }
}
