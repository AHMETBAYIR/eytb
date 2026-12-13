# Oynatıcı çekirdeği — parite denetimi

**İnceleme anındaki anlık görüntü:** `HEAD = 26d4e0d` + **15 dosyalık commit edilmemiş çalışma ağacı**
(2026-12-13 14:19–14:23 arasında başka bir ajan tarafından yazıldı: kalite seçimi + altyazı
yolunun bir kısmı). Bulgulardaki satır numaraları **bu anlık görüntüye** aittir; `HEAD`'e ait
satırlar ayrıca `HEAD:<yol>` diye işaretlendi. Denetim **salt-okunur**: cihaz, adb, derleme yok.

Bizim taraf: `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt`,
`playback/src/main/kotlin/dev/eytb/playback/**`.
Upstream: `references/flow` (Flow), `references/libretube` (LibreTube), `references/newpipe` (NewPipe).

Odak sırası: hazırlama · konum · hız · parça seçimi · yeniden hazırlama · yaşam döngüsü.

---

## 1. Altyazı seçimi, Compose'da saklanan **uzak** `TrackGroup` nesnesine bağlanıyor · KRİTİK

- **biz:** `HEAD:app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt:402-416` — `applyTextOverride`,
  `remember(tracks)`'ten gelen `Tracks.Group`'u (`MediaController`'ın binder'dan aldığı nesne)
  doğrudan `setOverrideForType(TrackSelectionOverride(track.group.mediaTrackGroup, track.trackIndex))`
  içine koyup `player.trackSelectionParameters = …` ile **bindere nesne olarak** gönderiyor;
  `:457` (`subtitlesResolvedFor == mediaId`) yüzünden bu override bir kez yazılıp bir daha
  tazelenmiyor. Çalışma ağacında aynı yer `:434-472` ve KDoc'u ("cihazdaki çökme") mekanizmayı
  zaten adıyla yazıyor — yani kullanıcının gördüğü çökme bu satırın ürünü.
- **upstream:** `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:181-197`
  (`SET_CAPTION_TRACK`) + `references/libretube/app/src/main/java/com/github/libretube/helpers/PlayerHelper.kt:574-588`
  (`getCaptionTracks`) — oturum, parçayı **canlı oynatıcıdan kimlikle** çözer ve yalnız iki *skaler*
  tercih yazar (`setPreferredTextRoleFlags` + `setPreferredTextLanguage`), `TrackGroup` nesnesi
  hiçbir yere taşınmaz. `references/flow/app/src/main/java/io/github/aedev/flow/player/subtitle/SubtitleTracks.kt:127-156`
  aynı işi kendi süreç içi `DefaultTrackSelector`'ında yapar ve grubu **her apply'ta**
  `currentTracks`'ten yeniden bulur (`:143-153`), bulamazsa dil tercihine düşer;
  `references/flow/app/src/main/java/io/github/aedev/flow/player/EnhancedPlayerManager.kt:1229-1233`
  da her `onTracksChanged`'de yeniden uygular.
- **fark:** Override'ı UI'da saklanan bayat grup kopyasıyla **bir kez** kuruyoruz; iki upstream de
  grubu uygulama anında, oynatıcının içinde, canlı `Tracks`'ten türetiyor.
- **öneri:** Seçimi servis içinde kimlikle (dil + `auto/authored`) çözüp yalnız dil/rol bayrağı yaz;
  kopyalanacak aralık `AbstractPlayerService.kt:181-197` + `PlayerHelper.kt:574-588`.

## 2. `prepareQueue` / `advanceQueue` yolunda hazırlama **nesli** korunmuyor · KRİTİK

- **biz:** `playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt:575-598` — `prepareQueue`
  `prepareGeneration`'ı **artırmıyor**; `:609-650` — `playQueueStep`'in `mainHandler.post` bloğu
  gelen çözümlemeyi **nesil kontrolü olmadan** `applyResolution`'a veriyor. Karşılaştırma:
  `:527-529` + `:554-560` — `prepareSingle` aynı korumaya **sahip** ve gerekçesi `:517-525`'te
  cihaz kanıtıyla yazılı ("hazırlık sırasında geri basılınca ses 10 sn sonra arka planda başladı").
  `ACTION_STOP` nesli artırıyor (`:498`, `:722`) ve `queue`'yu **null'lamıyor** (`:496-508`).
- **upstream:** `references/libretube/app/src/main/java/com/github/libretube/services/OnlinePlayerService.kt:131-136`
  — yeni yükleme başlamadan önce **önceki yükleme işi iptal edilir** (`fetchVideoInfoJob?.cancelAndJoin()`),
  yani "eski istek sonradan oynatıcıya dokunamaz" kuralı tek bir yol için değil, **her** yükleme
  yolu için geçerli; `references/flow/app/src/main/java/io/github/aedev/flow/player/EnhancedPlayerManager.kt:2789-2807`
  — Flow boşaltılmış oynatıcıyı yalnız *niyet kaydı* varsa ve `playWhenReady` ile birlikte geri yükler.
- **fark:** Tek videoda kapatılan "çıkıştan sonra hazırlık sonucu yüklenir" deliği kuyruk yolunda
  hâlâ açık; kuyruk ilerlemesi (1.6–1.9 s'lik çözümleme) tam ekran kapanırken uçarsa oynatma
  yeniden başlayabilir.
- **öneri:** `prepareQueue`'da `++prepareGeneration` al ve `playQueueStep`'in main bloğunda (settled
  yazılmadan önce) `generation != prepareGeneration` kontrolü yap — `:554-560`'ın aynısı.

## 3. Yeniden hazırlama her zaman `playWhenReady = true` yazıyor · ORTA

- **biz:** `playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt:386-392` — `applyResolution`
  `setMediaSource(source, startMs)` + `prepare()` + **`playWhenReady = true` (`:391`)**; bu yol
  tek videoda, kuyrukta ve yeni `chooseQuality` yeniden hazırlamasında ortak
  (`app/…/EytbPlayerScreen.kt:585-602`).
- **upstream:** `references/flow/app/src/main/java/io/github/aedev/flow/player/EnhancedPlayerManager.kt:1614`
  (`playWhenReady: Boolean = …` parametresi) ve `references/flow/app/src/main/java/io/github/aedev/flow/player/media/MediaLoader.kt:200-210`
  (`… playWhenReady = playWhenReady`) — çağıranlar mevcut durumu geçiriyor (`:3366`, `:3495`);
  `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:173-180`
  — kalite değişimi oynatmayı hiç kesmiyor (yalnız `trackSelector.updateParameters`).
- **fark:** Duraklatılmış bir videoda kalite değiştirmek (ya da kuyruğun sıradaki öğeye geçmesi)
  kullanıcı istemeden oynatmayı başlatıyor.
- **öneri:** `playWhenReady`'yi istekte taşı (yeni `EXTRA_PLAY_WHEN_READY`) ve `:391`'de ondan yaz;
  kalıp için `MediaLoader.kt:200-210`.

## 4. Oynatma hatası hiçbir yüzeye ulaşmıyor — yalnız log · ORTA

- **biz:** `playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt:827-834` — `onPlayerError`
  `PlaybackErrorClassifier`'ı çağırıp sonucu **yalnız `Log.e`** ile yazıyor; konum yazılmıyor
  (`recordResume` çağrılmıyor), `PlaybackRuntime`'a hiçbir şey yayınlanmıyor. `EytbPlayerScreen`
  hata metnini yalnız `outcome` (hazırlama yanıtı) üzerinden biliyor (`app/…/EytbPlayerScreen.kt:941-999`),
  yani 403/429/ağ kopması **donmuş kare + hiçbir düğme** olarak kalıyor.
- **upstream:** `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:90-93`
  — hatayı ana thread'de kullanıcıya gösterir; `references/newpipe/app/src/main/java/org/schabi/newpipe/player/Player.java:1555-1607`
  — önce `saveStreamProgressState()` (`:1558`), sonra geçici hatalarda (`TIMEOUT`, `IO_*`,
  `UNSPECIFIED`) `setRecovery()` + `reloadPlayQueueManager()`, kalıcı hatalarda
  `fragmentListener.onPlayerError(...)`; `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/player/PlaybackRecoveryController.kt:52-68`
  — ekran hatayı gösterir, `EnhancedPlayerManager` reddedilen akışları kendisi yeniden yükler.
- **fark:** Üç upstream de hatayı (a) konumu koruyarak, (b) kullanıcıya görünür biçimde ele alıyor;
  bizde hata sınıflandırılıp çöpe atılıyor.
- **öneri:** `onPlayerError`'da önce `recordResume()`, sonra `halt`/`publishStop` ile **aynı gövdeyi**
  (`PlaybackOutcome.Unavailable/NetworkUnavailable`) denetleyicilere yayınla; retry semantiği için
  `Player.java:1555-1607`'nin hata kodu tablosunu kopyala.

## 5. Süre bilinmiyorken yapılan arama konumu **0'a** çökertiyor · ORTA

- **biz:** `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt:377-382` —
  `targetMs.coerceIn(0L, durationMs.coerceAtLeast(0L))`; `durationMs` 250 ms'lik yoklamada
  `player.duration.coerceAtLeast(0L)` (`:304-314`) olduğu için hazırlık/tampon sırasında **0**'dır,
  yani `coerceIn(0,0) = 0`. Sonuç: ilk saniyelerde (veya kalite değişimi sonrası tamponda)
  ±10 sn / çift dokunuş videoyu **başa sarar**.
- **upstream:** `references/flow/app/src/main/java/io/github/aedev/flow/player/PlayerSeekPolicy.kt:21-34`
  — süre bilinmiyorsa üst sınır `lengthSeconds`'a, o da yoksa `Long.MAX_VALUE`'ya düşer (asla 0'a
  değil); çağrı yeri `references/flow/app/src/main/java/io/github/aedev/flow/player/EnhancedPlayerManager.kt:2909-2918`.
  `references/libretube/app/src/main/java/com/github/libretube/extensions/SeekBy.kt:8-10` — hiç
  kırpmıyor, `seekTo(currentPosition + timeDiff)` (kırpmayı ExoPlayer yapar).
- **fark:** Bilinmeyen süreyi "son nokta 0" diye yorumluyoruz; iki upstream de bilinmeyen süreyi
  **sınırsız** kabul ediyor.
- **öneri:** `seekTarget`'ın eşdeğerini `:playback`'e saf fonksiyon olarak al (kopya:
  `PlayerSeekPolicy.kt:21-34`), `EytbPlayerScreen:377-382` onu çağırsın; JVM testiyle doğrulanır.

## 6. Son 1.5 saniyede bırakılan video "bitmiş" sayılmıyor — açılır açılmaz bitiyor · ORTA

- **biz:** `playback/src/main/kotlin/dev/eytb/playback/WatchStore.kt:97-100` — `positionOf` yalnız
  `row.isFinished` (`positionMs >= durationMs`, `WatchProgress.kt:54`) ise 0 döner;
  `PlaybackService.kt:352-356` bu değeri doğrudan başlangıç konumu yapıyor. %97'de (bitişten 3 sn
  önce) kapanan video, yeniden açıldığında 3 saniye oynayıp bitiyor.
- **upstream:** `references/flow/app/src/main/java/io/github/aedev/flow/player/PlaybackResumePolicy.kt:6-27`
  — `savedPosition <= 500` → 0; kalan süre `≤ 1500 ms` **veya** konum `≥ %98` → **baştan başlat**;
  süre bilinmiyorsa `> 4 saat` → baştan.
- **fark:** "bitmiş" tanımımız tek eşitlik (`== duration`), Flow'unkinin toleransı var.
- **öneri:** `positionOf`'yi `PlaybackResumePolicy.resolveStartPosition` eşdeğerinden geçir (kopya:
  `PlaybackResumePolicy.kt:5-27`, saf fonksiyon → `:playback` JVM testi).

## 7. Altyazı kimliği yalnız dil; oturum anahtarı iki farklı biçimde yazılıyor · ORTA

- **biz:** `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt:134-162` — `PlayerSessionSubtitles`
  yalnız `languageTag` saklıyor; `:475-489` `chooseSubtitle` → `:487`
  `subtitlesResolvedFor = currentMediaId()` (**kalite eki yok**) ama `:514-521`
  `resolvedKey = mediaId + "#" + quality` ile karşılaştırılıyor → kullanıcı seçiminden sonraki ilk
  `tracks` değişiminde koruma **tutmaz**, efekt yeniden koşar ve seçimi `bestMatch` ile *dile göre*
  yeniden türetir.
- **upstream:** `references/flow/app/src/main/java/io/github/aedev/flow/player/subtitle/SubtitleTracks.kt:79-86`
  (`select` → `Pick.Track(identity)`) ve `:164-168` (`identity` = `trackId|language|isAutoGenerated|isTranslated`);
  `:143-153` kimlikle eşleşmezse dil **+ `isMachineText`** ile eşleştirir.
- **fark:** Aynı dilde iki parça (yazılı `tr` + otomatik `tr`) bizde ayırt edilemiyor: otomatik parçayı
  seçen kullanıcı, ilk yeniden uygulamada sessizce yazılı parçaya dönebilir.
- **öneri:** Oturum belleğinde dil değil **kimlik** sakla (`:gate.SubtitleTrack.id` zaten
  `dil|etiket|auto`) ve iki yerdeki anahtarı tek fonksiyona indir; kalıp `SubtitleTracks.kt:79-86`.

## 8. "Ses Parçası" sayfası ölü: seçim hiçbir yere bağlı değil · KÜÇÜK

- **biz:** `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt:894-908` — `SettingsMenuDialog`
  çağrısında `onAudioTrackSelected` **geçilmiyor**, varsayılan `{}` kalıyor
  (`app/…/settings/PlayerSettingsSheet.kt:50`), oysa sayfa satırları `onTrackSelected(index)`
  çağırıyor (`app/…/settings/PlayerSettingsPages.kt:97-113`). Bugün gizli: giriş satırı yalnız
  `availableAudioTracks.size > 1` iken görünüyor (`PlayerSettingsMainPage.kt:94`).
- **upstream:** `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/player/dialogs/PlayerSettingsSheetHost.kt:99-113`
  — `EnhancedPlayerManager.switchAudioTrack(index)` + "altyazı sesi takip etsin" kuralı.
- **fark:** Bizde düğme çalışır görünüp hiçbir şey yapmaz; Flow seçimi oynatıcıya ve altyazıya bağlar.
- **öneri:** `TrackSelectionOverride`+`setPreferredAudioLanguage/RoleFlags` ile bağla
  (`MediaController` üzerinden), kalıp `PlayerSettingsSheetHost.kt:99-113`.

## 9. "Tekrar dene" seçili kaliteyi ve o anki konumu düşürüyor · KÜÇÜK

- **biz:** `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt:227-244` — `attempt++` sonrası
  `Playback.prepare(controller, videoId, startPositionMs = START_FROM_RESUME, onOutcome = …)`:
  `option` **yok** (kullanıcının seçtiği kalite unutulur) ve konum "bellekteki devam işareti"nden
  gelir (`PlaybackService.kt:352-356`), yani 10 sn'ye kadar geriye sıçrar.
- **upstream:** `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/player/PlaybackRecoveryController.kt:43-48`
  — `retryInPlace()` oynatıcının **elindeki** medyayı kaydedilmiş konumdan yeniden yükler;
  `references/flow/app/src/main/java/io/github/aedev/flow/player/EnhancedPlayerManager.kt:3658-3666`
  (`qualitySwitchPositionMs`) + `references/flow/app/src/main/java/io/github/aedev/flow/player/recovery/ClearedMediaRecoveryState.kt:45-54`
  — konum kaynağı: oynatıcı dolu ise **canlı `currentPosition`**, boşsa anlık görüntü.
- **fark:** Retry, kullanıcının o anki durumunu (kalite + konum) taşımıyor.
- **öneri:** Retry'da `option = PlaybackRuntime.qualityOf(mediaId)?.selectedOption` ve
  `startPositionMs = QualitySwitch.startPositionMs(positionMs)` geçir.

---

## Meşru sapmalar (bulgu değil)

- **Oynatıcı serviste, UI yalnız `MediaController` görür** (ADR-0001): Flow/LibreTube/NewPipe
  oynatıcıyı UI sürecinde (veya servis-in-process) doğrudan tutar ve `DefaultTrackSelector`'a
  erişir (`SubtitleTracks.refresh`, `trackSelector.updateParameters`). Bizde bu erişim yok, parça
  seçimi `TrackSelectionParameters` üzerinden yapılmak zorunda. **Bunun sonucu olan kırılganlık**
  bulgu #1'de raporlandı; mimarinin kendisi sapma.
- **Oynatıcı ekranından çıkınca oynatma durur** (ürün kararı; `Playback.Connection.stopAndRelease`,
  `PlaybackService.onStartCommand`, `:720-731`). Üç upstream de arka planda/PiP'te devam eder;
  bizim `onUpdateNotification` erken dönüşü (`:741-745`) bu kararın bedeli.
- **Kalite = yeniden hazırlama**: extractor tek `Representation` üretiyor (ADR-0002), Flow ise çok
  temsilli ladder'ı `TrackSelectionParameters` ile değiştirir. Yeni `QualitySwitch` bu yüzden doğru.
- **Altyazı kaynakları `SingleSampleMediaSource` + `MergingMediaSource`**, hata = akış sonu
  (`playback/.../SubtitleSources.kt:95-131`): Flow'un `MediaLoader.kt:468-545` deseninin aynısı;
  platform köprüsü/yerel dosya/`tlang` dalları ADR-0005 gereği çıkarılmış.
- **Bütçe kapısının oynatma sırasında uygulanması** (`halt`, `PlaybackEnforcer`) bizim ürün
  özelliğimiz; upstream'de karşılığı yok.

---

## Kopyalanabilir kod blokları

| Upstream aralık | Ne veriyor | Nereye |
|---|---|---|
| `references/libretube/.../services/AbstractPlayerService.kt:181-197` + `helpers/PlayerHelper.kt:574-588` | Altyazı seçiminin **oturum içinde**, canlı `Tracks`'ten kimlikle çözülüp yalnız skaler tercih yazılması | bulgu #1 — `PlaybackService.SessionCallback`'a `ACTION_SET_SUBTITLE` komutu olarak |
| `references/flow/.../player/PlayerSeekPolicy.kt:21-34` | Saf `seekTarget(requested, duration, isLive, lengthSeconds)`: bilinmeyen sürede **sınırsız** üst sınır | bulgu #5 — `:playback`'e saf fonksiyon + JVM testi |
| `references/flow/.../player/PlaybackResumePolicy.kt:5-27` | Devam konumu kuralı: `≤500 ms` → 0, son `1.5 s`/`%98` → baştan | bulgu #6 — `WatchStore.positionOf` önüne |
| `references/newpipe/.../player/Player.java:1555-1607` | Hata kodu → eylem tablosu (konumu yaz, geçici hatada yeniden yükle, kalıcıda kullanıcıya göster) | bulgu #4 — `onPlayerError` yerine |
| `references/flow/.../player/subtitle/SubtitleTracks.kt:120-156` | `refresh` + `apply` ikilisi: metin izini kapat→aç, grubu her seferinde yeniden eşle | bulgu #1/#7 — oturum belleğinin yerine |

## Kapsam — neye bakmadım / doğrulayamadığım

- **Çökmenin stack trace'i yok.** Salt-okunur denetim, cihaz/adb yasak; `logcat` kanıtı
  toplayamadım. Bulgu #1'in mekanizması (a) çalışma ağacındaki düzeltme KDoc'unun "cihazdaki
  çökme" ifadesiyle, (b) iki upstream'in aynı işi nesne taşımadan yapmasıyla iki taraflı
  belgelendi; ama hangi istisnanın (`IllegalArgumentException` / `IndexOutOfBoundsException`)
  fırladığı **doğrulanamadı** — Media3 1.11.1 bytecode'unda `TrackGroup(String, Format...)`
  `formats.length > 0` için `IllegalArgumentException` atıyor, `TrackSelectionOverride(group, i)`
  `IndexOutOfBoundsException` atıyor; ikisi de aday, hangisinin tetiklendiği cihazda ölçülmeli.
- **Bütçe/süpervizör yolu** (`SessionAccountant`, `PlaybackEnforcer`, `UsageMeter`, `BudgetJournal`)
  bu alanın dışında bırakıldı: ayrı bir denetim (bütçe) konusu.
- **İndirme yolu** (`download/`), `TrackSelector`/kalite seçimi ve `:data-extractor` DASH üretimi
  yalnız çağrı sözleşmesi düzeyinde okundu (bulgu #3 ve #9'un girdisi), ayrıntılı denetlenmedi.
- **`:gate`/`:policy`** karar mantığı denetlenmedi (ADR-0001 kapsamı, başka alan).
- **Hız** yolunda (odak maddesi) upstream'le anlamlı bir sapma bulamadım: `PlaybackSpeedPolicy.decide`,
  `PlaybackSpeedContext` ve oturum belleği Flow'un aynısı; Flow'un `beginSpeedBoost`
  (`EnhancedPlayerManager.kt:3419-3424`) yalnız sabit kare hızı oylaması için, bizde karşılığı yok —
  bulgu saymadım (cihazda ölçülmemiş kazanç).
