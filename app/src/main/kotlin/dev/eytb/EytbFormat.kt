package dev.eytb

import java.time.Instant
import java.time.ZoneId

/**
 * Süre biçimlendirmesi — arayüzde tek kaynak.
 *
 * Flow'un `utils/formatDuration`'ı kopyalanmadı (uygulama ağacına bağlı yardımcılar orada
 * `:app` için fazla geniş); buradaki iki fonksiyon aynı okunurluğu veriyor: süre rozetinde
 * `0:19`, oynatıcıda `0:19 / 0:19` ve saat varsa `1:04:33`.
 */

/** Feed rozeti: `19` → `0:19`, `3720` → `1:02:00`. Bilinmiyorsa `--:--`. */
internal fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return "--:--"
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val rest = seconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, rest)
    } else {
        "%d:%02d".format(minutes, rest)
    }
}

/** Oynatıcı: milisaniye → `0:19` / `1:04:33`. Bilinmiyorsa `0:00`. */
internal fun formatPlayerTime(positionMs: Long): String {
    val total = (positionMs / 1000L).coerceAtLeast(0L)
    return formatDuration(total).takeUnless { it == "--:--" } ?: "0:00"
}

/**
 * **Denetim kaydı saati** (ticket 18): bugünse `14:32`, başka gündeyse `3.12 14:32`.
 *
 * Neden iki biçim: velinin sorusu "bugün neyi denedi", ve tam tarih yazan bir sütun her
 * satırı aynı uzunlukta ağırlaştırıyor. Yıl hiç yazılmıyor — kayıt en fazla 100 satır
 * tutuyor, bir yıldan eski bir kayıt bu sınırda zaten yaşayamaz.
 *
 * `now` ve `zone` **çağırandan** gelir: zaman `container.now()` (güvenilen saat) ve
 * `clock.zone`tur, arayüzün kendi `Instant.now()`u değil (tek zaman çizgisi).
 */
internal fun formatAttemptTime(at: Instant, now: Instant, zone: ZoneId): String {
    val local = at.atZone(zone)
    val clock = "%02d:%02d".format(local.hour, local.minute)
    return if (local.toLocalDate() == now.atZone(zone).toLocalDate()) {
        clock
    } else {
        "%d.%02d %s".format(local.dayOfMonth, local.monthValue, clock)
    }
}
