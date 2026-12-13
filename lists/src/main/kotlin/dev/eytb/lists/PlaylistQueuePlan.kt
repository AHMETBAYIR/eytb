/*
 * Kaynak: Flow (GPL-3.0), ui/screens/playlists/PlaylistDetailViewModel.kt (`onPlayPlaylist`)
 * — **kopyalanmadı**, yalnızca fikri alındı ve tersi yapıldı. Gerekçe bu dosyanın KDoc'unda.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.lists

import dev.eytb.policy.AllowList
import dev.eytb.policy.VideoId

/**
 * "Tümünü oynat" / listeden açma planı.
 *
 * ## Neden Flow'un `onPlayPlaylist(videos, …)`'i kopyalanmadı
 *
 * Flow, listeyi bir `MediaItem` **listesine** çevirip oynatıcıya veriyor
 * (`QueuePageSource`). Bizde bu bir bug olurdu: `MediaItem`'a dönüşmek, adresin listeden
 * üretilmesi demek — yani kapının (ADR-0001) atlanması. Buradaki plan yalnızca **kimlik**
 * taşır; her kimlik sırası geldiğinde serviste `ContentSource.streams()` ile **yeniden**
 * çözülür ve karar o anda verilir.
 *
 * ## İzin taşımıyor
 *
 * `ids` bugün allowlist'te olan öğelerin kimlikleri; ama bu bir *ön filtre*, bir **izin
 * değil**. Kanal kuyruk oynarken çıkarılırsa o öğe atlanır (sessizce değil, "atlandı"
 * notuyla) — çünkü kararı veren tek yer kapıdır (`GatedContentSource`).
 */
data class PlaylistQueuePlan(
    /** Oynatma sırası; yalnız kimlik. Adres yok, izin yok. */
    val ids: List<VideoId>,
    /** Hangi öğeden başlanacak (kullanıcı bir satıra dokunduysa o satır). */
    val startIndex: Int,
) {
    init {
        require(startIndex >= 0) { "startIndex negatif olamaz: $startIndex" }
    }

    val isEmpty: Boolean get() = ids.isEmpty()

    /** "Tümünü oynat" yalnız izin verilen öğelerle başlar; hiçbiri izinli değilse başlamaz. */
    val canStart: Boolean get() = ids.isNotEmpty() && startIndex in ids.indices
}

/**
 * Plandan kuyruk kurar.
 *
 * [fromVideoId] verilmezse (ya da o video artık izinli değilse) plan **ilk izinli öğeden**
 * başlar; hiç izinli öğe yoksa plan boştur ve "Tümünü oynat" hiç başlamaz.
 */
fun playlistQueuePlan(
    items: List<PlaylistItem>,
    allowList: AllowList,
    fromVideoId: VideoId? = null,
): PlaylistQueuePlan {
    val visible = visibleItems(items, allowList).visible
    val ids = visible.map { it.videoId }
    val requested = fromVideoId?.let { id -> ids.indexOf(id) } ?: -1
    return PlaylistQueuePlan(ids = ids, startIndex = if (requested >= 0) requested else 0)
}
