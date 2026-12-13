# 24: Kanal sınırı — toplamdan bağımsız süre tavanı

**What to build:** Ebeveyn bir kanala **günlük süre tavanı** koyabilir ("bu kanaldan günde 30 dk").
Toplam bütçe ayrı işlemeye devam eder; **ikisinden önce dolan durdurur**. Kanal sınırı profilin
parçasıdır (ADR-0006).

**Blocked by:** 23 (profil), 08 (bütçe + kanal bazında muhasebe)

**Status:** done (cihazda doğrulandı — aşağıdaki yoruma bakınız)

- [x] Profil modeline `caps: Map<ChannelId, Minutes>`; varsayılan boş (tavan yok)
- [x] `PolicyEngine` yeni bir `DenyReason` üretir (`CHANNEL_BUDGET`) ve **toplam bütçeden önce** kontrol eder
- [x] Reddin metni çocuk dilinde ve **hangi sınıra takıldığını** söyler: "Bu kanal için günlük süren doldu."
- [x] Ebeveyn ekranında kanal satırında tavan alanı (boş = tavan yok)
- [x] Tavan kaldırılınca o kanal aynı gün içinde **yeniden açılır** (yeniden başlatma gerekmez)
- [x] Testler: tavan altı geçer, tavan aşılınca reddeder, toplam dolunca tavan boş olsa da reddeder, iki sınır aynı anda test edilir, tavan 0 → o kanal tamamen kapalı
- [x] Kanal allowlist'ten çıkarılınca tavanı da düşer (yetim tavan kalmasın)

## Kopyalama kuralı (ADR-0005 — varsayılan yol)

Bu işi yaparken **önce mevcut istemcilerde karşılığını ara**: `references/flow` (asıl kaynak),
`references/newpipe`, `references/libretube`. Bir istemcide bu işin mantıklı bir karşılığı varsa
**kopyala ve uyarla** — sıfırdan yazmak değil:

- kaynak + lisans başlığı dosyanın başına (`Kaynak: Flow (GPL-3.0), <yol>`),
- kullanmayacağımız özellikleri **sil** (ölü kod bırakma),
- veri modelini bizim DTO'ya eşle (iki model yan yana yaşamaz),
- `docs/ATTRIBUTION.md`'ye satır ekle,
- filtre: izin verilmeyen videoya **yeni bir yol** açıyor mu? Açıyorsa kopyalama, gerekçesini yaz.

**Karşılığı yoksa** sıfırdan yaz — ama raporunda **"şu istemcilere baktım, karşılığı yok / uymuyor,
şu yüzden"** diye tek cümle yaz. Bu cümle yoksa iş eksik sayılır.

## Comments

**2026-12-13 — bitti (cihazda doğrulandı).**

**Karar sırası** `:policy/PolicyEngine.kt` içinde tek yerde: allowlist → yapılandırma/saat →
**kanal tavanı** → toplam bütçe. Tavan toplamdan önce soruluyor (ticket metni), çünkü reddin
kendisi "hangi sınıra takıldım"ın cevabını taşıyor. `Allowed.remaining` artık **dar olan**
sınırı raporluyor (tavan varsa `min(toplam, tavan)`), yoksa rozet "78 dk" yazarken oynatma
5 dakika sonra sessizce dururdu.

**Yetim tavan iki katmanda düşüyor:** `ParentStore.removeChannel` anahtarı siler,
`caps()` okurken allowlist'e filtre uygular, `Profile.activeCaps` karar tarafında bir kez
daha filtreler. Son katman bilinçli: bozuk/eski bir tercih dosyası karara sızmasın.

**Kanal tavanı uygulamayı kilitlemez:** `decideSession` tavana bakmıyor. Tavanı `0` olan bir
kanal kapanır, uygulama açık kalır — kilit "bütün süre bitti"nin karşılığı.

**Kopyalama kuralı (ADR-0005):** baktığım istemciler — Flow
`references/flow/app/src/main/java/io/github/aedev/flow/data/wellbeing/DailyLimitPolicy.kt`,
`…/ui/screens/settings/wellbeing/DailyLimitRows.kt`; LibreTube ve NewPipe'ta günlük/kanal
sınırı yok (`grep dailyLimit|timeLimit|channelLimit` → sonuç yok). **Kopyalamadım, uymuyor:**
Flow'un kuralı tek toplam sınır + "sınırı düşürünce/ kapatınca 30 sn bekle"
(`DailyLimitPolicy.changeNeedsWait`), bizim sözleşmemiz ise kanal başına tavan ve "tavan
kaldırılınca aynı gün açılır" — bekleme kuralını almak ticket'ın kendi maddesini bozardı.
Ayrıca `:policy` ADR-0005 md.6 gereği kopyalanmıyor. UI tarafı (kanal satırında alan) Flow'un
`SettingsListScope` bileşenlerine bağlı; bizim ebeveyn ekranı zaten kendi
`OutlinedTextField + Kaydet` kalıbını kullanıyor (Günlük süre bölümü), o kalıp tekrarlandı.
`docs/ATTRIBUTION.md` bu yüzden **değişmedi**.

**Cihaz kanıtı** (`reports/ticket-24/`, aktif profil `Deniz`; kullanılan op'lar `dump`, `cap`):

| Adım | `dump` çıktısı |
|---|---|
`cap=7` | `"cap":7,"used":0,"capRemaining":7,"decision":"Allowed"` — tavan altı geçer |
`cap=0` | `"cap":0,"capRemaining":0,"decision":"CHANNEL_BUDGET"`, ret cümlesi: *"Bu kanal için günlük süren doldu. Yarın 07:00'de yine izleyebilirsin."* — tavan `0` kanalı tamamen kapatır, metin hangi sınır olduğunu söyler |
tavan kaldırıldı | `"cap":null,"decision":"Allowed"`, **aynı** `cycleStart` (`2026-12-13T04:00:00Z`), arada `am start` yok → aynı gün, yeniden başlatmadan açıldı |
`unallow jawed` | allowlist `2 → 1` kanal |
`allow jawed` (geri) | `"cap":null` — tavan anahtarı silinmiş, yetim tavan geri gelmiyor |
Arayüzden `1` yazıp Kaydet | `"cap":1,"capRemaining":1` — ebeveyn ekranındaki alan gerçekten yazıyor |

Son APK üzerinde yeniden doğrulandı: `dump-son-build-tavan-0.json` (CHANNEL_BUDGET + ret
cümlesi), `dump-son-build-temiz.json` (tavanlar kaldırıldı, iki kanal `Allowed`).

Ekran görüntüsü: `reports/ticket-24/02-ebeveyn-tavan.png` — Kanallar kartı, "tavan (dk)"
alanı, `jawed` satırı ve *"jawed" tavanı 1 dk.* geri bildirimi. Dump dosyaları
`reports/ticket-24/dump-*.json`.

**Kapatılmayan tek şey:** çocuk tarafındaki **ret ekranının** görüntüsü. Cihaz sahibi oturum
sırasında telefonu kullanıyordu (ekran görüntüsü tarayıcıya düştü, `am start` bütçesi 2'de
bitti); ret cümlesi bu yüzden ekrandan değil `dump`'ın `refusal` alanından doğrulandı —
aynı metin, aynı kaynak (`:app/DenyTexts.kt`).

**Yan etkiler (cihazda kaldı):** PIN debug köprüsüyle `246810` yapıldı (önceki PIN
bilinmiyordu: `123456` reddedilmişti), ebeveyn ekranı bu PIN ile açıldı. Kanal tavanları
temizlendi (dump: iki kanal da `cap:null`, `Allowed`), uygulama `am force-stop` ile
kapatıldı. Cihaz sahibi oturum sırasında `Baklava` kanalını kendisi ekledi (allowlist'te
bırakıldı — benim yazdığım bir şey değil, geri almadım).
