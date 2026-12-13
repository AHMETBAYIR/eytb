# 12: Kütüphane — geçmiş, kaldığı yerden devam, "tekrar izle"

**What to build:** Çocuk bir videoyu yarıda bırakıp geri döndüğünde kaldığı yerden devam eder; feed'de "Tekrar izle" satırı, izlediklerini tekrar bulmasını sağlar. Bu satır **autoplay'in yerine** geçer: kaydırmaya devam edecek bir şey verir, ama allowlist dışına çıkmaz.

**Blocked by:** 23 (profil — veri modeli), 07 (feed + oynatıcı), 03 (kapı)

**Ön çalışma:** `docs/briefs/12.md` — uygulamadan önce oku (dosya haritası, kopyalanacak
kaynak satırlarıyla, riskler, açık sorular).

**Status:** ready-for-agent

- [ ] İzleme geçmişi tutulur ve **yalnızca allowlist içindeki** videolardan oluşur
- [ ] Konum kalıcıdır (süreç ölümünde kaybolmaz) ve oynatma 10 sn'de bir tek transaction'da yazar
- [ ] Feed'in **en üstünde** "**Kaldığın yerden**" satırı: en son yarıda kalan 5–10 video (D1, D3)
- [ ] Kanal allowlist'ten çıkınca geçmiş **gizlenir, silinmez**; geri eklenirse geri gelir (D2)
- [ ] Bitmiş videoya dokunulunca **0'dan** başlar, son kareden değil (D4)
- [ ] Geçmiş **sınırsız** büyür; v1'de budama yok (D6)
- [ ] Bir video bitirildiğinde "tekrar izle"den düşer, geçmişte kalır
- [ ] Kanal allowlist'ten çıkarılırsa o kanalın geçmiş/tekrar-izle satırları **anında** görünmez olur
- [ ] Otomatik oynatma (sıradaki video) **yoktur**; yerine yalnızca bu satır vardır

## Kopyalama kuralı (ADR-0005 — varsayılan yol)

Bu işi yaparken **önce mevcut istemcilerde karşılığını ara**: `references/flow` (asıl kaynak),
`references/newpipe`, `references/libretube`. Bir istemcide bu işin mantıklı bir karşılığı varsa
**kopyala ve uyarla** — sıfırdan yazmak değil:

- kaynak + lisans başlığı dosyanın başına (`Kaynak: Flow (GPL-3.0), <yol>`),
- kullanmayacağımız özellikleri **sil** (ölü kod bırakma),
- veri modelini bizim DTO'ya eşle (iki model yan yana yaşamaz),
- `docs/ATTRIBUTION.md`'ye satır ekle,
- filtre: izin verilmeyen videoya **yeni bir yol** açıyor mu? Açıyorsa kopyalama, gerekçesini yaz.

**Karşılığı yoksa** sıfırdan yaz — ama raporunda **"şu istemcilere baktım, karşılığı yok / uymuyor,
şu yüzden"** diye tek cümle yaz. Bu cümle yoksa iş eksik sayılır.

## Comments

**Uygulandı (2026-12-13), commit yok — ağaçta duruyor.**

- `:playback/WatchProgress.kt` (`WatchRow`, `ContinueWatchingRule` Flow kopyası, `continueWatching`,
  `WatchJournal`), `:playback/WatchStore.kt` (bellek + write-through, `markFinished`),
  `PlaybackRuntime.watch` / `installWatch`, `PlaybackService` 10 sn yazma döngüsü.
- `:app/SqliteWatchJournal.kt` (`eytb_watch.db` v1), `AppContainer` (hydrate/geçiş/silme),
  `ContinueWatchingShelf.kt`, feed'in üstünde şerit, `dump`'ta `watch` bloğu.
- **Cihazda bulunan ve düzeltilen hata:** `STATE_ENDED` geri çağrısı `onIsPlayingChanged(false)`'dan
  önce geliyor; `!isPlayingNow` kopyasına bakan savunma yüzünden **bitirme hiç çalışmıyordu**
  (video şeritten düşmüyordu). Koruma artık oynatıcının o anki hâline bakıyor.
- Kalan: bitirme kenarı cihazda **yeniden** doğrulanamadı (açılış/ekran görüntüsü bütçesi doldu);
  `:playback:test` kapsıyor (`markFinished…`, `bitirilmis_video…`), cihaz kanıtı bekliyor.
