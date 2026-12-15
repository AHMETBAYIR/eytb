# Bugünlük ek süre (bonus) — bütçeye gün anahtarlı ekleme

## Bağlam

Ebeveyn çocuğa "bugün biraz daha" vermek istediğinde günlük süreyi kalıcı olarak artırmak
zorundaydı (yarını da etkilerdi). İstenen: yalnız **bugün** geçerli, yarın kendiliğinden
düşen ek süre.

## Karar

- `Profile.withBonus(minutes)` (`:policy`, saf): bütçe yapılandırılmışsa `budget + minutes`;
  bütçe yoksa **etkisiz** (fail-closed: ek süre bütçesiz profili açmaz); sıfır ek süre yeni
  nesne üretmez. `Minutes` negatife izin vermez.
- `ParentStore`: `bonus_day_<yyyy-MM-dd>` anahtarı (profil başına) → o gün verilen toplam ek
  dakika (`bonus()` / `grantBonus()`), **politika yereldeki tarih** ile (güvenilir saat
  `clock.policyLocalAt(now()).toLocalDate()`).
- `AppContainer.engineFor(profile)`: bugünün bonusu varsa `profile.withBonus(bonus)` ile
  etkin profil kurulur → `PolicyEngine` tüm kararları (oynatma, kapı, süpervizör) ek süreyle
  verir. `grantBonus(1..240)` kaydeder ve `supervisor.poke()` ile süpervizörü uyandırır
  (bütçe bitmişken ek süre verilince oynatma yeniden değerlendirilir).
- Köprü: `op bonus --es value <dk>` (`ok=true|false`).
- Ebeveyn ekranı: "Günlük süre" kartında **Bugün +15 dk** / **Bugün +30 dk** düğmeleri ve
  durum satırı.

## Test

- `BonusProfileTest` 3: bütçeye ekleme + özgün profil değişmez; bütçesiz profilde etkisiz;
  sıfır ek süre etkisiz. `:policy:test` yeşil, `:app:assembleDebug` yeşil.

## Sınır

Ek süre kalıcı bir bütçe artışı **değildir**; gün anahtarı politika yerelidir, ertesi gün
motor yalnız normal bütçeyi görür. Ek süre gün içinde birden çok kez verilebilir (toplanır).
Ebeveyn ekranında toplam ek sürenin gösterimi bir sonraki turda (durum satırı yalnız son
işlemi söyler).
