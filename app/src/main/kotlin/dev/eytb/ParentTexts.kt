package dev.eytb

/**
 * **Veli ekranı** metinleri (ticket 42) — tek kaynak. Karar `:policy`'de, metin burada
 * (`ProfileDeleteTexts.kt` ile aynı desen): iki ekran aynı olguyu iki farklı cümleyle
 * anlatamaz, çünkü metin iki yerde yazılsaydı biri kaçınılmaz olarak kayardı.
 */
internal object ParentTexts {

    /**
     * Günlük bütçenin **nasıl** sayıldığı: `SessionAccountant.SessionState.counting`
     * ölçüldü — `foreground || audioPlaying`. Yani **duraklatmak bütçeyi durdurmuyor**,
     * feed'de gezinmek de günlük bütçeden düşüyor (kanal hanesine yazılmıyor).
     *
     * Bu **doğru karar** (aksi halde videoyu duraklatıp uygulamada kalmak bedava olurdu)
     * ama **sürpriz olmamalı**: veli "40 dakika harcandı" rakamını gördüğünde nedenini
     * anlayabilmeli. Metin bütçe alanının hemen altında, ikincil renkte, tek satır.
     */
    const val BUDGET_COUNTING =
        "Uygulama açıkken geçen süre sayılır — duraklatmak süreyi durdurmaz."
}
