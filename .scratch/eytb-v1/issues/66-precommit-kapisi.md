# 66: Pre-commit kapısı — kırmızı ağaç commit edilemesin

**Status:** ready-for-agent · **süreç** (uygulama kodu değişmez)
**Ölçüm:** `docs/research/agent-concurrency.md` §D.2, §D.4

## Neden

Kırmızı ağaç commit'e girdiğinde teşhis bir sonraki ajana kalıyor. Ölçülen: ajan transcript'lerinde
**35/74 ajan** (`%47`) en az bir Kotlin derleme hatası üretti (**452** hata satırı, **128**
`BUILD FAILED`); bunlardan biri başka bir ajanın WIP'iydi (`Variable 'MIGRATION_2_3' must be
initialized`, ajan `bc21be9a`; sahibi `c5b021e3` — orkestratör yönlendirmesi transcript'te).
AGENTS.md `git add -A` yasağını yazıyor (`AGENTS.md:100`, kural `2613c6f`'de girdi) ve bu kural
**doğrulandı**: `49c5c88` sonrası 35 commit'te oynatıcı dosyasına dokunan 4 commit'in hepsi tek
konulu. Eksik olan **derleme kapısı**: kural dosya seçimini koruyor, ağacın yeşil olduğunu
kimse kontrol etmiyor.

## Ne

1. `.git/hooks/pre-commit` (yerel kurulum, commit edilmez — ama `tools/install-hooks.sh` ile
   yeniden üretilebilir olsun):

   ```bash
   #!/usr/bin/env bash
   set -e
   export ANDROID_HOME=${ANDROID_HOME:-/data/data/com.termux/files/usr/opt/android-sdk}
   ./gradlew --offline :policy:test :gate:test :app:assembleDebug --console=plain >/dev/null
   ```

   `--no-verify` ile atlanabilir; **orkestratör için yasak** (kural AGENTS.md'de).
2. **Süre bütçesi ölçüldü** (bu cihaz, sıcak daemon, `--offline`):

   | Koşu | Süre |
   |---|---|
   | `:policy:test :gate:test :app:assembleDebug` (değişiklik yok) | 1 s |
   | `:policy:test :gate:test --rerun-tasks` | 2 s |
   | `:app:compileDebugKotlin --rerun-tasks` | 9 s |
   | `:app:assembleDebug --rerun-tasks` (110 görev) | 11 s |
   | Sahada 529 gradle koşusu | medyan 2,7 s · p90 14,7 s · max 180,2 s |

   Yani kapı **3–15 s**; kabul edilemez bir yavaşlık yok. 60 s'yi geçerse kapı `:policy:test
   :gate:test`e düşürülür — ölçüm commit mesajına yazılır.
3. **Commit öncesi beyan karşılaştırması** (AGENTS.md'ye eklenir): `git status --short` çıktısı
   brief'teki **yazma kümesiyle** karşılaştırılır; beyan dışı dosya varsa commit **atılmaz**,
   çünkü o dosya başka bir ajanın yarım işidir (`49c5c88` sınıfı).

## Kabul

- [ ] `tools/install-hooks.sh` var ve `pre-commit`'i kuruyor (idempotent)
- [ ] Kapı gerçekten çalışıyor: kasten bozuk bir satır eklenip `git commit` denendiğinde
      **reddediliyor**; düzeltilince **geçiyor** — iki çıktı commit mesajında
- [ ] Kapı süresi ölçülüp yazıldı (yukarıdaki tablo güncellendi)
- [ ] `AGENTS.md` §Commit disiplini: "commit öncesi kapı" + "beyan karşılaştırması" maddeleri
- [ ] Kapının kapsamadığı şey yazılı: cihaz davranışı ve UI (`docs/research/agent-ui-testing.md`)
