package dev.eytb.debug

import dev.eytb.Offline
import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import dev.eytb.download.RangeHttp
import dev.eytb.download.RangeHttpResponse
import java.io.ByteArrayInputStream
import java.net.UnknownHostException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * **`op offline` gerçekten ağa çıkmıyor** (ticket 46).
 *
 * İddia tek başına "hata fırlatıyor" olsaydı, sarmalayıcının isteği önce **yapıp** sonra
 * hata fırlatması da testi geçerdi — o zaman bayrak dakikalar sürerdi ve tam da kaçındığımız
 * zaman aşımı beklemesini geri getirirdi. Bu yüzden kanıt **sayaçla**: temsilci fetcher
 * hiç çağrılmıyor (`0`), yani ne socket ne DNS.
 *
 * "Süreç ölümünde sıfırlanır" iddiasının testi kalıcılığın **yokluğu**: bayrak yalnız
 * `Offline.enabled` alanında yaşıyor ve `offline` op'u onu yalnız belleğe yazıyor. Bunun
 * kaynak düzeyindeki kanıtı `OfflineReleaseTest`'te (debug dosyasında `SharedPreferences`
 * yok, release dosyasında `var enabled` yok).
 */
class OfflineFlagTest {

    @AfterTest
    fun temizle() {
        // Bayrak süreç geneli: bir test bırakırsa diğerleri "ağ bozuk" görürdü.
        Offline.enabled = false
    }

    @Test
    fun `bayrak acikken fetcher aga hic cikmiyor`() {
        var cagri = 0
        val sahte = sayanFetcher { cagri++ }
        val korunan = Offline.fetcher(sahte)

        Offline.enabled = true
        val baslangic = System.nanoTime()
        try {
            korunan.execute("GET", "https://www.youtube.com/youtubei/v1/browse", emptyMap(), null)
            fail("çevrimdışı bayrak açıkken istek geçmemeliydi")
        } catch (e: UnknownHostException) {
            // Gerçekçi hata: arayüzün IOException eşlemesi değişmeden çalışsın.
            assertTrue("Unable to resolve host" in e.message.orEmpty(), e.message.orEmpty())
        }
        val gecenMs = (System.nanoTime() - baslangic) / 1_000_000

        assertEquals(0, cagri, "temsilci fetcher hiç çağrılmamalı — ağa çıkılmadı")
        // Zaman aşımı beklemesi yok: HttpsFetcher'ın bağlantı zaman aşımı 20 sn,
        // okuma zaman aşımı 30 sn. 2 sn, "anında düştü" için bol paylı bir üst sınır.
        assertTrue(gecenMs < 2_000, "anında düşmeliydi, ${gecenMs}ms sürdü")
    }

    @Test
    fun `bayrak kapaliyken normal yol`() {
        var cagri = 0
        val sahte = sayanFetcher { cagri++ }
        val korunan = Offline.fetcher(sahte)

        Offline.enabled = false
        val yanit = korunan.execute("GET", "https://www.youtube.com/", emptyMap(), null)

        assertEquals(1, cagri, "bayrak kapalıyken temsilci tam bir kez çağrılmalı")
        assertEquals(200, yanit.code)
        assertEquals("https://www.youtube.com/", yanit.url)
    }

    @Test
    fun `bayrak acikken indirme hatti da aninda dusuyor`() {
        var cagri = 0
        val sahte = RangeHttp { _, _ ->
            cagri++
            RangeHttpResponse(
                status = 206,
                contentRange = null,
                contentLength = 0,
                body = ByteArrayInputStream(ByteArray(0)),
            )
        }
        val korunan = Offline.rangeHttp(sahte)

        Offline.enabled = true
        try {
            korunan.get("https://rr1.googlevideo.com/videoplayback", dev.eytb.gate.ByteRange(0, 1023))
            fail("çevrimdışı bayrak açıkken aralık isteği geçmemeliydi")
        } catch (_: UnknownHostException) {
            // beklenen
        }
        assertEquals(0, cagri, "indirme hattı ağa çıkmamalı")

        Offline.enabled = false
        val yanit = korunan.get(
            "https://rr1.googlevideo.com/videoplayback",
            dev.eytb.gate.ByteRange(0, 1023),
        )
        assertEquals(1, cagri, "bayrak kapalıyken indirme yolu normal çalışmalı")
        assertEquals(206, yanit.status)
    }

    @Test
    fun `op degeri cozumu yazim hatasini bayrak degistirmeden reddediyor`() {
        assertEquals(true, offlineRequested("on"))
        assertEquals(true, offlineRequested(" ON "))
        assertEquals(true, offlineRequested("1"))
        assertEquals(false, offlineRequested("off"))
        assertEquals(false, offlineRequested("false"))
        assertEquals(false, offlineRequested("0"))
        // Tanınmayan değerde bayrak **değişmez**: `null` döner, çağıran hata yazar.
        assertNull(offlineRequested(null))
        assertNull(offlineRequested("o"))
        assertNull(offlineRequested("on off"))
    }

    private fun sayanFetcher(sayac: () -> Unit): HttpFetcher = object : HttpFetcher {
        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            sayac()
            return HttpResult(code = 200, headers = emptyMap(), body = ByteArray(0), url = url)
        }
    }

    /**
     * İptal, uçuştaki bağlantıyı **keser** (`RangeHttp.disconnect`). Sarmalayıcı bu çağrıyı
     * delege etmezse (lambda ile kurulunca etmiyordu) debug derlemesinde iptal 30 s soket
     * zaman aşımını bekler — cihazda ölçüldü: 24 s. Release'te sarmalayıcı yok; ama cihaz testi
     * debug'la yapıldığı için fark burada kapanır.
     */
    @Test
    fun `sarmalayici iptal cagrisini delegasyona iletiyor`() {
        var kesilen = 0
        val sahte = object : RangeHttp {
            override fun get(url: String, range: dev.eytb.gate.ByteRange) =
                RangeHttpResponse(
                    status = 206,
                    contentRange = null,
                    contentLength = 0,
                    body = ByteArrayInputStream(ByteArray(0)),
                )

            override fun disconnect() {
                kesilen++
            }
        }
        val korunan = Offline.rangeHttp(sahte)

        korunan.disconnect()

        assertEquals(1, kesilen, "iptal uçuştaki bağlantıyı kesebilmeli (debug sarmalayıcısı dahil)")
    }
}
