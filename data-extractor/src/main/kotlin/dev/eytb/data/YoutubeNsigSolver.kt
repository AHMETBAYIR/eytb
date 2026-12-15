package dev.eytb.data

import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter

/**
 * YouTube **`n` (nsig) parametresi** çözücüsü.
 *
 * ## Neden gerekli
 * `web_embedded` yedeğinin verdiği akış adresleri (`formats[0].url` / HLS parçaları) bir `n`
 * parametresi taşır. Bu değer player JS'inin içindeki fonksiyonla dönüştürülmeden kullanılırsa
 * googlevideo **HTTP 403** döner (ölçüldü 2026-12-15: ham URL 403, çözülmüş URL 206; `n`'i
 * silmek de 403). NewPipeExtractor'ın kendi `YoutubeJavaScriptPlayerManager`'ı bu güncel
 * player JS'inde patlıyor ("Cannot find function set", Rhino); yt-dlp bunu `yt-dlp-ejs`
 * çözücüsüyle (meriyah tabanlı parser + astring üretici, 12+139 KB) yapıyor.
 *
 * ## Nasıl çalışır
 * yt-dlp-ejs protokolü birebir: `lib.min.js` + `require`/`structuredClone` yamaları +
 * `core.min.js` yüklenir, `jsc.default({type:"player", player:<player js>, requests:[{type:"n",
 * challenges:[...]}], output_preprocessed:true})` çağrılır ve JSON sonucundaki
 * `responses[0].data` (`n` girdisi → çözülmüş `n`) okunur.
 *
 * Scriptler `:data-extractor` kaynaklarındadır (`dev/eytb/data/ejs/`), lisansı Unlicense
 * (`LICENSE` dosyası yanlarında; `docs/ATTRIBUTION.md`). Motor [JsEvaluator] ile verilir:
 * Android'de QuickJS (`:app`), testlerde sahte değerlendirici.
 */
class YoutubeNsigSolver(private val js: JsEvaluator) {

    /**
     * [challenges] değerlerini [playerJs] içindeki `n` fonksiyonuyla çözer.
     * Başarısızsa (motor yok, script hatalı, çıktı beklenmedik) **boş** döner — çağıran akışı
     * adressiz bırakır, uydurma değer koymaz.
     */
    fun solve(playerJs: String, challenges: List<String>): Map<String, String> {
        if (challenges.isEmpty() || playerJs.isBlank()) return emptyMap()
        val lib = resource("yt.solver.lib.min.js") ?: return emptyMap()
        val core = resource("yt.solver.core.min.js") ?: return emptyMap()

        val requests = challenges.joinToString(",") { challenge ->
            "{\"type\":\"n\",\"challenges\":[${JsonWriter.string(challenge)}]}"
        }
        val data = "{\"type\":\"player\",\"player\":${JsonWriter.string(playerJs)}," +
            "\"requests\":[$requests],\"output_preprocessed\":false}"
        val script = "$lib\n$SHIM\n$core\nJSON.stringify(jsc.default($data));"
        val output = js.evaluate(script, "yt-solver") ?: return emptyMap()
        return parseResults(output, challenges)
    }

    /**
     * Çözücü çıktısının `responses[].data` alanlarını okuyup istenen [challenges] anahtarlarını
     * toplar. Çıktı biçimi: `{"type":"result","responses":[{"type":"result","data":{"n":"n2"}}]}`.
     */
    private fun parseResults(output: String, challenges: List<String>): Map<String, String> = runCatching {
        val obj = JsonParser.`object`().from(output)
        val wanted = challenges.toSet()
        val solved = LinkedHashMap<String, String>()
        val responses = obj.getArray("responses") ?: return emptyMap()
        for (i in 0 until responses.size) {
            val data = (responses.get(i) as? com.grack.nanojson.JsonObject)?.getObject("data")
                ?: continue
            for (key in data.keys) {
                if (key in wanted) {
                    val value = data.getString(key)
                    if (value != null && value.isNotBlank()) solved[key] = value
                }
            }
        }
        solved
    }.getOrDefault(emptyMap())

    private fun resource(name: String): String? =
        YoutubeNsigSolver::class.java.getResourceAsStream("/dev/eytb/data/ejs/$name")
            ?.use { it.readBytes().toString(Charsets.UTF_8) }

    private companion object {
        /** yt-dlp-ejs `_construct_stdin`'deki yamalarla aynı (masa numarası: `lib` global). */
        const val SHIM = """
            function require(name) {
              const result = (lib?.lib ?? lib)[name];
              if (!result) { throw `Missing library: ${'$'}{name}`; }
              return result;
            }
            if (typeof structuredClone !== "function") {
              globalThis.structuredClone = function(x) { return JSON.parse(JSON.stringify(x)); };
            }
        """
    }
}
