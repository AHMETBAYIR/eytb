# 29: Tam indeksleme — kanal sayfalamasını onar

**What to build:** Arama, allowlist'teki kanalların **tüm videolarını** kapsayacak (ticket 26).
Ama bugün indeks ilk sayfada kalıyor: `channelUploads`'un **ikinci sayfası** `ParsingException:
URL not accepted` veriyor. Ölçüm ticket 22'de yapıldı (2026-12-13): imleç URL'i artık
`youtubei/v1/browse?prettyPrint=false` biçiminde ve `channelTabLHFactory.fromUrl()` bunu kabul
etmiyor. İlk sayfa (30 öğe) sağlam. **Bu onarılmadan "tüm videolar indekste" iddiası yanlıştır.**

**Blocked by:** 06 (indeks), 01 (extractor)

**Blocks:** 26 (arama — tüm videolar)

**Status:** ready-for-agent

- [ ] İkinci sayfa gerçekten çekiliyor: bir kanalda **60+ video** alındığı ölçülür (canary'ye kalıcı prob)
- [ ] Kök neden belgelenir: imleç URL'ini extractor'ın hangi API'si kabul ediyor, `fromUrl` mi
      yoksa doğrudan `ChannelInfo.getNextPage()` mi kullanılmalı — **sürüm yükseltmesine dayanıklı** olan seçilir
- [ ] Sayfalama sınırı **açık**: bir kanalda son sayfaya kadar mı, yoksa `N` video (ör. 500) mı? Sınır
      varsa **raporla ve arayüzde yaz** ("son 500 video indekslendi") — sessiz kesme yok
- [ ] İndeks dolumu arka planda, ilerleme görünür ("Ayşe: 120/500 video indekslendi"), iptal edilebilir
- [ ] Kesintiye dayanıklı: sayfalama yarıda kalırsa kaldığı yerden devam eder (imleç diske yazılır)
- [ ] YouTube hata verirse indeks **kısmi** kalır ve bunu söyler; sessizce "tamam" denmez
- [ ] Testler: 2. sayfa ayrıştırma (kayıtlı yanıtla, ağsız), imleç kalıcılığı, sınır davranışı

#### Neden bu bir blocker

"Tüm videolar indekste" cümlesi bugün **yanlış**. 30 videoluk bir kanalda doğru görünür, 500
videoluk bir kanalda arama sessizce eksik sonuç verir — ve kullanıcı bunu asla öğrenmez.
