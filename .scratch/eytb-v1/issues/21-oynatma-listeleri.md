# 21: Listeler sekmesi — yerel oynatma listeleri

**What to build:** Üst düzey **Listeler** sekmesi. Kullanıcı kendi oynatma listelerini kurar: "İzleyeceklerim", "Favoriler", ya da kendi adını verdiği listeler. Bir video oynatıcıdan veya feed'den listeye eklenir. Liste **tamamen cihazda**; YouTube hesabı yok, senkron yok.

**Blocked by:** 23 (profil — veri modeli), 03 (kapı), 07 (oynatıcı)

**Ön çalışma:** `docs/briefs/21.md` — uygulamadan önce oku (dosya haritası, kopyalanacak
kaynak satırlarıyla, riskler, açık sorular).

**Status:** done

**Yapıldı:** Sekme dolu (`app/PlaylistsTab.kt`): liste oluştur/adlandır/sil, yukarı-aşağı sıralama
(erişilebilirlik eylemiyle), öğe sıralama ve öğe silme. Detay (`app/PlaylistDetailRoute.kt`):
16:9 kapak + ad + sayaç + "Tümünü oynat", satır başına ↑/↓/✕. Veri `:lists` modülünde (saf,
JVM testli: dedupe/sıra/görünürlük/kuyruk planı, 21 test) + `app/SqlitePlaylistStore.kt`
(ayrı dosya `eytb_playlists.db`, `PRAGMA foreign_keys=ON`, `ON DELETE CASCADE`,
`PRIMARY KEY (playlist_id, video_id)` = yapısal dedupe, profil başına `profile_id`).
Ekleme yüzeyi hem feed kartında hem oynatıcı üst barında (`AddToPlaylistSheet`; "zaten listede"
işaretli, yeni liste aynı sayfada). Kuyruk: `Playback.ACTION_PREPARE_QUEUE` **yalnız kimlik
taşır**, her öğe sırası geldiğinde `GatedContentSource.streams()`'ten yeniden geçer; atlama
kararı `:playback/PlaybackQueue.kt` (karar tablosu, 11 JVM testi) ve atlanan öğe
`PlaybackRuntime.lastSkip` + dinleyicilerle "2. video atlandı. …" şeridi olarak oynatıcıda
görünür (4 sn, bloklamaz). Profil silme artık **beşinci** depoyu da siliyor (`playlistCount`
gerçek sayı döndürüyor).

Cihazda kanıt (`reports/ticket-21/`, debug köprüsü yeni `playlist-*` op'larıyla):
ayni video ikinci kez → `AlreadyPresent` (toplam 1'de kaldı); izinsiz kanaldan ekleme →
`NotAllowed` (satır yazılmadı); kanal çıkarılınca `total=2 visible=0 hidden=2`, geri eklenince
`visible=2` (**öğe silinmedi, gizlendi**); kuyruk planı `jNQXAC9IVRw,jNQXAC9IVRx`, kanal
çıkınca boş plan (`canStart=false`); kuyruktan oynatma `kaynak hazır: video=jNQXAC9IVRw
path=DASH_MERGED` (gerçek akış, kapıdan geçti).

- [x] Liste oluştur / yeniden adlandır / sil; sıralama (yukarı-aşağı) ve öğe silme
- [x] Videoyu listeye ekleme: oynatıcıda ve feed'de "listeye ekle" aksiyonu; aynı video iki kez eklenmez
- [x] Listeye yalnızca **allowlist içindeki** videolar girebilir; kapı kararı yine **oynatma anında** verilir (ADR-0001)
- [x] Kanal allowlist'ten çıkarılırsa o öğeler listede görünmez olur; liste kalır, öğe dönerse geri gelir
- [x] Listedeki video oynatılırken liste **kuyruk** olur; sıradaki öğe allowlist dışındaysa atlanır (sessizce değil, "atlandı" notuyla)
- [x] "Tümünü oynat" yalnızca izin verilen öğeleri çalar
- [x] Boş durum: "Henüz listen yok" + oluştur düğmesi

**Cihazda kapatılmayan tek şey:** *canlı* atlama anı (kuyruk oynarken sıradaki öğenin kanalı
allowlist'ten çıkarılıp "atlandı" şeridinin ekranda görülmesi) cihazda tetiklenmedi: o senaryo
**iki gerçek kanal** istiyor (biri oynarken öteki çıkarılacak) ve etkin profilde tek kanal var
(`jawed`). Ayrıca `PlaybackEnforcer` oynayan öğenin kanalı çıkınca oynatmayı zaten durduruyor,
yani senaryo "öğe-1 A kanalından oynuyor + B çıkarıldı + öğe-2 B'den" demek. Karar tablosu
(`PlaybackQueueTest`, 11 test) ve yayın yolu (`PlaybackRuntime.publishSkip` → oynatıcı şeridi)
birim testinde ve kodda doğru; cihaz kanıtı için B kanalından gerçek bir video kimliği
gerekiyor. Felaket değil: kapı yolu değişmedi, atlama yalnız *görsel* doğrulanmadı.

**Kopyalama raporu (ADR-0005):** baktığım istemciler: Flow
`ui/screens/playlists/{PlaylistCompactRow,PlaylistsReorderList,PlaylistDetailDialogs,PlaylistDetailList}.kt`,
`ui/components/shared/{MediaRow,FlowReorderButtons}.kt`, `ui/components/library/PlaylistDetailHeader.kt`,
`data/local/{entity/PlaylistVideoCrossRef,dao/PlaylistDao}.kt` → **kopyaladım** (başlık +
özellik çıkarımı + DTO eşlemesi; satırlar `docs/ATTRIBUTION.md`).
LibreTube `db/obj/LocalPlaylistItem.kt` → **uyuyor** (künye satırda = çevrimdışı render fikri
alındı) ama dedupe'ı elle yapıyor; biz Flow'un `(playlist, video)` PK'sını aldık.
NewPipe `database/playlist/model/PlaylistStreamEntity.kt` (PK `(playlist_id, index)`) →
**uymuyor**: aynı video iki kez eklenebiliyor, ticket "iki kez eklenmez" diyor.
Flow'un `PlaylistDetailViewModel.onPlayPlaylist(videos, …)` + `QueuePageSource` →
**kopyalanmadı**, çünkü listeyi `MediaItem`'a çevirip **kapıyı atlıyor** (ADR-0001).

#### Dışarıdan liste ekleme (ADR-0007)

Kitaplığa **YouTube'daki bir kanal listesi** de eklenebilir (çocuk dahil). Eklemek **izin vermez**:
liste bir görünümdür, içindeki her video oynatma anında kanal allowlist'ine göre süzülür; allowlist
dışı kanalların videoları listede **görünmez**.

#### Politika sınırı

Kuyruk, kapıyı **atlamaz**: her öğe oynatma anında `GatedContentSource`'dan geçer. Bu yüzden
liste "önceden onaylanmış" sayılmaz — kanal çıkarıldığında kuyruk kendini düzeltir.

#### Kopyalama

Flow'un `ui/screens/playlists` ve `ui/components/shared/playlist` dosyaları temel alınır
(ADR-0005); sosyal/paylaşım/hesap senkronu çıkarılır.

## Kopyalama kuralı (ADR-0005 — varsayılan yol)

Bu işi yaparken **önce mevcut istemcilerde karşılığını ara**: `references/flow` (asıl kaynak),
`references/newpipe`, `references/libretube`. Bir istemcide bu işin mantıklı bir karşılığı varsa
**kopyala ve uyarla** — sıfırdan yazmak değil:

- kaynak + lisans başlığı dosyanın başına (`Kaynak: Flow (GPL-3.0), <yol>`),
- kullanmayacağımız özellikleri **sil** (ölü kod bırakma),
- veri modelini bizim DTO'ya eşle (iki model yan yana yaşamaz),
- `docs/ATTRIBUTION.md`'ye satır ekle,
- filtre: izin verilmeyen videoya **yeni bir yol** açıyor mu? Açıyorsa kopyalama, gerekçesini yaz.

**Karşılığı yoksa** sıfırdan yaz — ama raporunda **"şu istemcilere baktım, karşılığı yok / uymuyor,
şu yüzden"** diye tek cümle yaz. Bu cümle yoksa iş eksik sayılır.
