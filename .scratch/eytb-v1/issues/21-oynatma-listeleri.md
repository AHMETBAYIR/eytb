# 21: Listeler sekmesi — yerel oynatma listeleri

**What to build:** Üst düzey **Listeler** sekmesi. Kullanıcı kendi oynatma listelerini kurar: "İzleyeceklerim", "Favoriler", ya da kendi adını verdiği listeler. Bir video oynatıcıdan veya feed'den listeye eklenir. Liste **tamamen cihazda**; YouTube hesabı yok, senkron yok.

**Blocked by:** 23 (profil — veri modeli), 03 (kapı), 07 (oynatıcı)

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
