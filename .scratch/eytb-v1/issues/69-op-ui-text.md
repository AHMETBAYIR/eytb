# 69: `op ui --text` — eylemli olmayan metin düğümleri de

**Status:** ready-for-agent · küçük

## Neden (cihazda ölçüldü)

`op ui` bugün yalnız **eylemli** düğümleri veriyor. Bu yüzden şerit başlığını ("Kaldığın
yerden") doğrulamak için hâlâ `uiautomator dump` metni gerekti — yani ajan **iki araca**
bölünüyor ve yanlış olanı seçebiliyor (bugün 3 kez oldu).

## Kural

- `op ui --es text true` → eylemli düğümlerin **yanında** metin düğümleri de:
  `{"label":"Kaldığın yerden","role":"text","bounds":[…]}`.
- Varsayılan **kapalı** (mevcut ≤1200 B hedefi bozulmasın).
- `--text` ile toplam çıktı **≤3500 B** (feed ekranında); aşılırsa **kırpma yapma** —
  bunun yerine `--es match <alt dizgi>` ile daraltılmasını iste (hata mesajı söylesin).
- `role` = `text`; eylemli olanlar `button`/`tab` olarak kalır. Aynı düğüm iki kez çıkmaz.
- Release'te op yok (mevcut `UiOpReleaseTest` kuralı).

## Kabul

- [ ] feed'de `op ui --es text true` → `"Kaldığın yerden"` düğümü **var**, boyut ≤3500 B
- [ ] varsayılan `op ui` boyutu **değişmemiş** (≤1200 B) — regresyon
- [ ] `tools/ui.sh dump --text` bu modu kullanıyor (tek satır değişiklik + README)
- [ ] Test: `metin modu eylemli dugumleri tekrarlamaz`
- [ ] Cihaz: şerit etiketi ve "Henüz indirme yok" `op ui`'den okunuyor (uiautomator'a gerek yok)
