package dev.eytb

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll

/**
 * İndirme popup'ının **tazelenme anahtarı** (ticket 48) — JVM'de, emülatörsüz.
 *
 * Kural: liste iki şeye bağlı — ebeveynin kalite tavanı ([AppContainer.streamHeightCap]) ve
 * allowlist revizyonu ([AppContainer.revision]). Popup bu anahtarı `produceState`'e veriyor
 * (`MediaDownloadPrompt`), yani anahtar değişince liste **yeniden çözülür**.
 *
 * Burada ölçülen şey anahtarın kendisi; listenin *içeriğinin* tavanla daraldığı
 * `:data-extractor/TrackSelectorTest` içinde (`tavan 720p iken 1080p ve uzeri listelenmez`).
 * İkisi birlikte tam iddiayı kuruyor: **anahtar değişir** + **liste değişir**.
 *
 * Neden ayrı tip: Compose'a ve `AppContainer`'a (Android `Context`) bağlı olmadan
 * test edilebilsin. `DownloadOptionsKey` saf veri.
 */
class DownloadOptionsKeyTest {

    @Test
    fun `tavan degisince liste tazelenir`() {
        // Veri tasarrufu açıldı: tavan 720p → 480p. Anahtar değişmezse popup elindeki
        // 720p satırını göstermeye devam ederdi — tıklanabilir, ama artık listelenmemesi
        // gereken bir satır.
        val once = DownloadOptionsKey.of(heightCap = 720, allowlistRevision = 7)
        val sonra = DownloadOptionsKey.of(heightCap = 480, allowlistRevision = 7)

        assertNotEquals(once, sonra, "tavan değişti, anahtar aynı kaldı: liste tazelenmez")
        assertNotEquals(once.heightCap, sonra.heightCap)
    }

    @Test
    fun `allowlist revizyonu da listeyi tazeler`() {
        // Kanal allowlist'ten çıkarıldığında seçenek listesi boşalmalı; revizyon anahtarın
        // parçası olmazsa popup, artık kapının reddettiği satırları göstermeye devam ederdi.
        assertNotEquals(
            DownloadOptionsKey.of(heightCap = 720, allowlistRevision = 3),
            DownloadOptionsKey.of(heightCap = 720, allowlistRevision = 4),
        )
    }

    @Test
    fun `hicbir sey degismediyse anahtar ayni kalir ve gereksiz cozumleme yok`() {
        // Tazelik pahalı (extraction: 1.6–1.9 s ölçüldü). Değişmeyen bir durumda anahtar
        // eşit olmalı, yoksa her yeniden hesaplamada ağ turu atılırdı.
        val ilk = DownloadOptionsKey.of(heightCap = 720, allowlistRevision = 7)
        val sonraki = DownloadOptionsKey.of(heightCap = 720, allowlistRevision = 7)

        assertEquals(ilk, sonraki)
        assertEquals(ilk.hashCode(), sonraki.hashCode(), "eşit anahtar, eşit hashCode")
        assertAll(
            { assertEquals(720, ilk.heightCap) },
            { assertEquals(7, ilk.allowlistRevision) },
        )
    }
}
