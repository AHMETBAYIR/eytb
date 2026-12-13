# Ticket 21 — Listeler sekmesi (yerel oynatma listeleri)

Tarih: 2026-12-13 · Cihaz: PJZ110 (`localhost:5555`) · APK: `app/build/outputs/apk/debug/app-debug.apk`

## Ne yapıldı

| Katman | Dosya | Ne |
|---|---|---|
Model + kurallar | `:lists` (`Playlist.kt`, `PlaylistRules.kt`, `PlaylistVisibility.kt`, `PlaylistQueuePlan.kt`, `PlaylistStore.kt`) | Saf, Android'siz. Dedupe/sıra/görünürlük/plan. 21 JVM testi |
Kalıcılık | `app/SqlitePlaylistStore.kt` | `eytb_playlists.db`, `foreign_keys=ON`, `ON DELETE CASCADE`, PK `(playlist_id, video_id)` |
Kablolama | `app/AppContainer.kt` | `playlists()/createPlaylist/rename/delete/move/add/remove/movePlaylistItem/playlistsContaining/playlistQueue`; `deleteProfile` 5. depo; `playlistCount` gerçek |
Sekme | `app/PlaylistsTab.kt` | Liste listesi + yeni/adlandır/sil + ↑↓ + erişilebilirlik eylemleri; boş durum "Henüz listen yok" |
Detay | `app/PlaylistDetailRoute.kt` | Kapak + ad + sayaç + "Tümünü oynat"; satır başına ↑ ↓ ✕ |
Ekleme | `app/AddToPlaylistSheet.kt` + feed kartı `trailing` + oynatıcı üst barı | "Listeye ekle", "zaten listede" işareti, aynı sayfada yeni liste |
Kuyruk | `playback/PlaybackQueue.kt` + `Playback.ACTION_PREPARE_QUEUE` + `PlaybackService` + `PlaybackRuntime.lastSkip` | Yalnız kimlik taşır; her öğe `streams()` ile yeniden çözülür |

## Sayısal kanıt (debug köprüsü; tap yok)

```
playlist-create  İzleyeceklerim        -> 05cdf812-8753-473a-a94a-14b0de317fc9
playlist-add     jNQXAC9IVRw (jawed)   -> Added position=0        total=1 visible=1
playlist-add     jNQXAC9IVRw (tekrar)  -> AlreadyPresent          total=1 visible=1   (aynı video iki kez eklenmez)
playlist-add     YOKVIDEO01 (izinsiz)  -> NotAllowed UCxxxx…      total=1 visible=1   (satır yazılmadı)
unallow jawed                          -> total=1 visible=0 hidden=1
allow   jawed                          -> total=1 visible=1 hidden=0                   (silinmedi, gizlendi)
playlist-queue                         -> jNQXAC9IVRw,jNQXAC9IVRx start=0 canStart=true
unallow jawed + playlist-queue         -> ""  start=0 canStart=false                   (Tümünü oynat başlamaz)
```

Kuyruktan oynatma (gerçek akış, kapıdan geçti):

```
EytbPlayback: kaynak hazır: video=jNQXAC9IVRw path=DASH_MERGED itag video=134 ses=140 res=320x240
EytbPlayback: isPlaying=true channel=UC4QobU6STFB0P71PMvOGN5A
```

Bütçe muhasebesi değişmedi: oynatma öncesi `usage=73`, sonrası `usage=75` (2 dk).

## Ekran görüntüleri

| Dosya | Ne gösteriyor |
|---|---|
`01-listeler.png` | Profil seçimi (açılışta 2 profil var) — sekme öncesi durak |
`02-listeler.png` | **Listeler** sekmesi: "İzleyeceklerim · 2 video", ↑ ↓ ⋮, "Yeni liste" |
`03-liste-detay.png` | Liste detayı: 16:9 kapak, ad, "2 video", **Tümünü oynat**, satır başına ↑ ↓ ✕ |
`state-final.json` | Son `dump` çıktısı (playlists bölümü dahil) |

## Açık kalan tek şey

**Canlı "atlandı" şeridi cihazda tetiklenmedi.** Senaryo iki gerçek kanal istiyor (biri
oynarken öteki allowlist'ten çıkarılacak, sıradaki öğe o kanaldan olacak); etkin profilde tek
kanal (`jawed`) var ve `PlaybackEnforcer` oynayan öğenin kanalı çıkınca oynatmayı zaten
durduruyor. Karar tablosu `PlaybackQueueTest`'te (11 test) ve yayın yolu
(`PlaybackRuntime.publishSkip` → oynatıcı şeridi) kodda doğru; cihazda görsel kanıt için
ikinci kanaldan gerçek bir video kimliği gerekiyor.

## Cihaz nezaketi

`am start` 1 kez · ekran görüntüsü 3 · iş sonunda `am force-stop dev.eytb` (doğrulandı:
`ps | grep -c eytb` = 0).
