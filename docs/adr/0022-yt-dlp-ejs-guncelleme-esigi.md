# yt-dlp-ejs güncelleme eşiği (30 gün) — canary kırmızısı

## Bağlam

Canary her gün gömülü yt-dlp-ejs sürümünü (`UPSTREAM.txt`) PyPI'daki son sürümle karşılaştırıyor
ve fark varsa yalnız `UYARI:` yazıyordu (ADR-0015 bakım yükü). Bu, "yeni sürüm çıktı ama kimse
almadı" durumunun sonsuza dek uyarı olarak kalmasına izin veriyordu; oysa eski çözücü scriptleri
YouTube player JS'i değişince sessizce bozulabilir.

## Karar

`UPSTREAM.txt`'ye `released=YYYY-MM-DD` (gömülü sürümün PyPI yayın tarihi) eklendi. Canary
kararı (`EjsUpdate`):

- **UpToDate** — PyPI son sürümü gömülüyle aynı: rapor `ejs=0.9.0 (güncel)`.
- **UpdateSoon** — yeni sürüm var ama gömülü sürümün yaşı **< 30 gün** (ya da yayın tarihi
  bilinmiyor): yalnız `UYARI:` (rutin yayın release'i durdurmaz).
- **UpdateOverdue** — yeni sürüm var ve gömülü sürüm **≥ 30 gün** eski: canary **kırmızı**
  (`RESULT: FAIL`, `IllegalStateException`).

Karar saf fonksiyon `ejsUpdateDecision(...)` — canary'de JVM testli (`EjsUpdateDecisionTest` 4).
`canary` modülüne JUnit test bağlantıları (`useJUnitPlatform`) eklendi.

## Consequences

- `canary/CanaryCheck.kt`: `checkYtDlpEjs` karar üzerinden; `UPSTREAM.txt` `released` alanı.
- `data-extractor/.../ejs/UPSTREAM.txt`: `released=2026-12-05` (0.9.0, PyPI upload_time).
- AGENTS.md: "30 günden eski + yeni sürüm → canary kırmızı" kuralı bakım listesine eklendi.
- Cihaz/CI: `:canary:run` PASS; `:canary:test` 4/0.
