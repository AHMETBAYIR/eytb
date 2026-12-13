# 35: Çevrimdışı sıralama + öneri — Flow'un feed birleştiricisi

**What to build:** Ana sayfa, Flow'un **feed birleştirme/sıralama** hattıyla kurulsun; sıralayıcı
**çevrimdışı** ve **yalnız allowlist içinde** çalışsın. Ürün sahibi: *"implement offline suggestion
engine from flow, copy codes"*.

**Blocked by:** 29 (indeks), 12 (geçmiş), 23 (profil)

**Status:** done

**Tamamlandı (ticket 35, cihazda + JVM'de doğrulandı):** Flow'un feed **birleştirme**
hattı kopyalandı, sıralayıcı **yazıldı** — `HomeFeedAssembly.kt` zaten sıralayıcıyı parametre
olarak aldığı için (*"rank is the engine call"*) boru hattı onların, motor bizim.
Kopyalanan 4 dosya `:app`'e değil **`:data-index`'e** gitti (`feed/FeedAssembly.kt` 283→74,
`feed/FeedFilters.kt` 166→68, `feed/FeedCache.kt` 60→92, `feed/ChannelNameRound.kt` 64→40):
Android'siz modül sınırı "ağ yok" iddiasını derleme zamanında tutuyor. Motor
`data-index/…/feed/OfflineRanker.kt` (beş kural, her biri kendi fonksiyonunda + `RankMetrics`);
geçmiş sınıfı `WatchSignal` — `%3–%90` barajı `:playback`'te kalıyor, burada **sınıf** okunuyor.
Feed kaynağı artık yerel indeks (`IndexDao.feedPool`, `channel_id IN (:allowlist)`, `LIMIT` yok);
`ChildFeed` bölmeleri tüketiyor, ızgara/şerit/tazelik şeridi korundu, "Yenile" indeks turunu
tetikliyor. Çıkarılanlar: abonelik çekme, RSS ağı, keşif/ilgili/komşu kovaları, kota
karıştırıcısı, reklam/sponsor filtresi, avatar zenginleştirme (`docs/ATTRIBUTION.md`).
Kanıt: `reports/ticket-35/` (1 ekran görüntüsü + `feed.json` + `dump.json`; sıra, kanal adları,
`headChannelRun=1`, `resume=3`, `fresh=2`), testler `OfflineRankerTest`,
`OfflineRankerNoNetworkTest`, `FeedAssemblyTest`, `FeedPoolSqlTest`, `FeedSignalsTest`.
**Bilinen sınır:** havuzun çoğu tek kanaldaysa listenin kuyruğu o kanaldan olur
(`maxChannelRun=102`) — kesme yapılmadığı için kaçınılmaz; görünen pencerede kural tutuyor.

## Neden bu kopyalanabilir — Flow bunu bizim için hazırlamış

`HomeFeedAssembly.kt` (283 satır, **yalnız 2** Flow-içi import) sıralayıcıyı **parametre** olarak alıyor:

```
buildHomeFeedLanes(..., rank: suspend (List<Video>) -> List<Video>, rankRelevant: ... )
  // "rank is the engine call, passed in so the whole pipeline can be exercised without one"
```

Yani motor **bizim**: çevrimdışı, yerel indeks + izleme geçmişi üzerinden. Boru hattı onların.

## Kopyalanacak

| Kaynak (Flow) | Satır | İç-dış |
|---|---|---|
`ui/screens/home/HomeFeedAssembly.kt` | **283** | **2** |
`ui/screens/home/HomeFeedFilters.kt` | 166 | 1 |
`ui/screens/home/HomeFeedCache.kt` | 60 | 2 |
`ui/screens/home/HomeChannelEnricher.kt` | 64 | 2 |

**Çıkarılacaklar:** abonelik çekme (bizde allowlist var), "fresh subs" ağı isteği, uzak öneri
çağrısı, reklam/sponsor filtreleri, avatar zenginleştirme (bizde avatar yok).

## Sıralayıcı (bizim, saf ve test edilebilir)

`:data-index` veya `:policy` içinde **Android'siz** bir `OfflineRanker`:

- girdi: indeksteki izinli videolar + profilin izleme geçmişi (konum/bitiş oranı, son izleme zamanı)
- çıktı: sıralı liste; kurallar **açık ve ölçülebilir** (aşağıdaki gibi), "kara kutu" yok
- **ağ yok**: motor yalnız yerel tabloları okur (test: derlenmiş sınıflarda `java/net`, `okhttp`, `ContentSource` yok)

Öneri kuralları (v1, basit ve savunulabilir):
1. **Yenilik**: son 30 günde yayınlanan izinli videolar öne
2. **Kaldığın yer**: yarıda kalanlar (≤%90) "devam" şeridine (ticket 12 ile çakışmasın — şerit ayrı)
3. **Kanal çeşitliliği**: aynı kanaldan üst üste en fazla 2 video (tek kanal feed'i doldurmasın)
4. **Görülmüşü geri çek**: izlenmiş ve bitirilmiş videolar düşük ağırlık
5. **Taze kanal önyükleme**: hiç izlenmemiş izinli kanaldan en az 1 video ilk ekranda (yeni eklenen kanal görünür olsun)

## Politika sınırı (ADR-0001 + ADR-0008)

**Öneri izinli havuzun içinde çalışır** (ADR-0008): izlediğine bakıp aynı/benzer **izinli**
kanaldan yeni video çıkarır. **Keşif yüzeyi yoktur** — allowlist dışından içerik getiren hiçbir yol
açılmaz. Kanal çıkarılınca önerileri anında düşer.

## Politik sınır (eski not)

Öneri **yalnız izinli kanalların** videolarını önerebilir; indeks zaten allowlist ile dolu, sıralayıcı
da aktif profilin allowlist'ini girdi olarak alır. "Benzer videolar" gibi bir yüzey eklenirse
**aynı** kısıt geçerli. Kanal allowlist'ten çıkınca öneriler **anında** düşer.

## Kabul

- [x] Kopyalanan 4 dosya derleniyor, kaynak+lisans başlıklı, `docs/ATTRIBUTION.md` güncel
- [x] `OfflineRanker` saf: Android tipi yok, ağ yok, 5 kural için testler
      (`OfflineRankerNoNetworkTest` derlenmiş sınıflarda `java/net`/`okhttp`/`ContentSource` arıyor)
- [x] Feed `buildHomeFeedLanes`'ten geçiyor; şerit (devam) + ızgara/liste düzeni bozulmuyor
      (`ChildFeed` bölmeleri tüketiyor; ticket 34 ızgarası ve ticket 12 şeridi yerinde)
- [x] Çevrimdışıyken feed **çalışıyor** (indeksten kuruluyor) — `"source":"index"`, ağ yolu yok
- [x] Profil değişince öneriler o profilin geçmişine göre yeniden kuruluyor
      (`FeedCache.keyOf` profil + geçmiş parmak izini anahtara koyuyor)
- [x] Ölçüm: cihazda feed'in gerçekten izinli kanallardan ve çeşitlendirilmiş geldiği (`dump`/ekran)
      — `reports/ticket-35/`
- [x] Kural ihlali yok: feed'de allowlist dışı tek satır bile yok (test + cihaz)
      — `scopeToAllowList` + SQL `channel_id IN (:allowlist)` + `dropped=0`
