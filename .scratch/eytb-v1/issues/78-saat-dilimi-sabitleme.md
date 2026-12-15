# 78: Saat dilimi sabitleme (cihaz düzeyi, PIN)

**What to build:** Program penceresinin hesabında cihazın saat dilimi (`ZoneId.systemDefault()`)
yerine tek bir **cihaz düzeyi** sabit dilim kullanılır. Varsayılan, PIN kurulumundaki cihaz
dilimidir; değiştirmek PIN ister; bütün profiller aynı dilimi paylaşır (ADR-0012(a)).

**Blocked by:** — (çocuk cihazı kurulumundan önceki sıranın 4. maddesi: saat işi; ticket 79 ile
aynı tur)

**Status:** backlog

## Ne

- Cihaz düzeyinde tek ayar; profil başına değil.
- İlk PIN kurulumunda varsayılan değer o andaki cihaz diliminden alınır ve kalıcıdır.
- Cihazın Android saat dilimi sonradan değişse bile pencere sabitlenmiş dilimle hesaplanır;
  kaymaz.
- Dilimi yalnız ebeveyn (PIN) değiştirebilir; çocuk modunda ayar yoktur.
- Bütün profiller aynı dilimi paylaşır.

## Açık sorular (uygulama detayı ticket'ta)

- Dilim değiştirildiğinde o günkü döngü sayacı (tüketilen süre) korunur/taşınır mı? Karar bu
  turda verilmedi.
- Dilim değişikliği denetim kaydına yazılır mı?
- Eski (dilimsiz) kayıtlardan geçişte varsayılan nasıl türetilir?
- Cihaz dilimine dönmek için kısayol olacak mı?

## Kabul

- [ ] Test (`:policy`, saf JVM): `saat dilimi degisikligi pencereyi kaydirmaz` — iki farklı
      cihaz dilimiyle aynı sabit dilim aynı pencere başlangıcını verir.
- [ ] Test: `sabit dilim profiller arasi ortaktir` — iki profil aynı dilimi görür.
- [ ] Test: `varsayilan dilim pin kurulumundaki cihaz dilimidir`.
- [ ] Test: PIN olmadan dilim değiştirilemez (çocuk modunda ayar yok / çağrı reddedilir).
- [ ] `AppContainer` ve `PolicyEngine` sabit dilimi kullanıyor; `ZoneId.systemDefault()` politika
      yolunda kalmadı (grep).
- [ ] Cihaz kanıtı: `dump`/ekran görüntüsü sabit dilimi ve PIN arkasındaki dilim ayarını gösterir;
      Android dilimi değişimi senaryosu JVM testiyle kanıtlı (cihazın sistem ayarı değiştirilmez).
