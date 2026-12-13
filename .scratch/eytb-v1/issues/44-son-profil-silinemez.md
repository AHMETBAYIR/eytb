# 44: Son profil silinemez

**What to build:** Kalan **tek** profil silinemez.

**Status:** ready-for-agent

## Kural

- Profil sayısı 1 ise silme **kapalı**; düğme devre dışı + gerekçe tek satır:
  *"En az bir profil gerekli."*
- Sayarak onaylama (ADR-0006: "34 sa 12 dk, 118 kayıt, 3 liste") **aynen** çalışmaya devam eder —
  bu ticket yalnız "son profil" durumunu ekler.
- Kural **`:policy`/`:data` katmanında** (saf, test edilebilir), UI'da değil: UI yalnız sonucu
  gösterir. Aksi halde ikinci bir giriş yolu (debug köprüsü, ileride içe aktarma) kuralı atlar.
- Debug köprüsü `op profile-delete` de aynı kurala uyar (fail-closed).

## Kabul

- [ ] İki profilde silme çalışıyor; tek profilde **reddediliyor** (hem UI hem köprü)
- [ ] Test: "son profil silinemez" + "iki profilden biri silinebilir" + köprü yolu
- [ ] Cihaz: tek profil kaldığında silme düğmesi kapalı, gerekçe görünür
