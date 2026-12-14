# 40: Oynatıcı hatası görünür olsun (sessiz hata)

**What to build:** `onPlayerError` kullanıcıya **görünür** bir durum üretsin.

**Status:** ready-for-agent

## Sorun

Bugün oynatma hatası (ağ yok, akış çözülemedi, kodek reddi, canlı yayın bitti) hiçbir şey
göstermiyor. Çocuk siyah ekrana bakıyor, ne olduğunu bilmiyor, tekrar denemek için bir yol yok.

Bu bir **durum** boşluğu: stil değil, akış.

## Durumlar

| Durum | Ekran |
|---|---|
Ağ yok | "İnternet yok" + **Tekrar dene** (çevrimdışıysa indirilenler varsa onları öner) |
Akış çözülemedi | "Video şu an açılamıyor" + Tekrar dene + (varsa) başka kalite |
Kodek desteklenmiyor | "Bu cihaz bu videoyu oynatamıyor" + bir alt kalite dene |
Canlı bitti | zaten var: "Yayın sona erdi" |
Politika reddi | zaten var: ret kartı (kapı) — **bu ekranla karışmamalı** |

Kurallar:
- Hata metni **Türkçe** ve **teknik olmayan** dilde ("ExoPlaybackException" yazmayacak).
- `Tekrar dene` **tam bir yeniden hazırlama** yapar (`prepareGeneration` sayacı artar), oynatıcıyı
  yeniden kurmaz.
- Hata gösterildiğinde arka planda **sessiz yeniden deneme döngüsü** olmaz (bütçe boşa yanmasın).
- Hata, geçmişe ve denetim kaydına yazılmaz (kapı kararı değil).

## Kabul

- [ ] Hata üç durumda da görünüyor: uçak modu, geçersiz akış, desteklenmeyen kodek
- [ ] "Tekrar dene" gerçekten yeniden hazırlıyor (log: `nesil=` artıyor)
- [ ] Politika reddi ekranıyla **karışmıyor** (iki ayrı bileşen, iki ayrı metin)
- [ ] Test: hata haritalaması saf fonksiyon + Türkçe metin tablosu
- [ ] Cihaz kanıtı: **uygulama içi `op offline on`** ile oynatıcı ekran görüntüsü —
      **uçak modu yasak** (bkz. AGENTS.md: radyoyu kapatmak ajanın kendi bağlantısını öldürür)
