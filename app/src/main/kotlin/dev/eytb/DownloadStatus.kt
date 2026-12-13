/*
 * Kaynak: eytb (yeni dosya). Flow'un indirme durumu bir Room tablosu + `Flow` akışıydı;
 * bizimki `:download` defterinin tek satırından türetiliyor (`LocalLibrary.get`).
 *
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import dev.eytb.download.DownloadRecord
import dev.eytb.download.DownloadState

/**
 * Arayüzün gördüğü **indirme durumu** — `:download`ın altı hâlinin üçe indirgenmiş hâli.
 *
 * Neden ayrı bir tür: arayüz `DownloadState`'in geçiş kurallarını (`QUEUED → DOWNLOADING →
 * MUXING → READY`) bilmek zorunda değil; bir satırın *ne olduğunu* sorar. Eşleme tek yerde
 * ([of]) durursa, hâl eklendiğinde arayüz sessizce yanlış şey göstermez — derleyici uyarır.
 */
enum class DownloadStatus {

    /** Kayıt yok: hiç indirilmemiş (ya da silinmiş). */
    NONE,

    /** Kuyrukta/iniyor/muxlanıyor — henüz oynatılamaz. */
    ACTIVE,

    /** `READY` ya da `PAIRED`: diskte oynatılabilir bir dosya var. */
    READY,

    /** Son deneme düştü; yeniden denenebilir (`FAILED → QUEUED`). */
    FAILED,
    ;

    companion object {
        fun of(record: DownloadRecord?): DownloadStatus =
            when (record?.state) {
                null -> NONE
                DownloadState.READY, DownloadState.PAIRED -> READY
                DownloadState.FAILED -> FAILED
                DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.MUXING -> ACTIVE
            }
    }
}
