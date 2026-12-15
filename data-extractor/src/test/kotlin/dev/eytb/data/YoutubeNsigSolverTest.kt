package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * [YoutubeNsigSolver] sözleşmesi: yt-dlp-ejs protokolü (lib + yama + core + jsc.default),
 * çıktıdan `responses[].data` eşlemesi ve başarısızlıkta boş sonuç (uydurma n yok).
 */
class YoutubeNsigSolverTest {

    private class FakeJs(private val out: String?) : JsEvaluator {
        var script: String? = null
        var filename: String? = null
        override fun evaluate(script: String, filename: String): String? {
            this.script = script
            this.filename = filename
            return out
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
        assertTrue(script.length > 100_000, "ejs lib/core kaynaklardan yüklenmeli")
        assertEquals("yt-solver", js.filename)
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
}
