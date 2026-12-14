# 76: Veli ekranı "Tanılama" bölümü

**Status:** done

## Ne

Ebeveyn ekranında, **PIN arkasında** `Tanılama` kartı:

- "Kayıtlı çökme: 2 · toplam 3 kez · en son 2 gün önce"
- **`Dışa aktar`** (tek dosya, `ACTION_SEND` ile paylaş — kullanıcı nereye gideceğini kendisi seçer)
- **`Sil`** (onaylı)
- **"Hiçbir şey otomatik gönderilmez"** tek satır (yapısal vaat)

## Kabul

- [ ] Çocuk modunda görünmez (tek çağrı yeri + PIN koşulu testi)
- [ ] Dışa aktarma dosyası **redakte** (73'ün sentinel testleriyle aynı üretici)
- [ ] Silme onaylı ve gerçekten siliyor
- [ ] Ekran görüntüsü + `dump`
