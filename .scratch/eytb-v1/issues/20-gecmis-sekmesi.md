# 20: Geçmiş sekmesi

**What to build:** Üst düzey **Geçmiş** sekmesi. İzlenen videoların listesi (en yeni üstte), her satırda ilerleme çubuğu ve "kaldığın yer" işareti; üstte "Devam et" bölümü (yarıda kalanlar). Veri tarafı ticket 12'de (kalıcı konum + geçmiş kaydı) kurulur; bu ticket **ekranı** yapar ve feed satırı yerine tam bir hedef verir.

**Blocked by:** 23 (profil — veri modeli), 12 (izleme geçmişi + kalıcı konum), 03 (kapı)

**Ön çalışma:** `docs/briefs/20.md` — uygulamadan önce oku (dosya haritası, kopyalanacak
kaynak satırlarıyla, riskler, açık sorular).

**Status:** ready-for-agent

- [ ] Liste **yalnızca allowlist içindeki** videolardan oluşur; kanal çıkarılınca o kanalın satırları anında görünmez olur
- [ ] Satır: thumbnail (küçük, solda), başlık 2 satır, kanal adı, "3 gün önce izlendi", izleme ilerlemesi
- [ ] Yarıda kalanlar üstte "Devam et"; bitirilmişler altta, soluk
- [ ] Tek videoyu sil (kaydır veya uzun bas) · hepsini temizle (onay diyaloglu)
- [ ] "Geçmişi temizle" **bütçeyi sıfırlamaz** — iki ayrı şey, karıştırılmamalı
- [ ] "Geçmişi temizle" **devam konumunu da siler** (D5) — "sildim ama 12. dakikada başlıyor" olmaz
- [ ] Boş durum: "Henüz bir şey izlemedin" + İzle sekmesine dönüş
- [ ] Gizlilik notu: geçmiş **cihazda**, sunucuya gitmez; ebeveyn ekranında "geçmişi temizle" düğmesi de var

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
