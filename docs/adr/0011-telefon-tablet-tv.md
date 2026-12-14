# Telefon · tablet · TV — üç biçim desteklenir

`spec.md` ve eski araştırma notu Android TV'yi **kapsam dışı** sayıyordu. Ürün sahibi kararı:
eytb **telefon, tablet ve Android TV**'de çalışır. Bu ADR o iki satırı geçersiz kılar.

## Karar

- **Telefon** (bugünkü ana hedef) değişmez.
- **Tablet / katlanabilir / çoklu pencere**: genişlik sınıfına göre ray (≥600 dp), çift panel
  (Kanallar ≥900 dp, Listeler ≥840 dp) ve okuma ölçüsü (içerik ≤720 dp).
- **Android TV**: üçüncü bir chrome varyantı (**çekmece**), Flow'un D-pad odak katmanı,
  kumandayla girilebilen PIN/bütçe/pencere akışı. Ayrıntı ve gerekçeler:
  `docs/research/adaptive-tv.md`.

## Neden

Kod tarafında zaten iki hazırlık var: genişliğe bakan gezinme (ticket 38) ve genişliğe bakan
ızgara (ticket 34). Yani tablet "sıfırdan iş" değil, **iki eşiğin tutarlı hâle getirilmesi**
(ve ölçülen bir hata: 600 dp'de ray açılıp ızgarayı tek sütuna düşürüyor — ticket 54).

## Kopya (ADR-0005)

| Kaynak | Lisans | Ne | Satır |
|---|---|---|---|
Flow `FlowDpadFocus`/`DpadReadThrough`/`SettingsDpadFocus` | GPL-3.0 | D-pad odak katmanı | **337** |
SmartTube | GPL-3.0 | **kod kopyalanmaz** (Java + Leanback/View); yalnız desen (sol çekmece, satır tabanlı giriş) | 0 |
`androidx.tv:tv-material` | Apache-2.0 | hazır TV bileşenleri (Card/Surface/Çekmece) — sürüm **1.0.1** (1.1.0 Compose 1.10.3 ister) | kütüphane |

`TvLazyRow` **yoktur** (`tv-foundation:1.0.0`); satırlar `LazyRow` + `focusGroup` ile kurulur.

## Reddedilenler

- **`androidx.window` eklemek**: `material3-adaptive` zaten BOM'da; `window` ayrı **alpha** hattı
  (`1.6.0-alpha05`). Bir eşik için alpha bağımlılık alınmaz.
- **Katlanabilir menteşe (`FoldingFeature`)**: bu ürünün akışları (tek liste + tek oynatıcı) için
  kazanç yok. Yeniden bakma koşulu: çift panel gerçekten kullanılmaya başlarsa.

## Consequences

- Manifest'e `leanback` launcher + `uses-feature leanback/touchscreen required="false"` girer;
  **APK telefona kurulmaya devam eder** (kanıt: `aapt2 dump badging` + kurulum testi).
- TV'de oynatıcının **dokunma/sürükleme katmanı eklenmez** (anlamsız, odağı çalar).
- Ebeveyn ekranı TV'de **metin klavyesi açmaz**: bütçe stepper, pencere seçici, kanal için içe
  aktarma. Kumandayla girilemeyen bir ayar, kilitli bir kapıdır.

## Doğrulama durumu (2026-12-14) — TV **şu an denenemiyor**

Ürün sahibi kararı: *"şu anlık TV testi yok."* Ölçülen durum:

```
bağlı cihaz : tek fiziksel telefon (PJZ110/BKQ — Android 16, arm64)
TV imajı    : yok (SDK'da yalnız android-googletv-license dosyası)
emulator    : yok (binary yok, AVD yok)
ABI         : arm64-v8a + armeabi-v7a  → x86/x86_64 TV imajı bu APK'yı ÇALIŞTIRAMAZ
```

**Sonuç:** TV kodu yazılabilir ve incelenebilir; ama **"TV'de çalışıyor" iddiası**, gerçek bir
TV/box cihazında denenene kadar **hiçbir yerde yazılmaz** (README, release notes, ticket
kapanışı). Bu, projenin genel kuralının doğrudan uygulamasıdır: kanıt yoksa "tamam" denmez.

TV maddeleri bu yüzden **v1 çubuğuna blok değil**, ayrı bir kilometre taşıdır.
