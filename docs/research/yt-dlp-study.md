# yt-dlp incelemesi (2026.12.06) — istemciler, PO token, SABR, URL hattı

Amaç: yedek akış tarifimizi (web_embedded + yt-dlp-ejs + SABR/WebPO) yt-dlp'nin bugünkü
davranışıyla karşılaştırmak; bakım yüzeyleri ve ölçülebilir iyileştirmeler çıkarmak.
Kaynak: kurulu paket `/data/data/com.termux/files/usr/lib/python3.14/site-packages/yt_dlp/`
(`2026.12.06`, `RELEASE_GIT_HEAD 7912b5f`), kaynak satırları okundu; canlı deneyler bu ağdan
16 Aralık 2026'da koşuldu (token eklentisi ve çerez yok — eytb'nin duruşuyla aynı).

**Etiketler:** [K] = kaynak kodu satırından; [Ö] = bu incelemede ölçüldü; [T] = aktarılan bilgi
(issue/README).

## 1. İstemci matrisi (yt-dlp)

Varsayılan istemci listesi artık **TV odaklı** [K]:
`_DEFAULT_CLIENTS = ('tv_samsung', 'visionos')`; JS çalışma zamanı yoksa `('visionos',)`;
oturum açık/premium ise `('tv_downgraded', 'web')`. `web_embedded` **hiçbir varsayılan listede
değil**; yalnız `LOGIN_REQUIRED` + "Please sign in" (gated community) ya da yaş kapısı
görüldüğünde zincire eklenir [K].

| İstemci | Kimlik (ad / sürüm / no) | JS? | Auth? | GVS PO-token (HTTPS) | Not (kod içi yorumlar dahil) |
|---|---|---|---|---|---|
| `tv_samsung` | TVHTML5 5.20260707 / 7, Samsung UKS9800, Tizen 2.4.0 | evet | hayır | **gerekmez** | Varsayılan; ayrıntılı mercan gerektirmez |
| `visionos` | VISIONOS 1.02 / 101 (RealityDevice17,1) | hayır | hayır | **gerekmez** | Yalnız HLS (`hlsManifestUrl`: avc1 + vp09) |
| `tv` | TVHTML5 7.20260707.07.00 / 7 | evet | hayır | gerekmez | **Ölü**: "The page needs to be reloaded" [Ö] |
| `tv_downgraded` | TVHTML5 5.20260707 / 7 | evet | hayır | gerekmez | Başlıklı (authed/premium) varsayılanı; `tcl` player |
| `tv_simply` | TVHTML5_SIMPLY 1.0 / 75 | evet | hayır | **ister** | — |
| `web` | WEB 2.20260708.00.00 / 1 | evet | hayır | ister (HLS: önerilen) | SABR'a zorlanan istemci |
| `web_embedded` | WEB_EMBEDDED_PLAYER 2.20260708.00.00 / 56 | evet | hayır | ister, **itag 18 muaf** | HLS "önerilen" ama **deprioritize** (`source_preference -= 1`) |
| `web_safari` | WEB 2.20260708.00.00 / 1 (Safari UA) | evet | hayır | ister | HLS çoğunlukla yalnız güvenilir oturumlarda |
| `android_vr` | ANDROID_VR 1.65.10 / 28 | hayır | hayır | ister (`nrPT`) | **"2026.08.17'den beri tüm formatlar 403"** notu [K] |
| `ios` | IOS 21.26.4 / 5 | hayır | hayır | ister (HLS de `nrPT`) | SABR-only, kullanılabilir format yok [Ö] |
| `mweb` | MWEB 2.20260708.05.00 / 2 | evet | hayır | ister (premium muaf) | "ultralow" formatlar; token'lı çalışma yolu |

İstemci seçimi [K]: `player_client` değerleri `default`, `all`, `-ad` (hariç tut) ve adlardır;
bilinmeyen ad yalnız `Skipping unsupported client …` uyarısı verir. İstemciler **ters sırayla**
(öncelik düşüğünden) denenir; hata `report_warning` + `continue`'dur, asla ölümcül değildir.
Hepsi başarısızsa "All player responses are invalid. Your IP is likely being blocked by Youtube".
`visitorData` tüm zincirde **ilk bulunduğu yerden** alınır ve tekrar kullanılır; çerezler
`SOCS=CAI`, `PREF=hl=en&tz=UTC` (misafir), `hl='en'`, `timeZone='UTC'`, `utcOffsetMinutes=0`
zorlanır [K].

## 2. `web_embedded` tarifi — eytb ile karşılaştırma [K]

yt-dlp: `GET /embed/<id>?html5=1`, `Referer: https://www.reddit.com/`; ytcfg'den
`INNERTUBE_CONTEXT`, `STS`, `VISITOR_DATA`, `encryptedHostFlags`, `jsUrl`; `youtubei/v1/player?prettyPrint=false`;
gövde: `contentCheckOk`, `racyCheckOk`, `playbackContext.contentPlaybackContext.html5Preference=HTML5_PREF_WANTS`
+ `signatureTimestamp` (ytcfg `STS`, yoksa player JS regex) + `encryptedHostFlags` (her zaman);
başlıklar `X-YouTube-Client-Name: 56`, `X-YouTube-Client-Version`, `Origin`,
`X-Goog-Visitor-Id`, `User-Agent` (Safari 15.5). Bağlamda `thirdParty.embedUrl`.

eytb tarifi bunların **tamamını zaten taşıyor** [K, `WebEmbeddedPlayer.kt`]: Referer, `hl=en`,
`timeZone=UTC`, `utcOffsetMinutes=0`, `acceptHeader`, `thirdParty.embedUrl`, `prettyPrint=false`,
`contentCheckOk`, `racyCheckOk`, `html5Preference`, `signatureTimestamp`, `encryptedHostFlags`,
`X-Youtube-Client-Name: 56`, `X-Goog-Visitor-Id`, Safari UA. **Farklar**: bizde `SOCS=CAI`
çerezi yok (yt-dlp misafir oturumlarda gönderiyor); STS kaynağımız embed config + player JS
regex (yt-dlp önce ytcfg `STS`'ye bakar — davranış değişmez, ikisi de aynı değeri veriyor).
itag 18'in PO-token'dan muaf olması, yedek yanıtın niye yalnız itag 18 + HLS verdiğini açıklar [K].

## 3. PO token mimarisi [K]

- Bağlamlar: `player` (player isteği, `serviceIntegrityDimensions.poToken`), `gvs` (akış URL'si:
  HTTPS'e `?pot=`, HLS/DASH manifest yoluna `/pot/<token>`), `subs` (altyazı). Bu sürümde
  `_RSS`/`_GVS`/`_NO_COOKIES` gibi eski ipuçları yok; sağlayıcı protokolü `_SUPPORTED_CONTEXTS`,
  `_SUPPORTED_CLIENTS`, `_SUPPORTED_EXTERNAL_REQUEST_FEATURES` ile çalışır; **yerleşik HTTP
  sağlayıcı yok**, eklentiler `yt_dlp_plugins` grubundan yüklenir. Token yoksa politika
  istemcilerinde formatlar "require a GVS PO Token … may yield HTTP Error 403" diye atlanır;
  `tv_samsung`/`visionos` politika dışı olduğu için token'sız çalışır.
- WebPO bağlaması [K, `pot/utils.py`]: oturum kapalı GVS → `visitor_data` (veya içindeki
  11 karakterlik ziyaretçi kimliği); `html5_generate_content_po_token` deneyi varsa
  **video kimliği** (`content_binding = video_id`); oturum açık → `data_sync_id`;
  `player`/`subs` → daima `video_id`. Deney bayrağı embed config'in
  `serializedExperimentFlags` alanında okunur; canlı ölçümde bizim videolarda da **açık** [Ö].
- Önbellek [K]: `webpo` önbelleği anahtar `('webpo', content_binding, cbt, ip, proxy…)`,
  varsayılan TTL **6 sa** ("sunucu 12 sa diyor, güvenli olsun diye 6 sa").
- eytb durumu: sayfa akışı + `CONTENT` (videoId) bağlaması + jnn yedeği zaten var; token ömrü
  `GenerateIT` `estimatedTtlSecs`'ten (12 sa) alınıyor (0.9.1). yt-dlp'nin 6 sa varsayımından
  farklı ama sunucu değerine dayanıyor.

## 4. SABR duruşu [K, T]

yt-dlp'de **hiç SABR kodu yok** (`grep sabr|serverAbrStreamingUrl|ump` → yalnız bir yorum).
URL'siz `adaptiveFormats` atlanır:
`Some <client> client https formats have been skipped as they are missing a URL. YouTube may
have enabled the SABR-only streaming experiment for the current session.` (web/web_safari'de
debug: "YouTube is forcing SABR streaming for this client").
`formats=missing_pot` yalnız **URL taşıyan ama token'sız** formatları `MISSING POT` notuyla
tutar; SABR-only kayıtları kurtarmaz [Ö: çalıştırmalarda hiç `MISSING POT` satırı çıkmadı].
Issue **#12482** açık ve kilitli (2025-05-09); coletdjnz: "SABR indirici geliştiriliyor, daha
haftalar var"; 18 ay sonra hâlâ yok [T]. ⇒ eytb'nin SABR istemcisi bu alanda yt-dlp'nin
önünde; ona bakarak doğrulanacak bir kod yolu yok, yalnız kendi cihaz/birim kanıtımız var.

## 5. Oynatılabilirlik → davranış [K]

Durum eşlemesi istemci başına değil, **format yoksa** yapılır: `LOGIN_REQUIRED` + "Please sign
in" → zincire `web_embedded` eklenir; `LOGIN_REQUIRED` + "Sign in to confirm you're not a bot"
özel değil (format yoksa hata mesajına eklenir); `AGE_*` → `web_embedded` (misafir) ya da
`web_creator` (oturum açık); `UNPLAYABLE`/`ERROR` yalnız "made for kids" (→ `ios_producer` +
`web_embedded`) ve embed kapalı tetikler; ülke kısıtı → geo-restricted; captcha →
"playerCaptchaViewModel"; "try again later" → saatlik hız sınırı mesajı. `playableInEmbed`
kontrol akışında kullanılmaz, yalnız meta olarak dışa verilir.

## 6. URL / n-sig / HLS / DASH / indirme [K]

- **Player JS**: ytcfg'deki `PLAYER_JS_URL` / `jsUrl` (HTML regex yedeği kaldırılmış);
  `{player_id}-{varyant}` anahtarıyla **bellekte** önbellek; preprocessed-player disk önbelleği
  yt-dlp'de **kapalı** ("dosyalar büyük, rotasyon yok"). Varyantlar `main|tcc|tce|es6|tv|phone|embed|tcl`.
  eytb: 2 MB JS + 2'li önbellek + 2 dosyalık preprocessed disk deposu (daha ileride); anahtar
  yalnız `jsUrl` — `id-varyant` ayrımı eklemek ucuz bir sağlamlaştırma.
- **STS**: ytcfg `STS` → bellek → player JS regex `(?:signatureTimestamp|sts)\s*:\s*(\d{5,8})`;
  hiçbiri yoksa istek `signatureTimestamp` olmadan gider.
- **n-sig**: EJS (yt-dlp-ejs 0.9.0) ayrı bir JSC çatısı üzerinden; çalışma zamanı sırası
  `deno > node > quickjs > bun`; tüm n değerleri **bir çıkarma içinde bir kez toplanıp tek
  çağrıda** çözülür; sonuç bellek önbelleğinde `(player_key, ham n)`. Başarısızsa format
  **düşürülür**, ham n asla korunmaz; uyarı: "n challenge solving failed: Some formats may be
  missing". Doğrulama basit: dönen çözüm `ham n` ile bitiyorsa çözücü hata vermiştir [K].
  `sig` hâlâ var: EJS'ten permütasyon alınır, Python'da uygulanır (per-sig-uzunluğu disk önbelleği).
- **HLS**: yt-dlp **yalnız master URL yolundaki `/n/<değer>/`** kısmını çözer; playlistlerin
  **içindeki** varyant/segment URL'leri olduğu gibi kullanılır [K]. Manifest n'si çözülemezse
  HLS tamamen atlanır. Varyant/segment istekleri indirme anında normal GET'tir (10 deneme,
  beklemesiz, `Accept-Encoding: identity`). eytb `NsigRewriteDataSource`'su variant/segment
  URL'lerini de yeniden yazar — yt-dlp'nin yaptığından **fazlası**; zarar yok, ama yt-dlp'nin
  dayandığı şey master `/n/` çözümüdür.
- **DASH**: manifest URL'sinin `/n/`'si çözülür; `<BaseURL>` içinde n/sig yeniden yazımı yok.
  `probeUrl` hiç kullanılmaz.
- **Azaltma/indirme**: her HTTPS formatı için `http_chunk_size = 10 MiB` (**±%5 rastgele**),
  chunk başına yeni Range isteği; `rn` parametresi kullanılmaz; `expiresInSeconds` okunmaz;
  indirme sırasında 403 → hata (yeniden çözümleme yok; yalnız `--throttled-rate`/`--wait-for-video`
  tüm çıkarımı yeniden çalıştırır ve kaldığı bayttan devam eder).
- **Format sıralama (YouTube için)** [K]: `quality, res(min(en,boy)), fps, hdr:12, source,
  vcodec(av01 > vp9.2 > vp9 > hvc1 > avc1 > …), channels, acodec(opus > aac/mp4a),
  lang, proto(https > m3u8 > dash), size, br, …`. Yani 720p adayları arasında **önce fps**:
  vp9 720p60, av01 720p30'dan önce gelir. `fps <= 1` → yok sayılır; `res = min(w,h)` (dikey
  video güvenli); itag 22'ye `source −5`, web_embedded HLS'e `−1`; `quality` itag tablosundan,
  yoksa en yakın yükseklikten.
- **Playlist hatası**: `web_embedded` formatları arasında itag 18 PO-token muafı [K].

## 7. Canlı deneyler (yt-dlp 2026.12.06, tokensiz/çerezsiz, 16 Aralık) [Ö]

| Koşu | Sonuç |
|---|---|
| Varsayılan (`tv_samsung` + `visionos`) — `LXb3EKWsInQ`, `g7xpx78IP6c`, `j6F` | İlk ikisinde tam doğrudan adres merdiveni: avc1 ≤1080p60, vp9 ≤2160p60, vp9.2 HDR, av01 ≤2160p60; n deno + ejs 0.9.0 ile çözüldü. `j6F`: tv_samsung LOGIN_REQUIRED → web_embedded (OK, itag 18 + avc1 HLS) → visionos LOGIN_REQUIRED |
| `web_embedded` (tek) | `formats`: yalnız itag 18; `adaptiveFormats` adressiz (SABR-only uyarısı); HLS master avc1 |
| `android_vr` (tek) | Oynatılabilir; adresler var ama yt-dlp politikayla atlıyor: "require a GVS PO Token which was not provided"; yalnız itag 18 listelendi |
| `ios` (tek) | Kullanılabilir hiçbir şey yok (itag 18 ve HLS de yok) |
| `tv` (tek) | UNPLAYABLE: "The page needs to be reloaded" |
| `formats=missing_pot` | SABR-only kayıtlar için hiçbir şey göstermiyor; yalnız token'sız URL'li formatlar için |
| Canlı (`jfKfPfyJRdk`) | O an `post_live` (manifest yok) → iki varsayılan da UNPLAYABLE; canlı HLS/DASH gözlenemedi |
| Hata/hız sınırı | 11 koşuda 403/429/bot kontrolü yok; `tv_samsung` için bir "Detected a 6s ad" bilgisi (akışları etkilemez) |
| Görülen koruma notu | Player JS hash'i istek başına değişebiliyor (fa0822aa ↔ 1ba5f3ca) — sabitlenmez |

## 8. eytb'nin kendi probları (aynı gün, bu ağdan) [Ö]

Amaç: yt-dlp'nin "embed koşulları" (izleme sayfası olmadan) bizde de aynı sonucu veriyor mu,
ve SABR dışı bir yol açılıyor mu?

1. **tv_samsung'u yalnız embed sayfası + embed player JS ile denedik** (bizim bağlamımız;
   web_embedded'dan sonra zincire yeniden girmek istesek tarif bu olurdu):
   - `g7xpx78IP6c`, `LXb3EKWsInQ`, `dQw4w9WgXcQ`: playability OK, **tüm 36–44 adaptive format
     doğrudan adresli** (avc1, vp9, av01, opus/mp4a); HLS yok; `sts=20800001`; başlıklar
     `X-YouTube-Client-Name: 7`, TV UA. `j6F-bXTR2K0`: LOGIN_REQUIRED (beklendiği gibi).
   - n-sig embed player JS ile çözüldü; ilk video `g7xpx78IP6c` tüm itag'lerde `206` dönerken
     `LXb3EKWsInQ` aynı anda her istekte `403` verdi (çerez/session durumu ya da anlık IP
     sınırlaması olabilir; ağ tarafında açıklanamadı — geliştirme sayılmamalı).
2. **İlk kullanım gecikmesi (tv_samsung)**: URL alındıktan hemen sonraki istek `403`, ~3–12 s
   sonraki istek `206` (aynı URL, aynı başlıklar, iki farklı videoda). Başka bir videoda
   ilk istek de `206`. Yani yeni bir adres + yeni hostta kısa bir ısınma/gecikme yaşanabiliyor;
   eytb'nin "URL refresh bir kez" politikası bu durumda tek denemeden sonra hata gösterebilir.
3. **yt-dlp URL'leri bağımsız doğrulama**: yt-dlp'nin `tv_samsung` çıktısındaki URL, aynı
   süreçte hemen istediğimde `403`; ~12–24 s sonra `206`. Aynı URL saf `curl` ile de sonradan
   `206`; yani 403 ne içerik ne başlık kaynaklı — zamana/sunucuya bağlı (olası IP/dağıtım
   gecikmesi). **Ders:** 403'ü "URL bozuk" saymamak; en az birkaç saniye arayla ikinci deneme.
4. **HLS içinde n — çözüldü (aynı gün ikinci ölçüm)**: master URL'sinin `/n/`'si çözülüp
   master istenince, master metnindeki **varyant URL'leri de çözülmüş `/n/` değerini taşır**;
   varyant playlistindeki segment URL'leri de aynı çözülmüş değeri taşır. Bu adresler **tekrar
   "çözülürse" token bozulur ve segment `403` döner**. Kanıt (j6F-bXTR2K0, aynı dakika):
   - master `/n/` ham → çözülmüş → master `200` (6 171 B);
   - varyant satırı **olduğu gibi** → varyant playlist `200` (87 384 B);
   - ilk segment **olduğu gibi** → `200` + 126 712 B;
   - aynı segmentin `/n/`'si tekrar çözülmüş gibi değiştirilince → **`403`**.
   Aynı desen yt-dlp yolunda da birebir: yt-dlp çıktısındaki segment ham `200`, tekrar
   "çözülünce" `403`. Yani yt-dlp'nin "yalnız master `/n/`'sini çöz" kuralı zorunlu değil
   yeterli; **varyant/segment `/n/`'sine dokunulmamalı**. Daha önceki manuel 403'lerin nedeni
   buydu (bizim betikler çift çözüyordu), IP/hız sınırı değil. eytb zaten `covered()` ile bunu
   engelliyor (`WebEmbeddedPlayer.kt` `covered`: değer `nsig` anahtarı ya da **değeri** ise
   tekrar çözülmez; aynı gün notu orada da var). `NsigRewriteDataSource` yalnız eşlemedeki ham
   değeri değiştirdiğinden çözülmüş değere dokunmaz — davranış yt-dlp ile uyumlu, fazlası yok.
5. **Primary yol (NewPipeExtractor) zaten yeterli**: 5 videonun 4'ünde extractor DASH + vp9
   720p (itag 302/247) ve mp4a ses verdi; yalnız `j6F-bXTR2K0` `SignInRequiredException`
   (LOGIN_REQUIRED). Yani `tv_samsung`'un normal videolarda eytb'ye kazandıracağı bir şey yok;
   yalnız **extractor'ın istemcisi düştüğünde** ek bir doğrudan-adres kaynağı olur.
6. **Eşzamanlı canary**: o saatte `:canary:run` **RSS** aşamasında kırmızı düştü
   (`RSS akışı okunamadı: UC4QobU6STFB0P71PMvOGN5A`; RSS 503 dalgası — canary'nin bilinen
   ağ kırılganlığı). Bu incelemeden bağımsız; SABR ölçümü o koşuda çalıştırılamadı.

## 9. eytb için somut çıkarımlar (öncelik sırası)

### A. Gerçek açık: `EXTRA_CLIENTS` zinciri (Bakım · ADR-0017)
`android_vr` (yt-dlp: "2026.08.17'den beri tüm formatlar 403" notu), `ios` (hiçbir şey yok),
`tv` (7.20260707 UNPLAYABLE) bugün itibarıyla işe yaramaz; `mweb` token ister. Bunların yerine
**`tv_samsung`** (TVHTML5 5.20260707, `X-YouTube-Client-Name: 7`, Samsung/Tizen bağlamı) +
`visionos` (HLS) adayları konmalı; `web_embedded` gated videolarda yine ilk akış veren ol.
Kod değişikliği küçük (`WebEmbeddedPlayer.EXTRA_CLIENTS`), ölçüm: bizim probe'da 3/4 normal
videoda tam VP9/AV1 merdiveni verdi; `j6F` gated kaldı (web_embedded'a düşüyor).
Not: primary extractor çoğu videoda zaten çalışıyor; bu zincir yalnız "extractor düştü ama
video gated değil" hâli için sigorta. Test edilebilir: `EXTRA_CLIENTS` birim testi tablo
sürümleri (tv_samsung 5.20260707), fallback testi.

### B. Hata toleransı · ısınma / 403 (ADR-0016 ile ilgili)
Ölçüm: `tv_samsung` da `web_embedded` da ilk kullanımda kısa süreli 403 verip sonra 206
dönebiliyor (birkaç saniye). eytb'nin URL yenileme politikası 403'te "akışları yeniden çöz"
diyor; bu doğru ama **yenilemeden önce kısa bir tekrar (ör. 2–5 s sonra bir deneme)**
gereksiz yenilemeleri ve oynatma kesintilerini azaltır. Ayrıca `VideoStreams` URL'lerinde
`n` dışındaki parametre (`gir`, `spc` vb.) bizim tarafımızda değişmez; bu doğrulandı.

### C. Küçük, düşük riskli sağlamlaştırmalar
- `YoutubeNsigSolver`: dönen çözüm ham challenge ile **bitiyorsa** hatadır (`endswith`,
  yt-dlp'nin JSC kontrolü) — sessiz "çözülmüş" sanmayı engeller; birim testi 1 satır. *(0.9.1
  sonrası eklendi, `89c0acc`.)*
- **`covered()` koruması zaten testli**: `WebEmbeddedPlayerTest` "completeNsig playlist zaten
  cozulmus n tasiyorsa ek cozum cagirmaz" senaryosu bu yolu tutuyor; çift çözümün 403
  ürettiği artık canlı ölçümle de kanıtlı (§8.4). Yine de yeni bir yedek/segment widget'ı
  eklenirse aynı kural (çözülmüş değere dokunma) uygulanmalı.
- n çözümlerini tek WebView çağrısında **toplu** çözme (yt-dlp böyle yapıyor; bizde HLS + DASH
  için ayrı ayrı çağrılıyor) ve `(player_key, ham n)` bellek önbelleği zaten var.
- Player JS önbellek anahtarı `(id, varyant)` ayrımı: aynı player id farklı varyantlarla
  gelebilir (yt-dlp'nin gözlemi); bizim anahtar tam URL olduğundan bu riski taşımıyor gibi —
  kontrol edilmeli, değişiklik gerekebilir.
- `SOCS=CAI` çerezini embed/player isteğine eklemek (yt-dlp misafir oturumda gönderiyor);
  ölçüm olmadan davranış değişikliği getirmez, düşük riskli eşitleme.
- yt-dlp sıralamasında `fps` kodekten önce: bizim menüde 720p VP9 30fps vs 60fps iki satır
  aynı etiketi taşıyor ("720p VP9"); etikete `fps` eklemek (60 ise) veya sıralamada fps'i öne
  almak — kullanıcı deneyimi kararı; en az **etiket** farkı gerekli (0.9.1 açık bulgusu).

### D. Throttling / takılma şüphesi
yt-dlp HTTPS indirmeyi 10 MiB'lık Range parçalarıyla (+%5 jitter) yapıyor; HLS'te özel bir şey
yapmıyor (10 deneme, beklemesiz). 720p HLS'de gördüğümüz 1.5–13 s buffering takılmaları için
HLS segmentlerinde `Accept-Encoding: identity` ve **paralel ön-getirme (2–3 segment)** /
bağlantı yeniden kullanımı yt-dlp'nin yaklaşımına yakın bir deney olabilir; ama doğrudan
kanıt yok, önce ölçüm (hangi host, kaç bağlantı) gerek.

### E. SABR/WebPO — yt-dlp'den öğrenilebilecek sınırlı
yt-dlp'de SABR yok; bizim `SabrClient`'ın PO-token davranışı (GVS bağlaması: deney açıksa
video_id, yoksa visitor_data) yt-dlp'nin `pot/utils.py` kuralıyla aynı. `html5_generate_content_po_token`
deneyi bizim embed yanıtlarında da açık [Ö] — `WebPoTokenProvider`'ın CONTENT bağlamasını
yapması bu yüzden doğru. Token ömrü sunucudan alınıyor (12 sa); yt-dlp'nin 6 sa varsayımına
gerek yok. `estimatedTtlSecs` üst sınırı 24 sa zaten konmuş.
Öneri (düşük öncelik): SABR canary'yi ayakta tutmak; yt-dlp SABR indiricisini yayınlarsa
mesajlarını/alan haritasını karşılaştırma noktası olarak izle (issue #12482 kilitli, yeni
bilgi yok).

## 10. Doğrulanmamış / sınırlar
- `tv_samsung` ve `visionos`'un **NewPipeExtractor içine** eklenmesi (ör. mobil sitesi/
  extractor akışı) ölçülmedi; yalnız doğrudan InnerTube isteğiyle bizim koşullarda denendi.
- `android_vr`'nin 403 notu yt-dlp yorumundan [K]; biz denemedik (URL'ler zaten SABR tarafına
  değil, doğrudan adres yoluna düşüyor).
- Canlı yayın (gerçek `is_live`) HLS/DASH davranışı gözlenemedi (video `post_live`'dı).
- `web`, `mweb`, `web_safari`, `tv_simply` tek tek denenmedi.
- HLS segmentlerindeki 403'lerin nedeni çözüldü (çift `/n/` çözümü; bkz. §8.4). Yalnız
  `tv_samsung` adreslerinde görülen "ilk istek 403 → 3–12 s sonra 206" geçici davranışının
  nedeni hâlâ bilinmiyor (ısınma / IP hız sınırı adayı); tekrar ölçülmeli.
- `docs/v1-kapanis.md`'deki canary PASS satırı bu koşudan önceye aittir; o gün RSS 503
  nedeniyle kırmızıydı.
