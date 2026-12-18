package dev.eytb

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * `HttpsFetcher`'ın ağ katmanı sözleşmesi — **JVM'de, gerçek soketlerle**.
 *
 * Sunucu: [MiniServer] — düz `java.net.ServerSocket` üzerinde minimal HTTP/1.1 (Android
 * birim testleri `android.jar` ile derlenir; `com.sun.net.httpserver` orada yok). Her
 * kabul edilen soket **sayılır** ve kapatılana kadar aynı bağlantıda art arda isteklere
 * hizmet eder (keep-alive). JDK istemcisi varsayılan olarak bağlantıyı havuzda tutar
 * (`http.keepAlive=true`, boşta 5 sn); istekler arka arkaya gider.
 *
 * Üç iddia:
 * 1. **Keep-alive**: ardışık N istek tek bağlantıdan gider. Eski kod her istekte
 *    `disconnect()` çağırıyordu → N bağlantı, N TCP+TLS el sıkışması.
 * 2. **Gövde tavanı**: tavan aşılırsa OOM değil, [ResponseTooLargeException].
 * 3. **İmzalı URL mesaja sızmaz**: hiçbir hata yolu `https://`, `sig=`, `id=` taşımaz —
 *    mesajda, `toString()`'da, `cause` zincirinde.
 */
class HttpsFetcherTest {

    private lateinit var server: MiniServer
    private lateinit var base: String
    private var closedPort = -1

    @BeforeEach
    fun sunucu() {
        server = MiniServer()
        base = "http://127.0.0.1:${server.port}"
        // "Bağlantı reddi" yolu için: dinlemeyi bırakmış bir port.
        closedPort = ServerSocket(0).use { it.localPort }
    }

    @AfterEach
    fun durdur() {
        server.stop()
    }

    // ---------------------------------------------------------------- 1. keep-alive

    @Test
    fun `ardisik istekler tek baglantiyi yeniden kullanir`() {
        val n = 8
        val body = """{"context":{"clientName":"ANDROID"}}""".toByteArray()
        val headers = mapOf("Content-Type" to listOf("application/json"))

        // Kontrol — bilinen kötü: gövdeyi EOF'a kadar okumadan `disconnect()` eden taşıyıcı.
        // Soket kapanır, bağlantı havuza dönmez → N bağlantı. Sayaç gerçekten bağlantı
        // sayıyorsa N çıkmalı; yoksa aşağıdaki iddia boş geçerdi.
        // (Not: JDK 21'de eski kod — EOF'a kadar okuyup **sonra** `disconnect()` — 1 bağlantı
        // veriyor; JDK havuzu EOF'da dolduruyor, sonraki `disconnect()` soketi kapatmıyor.
        // "Her istek bir el sıkışma" iddiası JVM'de üretilemiyor; cihaz ölçümü gerekir.)
        val control = baglantiSayisi {
            repeat(n) { HalfReadDisconnectFetcher().execute("POST", "$base/echo", headers, body) }
        }
        // Konu: gövdesini EOF'a kadar okuyup `disconnect()` etmeyen fetcher → 1 bağlantı.
        val subject = baglantiSayisi {
            val fetcher = HttpsFetcher()
            repeat(n) {
                assertEquals(String(body), String(fetcher.execute("POST", "$base/echo", headers, body).body))
            }
        }
        println("keep-alive: n=$n kontrol=$control konu=$subject")
        assertEquals(n, control, "kontrol: yarı okunan istek $n bağlantı açmalıydı — sayaç bağlantı saymıyor")
        assertEquals(1, subject, "$n ardışık istek tek bağlantıdan gitmeliydi (kontrol: $control)")
    }

    /** Blok sırasında sunucunun kabul ettiği soket sayısı. */
    private fun baglantiSayisi(block: () -> Unit): Int {
        val before = server.connections.get()
        block()
        return server.connections.get() - before
    }

    // ---------------------------------------------------------------- 2. gövde tavanı

    @Test
    fun `govde tavani content-length ile okumadan reddeder`() {
        assertEquals(32 * 1024 * 1024, HttpsFetcher.MAX_BODY_BYTES, "belgelenen tavan 32 MiB")
        // Tavanın altında gövde olduğu gibi geçer — tavan "her zaman reddet" değil.
        val ok = HttpsFetcher(maxBodyBytes = 16 * 1024).execute("GET", "$base/big", emptyMap(), null)
        assertEquals(8192, ok.body.size)

        val e = assertFailsWith<ResponseTooLargeException> {
            HttpsFetcher(maxBodyBytes = 4096).execute("GET", "$base/big", emptyMap(), null)
        }
        assertEquals(4096, e.limitBytes)
    }

    @Test
    fun `govde tavani chunked govdede okuma sirasinda keser`() {
        // Parçalı gövdede Content-Length yok: tavan okuma sırasında uygulanır.
        val e = assertFailsWith<ResponseTooLargeException> {
            HttpsFetcher(maxBodyBytes = 4096).execute("GET", "$base/chunked", emptyMap(), null)
        }
        assertEquals(4096, e.limitBytes)
    }

    // ---------------------------------------------------------------- 3. imzalı URL

    @Test
    fun `hicbir hata mesaji imzali url tasimaz`() {
        val secret = "SECRET"
        val signed = "https://rr3---sn-xyz.googlevideo.com/videoplayback?expire=$secret&id=o-$secret&ip=1.2.3.4" +
            "&sig=$secret&pot=$secret"
        val paths = listOf(
            Hata("bozuk URL, şema yok", FetchException::class.java) {
                HttpsFetcher().execute("GET", "videoplayback?sig=$secret&id=$secret&pot=$secret", emptyMap(), null)
            },
            Hata("bozuk URL, şema bozuk", FetchException::class.java) {
                HttpsFetcher().execute("GET", signed.replace("https://", "ht tps://"), emptyMap(), null)
            },
            Hata("bağlantı reddi", ConnectException::class.java) {
                HttpsFetcher().execute("GET", "http://127.0.0.1:$closedPort/videoplayback?sig=$secret&id=$secret", emptyMap(), null)
            },
            Hata("yönlendirme döngüsü", FetchException::class.java) {
                HttpsFetcher().execute("GET", "$base/loop?sig=$secret&id=$secret", emptyMap(), null)
            },
        )
        paths.forEach { p ->
            val e = crash(p.run)
            assertTrue(
                p.type.isInstance(e),
                "${p.name}: ${p.type.simpleName} bekleniyordu, gelen ${e.javaClass.name}: ${e.message}",
            )
            sismez(p.name, e)
        }
    }

    @Test
    fun `okuma zaman asimi uygulanir ve mesaji temiz`() {
        val started = System.nanoTime()
        val e = assertFailsWith<SocketTimeoutException> {
            HttpsFetcher(readTimeoutMs = 300).execute("GET", "$base/slow?sig=SECRET&id=SECRET", emptyMap(), null)
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue(ms < 2_500, "readTimeout uygulanmadı: $ms ms")
        sismez("okuma zaman aşımı", e)
    }

    @Test
    fun `okuma zaman asiminda istek bir kez yeniden denenir`() {
        val started = System.nanoTime()
        val r = HttpsFetcher(readTimeoutMs = 300).execute("GET", "$base/flaky", emptyMap(), null)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals("ok", String(r.body))
        assertEquals(2, server.flakyHits.get(), "ilk istek takıldı, ikinci istek başarılı olmalı")
        assertTrue(ms < 2_500, "yeniden deneme çok yavaş: $ms ms")
    }

    @Test
    fun `takilan istek hedge ile ikinci paralel istekte hizli tamamlanir`() {
        // Okuma zaman aşımı 2 sn; ilk istek 1,5 sn takılır. Hedge 150 ms'de ikinciyi
        // açar, ikinci hemen yanıt verir: toplam ~150 ms, 2 sn beklenmez.
        val started = System.nanoTime()
        val r = HttpsFetcher(readTimeoutMs = 2_000, hedgeDelayMs = 150)
            .execute("GET", "$base/flaky", emptyMap(), null)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals("ok", String(r.body))
        assertEquals(2, server.flakyHits.get(), "hedge ikinci istek açmalı")
        assertTrue(ms < 1_000, "hedge bekledi: $ms ms")
    }

    @Test
    fun `yavas ama akan govde hedge acmaz`() {
        // Gövde 10 parçayı 60 ms arayla ~600 ms'de akıtır; hedge eşiği 150 ms olsa da
        // her parça ilerleme sayılır, ikinci istek açılmaz.
        val started = System.nanoTime()
        val r = HttpsFetcher(readTimeoutMs = 1_000, hedgeDelayMs = 150)
            .execute("GET", "$base/trickle", emptyMap(), null)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals("xxxxxxxxxx", String(r.body))
        assertEquals(1, server.trickleHits.get(), "akan gövde hedge açmamalı")
        assertTrue(ms >= 300, "gövde gerçekten yavaş akmadı: $ms ms")
    }

    // ---------------------------------------------------------------- değişmeyen davranış

    @Test
    fun `yonlendirme ve 4xx sonucu degismedi`() {
        val redirected = HttpsFetcher().execute("GET", "$base/redir", emptyMap(), null)
        assertEquals(404, redirected.code)
        assertEquals("nope", String(redirected.body))
        assertTrue(redirected.url.endsWith("/nf"), redirected.url)

        val ok = HttpsFetcher().execute("GET", "$base/ok", emptyMap(), null)
        assertEquals(200, ok.code)
        assertEquals("hello", String(ok.body))
        val length = ok.headers.entries.single { it.key.equals("Content-Length", ignoreCase = true) }
        assertEquals(listOf("5"), length.value)
    }

    // ---------------------------------------------------------------- yardımcılar

    /** İstisna zincirinin **her** halkasında (mesaj + `toString()` + suppressed) sır yok. */
    private fun sismez(name: String, error: Throwable) {
        generateSequence(error) { it.cause }.forEach { t ->
            listOfNotNull(t.message, t.toString()).forEach { text ->
                listOf("https://", "sig=", "id=", "pot=", "expire=", "SECRET").forEach { leak ->
                    assertTrue(leak !in text, "$name: '$leak' sızdı → $text")
                }
            }
            t.suppressed.forEach { sismez(name, it) }
        }
    }

    private fun crash(block: () -> HttpResult): Throwable =
        runCatching(block).exceptionOrNull() ?: error("istisna bekleniyordu")

    /** Bir hata yolu: adı, beklenen tip, istisna atan çağrı. */
    private class Hata(val name: String, val type: Class<out IOException>, val run: () -> HttpResult)

    /** Bilinen kötü taşıyıcı: gövdeyi EOF'a kadar okumadan `disconnect()` — soket kapanır. */
    private class HalfReadDisconnectFetcher : HttpFetcher {
        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                useCaches = false
            }
            return try {
                if (body != null) {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(body.size)
                    connection.outputStream.use { it.write(body) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                stream?.read() // Tek bayt: gövde tüketilmedi.
                HttpResult(code, emptyMap(), ByteArray(0), connection.url.toString())
            } finally {
                connection.disconnect()
            }
        }
    }
}

/**
 * Minimal HTTP/1.1 sunucusu — düz `java.net.ServerSocket`. Kabul döngüsü arka plan iş
 * parçacığında; her kabul edilen soket kendi iş parçacığında **kapatılana kadar** art arda
 * isteklere hizmet eder (keep-alive). [connections] kabul edilen soketleri sayar — her
 * yeni TCP bağlantısı burada +1. Yollar: `/echo` (gövdeyi geri), `/ok`, `/big` (8 KiB),
 * `/chunked` (8×1 KiB, parçalı), `/slow` (3 sn sessiz → okuma zaman aşımı),
 * `/flaky` (ilk istek 1,5 sn sessiz, ikinci istek 200 "ok"), `/trickle` (10 parça × 60 ms),
 * `/redir` →
 * `/nf` (404 gövdeli), `/loop` (kendine 302). HEAD için gövde gönderilmez.
 */
private class MiniServer {
    private val running = AtomicBoolean(true)
    val connections = AtomicInteger()
    val flakyHits = AtomicInteger()
    val trickleHits = AtomicInteger()
    private val open = CopyOnWriteArrayList<Socket>()
    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val acceptor = Thread({ acceptLoop() }, "eytb-mini-sunucu").apply {
        isDaemon = true
        start()
    }

    val port: Int get() = serverSocket.localPort

    private fun acceptLoop() {
        while (running.get()) {
            val socket = try {
                serverSocket.accept()
            } catch (_: IOException) {
                return
            }
            connections.incrementAndGet()
            open += socket
            Thread({ serve(socket) }, "eytb-mini-sunucu-baglanti").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = IDLE_MS
            val input = socket.getInputStream()
            while (running.get()) {
                val request = read(input) ?: return
                val head = request.method == "HEAD"
                when (request.path) {
                    "/slow" -> {
                        Thread.sleep(3_000)
                        return
                    }
                    "/flaky" -> {
                        if (flakyHits.incrementAndGet() == 1) {
                            Thread.sleep(1_500)
                            return
                        }
                        respond(socket, 200, "ok".toByteArray(), head)
                    }
                    "/trickle" -> {
                        trickleHits.incrementAndGet()
                        respondTrickle(socket)
                        return
                    }
                    "/redir" -> respond(socket, 302, ByteArray(0), head, "Location: /nf\r\n")
                    "/loop" -> respond(socket, 302, ByteArray(0), head, "Location: /loop\r\n")
                    "/nf" -> respond(socket, 404, "nope".toByteArray(), head)
                    "/chunked" -> respondChunked(socket, head)
                    "/echo" -> respond(socket, 200, request.body, head)
                    "/ok" -> respond(socket, 200, "hello".toByteArray(), head)
                    "/big" -> respond(socket, 200, ByteArray(8192) { 1 }, head)
                    else -> respond(socket, 404, ByteArray(0), head)
                }
            }
        } catch (_: IOException) {
            // İstemci kapattı (disconnect / zaman aşımı) ya da bozuk istek: bağlantı biter.
        } finally {
            runCatching { socket.close() }
            open -= socket
        }
    }

    private fun respond(socket: Socket, code: Int, body: ByteArray, head: Boolean, extra: String = "") {
        val out = socket.getOutputStream()
        out.write(
            (
                "HTTP/1.1 $code ${reason(code)}\r\nContent-Type: application/octet-stream\r\n" +
                    "Content-Length: ${body.size}\r\nConnection: keep-alive\r\n$extra\r\n"
                ).toByteArray(),
        )
        if (!head) out.write(body)
        out.flush()
    }

    private fun respondTrickle(socket: Socket) {
        val out = socket.getOutputStream()
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n" +
                "Transfer-Encoding: chunked\r\nConnection: keep-alive\r\n\r\n").toByteArray(),
        )
        repeat(10) {
            out.write("1\r\nx\r\n".toByteArray())
            out.flush()
            Thread.sleep(60)
        }
        out.write("0\r\n\r\n".toByteArray())
        out.flush()
    }

    private fun respondChunked(socket: Socket, head: Boolean) {
        val out = socket.getOutputStream()
        out.write(
            (
                "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n" +
                    "Transfer-Encoding: chunked\r\nConnection: keep-alive\r\n\r\n"
                ).toByteArray(),
        )
        if (!head) {
            repeat(8) {
                out.write("400\r\n".toByteArray())
                out.write(ByteArray(1024) { 1 })
                out.write("\r\n".toByteArray())
            }
            out.write("0\r\n\r\n".toByteArray())
        }
        out.flush()
    }

    private fun reason(code: Int): String = when (code) {
        200 -> "OK"
        302 -> "Found"
        404 -> "Not Found"
        else -> "-"
    }

    /** İstek satırı + başlıklar + `Content-Length` kadar gövde; EOF/zaman aşımında `null`. */
    private fun read(input: InputStream): Request? {
        val requestLine = line(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        var length = 0
        while (true) {
            val header = line(input) ?: return null
            if (header.isEmpty()) break
            if (header.startsWith("Content-Length:", ignoreCase = true)) length = header.substringAfter(':').trim().toInt()
        }
        val body = ByteArray(length)
        var off = 0
        while (off < length) {
            val n = input.read(body, off, length - off)
            if (n < 0) return null
            off += n
        }
        return Request(parts[0], parts[1].substringBefore('?'), body)
    }

    /** CRLF satırı; bağlantı kapandıysa `null`. */
    private fun line(input: InputStream): String? {
        val bytes = ArrayList<Byte>()
        while (true) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) break
            bytes += c.toByte()
        }
        if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.removeAt(bytes.size - 1)
        return String(bytes.toByteArray())
    }

    /** Kabul döngüsünü durdurur, soketleri kapatır, iş parçacığını bekler. */
    fun stop() {
        running.set(false)
        runCatching { serverSocket.close() }
        open.forEach { runCatching { it.close() } }
        acceptor.join(2_000)
    }

    private class Request(val method: String, val path: String, val body: ByteArray)

    private companion object {
        /** Boştaki keep-alive bağlantısı bu süreden sonra kapanır (istemci 5 sn havuzda tutar). */
        const val IDLE_MS = 10_000
    }
}
