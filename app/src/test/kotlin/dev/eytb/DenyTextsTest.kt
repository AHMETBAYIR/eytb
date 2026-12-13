package dev.eytb

import dev.eytb.policy.DenyReason
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Ret cümlesi** (`DenyTexts.kt`, ticket 14) — emülatörsüz doğrulanan kısım.
 *
 * Kilit ekranının görseli ekran görüntüsüyle doğrulanır (`reports/ticket-14/`), ama
 * "her `DenyReason` çocuk dilinde **tek** bir cümleye eşlenir" ve "ret asla ağ hatası
 * gibi görünmez" iddiaları bir bakışta kaybolur. İkisi de burada, metnin kendisi üzerinden
 * kilitleniyor: yeni bir `DenyReason` eklenirse `when` derlenmez, ve metni tabloya
 * (`docs/design/v1-screens.md` §4) uymayan bir cümle bu testi düşürür.
 *
 * Neden `:app`'te: cümleler arayüz metni, karar değil. `:policy` Android'siz ve metinsiz
 * kalıyor; `:app`'in kendi JVM testi var (`:app:testDebugUnitTest`).
 */
class DenyTextsTest {

    private val window = Window(start = TimeOfDay(7, 0), end = TimeOfDay(22, 0))

    /**
     * Kullanıcıya asla gösterilmeyecek kelimeler: ret bir **karar**, bir arıza değil.
     *
     * Listede "izinli" ve "video" **yok**: tasarım §4 tablosunun kendi kelimeleri
     * ("Bu video artık izinli listede değil"). Yasak olan, arıza ve azarlama dili.
     */
    private val forbidden = setOf(
        // ağ / kaynak arızası dili — "teknik ayrıntı logcat'e" kuralı
        "ağ", "internet", "bağlantı", "sunucu", "http", "403", "410",
        "codec", "manifest", "stream", "extractor", "yükleme", "hata", "arıza",
        // azarlayan dil (tasarım §0 ve §4)
        "yasak", "ceza", "kötü", "suç",
    )

    @Test
    fun `her ret gerekcesi bos olmayan tek cumleye eslenir`() {
        DenyReason.entries.forEach { reason ->
            val text = refusalText(reason, window)
            assertTrue(text.isNotBlank(), "$reason için cümle boş")
            assertFalse(text.contains('\n'), "$reason cümlesi tek satır olmalı")
            assertFalse(text.contains('!'), "$reason cümlesi ünlem taşımamalı: $text")
            assertFalse(text.contains("  "), "$reason cümlesinde çift boşluk var: $text")
        }
    }

    @Test
    fun `ret ag ya da kaynak hatasi gibi gorunmez`() {
        DenyReason.entries.forEach { reason ->
            val words = refusalText(reason, window).lowercase(Locale.forLanguageTag("tr"))
                .split(Regex("[^a-zçğıöşü]+"))
                .filter { it.isNotBlank() }
            val hit = words.filter { it in forbidden }
            assertTrue(hit.isEmpty(), "$reason cümlesi teknik/azarlayan kelime taşıyor: $hit")
        }
    }

    @Test
    fun `gerekceler birbirine karismaz`() {
        // Kilit ekranı tek cümle gösteriyor: iki gerekçe aynı cümleye düşerse çocuk
        // hangi sınıra takıldığını bilemez (ticket 24: "hangi sınır").
        //
        // Tek istisna **bilinçli** (tasarım §4 tablosu): "kurulum tamamlanmamış" tek
        // cümledir, çünkü ikisi de aynı şeyi söyler — ebeveynin ayarları açması gerek.
        val sharedByDesign = setOf(DenyReason.NO_BUDGET_CONFIGURED, DenyReason.NO_SCHEDULE_CONFIGURED)
        val separate = DenyReason.entries - sharedByDesign
        val duplicates = separate
            .groupBy { refusalText(it, window) }
            .filterValues { it.size > 1 }
        assertTrue(duplicates.isEmpty(), "aynı cümleye düşen gerekçeler: $duplicates")

        // Bilinçli birleşme sessizce çoğalmasın: yalnız bu ikisi aynı cümleyi paylaşır.
        assertEquals(
            refusalText(DenyReason.NO_BUDGET_CONFIGURED, window),
            refusalText(DenyReason.NO_SCHEDULE_CONFIGURED, window),
            "kurulum eksikliği tek cümle olmalı (tasarım §4 tablosu)",
        )
    }

    @Test
    fun `sure bitince ne zaman devam edecegi yazilir`() {
        // Tasarım §4: her ret **ne oldu** + **ne zaman devam eder** söyler.
        listOf(DenyReason.BUDGET_EXHAUSTED, DenyReason.CHANNEL_BUDGET).forEach { reason ->
            val text = refusalText(reason, window)
            assertTrue(
                text.contains(window.start.toString()),
                "$reason cümlesi pencerenin açılışını yazmıyor: $text",
            )
            assertTrue(text.contains("Yarın"), "$reason cümlesi ne zaman devam edeceğini yazmıyor: $text")
        }
    }

    @Test
    fun `kanal tavani toplam sureden ayri soylenir`() {
        val total = refusalText(DenyReason.BUDGET_EXHAUSTED, window)
        val channel = refusalText(DenyReason.CHANNEL_BUDGET, window)
        assertFalse(
            total.contains("kanal"),
            "toplam süre retti kanal tavanı gibi okunuyor: $total",
        )
        assertTrue(channel.contains("kanal"), "kanal tavanı hangi sınır olduğunu söylemeli: $channel")
    }

    @Test
    fun `pencere disi ile sure bitmesi ayri cumlelerdir`() {
        val outside = refusalText(DenyReason.OUTSIDE_SCHEDULE, window)
        assertTrue(outside.contains(window.start.toString()), "pencere retti açılışı yazmıyor: $outside")
        assertFalse(
            outside.contains("doldu") || outside.contains("bitti"),
            "pencere retti süre bitti gibi okunuyor: $outside",
        )
    }

    @Test
    fun `pencere bilinmese de cumle kurulur`() {
        // `window()` boş dönebilir (yapılandırılmamış profil): ekran metinsiz kalmamalı.
        val text = refusalText(DenyReason.BUDGET_EXHAUSTED, null)
        assertTrue(text.contains("Yarın"), "pencere yokken devam zamanı söylenmiyor: $text")
        assertEquals(
            "Bugünlük süre bitti. Yarın yine izleyebilirsin.",
            text,
            "pencere yokken cümle değişmemeli (ikinci bir biçim doğuyor)",
        )
    }

    @Test
    fun `kurulum eksikligi cocuga ebeveyni isaret eder`() {
        listOf(DenyReason.NO_BUDGET_CONFIGURED, DenyReason.NO_SCHEDULE_CONFIGURED).forEach { reason ->
            val text = refusalText(reason, window)
            assertTrue(text.contains("ebeveyn"), "$reason cümlesi ebeveyni işaret etmiyor: $text")
        }
    }
}
