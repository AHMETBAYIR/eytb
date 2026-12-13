# 30: Oynatıcı — Flow'un kopyası (kod düzeyinde)

**What to build:** Oynatıcı ekranı **olabildiğince Flow'un kendi kodu** olsun. Bugün
`PlayerTransportControls`, `PlayerSeekBar`, `PlayerTimePill` kopyalandı ama ekranın kompozisyonu
(yerleşim, jestler, otomatik gizlenme, tam ekran geçişi) hâlâ bizim yazdığımız. Bu ticket
`references/flow/.../ui/screens/player/**` dizinini **bütün olarak** kopyalar ve yalnız üç yerde
sapar.

**Blocked by:** 07 (oynatıcı), 16 (altyazı/hız), 28 (kalite menüsü)

**Görsel hedef:** `docs/design/flow-player-reference.md` + `reference/flow-player-settings.png` — birebir bu. Cast ikonu yok (invariant), uyku zamanlayıcı var, scrub bölüm işaretli (bölüm verisi varsa).

**Status:** ready-for-agent

- [ ] `ui/screens/player/**` + bağlı bileşenler kopyalanır; paket adları `dev.eytb.ui.flow.*`
- [ ] Kaynak + lisans başlığı her dosyada; `docs/ATTRIBUTION.md` güncellenir
- [ ] Çıkarılacaklar: co-watch, sohbet, oynatma listesi çipleri, SponsorBlock işaretleri, DeArrow,
      yorum paneli, canlı sohbet, harici oynatıcı açma, Chromecast
- [ ] **Sapma 1:** içerik yolu — Flow `Video` modelini oynatıcıya verir; biz **kapıdan** geçmiş
      `StreamSources` veririz (`GatedContentSource`), ADR-0001 korunur
- [ ] **Sapma 2:** kalan bütçe rozeti (`78 dk`) alt barda kalır — Flow'da yok, ürünümüz
- [ ] **Sapma 3:** ret/gerekçe kartı (`DenyReason` → Türkçe tek cümle) — Flow'da yok
- [ ] `PlayerView` interop kuralları korunur: `factory` bir kez (`remember`), `update` yalnız
      `player`, `onDispose` oynatmayı **durdurmaz**
- [ ] Jestler Flow'dan **aynen**: tek dokunma kontroller, sol/sağ çift dokunma ±10 sn, orta çift
      oynat/duraklat, dikey kaydırma parlaklık/ses, yatay kaydırma sar
- [ ] Hız: **tüm seviyeler** (0,5× · 0,75× · 1× · 1,25× · 1,5× · 1,75× · 2×) — Flow'un hız
      kontrolüyle, ayrı bir "pill" icat edilmez
- [ ] Kalite menüsü (ticket 28) Flow'un oynatıcı menü bileşeniyle
- [ ] Regresyon: DASH merge hâlâ oynuyor, bütçe hâlâ durduruyor, kanal çıkarılınca 1 sn içinde ret

#### Neden "kopya" en zor kısım değil, en kolayı

Oynatıcı, kapı sonrası **tek bir veri biçimi** görüyor (`StreamSources`: ses URL'i + video URL'i +
süre). Flow da aynı yerden besleniyor (Media3). Yani kopyalarken uyarlanacak yüzey küçük:
oynatıcı nesnesi ve veri sınıfı. Geri kalan 3.000 satır **olduğu gibi** işe yarar.
