package dev.eytb

import dev.eytb.policy.DenyReason
import dev.eytb.policy.Window

/**
 * `DenyReason` → kullanıcıya söylenecek **tek** cümle. Tek kaynak burasıdır: oynatıcı
 * banner'ı, kilit ekranı ve feed'in boş durumu aynı metni kullanır
 * (`docs/design/v1-screens.md` §4 tablosu).
 *
 * Kurallar:
 *
 * - Hiçbiri "hata" demez ve teknik ayrıntı taşımaz (o logcat'e gider).
 * - Her biri **ne oldu** + **ne zaman devam eder** söyler.
 * - Gerekçesiz ret yok: metin tabloda yoksa `UNDECIDABLE` cümlesi çıkar, boş ekran çıkmaz.
 */
internal fun refusalText(reason: DenyReason, window: Window? = null): String = when (reason) {
    DenyReason.BUDGET_EXHAUSTED ->
        "Bugünlük süre bitti. " +
            (window?.let { "Yarın ${it.start}'de yine izleyebilirsin." } ?: "Yarın yine izleyebilirsin.")

    // Ticket 24: ret **hangi sınıra** takıldığını söyler. Toplam süre bitmediği hâlde
    // oynatma durduğunda "süre bitti" demek yanlış olurdu; "bu kanal için" doğrusu.
    DenyReason.CHANNEL_BUDGET ->
        "Bu kanal için günlük süren doldu. " +
            (window?.let { "Yarın ${it.start}'de yine izleyebilirsin." } ?: "Yarın yine izleyebilirsin.")

    DenyReason.OUTSIDE_SCHEDULE ->
        "Şimdi izleme saati değil. " +
            (window?.let { "Saat ${it.start}'de açılır." } ?: "Sonra yine dene.")

    DenyReason.CHANNEL_NOT_ALLOWED -> "Bu video izinli kanallarda yok."

    DenyReason.NO_BUDGET_CONFIGURED, DenyReason.NO_SCHEDULE_CONFIGURED ->
        "Kurulum tamamlanmamış. Bir ebeveynin ayarları açması gerekiyor."

    DenyReason.UNDECIDABLE -> "Şu an karar veremedim. Birazdan tekrar dene."
}
