package dev.eytb.index.backfill

import dev.eytb.gate.UploadsCursor
import dev.eytb.policy.ChannelId

/**
 * Bir kanalın indeksleme durumu — **depolamadan bağımsız**.
 *
 * `stored` değerleri `channel.index_state` sütununa yazılan metinlerdir. Adlar rapor
 * §5.1'deki makineyle birebir aynı (`pending` → İLK_SAYFA, `indexing` → DOLDURULUYOR,
 * `ready` → HAZIR, `error` → HATA); iki ayrı sözlük üretmiyoruz.
 *
 * Bu tip Room'a bağlı değil: kurallar JVM'de, emülatörsüz test edilir.
 */
enum class BackfillState(val stored: String) {
    /** Kanal eklendi, ilk istek henüz atılmadı. */
    PENDING("pending"),

    /** Doldurma sürüyor: kısmi sonuç aramada görünür. */
    INDEXING("indexing"),

    /** Hedef derinliğe ulaşıldı veya liste tükendi. **Tek "hazır" durumu.** */
    READY("ready"),

    /** [BackfillRules.MAX_FAILED_ATTEMPTS] deneme üst üste başarısız. */
    FAILED("error"),

    /** **kanal allowlist**'ten çıkarıldı: satırlar silindi, satır tombstone. */
    REMOVED("removed"),
    ;

    companion object {
        /**
         * Bilinmeyen metin → `null`. Çağıran taraf `null`'ı `PENDING` gibi ele almalı:
         * bilinmeyen durum asla "hazır" değildir.
         */
        fun fromStored(value: String?): BackfillState? = entries.firstOrNull { it.stored == value }
    }
}

/** Doldurma mı, tazeleme mi? İkisinin durdurma kuralı farklı (bkz. [BackfillRules]). */
enum class BackfillMode {
    /** İlk/eksik doldurma: bilinen satırlar atlanır, hedefe ya da listenin sonuna kadar yürünür. */
    FILL,

    /** Tazeleme: kanal zaten hazır; **ilk bilinen `videoId`'de durulur**. */
    REFRESH,
}

/**
 * Kalıcı devam imleci: opak kaynak imleci + yazıldığı an.
 *
 * `storedAt` şart: continuation token'ları süresi dolar. [BackfillRules.CURSOR_MAX_AGE_SECONDS]
 * saatten eski imleç kullanılmaz, baştan yürünür (idempotent yazma sayesinde güvenli).
 */
data class ResumeCursor(
    val cursor: UploadsCursor,
    val storedAt: Long,
)

/** Bir kanalın kalıcı indeksleme ilerlemesi (saf kopya). */
data class BackfillProgress(
    val channel: ChannelId,
    /** Plan: kaç video hedefliyoruz. [BackfillRules.depth] ile sınırlanır. */
    val target: Int = BackfillRules.DEFAULT_DEPTH,
    val state: BackfillState = BackfillState.PENDING,
    /** Gerçekten yazılmış satır sayısı — "kanalın toplam video sayısı" **değil**. */
    val indexedCount: Int = 0,
    val cursor: ResumeCursor? = null,
    val startedAt: Long? = null,
    val lastRefreshAt: Long? = null,
    val lastSuccessAt: Long? = null,
    /** Üst üste başarısız deneme sayısı. */
    val failedAttempts: Int = 0,
    val error: String? = null,
) {
    /** Kayıtlı durumdan türeyen mod. Sürdürme kararı için kullanılır. */
    val mode: BackfillMode
        get() = if (state == BackfillState.READY) BackfillMode.REFRESH else BackfillMode.FILL
}
