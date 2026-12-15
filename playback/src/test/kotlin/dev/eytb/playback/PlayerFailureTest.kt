package dev.eytb.playback

import androidx.media3.common.PlaybackException
import dev.eytb.gate.ContentDenied
import dev.eytb.gate.VideoOption
import dev.eytb.policy.DenyReason
import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Oynatma arızasının **ekran metnine** eşlenmesi (ticket 40).
 *
 * Sınanan değişmezler — dördü de ticket'ın kabul maddesi:
 * 1. ağ yok → "İnternet yok" + çalışan bir "Tekrar dene",
 * 2. kodek reddi → bir **alt** kalite önerilir; alt basamak yoksa öneri **uydurulmaz**,
 * 3. politika reddi ile oynatma hatası **iki ayrı değer**: `Refused` bu tabloya hiç girmez,
 * 4. "tekrar dene" yeni bir hazırlama nesli açar, yani bayat sonucu düşürür.
 *
 * Eşleme saf: girdi tamsayı + ad, çıktı veri sınıfı. `PlaybackService` bir
 * `MediaSessionService` olduğu için JVM'de koşamıyor; kararın tamamı bu yüzden
 * [PlayerFailures] içinde ve test üretimde koşan fonksiyonun aynısını çağırıyor.
 */
class PlayerFailureTest {

    /**
     * **Ağ katmanı sahtesi** — «uçak modu» yerine test.
     *
     * Cihazın radyosuna dokunmak cihazın sahibini de (ve agent'ın kendi bağlantısını da)
     * keser. Çevrimdışı durum bu yüzden `streams()` çağrısının içinde sahteleniyor: gerçek
     * yol `HttpURLConnection` → `UnknownHostException`; burada aynı istisna, gerçek
     * sınıflandırıcı ve gerçek eşleme üzerinden karta kadar götürülüyor.
     */
    private class SahteAg {
        fun streams(): Nothing = throw java.net.UnknownHostException("www.youtube.com")
    }

    @Test
    fun `cevrimdisi hazirlama hata kartina duser`() {
        val hata = runCatching { SahteAg().streams() }.exceptionOrNull()
        // 1) Kapı/ağ sınıflandırıcısı: ağ yok (tek video hazırlama yolu bunu kullanır).
        val outcome = PlaybackErrorClassifier.classifyThrowable(hata!!)
        assertEquals(PlaybackOutcome.NetworkUnavailable, outcome)

        // 2) Ekran eşlemesi: aynı sonuç "İnternet yok" kartı + çalışan tek düğme.
        val failure = PlayerFailures.ofOutcome(outcome, hasDownloads = false)
        assertEquals(FailureKind.NO_NETWORK, failure?.kind)
        assertEquals("İnternet yok", failure?.title)
        assertEquals(FailureAction.Retry, failure?.action)
    }

    @Test
    fun `ag yokken tekrar dene gosterilir`() {
        listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT,
        ).forEach { code ->
            val failure = PlayerFailures.of(code, httpStatus = null, errorCodeName = "code-$code")

            assertEquals(FailureKind.NO_NETWORK, failure.kind, "errorCode=$code ağ arızası olmalı")
            assertEquals("İnternet yok", failure.title)
            // Düğme gerçekten yeniden hazırlamayı istemeli — "Tamam" demek çocuğu kilitler.
            assertEquals(FailureAction.Retry, failure.action)
            assertEquals("Tekrar dene", PlayerFailures.label(failure.action))
        }
    }

    @Test
    fun `ag yokken indirme varsa cevrimdisi ipucu verilir`() {
        val withDownloads = PlayerFailures.of(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            null,
            "x",
            hasDownloads = true,
        )
        val withoutDownloads = PlayerFailures.of(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            null,
            "x",
            hasDownloads = false,
        )

        assertTrue(
            withDownloads.hint.orEmpty().contains("İndirdiğin videolar"),
            "indirme varsa çevrimdışı seçenek söylenmeli: ${withDownloads.hint}",
        )
        assertEquals("Bağlantı gelince tekrar dene.", withoutDownloads.hint)
    }

    /** 2160 → 1080 → 720 gibi bir merdivende "bir alt" **hemen altındaki** basamaktır. */
    private val merdiven = listOf(
        VideoOption(id = "video-313", height = 2160, codec = "vp9", bitrate = 20_000_000),
        VideoOption(id = "video-299", height = 1080, codec = "avc1", bitrate = 6_000_000),
        VideoOption(id = "video-136", height = 720, codec = "avc1", bitrate = 3_000_000),
        VideoOption(id = "video-18", height = 360, codec = "avc1", bitrate = 700_000),
    )

    @Test
    fun `kodek hatasinda alt kalite onerilir`() {
        val lower = PlayerFailures.nextLowerOption(merdiven, selectedOption = "video-299")
        assertEquals("video-136", lower?.id)

        listOf(
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        ).forEach { code ->
            val failure = PlayerFailures.of(code, null, "code-$code", lowerOption = lower)

            assertEquals(FailureKind.CODEC_UNSUPPORTED, failure.kind, "errorCode=$code kodek olmalı")
            assertEquals("Bu cihaz bu videoyu oynatamıyor", failure.title)
            assertEquals(FailureAction.TryLowerQuality(lower!!), failure.action)
            assertEquals("Bir alt kalite dene", PlayerFailures.label(failure.action))
        }
    }

    @Test
    fun `alt kalite yoksa oneri uydurulmaz`() {
        // En alt basamak zaten seçili: daha aşağısı yok.
        assertNull(PlayerFailures.nextLowerOption(merdiven, selectedOption = "video-18"))
        // Tek basamaklı liste: "alt kalite" diye aynı kaynağı önermek sessiz bir döngü olurdu.
        assertNull(
            PlayerFailures.nextLowerOption(
                listOf(VideoOption("video-18", 360, "avc1", 700_000)),
                selectedOption = "video-18",
            ),
        )
        assertNull(PlayerFailures.nextLowerOption(emptyList(), selectedOption = null))

        val failure = PlayerFailures.of(
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            null,
            "x",
            lowerOption = PlayerFailures.nextLowerOption(merdiven, "video-18"),
        )
        assertEquals(FailureKind.CODEC_UNSUPPORTED, failure.kind)
        assertEquals(FailureAction.Retry, failure.action, "alt basamak yoksa yalnız \"Tekrar dene\"")
        assertEquals("Tekrar dene", PlayerFailures.label(failure.action))
    }

    @Test
    fun `secili kalite bilinmiyorsa en dusuk basamak denenir`() {
        // Kaynak kendi seçimini yaptı (`selectedOption = null`): hangi basamağın patladığı
        // bilinmiyor. En düşük basamak bir tahmin, ama döngü üretmez (bir sonraki turda
        // `selectedOption` sabitlenir ve öneri kalmaz).
        assertEquals("video-18", PlayerFailures.nextLowerOption(merdiven, null)?.id)
    }

    @Test
    fun `politika reddi ile oynatma hatasi karismaz`() {
        val denied = PlaybackErrorClassifier.classifyThrowable(
            ContentDenied(VideoId("jNQXAC9IVRw"), DenyReason.CHANNEL_NOT_ALLOWED),
        )
        assertIs<PlaybackOutcome.Refused>(denied)

        // Ret kartı **başka** bir bileşendir: hata tablosu reddi hiç üretmez (null döner),
        // yani "izin yok" cümlesi oynatma hatası kartından çıkamaz.
        assertNull(PlayerFailures.ofOutcome(denied), "ret, oynatma hatası kartına düşmemeli")
        assertNull(PlayerFailures.ofOutcome(PlaybackOutcome.Prepared("jNQXAC9IVRw", SourcePath.DASH_MERGED)))

        // Teknik arıza ise kendi tipini üretir ve bu tipin hiçbir üyesi "izin" demez.
        val technical = PlayerFailures.ofOutcome(
            PlaybackOutcome.Unavailable("manifest/konteyner çözülemedi"),
        )
        assertEquals(FailureKind.STREAM_UNRESOLVED, technical?.kind)
        assertEquals("Video şu an açılamıyor", technical?.title)
        // Metinler ayrık: biri izin cümlesi ("izinli kanallarda yok"), öteki oynatma cümlesi.
        assertFalse(technical!!.title.contains("izin", ignoreCase = true))
        assertTrue(technical.detail.isNotBlank(), "teknik ayrıntı loga taşınır")
        assertFalse(technical.detail == technical.title, "teknik ayrıntı ekran metni değildir")

        // Ve hiçbir Media3 kodu "ret" üretemez: tür kümesi yalnız üç teknik türden oluşur.
        val kinds = listOf(-4, -102, -105, -110, 1004, 2003, 4003, 6001, 7001).map {
            PlayerFailures.of(it, httpStatus = 403, errorCodeName = "x").kind
        }
        val allowed = setOf(
            FailureKind.NO_NETWORK,
            FailureKind.STREAM_UNRESOLVED,
            FailureKind.CODEC_UNSUPPORTED,
        )
        assertTrue(kinds.all { it in allowed })
        assertTrue(FailureKind.entries.toSet() == allowed, "ret türü eklenirse bu test kırılır")
    }

    @Test
    fun `tekrar dene nesli artirir`() {
        val generation = PrepareGeneration()

        // 1) Oynatma kuruldu; "tekrar dene"nin artıracağı nesil bu.
        val ilk = generation.begin()

        // 2) Oynatıcı hata verdi, kart "Tekrar dene" gösteriyor.
        val failure = PlayerFailures.of(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            null,
            "x",
        )
        assertEquals(FailureAction.Retry, failure.action)

        // 3) Dokunuş → `ACTION_PREPARE` → servis yeni nesil açar (oynatıcı **yeniden
        //    kurulmaz**, yalnız kaynak yeniden çözülür).
        val tekrar = generation.begin()

        assertEquals(ilk + 1, tekrar, "tekrar dene nesli artırmalı (log: nesil=)")
        assertFalse(generation.isCurrent(ilk), "eski hazırlamanın sonucu bayat: yüklenmemeli")
        assertTrue(generation.isCurrent(tekrar))
    }

    /**
     * YouTube oturum doğrulaması istediğinde kart **ayrı** ipucu gösterir; genel "açılamıyor"
     * ipucuyla karışmaz (saha raporu: bir kanalın videoları `LOGIN_REQUIRED`).
     */
    @Test
    fun `sign-in required kart metni genel arizadan ayri`() {
        val signIn = PlayerFailures.ofOutcome(PlaybackOutcome.SignInRequired("oturum: LOGIN_REQUIRED"))
        assertEquals("Bu video şu an açılamıyor", signIn!!.title)
        assertTrue(
            signIn.hint!!.contains("oturum doğrulaması"),
            "ipucu YouTube'un oturum istediğini söylemeli: ${signIn.hint}",
        )
        assertEquals(FailureKind.STREAM_UNRESOLVED, signIn.kind)
        assertEquals(FailureAction.Retry, signIn.action)

        val generic = PlayerFailures.ofOutcome(PlaybackOutcome.Unavailable("x"))
        assertTrue(generic!!.hint!!.contains("Kaynağa ulaşılamadı"))
    }
}
