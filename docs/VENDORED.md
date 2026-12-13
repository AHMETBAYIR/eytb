# Vendor'lanmış kod — Flow'dan kopyalananlar

eytb **Flow'un forku değil**. Ürünün kendisi Flow'da karşılığı olmayan bir katman
(bütçe, kapı, PIN, profiller, yerel indeks, indirme). Flow'dan aldığımız şey **UI kabuğu**:
belirli dosyalar, **sabit bir commit'ten** kopyalanır, bizim arayüzlerimize uyarlanır ve
**upstream ile birleştirilmez**.

## Pin

| | |
|---|---|
Depo | `references/flow` (klonlu) |
Commit | **`1ee128f`** (2026-12-11) |
Lisans | GPL-3.0 · eytb GPL-3.0 → uyumlu (ADR-0005) |

## Envanter

Güncel liste ve upstream'e göre kayma: **`tools/vendored.sh`**

```
$ tools/vendored.sh
Flow pin: 1ee128f  (2026-12-11)
toplam: 26 dosya · 2.492 satır · upstream'e göre 4.036 satır fark
```

Ticket 26 (arama) bu envantere **+1 dosya** ekledi: `ui/components/shared/FlowSearchField.kt`
→ `ui/flow/ui/components/shared/FlowSearchField.kt` (155 satır). Ekranın kendisi
kopyalanmadı (gerekçe: `docs/ATTRIBUTION.md`; `ui/screens/search` ağdan arıyor).

`FARK` sütunu, o dosyanın upstream hâliyle aramızdaki satır farkı: büyük sayı = biz onu
uyarlarken çok değiştirdik (ya da upstream bizden sonra değişti). İkisi karışır — bu yüzden
sayı bir **uyarı**, bir ölçüm değil.

## Süreç: yeni kopyalama

1. `references/flow`'u güncelle (`git -C references/flow pull`), commit'i `docs/VENDORED.md`'ye yaz.
2. Dosyayı kopyala, `package` satırını `dev.eytb.ui.flow.…` yap.
3. Başına kaynak + lisans başlığı koy.
4. Kullanmayacağımız özellikleri **sil** (ölü kod bırakma).
5. Veri modelini bizim DTO'ya eşle — iki model yan yana yaşamaz.
6. `docs/ATTRIBUTION.md`'ye satır ekle.
7. `tools/vendored.sh` çalıştır, envanter sayısını commit mesajına yaz.

## Upgrade politikası (dürüst bedel)

**Upstream drift bizim sorunumuz.** Flow oynatıcıda hata düzeltirse bize **gelmez**; fork olsaydı
gelirdi. Bu yüzden:

- **Güvenlik/hata düzeltmesi** gerektiğinde: ilgili dosyayı upstream'den **tek tek** yeniden
  kopyalarız (tam ağaç merge yok).
- **Kendi değişikliğimiz** gerektiğinde: dosyayı uyarlarız ve `tools/vendored.sh`'ın `FARK`
  sayısı büyür — bu beklenen, kayıt altında.
- Yılda en az bir kez: pini güncelleyip envanteri gözden geçir.

## Ne zaman "fork" olur

Şu an kopya payı **%8** (planlanan oynatıcı kopyasıyla ~%24). İlişki şu iki durumda **fork**
olarak yeniden adlandırılır ve fork gibi yönetilir (upstream sürüm takibi, güvenlik yamaları,
geri katkı):

1. kopyalanan satır payı **%50**'yi aşarsa, **veya**
2. Flow'un **veri katmanını** (ViewModel/Hilt/repository) ithal etmeye başlarsak.

Sebep: o noktadan sonra "bizim kod + alıntı" demek yanıltıcı olur — kod tabanının yarısı
başkasının mimarisiyle çalışıyor olur.
