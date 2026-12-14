/*
 * Kaynak fikir: Flow (GPL-3.0), ui/components/shared/card/VideoCardState.kt:76-110 —
 * tek store + video başına türetilmiş ilerleme (`rememberWatchProgress`).
 * eytb'ye uyarlanmıştır: `WatchStore` bir `HashMap`, buradaki sürüm sayaçları onu Compose'un
 * gözleyebildiği bir yüzeye çeviriyor.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import dev.eytb.policy.VideoId

/**
 * **İlerleme bandı snapshot state'e bağlı** (denetim `feed-cards.md` #3).
 *
 * ## Sorun
 *
 * `watchProgressOf` doğrudan `WatchStore.positionOf` okuyordu: `synchronized` bir `HashMap`
 * okuması. Compose bir `HashMap` yazımını göremez, yani konum yazıldığında **hiçbir kart
 * geçersizleşmiyordu**; bant ancak başka bir sebeple (feed'de 30 sn'lik saat tiki) yeniden
 * çizilince güncelleniyordu. Kompozisyona bağlı, itmeyen (pull) bir okuma.
 *
 * ## Çözüm
 *
 * Yazma **sinyali** + video başına ayrı sayaç. `WatchStore` bir satır yazdığında
 * (`observeChanges`, `:playback`) buradaki sayaç artıyor; `watchProgressOf` sayacı okuyor,
 * yani yalnız **o videonun** kartı yeniden çiziliyor. Tek bir `SnapshotStateMap` bilinçli
 * olarak kullanılmıyor: o tek bir kayıt tutuyor, bir yazım bütün okuyucuları geçersizleştirirdi
 * (Flow'un `rememberWatchProgress`'ı da tam bu yüzden video başına `derivedStateOf` kuruyor).
 */
internal object WatchProgressRevisions {

    /** video → sürüm sayacı. Sayaçlar tembel açılıyor: feed büyüklüğü kadar kayıt. */
    private val counters = HashMap<String, MutableState<Int>>()

    private fun counterOf(video: VideoId): MutableState<Int> =
        synchronized(counters) {
            counters.getOrPut(video.value) { mutableIntStateOf(0) }
        }

    /** Tek satır yazıldı: **yalnız** o videonun kartı tazelenir. */
    fun mark(video: VideoId) {
        counterOf(video).value += 1
    }

    /**
     * Toplu değişim (hidratlama, profil silme, geçmişi temizleme): okuyucuların hepsi
     * yeniden okusun. Sayfa başına yazım değil — bu yüzden yalnız bu üç yolda çağrılıyor.
     */
    fun reset() {
        val known = synchronized(counters) { counters.values.toList() }
        known.forEach { it.value += 1 }
    }

    /**
     * [video]'nun sürümünü **okur**.
     *
     * `watchProgressOf` içinden, yani kompozisyon sırasında çağrılıyor: okuma o kapsamı
     * abone yapıyor. Dönen değer kullanılmıyor, çünkü asıl veri `WatchStore`'da; buradaki
     * tek iş "bu satır değişti mi" sinyali.
     */
    fun readsOf(video: VideoId): Int = counterOf(video).value
}
