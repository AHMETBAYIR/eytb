package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Ses manifestinin `AdaptationSet@lang` etiketi (2026-12-16): extractor `zh` yazıyordu, biz
 * `zh-Hans`/`zh-Hant` ayrımını koruyoruz ki iki Çince dublaj menüde karışmasın.
 */
class DashManifestsLanguageTest {

    private val mpd =
        "<MPD><Period><AdaptationSet id=\"0\" lang=\"zh\" mimeType=\"audio/mp4\">" +
            "<Role schemeIdUri=\"urn:mpeg:DASH:role:2011\" value=\"dub\"/>" +
            "<Representation id=\"140\"/></AdaptationSet></Period></MPD>"

    @Test
    fun `tam dil kodu lang etiketini degistirir - representation id korunur`() {
        val out = DashManifests.withLanguage(mpd, "zh-Hans")

        assertTrue("lang=\"zh-Hans\"" in out)
        assertFalse("lang=\"zh\"" in out)
        // Representation id'sine dokunulmaz (tek `lang` özniteliği hedeflendi).
        assertTrue("<Representation id=\"140\"/>" in out)
    }

    @Test
    fun `lang etiketi yoksa eklenir - uydurma dil yazilmaz`() {
        val noLang = "<MPD><Period><AdaptationSet id=\"0\" mimeType=\"audio/mp4\">"
        assertTrue("lang=\"tr\"" in DashManifests.withLanguage(noLang, "tr"))
        assertEquals(noLang, DashManifests.withLanguage(noLang, null))
        assertEquals(noLang, DashManifests.withLanguage(noLang, "") )
        assertEquals(noLang, DashManifests.withLanguage(noLang, "und"))
    }

    @Test
    fun `dil yoksa manifest aynen kalir`() {
        assertEquals(mpd, DashManifests.withLanguage(mpd, null))
        assertEquals(mpd, DashManifests.withLanguage(mpd, "  "))
    }
}
