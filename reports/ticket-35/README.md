# Ticket 35 — çevrimdışı sıralama: cihaz kanıtı

Cihaz: `localhost:5555` (Android 16, `dev.eytb` debug, kurulum `install -r`).
Tarih: 2026-12-13 20:47 (cihaz saati). Profil: **Deniz** (`p-444ed469`).
Allowlist: 4 kanal (Baklava, Ezgi Çekmecem, Kurzgesagt, jawed). İndeks: **415 video**.

Komutlar (**2 `am start`**, 1 ekran görüntüsü, sonra `am force-stop`):

```
adb -s localhost:5555 install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s localhost:5555 shell am start -n dev.eytb/.MainActivity          # 1 (stopped → canlı süreç)
adb -s localhost:5555 shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op feed
adb -s localhost:5555 shell cat /storage/emulated/0/Android/data/dev.eytb/files/debug/state.json   # feed.json
adb -s localhost:5555 shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op dump
adb -s localhost:5555 shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG \
    --es op index --es force on                                         # indeks turu (RSS tazelik bütçesini yok sayar)
adb -s localhost:5555 shell am start -n dev.eytb/.MainActivity          # 2 (ekran görüntüsü için)
adb -s localhost:5555 shell screencap -p /sdcard/eytb-35.png
adb -s localhost:5555 shell am force-stop dev.eytb
```

Not: `feed`/`dump` op'ları **ağ okuması yapmıyor** (ticket 35'ten sonra akış yerel
indeksten kuruluyor); ağa çıkan tek komut `index` turu ve o da indeksi **dolduran** arka plan
yolu (`IndexSweeper` → `GatedContentSource`).

## Ne değişti: akış artık **ağa çıkmıyor**

Eskiden feed, kanal başına `latestUploads` ağ okumasıyla kuruluyordu. Şimdi kaynak yerel
indeks (`IndexDao.feedPool` → `channel_id IN (:allowlist)`); sıralama
`data-index/…/feed/OfflineRanker.kt` içinde. Kanıt: yukarıdaki `feed` op'u **hiçbir ağ
isteği yapmadan** dolu bir sıralama döndürdü (`"source":"index"`), ve cihazda ağ
kapalıyken de aynı çıktı alınıyor (sorgu yolu `ContentSource` görmüyor —
`OfflineRankerNoNetworkTest`).

## Ölçümler (`feed.json` → `metrics`)

```json
{"pool":415,"allowed":415,"dropped":0,"fresh":2,"resume":3,"demotedFinished":0,
 "headChannelRun":1,"maxChannelRun":102,
 "firstScreenChannels":["Kurzgesagt","Ezgi Çekmecem"],"liftedChannel":"-"}
```

| Ölçü | Değer | Okunuşu |
|---|---|---|
`pool` / `allowed` | 415 / 415 | İndeksin izinli havuzu = akışın havuzu; **sıfır** allowlist dışı satır (`dropped=0`, çünkü havuz zaten süzülü geliyor) |
`resume` | **3** | Kural 2: 3 yarıda kalan video ana sıradan **çıktı**, şeride gitti (`resumeIds`: `zkfHthE4mA0`, `Tt5whXghFGg`, `jNQXAC9IVRw`) |
`fresh` | 2 | Kural 1: son 30 günde yayınlanmış 2 video; ikisi de sıranın **başında** (i=0, i=2) |
`demotedFinished` | 0 | Kural 4 bu profilde tetiklenmedi: geçmişte **bitirilmiş** satır yok (`watch.finished: []`) |
`headChannelRun` | **1** | Kural 3, görünen pencerede (ilk 24 kart): hiçbir kanal üst üste gelmiyor — tam 1-1 dönüşüm |
`maxChannelRun` | 102 | Tüm listede en uzun seri: **kaçınılmaz kuyruk** (aşağıda) |
`firstScreenChannels` | 2 kanal | İlk 4 kartta iki ayrı kanal |
`liftedChannel` | `-` | Kural 5 öne alma **gerekmedi** (aşağıda) |

## Sıra (ilk 12 kart, `feed.json` → `ranked[]`)

| # | Kanal | Durum | Taze | Video |
|---|---|---|---|---|
0 | Kurzgesagt | yeni | ✅ | `_Jm620Z6wyo` |
1 | Ezgi Çekmecem | yeni | — | `cT_U6t6Mry8` |
2 | Kurzgesagt | yeni | ✅ | `or7HNFrK3Lg` |
3 | Ezgi Çekmecem | yeni | — | `YdLbty4iG30` |
4 | Kurzgesagt | yeni | — | `PXbVn-f_wuM` |
5 | Ezgi Çekmecem | yeni | — | `FYjIxpEazsI` |
6 | Kurzgesagt | yeni | — | `5_Fayfx2NUM` |
7 | Ezgi Çekmecem | yeni | — | `Lv2xxilajpM` |
8 | Kurzgesagt | yeni | — | `fEjvSbI_PT4` |
9 | Ezgi Çekmecem | yeni | — | `GIxk5EjpBic` |
10 | Kurzgesagt | yeni | — | `0NY2gAftzJE` |
11 | Ezgi Çekmecem | yeni | — | `ZwakgX_56DA` |

Ekran görüntüsü (`01-feed.png`) aynı sırayı gösteriyor: şerit ("Tekrar izle", 3 satır),
sonra **Kurzgesagt · 1 hafta önce** (taze, `_Jm620Z6wyo`), sonra Ezgi satırı.

## Kural 3'ün sınırı — 102 neden bir hata değil

İndekste rankable **iki** kanal var: Kurzgesagt 257, Ezgi 157 (jawed'ın tek videosu yarıda
kalan, Baklava'nın hiç videosu yok). Video **silinmediği** için akış 412 kartın tamamını
taşıyor; 156-157 kartlık 1-1 dönüşümden sonra elde yalnız Kurzgesagt'ın kalan ~100 videosu
kalıyor ve o kuyruk ister istemez tek kanaldan oluyor. Kural "tek kanal feed'i
doldurmasın" bu yüzden **görünen pencerede** ölçülüyor: `headChannelRun = 1`.
Kesme yapılsaydı (ör. 120 kart) sayı 2'de kalırdı ama bu **sessiz kesme** olurdu (ticket 29).

## Kural 5 neden "gerekmedi" diyor

Kural: *hiç izlenmemiş izinli kanaldan en az bir video ilk ekranda*. Cihazda:

- **Baklava**: kullanım 0 dk (hiç izlenmemiş) ama **indekste 0 videosu** var
  (`index.rows`: `indexed: 0`, `state: ready`, hata yok) → gösterecek video yok.
- **jawed**: hiç izlenmemiş sayılmaz (4 dk kullanım) ve tek videosu **yarıda kalan**
  (`jNQXAC9IVRw`, `resumeIds` içinde) → kural 2 onu ana sıradan çıkardı.

Yani *hiç izlenmemiş ve sıralanabilir videolu* kanal yok; öne alma yapacak aday yok ve
`liftedChannel: "-"` bunu **doğru** söylüyor. Kuralın kendisi JVM testinde kanıtlı:
`yeni eklenen kanal ilk ekranda gorunur` (8 taze A videosu + 2 eski B videosu, B öne alınır
ve `ranked[0]` olur).

## JVM kanıtı (cihazdan bağımsız)

`./gradlew :data-index:test :index-room:test :app:testDebugUnitTest`

| Test | Neyi kanıtlıyor |
|---|---|
`tek kanal feed'i dolduramaz` | 10 A + 1 B ⇒ B **ilk üçte** (i=1), hiçbir video kaybolmaz |
`uc kanalda hicbir seri ikiyi gecmez` | 3 kanal × 5 ⇒ `maxChannelRun ≤ 2`, ilk üç kart üç ayrı kanal |
`yeni eklenen kanal ilk ekranda gorunur` | kural 5: hiç izlenmemiş kanal `ranked[0]`'a alınır |
`bitirilmis video geri cekilir` | kural 4: en taze ama bitirilmiş video, izlenmemiş eskisinin **arkasında** |
`yarida kalan ana siralamaya girmez` | kural 2: yarıda kalan `ranked`'de yok, `resume`'da var |
`taze video eskisinin onunde`, `tarihi bilinmeyen video sonda kalir` | kural 1 (+ eşit tarihte kararlı sıra) |
`kanal cikarilinca siralamadan da duser` | allowlist'ten çıkan kanal `ranked`/`resume`'dan **ve** sıralamaya etkisinden düşer |
`bos allowlist fail-closed` | boş allowlist ⇒ boş akış (süzgeç "yok" sayılmaz) |
`derlenmis siralayici siniflarinda ag tipi adi gecmez` | **yapısal "ağ yok"**: 6+ sınıfın sabit havuzunda `java/net`, `okhttp`, `ContentSource` yok |
`uretilen havuz sorgusu allowlist ile suzulur` | SQL `WHERE v.channel_id IN (...)`; `LIMIT` **yok** (sessiz kesme yok) |
`yuzde uc ile doksan arasi yarida kalan` vb. | geçmiş → sinyal eşlemesi `:playback` barajlarıyla aynı |

## Hâlâ yanlış gelen

- **Tek kanallı havuz**: veli tek kanal bıraktığında sıralamanın söyleyecek bir şeyi yok —
  akış o kanalın yeniden eskiye listesi olur (kural 3 uygulanamaz, `liftedChannel` adayı yok).
  Beklenen davranış, ama ürün açısından "öneri" hissi vermiyor.
- **Kuyruk tek kanalda** (yukarıdaki 102): çözümü "hedef kart sayısı + 'daha fazla'" (Flow'un
  yaptığı), ki o zaman kural 3 her yerde tutar. Bu ticket'ta bilinçli olarak yapılmadı:
  kesme sessiz olurdu.
- **Kural 4'ün cihaz kanıtı yok**: geçmişte bitirilmiş satır yok ve köprünün "konumu şu
  yap" op'u yok; uydurmak yerine JVM testiyle yetinildi.
