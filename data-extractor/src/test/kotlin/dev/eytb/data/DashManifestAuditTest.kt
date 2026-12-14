package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.stream.AudioTrackType

/**
 * **Reklamsızlık, kontrol edilebilir bir iddia** (ticket 25).
 *
 * Reklam yokluğu bugün bir mimari sonuç — biz YouTube'un oynatıcısını değil kendi MPD'mizi
 * kullanıyoruz. Bu sınıf o sonucu test hâline getiriyor: **gerçek üreticiyle** üretilmiş bir
 * manifest denetimden geçiyor, sonra kasıtlı olarak bozuluyor ve denetimin **her** bozulmayı
 * yakaladığı görülüyor.
 *
 * ## Neden ağsız
 *
 * `YoutubeProgressiveDashManifestCreator` yalnız XML kuruyor, ağa çıkmıyor (ağa çıkan
 * üreticiler OTF ve DVR; onlar burada hiç çağrılmıyor). Testte `ItagItem` gerçek itag
 * tablosundan geliyor (`ItagItem.getItag`), aralıklar/süre extractor'ın dolduğu gibi elle
 * dolduruluyor — yani manifest girdisi **uydurma değil**, gerçek şeklinde. Ağ yok, imzalı
 * adres yok, kayıt dosyası yok: test her koşuda aynı.
 *
 * ## Ne kırılınca kırmızı olur
 *
 * Bu testler **soyut iddialar değil**, ticket'taki üç maddenin karşılığı:
 * 1. tam olarak seçilen `Representation` (ikinci `Period`, ikinci `Representation` yok),
 * 2. `BaseURL` fazlalığı yok ve her mutlak adres `*.googlevideo.com`,
 * 3. manifestin `mediaPresentationDuration`'ı akışın süresine eşit (canary'deki süre
 *    iddiasının sıfır-ağ kanıtı — süre okuyucusu bozulsa orada sessizce `unknown` kalırdı).
 */
class DashManifestAuditTest {

    // ------------------------------------------------------------------ üretilen manifest

    @Test
    fun `uretilen mpd tek period tek adaptation set tek representation tasir`() {
        val report = audit(generatedVideo())

        assertAll(
            { assertEquals(emptyList<String>(), report.problems, "temiz manifestte bulgu olmamalı") },
            { assertTrue(report.clean) },
            { assertEquals(1, report.periodCount) },
            { assertEquals(1, report.adaptationSetCount) },
            { assertEquals(1, report.representationCount) },
        )
    }

    @Test
    fun `uretilen mpd'de baseurl fazlaligi yok`() {
        val report = audit(generatedVideo())

        assertAll(
            { assertEquals(1, report.baseUrlCount, "BaseURL tam olarak bir tane olmalı") },
            // Kaçışları çözülmüş hâli: `&amp;` değil `&`. BaseURL tam olarak seçilen akışın adresi.
            { assertEquals(listOf(MEDIA_URL), report.baseUrls) },
        )
    }

    @Test
    fun `uretilen mpd'deki tum mutlak adresler izinli hostta`() {
        for (manifest in listOf(generatedVideo(), generatedAudio())) {
            val report = audit(manifest)

            assertAll(
                { assertEquals(setOf("rr3---sn-abc.googlevideo.com"), report.hosts) },
                { assertTrue(report.problems.none { it.contains("host") }, report.problems.toString()) },
                // `xmlns:xlink="http://www.w3.org/1999/xlink"` bir **tanımlayıcıdır**, adres değil:
                // oradan bayt indirilmez. Denetim onu içerik sanıp yalancı kırmızı vermemeli.
                { assertFalse(report.hosts.any { it.contains("w3.org") }, "namespace adres sayıldı: ${report.hosts}") },
            )
        }
    }

    @Test
    fun `manifestin bildirdigi sure akisin suresine esit`() {
        // Canary'nin süre iddiasının sıfır-ağ kanıtı: `mediaPresentationDuration` gerçekten
        // okunabiliyor. Okuyucu bozulursa canary'de iddia sessizce `unknown` olurdu — bu
        // testin kırmızı olması tam olarak onu engelliyor.
        val report = audit(generatedVideo())

        val durationMs = report.mediaPresentationDurationMs
        assertAll(
            { assertNotNull(durationMs, "manifest mediaPresentationDuration taşımıyor") },
            {
                assertTrue(
                    kotlin.math.abs(durationMs!! - APPROX_DURATION_MS) <= 1,
                    "manifest süresi ${durationMs}ms, akış süresi ${APPROX_DURATION_MS}ms",
                )
            },
        )
    }

    // ------------------------------------------------------------------ izinli host listesi

    @Test
    fun `izinli host listesi tek yerde ve dar`() {
        // Bu liste büyürse **bilinçli** bir karar olmalı: manifest artık YouTube'un medya CDN'i
        // dışında bir sunucuya adres veriyor demektir (reklam/izleme eklemenin en kolay yolu).
        // Bu testi güncellemek, kararı AGENTS.md/ADR'ye yazmayı zorunlu kılıyor.
        assertEquals(
            listOf("googlevideo.com"),
            DashManifestAudit.ALLOWED_HOSTS,
            "izinli host listesi genişletilecekse önce karar yazılmalı (AGENTS.md: Reklam yok)",
        )
    }

    @Test
    fun `alt alan adi izinli benzeri alan adi degil`() {
        assertAll(
            { assertTrue(DashManifestAudit.hostAllowed("googlevideo.com")) },
            { assertTrue(DashManifestAudit.hostAllowed("rr3---sn-abc.googlevideo.com")) },
            { assertFalse(DashManifestAudit.hostAllowed("googlevideo.com.evil.example")) },
            { assertFalse(DashManifestAudit.hostAllowed("notgooglevideo.com")) },
            { assertFalse(DashManifestAudit.hostAllowed("doubleclick.net")) },
        )
    }

    // ------------------------------------------------------------------ bozulmalar

    @Test
    fun `ikinci period eklenirse denetim kirmizi olur`() {
        val report = audit(adPeriod(generatedVideo()))

        assertAll(
            { assertFalse(report.clean) },
            { assertEquals(2, report.periodCount) },
            { assertTrue(report.problems.any { it.contains("2 Period var") }, report.problems.toString()) },
        )
    }

    @Test
    fun `ikinci representation eklenirse denetim kirmizi olur`() {
        val report = audit(extraRepresentation(generatedVideo()))

        assertAll(
            { assertFalse(report.clean) },
            { assertEquals(2, report.representationCount) },
            {
                assertTrue(
                    report.problems.any { it.contains("2 Representation var") },
                    report.problems.toString(),
                )
            },
        )
    }

    @Test
    fun `yabanci host kirmizi olur`() {
        // Reklam/izleme eklemenin en sessiz yolu: BaseURL'ün host'unu değiştirmek.
        val report = audit(generatedVideo().replace(GOOGLEVIDEO_HOST, "ads.doubleclick.net"))

        assertAll(
            { assertFalse(report.clean) },
            { assertTrue("ads.doubleclick.net" in report.hosts, report.hosts.toString()) },
            {
                assertTrue(
                    report.problems.any { it.contains("izinli olmayan host: 'ads.doubleclick.net'") },
                    report.problems.toString(),
                )
            },
        )
    }

    @Test
    fun `googlevideo benzeri alan adi kirmizi olur`() {
        // `endsWith(".googlevideo.com")` ile `contains("googlevideo.com")` arasındaki fark:
        // sahte alan adı gerçek alan adını **içerir** ama alt alanı değildir.
        val report = audit(generatedVideo().replace(GOOGLEVIDEO_HOST, "googlevideo.com.evil.example"))

        assertAll(
            { assertFalse(report.clean) },
            {
                assertTrue(
                    report.problems.any { it.contains("googlevideo.com.evil.example") },
                    report.problems.toString(),
                )
            },
        )
    }

    @Test
    fun `ikinci baseurl eklenirse adres fazlaligi kirmizi olur`() {
        val report = audit(withTrackingBaseUrl(generatedVideo()))

        assertAll(
            { assertEquals(2, report.baseUrlCount) },
            {
                assertTrue(
                    report.problems.any { it.contains("2 BaseURL var") },
                    report.problems.toString(),
                )
            },
            {
                assertTrue(
                    report.problems.any { it.contains("www.google-analytics.com") },
                    report.problems.toString(),
                )
            },
        )
    }

    @Test
    fun `xlink ile dis period kirmizi olur`() {
        // DASH'te ikinci periyodu **dışarıdan** getirmenin yolu; içeriği manifestte görünmediği
        // için denetlenemez, o yüzden kendisi doğrudan bulgu.
        val report = audit(xlinkPeriod(generatedVideo()))

        assertAll(
            { assertFalse(report.clean) },
            { assertTrue(report.problems.any { it.contains("xlink:href") }, report.problems.toString()) },
        )
    }

    // ------------------------------------------------------------------ yardımcılar

    private fun generatedVideo(): String = DashManifests.manifestFor(
        url = MEDIA_URL,
        itag = videoItag(),
        durationSecondsFallback = 0,
    )

    private fun generatedAudio(): String = DashManifests.manifestFor(
        url = MEDIA_URL,
        itag = audioItag(),
        durationSecondsFallback = 0,
    )

    private fun audit(manifest: String): DashManifestAudit.Report = DashManifestAudit.audit(manifest)

    /**
     * Gerçek itag 137 (`VIDEO_ONLY`, MPEG-4) — extractor'ın doldurduğu alanlar elle dolduruluyor.
     * `getItag` **kopya** döndürüyor, paylaşılan tabloyu değiştirmiyoruz.
     */
    private fun videoItag(): ItagItem = ItagItem.getItag(137).apply {
        setBitrate(4_000_000)
        setCodec("avc1.640028")
        setWidth(1920)
        setHeight(1080)
        setFps(30)
        setApproxDurationMs(APPROX_DURATION_MS)
        setInitStart(0)
        setInitEnd(723)
        setIndexStart(724)
        setIndexEnd(1_139)
    }

    /** Gerçek itag 140 (`AUDIO`, M4A). */
    private fun audioItag(): ItagItem = ItagItem.getItag(140).apply {
        setBitrate(128_000)
        setCodec("mp4a.40.2")
        setSampleRate(44_100)
        setAudioChannels(2)
        setAudioTrackId("en")
        setAudioTrackName("English")
        setAudioTrackType(AudioTrackType.ORIGINAL)
        setApproxDurationMs(APPROX_DURATION_MS)
        setInitStart(0)
        setInitEnd(641)
        setIndexStart(642)
        setIndexEnd(1_027)
    }

    /** `<MPD …>` açılış etiketinden hemen sonra ikinci periyot. */
    private fun adPeriod(manifest: String): String = manifest.insertAfterMpd(
        "<Period id=\"ad-stitched\"><AdaptationSet mimeType=\"video/mp4\">" +
            "<Representation id=\"ad\" bandwidth=\"1000\"/></AdaptationSet></Period>",
    )

    /** `</Period>` kapanmadan hemen önce seçilmemiş ikinci parça. */
    private fun extraRepresentation(manifest: String): String {
        val closing = manifest.lastIndexOf("</Period>")
        check(closing > 0) { "üretilen manifestte </Period> yok: $manifest" }
        return manifest.substring(0, closing) +
            "<Representation id=\"999\" bandwidth=\"1\"/>" + manifest.substring(closing)
    }

    /** Period'un içine reklam/izleme BaseURL'ü. */
    private fun withTrackingBaseUrl(manifest: String): String {
        val closing = manifest.lastIndexOf("</Period>")
        check(closing > 0) { "üretilen manifestte </Period> yok: $manifest" }
        return manifest.substring(0, closing) +
            "<BaseURL>https://www.google-analytics.com/collect</BaseURL>" + manifest.substring(closing)
    }

    private fun xlinkPeriod(manifest: String): String = manifest.insertAfterMpd(
        "<Period xlink:href=\"https://ads.example/period.xml\" xlink:actuate=\"onLoad\"/>",
    )

    private fun String.insertAfterMpd(insertion: String): String {
        val open = indexOf("<MPD")
        check(open >= 0) { "üretilen manifestte <MPD> yok: $this" }
        val endOfOpenTag = indexOf('>', open)
        check(endOfOpenTag > open) { "MPD açılış etiketi kapanmıyor: $this" }
        return substring(0, endOfOpenTag + 1) + insertion + substring(endOfOpenTag + 1)
    }

    private companion object {
        /** Gerçek bir googlevideo adresi biçiminde; sorgu dizesi bilerek kısa. */
        const val GOOGLEVIDEO_HOST = "rr3---sn-abc.googlevideo.com"
        const val MEDIA_URL = "https://$GOOGLEVIDEO_HOST/videoplayback?itag=137&expire=0"

        /** Manifestin bildireceği süre: 9 dk 56 s. Reklam eklenmiş bir akışta bu sayı uzardı. */
        const val APPROX_DURATION_MS = 596_000L
    }
}
