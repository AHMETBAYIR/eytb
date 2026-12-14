# 64: `AppContainer.kt`'yi holder sınıflara böl (hub dosyayı fiziksel olarak kaldır)

**Status:** ready-for-agent · **kod** · tek ajan, seri, davranış değişikliği yok
**Ölçüm:** `docs/research/agent-concurrency.md` §C

## Neden

`app/src/main/kotlin/dev/eytb/AppContainer.kt` — **1873 satır, 19 bölüm**, 134 commit'in
**29'unda** (%21,6) dokunuldu, **hiçbir zaman tek başına** değil (o commit'lerde toplam 780 dosya
dokunuşu, 26,9/commit), +2070/−193. Paylaşılan dosya yüzünden en az iki commit iki ticket'ı
birleştirmek zorunda kaldı:

- `6e24099` — ticket 33 (indirme) + parity #6/#7 (arama), 37 dosya; gövde: *"iki calisma da
  AppContainer.kt'ye dokundu (searchWithLimit + downloadOptions)"*.
- `21f550b` — parity #15 + #19, 26 dosya; gövde: *"IKI CALISMA DA AYNI AGACTA"*.

Hub ortadan kalkarsa bu birleştirmeler **gereksiz** olur.

## Ne (tek ajan, tek commit, davranış değişikliği YOK)

`AppContainer` constructor'ı korunur; bölümler `by lazy` holder sınıflara taşınır, holder'lar
`AppContainer`'ı argüman olarak alır (kendi bağlantılarını **kurmaz** — ortak durum gerçek:
`libraries` (409), `localGates` (412), `denialLog` (196), `indexDbDelegate` (810),
`playlistFilters` (327); birden çok bölümden okunuyor).

Önerilen bölüm → dosya eşlemesi (satır aralıkları dosyadaki `// ---` başlıklarından):

| Holder | Kaynak bölüm(ler) | ~satır |
|---|---|---|
| `DownloadsHolder` | indirme (552–692) | 141 |
| `SearchIndexHolder` | yerel arama indeksi (808–940) | 133 |
| `PlaylistsHolder` | listeler (1072–1264) + kanaldan kaydedilen listeler (1265–1339) | 268 |
| `ProfilesHolder` | profiller (1384–1508) + veri sıfırlama (719–807) | 214 |
| `WatchHistoryHolder` | geçmiş (1015–1071) + denetim kaydı (941–1014) | 131 |
| `FeedHolder` | feed sıralaması (1546–1627) + feed tazeliği (1628–1704) | 159 |
| `BudgetHolder` | bütçe ve pencere (1729–1758) + kanal sınırları (1705–1728) + allowlist (1540–1545) | 60 |

`AppContainer` içinde kalanlar: kurulum (128–551 çekirdeği), motor (1340–1383), yaşam döngüsü
(693–718), kurulum (1509–1539), görünüm (1759–1873). Hedef: `AppContainer.kt` **< 600 satır**.

Sıra **mekanik** olmalı: her adımda `./gradlew :app:assembleDebug :app:testDebugUnitTest` yeşil,
ara commit yok (tek commit) — ama iş **tek ajan** tarafından yapılır. Bölmeyi 5 ajana dağıtmak
bölmeye çalıştığı çakışmanın kendisini üretir.

**Neden tek ticket, bölüm başına ticket değil:** bu tam olarak hub'ın yol açtığı hata; bölüm
başına ticket = 7 ajan × 1873 satırlık dosya = daha büyük çakışma.

## Kabul

- [ ] `AppContainer.kt` < 600 satır; 7 holder dosyası `app/src/main/kotlin/dev/eytb/container/`
      altında (ya da eşdeğer bir düzen), her biri KDoc'lu
- [ ] Public API (`AppContainer` üyeleri) **değişmedi** — çağrı yerleri dokunulmadı
      (`git diff --stat` yalnız `AppContainer.kt` + yeni dosyalar)
- [ ] `./gradlew :app:assembleDebug :app:testDebugUnitTest :policy:test :gate:test` yeşil
- [ ] Cihaz doğrulaması: `op dump` + önce/sonra `state.json` **eşit** (davranış aynı) — commit
      mesajına ölçüm yazılır
- [ ] Commit mesajı satır sayılarını yazar: önce 1873, sonra `<N>`
