package dev.eytb.ui.flow.ui.components.videoplayer.settings

import dev.eytb.gate.VideoOption
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Oynatıcı ayarlarının **veri kuralları** — Android'siz test edilebilen kısım.
 *
 * İki kullanıcı şikâyeti burada pinleniyor:
 * 1. "Kalite kısmında sadece 720p var" — menü artık `Tracks`'ten değil, kaynağın sunduğu
 *    seçenek listesinden çiziliyor: satır sayısı seçenek sayısıdır.
 * 2. "Altyazı satırı var ama altyazı yok" — tek kural (`showsSubtitleControls`) hem CC
 *    hapını hem "Açıklamalı Altyazılar" bölümünü gizliyor.
 */
class PlayerSettingsStateTest {

    private val options = listOf(
        VideoOption(id = "video-302", height = 720, codec = "vp9", bitrate = 2_327_226),
        VideoOption(id = "video-244", height = 480, codec = "vp9", bitrate = 755_190),
        VideoOption(id = "video-243", height = 360, codec = "vp9", bitrate = 459_986),
        VideoOption(id = "video-278", height = 144, codec = "vp9", bitrate = 97_515),
    )

    @Test
    fun `secenekler menu satirlarina donusur ve sira korunur`() {
        val rows = PlayerSettingsState.qualityRowsOf(options)

        // Şikâyetin tam tersi: 4 seçenek → 4 satır. Sıra kaynağınki (yükseklik azalan).
        assertEquals(4, rows.size)
        assertEquals(listOf(720, 480, 360, 144), rows.map { it.height })
        assertEquals(listOf("720p", "480p", "360p", "144p"), rows.map { it.label })
    }

    @Test
    fun `her satir secilebilir bir kimlik tasir`() {
        val rows = PlayerSettingsState.qualityRowsOf(options)

        // `streamKey` = `VideoOption.id`: `ACTION_PREPARE` bu kimliği taşıyor. `null` olsaydı
        // satır çizilir ama dokunulunca hiçbir şey olmazdı ("menü var, seçim yok").
        assertEquals(options.map { it.id }, rows.mapNotNull { it.streamKey })
        assertTrue(rows.all { it.streamKey != null })
    }

    @Test
    fun `kodek gizlenir ama veri olarak kalir`() {
        val rows = PlayerSettingsState.qualityRowsOf(options)

        // Kodek tercihi arka planda (AV1 → VP9 → H.264); kullanıcıya yükseklik gösterilir.
        assertFalse(rows.any { it.label.contains("vp9", ignoreCase = true) }) // yükseklikler benzersiz
        assertEquals(options.map { it.codec }, rows.map { it.codecKey })
    }

    @Test
    fun `ayni yukseklikte iki satir varsa vp9 av01 kodekle ayrilir`() {
        val mixed = listOf(
            VideoOption(id = "video-300", height = 720, codec = "avc1", bitrate = 2_781_517),
            VideoOption(id = "video-93", height = 360, codec = "avc1", bitrate = 729_005),
            VideoOption(id = "video-243", height = 360, codec = "vp9", bitrate = 459_986),
            VideoOption(id = "video-247", height = 360, codec = "av01", bitrate = 400_000),
        )
        val rows = PlayerSettingsState.qualityRowsOf(mixed)

        assertEquals(listOf("720p", "360p", "360p VP9", "360p AV1"), rows.map { it.label })
        assertEquals(listOf("avc1", "avc1", "vp9", "av01"), rows.map { it.codecKey })
    }

    @Test
    fun `ayni yukseklik ve ayni kodek ailesinde fps farkliysa etikete fps eklenir`() {
        val rows = PlayerSettingsState.qualityRowsOf(
            listOf(
                VideoOption(id = "video-247", height = 720, codec = "vp9", bitrate = 1_500_000, fps = 30),
                VideoOption(id = "video-248", height = 720, codec = "vp09.00.40.08", bitrate = 2_000_000, fps = 60),
            ),
        )
        assertEquals(listOf("720p VP9 30fps", "720p VP9 60fps"), rows.map { it.label })
    }

    @Test
    fun `fps esit ya da bilinmiyorsa eski etiket korunur`() {
        val equal = PlayerSettingsState.qualityRowsOf(
            listOf(
                VideoOption(id = "video-1", height = 720, codec = "vp9", bitrate = 1, fps = 60),
                VideoOption(id = "video-2", height = 720, codec = "vp9", bitrate = 2, fps = 60),
            ),
        )
        assertEquals(listOf("720p VP9", "720p VP9"), equal.map { it.label })

        val unknown = PlayerSettingsState.qualityRowsOf(
            listOf(
                VideoOption(id = "video-3", height = 720, codec = "vp9", bitrate = 1, fps = 0),
                VideoOption(id = "video-4", height = 720, codec = "vp9", bitrate = 2, fps = 60),
            ),
        )
        assertEquals(listOf("720p VP9", "720p VP9"), unknown.map { it.label })
    }

    @Test
    fun `ayni yukseklikte av01 fps farki da etikete yazilir`() {
        val rows = PlayerSettingsState.qualityRowsOf(
            listOf(
                VideoOption(id = "video-399", height = 1080, codec = "av01.0.08M.08", bitrate = 3_000_000, fps = 30),
                VideoOption(id = "video-400", height = 1080, codec = "av01", bitrate = 4_000_000, fps = 60),
            ),
        )
        assertEquals(listOf("1080p AV1 30fps", "1080p AV1 60fps"), rows.map { it.label })
    }

    @Test
    fun `fps alani olmayan eski seceneklerin etiketi degismez`() {
        val rows = PlayerSettingsState.qualityRowsOf(
            listOf(VideoOption(id = "video-302", height = 720, codec = "vp9", bitrate = 2_000_000)),
        )
        assertEquals(listOf("720p"), rows.map { it.label })
        assertEquals(0, VideoOption(id = "x", height = 1, codec = "", bitrate = 0).fps)
    }

    @Test
    fun `kalite rozeti secili secenegin yuksekligini kullanir - tracks 360ta kalmissa bile`() {
        // 2026-12-17 cihaz/UI şikâyeti: "kalite göstergesi sürekli 360p gösteriyor".
        // `Tracks` geç/eksik güncellendiğinde (ör. eski hızlı kare 360p) seçili seçenek
        // 720p ise rozet 720p (HD) göstermeli.
        assertEquals(
            720,
            PlayerSettingsState.effectiveQualityHeight(
                videoOptions = options,
                selectedVideoOption = "video-302",
                playingHeight = 360,
            ),
        )
        // Seçenek eşleşmiyorsa (hızlı gizli seçim / Tracks-only kaynak) Tracks yüksekliği yedek.
        assertEquals(
            360,
            PlayerSettingsState.effectiveQualityHeight(
                videoOptions = options,
                selectedVideoOption = VideoOption.FAST_START_ID,
                playingHeight = 360,
            ),
        )
        // Otomatik satırı (height 0) seçiliyse Tracks'in bildirdiği gerçek yükseklik kullanılır.
        assertEquals(
            480,
            PlayerSettingsState.effectiveQualityHeight(
                videoOptions = listOf(VideoOption(id = VideoOption.AUTO_ID, height = 0, codec = "", bitrate = 0)),
                selectedVideoOption = VideoOption.AUTO_ID,
                playingHeight = 480,
            ),
        )
        assertEquals(0, PlayerSettingsState.effectiveQualityHeight(emptyList(), null, 0))
    }

    @Test
    fun `secenek listesi bossa menu bos`() {
        // Kaynak liste sunmuyorsa satır uydurulmaz: `PlayerSettingsState.from` bu durumda
        // `Tracks`'teki tek ize düşüyor (tek izli eski davranış), seçilemez satır üretmiyor.
        assertEquals(emptyList<QualityOption>(), PlayerSettingsState.qualityRowsOf(emptyList()))
    }

    @Test
    fun `altyazi izi yoksa hem cc hapi hem satir gizlenir`() {
        val state = PlayerSettingsState(availableSubtitles = emptyList())

        assertFalse(state.showsSubtitleControls) { "altyazı yok ama satır/düğme görünür" }
    }

    @Test
    fun `altyazi izi varsa satir gorunur`() {
        val state =
            PlayerSettingsState(
                availableSubtitles = listOf(SubtitleOption(label = "English", language = "en", index = 0)),
            )

        assertTrue(state.showsSubtitleControls)
        // Seçim yoksa "Kapalı": varsayılan davranış altyazıyı kendiliğinden açmaz.
        assertNull(state.selectedSubtitleIndex)
    }
}
