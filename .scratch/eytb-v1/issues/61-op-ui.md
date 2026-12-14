# 61: `op ui` — köprüden kompakt, eylemli düğüm listesi

**Status:** ready-for-agent · ölçümle gerekçeli

## Ölçülen (agent-ui-testing.md)

| Yöntem | Boyut | Süre |
|---|---|---|
`screencap` PNG | 76 614 B | 408 ms |
`uiautomator dump` XML | 28 118 B ≈ **8 030 token** | 2 050 ms |
kompakt JSON (eylemli düğümler) | **987 B ≈ 281 token** | ~ |
köprü `state.json` | 3 735 B | 86 ms |

XML'i ham okumak bir ajana **tur ve token** olarak pahalı; üstelik koordinat tahmini hata üretiyor
(bugün: "İndirilenler" yerine "Ara" açıldı).

## Ne

`op ui` — `dump` gibi ama **eyleme dönük**: yalnız tıklanabilir/etiketli düğümler,

```json
{"screen":"feed","nodes":[{"label":"İndirilenler","role":"button","bounds":[572,131,695,254]}, …]}
```

- ≤1200 B (hedef); gerekirse `--es match <alt dizgi>` ile filtrelenir.
- `label` = `contentDescription` ya da `text`; ikisi de yoksa düğüm **listelenmez** (anonim kutu
  ajana yaramaz).
- Ekran adı (`screen`) EytbRoot'un `Screen` durumundan gelir — ajan "hangi ekrandayım" diye
  tahmin etmesin.

## Kabul

- [ ] `op ui` çıktısı bir feed ekranında **≤1200 B** ve en az 6 eylemli düğüm içerir
      (`İndirilenler`, `Ara`, 5 sekme)
- [ ] `op ui --es match indir` → yalnız eşleşen düğüm(ler)
- [ ] Release derlemesinde op **yok** (debug kaynak kümesi)
- [ ] Ajan ölçümü: aynı doğrulama (indirilenler sayfasını aç) `op ui`+`input tap` ile **1 bash turu**;
      eskiden ≥2 tur + 1 görsel
