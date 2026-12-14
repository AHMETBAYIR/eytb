/*
 * eytb kendi kodu (test). Ayrıntı: docs/ATTRIBUTION.md — eytb GPL-3.0.
 */
package dev.eytb

import dev.eytb.ui.flow.ui.screens.channel.ChannelScreenTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * **Geri tuşu sözleşmesi** — cihazda bulunan hata (2026-12-14): feed başlığından **arama**
 * açıldı, klavye açıkken üst üste iki geri basıldı → uygulama arka plana düştü (Termux öne
 * geldi). Beklenen: birinci basış klavyeyi kapatır (durak arama'da kalır), ikincisi feed'e
 * döner; uygulamadan çıkış **yalnız** sekme kökünde olur.
 *
 * Sözleşme iki parçadan oluşuyor ve ikisi de tek yerde:
 * - [backDecision]: aynı basış iki iş yapmasın diye **klavye önce**.
 * - [backTarget]: duraktan nereye dönüleceği (tek tablo); `null` = sekme kökü, orada geri
 *   dinleyicisi kurulmaz → sistem etkinliği bitirir.
 *
 * Ölçüm cihazda: tek basış (klavye açık) yalnız klavyeyi kapatıyordu, ikinci basış feed'e
 * dönüyordu; **hızlı** iki basışta basışın biri hem klavyeyi kapatıp hem sayfadan çıkıyor,
 * kalan basış sekme köküne düşüp uygulamayı kapatıyordu. Bu yüzden politika IME'nin geri
 * tuşunu yutmasına bırakılmıyor.
 */
class BackPolicyTest {

    @Test
    fun `aramadan geri feed'e doner`() {
        assertEquals(Screen.Tab(EytbTab.Watch), backTarget(Screen.Search))
        // Arama bir duraktır: dinleyicisi var. Sekme kökü sanılırsa geri uygulamayı kapatır.
        assertNotNull(backTarget(Screen.Search), "arama sekme kökü sayılmamalı")
    }

    @Test
    fun `yeniden acilan tanitimdan geri ebeveyne doner`() {
        // Ticket 53: tanıtım panelden açılıyor, geri PIN kurulumuna değil panele döner.
        assertEquals(Screen.Parent, backTarget(Screen.Intro))
        assertNotNull(backTarget(Screen.Intro), "tanıtım sekme kökü sayılmamalı")
    }

    @Test
    fun `klavye acikken geri once klavyeyi kapatir`() {
        assertEquals(BackDecision.HideKeyboard, backDecision(imeVisible = true))
        // Klavye açıkken durak değişmiyor: basış sırasında geri hedefi hiç okunmuyor.
        assertEquals(BackDecision.Leave, backDecision(imeVisible = false))
    }

    @Test
    fun `klavye kapaliyken geri aramadan cikar`() {
        // Politika "çık" dediğinde hedef arama'nın geri hedefidir: feed.
        val karar = backDecision(imeVisible = false)
        assertEquals(BackDecision.Leave, karar)
        assertEquals(Screen.Tab(EytbTab.Watch), backTarget(Screen.Search))
    }

    @Test
    fun `sekme kokunde geri uygulamadan cikar`() {
        assertNull(backTarget(Screen.Tab(EytbTab.Watch)), "feed kökünde geri hedefi yok")
        assertNull(backTarget(Screen.Tab(EytbTab.Channels)))
        assertNull(backTarget(Screen.Gate))
    }

    @Test
    fun `indirilenler ve profil sayfasi feed'e doner`() {
        assertEquals(Screen.Tab(EytbTab.Watch), backTarget(Screen.Downloads))
        assertEquals(Screen.Tab(EytbTab.Watch), backTarget(Screen.Profiles))
    }

    @Test
    fun `oynaticidan geri cagiran ekrana doner`() {
        val player = Screen.Player(videoId = "dQw4w9WgXcQ", title = "Video", back = Screen.Search)
        assertEquals(Screen.Search, backTarget(player), "oynatıcı, açıldığı durağa dönmeli")
    }

    @Test
    fun `kanal listesinden geri kanal sayfasina doner`() {
        val liste =
            Screen.ChannelPlaylist(
                channelId = "UCabc",
                channelName = "Kanal",
                playlistId = "PL1",
                playlistName = "Liste",
            )
        assertEquals(
            Screen.ChannelVideos("UCabc", "Kanal", ChannelScreenTab.Playlists),
            backTarget(liste),
        )
        assertEquals(Screen.Tab(EytbTab.Channels), backTarget(Screen.ChannelVideos("UCabc", "Kanal")))
    }
}
