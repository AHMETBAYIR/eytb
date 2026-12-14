# 60: İlk indeks sayfası 4,6 s — bileşenlerine ayır

**Status:** ready-for-agent · ölçüm + küçük düzeltme

## Ölçülen

`architecture-options.md` §2: indeks sayfası medyan **290 ms** (n=22) ama **ilk sayfa soğuk
≈4 600 ms**. Fark: Room açılışı + ilk InnerTube isteği. Hangi bileşenin ne kadar sürdüğü
**bilinmiyor** — bu yüzden "yavaş" demek kolaya kaçmak olur.

## Kabul

- [ ] `IndexSweeper` ilk sayfa için `db open` / `fetch` / `parse` sayaçlarını `Log.i` ile yazar
- [ ] Cihazda üç soğuk taramada sayaçların toplamı ≈4,6 s'ye eşitlenir (±%10)
- [ ] En büyük bileşen adlandırılır; **yalnız** ölçümün haklı çıkardığı iyileştirme yapılır
      (ör. Room açılışıysa: açılışı `eytb-startup` thread'inde önden başlatmak)
- [ ] İyileştirme yapıldıysa: ilk sayfa süresi önce/sonra + tarama toplamı değişmemiş
