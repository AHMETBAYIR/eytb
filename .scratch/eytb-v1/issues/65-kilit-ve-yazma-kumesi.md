# 65: Paralel ajan protokolü — kilit + yazma kümesi beyanı

**Status:** ready-for-agent · **süreç** (uygulama kodu değişmez)
**Ölçüm:** `docs/research/agent-concurrency.md` §B, §D.1, §D.3

## Neden

Sahiplik bugün **ad-hoc**: her dispatch'te orkestratör aynı dosya listesini yeniden yazıyor.
Transcript'lerde `dokunma` (do-not-touch) **511 kez** geçiyor — yani aynı bilgi onlarca kez
yeniden yazıldı ve her seferinde yeniden karar verildi. Hub dosya paylaşıldığında mekanizma
çöküyor (`6e24099`, `21f550b`).

## Ne

1. **`tools/locks.sh`** (bu repoda yazıldı, kendi üzerinde test edildi). `flock` + `.git/eytb-locks/`
   altında lease: `owner`, `purpose`, `started_epoch`, `ttl` (varsayılan 3 saat).
   `acquire` dolu ve bayat değilse **çıkış 2**; bayat kilit **devralınır** ve uyarır; `release`
   yabancı sahiple **reddeder**; mutlak yol / `..` / whitelist dışı karakter **çıkış 64**.
   Test edilen akış: acquire → ikinci acquire 2 → yabancı release 2 → sahibi release 0 →
   yeniden acquire 0 → `--ttl 1` + 2 s sonra BAYAT devralma 0.
2. **`docs/agents/ownership.md`** — her ajan brief'ine kopyalanan beyan şablonu: yazacağım
   dosyalar, salt-okunur dosyalar, kilit alacağım hub dosyalar, izolasyon türü.
3. **Karar kuralı (orkestratör):**
   - yazma kümesi hub'a (`AppContainer.kt` ve benzeri) dokunuyorsa → ajan
     `isolation: "worktree"` ile koşar (repo bunu 4 kez kullandı: `.tmp/pi-agent-6f796cde*`,
     `a2ae5d50*`, `7c9b52e4*`, `1d855a72*`);
   - dokunmuyorsa → aynı ağaç, sıcak Gradle önbelleği korunur;
   - iki ajanın kümesi kesişiyorsa → küçük olan worktree'ye taşınır, **beklenmez**.
4. **`AGENTS.md`'ye kısa bölüm**: "Paralel ajan" — yukarıdaki 3 kural + `tools/locks.sh`.
   (Bölüm 63 numaralı ticket AGENTS.md'ye dokunuyor; aynı anda iki ajan yazmasın diye sıra
   belirtilmeli.)

## Kabul

- [ ] `tools/locks.sh` repoda, `chmod +x`, test çıktısı commit mesajında (yukarıdaki 6 adım)
- [ ] `docs/agents/ownership.md` var; `docs/agents/issue-tracker.md` ondan söz ediyor
- [ ] `AGENTS.md`'de "Paralel ajan" bölümü `tools/locks.sh` + worktree kuralını işaret ediyor
- [ ] Bir sonraki çoklu ticket dispatch'inde brief şablonu kullanıldı (kanıt: transcript)
