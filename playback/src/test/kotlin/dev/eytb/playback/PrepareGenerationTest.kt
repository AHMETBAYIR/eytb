package dev.eytb.playback

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Durdurma hunisinin **nesil** koruması (denetim `docs/parity/PLAN.md` P2).
 *
 * Servisin kendisi JVM'de test edilemiyor: `PlaybackService` bir `MediaSessionService`,
 * yani `ExoPlayer` + Android looper'ı istiyor. Karar bu yüzden saf bir sınıfa çıkarıldı
 * ([PrepareGeneration]) ve servis **yalnız** onu kullanıyor — test, üretimde koşan
 * mekanizmanın aynısını kanıtlıyor, bir kopyasını değil.
 *
 * Sınanan değişmezler:
 * - kuyruk hazırlaması `STOP`'tan sonra **uygulanmaz** (bu ticket'ın asıl regresyonu),
 * - tek video ile kuyruk **aynı** sayacı paylaşır (biri ötekini geçersiz kılar),
 * - kuyruğun sıradaki öğesi kendi neslini artırmaz, ama araya giren durdurmayı görür,
 * - durdurma sonrası **yeni** bir hazırlama geçerlidir (durdurma kalıcı bir kilit değil).
 */
class PrepareGenerationTest {

    @Test
    fun `kuyruk hazirlamasi STOP'tan sonra uygulanmaz`() {
        val generation = PrepareGeneration()

        // `prepareQueue` → kuyruk kuruldu, ilk öğe IO'da çözülüyor (1.6–1.9 s).
        val kuyrukDamgasi = generation.begin()

        // Kullanıcı hazırlık sürerken geri bastı → `ACTION_STOP` (huninin ilk satırı).
        generation.invalidate()

        assertFalse(
            generation.isCurrent(kuyrukDamgasi),
            "STOP'tan önce başlayan kuyruk hazırlığı, STOP'tan sonra oynatıcıya uygulanmamalı",
        )
    }

    @Test
    fun `kuyrugun_ilk_hazirlamasi_STOP_ile_dusuyor_ama_yeni_hazirlama_gecerli`() {
        val generation = PrepareGeneration()
        val eski = generation.begin()
        generation.invalidate()

        // Durdurma kalıcı değil: yeni bir hazırlama yeni damga alır ve uygulanır.
        val yeni = generation.begin()

        assertFalse(generation.isCurrent(eski))
        assertTrue(generation.isCurrent(yeni), "durdurma sonrası yeni hazırlama normal çalışır")
    }

    @Test
    fun `tek_video_ve_kuyruk_ayni_sayaci_paylasir`() {
        val generation = PrepareGeneration()

        // Tek video hazırlaması IO'da; kullanıcı liste ekranına dönüp başka bir listeyi başlattı.
        val tekVideo = generation.begin()
        val kuyruk = generation.begin()

        assertFalse(generation.isCurrent(tekVideo), "eski tek video sonucu yeni kuyruğu ezmemeli")
        assertTrue(generation.isCurrent(kuyruk))
    }

    @Test
    fun `kuyrugun_siradaki_ogesi_nesli_artirmaz`() {
        val generation = PrepareGeneration()
        val ilkOge = generation.begin()

        // `advanceQueue()` sıradaki öğeyi çözer: bu **yeni bir istek değil**, aynı hazırlığın
        // devamı. Nesil artarsa ilk öğenin kendi sonucu kendi kendini geçersiz kılardı.
        val siradakiOge = generation.current()

        assertTrue(generation.isCurrent(siradakiOge), "kuyruk kendi kendini geçersiz kılmamalı")
        assertTrue(generation.isCurrent(ilkOge), "kuyruk adımı nesli ilerletmemeli")
    }

    @Test
    fun `kuyrugun_siradaki_ogesi_STOP_tan_sonra_dusuyor`() {
        val generation = PrepareGeneration()
        generation.begin()
        val siradakiOge = generation.current()

        // `advanceQueue()` post'u ile damganın kontrolü arasında kullanıcı çıktı.
        generation.invalidate()

        assertFalse(
            generation.isCurrent(siradakiOge),
            "kuyruk ilerlemesi de aynı huniden geçer: STOP sonrası sıradaki öğe başlamaz",
        )
    }

    @Test
    fun `iki_STOP_birden_fazla_suren_hazirlamayi_dusurur`() {
        val generation = PrepareGeneration()
        val birinci = generation.begin()
        generation.invalidate()
        val ikinci = generation.begin()
        generation.invalidate()

        assertFalse(generation.isCurrent(birinci))
        assertFalse(generation.isCurrent(ikinci), "gerçek şikâyet: her iki hazırlama da sessizce düşer")
    }
}
