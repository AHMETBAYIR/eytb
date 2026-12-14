package dev.eytb.gate

import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Sessiz reklam detektörü** (ticket 25) — süre iddiasının saf testi.
 *
 * Reklam bizim yolumuzda oynatıcıya enjekte edilemiyor; akışa karışırsa tek iz **süredir**.
 * Bu sınıf iddianın iki yönünü de kilitliyor: uzun akış (reklam) ve kısa akış (kesik indirme).
 *
 * Ayrıca iki **sessiz başarısızlık** modunu açıkça test ediyor, çünkü ikisi de "yeşil görünen
 * ama hiçbir şey kanıtlamayan" testlerin klasik yoludur:
 *
 * 1. **Bilinmeyen süre** iddia kurmaz (`UNKNOWN`) — uydurma kırmızı yok, ama canary bunu
 *    raporlar. Burada kırmızı olsaydı, "Me at the zoo" gibi süresini bildirmeyen tek bir
 *    akış yüzünden canary yalancı olurdu.
 * 2. **Toleransı büyütmek** gerçek bir reklamı **saklar**: 30 saniyelik pre-roll, 60 saniyelik
 *    bir toleransla `MATCH` görünür. Bu yüzden tolerans sabit ve dar ([StreamDurations.TOLERANCE_MS]);
 *    son test bu riski ispatla gösteriyor, yorumla değil.
 */
class StreamDurationsTest {

    /** 10 dakikalık video — tohum sayı. */
    private val videoMs = 600_000L

    @Test
    fun `reklam eklenmis akis uzun cikar ve kirmizi olur`() {
        // 15 saniyelik pre-roll: 10:00 → 10:15.
        val actual = videoMs + 15_000

        assertAll(
            { assertEquals(StreamDurations.Verdict.LONGER, StreamDurations.verdict(videoMs, actual)) },
            {
                val problems = StreamDurations.problems("video akışı", videoMs, actual)
                assertEquals(1, problems.size)
                assertTrue(problems.single().contains("uzun"), problems.toString())
                assertTrue(problems.single().contains("reklam"), problems.toString())
            },
            { assertThrows(IllegalStateException::class.java) { StreamDurations.requireMatch("video", videoMs, actual) } },
        )
    }

    @Test
    fun `indirilen iz kaynak akisin suresiyle uyusur`() {
        // ADR-0010: indirme bir **iz demeti**, mux yok. İddia yine aynı (ve bu yüzden aynı
        // yardımcı): dosyanın süresi kaynak akışın süresi. 6 saniyelik bumper reklam bile
        // toleransın üç katı — reklam dikilmiş akış indirmede de kırmızı olur.
        val downMs = 300_000L
        val sourceMs = 306_000L

        assertAll(
            { assertEquals(StreamDurations.Verdict.LONGER, StreamDurations.verdict(downMs, sourceMs)) },
            { assertEquals(StreamDurations.Verdict.MATCH, StreamDurations.verdict(downMs, downMs + 40)) },
            {
                assertThrows(IllegalStateException::class.java) {
                    StreamDurations.requireMatch("indirilen parça", downMs, sourceMs)
                }
            },
        )
    }

    @Test
    fun `kesik indirme kisa cikar ve kirmizi olur`() {
        val actual = videoMs - 30_000

        assertAll(
            { assertEquals(StreamDurations.Verdict.SHORTER, StreamDurations.verdict(videoMs, actual)) },
            {
                val problems = StreamDurations.problems("indirilen parça", videoMs, actual)
                assertEquals(1, problems.size)
                assertTrue(problems.single().contains("kısa"), problems.toString())
            },
        )
    }

    @Test
    fun `saniye kirpmasi tolerans icinde kalir`() {
        // `VideoStreams.durationSeconds` tam saniyeye kırpılıyor: 596.8 s → 596 s. Bu normal.
        assertAll(
            { assertEquals(StreamDurations.Verdict.MATCH, StreamDurations.verdict(videoMs, videoMs + 999)) },
            { assertEquals(StreamDurations.Verdict.MATCH, StreamDurations.verdict(videoMs, videoMs - 999)) },
            { assertEquals(StreamDurations.Verdict.MATCH, StreamDurations.verdict(videoMs, videoMs)) },
        )
    }

    @Test
    fun `tolerans siniri dahil disi haric`() {
        val tolerance = StreamDurations.TOLERANCE_MS

        assertAll(
            { assertEquals(StreamDurations.Verdict.MATCH, StreamDurations.verdict(videoMs, videoMs + tolerance)) },
            {
                assertEquals(
                    StreamDurations.Verdict.LONGER,
                    StreamDurations.verdict(videoMs, videoMs + tolerance + 1),
                )
            },
            { assertEquals(StreamDurations.Verdict.MATCH, StreamDurations.verdict(videoMs, videoMs - tolerance)) },
        )
    }

    @Test
    fun `bilinmeyen sure iddia kurmaz`() {
        assertAll(
            { assertEquals(StreamDurations.Verdict.UNKNOWN, StreamDurations.verdict(videoMs, null)) },
            { assertEquals(StreamDurations.Verdict.UNKNOWN, StreamDurations.verdict(null, videoMs)) },
            { assertEquals(StreamDurations.Verdict.UNKNOWN, StreamDurations.verdict(null, null)) },
            { assertEquals(emptyList<String>(), StreamDurations.problems("ses", videoMs, null)) },
            { assertDoesNotThrow { StreamDurations.requireMatch("ses", videoMs, null) } },
            { assertEquals("ses=unknown/unknown", StreamDurations.describe("ses", videoMs, null)) },
        )
    }

    @Test
    fun `sifir ya da negatif sure iddia kurmaz`() {
        // 0 süre "bilinmiyor" demektir (extractor bilinmeyen süreyi 0/-1 ile bildirir).
        assertAll(
            { assertEquals(StreamDurations.Verdict.UNKNOWN, StreamDurations.verdict(0, videoMs)) },
            { assertEquals(StreamDurations.Verdict.UNKNOWN, StreamDurations.verdict(videoMs, 0)) },
            { assertEquals(StreamDurations.Verdict.UNKNOWN, StreamDurations.verdict(videoMs, -1)) },
        )
    }

    @Test
    fun `acik tolerans vermek reklami saklar`() {
        // Bu bir uyarı testi: toleransı büyütmek "kırmızıyı susturmanın" yoludur ve reklamı
        // tam olarak sakladığı yerdir. Varsayılan toleransla aynı girdi kırmızıyken, 60 s
        // toleransla `MATCH` görünüyor.
        val adMs = 30_000

        assertAll(
            { assertEquals(StreamDurations.Verdict.LONGER, StreamDurations.verdict(videoMs, videoMs + adMs)) },
            {
                assertEquals(
                    StreamDurations.Verdict.MATCH,
                    StreamDurations.verdict(videoMs, videoMs + adMs, toleranceMs = 60_000),
                )
            },
            { assertFalse(StreamDurations.problems("video", videoMs, videoMs + adMs).isEmpty()) },
        )
    }

    @Test
    fun `kanit satiri akisin suresini ve karari tasir`() {
        assertAll(
            { assertEquals("audio=600000ms/match", StreamDurations.describe("audio", videoMs, videoMs)) },
            { assertEquals("audio=615000ms/longer", StreamDurations.describe("audio", videoMs, videoMs + 15_000)) },
        )
    }
}
