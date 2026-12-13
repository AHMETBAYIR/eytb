# 44: Son profil silinemez

**What to build:** Kalan **tek** profil silinemez.

**Status:** done — 2026-12-13, cihazda ölçüldü (aşağıdaki kanıt)

## Kural

- Profil sayısı 1 ise silme **kapalı**; düğme devre dışı + gerekçe tek satır:
  *"En az bir profil gerekli."*
- Sayarak onaylama (ADR-0006: "34 sa 12 dk, 118 kayıt, 3 liste") **aynen** çalışmaya devam eder —
  bu ticket yalnız "son profil" durumunu ekler.
- Kural **`:policy`/`:data` katmanında** (saf, test edilebilir), UI'da değil: UI yalnız sonucu
  gösterir. Aksi halde ikinci bir giriş yolu (debug köprüsü, ileride içe aktarma) kuralı atlar.
- Debug köprüsü `op profile-delete` de aynı kurala uyar (fail-closed).

## Kabul

- [x] İki profilde silme çalışıyor; tek profilde **reddediliyor** (hem UI hem köprü)
- [x] Test: "son profil silinemez" + "iki profilden biri silinebilir" + köprü yolu
- [x] Cihaz: tek profil kaldığında silme düğmesi kapalı, gerekçe görünür

## Comments

**Kural `:policy`'de** — `ProfileDeletion.decide(existing, target)` → `Allowed` /
`RefusedLastProfile` / `NotFound` (istisna yok). `ParentStore.removeProfile` ve
`AppContainer.deleteProfile` dönüş tipi artık `ProfileDeletion`; UI yalnız gösteriyor.
Köprü (`op profile-delete`) kararı **kendisi de** okuyor: reddedildiğinde silme fonksiyonu
hiç çağrılmıyor.

Testler (4'ü de yeşil): `son profil silinemez`, `iki profilden biri silinebilir`
(`:policy:test`); `kopru de son profili silmez` (`:app:testDebugUnitTest`);
`sayarak onaylama silinebilir profilde calisir` (`:app:testDebugUnitTest`).

Cihaz (tek profil `p-444ed469`, "Deniz"):
```
$ am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op profile-delete --es value p-444ed469
{"op":"profile-delete","target":"p-444ed469","deleted":false,"outcome":"reddedildi-son-profil","remaining":1,"reason":"En az bir profil gerekli."}
$ am broadcast … --es op profile --es add Test   # 2 profil
$ am broadcast … --es op profile-delete --es value p-5b6cfa2d
{"op":"profile-delete","target":"p-5b6cfa2d","deleted":true,"outcome":"silindi","remaining":1}
```
Ekran görüntüsü: `reports/ticket-44/son-profil-silinemez.png` ("Sil" düğmesi `enabled="false"`,
altında "En az bir profil gerekli.").
