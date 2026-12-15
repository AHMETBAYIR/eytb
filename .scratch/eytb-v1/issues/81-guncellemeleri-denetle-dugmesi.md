# 81: "Güncellemeleri denetle" düğmesi (ebeveyn ekranı)

**What to build:** Ebeveyn ekranında (PIN arkasında) **"Güncellemeleri denetle"** düğmesi;
tarayıcıda `https://github.com/AHMETBAYIR/eytb/releases` adresini açar. Uygulamada güncelleme
ağ kodu yok, hiçbir şey otomatik değil (ADR-0014; ticket 11 ile tutarlı).

**Blocked by:** — (0.2.0 ile aynı sürümde; 82'deki kamu deposunun adresine bakar)

**Status:** backlog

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
