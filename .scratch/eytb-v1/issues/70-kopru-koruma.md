# 70: Debug köprüsü **her uygulamaya açık** — gönderen uid'i doğrula

**Status:** ready-for-agent · güvenlik (debug derlemesi) · küçük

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
