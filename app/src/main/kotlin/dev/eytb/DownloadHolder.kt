package dev.eytb

import dev.eytb.download.AndroidDownloads
import dev.eytb.download.DownloadProgressBoard
import dev.eytb.download.DownloadRuntime
import dev.eytb.download.DownloadService
import dev.eytb.download.DownloadSpec
import dev.eytb.download.DownloadState
import dev.eytb.download.HttpUrlRangeHttp
import dev.eytb.download.LocalLibrary
import dev.eytb.download.LocalPlaybackDecision
import dev.eytb.download.LocalPlaybackGate
import dev.eytb.gate.DownloadOption
import dev.eytb.policy.DenyReason
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId

/**
 * **İndirme yolu** (ticket 27 · 31 · 33) — `AppContainer`'ın indirme bölümü.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Bağımlılıkları
 * **kendisi kurmuyor**: `ContentSource`, saat, extractor ve profil deposu [AppContainer]'dan
 * geliyor. İkinci bir `ContentSource` ikinci bir kapı olurdu (ADR-0001).
 *
 * İndirme, oynatmayla aynı allowlist kararından geçer: `DownloadRuntime.Deps.content`
 * burada **kapılı** kaynak olarak veriliyor.
 */
internal class DownloadHolder(private val c: AppContainer) {

    /**
     * İndirme kütüphaneleri — **profil başına bir tane** (ADR-0006).
     *
     * Ayrı kök, ayrı defter (`.kitap.tsv`), ayrı `.part` dosyaları: "sil" ve "tümünü sil"
     * yalnız o çocuğun kopyalarına dokunur. Dosya adı video kimliği olduğu için paylaşılan
     * tek kök, iki profilin aynı videoyu indirmesinde tek dosyayı paylaştırırdı
     * (`:download/LibraryRoots` dosya başlığındaki gerekçe).
     *
     * Tembel: ilk erişim `install()` (kutu `init`'i) ya da indirme durumunu soran arayüz.
     * Aynı profil için **tek** örnek: ikinci bir `LocalLibrary` iki ayrı defter demek olurdu.
     * Kesinti toparlaması ([LocalLibrary.recover]) ve yarım dosya süpürmesi
     * ([LocalLibrary.sweep]) kütüphane ilk açıldığında bir kez.
     */
    private val libraries = HashMap<ProfileId, LocalLibrary>()

    /** İndirme başına "bu indirme oynatılabilir mi" — kütüphane başına bir tane. */
    private val localGates = HashMap<ProfileId, LocalPlaybackGate>()

    /**
     * **Canlı** indirme ilerlemesi (ticket 27). Defter durumu tutar, ilerlemeyi tutmaz;
     * arayüzün `%42`yı okuyabildiği tek yer bu tahta (`:download/DownloadProgressBoard`).
     *
     * Tek örnek: `DownloadService` aynı anda tek iş çalıştırıyor, yani tek tahta yeter.
     * Profiller arasında paylaşılması bilinçli — satır zaten yalnız **aktif** profilin
     * defterinden geliyor, başka profilin ilerlemesi listeye girmiyor.
     */
    private val progress = DownloadProgressBoard()

    /** Aktif profilin (ya da verilen profilin) indirme kütüphanesi. Diske dokunur: **IO**'da. */
    fun library(profile: ProfileId = c.store.activeProfileId()): LocalLibrary =
        synchronized(libraries) {
            libraries.getOrPut(profile) {
                LocalLibrary(AndroidDownloads.profileRoot(c.context, profile)).also { library ->
                    library.ensure()
                    // **Açılış toparlaması** (parite planı P4): süreç ölümünden kalan
                    // `DOWNLOADING`/`MUXING` satırları `FAILED` + "kesintiye uğradı" olur;
                    // yarım dosya ya sürdürülür ya **hemen** süpürülür — asılı satır kalmaz.
                    val recovered = library.recover()
                    if (recovered.isNotEmpty()) {
                        android.util.Log.i(
                            "EytbApp",
                            "kesintiden kurtarılan indirme: ${recovered.map { "${it.videoId.value}=${it.state}" }}",
                        )
                    }
                    val swept = library.sweep()
                    if (swept.isNotEmpty()) {
                        android.util.Log.i("EytbApp", "süpürülen yarım indirme: ${swept.map { it.name }}")
                    }
                }
            }
        }

    /**
     * Bir indirmenin oynatılabilirlik kapısı — kütüphane başına, motor her kararda tazen
     * (`LocalPlaybackGate` KDoc'u). Arayüz bununla "kanal çıktı mı" sorusunu **karar**
     * olarak soruyor; listeyi süzen şey [rows].
     */
    fun gate(profile: ProfileId = c.store.activeProfileId()): LocalPlaybackGate =
        synchronized(localGates) {
            localGates.getOrPut(profile) {
                LocalPlaybackGate(
                    engine = { c.engine() },
                    library = library(profile),
                    log = { message -> android.util.Log.i("EytbApp", message) },
                )
            }
        }

    /**
     * İndirme hattının **ürün** bağı (ticket 31). `DownloadService`ı sistem kurduğu için
     * bağımlılıkları ona kurucu argümanla geçilemez; `DownloadRuntime` bu yüzden var.
     *
     * Kritik olan [DownloadRuntime.Deps.content]'in **kapılı** kaynak olması: indirme,
     * oynatmayla aynı allowlist kararından geçer (ADR-0001). Burada `content` alanı
     * veriliyor, yani `GatedContentSource`.
     *
     * Uygulamaya özel kök dizin: depolama izni istemez (`:download/AndroidDownloads`),
     * [LocalLibrary.recover]/[LocalLibrary.sweep] açılışta asılı satırları ve yarım dosyaları
     * toparlar.
     *
     * ## Neden profil değişiminde **yeniden** kuruluyor
     *
     * `Deps`, aktif profilin kütüphanesini ve kapısını taşıyor (ADR-0006: indirme bir
     * profile ait). Kurulum yapılmasaydı yeni profilin çocuğu bir indirme başlattığında
     * kayıt **eski** profilin defterine yazılırdı. Süren bir iş etkilenmez: `DownloadService`
     * kuyruğa alırken `Deps`i yakalıyor (`planWith`).
     */
    fun install() {
        val active = library()
        DownloadRuntime.install(
            DownloadRuntime.Deps(
                content = c.content,
                library = active,
                gate = gate(),
                // İndirme hattı da aynı bayrağın arkasında: çevrimdışı testte indirme
                // dakikalarca beklemesin, ilk aralık isteğinde anında düşsün.
                http = Offline.rangeHttp(HttpUrlRangeHttp()),
                freeBytes = { AndroidDownloads.freeBytes(active.root) },
                progress = progress,
            ),
        )
    }

    /**
     * Diskteki durum. Dosya okur (`.kitap.tsv`), **IO**'da çağrılmalı.
     *
     * Aynı video iki kez indirilmez kuralı burada değil `DownloadService.enqueue`'da; burası
     * yalnızca arayüzün "İndirildi" diyebilmesi için durumu söylüyor.
     */
    fun status(videoId: VideoId): DownloadStatus = DownloadStatus.of(library().get(videoId))

    /**
     * Bir videonun indirme planı — **kapıdan**: `DownloadRuntime.planWith` →
     * `GatedContentSource.streams`. Kanal allowlist'te değilse `ContentDenied` fırlar ve
     * indirme hiç başlamaz. Ağ + extraction; **IO**'da çağrılmalı (ölçüldü: 1.6–1.9 s).
     *
     * @param optionId popup'ta seçilen satırın kimliği (`video-137`, `audio-140`); kimlik
     *   burada **yeniden** çözülüyor, yani liste bir izin belgesi değil (ticket 33).
     */
    fun plan(videoId: VideoId, optionId: String? = null): DownloadSpec =
        DownloadRuntime.plan(videoId, optionId)

    /**
     * İndirme seçenekleri — **kapıdan** (`GatedContentSource.downloadOptions` → `streams`).
     *
     * **Ağ isteği var** (extraction), yani `Dispatchers.IO`. Ret durumunda liste boş döner:
     * popup satır çizmez ve indirme başlamaz.
     */
    fun options(videoId: VideoId): List<DownloadOption> = c.content.downloadOptions(videoId)

    /**
     * İndirmeyi başlatır: ön plan servisi (`dataSync`) indirir, kaydeder.
     *
     * Çözümleme **servis içinde** yeniden ve yine kapıdan yapılır; buradaki plan yalnızca
     * arayüzün ne göstereceğini bilmesi için. Böylece arayüz ile hat arasında "kimin
     * çözdüğü" çelişkisi olamaz.
     *
     * @param optionId seçilen satırın **kimliği**; servis onu kapıdan yeniden çözer.
     */
    fun start(videoId: VideoId, optionId: String? = null) {
        runCatching { DownloadService.start(c.context, videoId, optionId) }
            .onFailure { error ->
                // Arka plandan başlatma yasağı (API 31+) buraya düşer: kullanıcı dokunuşuyla
                // çağrıldığı için normalde olmaz, ama sessizce yutulmaz.
                android.util.Log.w("EytbApp", "indirme servisi başlatılamadı", error)
            }
    }

    /**
     * Süren indirmeyi iptal eder. `.part` dosyaları **korunur** ve satır `QUEUED`'a döner
     * (`:download/DownloadPipeline` `Stop.CANCEL`), yani "devam et" ile sürdürülebilir.
     */
    fun cancel() {
        runCatching { DownloadService.cancel(c.context) }
            .onFailure { android.util.Log.w("EytbApp", "indirme iptal edilemedi", it) }
        progress.clearAll()
    }

    /**
     * Tek indirmeyi siler: dosya(lar) + defter satırı. **Yetki değil, yer politikası**
     * (ADR-0001: asıl güvence kapı). Süren bir indirmeyi silmek yarış üretir — arayüz bunu
     * `DownloadRow.canDelete` ile engelliyor.
     */
    fun delete(videoId: VideoId): Boolean {
        progress.clear(videoId)
        return library().delete(videoId)
    }

    /**
     * Aktif profilin **bütün** indirmelerini siler; silinen satır sayısını döndürür.
     *
     * **Süren** bir indirmenin altından dosya çekilmiyor — `DownloadRow.canDelete` ile aynı
     * kural: hat iki saniye sonra kaydı yeniden yazar, yani silinmiş satır geri gelirdi.
     * İptal ayrı bir eylem ([cancel]); "tümünü sil" onu kendiliğinden yapmaz.
     */
    fun deleteAll(): Int {
        val lib = library()
        val running =
            lib.all().map { it.videoId }.filterTo(HashSet()) { videoId ->
                progress.get(videoId)?.state?.let { it != DownloadState.QUEUED } == true
            }
        val ids = lib.all().map { it.videoId }.filterNot { it in running }
        progress.clearAll()
        return ids.count { lib.delete(it) }
    }

    /** Profil silme onayındaki sayı (ADR-0006: "ne kaybedileceğini sayıyla söyler"). */
    fun count(profile: ProfileId): Int = library(profile).all().size

    /**
     * **İndirilenler** sayfasının satırları (ticket 27). Diske dokunur: **IO**'da çağrılmalı.
     *
     * ## İzin geri alındıysa satır **yok**
     *
     * Kanal allowlist'ten çıkarıldığında o kanalın indirmeleri listeden **düşer** — kayıt
     * silinmez, gösterilmez (ticket 10'un "görünürlük" maddesi; `LocalLibrary.delete`
     * silmiyor, karar türetiliyor). Karar [LocalPlaybackGate]'te: aynı `PolicyEngine`, aynı
     * allowlist. Kanal geri eklendiğinde satır **kendiliğinden** geri gelir, yeniden indirme
     * olmadan.
     *
     * ## Neden oynatılabilirlik bayrağı taşınmıyor
     *
     * Liste "izinli olduğunu" iddia etmiyor: yalnızca izinli olanları **gösteriyor**.
     * Oynatma kararı yine `Screen.Player` → kapı'da veriliyor (ADR-0001). Bu sayfa yeni bir
     * oynatma yolu açmıyor.
     */
    fun rows(): List<DownloadRow> {
        val lib = library()
        val gate = gate()
        return lib
            .all()
            .mapNotNull { record ->
                val decision = gate.decide(record.videoId)
                val revoked =
                    decision is LocalPlaybackDecision.Refused &&
                        decision.reason == DenyReason.CHANNEL_NOT_ALLOWED
                if (revoked) return@mapNotNull null

                downloadRowOf(
                    record = record,
                    channelName =
                        channelDisplayName(c.channelName(record.channelId), record.channelId.value),
                    progress = progress.get(record.videoId),
                )
            }.sortedByDescending { it.dateMillis }
    }

    /**
     * **Silinmeyen ama gösterilmeyen** indirmeler — izni geri alınmış kanallar.
     *
     * Yalnızca teşhis için (debug köprüsü): "gizlendi, silinmedi" farkının sayısal kanıtı.
     * Arayüzde yüzeyi yok: çocuğun göreceği bir "erişim geri alındı" listesi, ADR-0001'in
     * görünürlük kuralının ikinci bir kopyasını yazmak olurdu.
     */
    fun hiddenCount(): Int {
        val lib = library()
        val gate = gate()
        return lib.all().count { record ->
            val decision = gate.decide(record.videoId)
            decision is LocalPlaybackDecision.Refused && decision.reason == DenyReason.CHANNEL_NOT_ALLOWED
        }
    }

    /** İndirme dizini + bellekteki kütüphane/kapı/ilerleme kayıtları (ticket 27). */
    fun forgetProfile(id: ProfileId) {
        val downloadRoot = library(id).root
        synchronized(libraries) { libraries.remove(id) }
        synchronized(localGates) { localGates.remove(id) }
        progress.clearAll()
        if (downloadRoot.exists() && !downloadRoot.deleteRecursively()) {
            android.util.Log.w("EytbApp", "profil indirmeleri silinemedi: $downloadRoot")
        }
    }
}
