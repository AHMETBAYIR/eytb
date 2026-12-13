# 22: Video meta — yayın tarihi (`VideoSummary`)

**What to build:** Feed, kanal listesi ve geçmiş "3 gün önce" diyebilsin diye video meta'sına **yayın tarihi** eklenir. Bugün `:gate`'in `VideoSummary`'si yalnızca başlık/kanal/süre/thumbnail taşıyor; tasarım (v1-screens §D) tarih istiyor ve ticket 19/20 buna bağlı.

**Blocked by:** yok

**Blocks:** 19, 20, 13

**Status:** ready-for-agent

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
