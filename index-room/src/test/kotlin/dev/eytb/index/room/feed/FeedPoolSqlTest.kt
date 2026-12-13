package dev.eytb.index.room.feed

import dev.eytb.index.room.RoomFeedPool
import dev.eytb.index.room.IndexDao
import java.io.File
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/**
 * Akış havuzunun **iki yapısal değişmezi** (ticket 35) — `SearchSqlContractTest`'in
 * akış tarafındaki kardeşi:
 *
 * 1. **Havuz allowlist ile süzülür.** Süzme Kotlin'de değil `WHERE` cümlesinde; cümle
 *    kaybolursa sorgu hiç satır döndürmez (fail-closed), Kotlin `filter { }` satırı
 *    kaybolursa sonuç sessizce allowlist dışına taşardı (ADR-0001).
 * 2. **Sınır yok.** `LIMIT` eklemek "sessiz kesme" olurdu (ticket 29): akış, indeksteki
 *    izinli havuzun tamamından kurulur. Bu yüzden cümle **yokluğuyla** test ediliyor.
 *
 * SQL `@Query` anotasyonundan okunamaz (Room'un anotasyonu `RetentionPolicy.CLASS`,
 * ölçüm: `search/SearchSqlContractTest` KDoc'u); bu yüzden KSP'nin ürettiği
 * `IndexDao_Impl` okunuyor — test edilen şey **çalışan** SQL.
 */
class FeedPoolSqlTest {

    @Test
    fun `uretilen havuz sorgusu allowlist ile suzulur`() {
        val body = generatedDaoSource().also { assumeTrue(it != null, "KSP çıktısı yok") }!!
            .let(::feedPoolBody)

        assertAll(
            { assertTrue(body.contains("WHERE v.channel_id IN ("), body) },
            // Sıra yenilik ekseninde: tarihi bilinmeyenler sonda.
            { assertTrue(body.contains("ORDER BY v.uploaded_at IS NULL"), body) },
            { assertTrue(body.contains("v.uploaded_at DESC"), body) },
            // Sessiz kesme yok: akış havuzunda LIMIT cümlesi **bulunmamalı**.
            { assertFalse(body.contains("LIMIT"), body) },
            // Havuz bir arama değil: FTS'e hiç dokunmuyor.
            { assertFalse(body.contains("video_fts"), body) },
        )
    }

    @Test
    fun `bos allowlist sorgu calistirmadan bos doner`() {
        // `x IN ()` SQLite'ta sözdizimi hatasıdır; boş liste yolu SQL'e hiç inmemeli.
        var touched: String? = null
        val dao = java.lang.reflect.Proxy.newProxyInstance(
            IndexDao::class.java.classLoader,
            arrayOf(IndexDao::class.java),
        ) { _, method, _ ->
            touched = method.name
            throw AssertionError("boş allowlist'te DAO çağrıldı: ${method.name}")
        } as IndexDao

        assertAll(
            { assertTrue(RoomFeedPool(dao).pool(emptyList()).isEmpty()) },
            { assertTrue(touched == null, "boş allowlist'te DAO çağrıldı: $touched") },
        )
    }

    // --- yardımcılar --------------------------------------------------------

    private fun generatedDaoSource(): String? {
        val roots = listOf(
            "build/generated/ksp/debug/kotlin/dev/eytb/index/room/IndexDao_Impl.kt",
            "build/generated/ksp/debug/java/dev/eytb/index/room/IndexDao_Impl.java",
        )
        val bases = listOfNotNull(System.getProperty("user.dir"), System.getProperty("basedir"))
        return roots.firstNotNullOfOrNull { relative ->
            bases.map { File(it, relative) }.firstOrNull { it.isFile }?.readText()
        }
    }

    /** `feedPool` metodunun gövdesi (SQL parça parça birleştiriliyor; test edilen o). */
    private fun feedPoolBody(source: String): String {
        val start = source.indexOf("fun feedPool(")
        if (start < 0) return ""
        val rest = source.substring(start + 1)
        val next = Regex("\\n  (public|private|internal) override fun ").find(rest)
        val end = next?.range?.first ?: rest.length
        return rest.substring(0, end).replace(Regex("\\s+"), " ")
    }
}
