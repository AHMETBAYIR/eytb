# 22: Video meta — yayın tarihi (`VideoSummary`)

**What to build:** Feed, kanal listesi ve geçmiş "3 gün önce" diyebilsin diye video meta'sına **yayın tarihi** eklenir. Bugün `:gate`'in `VideoSummary`'si yalnızca başlık/kanal/süre/thumbnail taşıyor; tasarım (v1-screens §D) tarih istiyor ve ticket 19/20 buna bağlı.

**Blocked by:** yok

**Blocks:** 19, 20, 13

**Status:** done

- [ ] `VideoSummary`'ye `uploadedAt: Instant?` eklenir (ekleme — mevcut çağrı yerleri kırılmaz, varsayılan `null`)
- [ ] Extractor bunu `StreamInfoItem.uploadDate`'ten doldurur; ayrıştırılamazsa `null` (uydurma tarih yok)
- [ ] Göreli biçimlendirme tek yerde: "az önce", "12 dk önce", "3 sa önce", "2 gün önce", "1 hafta önce", sonrası `d MMM yyyy`. 30 günden eskisi mutlak tarih
- [ ] `null` tarih **hiç gösterilmez** — "bilinmiyor" yazılmaz, künye tarihsiz kalır
- [ ] Türkçe biçim `Locale.forLanguageTag("tr")` ile; testte sabit an kullanılır (saat bağımlılığı enjekte edilir)
- [ ] Birim testleri: `null` → boş, sınırlar (59 sn / 60 sn, 23 sa / 24 sa, 6 gün / 7 gün, 29 gün / 30 gün)
- [ ] `:index-room`'a indekslenen videolar için tarih kolonu **nullable** eklenir; eski satırlar geçerli kalır (migration)

#### Neden `:gate`'de

Tarih bir **gösterim** alanı değil, sıralama ve "yeni videolar" (ticket 13) için **veri**. `:app`
ekstraktörü görmediği için (mimari kural) alanın kapının DTO'sunda olması gerekir.

## Comments

**2026-12-13 — agent.** Bitti; `:gate`/`:data-extractor`/`:index-room` yeşil.

- `:gate`: `VideoSummary.uploadedAt: Instant? = null` — sona ekleme, mevcut çağrı yerleri
  (`VideoSummary(video, kanal, başlık, süre, thumb, short)`) kırılmadı.
- `:data-extractor`: `UploadDates.uploadedAtOf(item)` → `StreamInfoItem.uploadDate?.instant`.
  An yoksa/ayrıştırılamazsa `null`; tahmin üretilmiyor.
- Biçim tek yerde: `:gate` `uploadedAtText(uploadedAt, now, zone)` (+
  `VideoSummary.uploadedAtText(now, zone)` kısayolu). Saat **ve** bölge enjekte edilir —
  test sabit anla koşar. `Locale.forLanguageTag("tr")`, 30 günden eskisi `d MMM yyyy`
  ("13 Kas 2026"). `null` → `null`, yani alan hiç yazılmaz.
- `:index-room`: `video.uploaded_at` **doldurulmaya başlandı** (epoch saniye);
  `SearchRow` ve `search` sorgusu tarihi taşıyor. Sütun **zaten** `v1` şemasında nullable
  vardı (ticket 06 ileriye dönük eklemişti) → **şema değişmedi, migration gerekmedi**,
  eski satırlar `NULL` ile geçerli ve `uploaded_at DESC` sıralamasında sonda kalıyor.
  `uploaded_text`/`uploaded_precise` bilinçli olarak yazılmıyor (aynı bilginin ikinci,
  ayrıştırılmamış kopyası).
- Testler: `:gate` 22 (13'ten), `:data-extractor` 13 (9'dan), `:index-room` 49 (47'den).
- **Kaynak tarih veriyor mu (ölçüldü, 2026-12-13):** dört kanalın ilk sayfası + bir videonun
  ilgili videoları. `@jawed` 1/1, `@veritasium` 30/30, `@kurzgesagt` 30/30,
  `@BarisOzcan` 30/30, ilgili videolar 20/20 → **111/111 dolu**. Yani `null` yolu bugün
  pratikte nadir; yine de tahmin üretilmiyor. Tarihler çoğu kez göreli metinden çözüldüğü
  için **gün** çözünürlüğünde (ör. `21:00Z` = İstanbul'da gece yarısı), aynı günün videoları
  eşit tarihli olabilir: sıralamada eşitliği `id DESC` bozuyor.
- **Yan bulgu (22'nin dışında, 19/20'yi ilgilendirir):** `channelUploads` **ikinci sayfası**
  `ParsingException: URL not accepted` veriyor — imleç URL'i artık
  `youtubei/v1/browse?prettyPrint=false` ve `channelTabLHFactory.fromUrl()` bunu kabul
  etmiyor. İlk sayfa (30 öğe) sağlam; geriye dönük doldurma (ticket 06) bu yüzden derinleşemez.

**19'a devir:** `VideoSummary.uploadedAt` ölçümde %100 dolu — kanal satırında
`summary.uploadedAtText(Instant.now(), ZoneId.systemDefault())` çağır, `null` dönerse tarihi
**hiç** yazma; sıralama için `uploadedAt`'i doğrudan kullan.
