# v1 yayın çubuğu: açık her madde, imza hariç

v1'in "bitti" tanımı yoktu; "iyi hissettirince çıkar" da bir tanım değil. Ürün sahibi kararı:
**açık ne varsa v1'e girer.** İmza ayrı: ürün sahibi imzalama zamanını kendisi söyler, çubuk onu
beklemez.

## Karar

v1 çıkmadan **kapanmış** olacak:

| Madde | Ne |
|---|---|
`39` | Oynatıcı dokunma hedefleri 48 dp |
`40` | Oynatıcı hatası görünür (bugün sessiz) |
`41` | PIN değiştirme |
`42` | Bütçe metni ("uygulama açıkken geçen süre sayılır") |
`43` | DVR indirilebilir |
`44` | Son profil silinemez |
`45` | Unutulan PIN: tüm veriyi sıfırla |
`33` | İndirmede çözünürlük/kodek/seçenek (ses-only dahil) |
`15` | Kanal içe aktarma |
`25` | Reklamsızlık testi (canary) |
`38` | Yatayda kompakt sekmeler |
parity | `docs/parity/PLAN.md`'nin kalan maddeleri |

## İmza (açıkça çubuk dışı)

`11` imzalı APK: mekanizma hazır (`signing.gradle.kts` ortam değişkeni okur, parola yoksa imzasız
derler, keystore `~/.eytb-keys/`, repoda sır yok). **Ne zaman imzalanacağını ürün sahibi söyler.**

## Neden "hepsi"

Tek tek ertelemek "neredeyse bitti"de sonsuza kadar kalmaya yol açıyor: her ertelenen madde bir
sonraki sürüme devredilir ve sürüm hiç çıkmaz. Bu projede bunun somut bedeli zaten ödendi —
imzalı APK backlog'a düştü, oysa imzasız APK **kurulamayan** bir üründür.

## Consequences

- Sıra **bağımlılığa göre** kurulur (`docs/handoff` + ticket `Blocked by`), "önem sırasına" göre
  değil: aynı dosyalara dokunan işler sırayla, farklı dosyalara dokunanlar paralel.
- `32` (arka planda oynat düğmesi) bilinçli olarak **kapsam dışı** kalır: fotoğrafı çekilmiş bir
  gelecek özelliği, v1'de düğme yok.
