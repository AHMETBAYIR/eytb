# 59: `:net`/Cronet gerçekten APK'da mı? (ölçüm)

**Status:** ready-for-agent · ölçüm işi, küçük

## Neden

`architecture-options.md` §6: Cronet'in native kütüphanesi APK'da görünmüyorsa `:net` modülü
**ölü ağırlık** olabilir (Apache-2.0, ama yine de bakım + bağımlılık yüzeyi).

## Kabul

- [ ] `unzip -l app/build/outputs/apk/release/app-release-unsigned.apk | grep -i cronet`
      → **ya** satır(lar) döner ve rapora yazılır, **ya da** `:net` kaldırılır (kod `HttpURLConnection`
      yoluna düşer; `AGENTS.md` zaten "tarayıcı taklidi yok, düz `HttpURLConnection`" diyor).
- [ ] APK boyutu önce/sonra (byte) raporda.
- [ ] Kaldırıldıysa `:app:assembleDebug` + ilgili testler yeşil, oynatma/indirme etkilenmemiş
      (cihazda tek indirme + tek oynatma kanıtı).
