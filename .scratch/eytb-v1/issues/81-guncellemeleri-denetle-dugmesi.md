# 81: "Güncellemeleri denetle" düğmesi (ebeveyn ekranı)

**What to build:** Ebeveyn ekranında (PIN arkasında) **"Güncellemeleri denetle"** düğmesi;
tarayıcıda `https://github.com/AHMETBAYIR/eytb/releases` adresini açar. Uygulamada güncelleme
ağ kodu yok, hiçbir şey otomatik değil (ADR-0014; ticket 11 ile tutarlı).

**Blocked by:** — (0.2.0 ile aynı sürümde; 82'deki kamu deposunun adresine bakar)

**Status:** done (2026-12-16) — tarayıcı tasarımı ADR-0034 ile değişti; "Kural" ve "Kabul" bölümlerinin bir kısmı geçersiz (aşağıya bakınız)

## Kural

- Düğme yalnız ebeveyn modunda görünür; çocuk modunda yok.
- Etiket: **"Güncellemeleri denetle"**.
- Tıklanınca `ACTION_VIEW` ile `https://github.com/AHMETBAYIR/eytb/releases` harici tarayıcıda
  açılır.
- APK indirme, kurulum istemi, arka plan denetimi, zamanlanmış istek, yeni izin yok
  (`REQUEST_INSTALL_PACKAGES` eklenmez).
- Yeni ağ kodu yok; URL sabittir.

## Açık sorular (uygulama detayı ticket'ta)

- Düğmenin ebeveyn ekranındaki yeri (hangi kart/alt bölüm).
- Tarayıcı yoksa / `ActivityNotFound` olursa gösterilecek geri bildirim.

## Kabul

- [ ] Test: URL sabiti tam olarak `https://github.com/AHMETBAYIR/eytb/releases`; `Intent`
      `ACTION_VIEW` + `Uri.parse(...)` üretiyor (saf fonksiyon testi).
- [ ] Test: düğme yalnız PIN/ebeveyn koşulunda görünür; çocuk modunda yok.
- [ ] Test/sınıf taraması: yeni ağ kodu yok; `REQUEST_INSTALL_PACKAGES` manifestte yok; otomatik
      denetim/telemetri yok.
- [ ] Cihaz kanıtı: `tools/ui.sh` ile "Güncellemeleri denetle" etiketi bulunup `tap` edilir;
      tarayıcı `github.com/AHMETBAYIR/eytb/releases` sayfasını açar (ekran görüntüsü).
      `am start` döngüsü yok.

## Comments

- 2026-12-16 — Ürün sahibi kararıyla tarayıcı tasarımı yürürlükten kalktı (**ADR-0034**): düğme
  sabit GitHub Releases API'sini elle denetler; "İndir ve kur" ile APK iner (SHA-256 + imza
  sertifikası doğrulaması), sistem kurulum ekranı açılır (0.11.0). Bu yüzden "Kural" ve "Kabul"
  bölümlerindeki "APK indirme yok / `REQUEST_INSTALL_PACKAGES` eklenmez / yeni ağ kodu yok /
  tarayıcı açılır" maddeleri **geçersizdir**; geçerli kabul `UpdateLogicTest`, `AppUpdatesTest` ve
  ADR-0034'tür. Etiket ("Güncellemeleri denetle") ve "yalnız ebeveyn modunda" kuralı korundu.
  0.12.0: günde bir otomatik denetim + popup (ADR-0034 ek). 0.12.1: kurucu düzeltmesi (ayrı
  `UpdateFileProvider` alt sınıfı + `ClipData`).
