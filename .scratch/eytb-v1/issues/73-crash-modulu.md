# 73: `:crash` modülü — kapalı alan listesi + redaktör (JVM)

**Status:** ready-for-agent · **Blocked by:** yok · Kaynak: `docs/research/crash-reporting-privacy.md` §8.1

## Neden ayrı modül

Raporun **sızdırmaması** bir *inceleme sorusu* değil, **derleme hatası** olmalı: `:crash` modülü
`:policy`/`:lists`/`:app`'in bağımlılık yolunda **olmayacak**. Rapor modeli yalnız kapalı alan
listesini taşır; allowlist/geçmiş/video kimliği oraya **tip düzeyinde** giremez.

## Altyapı

- `:crash` (saf JVM): `CrashReport` veri sınıfı — kapalı alan kümesi (sürüm, `versionCode`,
  cihaz modeli, API seviyesi, yığın izi, `crashId` = parmak izi karması). `sessionId`/`installId` **yok**.
- **Redaktör**: `http(s)://…`, `googlevideo` parametreleri, `UC…` kimlikleri, 11 haneli video
  kimlikleri, dosya yolları, e-posta benzeri diziler maskelenir.
- **Extractor istisna mesajları her zaman gizlenir** (URL taşıdıkları biliniyor).
- Sentinels testleri: her sır için **yokluk** ve aynı raporun **kullanılabilir yığın izi** taşıdığı
  aynı testte doğrulanır ("redaksiyonu test edemiyorsan redaksiyon değildir").

## Kabul

- [ ] Test: `googlevideo url rapora girmez` · `video kimligi rapora girmez` · `UC kimligi girmez`
- [ ] Test: `redaksiyon sonrasi yigin izi hala okunur` (satır numaraları korunur)
- [ ] Test: `extractor istisna mesaji her zaman gizlenir`
- [ ] `:crash` bağımlılık yolu denetimi: `:policy`/`:lists`/`:app` → `:crash` **yok**
