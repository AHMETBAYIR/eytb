package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Akış türü → **üretici** yönlendirmesi (ticket 37).
 *
 * ## Neden tablo testi, neden kayıtlı gözlemle birlikte
 *
 * Yönlendirme saf bir fonksiyon: girdi `(tür, teslim biçimi)`, çıktı bir üretici adı. Ama
 * kurallar **ölçümden** geliyor, tahminden değil; bu yüzden testte iki bölüm var:
 *
 * 1. **Tablo**: dört birleşimin tamamı (canlı, DVR, OTF, progressive) ayrı ayrı kilitli.
 * 2. **Kayıtlı gözlem** (`src/test/resources/live/observed.tsv`): 2026-12-13'te gerçek
 *    YouTube yanıtlarından okunan satırlar. Test bunları **yorumlamıyor**, doğrudan
 *    `creatorFor`'a verip kaydedilen beklentiyle karşılaştırıyor. Yanıt biçimi değişirse
 *    kırılan test gerçek bir sinyaldir.
 *
 * Tabloda ölçülemeyen iki satır var ve bu **gizlenmiyor**:
 * - `POST_LIVE_DVR`: o gün hiçbir yayın "yeni bitmiş" durumda değildi (DVR penceresi birkaç
 *   saat). Kural upstream extractor'ın kendi yolundan (`PlaybackResolver` → DVR üreticisi).
 * - `OTF`: o gün incelenen videoların hepsi `PROGRESSIVE_HTTP`'ti. Kural yine upstream'den.
 *
 * ## Canlı satırının asıl kanıtı
 *
 * Kayıtlı canlı satırların teslim biçimi `DASH` — yani **eski kodun OTF/DVR üreticisine
 * gideceği** yer. Ölçüm (aynı gün, aynı akış): `&sq=0` → **HTTP 404**, canlı ucun
 * yakınındaki `sq` → 200. Bu yüzden tür, teslim biçiminden **önce** geliyor ve canlı her
 * durumda HLS'e gidiyor.
 */
class StreamRoutingTest {

    @Test
    fun `canli yayin her durumda HLS'e gider`() {
        // Teslim biçimi `DASH` gelse bile: canlıda DASH üreticileri manifest üretemiyor.
        assertAll(
            { assertEquals(Creator.HLS, StreamRouting.creatorFor(StreamNature.LIVE, Delivery.DASH)) },
            {
                assertEquals(
                    Creator.HLS,
                    StreamRouting.creatorFor(StreamNature.LIVE, Delivery.PROGRESSIVE),
                )
            },
        )
    }

    @Test
    fun `bitmis yayinin DVR kaydi DVR ureticisine gider`() {
        assertEquals(
            Creator.POST_LIVE_DVR,
            StreamRouting.creatorFor(StreamNature.POST_LIVE_DVR, Delivery.DASH),
        )
    }

    @Test
    fun `OTF bicimli video OTF ureticisine gider`() {
        assertEquals(
            Creator.OTF,
            StreamRouting.creatorFor(StreamNature.ON_DEMAND, Delivery.DASH),
        )
    }

    @Test
    fun `tek parca video progressive ureticisine gider`() {
        assertEquals(
            Creator.PROGRESSIVE,
            StreamRouting.creatorFor(StreamNature.ON_DEMAND, Delivery.PROGRESSIVE),
        )
    }

    @Test
    fun `canlida HLS yoksa oynatilamaz`() {
        // Bu bir **teknik** yokluk: çağıran `Unavailable` üretir, izin reddi değil.
        assertAll(
            { assertTrue(StreamRouting.hlsRequiredButMissing(StreamNature.LIVE, null)) },
            { assertTrue(StreamRouting.hlsRequiredButMissing(StreamNature.LIVE, "  ")) },
            { assertFalse(StreamRouting.hlsRequiredButMissing(StreamNature.LIVE, "https://x")) },
            // Canlı olmayan içerikte HLS hiç aranmıyor: DVR/OTF kendi manifestini üretiyor.
            { assertFalse(StreamRouting.hlsRequiredButMissing(StreamNature.ON_DEMAND, null)) },
        )
    }

    @Test
    fun `kayitli gozlemler kaydedildigi gibi yonlendirilir`() {
        val rows = observations()
        assertTrue(rows.size >= 4, "gözlem satırı az: ${rows.size}")

        for (row in rows) {
            assertEquals(
                row.expected,
                StreamRouting.creatorFor(row.nature, row.delivery),
                "satır: $row",
            )
        }
    }

    @Test
    fun `kayitli canli satiri DASH teslimine ragmen HLS diyor`() {
        // Ölçümün asıl iddiası: extractor canlıyı `DASH` diye işaretliyor (yani eski kod
        // DASH üreticisine giderdi) — yönlendirme türü öne alarak bunu düzeltiyor.
        val liveRows = observations().filter { it.nature == StreamNature.LIVE }
        assertTrue(liveRows.isNotEmpty(), "kayıtta canlı satırı yok")
        assertTrue(
            liveRows.all { it.delivery == Delivery.DASH && it.expected == Creator.HLS },
            "canlı satırları: $liveRows",
        )
    }

    // ------------------------------------------------------------------ kayıtlı gözlem

    private data class Observation(
        val channel: String,
        val videoId: String,
        val streamType: String,
        val nature: StreamNature,
        val delivery: Delivery,
        val expected: Creator,
    ) {
        override fun toString(): String =
            "$channel/$videoId $streamType delivery=$delivery → $expected"
    }

    /**
     * `live/observed.tsv` — biçim: `kanal \t video \t streamType \t teslim \t beklenen`.
     *
     * Dosya **kayıttır**, üretilmiş bir tablo değil: satırlar `StreamInfo`'dan okunan gerçek
     * değerlerdir (ticket 37 ölçümü). Ayrıştırma burada, çünkü fixture'ı okumak için ikinci
     * bir kütüphane eklemek gereksiz.
     */
    private fun observations(): List<Observation> {
        val text = checkNotNull(javaClass.getResourceAsStream("/live/observed.tsv")) {
            "live/observed.tsv yok"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                val parts = line.split('\t').map { it.trim() }
                check(parts.size >= 5) { "eksik satır: $line" }
                Observation(
                    channel = parts[0],
                    videoId = parts[1],
                    streamType = parts[2],
                    nature = natureOfStreamType(parts[2]),
                    delivery = Delivery.valueOf(parts[3]),
                    expected = Creator.valueOf(parts[4]),
                )
            }
            .toList()
    }

    /** Extractor'ın `StreamType` adı → ürünün türü (fixture metinle saklandığı için burada). */
    private fun natureOfStreamType(name: String): StreamNature = when (name) {
        "LIVE_STREAM", "AUDIO_LIVE_STREAM" -> StreamNature.LIVE
        "POST_LIVE_STREAM", "POST_LIVE_AUDIO_STREAM" -> StreamNature.POST_LIVE_DVR
        else -> StreamNature.ON_DEMAND
    }
}
