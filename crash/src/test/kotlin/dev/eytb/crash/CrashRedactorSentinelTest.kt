/*
 * eytb — GPL-3.0. docs/research/crash-reporting-privacy.md §8.4 "redaksiyon kanıtı",
 * ticket 73 kabul maddeleri.
 *
 * Testin **iki yönü** var ve ikincisi olmadan birincisi hiçbir şey kanıtlamaz:
 * (1) sır yok, (2) yığın izi hâlâ okunur — satır numaraları yerinde. Yalnız (1)'i sınayan
 * bir test "her şeyi sil" çözümünü de geçirirdi.
 */

package dev.eytb.crash

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

internal const val CHANNEL_SENTINEL = "UC7f3aQqKANAL9c1bXyZ2mNx"

internal const val VIDEO_SENTINEL = "dQw4w9WgXcQ"

internal const val URL_SENTINEL =
    "https://rr3---sn-abcd.googlevideo.com/videoplayback?expire=1735689600" +
        "&id=$VIDEO_SENTINEL&sig=SIGNATURE-SENTINEL-44&pot=POT-SENTINEL"

internal const val EMAIL_SENTINEL = "veli-sentinel@example.com"

internal const val PATH_SENTINEL = "/data/data/dev.eytb/files/SENTINEL-9c1b.db"

internal val LINE_NUMBER = Regex("""[\w$]+\.kts?:\d+|\.java:\d+""")

internal fun sentinelReport(message: String): CrashReport =
    CrashReport.capture(
        throwable = boom(message),
        threadName = "eytb-io",
        env = TestEnv.environment(),
        nowMs = 1_700_000_000_000L,
    )

/** Gerçek bir throwable: yığın izi gerçek satır numaraları taşır, uydurma değil. */
internal fun boom(message: String): Throwable {
    try {
        throw IllegalStateException(message)
    } catch (t: IllegalStateException) {
        return t
    }
}

internal object TestEnv {
    fun environment(): CrashEnvironment =
        CrashEnvironment(
            appVersionName = "0.1.0",
            appVersionCode = 1L,
            appBuildType = "debug",
            sdkInt = 36,
            androidRelease = "16",
            deviceModel = "Pixel 7",
            deviceMaker = "Google",
            deviceAbi = "arm64-v8a",
            heapUsedMb = 12L,
            heapMaxMb = 256L,
        )
}

class CrashRedactorSentinelTest {
    @Test
    fun `googlevideo url rapora girmez`() {
        val report = sentinelReport("bağlantı kurulamadı: $URL_SENTINEL")
        val text = CrashReportText.render(report)

        assertFalse(text.contains("SENTINEL"), "sır metni raporda: $text")
        // `googlevideo` yalnız **başlıkta** aranıyor: bu testin kendi metod adı
        // ("googlevideo url rapora girmez") çöken yığının bir karesi olarak gövdeye düşer —
        // yani gövdedeki `googlevideo` testin adı, sızıntı değil. Sır metni (`SENTINEL`)
        // tüm raporda aranıyor.
        val header = text.substringBefore(CrashReportText.SEPARATOR)
        assertFalse(header.contains("googlevideo"), "host adı raporda: $header")
        assertFalse(report.exceptionMessage!!.contains("googlevideo"), "host adı mesajda")
        assertFalse(text.contains(VIDEO_SENTINEL), "video kimliği raporda")

        // İkinci yön: redaksiyon raporu çöpe çevirmedi.
        assertTrue(text.contains("java.lang.IllegalStateException"), "istisna sınıfı okunur kalmalı")
        assertTrue(text.contains("<url>"), "URL maskesi beklenen yerde: $text")
        assertStackStillReadable(report)
    }

    @Test
    fun `video kimligi rapora girmez`() {
        // URL **yok**: kural kendi başına çalışmak zorunda, URL maskesi arkasına saklanamaz.
        val report = sentinelReport("akış bulunamadı: $VIDEO_SENTINEL (itag=137)")
        val text = CrashReportText.render(report)

        assertFalse(text.contains(VIDEO_SENTINEL), "video kimliği raporda: $text")
        assertTrue(text.contains("<video-id>"), "video maskesi beklenen yerde: $text")
        assertStackStillReadable(report)
    }

    @Test
    fun `UC kimligi rapora girmez`() {
        val report = sentinelReport("kanal çözümlenemedi: $CHANNEL_SENTINEL")
        val text = CrashReportText.render(report)

        assertFalse(text.contains(CHANNEL_SENTINEL), "kanal kimliği raporda: $text")
        assertFalse(text.contains("7f3aQqKANAL"), "kanal kimliği parçası raporda")
        assertTrue(text.contains("<channel-id>"), "kanal maskesi beklenen yerde: $text")
        assertStackStillReadable(report)
    }

    @Test
    fun `dosya yolu ve e-posta rapora girmez`() {
        val report = sentinelReport("okunamadı $PATH_SENTINEL, hesap $EMAIL_SENTINEL")
        val text = CrashReportText.render(report)

        assertFalse(text.contains(PATH_SENTINEL))
        assertFalse(text.contains("/data/data/dev.eytb"))
        assertFalse(text.contains(EMAIL_SENTINEL))
        assertTrue(text.contains("<path>"))
        assertTrue(text.contains("<email>"))
        assertStackStillReadable(report)
    }

    @Test
    fun `extractor istisna mesaji her zaman gizlenir`() {
        val extractor =
            org.schabi.newpipe.extractor.exceptions.ExtractionException(
                "could not get id from $URL_SENTINEL / kanal $CHANNEL_SENTINEL",
            )
        val report =
            CrashReport.capture(
                throwable = extractor,
                threadName = "eytb-io",
                env = TestEnv.environment(),
                nowMs = 1_700_000_000_000L,
            )

        assertEquals(CrashRedactor.EXTRACTOR_WITHHELD, report.exceptionMessage)
        val text = CrashReportText.render(report)
        assertFalse(text.contains("SENTINEL"))
        assertFalse(text.contains("googlevideo"))
        // Sınıf adı kalıyor: hata ayıklama için gereken tek şey bu (§8.1 "yalnız sınıf adı").
        assertTrue(text.contains("ExtractionException"))
        assertTrue(report.causes.isEmpty() || report.causes.none { it.message?.contains("SENTINEL") == true })
    }

    @Test
    fun `ParserException ile biten siniflar da gizlenir`() {
        val parser =
            CrashReport.capture(
                throwable = FakeYoutubeParserException("json parçası $URL_SENTINEL"),
                threadName = "eytb-io",
                env = TestEnv.environment(),
                nowMs = 1L,
            )
        assertEquals(CrashRedactor.EXTRACTOR_WITHHELD, parser.exceptionMessage)
    }

    /**
     * Metamorfik: 50 farklı sarmalayıcı (büyük/küçük harf, `%2F`, satır sonu, parantez,
     * tırnak) — hiçbirinde sentinel sızmaz. Kodlama sızıntısı (`URLEncoder`, `toString`)
     * burada yakalanır.
     */
    @Test
    fun `metamorfik 50 varyantta sizinti yok`() {
        val wrappers =
            listOf(
                "url=%s",
                "URL: %s",
                "%s)",
                "(%s",
                "\"%s\"",
                "'%s'",
                "ağ hatası\n%s",
                "%s\n",
                "x %s y",
                "%s%2Fencoded",
                "video=%s&t=1",
                "%s, kanal=UC7f3aQqKANAL9c1bXyZ2mNx",
                "gövde: {%s}",
                "%s--",
                ">%s<",
                "%s\t",
            )

        val secrets =
            listOf(
                URL_SENTINEL,
                VIDEO_SENTINEL,
                CHANNEL_SENTINEL,
                EMAIL_SENTINEL,
                PATH_SENTINEL,
                "silinen ${VIDEO_SENTINEL.lowercase()}",
            )

        var cases = 0
        for (wrapper in wrappers) {
            for (secret in secrets) {
                val message = wrapper.replace("%s", secret)
                val text = CrashReportText.render(sentinelReport(message))
                cases++
                assertFalse(text.contains("SENTINEL"), "sızıntı (${wrapper}): $text")
                assertFalse(text.contains("googlevideo"), "host sızdı (${wrapper})")
                assertFalse(text.contains(VIDEO_SENTINEL), "video kimliği sızdı (${wrapper})")
                assertFalse(text.contains("7f3aQqKANAL"), "kanal kimliği sızdı (${wrapper})")
                assertFalse(text.contains("/data/data"), "yol sızdı (${wrapper})")
                assertFalse(text.contains("@example.com"), "e-posta sızdı (${wrapper})")
            }
        }
        assertTrue(cases >= 50, "varyant sayısı: $cases")
    }

    /** Redaksiyonun ikinci yönü: kare **ve satır numarası** yerinde. */
    @Test
    fun `redaksiyon sonrasi yigin izi hala okunur`() {
        // Tek bir test "her şeyi sil" çözümünü geçirirdi; bu test tam tersini sınar:
        // gizli dizi maskelendikten sonra kare, sınıf adı ve **satır numarası** durur.
        val report = sentinelReport("$URL_SENTINEL $VIDEO_SENTINEL $CHANNEL_SENTINEL $PATH_SENTINEL")
        val text = CrashReportText.render(report)

        assertFalse(text.contains("SENTINEL"))
        assertTrue(text.contains("java.lang.IllegalStateException"))
        assertTrue(text.contains("at app//dev.eytb.crash.bo-") || text.contains("at dev.eytb.crash.bo-") || text.contains("boom("))
        assertTrue(LINE_NUMBER.containsMatchIn(report.stack.joinToString("\n")), "satır numarası kaybolmuş")
        assertTrue(report.stack.count { it.startsWith("at ") } >= 3, "kare sayısı düşmüş: ${report.stack}")
    }

    private fun assertStackStillReadable(report: CrashReport) {
        assertTrue(report.stack.isNotEmpty(), "yığın izi boş")
        val withLine = report.stack.filter { LINE_NUMBER.containsMatchIn(it) }
        assertTrue(withLine.isNotEmpty(), "hiçbir karede satır numarası yok: ${report.stack}")
        assertTrue(withLine.any { it.contains(".kt:") }, "dosya adı kalmamış: $withLine")
        assertTrue(report.stack.any { it.startsWith("at ") }, "kare biçimi bozulmuş: ${report.stack}")
        assertNotNull(CrashReportText.readHeader(CrashReportText.render(report)), "başlık ayrıştırılamıyor")
    }
}

internal class FakeYoutubeParserException(
    message: String,
) : RuntimeException(message)
