# Uygulama içi kurulum sihirbazı — canlı kontrol listesi

## Bağlam

`docs/kurulum.md` §2–§4 ilk kurulumu anlatır: PIN → kanal ekle → günlük süre → izleme saati.
Uygulama içinde ebeveynin hangi adımın eksik olduğunu tek bakışta göreceği bir yönlendirme yoktu.

## Karar

- `SetupChecklist.kt` (saf, JVM testli): `setupSteps(channelCount, budgetMinutes,
  windowConfigured)` dört adımı **gerçek ayarlardan** türetir — PIN adımı bu ekran PIN
  arkasında açıldığı için her zaman ✓; kanal adımı `channelCount > 0`; süre adımı
  `budget != null`; pencere adımı tek pencere ya da çoklu/hafta sonu metni dolu.
  Yardımcılar: `setupDoneCount`, `setupComplete`, `setupProgressLabel` ("Kurulum 1/4").
- `ParentScreen` en üstte "Kurulum sihirbazı" kartı: ilerleme satırı + eksik adımlar
  `○` işaretiyle ve hangi karta gidileceği ipucuyla yazılır; tamamlanınca kart tek satıra
  iner ("4/4 — kurulum tamam"). Uydurma ilerleme/örnek sayı yok.

## Test

`SetupChecklistTest` 3: boş profil → 1/4 (yalnız PIN ✓, eksikler `Kanal ekle`, `Günlük süre`,
`İzleme saati` ve ipuçları doğru kartı söyler); kanal+süre+pencere → 4/4 tamam;
kısmi kurulumda tek eksik "Günlük süre". `:app:assembleDebug` yeşil.
