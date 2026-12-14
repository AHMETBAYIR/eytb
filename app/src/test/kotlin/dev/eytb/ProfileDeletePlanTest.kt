package dev.eytb

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test

/**
 * **Profil silme bütünlüğü** (parite #13) — emülatörsüz.
 *
 * `:app`'in JVM testinde `AppContainer`/`ParentStore` kurulamıyor (Context ister) ve
 * `deleteProfile` `private` depoları siliyor. Burada sınanan şey **plan, sıra** ve
 * **yazılmış çağrı**: hangi depoların kapsandığı, ayarların en sonda olduğu ve
 * `FeedVisitStore.forget` çağrısının gerçekten kodda durduğu.
 *
 * ## Neden kaynak taraması
 *
 * `ResetPlanTest`'in tamlık nöbetçisiyle aynı disiplin: eksik depo **derleme hatası
 * değil**, sessiz veri kalıntısıdır. `FeedVisitStore.forget` bu projede tam olarak bu
 * yüzden yazıldı ve hiç çağrılmadı — bu testin varlık sebebi o.
 */
class ProfileDeletePlanTest {

    @Test
    fun `profil silinince ziyaret kaydi da gider`() {
        assertTrue(
            ProfileStore.FEED_VISITS in ProfileDeleteRunner.dataSteps,
            "ziyaret damgası silme planında olmalı: ${ProfileDeleteRunner.dataSteps}",
        )

        val source = appContainerSource()
        assertTrue(
            source.contains("feedVisits.forget(id)"),
            "AppContainer profil silerken `feedVisits.forget(id)` çağırmalı — yoksa " +
                "'son feed ziyareti' damgası sahipsiz kalır ve hiç temizlenmez",
        )

        // Plana eklenen her depo `forgetProfileStore` içinde bir dal açmalı. `when` ifade
        // olduğu için eksik dal derlemeyi kırar; bu satır **yazılmış** dalı da doğrular.
        val branches = Regex("""ProfileStore\.([A-Z_]+)\s*->""")
            .findAll(source)
            .map { it.groupValues[1] }
            .toSet()
        assertEquals(
            ProfileStore.entries.map { it.name }.toSet(),
            branches,
            "her profil deposu tek bir silme dalı olmalı. Eksik: " +
                "${ProfileStore.entries.map { it.name }.toSet() - branches}",
        )
    }

    @Test
    fun `profil silme veriden ayara dogru yapar`() {
        val visited = mutableListOf<ProfileStore>()
        ProfileDeleteRunner.run { visited += it }

        assertEquals(ProfileStore.entries.toList(), visited, "her depo bir kez, enum sırasıyla")
        assertEquals(ProfileStore.PARENT, visited.last(), "ayarlar (PARENT) **en son** silinmeli")
        assertFalse(ProfileStore.PARENT in ProfileDeleteRunner.dataSteps, "ayar bir veri adımı değil")
        assertEquals(ProfileStore.entries.size - 1, ProfileDeleteRunner.dataSteps.size)

        // Karar da veriden **önce** ve yazmadan veriliyor: reddedilen silme hiçbir şeye
        // dokunmamalı (son profil silinmeye çalışılırsa veri de gitmemeli).
        val source = appContainerSource()
        val decideAt = source.indexOf("store.profileDeletion(id)")
        val runAt = source.indexOf("ProfileDeleteRunner.run")
        assertTrue(decideAt >= 0, "karar `store.profileDeletion(id)` ile okunmalı (yazmadan)")
        assertTrue(runAt > decideAt, "karar silme adımlarından önce gelmeli: $decideAt vs $runAt")
    }

    @Test
    fun `silmeyi yarida kesmek ayar birakmaz`() {
        // Küçük bir dünya: ayarlar (profil listesi + aktif profil) ve veri (damga).
        val profiles = linkedMapOf("p-a" to "Ali", "p-b" to "Ayşe")
        val active = "p-a"
        val visits = mutableMapOf("p-a" to 42L, "p-b" to 7L)

        val boom = IllegalStateException("süreç burada öldü")

        val thrown = assertFailsWith<IllegalStateException> {
            ProfileDeleteRunner.run { target ->
                when (target) {
                    // Veri silinirken çöküş: profil **hâlâ duruyor**.
                    ProfileStore.FEED_VISITS -> {
                        visits.remove("p-a")
                        throw boom
                    }
                    ProfileStore.PARENT -> {
                        profiles.remove("p-a")
                    }
                    else -> Unit
                }
            }
        }

        assertEquals("süreç burada öldü", thrown.message)

        // Yarıda kesilen silme **ayar bırakmaz**: profil listede, sıra ve aktif profil tutarlı.
        assertEquals(setOf("p-a", "p-b"), profiles.keys.toSet(), "profil silinmedi: ayar adımına gelinemedi")
        assertTrue(active in profiles, "aktif profil var olan bir profile işaret ediyor")
        assertFalse(visits.containsKey("p-a"), "veri gitti (sahipsiz veri zararsız; sahipsiz ayar değil)")
    }

    // ------------------------------------------------------------- kaynak taraması

    /** `AppContainer.kt` — Gradle testleri modül dizininde koşar (`app/`). */
    private fun appContainerSource(): String {
        val candidates = listOf(
            "src/main/kotlin/dev/eytb/AppContainer.kt",
            "app/src/main/kotlin/dev/eytb/AppContainer.kt",
            "../app/src/main/kotlin/dev/eytb/AppContainer.kt",
        )
        val file = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("AppContainer.kt bulunamadı: ${candidates.map { File(it).absolutePath }}")
        // Ticket 64: silme sırası `ProfileHolder`'a taşındı; tarama **iki dosyayı** birleşik
        // okuyor, yoksa kural "karar yazmadan önce" iddiasını denetleyemezdi.
        val holder = File(file.parentFile, "ProfileHolder.kt")
        return file.readText() + "\n" + (if (holder.isFile) holder.readText() else "")
    }
}
