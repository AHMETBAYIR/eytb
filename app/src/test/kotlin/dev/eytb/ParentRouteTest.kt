package dev.eytb

import dev.eytb.lists.PlaylistId
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Ebeveyn oturumu yalnız ebeveyn rotalarında açık kalır** — [Screen.isParentRoute].
 *
 * Bir kez bozuldu: ebeveyn ekranındaki sekme başlığından `İzle`'ye basan veli
 * `session.lock()`'u atlıyordu; açık oturum ön plan süresini saydırmıyor
 * (`AppContainer.countsAsChildForeground`) ve `Ebeveyn` sekmesini PIN'siz bırakıyordu.
 * Kod denetimi buldu; kural tek efekte bağlandı (`EytbRoot`).
 *
 * İki rota bilinçli açık kalır: `Screen.Parent` ve ondan açılan `Screen.Intro`
 * (ticket 53 — "Tanıtımı yeniden gör", geri dönüş PIN sormaz). Diğer **her** rota kilidi
 * getirir: sekmeler, arama, indirmeler, profil seçimi, kapı, oynatıcı, liste ve kanal
 * sayfaları.
 */
class ParentRouteTest {

    private val cocukRotalari: List<Screen> =
        listOf(
            Screen.Tab(EytbTab.Watch),
            Screen.Tab(EytbTab.Channels),
            Screen.Tab(EytbTab.History),
            Screen.Tab(EytbTab.Lists),
            // `Ebeveyn` sekmesinin kökü **kapıdır**: oraya gitmek de oturumu kilitler.
            Screen.Tab(EytbTab.Parent),
            Screen.Search,
            Screen.Downloads,
            Screen.Profiles,
            Screen.Gate,
            Screen.ChannelVideos("UCabc", "Kanal"),
            Screen.ChannelPlaylist(
                channelId = "UCabc",
                channelName = "Kanal",
                playlistId = "PL1",
                playlistName = "Liste",
            ),
            Screen.Player(videoId = "dQw4w9WgXcQ", title = "Video", back = Screen.Search),
            Screen.PlaylistDetail(PlaylistId("p1"), "listem"),
        )

    @Test
    fun `ebeveyn oturumu yalniz ebeveyn rotalarinda acik kalir`() {
        assertTrue(Screen.Parent.isParentRoute, "ebeveyn ekranı ebeveyn rotası olmalı")
        assertTrue(
            Screen.Intro.isParentRoute,
            "tanıtımı yeniden gör (ticket 53) ebeveyn rotası olmalı: geri dönüş PIN sormaz",
        )
        cocukRotalari.forEach { rota ->
            assertFalse(rota.isParentRoute, "bu rotada ebeveyn oturumu açık kalamaz: $rota")
        }
    }

    @Test
    fun `kapali liste tum rotalari kapsar`() {
        // Tamlik koruması. `kotlin-reflect` yok (release'te de olmamalı: `sealedSubclasses`
        // kullanılamaz), bu yüzden sealed arayüzün çeşitleri **kaynaktan** sayılır.
        // Yeni bir rota eklenirse `isParentRoute`'taki `when` derlenmez (ifade `when`'ı
        // sealed tipte tam olmak zorunda); bu test de listeyi genişletmeyi zorunlu kılar.
        val metin = File(repoRoot(), "app/src/main/kotlin/dev/eytb/EytbRoot.kt").readText()
        val govde = metin.substringAfter("sealed interface Screen {").substringBefore("\n}\n")
        val cesitler =
            Regex(":\\s*Screen\\s*\\{?\\s*$", RegexOption.MULTILINE).findAll(govde).count()
        val kapsanan = (cocukRotalari + Screen.Parent + Screen.Intro).map { it::class }.toSet()
        assertEquals(cesitler, kapsanan.size, "isParentRoute testi her Screen çeşidini kapsamalı")
    }
    /** Gradle testleri `app/` dizininden koşar; kökü yukarı yürüyerek bul. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı (settings.gradle.kts)")
    }
}
