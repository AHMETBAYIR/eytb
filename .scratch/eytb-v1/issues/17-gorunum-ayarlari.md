# 17: Görünüm — karanlık mod, liste/ızgara, veri tasarrufu

**What to build:** Ucuz ve risksiz görünüm tercihleri: karanlık mod (sistemle uyumlu), feed yoğunluğu (liste/ızgara), thumbnail kalitesi ve veri tasarrufu.

**Blocked by:** 07 (feed)

**Ön çalışma:** `docs/briefs/17.md` — uygulamadan önce oku (dosya haritası, kopyalanacak
kaynak satırlarıyla, riskler, açık sorular).

**Görsel hedef:** `docs/design/flow-player-reference.md` — aynı kart/etiket/anahtar dili (ayarlar sayfası deseni).

**Status:** done

**Kısmen yapıldı:** Kısmen: dinamik renk opt-in anahtarı var (ebeveyn → Görünüm, varsayılan kapalı). Eksik: karanlık mod (sistem/açık/koyu), liste/ızgara, thumbnail kalitesi, veri tasarrufu.

**Tamamlandı (ticket 17, cihazda doğrulandı):** dört eksik kalem de yapıldı — tema `SYSTEM/LIGHT/DARK`
(`AppTheme`, cihaz başına), feed `LIST/GRID` (varsayılan liste, ızgara Flow'un yoğun kartı),
thumbnail `LOW/MEDIUM/HIGH` (`:gate/ThumbnailTiers`, hqdefault yedek zinciriyle), veri tasarrufu
(tavan 480p, thumbnail'i ezmez). Hepsi `ParentStore`'da kalıcı, yazma `bump()` ile **anında**
uygulanıyor (yeniden başlatma yok) ve yüzeyi yalnız ebeveyn ekranı (PIN arkasında).
Kanıt: `reports/ticket-17/` (4 ekran görüntüsü + `dump-*.json`), `docs/ATTRIBUTION.md`
(Ticket 17 tablosu).

- [x] Karanlık mod: sistem / açık / koyu üç seçenek (D11 — **yapılacak**)
- [x] (D12) Veri tasarrufu açıkken tavan **480p**; thumbnail kalitesini ezmez
- [x] Görünüm ayarları **cihaz başına** (D11 kararı: tema, profil seçiminden önce çiziliyor)
- [x] Feed liste veya ızgara; varsayılan **liste**, normal istemci yoğunluğu
- [x] Thumbnail kalitesi (düşük/orta/yüksek) ve veri tasarrufu anahtarı
- [x] Veri tasarrufu açıkken oynatma için düşük çözünürlük sınırı uygulanır
- [x] Tercihler kalıcı ve `ParentStore`'da; çocuk modunda **değiştirilemez** (veli ayarı)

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
