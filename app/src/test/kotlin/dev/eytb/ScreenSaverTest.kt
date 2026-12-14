package dev.eytb

import dev.eytb.lists.PlaylistId
import dev.eytb.ui.flow.ui.screens.channel.ChannelScreenTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Denetim `lifecycle.md` #5 — `configChanges` dışındaki bir yapılandırma değişimi (yazı boyutu,
 * yoğunluk, dil) etkinliği yeniden kuruyor, rota `İzle`'ye sıfırlanıyor ve `Screen.Player`
 * kompozisyondan çıkarken oynatma duruyordu.
 *
 * Kanıt iki parçalı: (1) `AndroidManifest.xml`'de `configChanges` artık bunları da listeliyor
 * (çoğu değişimde yeniden kurulum hiç olmaz), (2) rota `rememberSaveable` — yeniden kurulum
 * yine olursa durak geri gelir. İkincisinin sözleşmesi burada: yaz → oku → **aynı durak**.
 * Başlık gibi kullanıcı metinleri kaçış gerektiriyor, o yüzden ayırıcı/kaçış karakteri taşıyan
 * bir başlıkla sınanıyor.
 */
class ScreenSaverTest {

    @Test
    fun `donusde oyuncu ekrani korunur`() {
        val player =
            Screen.Player(
                videoId = "dQw4w9WgXcQ",
                title = "Ters bölü \\ + satır\nsonu | boru",
                back = Screen.ChannelVideos("UCabc", "Kanal \\ adı", ChannelScreenTab.Live),
                queue = PlaylistQueue(listOf("vid-1", "vid-2"), startIndex = 1),
            )

        val route = screenRoute(player)
        assertEquals(player, screenFromRoute(route), "okunan durak oynatıcı değil")

        // Etkinlik yeniden kuruldu: kaydet → geri yükle → yine aynı durak.
        val yeniden = screenFromRoute(screenRoute(screenFromRoute(route)!!))
        assertEquals(player, yeniden)
        assertEquals("dQw4w9WgXcQ", (yeniden as Screen.Player).videoId)
        assertEquals(1, yeniden.queue?.startIndex)
        assertEquals(listOf("vid-1", "vid-2"), yeniden.queue?.ids)
    }

    @Test
    fun `her durak gidis donus`() {
        val duraklar =
            listOf(
                Screen.Tab(EytbTab.Watch),
                Screen.Tab(EytbTab.History),
                Screen.ChannelVideos("UC", "ad", ChannelScreenTab.Playlists),
                Screen.ChannelVideos("UC", "ad", ChannelScreenTab.About),
                Screen.ChannelPlaylist("UC", "ad", "PL1", "liste", 7),
                Screen.ChannelPlaylist("UC", "ad", "PL1", "liste", null),
                Screen.Player("vid", "başlık", Screen.Tab(EytbTab.Watch)),
                Screen.Player(
                    "vid",
                    "başlık",
                    Screen.Player("önceki", "önceki başlık", Screen.Tab(EytbTab.Lists)),
                ),
                Screen.PlaylistDetail(PlaylistId("p1"), "listem"),
                Screen.Profiles,
                Screen.Search,
                Screen.Downloads,
                Screen.Gate,
                Screen.Parent,
            )

        duraklar.forEach { durak ->
            assertEquals(durak, screenFromRoute(screenRoute(durak)), "durak: $durak")
        }
    }

    @Test
    fun `taninmayan rota izle sekmesine duser`() {
        assertNull(screenFromRoute(""))
        assertNull(screenFromRoute("bilinmeyen"))
        // Yarım çözülen rota (artan alan) kabul edilmez: var olmayan bir sayfaya bırakmak,
        // hiç durak olmamasından kötü.
        assertNull(screenFromRoute("tab\nwatch\nextra"))
        assertNull(screenFromRoute("player\nid\nbaşlık"))
    }
}
