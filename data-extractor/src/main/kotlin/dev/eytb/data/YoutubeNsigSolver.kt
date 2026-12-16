package dev.eytb.data

import com.grack.nanojson.JsonObject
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
 * ## Önbellek (hız — ADR-0018)
 * YouTube player JS'i bir oturumda aynı kalır (`jsUrl` hash'i sürüme bağlı). İlk çözüm
 * `output_preprocessed:true` ile istenir; yanıttaki `preprocessed_player` (~2.8 MB — player
 * AST'sinin ön-işlenmiş hali) saklanır. Sonraki çözümler `type:"preprocessed"` ile gider:
 * player JS'i 2 MB baştan ayrıştırılmaz — cihazda ölçüm: WebView'da ~0.55 sn → ~0.15-0.2 sn
 * (node: 0.8 sn → 0.2 sn). Çözülmüş `n` değerleri de aynı player sürümünde saklanır; aynı
 * değer bir daha çözülmez. Player JS parmak izi (`uzunluk` + `hashCode`) değişince (YouTube
 * player'ı döndürünce) iki önbellek de sıfırlanır. Motor yoksa/`preprocessed` bozuksa tam
 * player isteğine tek seferlik geri dönülür.
 *
 * Scriptler `:data-extractor` kaynaklarındadır (`dev/eytb/data/ejs/`), lisansı Unlicense
 * (`LICENSE` dosyası yanlarında; `docs/ATTRIBUTION.md`). Motor [JsEvaluator] ile verilir:
 * Android'de WebView (`:app`), testlerde sahte değerlendirici.
 */
/**
 * `preprocessed_player` çıktısının **kalıcı** deposu (ADR-0027). Varsayılan [None] bellek
 * dışına yazmaz; `:app` dosya tabanlı uygulama verir (`filesDir/yt-preprocessed`). Anahtar
 * player JS'in sha256'sıdır — player güncellenince eski dosya kendiliğinden devre dışı kalır.
 */
interface PreprocessedStore {
    fun load(key: String): String?

    fun save(key: String, preprocessed: String) {}

    object None : PreprocessedStore {
        override fun load(key: String): String? = null
    }
}

class YoutubeNsigSolver(
    private val js: JsEvaluator,
    private val store: PreprocessedStore = PreprocessedStore.None,
) {

    /** Player JS parmak izi — önbellekler bu değişince sıfırlanır. */
    private var playerKey: Long = 0L

    /** Kalıcı depo anahtarı: [playerJs] içeriğinin sha256'sı (player değişince yenilenir). */
    private var currentKey: String? = null

    /** yt-dlp-ejs'in `preprocessed_player` çıktısı (varsa). */
    private var preprocessed: String? = null

    /** Bu player sürümünde çözülmüş `n` değerleri (ham → çözülmüş). */
    private val solved = LinkedHashMap<String, String>()

    /**
     * [challenges] değerlerini [playerJs] içindeki `n` fonksiyonuyla çözer.
     * Başarısızsa (motor yok, script hatalı, çıktı beklenmedik) eksik/boş döner — çağıran
     * akışı adressiz bırakır, uydurma değer koymaz.
     */
    @Synchronized
    fun solve(playerJs: String, challenges: List<String>): Map<String, String> {
        if (challenges.isEmpty() || playerJs.isBlank()) return emptyMap()
        resetIfPlayerChanged(playerJs)
        val missing = challenges.filter { it !in solved }.distinct()
        if (missing.isNotEmpty() && !solveMissing(playerJs, missing)) {
            // Eksikler çözülemedi: elde ne varsa (istenen anahtarlardan) onu döndür.
            return wanted(challenges)
        }
        return wanted(challenges)
    }

    private fun wanted(challenges: List<String>): Map<String, String> =
        challenges.mapNotNull { raw -> solved[raw]?.let { raw to it } }.toMap()

    private fun resetIfPlayerChanged(playerJs: String) {
        val key = playerJs.length.toLong() * 31 + playerJs.hashCode()
        if (key != playerKey) {
            playerKey = key
            currentKey = fingerprintOf(playerJs)
            // Önce **disk** deposu (ADR-0027): süreç yeniden başladıysa ~2.9 MB ön-işlenmiş
            // player yeniden üretilmez (WebView'da ilk çağrı ~0.6–3 s).
            preprocessed = currentKey?.let { store.load(it) }
            solved.clear()
        }
    }

    /** Eksik `n` değerlerini çözer; önce `preprocessed` yolunu dener, olmazsa tam player. */
    private fun solveMissing(playerJs: String, missing: List<String>): Boolean {
        val cached = preprocessed
        if (cached != null) {
            val output = runScript(missing, preprocessedPlayer = cached, playerJs = null)
            if (output != null) {
                collect(output)
                if (missing.all { it in solved }) return true
            }
            // Önbellek bozuk/uyumsuz olabilir: at ve tam player ile dene.
            preprocessed = null
        }
        val output = runScript(missing, preprocessedPlayer = null, playerJs = playerJs) ?: return false
        collect(output)
        return missing.all { it in solved }
    }

    /** Çözücü scriptini kurup [JsEvaluator] ile çalıştırır; başarısızsa `null`. */
    private fun runScript(missing: List<String>, preprocessedPlayer: String?, playerJs: String?): String? {
        val lib = resource("yt.solver.lib.min.js") ?: return null
        val core = resource("yt.solver.core.min.js") ?: return null
        val requests = missing.joinToString(",") { challenge ->
            "{\"type\":\"n\",\"challenges\":[${JsonWriter.string(challenge)}]}"
        }
        val data = if (preprocessedPlayer != null) {
            "{\"type\":\"preprocessed\",\"preprocessed_player\":${JsonWriter.string(preprocessedPlayer)}," +
                "\"requests\":[$requests]}"
        } else {
            "{\"type\":\"player\",\"player\":${JsonWriter.string(playerJs.orEmpty())}," +
                "\"requests\":[$requests],\"output_preprocessed\":true}"
        }
        val script = "$lib\n$SHIM\n$core\nJSON.stringify(jsc.default($data));"
        return js.evaluate(script, "yt-solver")
    }

    /**
     * Çözücü çıktısını işler: `responses[].data` içindeki tüm `n` sonuçlarını [solved]'e ekler
     * ve varsa `preprocessed_player`'ı saklar.
     * Çıktı biçimi: `{"type":"result","responses":[{"type":"result","data":{"n":"n2"}}],
     * "preprocessed_player":"..."}`.
     */
    private fun collect(output: String) {
        val obj = runCatching { JsonParser.`object`().from(output) }.getOrNull() ?: return
        val responses = obj.getArray("responses")
        if (responses != null) {
            for (i in 0 until responses.size) {
                val data = (responses.get(i) as? JsonObject)?.getObject("data") ?: continue
                for (key in data.keys) {
                    val value = data.getString(key)
                    // **Geçerlilik kontrolü** (yt-dlp JSC ile aynı): çözücü bir istisna fırlattığında
                    // sonuç, ham challenge'ın kendisiyle biter (ya da aynısıdır). Böyle bir değeri
                    // "çözülmüş n" sanıp URL'ye yazmak yerine yok sayarız; format ham n ile 403 alır
                    // ve yedek zinciri devreye girer. Yanlış pozitif riski: meşru bir çözümün ham
                    // challenge ile bitmesi pratikte beklenmez (rastgele 11 karakterlik dizge).
                    if (!value.isNullOrBlank() && !value.endsWith(key)) solved[key] = value
                }
            }
        }
        val fresh = obj.getString("preprocessed_player")
        if (preprocessed == null && !fresh.isNullOrBlank()) {
            preprocessed = fresh
            currentKey?.let { store.save(it, fresh) }
        }
    }

    private fun fingerprintOf(playerJs: String): String =
        java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(playerJs.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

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
