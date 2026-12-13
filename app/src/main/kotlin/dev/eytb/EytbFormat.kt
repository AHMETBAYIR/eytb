package dev.eytb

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
