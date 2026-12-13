# 20: Geçmiş sekmesi

**What to build:** Üst düzey **Geçmiş** sekmesi. İzlenen videoların listesi (en yeni üstte), her satırda ilerleme çubuğu ve "kaldığın yer" işareti; üstte "Devam et" bölümü (yarıda kalanlar). Veri tarafı ticket 12'de (kalıcı konum + geçmiş kaydı) kurulur; bu ticket **ekranı** yapar ve feed satırı yerine tam bir hedef verir.

**Blocked by:** 23 (profil — veri modeli), 12 (izleme geçmişi + kalıcı konum), 03 (kapı)

**Status:** ready-for-agent

- [ ] Liste **yalnızca allowlist içindeki** videolardan oluşur; kanal çıkarılınca o kanalın satırları anında görünmez olur
- [ ] Satır: thumbnail (küçük, solda), başlık 2 satır, kanal adı, "3 gün önce izlendi", izleme ilerlemesi
- [ ] Yarıda kalanlar üstte "Devam et"; bitirilmişler altta, soluk
- [ ] Tek videoyu sil (kaydır veya uzun bas) · hepsini temizle (onay diyaloglu)
- [ ] "Geçmişi temizle" **bütçeyi sıfırlamaz** — iki ayrı şey, karıştırılmamalı
- [ ] Boş durum: "Henüz bir şey izlemedin" + İzle sekmesine dönüş
- [ ] Gizlilik notu: geçmiş **cihazda**, sunucuya gitmez; ebeveyn ekranında "geçmişi temizle" düğmesi de var

#### Politika sınırı

Geçmiş bir **öneri motoru değildir**: buradan "sıradaki video" üretilmez (ADR-0001, ticket 12).
Liste yalnızca geriye bakar.
