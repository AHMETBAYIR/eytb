package dev.eytb.playback

/**
 * **Açılış ve seek tampon siyaseti** (2026-12-17) — Media3 `DefaultLoadControl` varsayılanları
 * (min 50 sn · max 50 sn · oynatma için 1 000 ms · yeniden tamponlama sonrası 2 000 ms)
 * açılışta ve özellikle **seek sonrası** uzun bekleme üretiyordu.
 *
 * Ürün sahibi: "video oynatılmak için kodek beklenmesin; basar basmaz açılsın, çubukla
 * atlayınca hemen atlansın". Ölçüm (2026-12-16, JVM): gecikmenin büyük kısmı kaynak
 * çözümleme (1,4–5,3 sn) + adres ısınması; tampon eşikleri de seek'i yavaşlatıyordu.
 *
 * - Oynatma eşiği **500 ms** (eski 1 000): ilk kare/kare yığını daha çabuk başlar.
 * - Yeniden tamponlama eşiği **1 000 ms** (eski 2 000): seek sonrası "tekrar doldur" beklemesi
 *   yarıya iner.
 * - `prioritizeTimeOverSizeThresholds = true`: kısa süreli düşük bant genişliğinde "boyut
 *   doldu" diye takılmak yerine **süre** hedefi önceliklenir (takılmayı azaltır).
 * - Min tampon 15 sn (eski 50): bellek/veri tüketimi düşer, takılma riskini oynatma eşiği
 *   (zaten 500 ms) açısından değiştirmez; max 50 sn aynı.
 *
 * Saf sabitler — JVM'de test edilir ([PlaybackBufferPolicyTest]); `PlaybackService` bunları
 * `ExoPlayer.Builder.setLoadControl` + `setSeekParameters(SeekParameters.CLOSEST_SYNC)` ile uygular.
 */
internal object PlaybackBufferPolicy {
    const val MIN_BUFFER_MS: Int = 15_000
    const val MAX_BUFFER_MS: Int = 50_000
    const val BUFFER_FOR_PLAYBACK_MS: Int = 500
    const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS: Int = 1_000
    const val PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS: Boolean = true
}
