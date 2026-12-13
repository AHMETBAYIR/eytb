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

## Sekmeler (ürün sahibi: "oynatma listeleri ve hakkında olmalı")

| Sekme | İçerik | Kaynak |
|---|---|---|
**Videolar** | kanalın yüklemeleri (ızgara/liste) | `channelUploads` (var) |
**Canlı** | varsa canlı yayın, `CANLI` rozetiyle | ticket 37 |
**Oynatma listeleri** | kanalın **kendi** listeleri ("En çok izlenenler", "Seri: …") | **yeni**: `channelPlaylists` (kapıdan) |
**Hakkında** | kanal açıklaması, bağlantılar (tıklanamaz), video sayısı | `ChannelInfo` (var) |

Flow'da ayrıca Shorts ve Topluluk var — bizde **yok** (ürün kararı).

### Oynatma listeleri — dikkat: iki ayrı kavram

| | Ne | Nerede |
|---|---|---|
**Kanalın listeleri** | YouTube'daki **içerik**: kanalın kendi oluşturduğu listeler | kanal sayfası, bu ticket |
**Kendi listelerim** | çocuğun/ailenin yerel listeleri (ticket 21) | `Listeler` sekmesi |

İkincisi karıştırılmamalı: kanal listesi bir **içerik** kaynağıdır ama **izin vermez** (ADR-0007) —
liste açıldığında her video **oynatma anında** yeniden `GatedContentSource`'dan çözülür
(kuyruk "önceden onaylanmış" sayılmaz, ADR-0001). Kanal allowlist'ten çıkınca liste de gider.

### Kitaplığa kaydetme (ürün sahibi: "playlists must be saveable to my own library")

Her liste satırında **kitaplığa kaydet** eylemi olur (çocuk yapabilir, PIN yok — ADR-0007 Q2=b).

- Kaydedilen liste `Listeler` sekmesinde (ticket 21) **kaynak kanalıyla** görünür: `"Seri: …" · Kurzgesagt`.
- İkon durumu söyler: kayıtlı değilse yer imi, kayıtlıysa **dolu** yer imi; dokunmak kaydı kaldırır.
- Kaydetmek **izin vermez**: liste açıldığında her video yine kanal allowlist'ine göre süzülür (ADR-0007).
- **Kayıt kullanıcı verisidir**: kanal allowlist'ten çıkarsa satır **silinmez** (geçmiş kuralının aynısı),
  ama liste boşalır ve tek satır der: *"Bu listede izinli video yok."* — sessiz boş ekran bırakılmaz.
- Kanal geri eklenirse liste kendiliğinden geri dolar (silmediğimiz için).

### Gereken yeni kapı yüzeyi (ekleme)

```kotlin
data class ChannelPlaylist(val id: String, val name: String, val videoCount: Int?)
fun ContentSource.channelPlaylists(channel: ChannelId): List<ChannelPlaylist>
```

`GatedContentSource` aynı politika denetiminden geçirir. Playlist'e girildiğinde videolar
`playlistItems(playlistId)` ile gelir; o yol da kapıdan geçmeli. Kimlik taşınır, URL taşınmaz.

## Kabul

- [ ] Kanal başlığı: banner/avatar yerine **baş harf**, kanal adı, "N video · son video X" — abone
      sayısı ve görüntüleme **yok** (tasarım kararı)
- [ ] Sekmeler: **Videolar · Canlı · Oynatma listeleri · Hakkında**; sekme değişimi kaydırma konumunu sıfırlıyor
- [ ] Kanalın listeleri açılıyor, liste içi videolar oynuyor ve **her oynatma kapıdan geçiyor**
- [ ] Listede **allowlist dışı kanala ait videolar görünmüyor** (sessizce gizlenir; "kullanılamıyor" satırı yok — ADR-0007)
- [ ] `channelPlaylists` + `playlistItems` kapıya eklendi (kimlik taşır, URL taşımaz)
- [ ] Her liste satırında **kitaplığa kaydet/kaldır** eylemi; durum ikondan okunuyor
- [ ] Kaydedilen liste `Listeler` sekmesinde kaynak kanalıyla görünüyor (ticket 21 deposu kullanılır)
- [ ] Kanal allowlist'ten çıkınca satır kalıyor, liste boşalıyor, tek satır açıklama görünüyor
- [ ] Kaydetmek izin vermiyor: kaydedilmiş listeyi açınca yine kanal bazında süzülüyor
- [ ] Video listesi **ızgara** (ticket 34 ile aynı sütun kuralı) ve dikeyde liste
- [ ] Çevrimdışı: son bilinen liste + tek satır uyarı; çökme yok
- [ ] Kanal allowlist'ten çıkınca sayfa **anında** kapanır/boşalır (ADR-0001)
- [ ] Kopyalanan dosyalar kaynak+lisans başlıklı, `docs/ATTRIBUTION.md` güncel
- [ ] Cihazda kanıt: kanal sayfasının ekran görüntüsü, Flow referansıyla yan yana
