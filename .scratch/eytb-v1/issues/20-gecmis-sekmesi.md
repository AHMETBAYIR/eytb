# 20: Geçmiş sekmesi

> **Sonradan karar (2026-12-13, commit `1f1a63b`):** geçmiş silme **yalnız ebeveyne** ait
> (AGENTS.md — "Geçmiş silme ebeveyndir"). Bu ticket'teki "Tek videoyu sil (kaydır veya uzun
> bas) + Geri al" ve "hepsini temizle" maddeleri çocuk sekmesinden **kaldırıldı** (2026-12-14,
> kod denetimi); temizleme yalnız ebeveyn ekranında, PIN arkasında ve onaylıdır. Aşağıdaki
> onay kutuları tarihseldir.

**What to build:** Üst düzey **Geçmiş** sekmesi. İzlenen videoların listesi (en yeni üstte), her satırda ilerleme çubuğu ve "kaldığın yer" işareti; üstte "Devam et" bölümü (yarıda kalanlar). Veri tarafı ticket 12'de (kalıcı konum + geçmiş kaydı) kurulur; bu ticket **ekranı** yapar ve feed satırı yerine tam bir hedef verir.

**Blocked by:** 23 (profil — veri modeli), 12 (izleme geçmişi + kalıcı konum), 03 (kapı)

**Ön çalışma:** `docs/briefs/20.md` — uygulamadan önce oku (dosya haritası, kopyalanacak
kaynak satırlarıyla, riskler, açık sorular).

**Status:** done

**Yapıldı:** Ekran tamam (`app/HistoryTab.kt`): "Devam et" bölümü üstte, bitmişler altta
soluk; satır = 152 dp thumbnail (süre rozeti + 3 dp ilerleme), 2 satır başlık,
`kanal · 3 gün önce izlendi`. Tek öğe silme **kaydır** ya da **uzun bas** + "Geri al"
şeridi; "Temizle" onay diyaloğlu. Boş durum ticket 19'daki metinle korunuyor.
`WatchJournal`'a `delete`/`clear`, `WatchStore`'a `delete`/`clear`/`restore` eklendi;
`historySections` (saf kural, JVM testli) allowlist **üyeliğiyle** süzüyor, `decideChannel`
ile değil. Cihazda kanıt: `history-clear usage=7->7` (bütçe sıfırlanmadı), kanal çıkarılınca
`rows=1 visible=0`, soğuk açılışta `rows=0 usage=6` (devam konumu da silindi).

- [x] Liste **yalnızca allowlist içindeki** videolardan oluşur; kanal çıkarılınca o kanalın satırları anında görünmez olur
- [x] Satır: thumbnail (küçük, solda), başlık 2 satır, kanal adı, "3 gün önce izlendi", izleme ilerlemesi
- [x] Yarıda kalanlar üstte "Devam et"; bitirilmişler altta, soluk
- [x] Tek videoyu sil (kaydır veya uzun bas) · hepsini temizle (onay diyaloglu)
- [x] "Geçmişi temizle" **bütçeyi sıfırlamaz** — iki ayrı şey, karıştırılmamalı
- [x] "Geçmişi temizle" **devam konumunu da siler** (D5) — "sildim ama 12. dakikada başlıyor" olmaz
- [x] Boş durum: "Henüz bir şey izlemedin" + İzle sekmesine dönüş
- [x] Gizlilik notu: geçmiş **cihazda**, sunucuya gitmez; ebeveyn ekranında "geçmişi temizle" düğmesi de var

#### Politika sınırı

Geçmiş bir **öneri motoru değildir**: buradan "sıradaki video" üretilmez (ADR-0001, ticket 12).
Liste yalnızca geriye bakar.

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

## Comments

### 2026-12-13 — uygulama notları (taze oturum için)

**Kısmen yapılmış olan (ticket 12'den):** `WatchRow`, `WatchJournal`, `WatchStore`,
`SqliteWatchJournal`, `continueWatching` ve `ContinueWatchingShelf` **zaten vardı**; bu
ticket onları yeniden yazmadı, üzerine ekranı kurdu. Bu yüzden "geçmiş kaydı" işi tekrar
yapılmadı — eksik olan üç şey tamamlandı: **silme** (tek satır + hepsi), **iki bölümlü
liste kuralı** ve **ekran**.

**Yeni/değişen dosyalar**

- `app/src/main/kotlin/dev/eytb/HistoryTab.kt` — ekran (Devam et + Bitirilenler + boş durum
  + geri alınabilir silme + onay diyaloğu + gizlilik notu).
- `playback/src/main/kotlin/dev/eytb/playback/WatchProgress.kt` — `HistorySections` +
  `historySections()` (saf kural) ve `WatchJournal.delete/clear`.
- `playback/src/main/kotlin/dev/eytb/playback/WatchStore.kt` — `delete`, `clear`, `restore`.
- `app/src/main/kotlin/dev/eytb/SqliteWatchJournal.kt` — `delete(profile, video)`, `clear(profile)`.
- `app/src/main/kotlin/dev/eytb/AppContainer.kt` — `history()`, `deleteHistory()`,
  `clearHistory()`, `restoreHistory()`.
- `app/src/main/kotlin/dev/eytb/HistoryTab.kt`, `EytbRoot.kt` — `ComingSoonTab(History)` → `HistoryTab`.
- `app/src/main/kotlin/dev/eytb/ParentScreen.kt` — "Geçmiş" kartı + "Geçmişi temizle" (onay).
- `app/src/debug/kotlin/dev/eytb/debug/DebugBridge.kt` — `dump.watch`'e `visible/resume/past/
  resumeIds/pastIds`; `history-clear` ve `history-delete` op'ları (yalnız daraltır).
- Kopyalananlar: `ui/flow/.../shared/MediaRow.kt`, `ui/flow/.../library/SwipeToDelete.kt`,
  `ui/flow/.../library/HistoryRow.kt`; `docs/ATTRIBUTION.md` güncellendi.

**İki kural tek yerde:** `historySections` allowlist **üyeliğine** bakar
(`AllowList.contains`), `PolicyEngine.decideChannel`'a **değil**: bütçe bitince geçmişin
"Henüz bir şey izlemedin" demesi çocuğun verisi hakkında yanlış cümle olurdu.

**Cihazda ölçülen (dump):** `watch.visible` 1→0 (kanal çıkarıldı, `rows` 1 kaldı) → 1 (geri
eklendi); `history-clear` yanıtı `usage=7->7`; soğuk açılışta `rows=0 usage=6` (bütçe diskten
geri geldi, geçmiş ve devam konumu gelmedi).

**Kapatılmayan tek şey:** görsel doğrulamada iki boşluk kaldı, ikisi de **ekran görüntüsü
bütçesinden**: (a) "Devam et" bölümünün ekran görüntüsü — video 19 sn olduğu için çekim
anında bitti; bölüm sayısal olarak kanıtlı (`dump-b-devam-devamda.json`: `resume=1`,
`resumeIds=[jNQXAC9IVRw]`, `pos=2745/19000`); (b) ebeveyn ekranındaki "Geçmişi temizle"
düğmesi — PIN bilinmiyor, ekran hiç açılamadı; düğmenin çağırdığı yol (`clearHistory`)
köprüden kanıtlı ama **düğme gözle görülmedi**.
