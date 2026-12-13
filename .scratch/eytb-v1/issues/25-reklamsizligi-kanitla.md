# 25: Reklamsızlığı test altına al — yapısal, tesadüf değil

**What to build:** Reklam yokluğu bugün bir **mimari sonuç**: YouTube reklamı oynatıcıya enjekte eder,
biz YouTube'un oynatıcısını kullanmıyoruz; extractor ham akışları veriyor, MPD'yi biz üretiyoruz.
Ama "bugün öyle" bir garanti değil. Bu ticket onu **kontrol edilebilir** hâle getirir: bir gün
akışlara reklam karışırsa ya da kopyaladığımız bir dosya yeni bir URL kaynağı eklerse, test kırmızı olur.

**Blocked by:** 03 (kapı), 09 (indirme hattı — aynı MPD orada da kullanılıyor)

**Status:** ready-for-agent

- [ ] `:data-extractor` birim testi: üretilen MPD'de **tam olarak** seçilen representation'lar var —
      reklam/izleme URL'i, `BaseURL` fazlalığı, ikinci bir `Period` yok
- [ ] Üretilen MPD'deki tüm mutlak URL'lerin host'u **`*.googlevideo.com`**; başka host varsa test patlar
      (izinli host listesi tek yerde sabit, genişletmek bilinçli bir karar olsun)
- [ ] `:canary` iddiası: seçilen ses/video akışlarının süresi video süresiyle **uyuşur** (reklam
      eklenmiş bir akışta süre uzar — sessiz reklam tespiti)
- [ ] İndirilen dosyada da aynı iddia: muxlanmış MP4'ün süresi kaynak akışın süresiyle uyuşur
- [ ] `AGENTS.md`'deki "Reklam yok — yapısal" invariantına atıf; kırılırsa ne yapılacağı yazılı
- [ ] **Kapsam dışı, bilinçli:** video *içindeki* sponsor bölümleri (SponsorBlock) — bu reklam değil,
      üçüncü taraf servise hash göndermeyi gerektirir; ADR-0005 filtresinde "dış servis" olarak
      kopyalanmadı. İstenirse ayrı ticket + ayrı karar (gizlilik bedeli var).
