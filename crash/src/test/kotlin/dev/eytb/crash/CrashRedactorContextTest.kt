package dev.eytb.crash

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **İki bağlam, iki kural kümesi** — kod denetiminin bulduğu iki sızıntıyı kapatır ve
 * kapatıldıklarını kanıtlar:
 *
 * 1. `printStackTrace` çıktısındaki başlık (`sınıf: mesaj`) ve `Caused by:` satırları mesajı
 *    **yığına** taşıyordu; "extractor mesajı her zaman gizlenir" yalnız `exceptionMessage`
 *    alanında uygulanıyordu. Artık başlık satırları yalnız sınıf adı yazar.
 * 2. Video kimliği kuralı rakam istiyordu (`CrashReport` gibi 11 harfli tanımlayıcıları
 *    korumak için); rakamsız kimlikler — gerçek kimliklerin yaklaşık %11–15'i — serbest
 *    metinden geçiyordu. Artık **kare satırlarında** tanımlayıcılar dokunulmaz, **serbest
 *    metinde** kimlik kuralı rakam şartsız.
 *
 * Başlık tanımı bilinçle sıkı: `redact()` dışa aktarılan rapor dosyasının `key: değer`
 * satırlarından da geçiyor (`Diagnostics`); başlık sanılan her satırın **değeri düşerdi**.
 */
class CrashRedactorContextTest {

    /** 11 karakter base64url, içinde rakam yok — eski kuralın kaçırdığı biçim. */
    private val rakamsiz = "aBcDeFgHiJk"
    private val rakamli = "dQw4w9WgXcQ"

    @Test
    fun `yiginda istisna mesaji yok sinif ve kareler var`() {
        val t =
            IllegalStateException(
                "SENTINELMSG https://rr1.googlevideo.com/videoplayback?id=$rakamli",
            )
        val frames = CrashRedactor.frames(t, 40)
        val tum = frames.joinToString("\n")
        assertFalse("SENTINELMSG" in tum, "yığın başlığı mesajı taşımamalı: ${frames.first()}")
        assertFalse(rakamli in tum, "kimlik yığına sızmemeli")
        assertTrue(
            frames.first().endsWith("java.lang.IllegalStateException"),
            "başlık sınıf adı ile kalmalı: ${frames.first()}",
        )
        assertTrue(frames.any { LINE_NUMBER.containsMatchIn(it) }, "kare satırları okunur kalmalı")
    }

    @Test
    fun `caused by satiri mesaj tasimaz`() {
        // Yığınlar **açıkça** kuruluyor: test koşucusunun derin yığını üst 40 satırı doldurup
        // `Caused by:` satırını dışarıda bırakmasın.
        val cause =
            java.io.IOException("iç mesaj $rakamli").apply {
                stackTrace = arrayOf(StackTraceElement("dev.eytb.a", "g", "A.kt", 2))
            }
        val t =
            RuntimeException("dış", cause).apply {
                stackTrace = arrayOf(StackTraceElement("dev.eytb.b", "f", "B.kt", 1))
            }
        val lines = CrashRedactor.frames(t, 40)
        assertEquals("java.lang.RuntimeException", lines[0])
        assertEquals("Caused by: java.io.IOException", lines[2])
        assertTrue(lines.any { it == "at dev.eytb.a.g(A.kt:2)" }, "neden zincirinin karesi korunur")
        assertFalse(lines.any { rakamli in it || "iç mesaj" in it }, lines.joinToString(" | "))
    }

    @Test
    fun `tamami kucuk harf sozcuk kimlik sanilmaz`() {
        // ANR metni (`Input dispatching timed out`): "dispatching" 11 harf, sözcuktur.
        val anr = "reason=ANR importance=100 status=0 Input dispatching timed out"
        assertEquals(anr, CrashRedactor.redactText(anr))
        assertEquals("bir information mesajı", CrashRedactor.redactText("bir information mesajı"))
        // Aynı uzunlukta ama büyük harf / rakam / sembol içeren aday maskelenir.
        assertEquals("<video-id>", CrashRedactor.redactText(rakamsiz))
        assertEquals("<video-id>", CrashRedactor.redactText("dqw4w9wgxcq"))
        assertEquals("<video-id>", CrashRedactor.redactText("abc-fgh_ijk"))
        assertEquals("17356896000", CrashRedactor.redactText("17356896000"))
    }

    @Test
    fun `rakamsiz video kimligi serbest metinde gizlenir`() {
        val out = CrashRedactor.redactText("indirme başarısız: downloads/$rakamsiz.mp4")!!
        assertFalse(rakamsiz in out, out)
        assertTrue("<video-id>.mp4" in out, out)
        assertEquals("<video-id>", CrashRedactor.redactText(rakamsiz))
    }

    @Test
    fun `tek token satiri baslik sanilmaz`() {
        // Eskiden "başlık" sayılıp sınıf adı gibi ham geçerdi.
        assertEquals("<video-id>", CrashRedactor.redact(rakamli))
        assertEquals("<video-id>", CrashRedactor.redact(rakamsiz))
        assertEquals("failed", CrashRedactor.redact("failed"))
    }

    @Test
    fun `sinif gorunumu olmayan iki noktali metin mesajini korur`() {
        val out = CrashRedactor.redact("Hata: indirme $rakamsiz.mp4")!!
        assertTrue(out.startsWith("Hata:"), out)
        assertFalse(rakamsiz in out, out)
    }

    @Test
    fun `kare satirinda tanimlayici okunur kalir`() {
        val kare = "at dev.eytb.crash.CrashReport.capture(CrashReport.kt:85)"
        assertEquals(kare, CrashRedactor.redact(kare))
        // Serbest metinde de dosya konumu kimlik sanılmaz.
        assertEquals("konum CrashReport.kt:85", CrashRedactor.redactText("konum CrashReport.kt:85"))
        assertEquals("dev.eytb.CrashReport", CrashRedactor.redactText("dev.eytb.CrashReport"))
    }

    @Test
    fun `json kacisli ve percent kodlu sorgu gizlenir`() {
        val json =
            """{"u":"https:\/\/rr1.googlevideo.com\/videoplayback?id=$rakamsiz&sig=SIGVAL"}"""
        val out = CrashRedactor.redactText(json)!!
        assertFalse("googlevideo" in out, out)
        assertFalse(rakamsiz in out, out)
        assertFalse("SIGVAL" in out, out)

        val encoded = CrashRedactor.redactText("watch%3Fv%3D$rakamli%26t%3D1")!!
        assertFalse(rakamli in encoded, encoded)
        assertFalse(rakamli in CrashRedactor.redactText("watch?v=$rakamli")!!)
    }

    @Test
    fun `kanal handle i gizlenir eposta degismez`() {
        val out = CrashRedactor.redactText("kanal @KanalAdi dedi, veli@example.com yazdı")!!
        assertFalse("@KanalAdi" in out, out)
        assertTrue("<handle>" in out, out)
        assertTrue("<email>" in out, out)
    }

    @Test
    fun `data paketi extractor sayilir`() {
        assertEquals(
            CrashRedactor.EXTRACTOR_WITHHELD,
            CrashRedactor.message("dev.eytb.data.NewPipeContentSource", "SECRET"),
        )
        assertEquals(
            CrashRedactor.EXTRACTOR_WITHHELD,
            CrashRedactor.message("org.schabi.newpipe.extractor.exceptions.ParsingException", "SECRET"),
        )
        val own = CrashRedactor.message("java.lang.IllegalStateException", "mesaj $rakamli")!!
        assertFalse(rakamli in own, own)
        assertTrue(own.startsWith("mesaj"), own)
    }

    @Test
    fun `thread adi redaktorden gecer`() {
        val report =
            CrashReport.capture(
                throwable = boom("x"),
                threadName = "indir-$rakamsiz",
                env = TestEnv.environment(),
                nowMs = 1L,
            )
        assertFalse(rakamsiz in report.threadName, report.threadName)
        assertTrue("<video-id>" in report.threadName, report.threadName)
    }

    @Test
    fun `alt cizgi ve tireye bitisik kimlik gizlenir`() {
        assertFalse(rakamli in CrashRedactor.redactText("id_$rakamli")!!, "id_ formu")
        assertFalse(rakamli in CrashRedactor.redactText("x-$rakamli--")!!, "tire formu")
    }
}
