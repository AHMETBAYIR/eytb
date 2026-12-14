package dev.eytb.download

/**
 * **Açılış toparlaması** — süreç ölümünden kalan satırların kaderi.
 *
 * ## Neden (denetim `downloads.md` #3)
 *
 * `DownloadService` KDoc'u "uygulama açıldığında `QUEUED`/`DOWNLOADING` satırlarından devam
 * edilir" diyordu, ama bunu yapan kod yoktu: süreç ölünce satır **sonsuza dek**
 * `DOWNLOADING` kalıyordu. Zincir: satır terminal olmadığı için `.part` "canlı" sayılıyor,
 * 7 günlük yaş kuralı hiç işlemiyor, `usedBytes` yalan söylüyor, satırda "Devam et" düğmesi
 * bile görünmüyordu (`DownloadRow.canStart` yalnız `FAILED`/kuyrukta olana bakıyor).
 *
 * Upstream servis açılışta kendiliğinden toparlıyor: NewPipe `DownloadManager.java:130-236`
 * (`loadPendingMissions`, bitmemiş mission'ı yeniden kuyruğa alır), LibreTube
 * `DownloadService.kt:456-482` (`resumeAll`).
 *
 * ## Neden "otomatik devam" değil, "kurtarılabilir hata"
 *
 * Ürün kararı: indirme **kullanıcı isteğiyle** başlar (tek iş, tek işçi) ve bu üründe
 * arka planda kendiliğinden ağ trafiği başlatmak ebeveynin sözleşmesine aykırı olurdu
 * (ölçülü bağlantı, ADR-0006'nın "sessiz veri harcama yok" dili). Bu yüzden satır
 * `FAILED` + **kurtarılabilir** hata metni olur; arayüzde "Yeniden dene" düğmesi çıkar.
 * `FAILED → QUEUED` geçişi tanımlı olduğu için yeniden deneme aynı satırı kullanır.
 *
 * ## Değişmez: ya sürdürülür ya süpürülür — ikisi birden olmaz
 *
 * Karar tek yerde: satır kurtarıldıysa ya `.part` **korunur** (yeniden deneme kaldığı
 * yerden devam eder, çünkü devam konumu dosya boyutudur) ya da parçalar **silinir**.
 * Yarım dosya + "devam edilemez" satırı yan yana durmaz.
 */
object DownloadRecovery {

    /** Kullanıcıya gösterilen hata metni. `DownloadRowText` bunu `Hata · …` diye basar. */
    const val INTERRUPTED_ERROR: String =
        "indirme kesintiye uğradı (uygulama kapandı) — kaldığı yerden sürmek için «Yeniden dene»"

    /** Toparlamanın kararı. `null` (bkz. [DownloadRecovery.plan]) = satıra dokunma. */
    data class Recovered(
        val record: DownloadRecord,
        /**
         * `true`: `.part` korunur, yeniden deneme kaldığı yerden sürer.
         * `false`: yarım dosya işe yaramaz — çağıran **hemen** siler (7 gün beklemez).
         */
        val keepParts: Boolean,
    )

    /**
     * @param record defterdeki satır.
     * @param hasResumablePart bu kaydın deneme numarasına ait, **boş olmayan** bir
     *   `.v.part`/`.a.part` var mı?
     * @return `null` = dokunma; aksi hâlde yazılacak satır ve parçaların kaderi.
     *
     * | Durum | Karar |
     * |---|---|
     * | `READY` / `PAIRED` | dokunma (dosyalar zaten son adında) |
     * | `FAILED` | dokunma (kendi hatası var, kullanıcı yeniden deneyebilir) |
     * | `QUEUED` | dokunma (kullanıcı iptali ya da FGS zaman aşımı: meşru bekleme) |
     * | `DOWNLOADING` / `MUXING` | `FAILED` + [INTERRUPTED_ERROR], iz demeti temizlenir; parçalar varsa korunur |
     */
    fun plan(
        record: DownloadRecord,
        hasResumablePart: Boolean,
        now: Long,
    ): Recovered? =
        when (record.state) {
            DownloadState.READY, DownloadState.PAIRED, DownloadState.FAILED, DownloadState.QUEUED -> null
            DownloadState.DOWNLOADING, DownloadState.MUXING -> Recovered(
                record = record.copy(
                    state = DownloadState.FAILED,
                    // İz demeti **temizlenir**: yarım bir satırın yarım listesi oynatılabilir
                    // yol sayılamaz (ADR-0010; eskiden `muxPath = null` aynı işi yapıyordu).
                    tracks = emptyList(),
                    error = INTERRUPTED_ERROR,
                    completedAt = now,
                ),
                keepParts = hasResumablePart,
            )
        }
}
