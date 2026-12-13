# 18: Denetim kaydı ve veli özeti

**What to build:** Veli, bugünün kullanımını kanal bazında görür ve reddedilen denemeleri okuyabilir; çocukla konuşacak somut bir zemin olur.

**Blocked by:** 23 (profil — veri modeli), 08 (bütçe/oturum), 05 (allowlist)

**Status:** done

**Kısmen yapıldı:** Kısmen: ebeveyn ekranında 'bugün' özeti var (toplam + kanal başına). Eksik: reddedilen denemelerin denetim kaydı (zaman, gerekçe, video).

**Tamamlandı (2026-12-13):** Eksik olan parça yazıldı — "bugün" özeti zaten vardı
(`ParentScreen` §Bugün: toplam, kanal başına dağılım, "kanal bilinmeyen: N dk (feed'de gezinme)").
Eklenen: kapının reddi bir **`DenialRecorder`** yan etkisi olarak yazılıyor (`:gate`),
satırlar `:app/SqliteDenialLog` ile `eytb_audit.db`'de tutuluyor (profil başına son 100),
ve ebeveyn ekranında **"Reddedilen denemeler"** kartı var (zaman · başlık/kanal · gerekçe,
tek düğmeyle temizleme + onay). Cihaz kanıtı: `reports/ticket-18/`.

- [x] "Bugün" bölümü: toplam süre + kanal başına dağılım (çoktan aza) — **zaten vardı**
- [x] Kanalsız geçen süre ayrı satırda ("gezinme") — **zaten vardı**
- [x] Son N reddedilen deneme: zaman, gerekçe, video/kanal (varsa)
- [x] Kayıt yalnızca cihazda; hiçbir yere gönderilmez, analytics yok
- [x] Kayıt, PIN arkasında; çocuk modunda erişilemez
- [x] Silme: veli tek düğmeyle geçmişi temizleyebilir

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

**2026-12-13 — kopyalama kararı.** Baktığım istemciler: Flow (`ui/screens/settings/wellbeing/`,
`WatchTimeCard.kt`/`WatchTimeStats.kt`), LibreTube (`app/src/main/java`) ve NewPipe
(`app/src/main/java`) → **karşılığı yok**, çünkü hiçbiri *reddedilen denemeyi* kaydetmiyor:
Flow'un "wellbeing" ekranı **izleme süresini** raporluyor (haftalık grafik; tasarım §5'te
"ileride, şekli iyi, mekanizması değil" diye not edilmiş), LibreTube ve NewPipe'ta ebeveyn
kapısı/kaydı hiç yok. Kayıt, ürünün farkı olduğu için (`:policy`/`:gate` sınıfı, ADR-0005 §6)
sıfırdan yazıldı; kartın **kabuğu** zaten var olan Flow türevi bileşenleri kullanıyor
(`EytbCard`, `EytbSectionTitle`, `EytbScreenScaffold`) — yeni kopya yok, `docs/ATTRIBUTION.md`
değişmedi.

**Cihazda kalan yan etki:** denetim kaydında 1 gerçek satır bırakıldı (kalıcılık testi);
"Denetim kaydını temizle" ile silinir. PIN değiştirilmedi (ticket 24'ün bıraktığı `246810`).

**Görülen, dokunulmayan (bu ticket'ın dışı):** `AppContainer.deleteProfile` içinde
"Altıncı depo (ticket 13): son feed ziyareti damgası" yorumu var ama **çağrısı yok** —
`feedVisits.forget(id)` yazılmamış. Silinen bir profilin "gördüm" anı diskte kalıyor
(zararsız: kimlik yeniden kullanılmıyor). Denetim kaydı bu tuzağa düşmesin diye
`denialLog.deleteProfile(id)` açıkça çağrıldı; feed ziyareti satırı ayrı bir ticket'ın işi.
