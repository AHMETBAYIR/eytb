# 27: İndirme arayüzü — düğme, popup ve indirme sayfası

**What to build:** İndirme hattı çalışıyor (ticket 09): iki DASH parçası tek MP4'e muxlanıyor, ağ
kapalıyken oynuyor, kanal çıkarılınca oynanamıyor. Ama **düğmesi yok** — özellik görünmüyor.
Bu ticket arayüzü ekler: oynatıcıda ve feed'de **indirme düğmesi** (mevcut istemcilerdeki popup
gibi), ve **İndirilenler sayfası** (durum, ilerleme, sil).

**Blocked by:** 09 (hat), 10 (iptal), 23 (profil — indirmeler profil başına)

**Status:** done — 2026-12-13, cihazda ölçüldü (`reports/ticket-27/README.md`)

- [x] Oynatıcıda ve feed satırında indirme aksiyonu; dokununca **popup**: kalite (varsayılan 720p),
      tahmini boyut, "İndir" — **ticket 31'de yapıldı** (`MediaDownloadPrompt` + `DownloadSheetFrame`)
- [x] İndiren öğe listede **ilerleme** gösterir (yüzde + kalan MB); iptal edilebilir —
      `DownloadProgressBoard` (canlı, bellek) + satırdaki `İptal`; yüzde/kalan metni birim testte
- [x] **İndirilenler sayfası**: indirilen / indiriliyor / hata; boyut, tarih; tek öğe sil, tümünü sil —
      `app/…/DownloadsScreen.kt`
- [x] Aynı video iki kez indirilmez (var olan satır "İndirildi" görünür) — hat `enqueue`'da, satır `DownloadStatus`
- [x] Kanal allowlist'ten çıkarılınca o kanalın indirmeleri listede **kaybolur** ve oynanamaz (ticket 10) —
      `dump`: `listed=false, playable=false, reason=CHANNEL_NOT_ALLOWED`, dosya **silinmiyor**
- [x] İndirilmiş videoda altyazı **yok** — sayfada tek satır not: "İndirilen videolarda altyazı yok"
- [x] İndirme **bütçeyi harcamaz** (indirme sırasında izleme yok) — ama indirilen video oynatılınca harcar —
      yapı gereği: indirme bir oynatma değil, muhasebe tek yerde (`:playback`); koda yorum olarak yazıldı, arayüz uydurulmadı
- [ ] Depolama: cihazda kalan alan yetersizse **başlamadan** uyar, yarıda bırakma — hatta bağlı
      (`DownloadPipeline` `freeBytes`/`maxBytes`), **cihazda yetersiz-alan senaryosu denenmedi**
- [x] Popup, Flow'un indirme diyaloğuyla **aynı görsel dilde** (kopyala/uyarla, ADR-0005) — ticket 31

## Kopyalama kuralı (ADR-0005)

Flow `ui/screens/downloads` + indirme diyaloğu temel alınır; çıkarılacaklar: playlist/toplu indirme,
WiFi/hücresel kısıtları, arka plan servis ayarları, kalite kataloğu (bizde 720p varsayılan + profil
"yüksek kalite" anahtarı). Raporunda "baktım, şunu çıkardım" cümlesini yaz.

**Çıkarım listesi** (dosya başlığında tam gerekçeleriyle): müzik indirmeleri, koleksiyon/çalma listesi
indirmeleri, seçim modu + araç çubuğu, depolama izni + klasör yeniden bağlama
(`StorageAccess`/`OpenDocumentTree`/`DownloadsRecoveryCard`), çekme ile yenileme, sıralama/süzgeç/arama,
duraklat-devam ve "tümünü iptal", `formatYouTubeRelativeTime`, satırda uzun basma menüsü (paylaş /
"YouTube'da aç" kapıyı atlardı). **Korunanlar**: satır yerleşimi (152 dp thumbnail, 16/10 dp boşluk,
2 satır başlık), "tümünü sil" onayı, boş durum, kaydırarak silme (`DownloadSwipeToDelete` → bizde
zaten `HistorySwipeToDelete`).
