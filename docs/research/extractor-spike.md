# Extractor spike — headless JVM canary mümkün mü?

**Tarih:** 2026-12-12 · **Yöntem:** çalıştırılmış kod, tahmin yok. Spike dizini: `$TMPDIR/eytb-spike` (repo dışında).
**Karar verdiği şey:** ADR-0002'nin "extractor'ı sürümlenmiş bağımlılık olarak al" kararının canary ayağı, ve PO token'ın v1'de gerekip gerekmediği.

## Sonuç

**Evet — headless JVM canary, en güçlü iddia için çalışıyor: oynatılabilir stream URL'i.** Sadece metadata değil. Düz OpenJDK 21, 8 saf-Java jar, **Android yok, WebView yok, emülatör yok**. 3/3 video, istek başına 6 HTTP çağrısı, ~1.9 s.

```
TITLE          = Me at the zoo        UPLOADER = jawed     DURATION_S = 19
MUXED_STREAMS  = 0     VIDEO_ONLY = 5     AUDIO_STREAMS = 5
URL_HAS_POT    = false  VIDEO_URL_POT = false
MEDIA_HTTP     = 206   MEDIA_TYPE = audio/mp4   MEDIA_BYTES = 2048
VIDEO_HTTP     = 206 video/mp4 2048b res=240p
RESULT         = PASS playable stream URL served by googlevideo
```

Negatif kontrol: `aaaaaaaaaaa` → `ContentNotAvailableException: "This video is unavailable"`. Yani assertion'ın sinyali var; her girdiye "PASS" demiyor.

## Bağımlılıklar (tam liste)

`com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` (JitPack) — tek jar, `timeago-parser` içine gömülü.

Çalışma zamanı: `jsoup 1.24.1`, `protobuf-javalite 4.36.2`, `com.github.TeamNewPipe:nanojson` (commit), `rhino 1.8.1` + `rhino-engine 1.8.1`, `jsr305 3.0.2`, **`kotlin-stdlib`** — jar Kotlin ile derlenmiş ama **POM bunu bildirmiyor**; classpath'te yoksa `ClassNotFoundException: kotlin.Unit`.

## Beş tuzak — hepsi bu spike'ta ısırdı

1. **Etiketi kullan, commit'i değil.** `…:f2db882f8b` 200 dönüyor ama **bozuk**: `NoClassDefFoundError: timeago/PatternsManager`, ve `NewPipeExtractor/timeago-parser:f2db882f8b` 404. Çok modüllü JitPack commit derlemeleri sessizce eksik kalıyor; tag'ler çalışıyor. Classpath'te bozuk jar varsa hata `NoSuchMethodError: PatternsHolder.getSpecialCases()` olarak yüzeye çıkıyor — kafa karıştırıcı, çünkü asıl sebep yanlış jar.
2. **`getVideoStreams()` 0 döner.** `VISIONOS` istemcisi DASH-only olduğu için muxed akış yok. "Progressive stream var" iddiası **yanlış alarm** verir; `getVideoOnlyStreams()` + `getAudioStreams()` assert edilmeli.
3. **PO token gerekmiyor** (bu sürümde, bu istemciyle). Hiçbir URL'de `pot=` yok; parametreler `sig/lsig/cpn/expire…`. `YoutubeStreamExtractor.setPoTokenProvider()` belgelenmiş bir **no-op** ("SABR desteği eklenene kadar poToken destekleyen istemci kullanmıyor").
4. **Rhino yük taşımıyor** — onsuz da PASS aldı. `n`-sig yolu için tutuluyor; ileride gerekebilir.
5. ARM'e özgü hiçbir şey yok: jar'larda `.so`/`.dll` yok. Masaüstü CI ile bu cihaz aynı davranıyor.

## Canary

```java
NewPipe.init(dl);                                  // dl: ~30 satırlık java.net.http Downloader
var si = StreamInfo.getInfo("https://www.youtube.com/watch?v=jNQXAC9IVRw");
assert si.getName().equals("Me at the zoo") && si.getDuration() == 19;
assert !si.getAudioStreams().isEmpty() && !si.getVideoOnlyStreams().isEmpty(); // getVideoStreams() DEĞİL
String u = si.getAudioStreams().get(0).getContent();
assert !u.contains("pot=");
var r = probe(u, "Range: bytes=0-2047");           // googlevideo
assert r.status() == 206 && r.body().length == 2048;   // yalnızca PASS'te exit 0
```

**Konu videosu:** `jNQXAC9IVRw` — "Me at the zoo", YouTube'un ilk yüklemesi (2005), 19 s, müzik hakkı yok. Silinmesi/privatlanması neredeyse imkânsız. Haftalık ikinci kontrol: `aqz-KE-bpKQ` (Blender, CC-BY, DASH 2160p60 egzersiz eder).

## CI şekli

Headless kal — `ubuntu-latest`, Temurin 21, jar'lar Gradle ile (`maven { url = "https://jitpack.io" }` + `implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")`), günlük cron, sıfır olmayan exit / `ContentNotAvailable` / 2xx-dışı medya yanıtında kırmızı.

Ek alarm: extractor yükseltmesinden sonra `setPoTokenProvider` seam'inin **hâlâ no-op** olduğunu doğrula — bir gün gerçekten gerekli olursa, canary'nin sessizce yanlış şeyi test etmesindense kırmızı olması iyidir.

## Plana etkisi

- Spec'in "PO token için WebView/BotGuard" maddesi **yanlış**; düzeltildi. v1'de WebView bağımlılığı **yok**.
- `references/newpipe`'taki `PoTokenProviderImpl.kt` ve `references/libretube`'taki `PoTokenWebView.kt` bu extractor sürümü için **ölü ağırlık** — kopyalanmamalı.
- Canary bir emülatör gerektirmiyor: `.scratch` ticket 01'in "CI'da günlük canary" maddesi headless koşabilir.
