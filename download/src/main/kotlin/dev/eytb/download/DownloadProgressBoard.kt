package dev.eytb.download

import dev.eytb.policy.VideoId
import java.util.concurrent.ConcurrentHashMap

/**
 * **Canlı** indirme ilerlemesi — süreç ömürlü, diske yazılmaz.
 *
 * ## Neden defter (.kitap.tsv) yeterli değil
 *
 * Defter *durumu* tutuyor (`QUEUED → DOWNLOADING → READY`, ADR-0010: mux yok), *ilerlemeyi* değil:
 * her 100 ms'de bir TSV dosyasının tamamını yeniden yazmak, indirme sayısı ne olursa olsun
 * gereksiz yazma ve yarım yazma riski demekti. Bu yüzden ilerleme, tıpkı bildirimin
 * gösterdiği sayı gibi, **bellekte** durur: kanalı `DownloadService` besler
 * (`postProgress`), arayüz okur (satırdaki `%42` ve "kalan MB").
 *
 * ## Fail-closed tarafı bilinçli
 *
 * Burada kayıt **yoksa** arayüz "%0" uydurmaz; "canlı ilerleme yok" der (satır `Sırada`
 * yazar). Süreç öldüğünde tahta boşalır — ve gerçekten de o indirme sürmüyordur.
 * İlerleme uydurmak, "iniyor" görünen ama hiç ilerlemeyen bir satır üretirdi.
 *
 * ## Neden `ConcurrentHashMap`
 *
 * Yazan: servisin işçi thread'i (ve `Handler` üzerinden ana thread). Okuyan: arayüz,
 * `Dispatchers.IO` üzerinde. Kilit yerine eşzamanlı map: tek tek satırlar, çakışma yok.
 */
class DownloadProgressBoard {

    private val byVideo = ConcurrentHashMap<String, DownloadProgress>()

    /** Son rapor edilen ilerleme; hiç rapor yoksa `null`. */
    fun get(videoId: VideoId): DownloadProgress? = byVideo[videoId.value]

    fun update(
        videoId: VideoId,
        progress: DownloadProgress,
    ) {
        byVideo[videoId.value] = progress
    }

    /**
     * Kayıt bittiğinde (başarı ya da hata) ilerleme **düşer**: kalan bayt sayısı artık
     * `bytesTotal` değil, dosyanın kendi boyutudur (`DownloadRecord.bytes`). İki sayıyı aynı
     * anda tutmak, satırın "İndirildi · %73" gibi çelişkili bir şey yazmasına yol açardı.
     */
    fun clear(videoId: VideoId) {
        byVideo.remove(videoId.value)
    }

    fun clearAll() {
        byVideo.clear()
    }

    /** Test/teşhis: tahtada kaç canlı satır var. */
    val size: Int get() = byVideo.size
}
