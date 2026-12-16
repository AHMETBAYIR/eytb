package dev.eytb.ui.flow.ui.components.videoplayer.settings

import androidx.media3.common.C
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * **Dublaj** ayarlar sayfasının etiketleri (2026-12-16). Media3 `Tracks`'ten gelen dil
 * (`Format.language`, DASH `lang`) ve tür (`Format.roleFlags`, DASH `Role`) Türkçe satıra
 * çevrilir: "Türkçe" + "Dublaj", "İngilizce" + "Orijinal". Saf çekirdek (`audioTrackOption`)
 * test edilir; `Format` kurulumu JVM'de `android.text` stub'ına takılıyor.
 */
class AudioTrackLabelsTest {

    @Test
    fun `dil kodu ve rol turkce etikete doner`() {
        val dub = audioTrackOption(language = "tr", roleFlags = C.ROLE_FLAG_DUB, formatLabel = null, index = 0)
        assertEquals("Türkçe", dub.label)
        assertEquals("tr", dub.language)
        assertEquals("Dublaj", dub.kindLabel)

        val orig = audioTrackOption(language = "en", roleFlags = C.ROLE_FLAG_MAIN, formatLabel = null, index = 1)
        assertEquals("İngilizce", orig.label)
        assertEquals("Orijinal", orig.kindLabel)
    }

    @Test
    fun `betimleme ve alternatif turleri ayri etiketlenir`() {
        assertEquals(
            "Betimleme",
            audioTrackOption("en", C.ROLE_FLAG_DESCRIBES_VIDEO, null, 0).kindLabel,
        )
        assertEquals(
            "Alternatif",
            audioTrackOption("en", C.ROLE_FLAG_ALTERNATE, null, 0).kindLabel,
        )
        assertNull(audioTrackOption("en", 0, null, 0).kindLabel)
    }

    @Test
    fun `dil yoksa format etiketi - o da yoksa ses parcasi N`() {
        val labelled = audioTrackOption(null, 0, "Ozel Parca", 0)
        assertEquals("Ozel Parca", labelled.label)
        assertNull(labelled.kindLabel)

        val unknown = audioTrackOption("und", 0, null, 2)
        assertEquals("Ses Parçası 3", unknown.label)
        assertNull(unknown.kindLabel)
        assertEquals("", unknown.language)

        val bogus = audioTrackOption("xx-YY", 0, null, 1)
        assertEquals("Ses Parçası 2", bogus.label, "bilinmeyen dil kodu etikete basılmamalı")
    }

    @Test
    fun `betik alt etiketi dil adina eklenir - iki cince dublaj ayrisir`() {
        assertEquals("Çince (Basitleştirilmiş)", audioTrackOption("zh-Hans", C.ROLE_FLAG_DUB, null, 0).label)
        assertEquals("Çince (Geleneksel)", audioTrackOption("zh-Hant", C.ROLE_FLAG_DUB, null, 1).label)
    }
}
