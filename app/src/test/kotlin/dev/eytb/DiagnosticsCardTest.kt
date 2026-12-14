/*
 * eytb — GPL-3.0. Ticket 76 cihazsız kanıtı: **Tanılama kartı**.
 *
 * Üç soru:
 * 1. Kart çocuk modunda görünüyor mu? (tek çağrı yeri + PIN koşulu — kaynaktan okunur)
 * 2. Metinler sözü tutuyor mu? ("Hiçbir şey otomatik gönderilmez", sayaçlı satır)
 * 3. Dışa aktarma **tek** üreticiye mi bağlı? (kart kendi dosyasını yazmıyor)
 *
 * Saf testler: Compose/emülatör yok (ticket 68/71'in desenine uygun).
 */

package dev.eytb

import dev.eytb.crash.CrashDigest
import dev.eytb.playback.FailureKind
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiagnosticsCardTest {
    private fun source(name: String): String =
        listOf(File("src/main/kotlin/dev/eytb/$name"), File("app/src/main/kotlin/dev/eytb/$name"))
            .firstOrNull { it.isFile }
            ?.readText()
            ?: error("kaynak bulunamadı: $name (çalışma dizini ${File(".").absolutePath})")

    /**
     * **Çocuk modunda görünmez.** İki bağımsız kanıt:
     * - kart `:app` içinde **tek** yerde çağrılıyor (tanım + çağrı = 2 eşleşme);
     * - o ekranı açan **tek** yer `Screen.Parent -> if (unlocked)` dalı.
     *
     * "Gizle" bayrağı yok; yani bayrağın unutulması diye bir hata sınıfı da yok.
     */
    @Test
    fun `kart cocuk modunda gorunmez`() {
        val parentSource = source("ParentScreen.kt")
        assertEquals(1, Regex("""DiagnosticsCard\(""").findAll(parentSource).count(), "ParentScreen içinde tek çağrı olmalı")

        val wholeUi = File("src/main/kotlin/dev/eytb").let { if (it.isDirectory) it else File("app/src/main/kotlin/dev/eytb") }
        val total =
            wholeUi
                .listFiles { f -> f.name.endsWith(".kt") }!!
                .sumOf { file -> Regex("""DiagnosticsCard\(""").findAll(file.readText()).count() }
        assertEquals(2, total, "tanım + tek çağrı: başka yüzey kartı çağırmamalı")

        val root = source("EytbRoot.kt")
        assertEquals(1, Regex("""\bParentScreen\(""").findAll(root).count(), "ParentScreen tek çağrı yeri")
        val gate = root.indexOf("Screen.Parent -> if (unlocked)")
        assertTrue(gate >= 0, "PIN dalı bulunmalı")
        val parentCall = root.indexOf("ParentScreen(")
        assertTrue(parentCall > gate, "ParentScreen yalnız `if (unlocked)` dalının içinde")
        // Kapı ekranı: kilitliyken çocuk PIN ekranını görür, tanılamayı değil.
        assertTrue(root.substring(gate).contains("PinGateScreen"), "kilitli dal PIN ekranı")
    }

    /** Beklenen satırlar **birebir**: veli ne okuyorsa test onu sabitliyor. */
    @Test
    fun `tanilama metinleri vaadi tasir`() {
        assertEquals("Hiçbir şey otomatik gönderilmez", DiagnosticsTexts.NOTHING_SENT)
        assertEquals("Dışa aktar", DiagnosticsTexts.EXPORT)
        assertEquals("Sil", DiagnosticsTexts.DELETE)

        val twoDaysAgo = 1_700_000_000_000L
        val digest = CrashDigest(fileCount = 2, totalSeen = 3, lastSeenMs = twoDaysAgo - 2L * 24 * 60 * 60 * 1000, bytes = 4096)
        assertEquals(
            "Kayıtlı çökme: 2 · toplam 3 kez · en son 2 gün önce",
            DiagnosticsTexts.summary(digest, twoDaysAgo),
        )

        // Kenarlar: hiç kayıt yok → uydurma sayı yok; dün/bugün ayrı kelimeler.
        assertEquals("Kayıtlı çökme yok.", DiagnosticsTexts.summary(CrashDigest(0, 0, null, 0L), twoDaysAgo))
        assertEquals("dün", DiagnosticsTexts.ago(twoDaysAgo, twoDaysAgo - 24 * 60 * 60 * 1000L))
        assertEquals("bugün", DiagnosticsTexts.ago(twoDaysAgo, twoDaysAgo))

        // Silme onayı **sayıyla** konuşur (mevcut onay deseni).
        assertTrue(DiagnosticsTexts.deleteBody(digest).startsWith("2 kayıt (3 görülme) ve dışa aktarma kopyası silinir."))
    }

    /** Ticket 77 satırı: yalnız sayı > 0 ise, tek satır, en çok görülen tür. */
    @Test
    fun `bu hafta satiri yalniz sayi varken cikar`() {
        assertEquals(
            "Bu hafta 3 kez kodek hatası",
            DiagnosticsTexts.failureLine(mapOf(FailureKind.CODEC_UNSUPPORTED to 3)),
        )
        assertEquals(
            "Bu hafta 4 kez ağ hatası",
            DiagnosticsTexts.failureLine(
                mapOf(FailureKind.CODEC_UNSUPPORTED to 3, FailureKind.NO_NETWORK to 4),
            ),
        )
        assertNull(DiagnosticsTexts.failureLine(emptyMap()), "arıza yoksa satır yok")
        assertNull(DiagnosticsTexts.failureLine(mapOf(FailureKind.NO_NETWORK to 0)), "0 sayı satır üretmez")
    }

    /**
     * **Dışa aktarma tek üreticiye bağlı**: kart dosyayı kendi yazmıyor, `AppContainer`'dan
     * (`Diagnostics.write` → `CrashStore`'un redaksiyonlu yolu) istiyor ve `FileProvider` ile
     * paylaşıyor. Ağ niyeti, adres, `Log`/yükleme yolu yok — kartın kaynağında `INTERNET`,
     * `OkHttp`, `HttpURLConnection` kelimesi geçmemeli.
     */
    @Test
    fun `disa aktarma tek ureticiye baglanir`() {
        val card = source("DiagnosticsSection.kt")
        assertEquals(1, Regex("""container\.exportDiagnostics\(\)""").findAll(card).count())
        assertEquals(1, Regex("""FileProvider\.getUriForFile\(""").findAll(card).count())
        assertEquals(1, Regex("""Intent\.ACTION_SEND""").findAll(card).count())
        assertEquals(1, Regex("""container\.deleteDiagnostics\(\)""").findAll(card).count())

        listOf("OkHttp", "HttpURLConnection", "INTERNET", "java.net").forEach { forbidden ->
            assertTrue(!card.contains(forbidden), "kartta ağ izi olmamalı: $forbidden")
        }
        assertTrue(
            card.contains("\"\${context.packageName}\$AUTHORITY_SUFFIX\""),
            "yetki applicationId ile kurulmalı (manifest ile aynı)",
        )
    }
}
