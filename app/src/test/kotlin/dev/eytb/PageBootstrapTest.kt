package dev.eytb

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/**
 * `PageBootstrap` ayrıştırıcısı — Flow `PageBootstrapTest` vakalarının eytb portu:
 * sentetik ana sayfa `ytcfg.set` + `window.ytAtN` çağrılarının biçimini taşır.
 */
class PageBootstrapTest {

    @Test
    fun `challenge, ziyaretci, istemci surumu ve event id okunur`() {
        val boot = PageBootstrap.parse(page())

        assertEquals("prog", boot.program)
        assertEquals("gn", boot.globalName)
        assertEquals("https://www.google.com/js/bg/abc.js", boot.interpreterUrl)
        assertNull(boot.interpreterJavascript)
        assertEquals("CgtWaXNpdG9y=", boot.visitorData)
        assertEquals("2.20261201.00.00", boot.clientVersion)
        assertEquals("evt-2", boot.eventId)
    }

    @Test
    fun `content bayragi tokeni videoya baglar`() {
        assertEquals(
            PageBootstrap.Binding.CONTENT,
            PageBootstrap.parse(page(flags = "a=1&html5_generate_content_po_token=true")).binding,
        )
    }

    @Test
    fun `session bayragi tokeni ziyaretciye baglar`() {
        assertEquals(
            PageBootstrap.Binding.SESSION,
            PageBootstrap.parse(page(flags = "html5_generate_session_po_token=true")).binding,
        )
    }

    @Test
    fun `iki bayrak da yoksa baglama yoktur`() {
        assertEquals(PageBootstrap.Binding.NONE, PageBootstrap.parse(page(flags = "a=1")).binding)
    }

    @Test
    fun `gomsu interpreter url yerine okunur`() {
        val challenge =
            """{\x22bgChallenge\x22:{\x22program\x22:\x22p\x22,\x22globalName\x22:\x22g\x22,""" +
                """\x22interpreterJavascript\x22:{\x22privateDoNotAccessOrElseSafeScriptWrappedValue\x22:\x22var a=1;\x22}}}"""

        val boot = PageBootstrap.parse(page(challenge = challenge))

        assertEquals("var a=1;", boot.interpreterJavascript)
        assertNull(boot.interpreterUrl)
    }

    @Test
    fun `challenge yoksa reddedilir`() {
        assertThrows(IllegalStateException::class.java) {
            PageBootstrap.parse("<html>ytcfg.set({\"EVENT_ID\":\"x\"})</html>")
        }
    }

    @Test
    fun `baska istemci icin servis edilen sayfa reddedilir`() {
        assertThrows(IllegalArgumentException::class.java) {
            PageBootstrap.parse(page(clientName = "MWEB"))
        }
    }

    @Test
    fun `mweb sayfasi kendi istemci ve watch yapilandirmasiyla okunur`() {
        val boot =
            PageBootstrap.parse(
                page(
                    clientName = "MWEB",
                    watchConfig = "WEB_PLAYER_CONTEXT_CONFIG_ID_MWEB_WATCH",
                    flags = "html5_generate_session_po_token=true",
                ),
                clientName = "MWEB",
                watchConfigId = "WEB_PLAYER_CONTEXT_CONFIG_ID_MWEB_WATCH",
            )

        assertEquals(PageBootstrap.Binding.SESSION, boot.binding)
        assertEquals("prog", boot.program)
    }

    @Test
    fun `visitorData icindeki yuzde kodlamasi cozulur`() {
        val boot = PageBootstrap.parse(page(visitorData = "CgtWaXNpdG9y%3D"))
        assertEquals("CgtWaXNpdG9y=", boot.visitorData)
    }

    private fun page(
        flags: String = "html5_generate_content_po_token=true",
        clientName: String = "WEB",
        watchConfig: String = "WEB_PLAYER_CONTEXT_CONFIG_ID_KEVLAR_WATCH",
        visitorData: String = "CgtWaXNpdG9y%3D",
        challenge: String =
            """{\x22bgChallenge\x22:{\x22program\x22:\x22prog\x22,\x22globalName\x22:\x22gn\x22,""" +
                """\x22interpreterUrl\x22:{\x22privateDoNotAccessOrElseTrustedResourceUrlWrappedValue\x22:\x22//www.google.com/js/bg/abc.js\x22}}}""",
    ): String =
        """
        <html><script>ytcfg.set({"EVENT_ID":"evt-1"});</script>
        <script>ytcfg.set({"EVENT_ID":"evt-2","VISITOR_DATA":"$visitorData",
          "INNERTUBE_CONTEXT":{"client":{"clientName":"$clientName","clientVersion":"2.20261201.00.00"}},
          "WEB_PLAYER_CONTEXT_CONFIGS":{"$watchConfig":{"serializedExperimentFlags":"$flags"}}});</script>
        <script>window.ytAtN({'R': '$challenge', 'S': 1});</script></html>
        """.trimIndent()
}
