package dev.eytb

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser

/**
 * YouTube **ana sayfasının** kendi oynatıcısına verdiği attestation başlangıcı:
 * `ytcfg.set` içindeki `INNERTUBE_CONTEXT` (ziyaretçi + istemci sürümü), `EVENT_ID`,
 * deneysel bayraklardan PO-token bağlaması (`CONTENT` = videoId, `SESSION` = ziyaretçi)
 * ve sayfanın gömdüğü BotGuard challenge'ı (`window.ytAtN`).
 *
 * **Kaynak: Flow (GPL-3.0), commit `1ee128f`**,
 * `app/src/main/java/io/github/aedev/flow/utils/potoken/PageBootstrap.kt`
 * (Flow bunu PipePipe'ın `YoutubePageAttestationBootstrap`'ından GPL-3.0 olarak
 * uyarlamıştır). Bu dosya Flow'un ayrıştırma kurallarını nanojson ile aynen uygular:
 * `ytcfg.set` ve `window.ytAtN` çağrılarını parantez/nesne sınırlarına göre bulur,
 * JS dizgi kaçışlarını çözer ve `bgChallenge` alanını okur. Ayrıntı: `docs/ATTRIBUTION.md`.
 *
 * Neden gerekli: `jnn-pa` `Waa/Create` ile alınan challenge'dan üretilen token WEB SABR
 * oturumunda "attestation pending" kalıp 60 s'de kesilir; sayfanın kendi challenge'ı
 * (`EVENT_ID`, sayfanın origin'i, WebView'un kendi UA'sı) ile üretilen token GVS
 * tarafından oturum boyunca attested sayılır.
 */
internal data class PageBootstrap(
    val visitorData: String,
    val clientVersion: String,
    val eventId: String,
    val binding: Binding,
    val program: String,
    val globalName: String,
    val interpreterJavascript: String?,
    val interpreterUrl: String?,
    val origin: String = "https://www.youtube.com",
) {
    enum class Binding { CONTENT, SESSION, NONE }

    companion object {
        private const val YTCFG = "ytcfg.set"
        private const val AT_N = "window.ytAtN"
        private val R_PROPERTY = Regex("""['"]R['"]\s*:\s*(['"])""")

        fun parse(
            html: String,
            clientName: String = "WEB",
            watchConfigId: String = "WEB_PLAYER_CONTEXT_CONFIG_ID_KEVLAR_WATCH",
        ): PageBootstrap {
            val challengeCall =
                objectCalls(html, AT_N).firstNotNullOfOrNull { (start, arg) ->
                    challenge(arg)?.let { start to it }
                } ?: error("home page has no ytAtN challenge")
            val configs =
                objectCalls(html, YTCFG)
                    .filter { it.first < challengeCall.first }
                    .mapNotNull { (_, arg) ->
                        runCatching { JsonParser.`object`().from(arg) }.getOrNull()
                    }
            val clientConfig =
                configs.lastOrNull { it.getObject("INNERTUBE_CONTEXT") != null }
                    ?: error("home page has no INNERTUBE_CONTEXT")
            val eventId =
                configs.mapNotNull { it.string("EVENT_ID") }.lastOrNull()
                    ?: error("home page has no EVENT_ID")
            val visitorData =
                (clientConfig.string("EOM_VISITOR_DATA") ?: clientConfig.string("VISITOR_DATA"))
                    ?.replace("%3D", "=", ignoreCase = true)
                    ?: error("home page has no visitor data")
            val client =
                clientConfig.getObject("INNERTUBE_CONTEXT")?.getObject("client")
                    ?: error("home page has no client context")
            require(client.string("clientName") == clientName) {
                "home page client is ${client.string("clientName")}"
            }
            val clientVersion = client.string("clientVersion") ?: error("home page has no client version")
            val watch =
                clientConfig.getObject("WEB_PLAYER_CONTEXT_CONFIGS")
                    ?.getObject(watchConfigId)
            val flags =
                watch?.string("serializedExperimentFlags").orEmpty().split('&').associate {
                    val eq = it.indexOf('=')
                    if (eq < 0) it to "true" else it.substring(0, eq) to it.substring(eq + 1)
                }
            val binding =
                when {
                    flags["html5_generate_content_po_token"] == "true" -> Binding.CONTENT
                    flags["html5_generate_session_po_token"] == "true" -> Binding.SESSION
                    watch == null -> Binding.CONTENT
                    else -> Binding.NONE
                }
            val c = challengeCall.second
            return PageBootstrap(
                visitorData = visitorData,
                clientVersion = clientVersion,
                eventId = eventId,
                binding = binding,
                program = c[0]!!,
                globalName = c[1]!!,
                interpreterJavascript = c[2],
                interpreterUrl = c[3],
            )
        }

        private fun JsonObject.string(key: String): String? =
            runCatching { getString(key) }.getOrNull()?.takeIf { it.isNotEmpty() }

        /** program, globalName, interpreter JS, interpreter URL. */
        private fun challenge(argument: String): List<String?>? {
            val property = R_PROPERTY.find(argument) ?: return null
            val quote = property.groupValues[1].single()
            val raw =
                runCatching { decodeJsString(argument, property.range.last + 1, quote) }.getOrNull()
                    ?: return null
            val bg =
                runCatching { JsonParser.`object`().from(raw).getObject("bgChallenge") }.getOrNull()
                    ?: return null
            val js =
                bg.getObject("interpreterJavascript")
                    ?.string("privateDoNotAccessOrElseSafeScriptWrappedValue")
            val url =
                bg.getObject("interpreterUrl")
                    ?.string("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue")
                    ?.let { if (it.startsWith("//")) "https:$it" else it }
            val program = runCatching { bg.getString("program") }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: return null
            val globalName = runCatching { bg.getString("globalName") }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: return null
            if (js == null && url == null) return null
            return listOf(program, globalName, js, url)
        }

        private fun objectCalls(
            source: String,
            callee: String,
        ): List<Pair<Int, String>> {
            val calls = mutableListOf<Pair<Int, String>>()
            var from = 0
            while (true) {
                val start = source.indexOf(callee, from)
                if (start < 0) return calls
                var i = start + callee.length
                while (i < source.length && source[i].isWhitespace()) i++
                if (i >= source.length || source[i] != '(') {
                    from = start + callee.length
                    continue
                }
                i++
                while (i < source.length && source[i].isWhitespace()) i++
                if (i >= source.length || source[i] != '{') {
                    from = i
                    continue
                }
                val end = objectEnd(source, i)
                if (end < 0) {
                    from = i + 1
                    continue
                }
                calls += start to source.substring(i, end + 1)
                from = end + 1
            }
        }

        private fun objectEnd(
            source: String,
            start: Int,
        ): Int {
            var depth = 0
            var quote = '\u0000'
            var escaped = false
            for (i in start until source.length) {
                val ch = source[i]
                if (quote != '\u0000') {
                    when {
                        escaped -> escaped = false
                        ch == '\\' -> escaped = true
                        ch == quote -> quote = '\u0000'
                    }
                    continue
                }
                when (ch) {
                    '\'', '"' -> quote = ch
                    '{' -> depth++
                    '}' -> if (--depth == 0) return i
                }
            }
            return -1
        }

        private fun decodeJsString(
            source: String,
            start: Int,
            quote: Char,
        ): String {
            val out = StringBuilder()
            var i = start
            while (i < source.length) {
                val ch = source[i++]
                if (ch == quote) return out.toString()
                if (ch != '\\') {
                    out.append(ch)
                    continue
                }
                if (i >= source.length) break
                when (val e = source[i++]) {
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000C')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'v' -> out.append('\u000B')
                    'x' -> {
                        if (i + 2 > source.length) break
                        out.append(source.substring(i, i + 2).toInt(16).toChar())
                        i += 2
                    }

                    'u' -> {
                        if (i + 4 > source.length) break
                        out.append(source.substring(i, i + 4).toInt(16).toChar())
                        i += 4
                    }

                    '\n' -> Unit
                    else -> out.append(e)
                }
            }
            error("unterminated JS string")
        }
    }
}
