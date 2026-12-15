package dev.eytb.playback

import androidx.media3.common.PlaybackException
import dev.eytb.gate.VideoOption

/**
 * Oynatma arızasının **çocuğa gösterilebilir** hâli (ticket 40).
 *
 * ## Neden `PlaybackOutcome` değil de ayrı bir tip
 *
 * [PlaybackOutcome] *hazırlama* sonucudur: kaynak kapıdan geçti mi, çözüldü mü? Oynatıcı
 * doğduktan **sonra** gelen arızalar (ağ koptu, kodek reddedildi) o üçlüye girmez ve bugüne
 * kadar yalnız loglanıyordu — çocuk siyah ekrana bakıyordu (denetim `audit-v1.md` §4,
 * "SESSİZ" hücresi).
 *
 * Bu tipin tek işi **ekranda ne yazacağına** karar vermek:
 *
 * | Tür | Başlık | Düğme |
 * |---|---|---|
 * | [FailureKind.NO_NETWORK] | İnternet yok | Tekrar dene |
 * | [FailureKind.STREAM_UNRESOLVED] | Video şu an açılamıyor | Tekrar dene |
 * | [FailureKind.CODEC_UNSUPPORTED] | Bu cihaz bu videoyu oynatamıyor | Bir alt kalite dene |
 *
 * ## Sınırlar (ticket'ın kuralları)
 *
 * 1. **Asla ret değil.** [PlaybackOutcome.Refused] burada yok; bu tipin hiçbir üyesi
 *    "izin yok" demez. Politika reddi ret kartında kalır (`DenyTexts.kt`), yani ebeveyn
 *    iki kartı bakışta ayırır — bu yüzden ayrı bileşen ve ayrı kelimeler.
 * 2. **Teknik metin ekrana çıkmaz.** [PlayerFailure.detail] yalnız loga gider;
 *    `title`/`hint` Türkçe ve teknik olmayan dildedir.
 * 3. **Android'siz.** Girdi tamsayı + ad; `PlaybackException` sabitleri Media3'ün
 *    kendisinden okunur (elle yazılmış sayı yok). Kural JVM testinde kanıtlanır
 *    (`PlayerFailureTest`).
 *
 * ## Sayaç (ticket 77) — eski cümlenin yerine geçen kural
 *
 * Eskiden burada "oynatıcı hatası geçmişe de denetim kaydına da yazılmaz, log satırı yeter"
 * yazıyordu. Artık **yalnız tür sayılıyor**: [FailureKindCounter] üç değerin
 * ([FailureKind.NO_NETWORK], [FailureKind.STREAM_UNRESOLVED], [FailureKind.CODEC_UNSUPPORTED])
 * kaç kez olduğunu **yerel** olarak, **kayan 7 günlük** pencerede tutar (`:app` tarafında
 * `SharedPreferences`'a yazılır; süreç ölürse sayı kaybolmaz). Video kimliği, kanal, başlık,
 * serbest metin **yok**: sayaç "bu hafta 3 kez kodek hatası" cümlesini kurar, "hangi video"
 * sorusunu kurmaz.
 *
 * **Hâlâ denetim kaydı değil.** Denetim kaydı ([dev.eytb.gate.DenialRecorder]) bir **kapı
 * kararını** yazar: kim, hangi video, hangi gerekçe. Buradaki tür ise kapı kararı değil,
 * **cihazın o anki hâli**dir (ağ yok, akış gelmedi, kodek yetersiz) — kapı hiç konuşmadı.
 * İkisini aynı kayda koymak, "izin verilmeyen deneme" ile "kodek çözemedi"yi aynı listeye
 * yazar ve veliye yalan söylerdi; bu yüzden sayaç ayrı ve dar bir depoda yaşar.
 * Geçmişe de yazılmaz: geçmiş "ne izlendi"dir, bu "ne bozuldu"dur.
 */
enum class FailureKind {
    /** Ağ yok / zaman aşımı. Yeniden denemek anlamlı. */
    NO_NETWORK,

    /** Akış çözülemedi: bozuk manifest, 403/410 (imzanın ömrü bitti), bilinmeyen arıza. */
    STREAM_UNRESOLVED,

    /** Kodek basamağı bu cihaz için ağır. Bir alt kalite denenebilir. */
    CODEC_UNSUPPORTED,
}

/**
 * Hata kartındaki **tek** baskın eylem. Kartın tek düğmesi olur: iki düğme, çocuğa
 * "hangisi doğru" diye sordururdu.
 */
sealed interface FailureAction {
    /** Aynı videoyu yeniden hazırla ([PlayerFailures] → `PrepareGeneration.begin()`). */
    data object Retry : FailureAction

    /** Bir **alt** kalite basamağıyla yeniden hazırla (ticket 28 seçenek kimliği). */
    data class TryLowerQuality(val option: VideoOption) : FailureAction
}

/**
 * Ekrana basılacak tek arıza.
 *
 * @param title çocuğun ilk okuduğu satır ("İnternet yok").
 * @param hint tek satırlık açıklama; `null` = başlık yeterli.
 * @param action tek düğmenin işi.
 * @param detail **yalnız log** için teknik ayrıntı; ekranda asla görünmez.
 */
data class PlayerFailure(
    val kind: FailureKind,
    val title: String,
    val hint: String?,
    val action: FailureAction,
    val detail: String,
)

/**
 * `PlaybackException` kodları → [PlayerFailure]. Saf fonksiyonlar, tek gerçek tablo.
 *
 * Kod grupları bilinçli olarak [PlaybackErrorClassifier] ile **aynı**: ikisi de aynı
 * gerçeğe bakar (ağ mı, akış mı, kodek mi), ama biri log/sonuç üretir, öteki ekran metni.
 * Kod listesini iki yerde tutmak riskli olurdu; bu yüzden burada da Media3 sabitleri
 * kullanılıyor ve ayrışma `PlayerFailureTest` ile sınanıyor.
 */
object PlayerFailures {

    /**
     * Kartın üstündeki küçük etiket — **ret kartında yoktur**.
     *
     * Ayrım ebeveynin ilk okuduğu satırda bitmeli: "Oynatma sorunu" = teknik arıza,
     * ret kartı ise "Bu video izinli kanallarda yok" gibi bir **izin** cümlesi kurar.
     */
    const val LABEL: String = "Oynatma sorunu"

    /** Tek düğmenin yazısı — kart ile metin tablosu tek yerden okunsun. */
    fun label(action: FailureAction): String = when (action) {
        FailureAction.Retry -> "Tekrar dene"
        is FailureAction.TryLowerQuality -> "Bir alt kalite dene"
    }

    /**
     * Media3 hata kodu → arıza.
     *
     * @param lowerOption kodek arızasında denenecek **bir alt** basamak ([nextLowerOption]);
     *   `null` = daha alt basamak yok, yani düğme "Tekrar dene" olur.
     * @param hasDownloads çevrimdışıyken indirilmiş video var mı? Yalnız ağ arızasında
     *   ipucu metnini değiştirir.
     */
    fun of(
        errorCode: Int,
        httpStatus: Int?,
        errorCodeName: String,
        lowerOption: VideoOption? = null,
        hasDownloads: Boolean = false,
    ): PlayerFailure {
        // Teknik ayrıntı yalnız loga: ekranda "ExoPlaybackException" değil, Türkçe cümle var.
        val detail = "errorCode=$errorCodeName($errorCode) http=${httpStatus ?: "-"}"

        return when (errorCode) {
            // Ağ: yeniden denemek gerçekten işe yarayabilir.
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT,
            -> network(hasDownloads, detail)

            // Kodek: cihaz bu basamağı çözemiyor → kalite tavanını düşür.
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            -> codec(lowerOption, detail)

            // 403/410 (imzanın ömrü bitti), 404, bozuk manifest, bilinmeyen kodlar:
            // hepsi "kaynak gelmedi". Yeniden hazırlama **yeni** imzalı adres üretir,
            // yani "Tekrar dene" burada da anlamlı.
            //
            // `ERROR_CODE_PERMISSION_DENIED` (-4) ve `ERROR_CODE_PARENTAL_CONTROL_RESTRICTED`
            // (-105) de buraya düşer: adları "izin" gibi okunuyor ama bizim kapımızla
            // ilgisi yok (bkz. `PlaybackErrorClassifier`). Ret kartına **çevrilmezler**.
            else -> streamUnresolved(detail)
        }
    }

    /**
     * Hazırlama sonucu → arıza. `null` = gösterilecek hata yok.
     *
     * **Politika reddi `null` döner**: onun kartı ayrıdır (`DenyTexts.kt` + ret kartı).
     * Bu ayrım ticket'ın "iki kart karışmasın" kuralının kod karşılığıdır.
     */
    fun ofOutcome(
        outcome: PlaybackOutcome?,
        lowerOption: VideoOption? = null,
        hasDownloads: Boolean = false,
    ): PlayerFailure? = when (outcome) {
        null, is PlaybackOutcome.Prepared, is PlaybackOutcome.Refused -> null
        PlaybackOutcome.NetworkUnavailable -> network(hasDownloads, "oturum: ağ yok")
        is PlaybackOutcome.Unavailable -> streamUnresolved("oturum: ${outcome.detail}")
        is PlaybackOutcome.SignInRequired -> signInRequired("oturum: ${outcome.detail}")
    }

    /** Servise bağlanamadı (oturum kurulamadı) — teknik, ağ değil. */
    fun connectionFailed(detail: String): PlayerFailure =
        streamUnresolved("oturum bağlantısı: $detail")

    /**
     * Kodek arızasında denenecek **bir alt** basamak; yoksa `null`.
     *
     * Kural: seçili basamak biliniyorsa onun **hemen altındaki** yükseklik; bilinmiyorsa
     * (kaynağın kendi seçimi kullanıldı) listedeki **en düşük** basamak. En düşüğü seçmek
     * bir tahmin, ama döngü üretmez: yeniden hazırlama `selectedOption`'ı sabitler, bir
     * sonraki arızada artık alt basamak kalmaz ve düğme "Tekrar dene" olur — yani
     * kendiliğinden süren bir "kalite düşür" döngüsü yok.
     */
    fun nextLowerOption(options: List<VideoOption>, selectedOption: String?): VideoOption? {
        if (options.isEmpty()) return null
        val selected = options.firstOrNull { it.id == selectedOption }
            ?: return options.minByOrNull { it.height }
        return options.filter { it.height < selected.height }.maxByOrNull { it.height }
    }

    private fun network(hasDownloads: Boolean, detail: String) = PlayerFailure(
        kind = FailureKind.NO_NETWORK,
        title = "İnternet yok",
        // Çevrimdışıyken yapılabilecek **tek** şey indirilenleri izlemek; varsa onu söyle.
        hint = if (hasDownloads) {
            "İndirdiğin videolar internet olmadan da açılır."
        } else {
            "Bağlantı gelince tekrar dene."
        },
        action = FailureAction.Retry,
        detail = detail,
    )

    /**
     * YouTube bu video için oturum doğrulaması istiyor (bot kontrolü / "Please sign in").
     * Genel "açılamıyor"dan ayrı metin: çocuk "bozuk" değil "bu video açılmıyor" okusun ve
     * ebeveyn nedenini görsün. Sayaç türü değişmez (`STREAM_UNRESOLVED`).
     */
    private fun signInRequired(detail: String) = PlayerFailure(
        kind = FailureKind.STREAM_UNRESOLVED,
        title = "Bu video şu an açılamıyor",
        hint = "YouTube bu video için oturum doğrulaması istiyor; başka bir video dene.",
        action = FailureAction.Retry,
        detail = detail,
    )

    private fun streamUnresolved(detail: String) = PlayerFailure(
        kind = FailureKind.STREAM_UNRESOLVED,
        title = "Video şu an açılamıyor",
        hint = "Kaynağa ulaşılamadı; birazdan yeniden dene.",
        action = FailureAction.Retry,
        detail = detail,
    )

    private fun codec(lowerOption: VideoOption?, detail: String) = PlayerFailure(
        kind = FailureKind.CODEC_UNSUPPORTED,
        title = "Bu cihaz bu videoyu oynatamıyor",
        hint = if (lowerOption != null) {
            "Bir alt kalitede açılabilir."
        } else {
            "Bu videoda denenecek daha düşük kalite yok."
        },
        action = lowerOption?.let { FailureAction.TryLowerQuality(it) } ?: FailureAction.Retry,
        detail = detail,
    )
}
