package dev.eytb

import dev.eytb.gate.ChannelImport
import dev.eytb.gate.ChannelSummary
import dev.eytb.gate.ImportReport
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.ProfileId

/**
 * **Kanal allowlist** (ticket 15 · 24 · 29 · 49) — izin listesi, içe aktarma ve kanal tavanı.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Depo
 * ([ParentStore]) ve kanal dizini [AppContainer]'da tek örnek; burada yeniden kurulmuyor.
 *
 * Yazma **tek yol**: her kanal [addChannel]'dan geçer, yani içe aktarılan kanal da aynı
 * allowlist'e ve aynı indeks tazelemesine girer (ADR-0001).
 */
internal class ChannelHolder(private val c: AppContainer) {

    fun allowlist(): List<ChannelId> = allowlist(c.store.activeProfileId())

    /** [profile] profilinin allowlist'i, kanal adına göre sıralı. */
    fun allowlist(profile: ProfileId): List<ChannelId> =
        c.store.allowlistIds(profile).sortedBy { c.store.channelName(profile, it) ?: it.value }

    fun channelName(id: ChannelId): String? = c.store.channelName(id)

    fun channelName(profile: ProfileId, id: ChannelId): String? = c.store.channelName(profile, id)

    /**
     * **Kanal listesi içe aktarma** (ticket 15): tek çağrı, üç sayaç.
     *
     * Yazma **yeni bir yol değil**: her çözülen kanal [addChannel]'dan geçer, yani içe
     * aktarılan kanal da aynı allowlist'e ve aynı indeks tazelemesine girer (ADR-0001).
     *
     * **Çözmeleme [AppContainer.channelDirectory]'den** (ticket 49): kapılı
     * `ContentSource`'tan çözümek, eklenmemiş kanal için kapının haklı reddini
     * (`CHANNEL_NOT_ALLOWED`) veriyordu — içe aktarma kendi kendini kilitliyordu. Dizin
     * yalnız künye döndürür ve ebeveyn modunda açıktır; içerik kararı bu değişiklikten
     * etkilenmez.
     *
     * Çözülemeyen satır **raporlanır**, atılmaz: [ImportReport.unresolved] satırın kendisini
     * taşır. Yarım kimlik buradan geçemez — süzgeç [ChannelImport.run] içinde.
     */
    fun importChannels(
        text: String,
        profile: ProfileId = c.store.activeProfileId(),
    ): ImportReport {
        val report =
            ChannelImport.run(text, existing = c.store.allowlistIds(profile)) { line ->
                // Dar tür → mevcut yazma sözleşmesi (`ChannelSummary`): avatar taşınmaz,
                // çünkü dizin onu bilmez (`addChannel` zaten yalnız kimlik + ad yazar).
                c.channelDirectory.lookupChannel(line)?.let { lookup ->
                    ChannelSummary(channelId = lookup.id, name = lookup.name, avatarUrl = null)
                }
            }
        for (summary in report.added) addChannel(summary, profile)
        return report
    }

    /** `false` = kanal zaten listede (ad güncellenmiş olabilir). */
    fun addChannel(
        summary: ChannelSummary,
        profile: ProfileId = c.store.activeProfileId(),
    ): Boolean {
        val added = c.store.addChannel(profile, summary.channelId, summary.name)
        c.bump()
        // Yeni kanal: indeks taraması hemen istensin (ticket 29). İstenmezse arama ekranı
        // "kanallar hazırlanıyor"da kalır ve o cümlenin doğru olması bir işin **başlamasına** bağlıdır.
        c.indexer.start()
        return added
    }

    fun removeChannel(
        id: ChannelId,
        profile: ProfileId = c.store.activeProfileId(),
    ) {
        c.store.removeChannel(profile, id)
        // İzin gitti, künye de gitsin: allowlist'te olmayan bir kanalın "son video" kaydı
        // kalırsa geri eklendiğinde bayat bir tarih doğru görünür.
        c.channelSnapshots.forget(id)
        c.bump()
        // Satırlar ancak kanal **hiçbir profilde** kalmadıysa silinir; kararı sürücü veriyor
        // (`IndexSweeper.sweepLocked`), burada ikinci bir kural yazmıyoruz (ADR-0006).
        c.indexer.start()
        c.supervisor.poke()
    }

    /**
     * Bir kanalın **günlük tavanı**; `null` = tavan yok (`0` değil — `0` kanalı kapatır).
     *
     * Ebeveyn ekranı okur. Karar tarafında ikinci bir okuma yok: motor her kararda
     * [AppContainer.store]'dan aktif profili kuruyor, yani tavan değişimi bir sonraki
     * kararda geçerli.
     */
    fun channelCap(
        id: ChannelId,
        profile: ProfileId = c.store.activeProfileId(),
    ): Minutes? = c.store.cap(profile, id)

    /**
     * Tavanı yazar; `null` **kaldırır**. Kaldırma **aynı gün** etkilidir (ticket 24):
     * motor tavanı her seferinde profilden okuyor, süreç yeniden başlamıyor.
     *
     * `false` = yazılmadı (kanal allowlist'te değil, ya da profil yok).
     */
    fun saveChannelCap(
        id: ChannelId,
        minutes: Minutes?,
        profile: ProfileId = c.store.activeProfileId(),
    ): Boolean {
        val written = c.store.saveCap(profile, id, minutes)
        c.bump()
        // Karar bir sonraki turda verilsin: kilit/oynatma bu ayara bağlı.
        c.supervisor.poke()
        return written
    }
}
