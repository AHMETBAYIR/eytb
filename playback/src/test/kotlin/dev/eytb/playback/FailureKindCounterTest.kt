package dev.eytb.playback

import java.lang.reflect.ParameterizedType
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Map as JMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ticket 77 — yerel arıza sayacı.
 *
 * Dört iddia: sayaç **kimlik taşımıyor**, pencere **kayıyor** (takvim haftası değil),
 * aynı arıza **tek tek** artıyor ve depo **sınırsız büyümüyor**.
 *
 * Adlar Türkçe: kanıt cümlesi test adının kendisi olsun (`AGENTS.md` → "commit mesajı
 * ölçülen şeyi yazar").
 */
class FailureKindCounterTest {

    private val t0: Instant = Instant.parse("2026-01-05T10:00:00Z")

    private fun Instant.plusDays(days: Long): Instant = plus(days, ChronoUnit.DAYS)

    @Test
    fun `failure kind sayaci kimlik tasimaz`() {
        // 1. Sayaç yüzeyi **yalnız** üç enum anahtarı taşıyor: `weekly()` dönüşü
        //    `Map<FailureKind, Integer>`. Java yansımasıyla okunuyor, kotlin-reflect yok.
        val weekly = FailureKindCounter::class.java.methods.first { it.name == "weekly" }
        assertEquals(JMap::class.java, weekly.returnType)
        val args = (weekly.genericReturnType as ParameterizedType).actualTypeArguments
        assertEquals(FailureKind::class.java, args[0])
        assertEquals(Integer::class.java, args[1])

        // 2. `record` imzası: (FailureKind, Instant). Üçüncü bir "kim" parametresi yok —
        //    video/kanal/metin eklemek isteyen derleyiciye çarpar.
        val record = FailureKindCounter::class.java.methods.first { it.name == "record" }
        assertEquals(
            listOf(FailureKind::class.java, Instant::class.java),
            record.parameterTypes.toList(),
        )

        // 3. Türün **kendisi** de kimlik taşımıyor: üç değer, hiç örnek alanı yok.
        assertEquals(3, FailureKind.entries.size)
        assertEquals(
            listOf("NO_NETWORK", "STREAM_UNRESOLVED", "CODEC_UNSUPPORTED"),
            FailureKind.entries.map { it.name },
        )
        val instanceFields = FailureKind::class.java.declaredFields
            .filter { !it.isEnumConstant && !it.isSynthetic }
        assertTrue(instanceFields.isEmpty(), "tür alan taşıyor: $instanceFields")
    }

    @Test
    fun `sayac haftalik pencereyle sifirlanir`() {
        val counter = FailureKindCounter()
        // Sekiz gün önce tek bir kodek arızası: pencerenin **dışında**, sayılmaz.
        counter.record(FailureKind.CODEC_UNSUPPORTED, t0.minus(8, ChronoUnit.DAYS))
        assertTrue(counter.weekly(t0).isEmpty(), "8 gün önceki arıza sayıldı")

        // Tam 7 gün önce (bugün dahil 7 gün → epochDay-6 en eski): sayılır.
        counter.record(FailureKind.NO_NETWORK, t0.minus(6, ChronoUnit.DAYS))
        assertEquals(mapOf(FailureKind.NO_NETWORK to 1), counter.weekly(t0))

        // Pencere **kayıyor**: bir gün sonra aynı kayıt artık pencerenin dışında.
        assertTrue(counter.weekly(t0.plusDays(1)).isEmpty(), "pencere kaymadı")

        // Takvim haftası değil: pazartesi sıfırlaması olsaydı bu satır 1 verirdi.
        assertEquals(
            mapOf(FailureKind.CODEC_UNSUPPORTED to 1),
            FailureKindCounter().apply {
                record(FailureKind.CODEC_UNSUPPORTED, t0)
            }.weekly(t0.plusDays(6)),
        )
    }

    @Test
    fun `ayni hata sayaci tek tek artirir`() {
        val counter = FailureKindCounter()
        repeat(3) { counter.record(FailureKind.STREAM_UNRESOLVED, t0.plus(it.toLong(), ChronoUnit.HOURS)) }
        counter.record(FailureKind.NO_NETWORK, t0.plusDays(2))

        val weekly = counter.weekly(t0.plusDays(2))
        assertEquals(3, weekly[FailureKind.STREAM_UNRESOLVED])
        assertEquals(1, weekly[FailureKind.NO_NETWORK])
        // Bir kez bile olmayan tür haritada **yok** (ekran satırı çizilmez).
        assertTrue(FailureKind.CODEC_UNSUPPORTED !in weekly)
    }

    @Test
    fun `sayac sinirsiz buyumez`() {
        val counter = FailureKindCounter()
        // 90 gün boyunca her gün üç türden birer arıza: sınırsız büyüseydi 90 kova olurdu.
        for (day in 0 until 90) {
            FailureKind.entries.forEach { counter.record(it, t0.plus(day.toLong(), ChronoUnit.DAYS)) }
            assertTrue(
                counter.bucketCount() <= FailureKindCounter.WINDOW_DAYS,
                "kova sayısı pencereyi aştı: gün=$day kova=${counter.bucketCount()}",
            )
        }
        assertEquals(FailureKindCounter.WINDOW_DAYS, counter.bucketCount())
        // Pencere toplamı da sabit: 7 gün × günde 1 = 7.
        assertEquals(
            mapOf(
                FailureKind.NO_NETWORK to 7,
                FailureKind.STREAM_UNRESOLVED to 7,
                FailureKind.CODEC_UNSUPPORTED to 7,
            ),
            counter.weekly(t0.plus(89, ChronoUnit.DAYS)),
        )
    }

    @Test
    fun `diskten okunan metin pencereye sikistirilir`() {
        // Bir hafta kapalı kalan cihaz: dosyadaki eski kovalar geri gelmemeli.
        val counter = FailureKindCounter()
        counter.record(FailureKind.NO_NETWORK, t0)
        counter.record(FailureKind.CODEC_UNSUPPORTED, t0.plus(30, ChronoUnit.DAYS))
        val restored = FailureKindCounter().apply { load(counter.encode()) }
        assertEquals(1, restored.bucketCount())
        assertEquals(
            mapOf(FailureKind.CODEC_UNSUPPORTED to 1),
            restored.weekly(t0.plus(30, ChronoUnit.DAYS)),
        )
        // Bozuk metin uydurma sayı üretmez.
        assertEquals(emptyMap(), FailureKindCounter().apply { load("çöp;;1|x=2") }.weekly(t0))
    }
}
