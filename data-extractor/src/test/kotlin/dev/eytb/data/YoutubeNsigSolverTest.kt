package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * [YoutubeNsigSolver] sözleşmesi: yt-dlp-ejs protokolü (lib + yama + core + jsc.default),
 * çıktıdan `responses[].data` eşlemesi, başarısızlıkta boş sonuç (uydurma n yok) ve ADR-0018
 * önbelleği (player başına `preprocessed` + çözülmüş n tekrarı).
 */
class YoutubeNsigSolverTest {

    private class FakeJs(
        private val out: String?,
        private val respond: ((String) -> String?)? = null,
    ) : JsEvaluator {
        var script: String? = null
        var filename: String? = null
        var calls = 0
        override fun evaluate(script: String, filename: String): String? {
            this.script = script
            this.filename = filename
            calls += 1
            return respond?.invoke(script) ?: out
        }
    }

    @Test
    fun `player JS ve n degeri scripte girer, cikti eslemesi okunur`() {
        val js = FakeJs("""{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N"}}]}""")
        val map = YoutubeNsigSolver(js).solve("var player = 1;", listOf("RAW_N"))

        assertEquals(mapOf("RAW_N" to "SOLVED_N"), map)
        val script = js.script!!
        // Protokol: kaynaklardaki gerçek ejs kütüphaneleri + yamalar + jsc.default çağrısı.
        assertTrue(script.contains("function require(name)"))
        assertTrue(script.contains("structuredClone"))
        assertTrue(script.contains("jsc.default("))
        assertTrue(script.contains("var player = 1;"))
        assertTrue(script.contains("RAW_N"))
        assertTrue(script.contains("\"output_preprocessed\":true"))
        assertTrue(script.length > 100_000, "ejs lib/core kaynaklardan yüklenmeli")
        assertEquals("yt-solver", js.filename)
    }

    @Test
    fun `ikinci cozum preprocessed ile gider - player JS yeniden ayristirilmaz`() {
        val out1 = """{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N"}}],
            "preprocessed_player":"PREPROCESSED_BLOB"}"""
        val out2 = """{"type":"result","responses":[{"type":"result","data":{"RAW_N2":"SOLVED_N2"}}]}"""
        val js = FakeJs(
            out = null,
            respond = { script -> if (script.contains("[\"RAW_N\"]")) out1 else out2 },
        )
        val solver = YoutubeNsigSolver(js)

        solver.solve("var player = 1;", listOf("RAW_N"))
        assertTrue(js.script!!.contains("var player = 1;"))

        val second = solver.solve("var player = 1;", listOf("RAW_N2"))
        assertEquals(mapOf("RAW_N2" to "SOLVED_N2"), second)
        val script = js.script!!
        assertTrue(script.contains("\"type\":\"preprocessed\""))
        assertTrue(script.contains("PREPROCESSED_BLOB"))
        assertFalse(script.contains("var player = 1;"), "ikinci çözümde player JS scripte girmemeli")
        assertEquals(2, js.calls)
    }

    @Test
    fun `ayni n degeri ikinci kez sorulursa motor hic cagrilmaz`() {
        val js = FakeJs("""{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N"}}]}""")
        val solver = YoutubeNsigSolver(js)
        assertEquals(mapOf("RAW_N" to "SOLVED_N"), solver.solve("p", listOf("RAW_N")))
        assertEquals(mapOf("RAW_N" to "SOLVED_N"), solver.solve("p", listOf("RAW_N")))
        assertEquals(1, js.calls)
    }

    @Test
    fun `player JS degisince onbellek sifirlanir - tam player ile cozulur`() {
        val js = FakeJs(
            """{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N","R2":"S2"}}],
                "preprocessed_player":"PRE"}""",
        )
        val solver = YoutubeNsigSolver(js)
        solver.solve("player-A", listOf("RAW_N"))
        assertTrue(js.script!!.contains("\"type\":\"player\""))

        // Farklı player: önbellek sıfırlanmalı, tam player yolu kullanılmalı.
        val map = solver.solve("player-B", listOf("R2"))
        assertEquals(mapOf("R2" to "S2"), map)
        assertTrue(js.script!!.contains("player-B"))
        assertTrue(js.script!!.contains("\"type\":\"player\""))
        assertEquals(2, js.calls)
    }

    @Test
    fun `preprocessed bozuksa tek seferlik tam player yoluna donulur`() {
        // İlk çağrı: tam player → R1 + preprocessed döndürür. İkinci çağrı: preprocessed script
        // (type=preprocessed) null döner → solver önbelleği atıp tam player ile tekrar dener.
        val fullR1 = """{"type":"result","responses":[{"type":"result","data":{"R1":"S1"}}],
            "preprocessed_player":"BOZUK"}"""
        val fullR2 = """{"type":"result","responses":[{"type":"result","data":{"R2":"S2"}}],
            "preprocessed_player":"BOZUK"}"""
        val js = FakeJs(
            out = null,
            respond = { script ->
                when {
                    script.contains("\"type\":\"preprocessed\"") -> null
                    script.contains("[\"R1\"]") -> fullR1
                    else -> fullR2
                }
            },
        )
        val solver = YoutubeNsigSolver(js)
        assertEquals(mapOf("R1" to "S1"), solver.solve("player", listOf("R1")))
        assertEquals(mapOf("R2" to "S2"), solver.solve("player", listOf("R2")))
        assertEquals(3, js.calls, "preprocessed denemesi + tam player denemesi")
        assertTrue(js.script!!.contains("\"type\":\"player\""))
    }

    @Test
    fun `ham challenge ile biten sonuc gecersiz sayilir - cozucu hatasi uydurma n olmaz`() {
        // yt-dlp JSC kuralı: sonuç ham challenge ile bitiyorsa (solver fırlatmış) çözüm değildir.
        val js = FakeJs(
            """{"type":"result","responses":[{"type":"result","data":{""" +
                """"RAW_N":"RAW_N","RAW_2":"ERROR_RAW_2","RAW_3":"SOLVED_3"}}]}""",
        )
        val map = YoutubeNsigSolver(js).solve("var player = 1;", listOf("RAW_N", "RAW_2", "RAW_3"))
        assertEquals(mapOf("RAW_3" to "SOLVED_3"), map)
    }

    @Test
    fun `motor yoksa ya da cikti bozuksa bos doner`() {
        assertEquals(emptyMap<String, String>(), YoutubeNsigSolver(FakeJs(null)).solve("p", listOf("x")))
        assertEquals(emptyMap<String, String>(), YoutubeNsigSolver(FakeJs("not json")).solve("p", listOf("x")))
        assertEquals(emptyMap<String, String>(), YoutubeNsigSolver(FakeJs("{}")).solve("p", listOf("x")))
    }

    @Test
    fun `istenmeyen anahtarlar ve bos degerler alinmaz`() {
        val js = FakeJs(
            """{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N","other":"x","empty":""}}]}""",
        )
        val map = YoutubeNsigSolver(js).solve("p", listOf("RAW_N"))
        assertEquals(mapOf("RAW_N" to "SOLVED_N"), map)
    }

    @Test
    fun `bos istek motora gitmez`() {
        val js = FakeJs("{}")
        assertEquals(emptyMap<String, String>(), YoutubeNsigSolver(js).solve("p", emptyList()))
        assertEquals(emptyMap<String, String>(), YoutubeNsigSolver(js).solve("", listOf("x")))
        assertEquals(null, js.script)
    }

    @Test
    fun `preprocessed kalici depodan yuklenir ve yeni cikti depoya yazilir`() {
        val stored = mutableMapOf<String, String>()
        val store = object : PreprocessedStore {
            override fun load(key: String): String? = stored[key]
            override fun save(key: String, preprocessed: String) {
                stored[key] = preprocessed
            }
        }
        val out1 = """{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N"}}],
            "preprocessed_player":"BLOB"}"""
        val js1 = FakeJs(out1)
        YoutubeNsigSolver(js1, store).solve("var player = 9;", listOf("RAW_N"))
        assertEquals(1, stored.size, "preprocessed depoya yazılmalı")
        val key = stored.keys.first()
        assertEquals(64, key.length, "anahtar sha256 hex (64) olmalı")

        // Yeni solver (süreç yeniden başladı, bellek boş): aynı player → diskten preprocessed.
        val js2 = FakeJs("""{"type":"result","responses":[{"type":"result","data":{"RAW_N2":"SOLVED_N2"}}]}""")
        val map = YoutubeNsigSolver(js2, store).solve("var player = 9;", listOf("RAW_N2"))
        assertEquals(mapOf("RAW_N2" to "SOLVED_N2"), map)
        assertTrue(js2.script!!.contains("\"type\":\"preprocessed\""), "disk önbelleğiyle gidilmeli")
        assertTrue(js2.script!!.contains("BLOB"))
        assertFalse(js2.script!!.contains("var player = 9;"), "tam player yeniden gönderilmemeli")
    }

    @Test
    fun `farkli player ayni depo anahtarini kullanmaz`() {
        val stored = mutableMapOf<String, String>()
        val store = object : PreprocessedStore {
            override fun load(key: String): String? = stored[key]
            override fun save(key: String, preprocessed: String) {
                stored[key] = preprocessed
            }
        }
        val out = """{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N"}}],"preprocessed_player":"B"}"""
        YoutubeNsigSolver(FakeJs(out), store).solve("var player = 1;", listOf("RAW_N"))
        YoutubeNsigSolver(FakeJs(out), store).solve("var player = 2;", listOf("RAW_N"))
        assertEquals(2, stored.size, "her player sürümü ayrı anahtar")
    }

}
