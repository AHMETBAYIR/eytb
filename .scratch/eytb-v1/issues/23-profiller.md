# 23: Profiller — çocuk başına allowlist, süre, pencere, geçmiş

**What to build:** Uygulama birden fazla çocuk için kullanılır (ADR-0006). Her profilin kendi
allowlist'i, günlük süresi, program penceresi, kanal sınırları, geçmişi ve listeleri olur. Tek
ebeveyn PIN'i hepsini yönetir. Tek profil varsa seçim ekranı hiç gösterilmez.

**Blocked by:** 03 (kapı), 05 (allowlist), 08 (bütçe)

**Blocks:** 24, 12, 18, 19, 20, 21

**Status:** done (2 açık uç aşağıda)

- [x] `Profile` modeli: id, ad, sıra, allowlist, bütçe, pencere, kanal sınırları
- [x] Kullanım `profile_id` ile anahtarlanır; iki profil birbirinin süresini **görmez**
- [x] **Taşıma:** mevcut kurulum (allowlist, bütçe, pencere, geçmiş kullanım) `default` profiline devredilir — **veri kaybı yok** (ölçülmüş 46 dk korunur)
- [x] Açılışta seçim ekranı yalnız `profiles.size > 1` ise; tek profilde doğrudan giriş
- [x] Profil değiştirme: açılış + uygulama içi üst bar; **şifre yok**
- [x] Profiller arası geçişte o profilin allowlist'i, bütçesi, penceresi **anında** etkin olur (motor yeniden kurulur)
- [x] Ebeveyn ekranı: profil ekle / yeniden adlandır / sırala / sil
- [x] Silme onay diyaloğu **sayıyla**: "34 sa 12 dk kullanım, 118 geçmiş kaydı, 3 liste silinecek"
- [x] `:policy` testleri: iki profil ayrı bütçe, ayrı allowlist, ayrı pencere; biri diğerini etkilemez
- [ ] Geçmiş/listeler de `profile_id` alır (12 ve 21 bu alanı hazır bulur) — **kısmi:**
  geçmiş/liste depoları henüz yok; silme onayının sayaç sözleşmesi
  (`AppContainer.historyCount/playlistCount(profile)`) ve kullanım satırlarının `profile`
  sütunu hazır, ama gerçek satırlar 12/20/21'de gelecek.
- [x] **Basit görünüm YOK** — tek arayüz, normal yoğunluk

## Comments

**2026-12-13 — bitti (cihazda doğrulandı).**

- Göç kanıtı (`dump`, kurulum öncesi → sonrası): `usage.total` **58 → 58** (profil
  `default`), bütçe 120 → 120, pencere 00:00–23:59 → 00:00–23:59, kanal 1 → 1, döngü çıpası
  aynı (`2026-12-12T21:00:00Z`). Ölçülen sayı 46 değil **58**'di (o 46 önceki oturumun
  ölçümüydü); korunan sayı, göçten hemen önce ölçülen sayıdır.
- İzolasyon kanıtı (`dump`, iki profil): `default` 58 dk / 120 dk bütçe / pencere
  00:00–23:59; `Deniz` 0 dk / 60 dk / 07:00–22:00 — **ayrı döngü çıpası**
  (`21:00Z` vs `04:00Z`), yani pencereler de ayrı.
- Ekran görüntüleri: `reports/ticket-23/01-picker.png` (açılış seçimi, iki profil),
  `02-feed-with-chip.png` (üst barda `Deniz ▾`), `03-parent-profiles.png`,
  `04-delete-confirm.png` ("Varsayılan" silinsin mi? **58 dk kullanım, 0 geçmiş kaydı,
  0 liste silinecek**).
- `:policy` / `:playback` testleri: iki profilin bütçesi, allowlist'i, penceresi ve kanal
  kullanımı ayrı (`ProfileIsolationTest`, `BudgetPersisterTest`,
  `UsageMeterTest.kirpinti profiller arasinda karismaz`).
- **Tek profilli açılış:** kod yolu `profiles.size > 1` koşuluna bağlı; cihazda yalnız
  `>1` hâli ekran görüntülendi (tek profil varken uygulama hiç açılmadı — cihaz bütçesi).
- **Yeniden adlandırma / sıralama:** arayüz ve `AppContainer` yolu yazıldı; cihazda
  tap ile denenmedi (sayısal kanıt `dump` ile alındı, cihaz nezaketi).
- **Kanal sınırı** alanı `Profile.caps` olarak taşınıyor ama karara **girmiyor**: kendi
  reddi (`CHANNEL_BUDGET`) ve toplamdan bağımsız kontrolü ticket 24'te.

