package dev.eytb

/**
 * Profil silme metinleri (ticket 44) — **tek kaynak**. Karar `:policy`'de
 * (`ProfileDeletion`), metin burada: `:policy` metinsiz kalır (bkz. `DenyTexts.kt`).
 */
internal object ProfileDeleteTexts {

    /**
     * Son profil reddinin **tek** cümlesi: düğmenin altında ve başarısız silme denemesinden
     * sonra aynı satır görünür. Kısa ve gerekçeli — "silinemez" tek başına bir hata gibi
     * okunurdu, "neden" olmadan öğretici değil.
     */
    const val LAST_PROFILE_REASON = "En az bir profil gerekli."

    /**
     * **Sayarak onaylama** (ADR-0006): ne kaybedileceğini sayıyla söyler.
     *
     * Sayaçlar silmeden **önce** okunur ve metin tek yerde kurulur, çünkü veli bu cümleye
     * bakarak karar veriyor: "34 sa 12 dk kullanım, 118 geçmiş kaydı, 3 liste, 2 indirme
     * silinecek." Sessiz veri kaybı yok.
     */
    fun confirmation(
        spentLabel: String,
        historyCount: Int,
        playlistCount: Int,
        downloadCount: Int,
    ): String =
        "$spentLabel kullanım, $historyCount geçmiş kaydı, $playlistCount liste, " +
            "$downloadCount indirme silinecek. Bu işlem geri alınamaz."
}
