# 21: Listeler sekmesi — yerel oynatma listeleri

**What to build:** Üst düzey **Listeler** sekmesi. Kullanıcı kendi oynatma listelerini kurar: "İzleyeceklerim", "Favoriler", ya da kendi adını verdiği listeler. Bir video oynatıcıdan veya feed'den listeye eklenir. Liste **tamamen cihazda**; YouTube hesabı yok, senkron yok.

**Blocked by:** 23 (profil — veri modeli), 03 (kapı), 07 (oynatıcı)

**Ön çalışma:** `docs/briefs/21.md` — uygulamadan önce oku (dosya haritası, kopyalanacak
kaynak satırlarıyla, riskler, açık sorular).

**Status:** ready-for-agent

- [ ] Liste oluştur / yeniden adlandır / sil; sıralama (yukarı-aşağı) ve öğe silme
- [ ] Videoyu listeye ekleme: oynatıcıda ve feed'de "listeye ekle" aksiyonu; aynı video iki kez eklenmez
- [ ] Listeye yalnızca **allowlist içindeki** videolar girebilir; kapı kararı yine **oynatma anında** verilir (ADR-0001)
- [ ] Kanal allowlist'ten çıkarılırsa o öğeler listede görünmez olur; liste kalır, öğe dönerse geri gelir
- [ ] Listedeki video oynatılırken liste **kuyruk** olur; sıradaki öğe allowlist dışındaysa atlanır (sessizce değil, "atlandı" notuyla)
- [ ] "Tümünü oynat" yalnızca izin verilen öğeleri çalar
- [ ] Boş durum: "Henüz listen yok" + oluştur düğmesi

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
