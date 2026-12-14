# 25: Reklamsızlığı test altına al — yapısal, tesadüf değil

**What to build:** Reklam yokluğu bugün bir **mimari sonuç**: YouTube reklamı oynatıcıya enjekte eder,
biz YouTube'un oynatıcısını kullanmıyoruz; extractor ham akışları veriyor, MPD'yi biz üretiyoruz.
Ama "bugün öyle" bir garanti değil. Bu ticket onu **kontrol edilebilir** hâle getirir: bir gün
akışlara reklam karışırsa ya da kopyaladığımız bir dosya yeni bir URL kaynağı eklerse, test kırmızı olur.

**Blocked by:** 03 (kapı), 09 (indirme hattı — aynı MPD orada da kullanılıyor)

**Status:** done (indirme bağlantısı hariç — aşağıdaki uygulama notuna bakınız)

- [x] `:data-extractor` birim testi: üretilen MPD'de **tam olarak** seçilen representation'lar var —
      reklam/izleme URL'i, `BaseURL` fazlalığı, ikinci bir `Period` yok
- [x] Üretilen MPD'deki tüm mutlak URL'lerin host'u **`*.googlevideo.com`**; başka host varsa test patlar
      (izinli host listesi tek yerde sabit, genişletmek bilinçli bir karar olsun)
- [x] `:canary` iddiası: seçilen ses/video akışlarının süresi video süresiyle **uyuşur** (reklam
      eklenmiş bir akışta süre uzar — sessiz reklam tespiti)
- [ ] İndirilen dosyada da aynı iddia: muxlanmış MP4'ün süresi kaynak akışın süresiyle uyuşur
      → **yardımcı + test hazır** (`StreamDurationsTest`, indirme senaryosu dahil), `:download`'a
      **bağlanmadı**: ADR-0010 refactorü o modülde sürüyor. Çağrı noktası `DownloadPipeline`;
      bağlanınca aynı tolerans/karar geçerli olacak (aşağıya bakınız).
- [x] `AGENTS.md`'deki "Reklam yok — yapısal" invariantına atıf; kırılırsa ne yapılacağı yazılı
- [ ] **Kapsam dışı, bilinçli:** video *içindeki* sponsor bölümleri (SponsorBlock) — bu reklam değil,
      üçüncü taraf servise hash göndermeyi gerektirir; ADR-0005 filtresinde "dış servis" olarak
      kopyalanmadı. İstenirse ayrı ticket + ayrı karar (gizlilik bedeli var).

## Uygulama notu (2026-12-14)

**Denetim iki kaynaktan, tek yerden:**

- `:data-extractor/DashManifestAudit` — MPD metnini alır, bulgu listesi döndürür:
  tek `Period`, tek `AdaptationSet`, tek `Representation`, tek `BaseURL`, `xlink:href` yok,
  ve **her mutlak adres** izinli host'ta. İzinli liste tek yerde: `ALLOWED_HOSTS =
  listOf("googlevideo.com")` (`googlevideo.com` ve alt alanları; `googlevideo.com.evil.example`
  alt alan **değildir**). Genişletmek bilinçli karar: `izinli host listesi tek yerde ve dar`
  testi değeri kilitliyor, büyütmek o testi de güncellemeyi zorunlu kılıyor.
- `:gate/StreamDurations` — **süre iddiası** (sessiz reklam detektörü): referans = videonun
  süresi, karşılaştırılan = seçilen akışın/indirilen izin süresi. Tolerans 2 s
  (`durationSeconds` tam saniyeye kırpılıyor); toleransı büyütmek reklamı **saklar**, bu
  yüzden ayrıca test ediliyor (`acik tolerans vermek reklami saklar`).

**Neden üretimde fırlatmıyoruz:** YouTube bir gün yeni bir host'a geçerse kullanıcının
oynatmasını düşürmek değil, **release'i durdurmak** istiyoruz. Denetim canary + birim testinde.

**Sıfır-ağ kanıtı:** `DashManifestAuditTest` gerçek üreticiyi (`YoutubeProgressiveDashManifestCreator`,
ağa çıkmıyor) gerçek itag'larla (137/140) çalıştırıp çıkan MPD'yi denetliyor, sonra o MPD'yi
kasıtlı bozup (ikinci `Period`, ikinci `Representation`, ikinci `BaseURL`, `xlink:href`,
yabancı host, `googlevideo.com.evil.example`) denetimin **her** bozulmayı yakaladığını gösteriyor.
`manifestin bildirdigi sure akisin suresine esit` testi, canary'deki süre iddiasının
`mediaPresentationDuration` okuyucusunu da kilitliyor — okuyucu bozulsa canary'de iddia
sessizce `unknown` olurdu.

**Canary (2026-12-14, gerçek YouTube, 19 istek, ~2 s):**

```
noAds=ok duration=19000ms audio=19063ms/match video=18933ms/match
audioMpd=19063ms/match videoMpd=18933ms/match
audioMpdAudit.periods=1 reps=1 baseUrls=1 hosts=rr2---sn-…googlevideo.com MpdDurationMs=19063
videoMpdAudit.periods=1 reps=1 baseUrls=1 hosts=rr2---sn-…googlevideo.com MpdDurationMs=18933
unknowns=none      RESULT: PASS
```

**Kırmızı olursa ne olur:** `RESULT: FAIL` → süreç sıfır olmayan kodla çıkar → release durur
(AGENTS.md). Kırılan iddianın adı hata mesajında yazıyor.

**Kapsanmayan (bilinçli):** indirme hattına **bağlama** yapılmadı — `:download` o sırada
ADR-0010 (iz demeti, mux yok) refactorü altındaydı ve `TransformerTrackMuxer` silindi.
`StreamDurations` `:gate`'te duruyor ve `:download` zaten `:gate`'e bağımlı, yani bağlamak tek
satır: ölçülen iz süresi ile `StreamTrack.durationMs`'i `StreamDurations.requireMatch(...)`'e
vermek. Reed-Solomon yok, ağ yok — saf karşılaştırma.
