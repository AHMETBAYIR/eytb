package dev.eytb.index.feed

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.time.Instant

/**
 * **İzleme sinyali** — sıralayıcının geçmişten gördüğü tek şey (ticket 35).
 *
 * Neden `WatchRow` değil: `:data-index` Android görmez ve `:playback`'e bağlı **değildir**
 * (JVM modülü, Android kütüphanesine bağımlı olamaz). Bu tip, geçmişin sıralayıcıya
 * gereken **en küçük** yüzü: hangi video, hangi kanal, hangi sınıf, ne zaman.
 *
 * Neden `positionMs`/`durationMs` yok: "%3–%90 yarıda kalan" barajı tek yerde,
 * `:playback`'te ([dev.eytb.playback.ContinueWatchingRule]) duruyor. Barajı buraya
 * kopyalamak iki tanım üretirdi — şerit ile sıralayıcı aynı videoya farklı karar
 * verebilirdi. `:app` eşlemesi bir kez sınıflandırır ([WatchState]); burada yalnız
 * sınıf okunur.
 *
 * `lastWatchedAt` **güvenilir saat**tir (`TrustedClock`), duvar saati değil — geçmiş
 * satırının kendi zamanı neyse o taşınır.
 */
data class WatchSignal(
    val videoId: VideoId,
    val channelId: ChannelId,
    val state: WatchState,
    val lastWatchedAt: Instant,
)

/** Bir satırın sıralayıcı için **sınıfı**. Ara değer yok: ya sürüyor ya bitmiş. */
enum class WatchState {
    /** Yarıda kaldı (`%3 ≤ konum ≤ %90`): ana sıralamaya **girmez**, şeride gider. */
    IN_PROGRESS,

    /** Bitirildi (konum ≥ süre): sıralamada **geri çekilir**, gizlenmez. */
    FINISHED,
}

/** Yarıda kalanların kimlikleri — kural 2'nin girdisi. */
fun List<WatchSignal>.inProgressIds(): Set<VideoId> =
    asSequence().filter { it.state == WatchState.IN_PROGRESS }.mapTo(HashSet()) { it.videoId }

/** Bitirilmiş kimlikleri — kural 4'ün girdisi. */
fun List<WatchSignal>.finishedIds(): Set<VideoId> =
    asSequence().filter { it.state == WatchState.FINISHED }.mapTo(HashSet()) { it.videoId }

/**
 * **İzlenmiş kanallar** — kural 5'in (taze kanal önyükleme) girdisi.
 *
 * "İzlenmiş" = geçmişte **en az bir sinyali** olan kanal. Baraj `:playback`'teki
 * `%3`'tür: bir videoya bir saniye dokunmak kanalı "izlenmiş" yapmaz, `%3`'ü geçmek
 * yapar. Bu, şeridin "yarıda kalan" tanımıyla **aynı** baraj — ikinci bir eşik yok.
 */
fun List<WatchSignal>.watchedChannels(): Set<ChannelId> =
    asSequence().mapTo(HashSet()) { it.channelId }

/** Sinyal haritası — video başına en son satır (aynı video iki kez olamaz, yine de tekilleştirilir). */
fun List<WatchSignal>.byVideo(): Map<VideoId, WatchSignal> =
    associateBy { it.videoId }
