# 36: Kanal sayfası — Flow'un orijinali

**What to build:** Kanallar sekmesinden bir kanala girildiğinde açılan sayfa **Flow'un kanal
sayfasının kopyası** olsun. Ürün sahibi: *"channels page must look like original flow channel page"*.

**Blocked by:** 19 (kanallar sekmesi), 23 (profil)

**Status:** ready-for-agent

## Kopyalanacak (ADR-0005)

Flow'da kanal arayüzü **3.385 satır** (`ui/screens/channel/**` + `ui/components/channel/**`):

| Dosya | Rol |
|---|---|
`ui/screens/channel/ChannelScreen.kt` | sayfa iskeleti |
`ui/screens/channel/ChannelContent.kt` | içerik gövdesi |
`ui/screens/channel/ChannelScreenTab.kt` | sekmeler |
`ui/screens/channel/ChannelUiState.kt` | durum modeli (UI'ya özgü kısım) |
`ui/screens/channel/ChannelTabController.kt`, `ChannelRequestErrorState.kt` | sekme/akış denetimi |
`ui/components/channel/ChannelBanner.kt`, `ChannelCards.kt`, `ChannelAboutSection.kt`, `ChannelHeaderSection.kt` | başlık, kartlar, hakkında |

**Kopyalanmayacak:** `ChannelViewModel.kt` (Flow'un Hilt/veri katmanı), `ChannelCommunityController`
(topluluk gönderileri — bizde yok), `ChannelRequestDiagnostics` (Flow'a özgü tanı).

## Sekmeler

Flow'da: Videolar · Shorts · Canlı · Oynatma listeleri · Topluluk · Hakkında.
Bizde: **Videolar · Canlı · Hakkında** (+ Shorts yok — ürün kararı; topluluk yok).

**Canlı sekmesi artık var** (ticket 37): kanalın canlı yayını varsa burada görünür ve kırmızı
`CANLI` rozetiyle işaretlenir.

## Kabul

- [ ] Kanal başlığı: banner/avatar yerine **baş harf**, kanal adı, "N video · son video X" — abone
      sayısı ve görüntüleme **yok** (tasarım kararı)
- [ ] Sekmeler: Videolar · Canlı · Hakkında; sekme değişimi kaydırma konumunu sıfırlıyor
- [ ] Video listesi **ızgara** (ticket 34 ile aynı sütun kuralı) ve dikeyde liste
- [ ] Çevrimdışı: son bilinen liste + tek satır uyarı; çökme yok
- [ ] Kanal allowlist'ten çıkınca sayfa **anında** kapanır/boşalır (ADR-0001)
- [ ] Kopyalanan dosyalar kaynak+lisans başlıklı, `docs/ATTRIBUTION.md` güncel
- [ ] Cihazda kanıt: kanal sayfasının ekran görüntüsü, Flow referansıyla yan yana
