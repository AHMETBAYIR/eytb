# eytb

Ebeveyn denetimli unofficial YouTube client. Bir ebeveyn **kanal allowlist** belirler; çocuk yalnızca o kanalları izleyebilir, **günlük bütçe** ve **program penceresi** sınırlarına uyar. Tek uygulama — cihazın tamamını denetleyen bir paket değil.

Kapsam ve kararlar: `.scratch/eytb-v1/spec.md`, `docs/adr/`, `GLOSSARY.md`.

## Modüller

| Modül | İçerik | Android'siz test |
|---|---|---|
`:policy` | **İçerik kapısı**'nın karar mantığı: allowlist, program penceresi, günlük bütçe, güvenilir saat | ✅ |
`:gate` | `ContentSource` arayüzü + `GatedContentSource` decorator (tek içerik yolu) | ✅ |
`:data-extractor` | Extractor'a dayanan `ContentSource`; DASH manifest üretimi; parça seçimi | ✅ (birim) |
`:data-index` | Yerel arama indeksi arayüzü + Türkçe katlama | ✅ |
`:lists` | Yerel oynatma listeleri: model + dedupe/sıra kuralları + allowlist görünürlüğü + kuyruk planı | ✅ |
`:auth` | PIN doğrulama, deneme merdiveni, yeniden kilitlenme | ✅ (`javax.crypto`) |
`:canary` | Günlük entegrasyon canary'si; CI'da kırmızı olursa release durur | JVM |
`:playback` | Media3 oynatma, oturum, bildirim (yapım aşamasında) | — |
`:app` | Compose UI + adaptörler (SharedPreferences, ProcessLifecycle, OkHttp) | — |

## Değişmezler

- **Kanalı allowlist'te olmayan video hiçbir yoldan oynanamaz** (ADR-0001). Karar liste render'ında değil, oynatma anında verilir. Yeni bir içerik yolu eklenirse aynı kapıdan geçmek zorunda; kapıyı atlayan yol bir bug'dır. **Oynatma listeleri de bir içerik yoludur**: kuyruk servise yalnız *video kimliği* taşır, her öğe sırası geldiğinde `GatedContentSource.streams()`'ten yeniden geçer (`:playback/PlaybackQueue.kt`). Listedeki satırda adres yok; liste "önceden onaylanmış" değildir.
- **`:app` extractor tiplerini görmez.** Extractor `:data-extractor` içinde `implementation` ile tutulur; public API yalnızca `HttpFetcher`, `JsEvaluator` ve `ContentSource`.
- **`:policy`, `:gate`, `:auth`, `:data-index` Android tipi içermez** — bu yüzden kurallar emülatörsüz test edilir.
- **Anonim kullanım sayacı (ADR-0041, 2026-12-18)**: ürün sahibi kararıyla ebeveyn ekranındaki
  "Anonim kullanım sayacı" anahtarı **varsayılan açıktır** (kapatılabilir). Açıkken günde en
  fazla bir kez cihazda rastgele üretilen kurulum kimliği + sürüm + Android API seviyesi
  `BuildConfig.USAGE_PING_URL`'e POST edilir (`UsagePing.kt`, `AppContainer.startUsagePing`,
  `EytbApplication` açılış/önplan; arka plan bileşeni yok). Video/kanal/geçmiş/profil/PIN/
  cihaz kimliği/reklam kimliği **gönderilmez**; sunucu kodu IP okumaz/saklamaz
  (`tools/usage-counter/`). Uç nokta boşsa ağa çıkılmaz. Bu istisna dışında üçüncü taraf
  analytics/reklam/çökme SDK'sı yoktur; README/kurulum/release-runbook/ADR-0041 güncel tutulur.
- **Hedef kitle 6–15 yaş** — "çocuk uygulaması" değil. 15 yaşındaki bir genç uygulamayı
  küçümsemeden kullanabilmeli: normal istemci yoğunluğu, normal özellik seti (hız, altyazı,
  kalite, geçmiş, listeler, arama), çocukça görsel öğe yok. Kısıtlar **görünümde değil,
  politikada**: allowlist, bütçe, pencere. Bu yüzden "çocuk olduğu için" hiçbir özellik
  kısılmaz; yalnızca "politikaya aykırı olduğu için" kısılır.
- **Beş sekme sabittir**: `İzle` · `Kanallar` · `Geçmiş` · `Listeler` · `Ebeveyn`.
  Kanallar, Geçmiş ve Listeler **ürün sahibi zorunluluğu** (ticket 19/20/21).
- **Lisans GPL-3.0** (extractor gereği). Kaynak yayınlanır. Sonraki sürümlere otomatik geçiş klozu **yok**: LibreTube ve Flow yalnız v3 (ADR-0005).
- **Dağıtım: F-Droid artık zorunlu değil.** Ürün sahibi F-Droid'i kritik saymıyor; imzalı APK'lar doğrudan GitHub Releases'ten de çıkabilir. F-Droid'e girmek *istenirse* yapılır — kodu o kısıtlara göre eğmeyiz. Play Store ise kapalı: YouTube'dan içerik çeken hiçbir istemci orada yayınlanamıyor.
- **x86 yok**: `abiFilters` yalnızca `arm64-v8a`, `armeabi-v7a`.
- **`media3-cast` yasak — sebep F-Droid değil, LİSANS:** Google Cast SDK kapalı kaynaktır, GPL-3.0 lisanslı bir uygulamayla birleştirilemez. `media3-decoder-ffmpeg` ise artık **serbest** (LGPL/GPL, GPL-3 ile uyumlu) — gerekiyorsa kullanılır, ama APK boyutu ve derleme yükü yüzünden önce Media3 `Transformer` tercih edilir.
- **Uygulama sabitleme / kiosk / Device Owner YOK.** `startLockTask`, `setLockTaskPackages`, `LOCK_TASK` modu, ekran sabitleme, `DevicePolicyManager` kullanılmaz — ne üründe ne testte. Ebeveyn kilidi **uygulama içidir**: PIN + `ParentSession` + `RelockPolicy`. Cihaz seviyesinde kilit kullanıcıyı telefonundan kilitleyebilir ve zaten ADR-0001/0002'de reddedildi. `am start --lock-task` ile test etmek de yasak.
- **Geçmiş silme ebeveynin işidir.** Çocuk geçmişini **görebilir**, silemez: ne tek öğe,
  ne tümü. Silme yalnız veli ekranında (PIN arkasında) ve onay diyaloğuyla. Uzun basma
  menüsünde "geçmişten kaldır" eylemi **yoktur**. Gerekçe: geçmiş, veliye ait bir kayıt.
- **Arka planda ses yalnız açık düğmeyle ve oynatma başına.** Varsayılan iki yoldan durur:
  (1) oynatıcı ekranından çıkış — `Connection.stopAndRelease` → özel komut `ACTION_STOP`;
  (2) **uygulamanın tamamı** arka plana düşmesi — `ProcessLifecycleOwner.onStop` →
  `AppContainer.stopPlaybackIfBackgroundDisallowed()` → niyet `ACTION_STOP`; ikisinde de oynatma durur
  ve bildirim kalkar. Oynatıcıdaki **"Arka planda oynat"** düğmesi (ticket 84, ADR-0013) yalnız ses
  modunu açar: video izi `setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)` ile kapatılır,
  `backgroundPlaybackAllowed` (`PlaybackRuntime.backgroundAudio`) açılır, ekrandan çıkış bağlantıyı
  durdurmadan bırakır (`Connection.release`), uygulama arka plana düşünce oynatma sürer; bildirimde
  **duraklat** ve **durdur** vardır. Düğmeye tekrar basınca aynı videonun görüntüsü geri gelir.
  Süre **günlük bütçeye sayılır**; bütçe veya program penceresi bitince oynatma durur ve bildirim
  kalkar. Video bitince durur; otomatik oynatma yoktur. Bayrak **kalıcı değildir**: her yeni video/
  oynatma başında kapalıdır ve video izi açıktır. Media3'te iki tuzak geçerli: (1) komut gönderildikten
  **sonra** denetleyici bırakılmalı, yoksa komut servise ulaşmaz; (2) özel komut `onConnect`'te **ilan
  edilmeli**, yoksa Media3 onu sessizce düşürür.
- **Reklam yok — yapısal, tesadüf değil.** YouTube reklamı **oynatıcıya** enjekte edilir; biz
  YouTube'un oynatıcısını kullanmıyoruz. `YoutubeProgressiveDashManifestCreator` ham ses/video
  akışlarını veriyor ve MPD'yi **biz** üretiyoruz (tek `Representation`, yalnız `googlevideo.com`).
  Bu yüzden reklam engelleyici katman yok, olmasına gerek de yok. **Bozulursa** (bir gün akışlara
  reklam karışırsa) canary kırmızı olur; sessizce geçmesin diye ticket 25 ile test altına alındı.
  Denetim iki yerde tek kaynaktan gelir: `:data-extractor/DashManifestAudit` (tek `Period`,
  tek `Representation`, tek `BaseURL`, izinli host listesi `*.googlevideo.com` — liste **tek yerde**,
  genişletmek bilinçli karar) ve `:gate/StreamDurations` (seçilen akışın/indirilen izin süresi
  videonun süresine eşit; reklam dikilmiş akış **uzar**). **Canary kırmızıysa release durur**:
  "geçici" diye yayınlanmaz, tolerans büyütülmez, host listesi genişletilmez — önce ne olduğu anlaşılır.
- **Kod kopyalanarak alınır** (ADR-0005). UI ve ek özellikler mevcut istemcilerden kopyalanıp
  uyarlanır: kaynak+lisans başlığı, kullanılmadığımız özellikler silinir, veri modeli bizim
  DTO'ya eşlenir, `docs/ATTRIBUTION.md` güncellenir.
  **Varsayılan: Flow'un politikaya aykırı olmayan HER özelliği kopyalanır** — sıfırdan yazmak
  yalnızca kopyalanacak bir şey yoksa (PIN, bütçe, allowlist, kapı) doğru cevaptır.
  Kaynak depo: `references/flow` (klonlu, commit `1ee128f`). **İçerik kapısını atlayan kod
  kopyalanmaz** (ADR-0001) ve lisans uyumu zaten çözülmüş durumda: Flow GPL-3, eytb GPL-3.
- **Köprü yalnız kabuk/kendi uid'ini/kökü kabul eder** (ticket 70): receiver
  `android:permission="android.permission.DUMP"` ister (kabuk taşır, sıradan uygulama taşımaz) ve
  ayrıca gönderen uid'i doğrulanır (`getSentFromUid`); yabancı uid `Log.w` + hiçbir şey yapmadan döner.
- **Cihazda kanıt: tap değil, debug köprüsü.** `adb shell am broadcast -a dev.eytb.DEBUG --es op dump`
  + `adb shell cat …/files/debug/state.json`. Ekran görüntüsü yalnız "nasıl görünüyor" için;
  sayısal doğrulama tap'le yapılmaz ve `am start` döngüsü yasak (cihazın sahibi onu kullanıyor).
  **Arayüz gözlemi** `op ui` (Compose semantik ağacı, eylemli düğümler, ≤1200 B, `--es match`
  Türkçe katlamalı) ve **eylemi** `tools/ui.sh` (`dump|find|wait|tap|text`): koordinat elle
  yazılmaz, hedef **etiket**tir. `tap` dokunmadan önce odak + klavye durumunu denetler,
  dokunuş sonrası ekranın **değiştiğini** doğrular ve eşleşme yoksa **hiç dokunmaz** (çıkış 1).
  Ayrıntı: `tools/README.md`; gerekçe: `docs/research/agent-ui-testing.md`.
- **Tarayıcı taklidi (TLS parmak izi) yok**: HTTP katmanı düz `HttpURLConnection`. YouTube'un bloklaması TLS'ten değil, InnerTube istemci matrisi + PO token'dan geliyor (ADR-0002'deki tetikleyiciye bakınız).
- **LOGIN_REQUIRED'da `web_embedded` yedeği** (ADR-0015): extractor'ın istemcisi "oturum doğrulaması" derse `:data-extractor/WebEmbeddedPlayer` gömme oynatıcı istemcisini (`WEB_EMBEDDED_PLAYER`, istemci no 56) dener; akış adreslerindeki `n` (nsig) parametresi `YoutubeNsigSolver` ile yt-dlp-ejs çözücü scriptleri kullanılarak çözülür, JS motoru `:app/WebViewJsEvaluator` (WebView/V8)'dır; çözülmüş `n` tekrar çözülmez (`covered`). Yedek akış **HLS**'tir (`SourcePath.HLS_VOD`): varyantlardan kalite menüsü kurulur (ürün tavanı 720p / veri tasarrufu 480p), playlist/parça `n` değerleri `:playback/NsigRewriteDataSource` ile okuma sırasında yazılır; HLS yoksa tek dosyalık progressive (itag 18, 360p, `SourcePath.PROGRESSIVE_SINGLE`) döner. Katmanlı yedekler (ADR-0017): `web_embedded` akış veremezse sırayla `tv_samsung → visionos → mweb` denenir (`tv_samsung` doğrudan adresli adaptif formatlar → DASH çifti, `visionos` HLS); HLS oynatma sırasında hata verirse aynı yanıttan gelen progressive'e **bir kez** düşülür (`StreamFallbackPolicy`); kanal sayfası extractor'dan gelemezse RSS son ~15 video verir (`rssUploadsFallback`, süre/thumbnail yok, `degraded`). Bu videolarda altyazı `captions` alanından (TTML) gelir; indirme sunulmaz. 403/404/410 hatasında URL yenilemeden önce aynı çözülmüş medya 2.5 sn sonra bir kez yeniden denenir (`WarmupRetryPolicy`); başarısızsa ADR-0016 yenilemesi devreye girer. Yedek başarısızsa davranış eski: `SignInRequired` kartı. Hesap/giriş yok, çerez saklanmaz (`SOCS=CAI` misafir onayı hariç), TLS taklidi yok.

- **Kodek önceliği (ADR-0035)**: bizim seçtiğimiz her video izinde sıra **AV1 → VP9 → AVC1/H.264**
  → sınır içinde en yüksek çözünürlük → bit hızı. Kural **mutlak**: 144p VP9, 720p avc1'i yener
  (ürün sahibi kararı, 16 Aralık denetimi). Tek yer `:data-extractor/TrackSelector` (`ranked`/
  `codecRank`); normal DASH listesi ve yedek yolun varsayılan havuzu (HLS + doğrudan + SABR)
  buna bakar. **Uygulanmaz** (bilinen sınır): "Otomatik" (ABR) satırı ve canlı HLS — orada
  Media3 seçer. Yan etki: havuzu SABR kazanırsa WebPO token'ı o anda üretilir (ADR-0033 ek).
## Komutlar

```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
./gradlew :app:assembleDebug
./gradlew :policy:test :gate:test :auth:test :data-index:test :data-extractor:test
./gradlew :lists:test :playback:test          # listeler (ticket 21) + kuyruk karar tablosu
./gradlew :canary:run          # gerçek YouTube'a karşı entegrasyon kanıtı
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
```

`/tmp` yazılamaz — `$TMPDIR` kullan. AGP'nin Maven `aapt2`'si x86_64 olduğu için bu cihazda `~/.gradle/gradle.properties` içinde `android.aapt2FromMavenOverride` gerekir (commit edilmez, CI'de gerekmez).

## Sürekli güncel tutulacaklar

Bakım yükünün tam listesi. Bir şey burada değilse güncel tutulmak zorunda değil.

- **NewPipeExtractor** (`gradle/libs.versions.toml` → `newpipeExtractor`, şu an `v0.27.2`) —
  **birinci bakım yükü**. YouTube değişince veri çekme bozulur; upstream düzeltmesi
  gelince sürümü yükselt (v0.27.2 Kotlin geçişi `kotlin` 2.5.0 + `ksp` 2.3.16 ister),
  ardından `:canary:run` **yeşil** olmalı (ADR-0002: "güncelleme
  temposu bir CI yükümlülüğü: günlük extraction canary + extractor sürüm bump'ı"). Etki:
  `:data-extractor`. Sürüm **yalnız** `libs.versions.toml`'da yaşar.
  **Bağlı pin — nanojson** (`libs.versions.toml` → `nanojson`, sabit commit `e9d656…`): extractor'ın
  runtime bağımlılığıyla **aynı artefakt**; `:data-extractor` onu compile için açıkça ister
  (`WebEmbeddedPlayer`/`YoutubeNsigSolver` JSON okur/yazar). Extractor bump'ında nanojson sürümü
  değişirse bu satır da aynı commit'te hizalanır; değişmezse dokunulmaz.
- **yt-dlp-ejs çözücü scriptleri** (`data-extractor/src/main/resources/dev/eytb/data/ejs/`,
  şu an `0.9.0`; sürüm + sha256 `UPSTREAM.txt`'de) — **ikinci bakım yükü** (ADR-0015):
  YouTube'un "oturum kapısı" videolarında `n` (nsig) çözümü bu scriptlerle yapılır. Yeni
  sürüm çıkınca iki `.js` dosyasını değiştir, `UPSTREAM.txt` sürüm/sha256'sını güncelle
  (`EjsScriptsTest` bütünlüğü bekler), `:data-extractor:test` + cihazda yedek oynatma
  kanıtla. Canary her gün PyPI'deki son sürümle karşılaştırır: fark varsa gömülü sürüm **30 günden
  eskiyse canary kırmızı** olur (ADR-0022; `UPSTREAM.txt` → `released=`), değilse `UYARI:` yazar;
  **gerçek bozulmayı** canary'deki `fallback=… segment=200` kontrolü yakalar.
  `web_embedded` istemci tarifi (`:data-extractor/WebEmbeddedPlayer`, yt-dlp `_base.py`/
  `_video.py` karşılığı) ve **ek istemci tablosu** (`EXTRA_CLIENTS`: tv_samsung/visionos/mweb
  clientVersion + userAgent, yt-dlp `INNERTUBE_CLIENTS`'tan 2026-12) aynı bakım yüzeyidir:
  istemci alanları/sürümleri değişince oradan uyarlanır; eskiyen bir istemci yalnız ret verir
  ve zincir sonraki adıma geçer (ADR-0017).
  **Dublajlı yedek** (ADR-0036 ek, 2026-12-17): `web_embedded` yanıtı çoklu ses izi taşıyorsa
  `tv_samsung` ayrıca denenir (doğrudan adresli ses izleri; `AudioTrackMeta` — `audioTrack`/`xtags acont`).
  `tv_samsung` vermezse eski tek-ses davranışı kalır.
- **SABR protokolü (UMP + protobuf)** (`data-extractor/.../SabrUmp.kt`, `SabrProto.kt`, `SabrClient.kt`,
  `SabrConfig.kt`, `SabrStreamReader.kt`; `gate/ContentSource.kt` `SabrStreams`; `playback/SabrDataSource.kt`;
  ADR-0033) — **üçüncü bakım yükü**: yedek videolarda vp9/opus (`adaptiveFormats`) yalnız SABR ile gelir.
  UMP özel non-LEB128 varint'i + parça kimlikleri + protobuf alan numaraları `googlevideo` npm (5.2.0) ve
  `references/flow` SABR sınıflarından türetildi; alan haritası değişince `Sabr*Test` + cihaz kanıtı
  (`path=SABR_VOD`) ile güncelle. Belirtiler: `SABR_ERROR`, `media=0`, `status=3`. **Canary 8. adım**
  SABR protokolünü her gün tokensız ölçer: `sabr=t0:http=200,media=…,status∈{1,2}` ve sınır
  `t60:status=3,media=0` (sınır kayarsa `sınır=değişti` notu — hata değil, token gerekliliği yeniden
  değerlenir). Attested (token'lı) akış JVM'de üretilemez: o yalnız cihazda kanıtlı.
  **SABR reddi** (2026-12-16, ADR-0033 ek): bazı videolarda sunucu hiç medya vermiyor (yanıt yalnız
  `SABR_CONTEXT_UPDATE` + `SNACKBAR_MESSAGE` + boş çerezli `NEXT_REQUEST_POLICY`); okuyucu `sabr: no media`
  fırlatır, servis `VideoOption.NO_SABR_ID` ile **nesil başına bir kez** SABR'siz yeniden çözer (`SabrFailurePolicy`),
  kaynak reddi 30 dk hatırlar (`ContentSource.noteStreamFailure` → satır yok, token yok). Kanıt logu:
  `SABR reddedildi → SABR'siz yeniden çözümleme` ardından `SABR'siz çözümleme başarılı path=HLS_VOD`.
- **WebPO/BotGuard token akışı** (`app/.../PageBootstrap.kt`, `WebPoTokenProvider.kt`, `WebViewPoEvaluator.kt`
  — ADR-0033) — **dördüncü bakım yükü**: YouTube ana sayfa BotGuard challenge'ı (`ytcfg`/`EVENT_ID`/
  `window.ytAtN`), `jnn-pa` WAA `/Create` + `/GenerateIT` endpoint'leri + `requestKey`
  (`O43z0dpjhgX20SCx4KAo`) + API anahtarı + VM sözleşmesi (`webPoSignalOutput`) ve `CONTENT` binding
  (videoId). Kaynak referans: `references/flow` `PageBootstrap`/`PagePoToken`, `bgutils-js` 4.0.3,
  `references/youtubei-js`; değişince token sessizce null'a düşer: SABR satırları menüde **kalır**
  (yanıttan listelenir), SABR'lı seçim ya da SABR'ın kazandığı varsayılan havuz HLS/direct'e düşer
  (log: `EytbPo`). Token **seçim anında** üretilir (0.10.1: ilk çözümleme ödemez); varsayılan havuz
  SABR'ı kazanabilir (ADR-0035, ADR-0033 ek). Token ömrü `GenerateIT` `estimatedTtlSecs` (ölçülen 12 sa,
  üst sınır 24 sa; alan yoksa 30 dk). JNN yedeği + negatif önbellek (1 dk) korunur. Cihaz kanıtı:
  debug köprüsü `op po --es video <id>` (token var/yok + süre) ve `op tracks` → `sabr{…}`.
- **Uygulama içi güncelleyici** (`app/src/main/kotlin/dev/eytb/UpdateLogic.kt`,
  `AppUpdates.kt`, ADR-0034) — sabit depo/API URL'si (`AHMETBAYIR/eytb`, GitHub Releases
  `/releases/latest`), yayın varlıkları `eytb-X.Y.Z.apk` + `SHA256SUMS`
  (`<sha256>  <ad>` biçimi), API alanları (`tag_name`, `assets[].name/browser_download_url/size`,
  `draft`/`prerelease`). Depo/varlık adlandırması veya API biçimi değişirse `UpdateLogicTest`
  + `AppUpdatesTest` güncellenir; cihazda bilinmeyen-kaynak izni akışı ayrıca elle sınanır.
  Günlük denetim (2026-12-16): `AppContainer.startDailyUpdateCheck` uygulama açılışında/öne
  gelişte çağrılır; `ParentStore.KEY_UPDATE_CHECK_DAY` (`update_check_day`) ve
  `KEY_UPDATE_PROMPT_DAY` (`update_prompt_day`) yerel gün (`YYYY-MM-DD`) tutar; yeni sürüm
  varsa `EytbRoot` → `UpdatePrompt.kt` modal popup'ı gösterir (günde en fazla bir popup;
  arka plan zamanlayıcı/WorkManager yok).
- **Canary** — `.github/workflows/canary.yml` her gün `23 3 * * *` (03:23 UTC) koşar:
  `:canary:run` + `.github/scripts/canary-pin-gate.sh`. **Kırmızıysa release durur.**
  Pin taşındıysa yeşil canary olmadan sürüm adayı değildir. Pin gate **yalnız NewPipeExtractor**
  pinini karşılaştırır; yt-dlp-ejs sürümü kırmızı değil `UYARI:` olarak raporlanır. `CanaryCheck` artık
  **web_embedded yedeğini** de dener (`fallback=j6F-bXTR2K0 … selected=… segment=200` +
  `ejs=… (güncel)`): gömme oynatıcı istemcisi, n-sig çözümü (node'da yt-dlp-ejs) ve HLS
  segmenti gerçek ağa karşı her gün kanıtlanır.
- **YouTube'a özgü kendi noktalarımız** (extractor'dan bağımsız bozulabilir; bekçi:
  canary + birim testler): `:data-extractor/DashManifestAudit` (izinli host listesi
  `*.googlevideo.com`, **tek yer**; genişletmek bilinçli karar), `:gate/StreamDurations`
  (reklam dikilen akış uzar), `:data-extractor/StreamRouting` (LIVE→HLS, POST_LIVE→DVR,
  VOD+DASH→OTF), RSS tazelik (`latestUploads`). ADR-0002 tetikleyicisi: canary **3 gün üst
  **Dublaj seçimi** (ADR-0036): extractor `audioStreams`'ı (`audioTrackId`/`audioTrackType`)
  `:data-extractor/AudioTrackSelection` ile izlere gruplanır; varsayılan **özgün** izdir, her izin kendi
  DASH manifesti `VideoStreams.audioTracks` ile `:playback`e gider (`StreamSources` merge eder).
  Yalnız PROGRESSIVE yol (normal DASH) — HLS/SABR embedded yolu ve OTF/DVR tek seslidir.
  üste** 403/429 ise tarayıcı taklidi yeniden değerlendirilir.
- **Media3 / ExoPlayer** (`libs.versions.toml` → `media3`, şu an `1.11.2`) — oynatma, oturum,
  bildirim. Fırsatçı yükseltme; yükseltmede `:playback:test` + `:canary:run`.
  Açılış/seek siyaseti `:playback/PlaybackBufferPolicy` + `:playback/StreamWarmup` (ADR-0037:
  `CLOSEST_SYNC`, 500/1000 ms tampon, çözümlemede ilk-bayt ön-ısınması); "Önce hızlı aç"
  ayarı (`ParentStore.KEY_PREFER_AUTO_QUALITY` → `PlaybackRuntime.fastStartEnabled`,
  **varsayılan açık**) iki aşamalı başlangıç: `VideoOption.FAST_START_ID` (H.264/≤480p,
  yedekte token'sız HLS) → tercih edilen kaynak arka planda **sessiz devir teslimle**
  devralır (`FastStartPolicy.handoverReadiness`; duraklatılmışsa hemen, oynarken ısınma +
  yeterli tampon; `PlaybackRuntime.fastHandover` maskesi + `PlayerView.setKeepContentOnPlayerReset(true)`
  eski kareyi korur, spinner/oynat ikonu oynamaz; **geçiş öncesi hedef ikinci sessiz
  oynatıcıyla ortak `SimpleCache`'e (64 MB LRU) indirilir, `PreloadVerdict.READY` olmadan
  mevcut akış bırakılmaz** (`preloadPlayer` — elle kalite/kodek değişimi dahil; SABR özel
  POST olduğu için ön-yüklenmez: `SabrSeekPosition` sahte seek konumu + `SabrStreamReader.open(startTimeMs)`
  ile ilk UMP isteği `playerTimeMs=hedef` yapar, geçiş doğrudan maskeye düşer); kalite rozeti önce seçili seçeneğin yüksekliğini
  kullanır, `Tracks` yalnız yedek — ADR-0038 ek). `:data-extractor`'a
  `VideoOption.FAST_START_ID` yeni bir seçim kimliğidir; menüde görünmez, `option == null` ve
  ayar açıkken `PlaybackService` kullanır.
- **Cihazsız UI testleri (2026-12-27)**: `:app` birim testlerinde **Robolectric 4.18.1 +
  Compose UI test** (`ui-test-junit4`/`ui-test-manifest`, JUnit4 `@RunWith`, vintage motoru
  `testRuntimeOnly`). Telefon/emülatör gerekmez; `ProfilePickerUiTest`, `ChromeUiTest` gibi
  testler `src/test` altında `testDebugUnitTest` ile koşar. Termux'ta glibc nativeruntime
  gerektiğinden `tools/glibc-java.sh` otomatik devreye girer (Arch/glibc JDK 21 varsa; CI'da
  normal JDK). `ui-test-manifest` **debugImplementation** olmalıdır, `testImplementation` değil;
  JUnit4 motoru **testRuntimeOnly** olmalıdır (app runtime'ına sızarsa META-INF/LICENSE çakışır).
- **AndroidX / Compose BOM / Room / Activity / Lifecycle / JUnit + Kotlin / KSP / AGP / Gradle
  wrapper (9.9.4) + JDK 21 (CI)** — normal bakım: birkaç ayda bir, güvenlik ve düzeltme
  sürümleri (`gradle/libs.versions.toml` + `gradle/wrapper/gradle-wrapper.properties`). KSP
  2.3.16 (yeni bağımsız şema) Kotlin 2.5.0 ile doğrulandı; `kotlin`/`ksp` yine birlikte test edilir.
  **AGP 9.5.3** (2026-12-26): built-in Kotlin — Android modüllerinde `org.jetbrains.kotlin.android`
  plugin'i **yoktur** (eklenmez), `compileSdk` blok DSL'i (37.2 / minor 2), Build Tools **36.0.0**,
  özel `BuildConfig` alanı (`USAGE_PING_URL`) `androidComponents.onVariants { buildConfigFields }`
  ile tanımlanır; `defaultConfig.buildConfigField` kullanılmaz. AGP 9 varsayılanı yalnız debug
  birim testi üretir (`testReleaseUnitTest` yok; toplam test 1 388).
  Yükseltmede tüm testler + `:app:assembleDebug` (+ değişen yüzeye göre lint).
- **Kopyalanan Flow UI'ı** (`app/src/main/kotlin/dev/eytb/ui/flow/`, 89 dosya ≈ 10.800 satır) —
  **otomatik takip yok** (ADR-0005: kopyala-uyarla). Upstream'de işimize yarayan bir düzeltme
  olursa **elle** alınır; kaynak başlığı korunur, `docs/ATTRIBUTION.md` güncellenir.
- **`docs/ATTRIBUTION.md`** — yeni bağımlılık eklenince ya da kod kopyalanınca satırı eklenir;
  lisans uyumunun tek kaydı (GPL-3.0 zorunluluğu).
- **İmza sertifikası** (`~/.eytb-keys/`, SHA-256 `dba0b010…`, 2054'e kadar) — **değiştirilmez**;
  değişirse uygulama kimliği değişir ve güncelleme yolu kapanır. Yedek ürün sahibinin işi.
- **CI** — `.github/workflows/ci.yml` her push/PR'de birim testleri + `:app:assembleDebug`
  (+ `:canary:compileKotlin`) koşar; gerçek ağa karşı günlük kanıt canary'dedir. R8/hacim
  optimizasyonu henüz yok (brief `docs/research/ticket-11-distribution.md`).

## Cihaz ayarları — uçak modu YASAK

- **Uçak modu açmak yasak.** Ajan kendi model bağlantısını uçak modundan kurar: radyoyu
  kapatınca ajanın kendisi ölür ve uçak modu **açık kalır** (bir kez oldu: iki ajan öldü,
  ardından "ağ bozuk" diye yanlış teşhis kondu).
- Çevrimdışı davranışı test etmek için **uygulama içi bayrak** kullanılır:
  `op offline on|off` — `HttpFetcher` hata döndürür, radyo dokunulmaz.
- **Ekran boyutu/yoğunluğu (`wm size`/`wm density`) istisnadır** — tablet/TV düzenini
  telefonda denemek için ürün sahibi izin verdi. Kural: **önce mevcut değeri yaz**, iş bitince
  `wm size reset` / `wm density reset`, ve commit'te önce/sonra değerleri görünsün.
- Genel kural: cihazın **sistem ayarları** değiştirilmez (parlaklık, döndürme kilidi, ağ,
  pil). Yalnız uygulamanın kendi durumuyla oynanır. Döndürme testi için `user_rotation`
  istisnadır — sonunda **eski değere geri alınır**.
- **`adb uninstall` / `pm uninstall` / `pm clear` YASAK — her paket için, `dev.eytb` için
  özellikle.** Telefon **release** sürüm + kullanıcı verisi taşır (profiller, PIN, geçmiş,
  listeler); kaldırmak **geri alınamaz**. Bir kez oldu (2026-12-16): `emulator-5554`,
  `localhost:5555` ve `127.0.0.1:5555` **aynı fiziksel telefonun** takma adlarıydı, emülatör
  yoktu; ajan köprü kurulumu için debug sürümü yüklemek üzere release'i kaldırdı ve telefondaki
  tüm uygulama verisini sildi (0.9.1 kanıt turu). Kurallar:
  1. Bir seri adının emülatör olduğu **`ro.boot.qemu=1` ile** kanıtlanır — adla (`emulator-…`)
     **asla**. `tools/emulator-test.sh` bunu `tools/assert-emulator.sh` ile yapar; emülatör
     değilse hiçbir şey kurmaz. Ajan bir "emülatör"e kurulacak/uninstall edilecek iş başlatmadan
     önce aynı kontrolü çalıştırır ve çıktıyı rapora yazar.
  2. Debug'ı release'in üzerine kurmak imza uyuşmazlığı yüzünden **uninstall** gerektirir = veri
     silme. Bu gerekirse **dur ve kullanıcıya sor**; ajan kendi başına kaldırmaz.
  3. Telefon release kalır; cihaz kanıtı release build + logcat (`Eytb*`) + uiautomator ile
     alınır. Köprü (`op …`) yalnız doğrulanmış emülatörde ya da kullanıcının açıkça debug kurulumu
     istediğinde kullanılır.

## Commit disiplini

- **Ajan çalışırken `git add -A` YASAK.** Paralel ajan dosya yazar; `-A` onun *yarım* işini
  commit'e süpürür ve geçmiş yalan söyler (bir kez oldu: `49c5c88` oynatıcının ara sürümünü
  aldı). Yol **açıkça** verilir: `git add <dosyalar>`.
- Ajan bitmeden commit atılmaz; bitince `git status --short` okunur ve beklenen dosya sayısı
  doğrulanır.
- Commit mesajı **ölçülen** şeyi yazar (test adı, cihaz çıktısı, sayı). "Düzeltildi" tek başına
  kanıt değildir.
- **Kapı kurulu olmalı:** `tools/install-hooks.sh` → `git config core.hooksPath .githooks`.
  `.githooks/pre-commit` staged Kotlin/Gradle varsa `:app:assembleDebug :policy:test :gate:test
  --offline` koşar; kırmızıysa commit **reddedilir**. Ölçülen: docs-only ~0,03 s (atlar),
  Kotlin değişikliği ~1,3 s. Acil atlama `SKIP_GATE=1 git commit ...` (commit gövdesine sebep yazılır).
- **Sahiplik protokolü:** `docs/agents/ownership.md`. Her brief'e yazma kümesi beyanı girer
  (`You own:` / `Do not touch:`); hub dosyaya (`AppContainer.kt`) yazacak ajan **worktree**'de koşar,
  kilit `tools/locks.sh` (TTL 3 saat) yalnız *girdi*dir — zorlama değil.

## Agent skills

### Issue tracker

Issue'lar ve spec'ler bu repoda `.scratch/<feature-slug>/` altında markdown dosyaları olarak yaşar. Bakınız `docs/agents/issue-tracker.md`.

### Triage labels

Beş kanonik triage rolü; label string'leri rol adlarıyla aynı. Bakınız `docs/agents/triage-labels.md`.

### Domain docs

Single-context: repo kökünde `GLOSSARY.md` ve `docs/adr/`. Bakınız `docs/agents/domain.md`.
