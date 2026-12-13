# 29: Tam indeksleme — kanal sayfalaması ve tarama yöntemi

**What to build:** Arama, allowlist'teki kanalların **tüm videolarını** kapsayacak (ticket 26).
Sayfalama onarımı **yapıldı**; bu ticket kalanı kapatır: yöntem, kalıcı imleç, ilerleme, sınır.

**Blocked by:** 06 (indeks), 23 (profil)

**Blocks:** 26 (arama)

**Status:** done — 2026-12-13, cihazda ölçüldü (aşağıdaki kanıt)

## ✅ Sayfalama onarımı (yapıldı, ölçüldü)

Kök neden: YouTube artık imleç URL'i olarak `youtubei/v1/browse?prettyPrint=false` döndürüyor;
`channelTabLHFactory.fromUrl()` bunu kabul etmiyordu → 2. sayfa `ParsingException: URL not accepted`.

Çözüm (`NewPipeContentSource.channelUploads`): işleyiciyi **imleç URL'inden değil, kanal + sekme**'den
kur — `channelTabLHFactory.fromQuery("channel/"+id, listOf(VIDEOS_TAB), "")`. `getMoreItems` yalnız
`page.getBody()`/`getIds()` okur; işleyicinin URL'i yalnız boş olmamalı. **İmleç biçimi değişse de kırılmaz.**

**Ölçüm (cihazda, JVM):** `jawed` 1/1 (tek video, `next=false` doğru) · `kurzgesagt` **120 video /
4 sayfa**, her sayfa 30 öğe, `next=true`, `degraded=false`.

## Yöntem — iki açık kaynaktan alınan (docs/research/indexing-*.md)

| | TubeArchivist | Pinchflat | Bizim sentez |
|---|---|---|---|
Tarama | **sınırlı pencere** (en yeni N, varsayılan 50) | **tam tarama** (yavaş) + RSS (hızlı) | **pencere + derin tarama** |
Tekrar | indeks = arşiv (var olan atlanır) | `(source_id, media_id)` upsert | indeks = tekilleştirme kaynağı |
Artımlı | aynı pencereyi tekrar çalıştır + fark | arşiv dosyası + `--break-on-existing` | **konumsal duvar** (aşağıda) |
Kimlik | 11 karakter video id | aynı | aynı |
Silinen | **asla budanmaz**, pasifleşir | asla budanmaz | asla budanmaz |

**Bizi en çok ilgilendiren cümle (Pinchflat raporu):** *"Tarayıcıların yanlış yaptığı şey eşik
değil, **sınır**. Tamlık `nextPage == null`'dır, `lastIndexedAt` değil."*

Yani "en son ne zaman taradım" değil, **"hangi videoya kadar gördüm"** saklanır. Böylece:
- her geçişte **en yeni 20-30 video yeniden okunur** (yeni yüklemeler kaçmaz),
- gerisi **konumsal duvarın** arkasından devam eder (yarıda kesilen tarama bir sonraki geçişte derinleşir),
- kısmi tarama **birikir**, çöpe gitmez.

## Yapılacaklar

- [x] Kanal başına durum kalıcı: `{cursor{token,ids}, sonGörülenVideoId, taramaSırası, sonTaramaZamanı, durum}`
      → `channel` tablosu: `index_cursor` (token+url+ids, `CursorCodec`), `index_last_seen_id`,
      `index_newest_id`, `index_swept_pages`, `index_degraded`, `index_state`, `last_refresh_at`
- [x] İmleç **her sayfadan sonra** diske yazılır (300. videoda kesilirse 300 kaybolmaz)
      → `BackfillRunner` her `applyPage`'ten sonra `journal.save`; test:
      `uc yuzuncu videoda kesilme 300 satiri kaybetmez ve imlecten surer` (300 satır + imleç,
      yeni sürücü yalnız defterden devam eder, 500'de durur, hiç satır iki kez yazılmaz)
- [x] `degraded` sayfa **tamam sayılmaz**: durum `kısmi` olur ve arayüzde yazılır
      → `StopReason.DEGRADED`; `applyWindow`/`applyPage` bozuk sayfada `ready` **yazmaz**,
      duvarı ilerletmez, imleci atar. Ekranda "· kısmi (bozuk sayfa)"
- [x] Pencere: her geçişte en yeni 30 video yeniden okunur (Pinchflat modeli)
      → `applyWindow` her geçişte `cursor = null` ile ilk sayfa; test `pencere her geciste ...`
- [x] **Sınır açık**: kanal başına en fazla `N` video (500); sınır varsa arayüzde **yazılır**
      → `IndexSweeper.BOUND_PER_CHANNEL = 500`; açıklama satırı + `bounded` satırı
      ("sınır doldu (500) — daha eski videolar aranmaz")
- [x] İlerleme görünür ve iptal edilebilir ("Ayşe: 120/500 video")
      → `IndexSweepSection` (ebeveyn ekranı, `FlowSectionHeader` + `FlowNavRow`, `#1D1D1D`),
      satır başına "Durdur"; iptal hata değil, imleç korunur
- [x] **RSS tazelik yolu**: `feeds/videos.xml?channel_id=UC…` — tek istek, extractor yok
      → `:gate/ChannelFeed.kt` (ayrıştırıcı + `ChannelFeedSource`), `:data-extractor/RssChannelFeed.kt`
      (`HttpFetcher` ile tek GET); tüketim: `IndexSweeper.skipByFreshness` — kanal hazırsa ve
      akışta indekste olmayan kimlik yoksa **sayfa istenmez**
- [x] Kayıtlı yanıtla ağsız testler: 2. sayfa ayrıştırma, imleç kalıcılığı, konumsal duvar, sınır
      → `RecordedSweepTest` (gerçek `:canary:run` çıktısından 2×30 kimlik),
      `ChannelFeedTest`/`RssChannelFeedTest` (kaydedilmiş XML), `BackfillRulesTest`, `BackfillRunnerTest`
- [x] Canary'ye kalıcı prob: 30+ video döndüren bir kanalda **2 sayfa** çekilir
      → `CanaryCheck` §5 (`@kurzgesagt`): `page1=30 page2=30 overlap=0`; ayrıca §6 RSS probu

## Kanıt (cihaz, 2026-12-13)

`--es op index-reset` → `dump`: **videoCount 0**, `partial: true`.
`--es op index --es force on` (bloklayan, **3,0 s**) → `dump`: **videoCount 258**,
`partial: false`, `bound: 500`; satırlar: `Kurzgesagt ready 257/500 pages=8 wall=hOfRN0KihOU`,
`jawed ready 1/500`, `Baklava ready 0/500`.
Logcat (`EytbIndex`): `pending 0/500` → `indexing 30 · 60 · …` → `ready 257/500`.
Arama (ekran): "neptune" → *Something Is Very Wrong Inside Neptune* (Kurzgesagt, 14:00) — ağ yok.
Ekran görüntüleri: `proof/29-indeks-1.png` (60/500 indeksleniyor), `proof/29-indeks-2.png` (180/500),
`proof/29-arama.png` (yerel arama isabeti).

## Kalan açık uçlar (bu ticket dışında)

- RSS akışı **yalnız tazelik kapısı**; "son videolar" şeridinin (ticket 13) veri kaynağı
  değişmedi — şerit hâlâ `latestUploads` ile geliyor. RSS'ten şerit üretmek ayrı bir iş.
- Bilinen satırların künyesi tazelenmiyor (`INSERT OR IGNORE`): başlık değişirse indekste eski
  başlık kalır. Pinchflat bunu metadata refresh ile çözüyor; bizde ölçülmüş bir ihtiyaç değil.
- Aynı kanal için tek seferde 500'den fazla video isteyen bir arayüz yok (`MAX_DEPTH = 2000` var).

## Kaynak

`docs/research/indexing-tubearchivist.md` (215 satır, `references/tubearchivist@788b457`) ·
`docs/research/indexing-pinchflat.md` (376 satır, `references/pinchflat@67d8bd5`)
