package dev.eytb.playback

/**
 * Durdurma hunisinin **sırası** — tek gövde, üç çağıran (`PlaybackService.stopFunnel`:
 * oynatıcıdan çıkış, uygulamanın arka plana düşmesi, görev listesinden silme).
 *
 * | Adım | İş | Neden bu sırada |
 * |---|---|---|
 * | 1. [recordPosition] | konum yazılır, diskte düşürülür | oynatıcı **hâlâ READY**: `write(READY)` → `Position`. `stop()`'tan **sonra** yazılsaydı IDLE → `Skip`, yani her normal çıkışta ≤10 sn kayıp |
 * | 2. [stopPlayer] | `stop()` + `clearMediaItems()`, kuyruk boşalır | medya yoksa bildirim de yok |
 * | 3. [teardown] | kalite/arıza yayını kapanır, `stopForeground`, `stopSelf` | bildirim foreground servisin malı |
 *
 * Sıra upstream'lerle aynı (`AbstractPlayerService.kt:493-522`): **önce konum, sonra `stop()`**.
 * Karar tablosu `StopFunnelTest` — istemci dizisi ([StopSequence]) + bu huni + gerçek
 * [PlaybackResumePolicy] + gerçek [WatchStore] birlikte koşar, yani "normal çıkış konumu
 * kaydeder" cümlesi bir kopya üzerinde değil, üretimdeki parçaların dizisi üzerinde kanıtlanır.
 * Servis bir `MediaSessionService` olduğu için JVM'de kurulamıyor; sıra bu yüzden burada.
 */
class StopFunnel(
    private val recordPosition: () -> Unit,
    private val stopPlayer: () -> Unit,
    private val teardown: () -> Unit,
) {
    fun run() {
        recordPosition()
        stopPlayer()
        teardown()
    }
}
