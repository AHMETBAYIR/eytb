# 56: TV — İzle ızgarası/raf + oynatıcı D-pad

**Status:** ready-for-agent · **Blocked by:** 55

## Ne

- **Izgara**: TV'de 4 sütun (960 dp'de 240 dp kart, `maxAutoColumns` TV'ye bağlı).
- **Raf** (`Kaldığın yerden`): `focusRestorer` + `focusGroup` ile **tek odak grubu**;
  `Up` raftan aramaya, `Down` ızgaraya.
- **`TvLazyRow` KULLANILMAZ** — `tv-foundation:1.0.0`'da böyle bir sınıf **yok** (araştırmada
  AAR taranarak doğrulandı). `LazyRow` + `focusGroup` ile kurulur.
- **Oynatıcı**: `LocalDpadNavigation` iken `pointerInput` jest katmanı **eklenmez**;
  `CENTER` oynat/duraklat, `LEFT/RIGHT` ±10 sn, `DOWN` alt çubuk, `MENU` altyazı,
  `BACK` önce kontrolleri gizler. Otomatik gizlenme D-pad'de **7000 ms**, dokunmada **3000 ms**.

## Kabul

- [ ] 20 kart D-pad ile gezilir, odak kaybolmaz
- [ ] Video oynarken CENTER/LEFT/RIGHT/DOWN/MENU/BACK sırayla gönderilir;
      `state.json`'da `positionMs` değişimi ±10 sn, `controlsVisible` geçişleri görünür
- [ ] TV modunda jest katmanı **hiç kurulmuyor** (test: pointerInput eklenmediğini doğrular)
