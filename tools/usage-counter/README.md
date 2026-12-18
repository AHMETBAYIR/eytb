# eytb anonim kullanım sayacı (ADR-0041)

Uygulama günde en fazla bir kez `POST /ping` gönderir:

```json
{"id":"<32 hex rastgele kurulum kimliği>","version":"0.12.24","versionCode":45,"api":36}
```

Yalnız bu dört alan kabul edilir; fazladan alan **400** ile reddedilir. Sunucu kodu IP adresi
okumaz, istek/erişim logu tutmaz. Yalnız kimlik başına ilk/son gün, sürüm ve API saklanır.
`/stats` toplu sayı döndürür; kurulum kimliklerini listelemez.

## Sunucusuz seçenek: Cloudflare Worker + D1 (ücretsiz, kart gerekmez)
1. https://dash.cloudflare.com → ücretsiz hesap aç (sunucu kiralamak gerekmez).
2. **Workers & Pages → D1 SQL Database → Create** → ad `eytb-usage`.
   Console/Run SQL ile tabloyu oluştur:
   ```sql
   CREATE TABLE installs (
     id TEXT PRIMARY KEY,
     first_day TEXT NOT NULL,
     last_day TEXT NOT NULL,
     version TEXT NOT NULL,
     version_code INTEGER NOT NULL,
     api INTEGER NOT NULL
   );
   ```
3. **Workers & Pages → Create → Worker** → ad `eytb-usage` → Edit code:
   `worker.js` içeriğini yapıştır → Deploy.
4. Worker → **Settings → Bindings → Add → D1 database**:
   variable name `DB`, database `eytb-usage` → Save/Deploy.
   İsteğe bağlı: **Variables and Secrets** → `STATS_TOKEN` (rastgele uzun anahtar).
   **Observability / Workers Logs'u kapalı tut** (platform logu IP içerebilir).
5. Adres: `https://eytb-usage.<alt-alan>.workers.dev/ping`
   Sınama:
   ```bash
   curl -i -X POST https://eytb-usage.<alt-alan>.workers.dev/ping \
     -H 'Content-Type: application/json' \
     -d '{"id":"0123456789abcdef0123456789abcdef","version":"0.12.24","versionCode":45,"api":36}'
   # 204

   curl -H "Authorization: Bearer $STATS_TOKEN" \
     https://eytb-usage.<alt-alan>.workers.dev/stats
   # {"totalInstallIds":1,"active1d":1,...}
   ```
6. Bu adresi uygulamaya göm:
   ```bash
   ./gradlew :app:assembleRelease -PeytbUsagePingUrl=https://eytb-usage.<alt-alan>.workers.dev/ping
   ```

> Not: Cloudflare ağ katmanı isteği taşırken IP'yi zorunlu olarak görür; bizim kodumuz ve
> loglarımız IP saklamaz. Üçüncü taraf platformun kendi politikası geçerlidir; mutlak "IP
> hiç görülmez" isteniyorsa kendi VPS'inizde aşağıdaki Node sunucusu + erişim logu kapalı
> TLS proxy kullanılmalıdır.

## Kendi sunucun (VPS/Node 18+, bağımlılıksız)
```bash
cd tools/usage-counter
USAGE_PORT=8787 USAGE_STATS_TOKEN='uzun-rastgele-bir-anahtar' node server.mjs
```
TLS için önüne Caddy/nginx koyun; **erişim loglarını kapatın**. Örnek Caddy:
`usage.example.com { reverse_proxy 127.0.0.1:8787; log { output off } }`
Uç nokta: `https://usage.example.com/ping`.
