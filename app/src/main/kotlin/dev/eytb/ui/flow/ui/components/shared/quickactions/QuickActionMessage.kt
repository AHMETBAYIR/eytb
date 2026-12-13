/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/quickactions/QuickActionMessage.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.quickactions

/*
 * Özellik çıkarımı (ADR-0005 §1): Flow'un geri alma türlerinden yalnız **bizde olan**
 * kaldı — o da hiçbiri. Kalan mesajların hepsi geri alınamaz (bir bağlantı kopyalamak geri
 * alınmaz), dolayısıyla geri alma **yolu** da yok: `undo` alanı, `QuickActionUndo` arayüzü
 * ve kabuktaki "Geri al" düğmesi bu yüzden silindi — çağıranı olmayan bir dal bırakmak
 * ADR-0005 §1'in yasakladığı ölü koddur.
 *
 * Düşen türler ve nedeni:
 *
 * - `WatchLater`, `Subscription`, `Like`/`Unlike`, `Feedback`, `AutoDownload` → beğeni,
 *   abonelik ve izleme listesi eytb'de yok (allowlist ürünün kendisi).
 * - `ChannelBlock` → kanal engelleme yok; kanal **allowlist**'ten çıkarılır (ebeveyn modu).
 * - `PlaylistRemoval`, `QueueRemoval`, `MusicQueueRemoval` → oynatma listesi/kuyruk yok
 *   (ticket 21 gelmedi).
 * - `RestoreFromTrash` → Android `MediaStore` çöp kutusu bizde kullanılmıyor (indirmeler
 *   uygulamaya özel dizinde, `:download/LocalLibrary`).
 * - `RestoreResumePosition` → "geçmişten kaldır" satırı **yok**: geçmiş silme yalnız
 *   ebeveynin işi (ticket 20). Geri alınacak bir eylem kalmadığı için tür de düştü.
 *
 * Metin `@StringRes` değil düz metin: eytb'de Android string kaynağı katmanı yok,
 * arayüz metinleri bugün olduğu gibi kodda (bkz. `EytbRoot.kt`, `ParentScreen.kt`).
 */

/**
 * A confirmation for the app's snackbar. Geri alma yolu yok (dosya başlığındaki çıkarım).
 */
data class QuickActionMessage(
    val plainText: String,
)
