# 27: İndirme arayüzü — düğme, popup ve indirme sayfası

**What to build:** İndirme hattı çalışıyor (ticket 09): iki DASH parçası tek MP4'e muxlanıyor, ağ
kapalıyken oynuyor, kanal çıkarılınca oynanamıyor. Ama **düğmesi yok** — özellik görünmüyor.
Bu ticket arayüzü ekler: oynatıcıda ve feed'de **indirme düğmesi** (mevcut istemcilerdeki popup
gibi), ve **İndirilenler sayfası** (durum, ilerleme, sil).

**Blocked by:** 09 (hat), 10 (iptal), 23 (profil — indirmeler profil başına)

**Status:** ready-for-agent

- [ ] Oynatıcıda ve feed satırında indirme aksiyonu; dokununca **popup**: kalite (varsayılan 720p),
      tahmini boyut, "İndir"
- [ ] İndiren öğe listede **ilerleme** gösterir (yüzde + kalan MB); iptal edilebilir
- [ ] **İndirilenler sayfası**: indirilen / indiriliyor / hata; boyut, tarih; tek öğe sil, tümünü sil
- [ ] Aynı video iki kez indirilmez (var olan satır "İndirildi" görünür)
- [ ] Kanal allowlist'ten çıkarılınca o kanalın indirmeleri listede **kaybolur** ve oynanamaz (ticket 10)
- [ ] İndirilmiş videoda altyazı **yok** — sayfada tek satır not: "İndirilen videolarda altyazı yok"
- [ ] İndirme **bütçeyi harcamaz** (indirme sırasında izleme yok) — ama indirilen video oynatılınca harcar
- [ ] Depolama: cihazda kalan alan yetersizse **başlamadan** uyar, yarıda bırakma
- [ ] Popup, Flow'un indirme diyaloğuyla **aynı görsel dilde** (kopyala/uyarla, ADR-0005)

## Kopyalama kuralı (ADR-0005)

Flow `ui/screens/downloads` + indirme diyaloğu temel alınır; çıkarılacaklar: playlist/toplu indirme,
WiFi/hücresel kısıtları, arka plan servis ayarları, kalite kataloğu (bizde 720p varsayılan + profil
"yüksek kalite" anahtarı). Raporunda "baktım, şunu çıkardım" cümlesini yaz.
