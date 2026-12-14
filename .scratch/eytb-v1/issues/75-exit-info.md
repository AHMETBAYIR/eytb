# 75: `ApplicationExitInfo` köprüsü (API 30+)

**Status:** ready-for-agent · **Blocked by:** 73 · Kaynak: `§8.3`

## Neden

Kendi `UncaughtExceptionHandler`'ımız **native çökmeyi, ANR'yi ve OOM'u göremez** — süreç
öldürülür. `ApplicationExitInfo` bunları **izin istemeden** okur (API 30+).

## Kural

- `getHistoricalProcessExitReasons()` bir kez, açılışta **arka planda** okunur; yalnız bizim
  paketimiz, son 7 gün, en çok 5 kayıt.
- Alan kümesi **aynı kapalı liste** (73); `traceInputStream` varsa **redaktörden** geçer.
- API < 30'da sessizce yok (fail-closed: veri yok, uydurma yok).

## Kabul

- [ ] Test: `exit info kaydi ayni kapali alan listesini kullanir`
- [ ] Test: `<30 api'de yol kapali`
- [ ] Test: `trace de redaktorden gecer`
- [ ] Cihaz: `adb shell am crash dev.eytb` sonrası açılışta kayıt okunuyor (log kanıtı)
