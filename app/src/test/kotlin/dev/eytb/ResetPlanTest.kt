package dev.eytb

import dev.eytb.auth.AttemptState
import dev.eytb.auth.ParentPinStore
import dev.eytb.auth.PinHasher
import dev.eytb.auth.PinRecord
import dev.eytb.policy.ProfileDeletion
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TrustedClock
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Tüm veriyi sıfırla** (ticket 45) — emülatörsüz.
 *
 * `:app`'in JVM testinde `ParentStore`/SQLite depoları kurulamaz (Context ister). Burada
 * sınanan şey **plan ve karar**: hangi depoların kapsandığı, yazılı onayın kuralı ve
 * sıfırlama sonrası PIN'in reddedilmesi (`:auth` arayüzü üzerinden).
 *
 * ## Tamlık nöbetçisi
 *
 * Son test `AppContainer.kt` **kaynağını** okuyup depo yapıcılarını [ResetStore] ile
 * karşılaştırıyor. Dokuzuncu bir depo eklenip plana yazılmazsa test kırmızı olur: eksik
 * depo, "sıfırlandı" diyen bir kurulumda hayatta kalan veri demektir.
 */
class ResetPlanTest {

    private val now = Instant.parse("2026-12-15T09:20:00Z")
    private val pin = "111111"

    /** `:auth` arayüzü: üretimde aynı arayüzü `ParentStore` uyguluyor. */
    private class FakePinStore(record: PinRecord?, var state: AttemptState = AttemptState()) : ParentPinStore {

        var record: PinRecord? = record

        override fun pinRecord(): PinRecord? = record

        override fun savePin(record: PinRecord) {
            this.record = record
        }

        override fun load(): AttemptState = state

        override fun save(state: AttemptState) {
            this.state = state
        }
    }

    private fun session(store: FakePinStore): ParentSession {
        val clock = TrustedClock.fresh(
            zone = ZoneId.of("UTC"),
            wallNow = { now },
            elapsedNow = { Duration.ZERO },
            bootNow = { 0 },
        )
        return ParentSession(store, clock)
    }

    @Test
    fun `sifirlama sekiz depoyu de temizler`() {
        val visited = LinkedHashMap<ResetStore, Boolean>()

        val outcomes = ResetRunner.run { store ->
            visited[store] = true
            true
        }

        assertEquals(ResetStore.entries.toList(), outcomes.map { it.store }, "plan sırası korunmalı")
        assertEquals(9, ResetStore.entries.size, "dokuz depo: yeni depo eklendiyse sıfırlama planına da eklenmeli")
        assertEquals(ResetStore.entries.toSet(), visited.keys.toSet(), "kapsanmayan depo kalmamalı")
        assertTrue(outcomes.all { it.wiped }, "hepsi başarılı olmalı: ${outcomes.filterNot { it.wiped }}")
    }

    @Test
    fun `yanlis onay yazisi reddedilir`() {
        val refused = listOf("", "sifirla", "Sıfırla", "SIFIRLA ", " SIFIRLA", "Sifirla", "SIFIRLA!", "SIFIRLAA")
        for (wrong in refused) {
            assertEquals(
                ResetPlan.Confirmation.Refused(wrong),
                ResetPlan.decide(wrong),
                "kabul edilmemeli: '$wrong'",
            )
        }

        assertEquals(ResetPlan.Confirmation.Confirmed, ResetPlan.decide(ResetPlan.CONFIRM_TEXT))
    }

    @Test
    fun `sifirlama sonrasi eski pin reddedilir`() = runBlocking {
        val store = FakePinStore(PinHasher.create(pin.toCharArray()))
        val session = session(store)

        assertEquals(AttemptResult.Unlocked, session.attempt(pin, now), "başlangıçta eski PIN geçerli")

        // Sıfırlama: `ParentStore.wipeForGood()` → prefs.clear(); geride PIN kaydı kalmaz.
        store.record = null

        assertEquals(
            AttemptResult.Unavailable,
            session.attempt(pin, now),
            "kayıt yok = fail-closed; eski PIN kabul edilemez",
        )
        assertNull(store.pinRecord())
    }

    @Test
    fun `sifirlama profilsiz duruma doner`() {
        val profileIds = mutableListOf(ProfileId("p-a"), ProfileId("p-b"))
        val store = FakePinStore(PinHasher.create(pin.toCharArray()))

        // Ticket 44 kuralı **silmede** geçerli: iki profilden biri silinebilir, son kalan
        // silinemez. Sıfırlama bu yoldan geçmiyor, kuralı da gevşetmiyor.
        assertTrue(ProfileDeletion.decide(profileIds, profileIds[0]) is ProfileDeletion.Allowed)
        assertTrue(ProfileDeletion.decide(listOf(profileIds[0]), profileIds[0]) is ProfileDeletion.RefusedLastProfile)

        // Sıfırlama: PARENT deposu gider → profil yok, PIN yok (ilk kurulum).
        val outcomes = ResetRunner.run { target ->
            if (target == ResetStore.PARENT) {
                profileIds.clear()
                store.record = null
            }
            true
        }
        assertEquals(9, outcomes.size)

        assertTrue(profileIds.isEmpty(), "sıfırlama profilsiz duruma döner")
        assertNull(store.pinRecord(), "sıfırlama PIN kaydını da götürür")
        assertTrue(
            ProfileDeletion.decide(profileIds, ProfileId("p-a")) is ProfileDeletion.NotFound,
            "profilsiz kurulumda silinecek profil yok (istisna değil, karar)",
        )
    }

    /**
     * **Tamlık nöbetçisi.** `AppContainer`'daki her depo alanı planla eşleşmeli.
     *
     * Neden kaynak taraması: `:app`'in JVM testinde `AppContainer` kurulamıyor (Context
     * ister) ve depo alanları `private`. Tarama, alan tanımlarını (4 boşluk girinti +
     * `val`) okuyor; iç içe `RoomSearchStore(...)` gibi **depo olmayan** sarmalayıcılar bu
     * desene takılmıyor.
     */
    @Test
    fun `sifirlama plani appcontainer daki butun depolari kapsar`() {
        val found = storeConstructions(appContainerSource())
        val planned = ResetStore.entries.map { it.storeClass }.toSet()

        assertEquals(
            planned,
            found,
            "AppContainer'daki depolar sıfırlama planıyla aynı olmalı. " +
                "Plana eklenmemiş: ${found - planned} · AppContainer'da olmayan: ${planned - found}",
        )
        assertEquals(9, found.size, "sıfırlama dokuz depo kapsar; onuncu depo plana eklenmeli")

        // Onay ekranı ticket'ın saydığı satırları **gerçekten** gösteriyor mu?
        val labels = ResetPlan.labels().joinToString(" | ")
        for (required in listOf("profiller", "izleme geçmişi", "listeler", "denetim kaydı", "arama indeksi", "indirilen dosyalar")) {
            assertTrue(labels.contains(required), "onay ekranında '$required' satırı yok: $labels")
        }
    }

    // ------------------------------------------------------------- kaynak taraması

    private fun storeClassPattern(): Regex =
        Regex(
            """\b([A-Z][A-Za-z0-9]*(?:Store|Journal|DenialLog|IndexDatabase))\b\s*(?=\(|\.\s*(?:open|create|build)\s*\()""",
        )

    /** Alan tanımları: `val x = FooStore(context)` / `private val y: FooStore = FooStore(...)`. */
    private fun fieldLinePattern(): Regex = Regex("""^ {4}(?:private |internal |public |protected )?val [A-Za-z0-9_]+.*""")

    private fun storeConstructions(source: String): Set<String> {
        val code = source
            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("""//[^\n]*"""), " ")

        val names = sortedSetOf<String>()
        for (line in code.lineSequence()) {
            if (!fieldLinePattern().matches(line)) continue
            for (match in storeClassPattern().findAll(line)) {
                names += match.groupValues[1]
            }
        }
        return names
    }

    /**
     * `AppContainer.kt` — Gradle testleri modül dizininde koşar (`app/`), ama çalışma
     * dizini değişirse üst dizinlerde aranıyor.
     */
    private fun appContainerSource(): String {
        val relative = "app/src/main/kotlin/dev/eytb/AppContainer.kt"
        val moduleLocal = File("src/main/kotlin/dev/eytb/AppContainer.kt")

        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }

        assertTrue(
            moduleLocal.isFile,
            "AppContainer.kt bulunamadı (çalışma dizini: ${File("").absolutePath})",
        )
        return moduleLocal.readText()
    }
}
