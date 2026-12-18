# 0041 — Anonim kullanım sayacı (varsayılan açık, kapatılabilir)

Tarih: 2026-12-18 · Durum: Kabul (ürün sahibi kararı) · İlgili: ADR-0034, README, gizlilik metni

## Bağlam

Ürün sahibi "kaç kullanıcı kullanıyor, nasıl anlarız?" diye sordu. GitHub Releases indirme
sayısı tekil kullanıcı vermiyor (kendi doğrulama indirmelerimiz, tekrar indirmeler, botlar).
Ürün sahibi **varsayılan açık** ve ebeveyn ekranından kapatılabilir bir **anonim kullanım
sayacı** istedi. Bu, projenin önceki "analytics yok / tüm veri cihazda" taahhüdünden bilinçli
bir sapmadır; README, `docs/kurulum.md`, `docs/release-runbook.md` ve `AGENTS.md` buna göre
güncellenmiştir. Üçüncü taraf analytics/reklam/çökme SDK'sı hâlâ yasaktır.

## Karar

- **Anahtar:** Ebeveyn → Gizlilik → **"Anonim kullanım sayacı"**, `usage_counter_enabled`,
  **varsayılan `true`** (ParentStore `getBoolean(..., true)`). Kapatınca hiçbir istek atılmaz.
- **Gönderim:** Uygulama açılış/önplana gelişinde, anahtar açık + uç nokta tanımlı +
  çevrimdışı değilken **günde en fazla bir kez** (politika yereli `YYYY-MM-DD`, ADR-0012;
  güncelleme denetimiyle aynı gün). Arka plan bileşeni/WorkManager/zamanlayıcı yok.
- **Yük (whitelist, `UsagePing.payloadJson`):**
  `{"id":"<32 hex rastgele kurulum kimliği>","version":"x.y.z","versionCode":N,"api":NN}`.
  `id` ilk çalışmada `SecureRandom` ile 128-bit üretilir, SharedPreferences'ta tutulur;
  reinstall yeni kimlik üretir; cihaz kimliğinden türetilmez. **Video, kanal, geçmiş, profil,
  PIN, cihaz kimliği, reklam kimliği, başlık, URL yoktur.**
- **Uç nokta:** `BuildConfig.USAGE_PING_URL`, `gradle.properties` içinde
  `eytbUsagePingUrl=https://eytb-usage.huseyinbayir-hb.workers.dev/ping` (boşsa ağa
  çıkılmaz; yalnız HTTPS kabul edilir). 2026-12-18'de Cloudflare Worker + D1 (`eytb-usage`)
  kuruldu; `POST /ping` 204, fazladan alan 400, `GET /stats` toplu sayı döndürür. Mevcut
  `HttpsFetcher` (10 sn zaman aşımı + hedge, ADR-0040) kullanılır; ek SDK yok.
- **Sunucu referansı:** `tools/usage-counter/server.mjs` (Node 18+, bağımlılıksız). Yalnız
  dört alanı kabul eder; fazladan alanı 400 ile reddeder; `req.socket.remoteAddress` /
  `x-forwarded-for` / çerez **okumaz**, istek logu tutmaz. Kimlik başına ilk/son gün, sürüm,
  API saklar; `/stats` toplu sayı döndürür (kurulum kimliklerini listelemez). TLS için önüne
  konan proxy'nin erişim logu kapatılmalıdır; aksi halde IP proxy'de kalır.
- **Günde en fazla bir istek:** başarısız istekte de o gün işaretlenir; aynı gün tekrar yok.
- **Gizlilik metni:** README/kurulumda açıkça yazılır; "hiçbir şey otomatik gönderilmez"
  ifadesi yalnız tanılama raporu için kalır, sayaç ayrı madde olarak anlatılır.

## Sonuç / sınırlar

- Sunucu `/stats`: `totalInstallIds` (reinstall yeni kimlik → şişer), `active1d/7d/30d`,
  `byVersion`. Yaklaşık aktif cihaz; kesin tekil insan değil.
- Testler: `UsagePingTest` — yük alanları whitelist ve hassas alan yok, günlük kapı,
  HTTPS zorunluluğu, 32-hex rastgele kimlik, varsayılan açık + arayüz/servis kablolaması.
- Uç nokta yayın derlemesine gömülmeden özellik sahada istek atmaz; yayın öncesi ürün
  sahibinden HTTPS adresi alınır.
