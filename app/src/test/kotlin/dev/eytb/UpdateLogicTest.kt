/*
 * eytb — GPL-3.0. Uygulama içi güncelleyicinin saf mantığı (ADR-0034) için JVM testleri:
 * sürüm karşılaştırma, GitHub Releases JSON ayrıştırma, adres izin listesi, SHA256SUMS
 * çözümleme/karşılaştırma ve dosya özeti. Ağ yok, Android yok.
 */

package dev.eytb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateLogicTest {

    private fun assetLine(
        name: String,
        tag: String = "v0.11.0",
        size: Long = 123456L,
        url: String = "https://github.com/AHMETBAYIR/eytb/releases/download/$tag/$name",
    ): String = """{"name":"$name","browser_download_url":"$url","size":$size}"""

    private fun releaseJson(
        tag: String = "v0.11.0",
        draft: Boolean = false,
        prerelease: Boolean = false,
        body: String = "eytb 0.11.0\n\n- düzeltme",
        assets: List<String> = listOf(
            assetLine("eytb-0.11.0.apk", tag),
            assetLine("SHA256SUMS", tag, size = 90L),
        ),
    ): String = buildString {
        append("{")
        append("\"tag_name\":\"$tag\",")
        append("\"draft\":$draft,")
        append("\"prerelease\":$prerelease,")
        append("\"body\":\"${body.replace("\n", "\\n")}\",")
        append("\"assets\":[")
        append(assets.joinToString(","))
        append("]}")
    }

    @Test
    fun `surum karsilastirmasi sayisal ve toleransli`() {
        assertTrue(compareVersions("0.9.9", "0.10.0") < 0)
        assertTrue(compareVersions("0.10.0", "0.9.9") > 0)
        assertEquals(0, compareVersions("0.10.2", "v0.10.2"))
        assertEquals(0, compareVersions("v1.2", "1.2.0"))
        assertTrue(compareVersions("1.2.3", "1.2.4") < 0)
        assertTrue(compareVersions("1.10", "1.9.9") > 0)
        assertEquals(0, compareVersions("0.10.2-beta", "0.10.2"))
        assertTrue(compareVersions("0.10.2", "0.10.2.1") < 0)
    }

    @Test
    fun `yeni surum yaniti ayrıştırılır`() {
        val check = parseLatestReleaseJson(releaseJson(), "0.10.2")
        val available = assertIs<UpdateCheck.Available>(check)
        val info = available.info
        assertEquals("0.11.0", info.version)
        assertEquals("eytb-0.11.0.apk", info.apkName)
        assertEquals(
            "https://github.com/AHMETBAYIR/eytb/releases/download/v0.11.0/eytb-0.11.0.apk",
            info.apkUrl,
        )
        assertEquals(
            "https://github.com/AHMETBAYIR/eytb/releases/download/v0.11.0/SHA256SUMS",
            info.sumsUrl,
        )
        assertEquals(123456L, info.size)
        assertTrue(info.notesShort.orEmpty().contains("eytb 0.11.0"))
        assertFalse(info.notesShort.orEmpty().contains("\n"))
    }

    @Test
    fun `ayni veya eski surum guncel doner`() {
        assertIs<UpdateCheck.UpToDate>(
            parseLatestReleaseJson(releaseJson(tag = "v0.10.2"), "0.10.2"),
        )
        assertIs<UpdateCheck.UpToDate>(
            parseLatestReleaseJson(releaseJson(tag = "v0.10.1"), "0.10.2"),
        )
        assertEquals(
            "0.10.2",
            assertIs<UpdateCheck.UpToDate>(
                parseLatestReleaseJson(releaseJson(tag = "v0.10.2"), "0.10.2"),
            ).current,
        )
    }

    @Test
    fun `SHA256SUMS veya APK eksikse hata`() {
        val withoutSums = parseLatestReleaseJson(
            releaseJson(assets = listOf(assetLine("eytb-0.11.0.apk"))),
            "0.10.2",
        )
        assertIs<UpdateCheck.Error>(withoutSums)

        val withoutApk = parseLatestReleaseJson(
            releaseJson(assets = listOf(assetLine("SHA256SUMS"))),
            "0.10.2",
        )
        assertIs<UpdateCheck.Error>(withoutApk)
    }

    @Test
    fun `tek apk yedegi kabul edilir birden cok apk hata`() {
        val fallback = parseLatestReleaseJson(
            releaseJson(
                assets = listOf(
                    assetLine("eytb-universal.apk"),
                    assetLine("SHA256SUMS"),
                ),
            ),
            "0.10.2",
        )
        assertEquals(
            "eytb-universal.apk",
            assertIs<UpdateCheck.Available>(fallback).info.apkName,
        )

        val ambiguous = parseLatestReleaseJson(
            releaseJson(
                assets = listOf(
                    assetLine("eytb-arm64.apk"),
                    assetLine("eytb-armeabi.apk"),
                    assetLine("SHA256SUMS"),
                ),
            ),
            "0.10.2",
        )
        assertIs<UpdateCheck.Error>(ambiguous)
    }

    @Test
    fun `taslak ve on surum guvenle reddedilir`() {
        assertIs<UpdateCheck.Error>(
            parseLatestReleaseJson(releaseJson(draft = true), "0.10.2"),
        )
        assertIs<UpdateCheck.Error>(
            parseLatestReleaseJson(releaseJson(prerelease = true), "0.10.2"),
        )
    }

    @Test
    fun `bozuk JSON ve eksik etiket hata`() {
        assertIs<UpdateCheck.Error>(parseLatestReleaseJson("{bozuk", "0.10.2"))
        assertIs<UpdateCheck.Error>(parseLatestReleaseJson("[]", "0.10.2"))
        assertIs<UpdateCheck.Error>(
            parseLatestReleaseJson("{\"assets\":[]}", "0.10.2"),
        )
    }

    @Test
    fun `izin listesi disindaki adresler reddedilir`() {
        val good = "https://github.com/AHMETBAYIR/eytb/releases/download/v0.11.0/eytb-0.11.0.apk"
        assertTrue(isAllowedReleaseUrl(good))
        assertTrue(
            isAllowedReleaseUrl(
                "https://github.com/AHMETBAYIR/eytb/releases/download/v0.11.0/SHA256SUMS",
            ),
        )
        listOf(
            "http://github.com/AHMETBAYIR/eytb/releases/download/v0.11.0/eytb-0.11.0.apk",
            "https://evil.example/AHMETBAYIR/eytb/releases/download/v0.11.0/eytb-0.11.0.apk",
            "https://github.com.evil.example/AHMETBAYIR/eytb/releases/download/v0/eytb.apk",
            "https://github.com/other/eytb/releases/download/v0.11.0/eytb-0.11.0.apk",
            "https://github.com/AHMETBAYIR/eytb/releases/tag/v0.11.0",
            "https://api.github.com/repos/AHMETBAYIR/eytb/releases/latest",
            "https://user@github.com/AHMETBAYIR/eytb/releases/download/v0/eytb.apk",
            "https://github.com:8443/AHMETBAYIR/eytb/releases/download/v0/eytb.apk",
            "https://github.com/AHMETBAYIR/eytb/releases/download/v0/../evil.apk",
            "https://github.com/AHMETBAYIR/eytb/releases/download/v0/eytb.apk?x=1",
            "",
        ).forEach { bad ->
            assertFalse(isAllowedReleaseUrl(bad), "reddedilmeli: $bad")
        }

        val evilApk = parseLatestReleaseJson(
            releaseJson(
                assets = listOf(
                    assetLine("eytb-0.11.0.apk", url = "https://evil.example/eytb.apk"),
                    assetLine("SHA256SUMS"),
                ),
            ),
            "0.10.2",
        )
        assertIs<UpdateCheck.Error>(evilApk)
    }

    @Test
    fun `SHA256SUMS cozumleme bicimleri`() {
        val hash = "a".repeat(64)
        val other = "B".repeat(64)
        val text =
            "\n$hash  eytb-0.11.0.apk\r\n" +
                "$other *other.apk\n" +
                "  ${"C".repeat(64)}   eytb-extra.apk  \n"
        assertEquals(hash, parseSha256Sums(text, "eytb-0.11.0.apk"))
        assertEquals("b".repeat(64), parseSha256Sums(text, "other.apk"))
        assertEquals("c".repeat(64), parseSha256Sums(text, "eytb-extra.apk"))
        assertNull(parseSha256Sums(text, "yok.apk"))
        assertNull(parseSha256Sums("$hash  eytb-0.11.0.apk", "başka.apk"))
        assertNull(parseSha256Sums("kısa  eytb-0.11.0.apk", "eytb-0.11.0.apk"))
        assertNull(parseSha256Sums("${"g".repeat(64)}  eytb-0.11.0.apk", "eytb-0.11.0.apk"))
    }

    @Test
    fun `SHA256 karsilastirma harf buyuklugu ve bicim`() {
        val lower = "0123456789abcdef".repeat(4)
        val upper = lower.uppercase()
        assertTrue(verifySha256(lower, lower))
        assertTrue(verifySha256(upper, lower))
        assertFalse(verifySha256(lower, "f" + lower.drop(1)))
        assertFalse(verifySha256("kısa", lower))
        assertFalse(verifySha256("g".repeat(64), lower))
    }

    @Test
    fun `kisa notlar kirpilir ve satir sonu katlanir`() {
        assertEquals("abc def", shortenNotes("  abc\n\n  def "))
        assertNull(shortenNotes(null))
        assertNull(shortenNotes("   "))
        val long = shortenNotes("x".repeat(600)).orEmpty()
        assertEquals(NOTES_LIMIT + 1, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun `sha256Hex kucuk harf 64 hex verir ve kurcalanma yakalanir`() {
        val bytes = "eytb apk içeriği".toByteArray()
        val expected = sha256Hex(bytes)
        assertEquals(64, expected.length)
        assertTrue(expected.all { it in '0'..'9' || it in 'a'..'f' })
        assertTrue(verifySha256(expected, sha256Hex(bytes)))
        // Bayt dizisi değişirse özet değişir: indirme doğrulaması bunu yakalar.
        assertFalse(verifySha256(expected, sha256Hex("kurcalanmış içerik".toByteArray())))
    }

    @Test
    fun `formatMegabytes bayti onda bir mb yazar`() {
        assertEquals("0.0", formatMegabytes(0L))
        assertEquals("0.1", formatMegabytes(153_600L))
        assertEquals("1.0", formatMegabytes(1024L * 1024L))
        // 12,3 MiB'nin biraz üstü: tam bölme eşiğin altına düşmesin.
        assertEquals("12.3", formatMegabytes(12_901_484L))
        assertEquals("13.3", formatMegabytes(13_952_664L))
    }

    @Test
    fun `gunluk guncelleme denetimi gunde bir kez yapilir`() {
        assertTrue(updateCheckDue(null, "2026-12-16"), "hiç denetlenmediyse due")
        assertFalse(updateCheckDue("2026-12-16", "2026-12-16"), "aynı gün tekrar denetlenmez")
        assertTrue(updateCheckDue("2026-12-15", "2026-12-16"), "gün değişince denetlenir")
    }

    @Test
    fun `guncelleme popupi gunde en fazla bir kez gosterilir`() {
        assertTrue(updatePromptDue(null, "2026-12-16"), "bugün gösterilmediyse")
        assertFalse(updatePromptDue("2026-12-16", "2026-12-16"), "aynı gün ikinci popup yok")
        assertTrue(updatePromptDue("2026-12-15", "2026-12-16"), "yeni gün yeniden gösterilir")
    }
}
