# 26: Arama arayüzü — allowlist içinde, yerel indeksten

**What to build:** Çocuk, allowlist'teki kanalların videoları arasında **arayabilir**. Arama bir
sekme **değil**: `İzle` sekmesinin başlığında bir alan. Sonuçlar **yerel FTS4 indeksinden** gelir
(ticket 06), yani **çevrimdışı da çalışır** ve **hiçbir ağ isteği yapmaz** — bu, ürünün "izin
verilmeyen içeriğe giden yol yok" kuralının arama tarafındaki karşılığıdır (ADR-0001, ADR-0003).

**Blocked by:** 06 (indeks), 23 (profil), **29 (tam indeksleme — sayfalama onarımı)**

**Status:** ready-for-agent

- [ ] `İzle` başlığında arama alanı; dokununca tam ekran arama görünümü (sekme eklenmez)
- [ ] Sorgu **yalnız yerel indekse** gider; ağ isteği **yok** (test: ağ katmanı çağrılmıyor)
- [ ] İndeks, allowlist'teki her kanalın **tüm videolarını** kapsar (ticket 29 onarımı sonrası: 60+ video/kanal ölçülür)
- [ ] Sonuçlar **aktif profilin allowlist'i** ile sınırlı
- [ ] Türkçe katlama: `kilic` → `Kılıç`, `ı`/`i` eşleşir; çok kelime = **örtük AND** (FTS4'te `AND` operatörü yok)
- [ ] 250 ms debounce; her tuş vuruşunda sorgu atılmaz
- [ ] Satır: feed'in video satırıyla **aynı** bileşen (thumbnail, başlık 2 satır, kanal, süre, izleme ilerlemesi)
- [ ] Boş sorgu → son 10 arama **değil**: boş durum ("Ne izlemek istiyorsun?"), çünkü arama geçmişi tutmuyoruz
- [ ] Sonuç yok → "`<sorgu>` için bir şey bulunamadı" + tek cümle ("Kanallar sekmesinden yeni kanal ekleyebilirsin" **yazma** — o veli işi)
- [ ] İndeks bayatsa (yeni video henüz indekslenmemiş) sonuçta görünmez; arama **ağa çıkmaz**, sessiz kalmaz: alt satırda "Arama yalnızca cihazdaki listeyi tarar"
- [ ] Kanal allowlist'ten çıkarılınca o kanalın sonuçları **anında** düşer

## Kopyalama kuralı (ADR-0005)

Flow'un `ui/screens/search` ekranı **kopyalanmaz**: o ekran YouTube'un tamamını arıyor (ağ + öneri),
bizim arama yolumuz yerel indeks. Kopyalanabilir olan **sunumsal** parçalar: arama alanı, boş durum,
satır düzeni — bunlar `docs/briefs/19.md`'deki kart bileşeniyle aynı.
Raporunda "baktım, şu yüzden kopyalamadım" cümlesini yaz.
