# eytb anonim kullanım sayacı sunucusu (ADR-0041)

Tek dosya, bağımlılık yok (Node 18+). Uygulama yalnız günde en fazla bir kez
`POST /ping` gönderir:

```json
{"id":"<32 hex rastgele kurulum kimliği>","version":"0.12.24","versionCode":45,"api":36}
```

Sunucu bu dört alanı doğrular; **fazladan alan gelirse 400 döner**. IP adresi okunmaz,
istek/erişim logu tutulmaz; yalnız kimlik başına ilk/son gün, sürüm ve API saklanır
(`usage-data.json`, izin `0600`).

## Çalıştırma
```bash
cd tools/usage-counter
USAGE_PORT=8787 USAGE_STATS_TOKEN='uzun-rastgele-bir-anahtar' node server.mjs
```
TLS için önüne Caddy/nginx koyun; **erişim loglarını kapatın** (aksi halde proxy IP
kaydeder). Örnek Caddy: `usage.example.com { reverse_proxy 127.0.0.1:8787; log { output off } }`
Ön yüzün HTTPS adresi uygulamada uç nokta olur: `https://usage.example.com/ping`.

Toplu sayı (kimlik listesi değil):
```bash
curl -H "Authorization: Bearer $USAGE_STATS_TOKEN" https://usage.example.com/stats
# {"totalInstallIds":...,"active1d":...,"active7d":...,"active30d":...,"byVersion":{...}}
```

## Uygulamaya gömme
Yayın derlemesinde:
```bash
./gradlew :app:assembleRelease -PeytbUsagePingUrl=https://usage.example.com/ping
```
Değer boşsa uygulama ağa çıkmaz (anahtar yine görünür, varsayılan açık — ADR-0041).
