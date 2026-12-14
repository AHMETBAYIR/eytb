/*
 * Kaynak: eytb (yeni dosya) — Flow'un `quickactions/QuickActionsViewModel.kt` (398 satır)
 * yerine geçer. **Sıfırdan yazıldı, çünkü Flow'un dosyası kopyalanamaz:** içinde Hilt
 * enjeksiyonu, Room veritabanı, oynatma listeleri, abonelik/bildirim deposu, beğeni
 * geri bildirimi, oynatma kuyruğu ve indirme kuyruğu var — hepsi eytb'de **yok** olan
 * özellikler (ADR-0005 §"Fork değil, vendoring": veri katmanı ithal edilmez).
 *
 * Bizim karşılığımız tek bir sınıf: eylemleri [AppContainer]'a bağlar, geri bildirimi
 * [QuickActionMessage] olarak yayınlar, indirme istemini kabuğa (`QuickActionsHost`)
 * devreder.
 *
 * ## Geçmişten kaldır **yok**
 *
 * Kopyalanan menüde "geçmişten kaldır" satırı vardı (Flow'da `ResumeStore.clear`).
 * eytb'de geçmiş silme **yalnız ebeveynin** işi (ticket 20; `AppContainer.deleteHistory`
 * ebeveyn ekranından çağrılıyor). Çocuğun gördüğü bir menüye o satırı koymak, ürün
 * kararını arayüzden delmek olurdu — o yüzden satır, geri alma türü ve bu sınıftaki
 * metotlar **hiç yazılmadı**. Geçmiş durumu yine okunuyor değil: bu sınıf
 * [dev.eytb.playback.WatchStore]'a hiç dokunmuyor.
 *
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.quickactions

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.eytb.AppContainer
import dev.eytb.DownloadOptionsKey
import dev.eytb.DownloadStatus
import dev.eytb.download.DownloadSpec
import dev.eytb.gate.DownloadOption
import dev.eytb.gate.VideoSummary
import dev.eytb.policy.VideoId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

/** Flow: `utils.youtubeWatchUrl`. Tek satır; ayrı bir yardımcı dosya açmadık. */
fun youtubeWatchUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

/**
 * A video menu's actions, bound to the app's single dependency graph.
 *
 * ## Neden `QuickActionsViewModel` değil
 *
 * Flow'un menüsü bir `ViewModel`e bağlı: Room, Hilt, oynatma listesi, abonelik deposu.
 * eytb'de bunların hiçbiri yok; kopyalanacak kısım olsaydı veri katmanını da birlikte
 * getirirdi — ADR-0005'in açıkça yasakladığı şey. Burada menü yalnızca üç şey yapıyor:
 * indirme iste (hat `:download`ta), bağlantı kopyalandı bildirimi, ve "kanala git" için
 * çağırana haber vermek.
 *
 * `ResumeStore` (bu ağaçta [dev.eytb.playback.WatchStore]) **bilinçli olarak bağlanmadı**:
 * tek geçmiş eylemi "geçmişten kaldır"dı ve o eylem ebeveynin yetkisinde (ticket 20).
 *
 * @param container tek bağımlılık grafiği; indirme yüzeyi oradan okunuyor.
 */
@Stable
class VideoQuickActionsState(
    private val container: AppContainer,
) {

    /**
     * İndirme popup'ının konusu. `null` = kapalı.
     *
     * Akış Flow'dakiyle aynı: menüde "indir"e basılır, menü kapanır, **kabuk** popup'ı
     * açar (`QuickActionsHost`). Popup'ı menünün içine gömmek, modal üstüne modal açar.
     */
    var downloadPrompt: VideoSummary? by mutableStateOf(null)
        private set

    private val _messages = MutableSharedFlow<QuickActionMessage>(extraBufferCapacity = 4)

    /** Kabuktaki snackbar'ın okuduğu geri bildirimler. */
    val messages: SharedFlow<QuickActionMessage> = _messages.asSharedFlow()

    // ------------------------------------------------------------------ indirme

    fun requestDownload(video: VideoSummary) {
        downloadPrompt = video
    }

    fun dismissDownload() {
        downloadPrompt = null
    }

    /**
     * Diskteki durum. Dosya okur; **IO**'da çağrılmalı (`produceState` / `LaunchedEffect`).
     *
     * "İndirildi" bir *istek* değil, diskteki kaydın hâlidir: aynı videoyu iki kez indirmek
     * yok (ticket 27), o yüzden menüdeki etiket de buradan geliyor.
     */
    suspend fun statusOf(videoId: VideoId): DownloadStatus =
        withContext(Dispatchers.IO) { container.downloadStatus(videoId) }

    /**
     * İndirme planı — **kapıdan**: `DownloadRuntime.planWith` → `GatedContentSource.streams`.
     * Kanal allowlist'ten çıkarıldıysa `ContentDenied` fırlar ve popup "indirilemez"
     * gösterir; tek bayt inmez. Ağ + extraction (ölçüldü: 1.6–1.9 s), bu yüzden IO'da.
     *
     * @param optionId popup'ta seçilen satırın kimliği (`video-137`, `audio-140`); `null` =
     *   kaynak seçimini sor. Kimlik servis içinde **yeniden** çözülür.
     */
    suspend fun planOf(videoId: VideoId, optionId: String? = null): DownloadSpec =
        withContext(Dispatchers.IO) { container.downloadPlan(videoId, optionId) }

    /**
     * İndirme popup'ının seçenek listesi — **kapıdan** (ticket 33).
     *
     * Boş liste: canlı yayın (indirilecek akış yok) ya da kapı reddi. İkisi de "indirilecek
     * bir şey yok" demek; ayrımı popup gerekirse plan çözerek yapar.
     *
     * Listenin içeriği **tavana bağlı** (ticket 48): tavan 720p iken 1080p satırı hiç yok.
     * Tavan değişince listenin tazelenmesi popup'ın anahtarına bakıyor ([optionsKey]).
     */
    suspend fun optionsOf(videoId: VideoId): List<DownloadOption> =
        withContext(Dispatchers.IO) { container.downloadOptions(videoId) }

    /**
     * Popup'ın **tazelenme anahtarı** (ticket 48): kalite tavanı + allowlist revizyonu.
     *
     * `container.revision` bir Compose durumu: bu metot **kompozisyon sırasında** çağrıldığı
     * için okuma kaydedilir ve `bump()` (tavan/allowlist değişimi) yeniden hesaplamayı
     * tetikler. Kopyalanmış bir `Int` değil, canlı okuma — bkz. [DownloadOptionsKey].
     */
    fun optionsKey(): DownloadOptionsKey =
        DownloadOptionsKey.of(
            heightCap = container.streamHeightCap(),
            allowlistRevision = container.revision,
        )

    /**
     * Foreground servisi başlatır; indirme hattının tamamı `:download`ta kalır.
     *
     * @param optionId seçilen satırın **kimliği** — adres değil: servis onu kapıdan
     *   yeniden çözer (`DownloadService.EXTRA_OPTION_ID`).
     */
    fun startDownload(videoId: VideoId, optionId: String? = null) {
        container.startDownload(videoId, optionId)
    }

    // ---------------------------------------------------------------- geri bildirim

    fun announceLinkCopied() {
        _messages.tryEmit(QuickActionMessage(plainText = "Bağlantı kopyalandı"))
    }
}
