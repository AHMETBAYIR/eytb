# 47: Kanal adı değişince arama eskir

**What to build:** Kanal adı değiştiğinde `video.channel_name_folded` güncellensin.

**Status:** ready-for-agent

## Sorun (parity #7 uygulanırken bulundu)

`video` satırları `INSERT OR IGNORE` ile yazılıyor. Kanal **yeniden adlandırılırsa** (YouTube'da
olur; kanal sahibi adını değiştirir) var olan videolar **eski** `channel_name_folded` değerini
taşımaya devam eder. Sonuç: çocuk yeni kanal adını arar, **hiçbir şey bulamaz** — üstelik arama
kanal adıyla eşleştiği için bu, tek eşleşme yolunun bozulması demek.

## Kural

- `RoomVideoSearchIndex.track()` içinde, videoyu yazdıktan sonra o kanalın satırları için
  `UPDATE video SET channel_name_folded = ? WHERE channel_id = ?` çalışsın — **yalnız değer
  değiştiyse** (gereksiz yazma yok; tarama sırasında binlerce satır olabilir).
- Aynı değişiklik `video_fts`'i de tazelemeli (FTS4 external content: `video` + `video_fts` ikisi
  de yazılmalı) — yoksa indeks ile FTS ayrışır.
- Tek transaction içinde.

## Kabul

- [ ] Test: `kanal adi degisince eski adla arama bulmaz yeni adla bulur`
- [ ] Test: `ad degismediyse yazma yok` (sayaç/rowid ile doğrula)
- [ ] Test: FTS ile tablo tutarlı (`video_fts` araması `video` satırıyla aynı sonucu verir)
- [ ] Tarama sonrası cihazda: kanal adı değiştirilip arandığında buluyor
