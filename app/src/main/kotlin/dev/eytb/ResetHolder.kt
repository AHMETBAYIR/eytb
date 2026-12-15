package dev.eytb

import dev.eytb.download.AndroidDownloads
import java.time.Instant

/**
 * **Tüm veriyi sıfırla** (ticket 45) — unutulan PIN'in tek çıkışı.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Depolar
 * [AppContainer]'da tek örnek; burada yeniden kurulmuyor — sıfırlama **aynı** depoları
 * silmeli, ikinci bir kopyayı değil.
 */
internal class ResetHolder(private val c: AppContainer) {

    /**
     * **Tüm veriyi sıfırla** (ticket 45) — unutulan PIN'in tek çıkışı. Uygulama ilk
     * kuruluma döner; ağ gerekmez.
     *
     * Sıra bilinçli ve tek yerde:
     * 1. süren işler durur (oynatma, indirme, indeks, süre süpervizörü) — silinecek bir
     *    dosyaya sonradan yazan bir iş kalmamalı;
     * 2. [ResetStore] listesindeki **sekiz** depo silinir; silme `when` ile exhaustive,
     *    dokuzuncu depo plana yazılmazsa derleme kırılır (`ResetPlanTest` ayrıca
     *    `AppContainer` kaynağını planla karşılaştırır);
     * 3. indirilen dosyalar silinir (bütün profiller, iki kök: harici + dahili);
     * 4. bir sonraki açılışa tek satır log işareti bırakılır ([ResetMarker]).
     *
     * ## Çağıran süreci bitirmeli
     *
     * Defter, güvenilir saat çıpası, izleme önbelleği ve oynatma kütüphaneleri bellekte
     * **kopya** tutuyor. Süreç yaşarsa bir sonraki yazma silinmiş veriyi geri getirirdi —
     * yani sıfırlama "yarım" kalırdı. Bu yüzden sıfırlama sonrası süreç biter
     * (`exitAfterReset`): sıfırlama *uygulamayı ilk kuruluma döndürmek*tir.
     */
    fun resetAllData(): ResetReport {
        val sequence = ResetSequence(
            gate = ResetGate.process,
            stopWriters = {
                c.session.lock()
                runCatching { c.playback.stopForReset() }
                runCatching { c.downloads.cancel() }
                runCatching { c.indexer.cancel() }
                runCatching { c.supervisor.shutdown() }
            },
            wipe = { target -> wipeStore(target) },
        )
        val outcomes = sequence.run()

        var files = 0
        for (root in downloadRootsToWipe()) files += deleteTree(root)

        val at = Instant.now()
        ResetMarker.write(c.context, at)
        c.bump()

        return ResetReport(
            stores = outcomes.count { it.wiped },
            files = files,
            failed = outcomes.filterNot { it.wiped }.map { it.store },
            at = at,
        )
    }

    /**
     * **Exhaustive**: [ResetStore]'a bir satır eklenirse bu `when` derlenmez. Eksik depo =
     * "sıfırlandı" diyen bir kurulumda hayatta kalan veri, yani gizlilik hatası.
     */
    private fun wipeStore(target: ResetStore): Boolean = when (target) {
        ResetStore.PARENT -> c.store.wipeForGood()
        ResetStore.BUDGET -> c.journal.wipeForGood()
        ResetStore.WATCH -> c.watchJournal.wipeForGood()
        ResetStore.PLAYLISTS -> c.playlistJournal.wipeForGood()
        ResetStore.AUDIT -> c.denialLog.wipeForGood()
        ResetStore.INDEX -> c.wipeIndexDatabase()
        ResetStore.SNAPSHOTS -> c.channelSnapshots.wipeForGood()
        ResetStore.FEED_VISITS -> c.feedVisits.wipeForGood()
        ResetStore.FAILURE_COUNTS -> c.failureCounts.wipe()
    }

    /** İki yol da silinir: harici kök (`getExternalFilesDir`) ve dahili yedek (`filesDir`). */
    private fun downloadRootsToWipe(): List<java.io.File> =
        listOf(
            AndroidDownloads.root(c.context, AndroidDownloads.Mode.EXTERNAL),
            AndroidDownloads.internalRoot(c.context),
        ).distinctBy { it.absolutePath }

    private fun deleteTree(root: java.io.File): Int {
        if (!root.exists()) return 0
        var removed = 0
        root.walkBottomUp().forEach { file -> if (file.delete()) removed++ }
        return removed
    }
}
