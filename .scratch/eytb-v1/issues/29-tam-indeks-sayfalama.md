# 29: Tam indeksleme — kanal sayfalaması ve tarama yöntemi

**What to build:** Arama, allowlist'teki kanalların **tüm videolarını** kapsayacak (ticket 26).
Sayfalama onarımı **yapıldı**; bu ticket kalanı kapatır: yöntem, kalıcı imleç, ilerleme, sınır.

**Blocked by:** 06 (indeks), 23 (profil)

**Blocks:** 26 (arama)

**Status:** ready-for-agent

## ✅ Sayfalama onarımı (yapıldı, ölçüldü)

Kök neden: YouTube artık imleç URL'i olarak `youtubei/v1/browse?prettyPrint=false` döndürüyor;
`channelTabLHFactory.fromUrl()` bunu kabul etmiyordu → 2. sayfa `ParsingException: URL not accepted`.

Çözüm (`NewPipeContentSource.channelUploads`): işleyiciyi **imleç URL'inden değil, kanal + sekme**'den
kur — `channelTabLHFactory.fromQuery("channel/"+id, listOf(VIDEOS_TAB), "")`. `getMoreItems` yalnız
`page.getBody()`/`getIds()` okur; işleyicinin URL'i yalnız boş olmamalı. **İmleç biçimi değişse de kırılmaz.**

**Ölçüm (cihazda, JVM):** `jawed` 1/1 (tek video, `next=false` doğru) · `kurzgesagt` **120 video /
4 sayfa**, her sayfa 30 öğe, `next=true`, `degraded=false`.

## Yöntem — iki açık kaynaktan alınan (docs/research/indexing-*.md)

| | TubeArchivist | Pinchflat | Bizim sentez |
|---|---|---|---|
Tarama | **sınırlı pencere** (en yeni N, varsayılan 50) | **tam tarama** (yavaş) + RSS (hızlı) | **pencere + derin tarama** |
Tekrar | indeks = arşiv (var olan atlanır) | `(source_id, media_id)` upsert | indeks = tekilleştirme kaynağı |
Artımlı | aynı pencereyi tekrar çalıştır + fark | arşiv dosyası + `--break-on-existing` | **konumsal duvar** (aşağıda) |
Kimlik | 11 karakter video id | aynı | aynı |
Silinen | **asla budanmaz**, pasifleşir | asla budanmaz | asla budanmaz |

**Bizi en çok ilgilendiren cümle (Pinchflat raporu):** *"Tarayıcıların yanlış yaptığı şey eşik
değil, **sınır**. Tamlık `nextPage == null`'dır, `lastIndexedAt` değil."*

Yani "en son ne zaman taradım" değil, **"hangi videoya kadar gördüm"** saklanır. Böylece:
- her geçişte **en yeni 20-30 video yeniden okunur** (yeni yüklemeler kaçmaz),
- gerisi **konumsal duvarın** arkasından devam eder (yarıda kesilen tarama bir sonraki geçişte derinleşir),
- kısmi tarama **birikir**, çöpe gitmez.

## Yapılacaklar

- [ ] Kanal başına durum kalıcı: `{cursor{token,ids}, sonGörülenVideoId, taramaSırası, sonTaramaZamanı, durum}`
- [ ] İmleç **her sayfadan sonra** diske yazılır (300. videoda kesilirse 300 kaybolmaz)
- [ ] `degraded` sayfa **tamam sayılmaz**: durum `kısmi` olur ve arayüzde yazılır
- [ ] Pencere: her geçişte en yeni 30 video yeniden okunur (Pinchflat modeli)
- [ ] **Sınır açık**: kanal başına en fazla `N` video (öneri 500); sınır varsa arayüzde **yazılır** — sessiz kesme yok
- [ ] İlerleme görünür ve iptal edilebilir ("Ayşe: 120/500 video")
- [ ] **RSS tazelik yolu** (yeni, ucuz): `feeds/videos.xml?channel_id=UC…` — tek istek, extractor yok,
      "son videolar" şeridi ve tazelik (ticket 13) için kullanılır; tam taramayı beklemez
- [ ] Kayıtlı yanıtla ağsız testler: 2. sayfa ayrıştırma, imleç kalıcılığı, konumsal duvar, sınır
- [ ] Canary'ye kalıcı prob: 30+ video döndüren bir kanalda **2 sayfa** çekilir (onarım geri gelmesin)

## Kaynak

`docs/research/indexing-tubearchivist.md` (215 satır, `references/tubearchivist@788b457`) ·
`docs/research/indexing-pinchflat.md` (376 satır, `references/pinchflat@67d8bd5`)
