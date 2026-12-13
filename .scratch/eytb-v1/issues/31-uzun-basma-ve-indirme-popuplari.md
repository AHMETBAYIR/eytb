# 31: Uzun basma menüsü + indirme popup'ları — Flow'un kopyası

**What to build:** Ürün sahibi: *"videoya basılı tutma ve indirme popup'ları aynen Flow'unki gibi olsun,
kodu kopyala."* İki popup, ikisi de Flow'dan **kod olarak** kopyalanır — tasarlanmaz.

**Blocked by:** 07 (feed), 09 (indirme hattı), 23 (profil)

**Status:** done (cihazda doğrulandı — aşağıdaki yoruma bakınız)

## A. Uzun basma — hızlı eylemler

Feed kartına (ve "Kaldığın yerden" şeridine, geçmiş satırına) uzun basınca Flow'un
**quick actions** sayfası açılır.

| Kaynak (Flow) | Satır | Not |
|---|---|---|
`ui/components/shared/quickactions/QuickActionsHost.kt` | — | kapsayıcı |
`ui/components/shared/quickactions/QuickActionsSheet.kt` | — | sayfa iskeleti |
`ui/components/shared/quickactions/VideoQuickActionsSheet.kt` | **415** | video eylemleri |
`ui/components/shared/quickactions/QuickActionMessage.kt` | — | geri bildirim |
`ui/components/shared/quickactions/QuickActionsViewModel.kt` | — | **kopyalanmaz** (Flow VM); bizim durumla değiştirilir |
toplam dizin | **1.758** | |

**Çıkarılacaklar** (bizde yok / policy dışı): oynatma listesine ekle (21 gelene kadar), beğenmeme,
paylaş (dış uygulama — paketten çıkış yolu), "YouTube'da aç" (**kapıyı atlar, ADR-0001**), indir (B'ye bağlanır),
kanalı engelle (bizde allowlist var), uyku zamanlayıcı.
**Kalacaklar:** indir, kuyruğa ekle (21 sonrası), kanala git, kopyala bağlantı (yalnız panoya, açmaz).
**Geçmişten kaldır YOK** — geçmiş silme yalnız ebeveynin (ticket 20).

## B. İndirme popup'ları

| Kaynak (Flow) | Satır | Not |
|---|---|---|
`ui/components/shared/MediaDownloadSheet.kt` | **440** | ana popup |
`ui/components/shared/MediaDownloadSheetCompact.kt` | 344 | kompakt varyant |
`ui/components/shared/MediaDownloadPrompt.kt` | 120 | ilk soru |
`ui/components/shared/DownloadSheetFrame.kt` | 160 | kabuk |
`ui/components/shared/DownloadSheetChoices.kt` | 78 | seçenek satırları |

**Uyarlama:** bizde 720p varsayılan + profil "yüksek kalite" anahtarı (ticket 28 ile birlikte) —
Flow'un kalite kataloğu, WiFi/hücresel kısıtı, playlist toplu indirme, arka plan servis ayarları **çıkarılır**.
İndirilenler sayfası da aynı görsel dille (Flow'da `ui/screens/downloads` yok — kendi arşivi
`ui/components/library/DownloadRows.kt` + `DownloadCollectionsShelf.kt`); bunlar ticket 27'de.

## Kabul

- [ ] Kopyalanan dosyalar kaynak+lisans başlıklı, `ATTRIBUTION.md` güncel
- [ ] Uzun basma: feed kartı + "Kaldığın yerden", **haptik geri bildirim** (Flow'da var)
- [ ] Geçmiş satırında uzun basma **yok** (silme eylemi olmayacağı için)
- [ ] İndirme popup'ı: kalite seçimi + tahmini boyut + indir/iptal; indirilmişse "İndirildi"
- [ ] **Kapı korunur:** menüdeki hiçbir eylem, izin verilmeyen bir videoyu oynatmaz/açmaz
- [ ] Cihazda kanıt: iki popup'ın ekran görüntüsü, Flow referansıyla yan yana
- [ ] Raporunda "kopyaladım / çıkardım" listesi

## Kopyalama kuralı (ADR-0005)

Varsayılan **kopyala**. `QuickActionsViewModel` bizim duruma bağlanır; kalan dosyalar olduğu gibi.
