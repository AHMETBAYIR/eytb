# 70: Debug köprüsü **her uygulamaya açık** — gönderen uid'i doğrula

**Status:** done

## Ölçülen

```
release APK : DebugBridge sınıfı YOK (unzip: 0 eşleşme), manifest'te de yok   → temiz
debug APK   : <receiver android:name="dev.eytb.debug.DebugBridge" android:exported="true">
              izin YOK · <activity ...ProbeActivity exported="true"> de açık
```

Yani **debug derlemesi kurulu bir telefonda**, cihazdaki herhangi bir uygulama

```
am broadcast -a dev.eytb.DEBUG --es op reset --es confirm SIFIRLA
am broadcast -a dev.eytb.DEBUG --es op pin-change ...
am broadcast -a dev.eytb.DEBUG --es op unallow --es channel ...
```

göndererek profilleri silebilir, PIN'i değiştirebilir, allowlist'i bozabilir, indirme
başlatabilir. Release etkilenmiyor (bileşen yok) — **ama debug derlemesi bir geliştiricinin
telefonunda gerçek veriyle duruyorsa risk gerçek.**

## Kural

- `DebugBridge.onReceive` **gönderenin uid'ini** doğrular: yalnız **kabuk (2000)**, **kendi
  uid'i** ve **kök (0)** kabul edilir; başkası ⇒ `Log.w` + **hiçbir şey yapmadan dön**.
  API 34+ için `BroadcastReceiver.getSentFromUid()`; daha eskisinde `Build.VERSION` kontrolüyle
  aynı kapı (eski sürümde bilinmiyorsa **fail-closed**: işlemi yapma, logla).
- `ProbeActivity` için de aynı kapı (`onCreate`'te gönderen yok → yalnız `exported` yerine
  **kendi uid'i / kabuk** kontrolü: activity'lerde `getCallingActivity()` yetmez; bu yüzden
  `ProbeActivity`'yi `exported="false"` yapıp yalnız `adb shell am start` yerine köprüden
  `Intent` ile açmak yeğdir — hangisini seçersen **gerekçesini yaz**.)
- Reddedilen deneme **loglanır** (tek satır: uid + op) ama **denetim kaydına yazılmaz**
  (o kapı kararları için).
- Release'te hiçbir şey değişmez; `UiOpReleaseTest` benzeri bir test bunu korumaya devam eder.

## Kabul

- [ ] Başka uid'den gelen `op reset` **hiçbir şey silmez** (kanıt: öncesi/sonrası `dump`
      aynı; log'da "reddedildi uid=..." satırı). Test için ikinci bir uygulama/uid gerekir;
      mümkün değilse **birim testiyle** (saf `allowedSender(uid)` fonksiyonu) kanıtla ve
      cihazda yalnız "kabuk geçiyor" tarafını göster.
- [ ] `adb shell` (uid 2000) tüm op'ları çalıştırmaya devam ediyor — mevcut iş akışı bozulmuyor
- [ ] Release APK'da değişiklik yok (bileşen yok)
- [ ] `AGENTS.md`'ye tek satır: köprü yalnız kabuk/kendi uid'ini kabul eder

## Kanıt eki — v1 sürüm kontrolü (2026-12-14)

**APK düzeyinde, iki yönlü ölçüm** (`unzip` ile dex + `aapt2 dump xmltree`):

| | debug | release |
|---|---|---|
| `dev.eytb.debug.*` sınıfı | **5** (`DebugBridge`, `DebugBridgeKt`, `DownloadProbe`, `ProbeActivity`, `SenderGuard`) | **0** |
| receiver | 2 (`DebugBridge` + AndroidX) | 1 — **bizim değil**: `androidx.profileinstaller.ProfileInstallReceiver` (AndroidX; aynı `DUMP` izni, `exported=true`) |
| `DebugBridge` bloğu | `android:permission="android.permission.DUMP"`, `exported="true"`, action `dev.eytb.DEBUG` | — |

Yani aynı kontrol varken **buluyor** (5) ve release'te **bulamıyor** (0). `main` manifest'inde
receiver/köprü izi: 0.

**Bekçi:** `BridgeOpsReleaseTest` (4 test) — `crash`/`diagnostics`/`probe` dispatcher satırları
yalnız debug köprüsünde; `main`/`release` (173 dosya) hiçbir yerde `"op"` ekstrasını okumaz;
kasıtlı çökmenin sentinel sırları (`SENTINEL-ID`, `SENTINEL-SIG44`, `SENTINEL@example.com`)
release'e sızmaz; köprü `DUMP` izniyle **yalnız** debug manifest'inde (`ProbeActivity`
`exported="false"`). İzin satırını tutan başka test yoktu.

**Mutasyon kanıtı:** `main`'e sahte `"crash" ->` satırı eklendi → aynı test `BUILD FAILED`
(`AssertionFailedError at BridgeOpsReleaseTest.kt:54` — tam olarak yeni op'ların `assertFalse`'ı;
4 testten yalnız o kırmızı; konsol mesaj metnini yazmıyor, yerini yazıyor). `git checkout` ile
geri alındı → yeşil (app 174 test, 0 hata).
