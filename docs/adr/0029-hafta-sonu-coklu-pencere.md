# Hafta içi / hafta sonu ve çoklu program penceresi (politika + depo)

## Bağlam

`Schedule` (politika) zaten `Map<DayOfWeek, List<Window>>` tutuyor — her gün çoklu pencere ve
güne göre farklı pencere destekli. Ancak `Profile` yalnız tek `window: Window?` taşıyor,
`schedule` onu `Schedule.everyDay` ile her güne kopyalıyordu; hafta sonu farklı saat ve çoklu
pencere (ör. sabah + akşam) yazılamıyordu.

## Karar

- `Schedule.weekly(weekday, weekend)`: Pzt–Cum `weekday`, Cmt–Paz `weekend`; boş grup o gün
  grubuna hiç pencere vermez (fail-closed).
- `Profile`: `weekdayWindows` / `weekendWindows` (varsayılan boş → eski tek `window` davranışı
  korunur; `weekendWindows` boşsa hafta içiyle aynı). `schedule` getter'ı bunlardan
  `Schedule.weekly` kurar.
- `ParentStore`: `windows_weekday` / `windows_weekend` anahtarları `HH:MM-HH:MM,HH:MM-HH:MM`
  kodlamasıyla (`WindowCodec`; bozuk parça atlanır, tümü bozuksa boş = pencere yok). Son
  yazılan kazanır: `saveWindow` (tek pencere) çoklu anahtarları **siler**; `saveWindows`
  ilk hafta içi pencereyi eski `window_start/window_end` anahtarlarına da yazar.
- Köprü: `op window --es weekday "07:00-09:00,16:00-21:00" [--es weekend "09:00-20:00"]`.
  (Profilin ikinci çocuğu gibi çoklu profil senaryolarında da profil başına anahtarlanır.)

## Test / ölçüm

- `ScheduleTest` +1: Pzt 08:30 açık / 12:00 kapalı / 17:00 açık; Cmt 12:00 açık / 23:00
  kapalı; iki pencereli gün `windowsOn` 2, boş hafta sonu grubunda Cmt kapalı.
- `WindowCodecTest` 2: encode/decode turu; bozuk parçalar atlanır, tümü bozuksa boş.
- Cihaz (debug): `op window --es weekday "07:00-09:00,16:00-21:00" --es weekend "09:00-20:00"`
  → `windows weekday=… weekend=… ok=true` dump'ı; ardından tek pencere `start 700 end 2200`
  ile eski moda dönüldü.

## Sınır

Ebeveyn ekranında hafta sonu/çoklu pencere **düzenleme alanları henüz yok**; değer şu an
köprü/`ParentStore.saveWindows` üzerinden yazılıyor. Tek pencere arayüzü aynen çalışır.
