# 28: Kalite — varsayılan ayar + oynatıcı içinde değiştirme

**What to build:** Bugün kalite **sabit 720p** (`TrackSelector.MAX_VIDEO_HEIGHT`). İki şey eklenir:
(1) **varsayılan kalite** ayarı (profil/cihaz düzeyi kararı ticket 17'de), (2) **oynatıcı içinde
kalite değiştirme** — Flow'un oynatıcı menüsüyle **aynı görsel dilde**.

**Blocked by:** 07 (oynatıcı), 17 (görünüm/ayar altyapısı), 23 (profil)

**Görsel hedef:** `docs/design/flow-player-reference.md` — kalite rozeti (`FHD`) ve `Kalite 1080p ›` satırı bu düzende.

**Status:** ready-for-agent

> **TICKET 30'A DEVREDİLDİ.** Kalite menüsü Flow'un `PlayerSettingsPages` kopyasının içinde geliyor.
> Bu ticket'ta **iş yapma**; 30'u bekle, sonra kalite davranışını (`MAX_VIDEO_HEIGHT` yalnız o seçim
> için aşılır, indirmeler etkilenmez) doğrula.


- [ ] Varsayılan kalite: `Otomatik (720p'ye kadar)` / `480p` / `720p` / `1080p` — **profil başına**
      (4 yaşındaki 480p, 13 yaşındaki 1080p isteyebilir)
- [ ] Oynatıcıda kalite menüsü: mevcut kalite işaretli, seçim **oynatmayı kesmeden** uygulanır
      (aynı konumdan devam)
- [ ] Seçim o video için geçerli; kalıcı varsayılanı **değiştirmez** (yanlışlıkla kalıcı olmasın)
- [ ] Otomatik mod: bant genişliği düşerse **aşağı** iner, yukarı çıkarken **histerezis** (titremesin)
- [ ] 1080p seçildiğinde `MAX_VIDEO_HEIGHT` tavanı **yalnız o seçim için** aşılır; indirmeler etkilenmez
- [ ] Menü, `PlayerTransportControls` ile **aynı bileşen dili** (Flow kopyası) — ayrı bir "menü stili" icat edilmez
- [ ] Testler: `TrackSelector` seçim kuralları (`:data-extractor`, Android'siz) — 1080p isteği, 1080p
      yokken 720p'ye düşme, otomatik histerezis

#### Kapsam dışı

Çözünürlük **listesi** tek tek gösterilmez (itag/itag kataloğu yok): dört seçenek yeterli.
`media3-decoder-ffmpeg` gerekmiyor — AV1/VP9 için donanım yolu izlenir, düşerse H.264'e inilir.
