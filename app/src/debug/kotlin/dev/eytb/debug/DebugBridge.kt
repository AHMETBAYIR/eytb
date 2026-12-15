package dev.eytb.debug

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import dev.eytb.AppContainer
import dev.eytb.EytbApplication
import dev.eytb.Offline
import dev.eytb.ParentStore
import dev.eytb.ResetPlan
import dev.eytb.ResetReport
import dev.eytb.auth.PinChangeResult
import dev.eytb.auth.PinHasher
import dev.eytb.gate.ChannelSummary
import dev.eytb.index.feed.isFresh
import dev.eytb.index.room.SearchState
import dev.eytb.index.room.VideoSearch
import dev.eytb.index.room.searchNote
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyDecision
import dev.eytb.policy.ProfileDeletion
import dev.eytb.policy.ProfileId
import dev.eytb.exitAfterReset
import dev.eytb.UiSink
import dev.eytb.index.TurkishFold
import java.io.File
import kotlin.math.roundToInt

/** Debug köprüsünün "feed" op'u: sıralamanın ilk kaç satırı JSON'a yazılıyor. */
private const val FEED_PROOF_ROWS = 30

/** `op ui` çıktısının bayt bütçesi (ticket 61): ekran görüntüsünün metin karşılığı. */
private const val UI_JSON_BUDGET = 1200

/**
 * `--es text true` bütçesi (ticket 69): düz metin düğümleri de yazılınca ağaç büyür.
 * Varsayılan modun sözleşmesi (≤1200 B) **değişmez** — ve bu modda kırpma **yok**: sınır
 * aşılırsa eksik liste yerine hata dönülür (sessiz kırpma "başlık yok" diye yanlış kanı üretir).
 */
private const val UI_TEXT_BUDGET = 3500

/** Etiket kırpma sınırı: feed kartları tek satırda 60+ karakter olabiliyor. */
/**
 * Etiket kırpma sınırı.
 *
 * 44 çok küçüktü: kart künyesi `başlık, kanal, tarih, süre` (ticket 68) bu sınırın
 * üstüne çıkıyor ve **tarih/süre kayboluyordu**. Üstelik kırpma sessizdi: `…` gören
 * ajan, uygulamanın kestiğini sanabilir (bir kez sanıldı). Sınır 80'e çıkarıldı ve
 * kırpılan düğüm `"cut":true` ile **açıkça** işaretleniyor.
 */
private const val UI_LABEL_MAX = 80

/** `--es match` modunda en çok kaç eşleşme yazılır (tekrar eden satırlar taşmasın). */
private const val UI_MATCH_LIMIT = 12

/**
 * API < 34 uyarısı süreç başına **bir kez** loglanır (her dump'ta spam yapmaz).
 * Uyarı herkese açık tek satır: "bu sürümde gönderen uid'i yok, kapı çalışamıyor".
 */
@Volatile
private var unknownSenderWarned = false

/**
 * **DEBUG ONLY — release'te yok.**
 *
 * Cihazda doğrulamayı tap'ten kurtaran köprü. Sorun şuydu: bir agent bir sayının doğru
 * olduğunu kanıtlamak için uygulamayı açıp düğmelere dokunuyor, koordinat ıskalıyor,
 * ekranı yeniden okuyor, tekrar deniyor — 41 araç çağrısı, tek bir sayı için.
 *
 * Buradan sonra doğrulama iki komut:
 * ```
 * adb shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op dump
 * adb shell cat /storage/emulated/0/Android/data/dev.eytb/files/debug/state.json
 * ```
 *
 * **`-n` (açık bileşen) zorunlu.** Cihazda ölçüldü (Android 16): yalnız aksiyonla gönderilen
 * örtük broadcast kuyruğa giriyor ama alıcıya **teslim edilmiyor** (`Enqueued … : 0`).
 * Açık bileşen verildiğinde anında çalışıyor. Bu aynı zamanda filtre eşleşmesine bağımlı
 * olmadığı için daha sağlam.
 *
 * **Taze kurulumdan sonra** uygulama "stopped" durumundadır ve hiçbir broadcast almaz;
 * ya bir kez açılmalı ya da `--include-stopped-packages` verilmelidir. Force-stop testinin
 * doğru sırası: `dump` → `am force-stop` → bir kez aç → `dump` → iki sayıyı karşılaştır.
 *
 * `dump` yan etkisizdir. Süreç ayakta değilse Android onu **başlatır**, yani çıktı
 * "açılışta geri yükleme"yi de kanıtlar — force-stop testinin ihtiyacı tam olarak bu.
 *
 * Neden burada, `app/src/main`'da değil: bu dosya yalnız `debug` varyantında derlenir,
 * dolayısıyla release APK'sında **hiçbir dışa açık yüzey** kalmaz. `exported="true"`
 * yalnız debug manifestinde tanımlı.
 *
 * **Gönderen kapısı (ticket 70).** Dışa açık olmak tek başına yeterli değildi: izin yoktu ve
 * cihazdaki her uygulama `op reset` / `op pin-change` / `op unallow` gönderebiliyordu. Artık
 * [onReceive] ilk iş olarak gönderenin uid'ini doğrular — yalnız **kabuk (2000)**, **kendi
 * uid'imiz** ve **kök (0)**. Reddedilen deneme tek satır loglanır ve **hiçbir şey yapılmaz**
 * (depoya, denetim kaydına dokunulmaz). API 34+ `getSentFromUid()` verir; altında platform
 * göndereni atfedemez → o sürümlerde köprü korumasızdır ve bu bir kez açıkça loglanır.
 */
class DebugBridge : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // İkinci bir `BuildConfig.DEBUG` kapısı yok ve gerekmiyor: bu sınıf yalnız
        // `debug` kaynak setinde derleniyor ve receiver yalnız `app/src/debug`
        // manifestinde tanımlı. Release APK'sında ne sınıf ne de niyet filtresi var.
        if (intent.action != ACTION) return

        // Gönderen kapısı (ticket 70) — `op` dispatch'inden **önce**, depoya dokunmadan.
        if (!senderAllowed(intent)) return

        val app = context.applicationContext as? EytbApplication ?: return
        val container = app.container
        if (container == null) {
            // Açılış geri yüklemesi sürüyor (tipik olarak ~100 ms). Diske dokunan bir yanıt
            // şimdi yazılsaydı **boş defter** raporlardı: "bugün 0 dk", yani yanlış sayı.
            // Hiç yazmamak doğru cevap: okuyan taraf dosyayı yok/eski görür.
            Log.w(TAG, "açılış geri yüklemesi bitmedi; dump yazılmadı")
            return
        }

        try {
            when (intent.getStringExtra("op")?.lowercase()) {
                "dump" -> respondDump(context, container)
                // **Tanılama makbuzu** (ticket 76 cihaz kanıtı). "Dışa aktar" düğmesinin
                // yaptığı işin **aynısını** yapar (tek üretici: `AppContainer.exportDiagnostics`)
                // ve sonucu sayıyla raporlar: kaç kayıt, kaç bayt, her sentinel dosyada kaç kez
                // geçiyor (hepsi 0 olmalı) ve redaksiyon raporu çöpe çevirmedi mi
                // (`producerAlive`). Tap gerekmez; sayı okunur.
                "diagnostics" -> {
                    val pending = goAsync()
                    Thread {
                        try {
                            val file = container.exportDiagnostics()
                            val digest = container.diagnosticsSummary()
                            val text = runCatching { file?.readText() }.getOrNull().orEmpty()
                            val needles =
                                listOf("SENTINEL", "googlevideo", "dQw4w9WgXcQ", "7f3aQqKANAL9c1b", "@example.com")
                            respond(
                                context,
                                container,
                                "{\"op\":\"diagnostics\",\"files\":${digest.fileCount}," +
                                    "\"seen\":${digest.totalSeen},\"export\":\"${esc(file?.name ?: "none")}\"," +
                                    "\"exportBytes\":${text.length},\"needles\":{" +
                                    needles.joinToString(",") { "\"${esc(it)}\":${text.split(it).size - 1}" } +
                                    "},\"producerAlive\":${text.contains("java.io.IOException")}," +
                                    "\"urlMask\":${text.contains("<url>")}}",
                            )
                        } catch (t: Throwable) {
                            respond(
                                context,
                                container,
                                "{\"op\":\"diagnostics\",\"error\":\"${esc(t.message ?: t.javaClass.simpleName)}\"}",
                            )
                        } finally {
                            pending.finish()
                        }
                    }.start()
                }
                // **Kasıtlı çökme** (ticket 74 cihaz kanıtı). Bu sınıf yalnız `debug` kaynak
                // setinde derleniyor ve receiver yalnız `app/src/debug` manifestinde tanımlı,
                // yani release APK'sinda bu kod **hiç yok** — ayrıca bir kapıya gerek yok.
                //
                // Arka plan thread'inde fırlatılır: ana thread'i kilitlemeden varsayılan
                // handler'a düşsün, `CrashRecorder` dosyayı yazsın, süreç ölsün. Mesajdaki
                // her sır ayrı bir biçimde: URL, video kimliği, kanal kimliği, e-posta, yol.
                // Cihaz kanıtı bunları **ayrı ayrı** grep'ler.
                "crash" -> {
                    val dir = dev.eytb.CrashRecorder.store(context).dir
                    respond(
                        context,
                        container,
                        "{\"op\":\"crash\",\"dir\":\"${esc(dir.absolutePath)}\"," +
                            "\"thread\":\"eytb-crash-probe\"}",
                    )
                    Thread(
                        {
                            throw IllegalStateException(
                                "kasıtlı çökme: https://rr3---sn-4g5e6nsl.googlevideo.com/videoplayback" +
                                    "?expire=1735689600&id=SENTINEL-ID&sig=SENTINEL-SIG44&pot=SENTINEL-POT" +
                                    " dQw4w9WgXcQ UC7f3aQqKANAL9c1bXyZ2mNx" +
                                    " SENTINEL@example.com /data/data/dev.eytb/files/SENTINEL.db",
                            )
                        },
                        "eytb-crash-probe",
                    ).start()
                }
                // **Dosya makbuzu** (ticket 74 cihaz kanıtı). `run-as` bu cihazda SELinux'a
                // takıldığı için sayılar **sürecin içinden** okunup dış depoya yazılıyor:
                // dosya boyutu, `×N` sayacı, kare sayısı ve her sırrın dosyada **kaç kez**
                // geçtiği. Raporun kendisi `/sdcard`'a kopyalanmaz — makbuz yalnız sayı ve
                // ilk okunur kareyi taşır.
                "crash-dump" -> {
                    val store = dev.eytb.CrashRecorder.store(context)
                    val needles =
                        listOf(
                            "SENTINEL",
                            "googlevideo",
                            "dQw4w9WgXcQ",
                            "UC7f3aQqKANAL9c1bXyZ2mNx",
                            "/data/data",
                            "@example.com",
                        )
                    val files =
                        store.files().joinToString(",") { f ->
                            val text = runCatching { f.readText() }.getOrDefault("")
                            val header = dev.eytb.crash.CrashReportText.readHeader(text)
                            val frames = text.lines().filter { it.trimStart().startsWith("at ") }
                            val leaks = needles.joinToString(",") { n -> "\"${esc(n)}\":${occurrences(text, n)}" }
                            val sample = frames.firstOrNull { it.contains(".kt:") }?.let { "\"sample\":\"${esc(it.take(90))}\"" } ?: "\"sample\":\"-\""
                            "{\"name\":\"${esc(f.name)}\",\"bytes\":${f.length()}," +
                                "\"count\":${header?.count ?: 0},\"leaks\":{$leaks}," +
                                "\"frames\":${frames.size},$sample}"
                        }
                    respond(
                        context,
                        container,
                        "{\"op\":\"crash-dump\",\"dir\":\"${esc(store.dir.absolutePath)}\"," +
                            "\"fileCount\":${store.files().size},\"files\":[$files]}",
                        file = "crash.json",
                    )
                }
                "ui" -> respondUi(context, container, intent)
                // ProbeActivity `exported="false"` (ticket 70): tek giriş bu op.
                "probe" -> respondProbe(context, container, intent)
                // **Bugünlük ek süre** (ADR-0030): `--es value <dk>` (1..240).
                "bonus" -> {
                    val minutes = intent.getStringExtra("value")?.toLongOrNull()
                    val ok = minutes != null && container.grantBonus(minutes)
                    respondDump(context, container, note = "bonus=${minutes ?: "-"} ok=$ok")
                }
                "budget" -> {
                    val raw = intent.getStringExtra("value")
                    val minutes = raw?.toLongOrNull()
                    container.store.saveBudget(minutes?.let(::Minutes))
                    respondDump(context, container, note = "budget=$raw")
                }
                // **Kanal tavanı** (ticket 24). `--es channel <id> --es value <dk>`;
                // value boş ya da `-` ise tavan **kaldırılır** (aynı gün yeniden açılır).
                //
                // Yön bilinçli: tavan koymak **daraltır** (fail-closed). Kaldırmak yeni bir
                // içerik izni açmıyor — kanal yine allowlist'te olmak zorunda, kapı yine tek
                // yol (ADR-0001); yalnız "tavan" ortadan kalkıp toplam bütçe kuralına dönüyor.
                // `budget` op'u zaten bundan güçlü, o yüzden bu op yeni bir yetki sınıfı açmıyor.
                "cap" -> {
                    val raw = intent.getStringExtra("channel")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"channel eksik\"}")
                    } else {
                        val value = intent.getStringExtra("value")?.trim()
                        val cleared = value.isNullOrBlank() || value == "-"
                        val minutes = if (cleared) null else value.toLongOrNull()?.let(::Minutes)
                        if (!cleared && minutes == null) {
                            respond(context, container, "{\"error\":\"value sayı değil\"}")
                        } else {
                            val ok = container.saveChannelCap(ChannelId(raw), minutes)
                            respond(
                                context,
                                container,
                                dump(
                                    container,
                                    note = "cap=$raw " + if (cleared) "kaldırıldı" else "=${minutes!!.value}" +
                                        " ok=$ok",
                                ),
                            )
                        }
                    }
                }
                "lock" -> {
                    // Arayüzün tek yolunu kullan: `unlocked` setter'ı private.
                    container.session.lock()
                    respondDump(context, container, note = "locked")
                }
                // "unlock" YOK: kilit yalnız PIN ile açılır. Test köprüsünün
                // güvenlik sınırını delmesi, köprünün kendisini riske atardı.
                //
                // "unallow" — **yalnızca izin alır**, izin vermez: allowlist'ten kanal
                // çıkarır. Köprünün içerik izni verme yetkisi olmaması bilinçli; kaldırma
                // yönü fail-closed, yani köprü asla kapıyı açmıyor (ADR-0001). Ticket 19'un
                // "kanal çıkarılınca satır kayboluyor" kanıtı bununla alınıyor, çünkü
                // ebeveyn ekranı PIN istiyor ve cihazdaki PIN bilinmiyor.
                "unallow" -> {
                    val raw = intent.getStringExtra("channel")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"channel eksik\"}")
                    } else {
                        container.removeChannel(ChannelId(raw))
                        respondDump(context, container, note = "unallow=$raw")
                    }
                }
                "allow" -> {
                    // Kanal allowlist'e eklenir; ad verilmezse id kullanılır.
                    val id = intent.getStringExtra("channel")
                        ?: return respond(context, container, "{\"error\":\"channel yok\"}")
                    val name = intent.getStringExtra("name") ?: id
                    val added = container.addChannel(ChannelSummary(ChannelId(id), name, null))
                    respondDump(context, container, note = "allow:$id ekledi=$added")
                }
                "pin" -> {
                    // **Fikstür**: PIN kaydını doğrudan yazar, ürün yolundaki zayıf-PIN
                    // kuralını **atlar**. Gerekçe somut: cihazın bilinen test PIN'i (111111)
                    // o kurala takılır ve test sonrası geri yazılması gerekir. Ürün yolunda
                    // böyle bir kapı yok — kurulum ([dev.eytb.AppContainer.completeSetup]) ve
                    // değiştirme ([dev.eytb.AppContainer.changePin]) `PinRules`'tan geçer.
                    val value = intent.getStringExtra("value")
                        ?: return respond(context, container, "{\"error\":\"value yok\"}")
                    installPinFixture(context, value)
                    // Nota PIN **değeri** yazılmıyor; kanıt kurulduğunu söyleyen satır.
                    respondDump(context, container, note = "pin kuruldu")
                }
                // **PIN değiştirme** (ticket 41) — `--es current … --es new … --es confirm …`.
                // Ürün yoluyla **aynı** fonksiyon ([AppContainer.changePin]): mevcut PIN
                // doğrulaması, deneme merdiveni ve zayıf PIN kuralı burada atlanamaz.
                // Nota yalnız sonuç yazılır — PIN değeri asla.
                "pin-change" -> {
                    val current = intent.getStringExtra("current")
                    val next = intent.getStringExtra("new")
                    val again = intent.getStringExtra("confirm")
                    if (current == null || next == null || again == null) {
                        respond(context, container, "{\"error\":\"current/new/confirm eksik\"}")
                    } else {
                        val result = container.changePin(current, next, again)
                        respondDump(context, container, note = "pin-change ${pinChangeNote(result)}")
                    }
                }
                // **Tüm veriyi sıfırla** (ticket 45). `--es confirm SIFIRLA` **zorunlu**:
                // yazılı onay kararı ürün yoluyla **aynı** ([ResetPlan.decide]); köprü onu
                // atlamıyor. Fail-closed: onay yok/yanlışsa hiçbir şey silinmez.
                //
                // Yön bilinçli: bu op **izin vermiyor**, yalnız siliyor. Sıfırlama sonrası
                // süreç biter ([exitAfterReset]): bellekteki kopyalar (defter, önbellek)
                // silinmiş veriyi geri yazmasın diye.
                "reset" -> {
                    when (val decision = ResetPlan.decide(intent.getStringExtra("confirm").orEmpty())) {
                        ResetPlan.Confirmation.Confirmed -> {
                            val report = container.resetAllData()
                            respond(context, container, resetJson(report))
                            exitAfterReset(delayMillis = 700)
                        }

                        is ResetPlan.Confirmation.Refused -> respond(
                            context,
                            container,
                            "{\"op\":\"reset\",\"deleted\":false,\"outcome\":\"reddedildi-onay\"," +
                                "\"expected\":\"${ResetPlan.CONFIRM_TEXT}\"}",
                        )
                    }
                }
                "window" -> {
                    // ADR-0029: `--es weekday "07:00-09:00,16:00-21:00" [--es weekend "08:00-22:00"]`
                    // çoklu/hafta sonu pencereler; yoksa eski `start=0700 end=2200` yolu.
                    val weekdayRaw = intent.getStringExtra("weekday")
                    val weekendRaw = intent.getStringExtra("weekend")
                    if (weekdayRaw != null || weekendRaw != null) {
                        val weekday =
                            dev.eytb.WindowCodec.decode(weekdayRaw ?: weekendRaw)
                        val weekend =
                            dev.eytb.WindowCodec.decode(weekendRaw ?: weekdayRaw)
                        val ok = container.saveWindows(weekday, weekend)
                        respondDump(
                            context,
                            container,
                            note = "windows weekday=${weekdayRaw ?: "-"} weekend=${weekendRaw ?: "-"} ok=$ok",
                        )
                    } else {
                        val st = intent.getStringExtra("start")?.toIntOrNull()
                        val en = intent.getStringExtra("end")?.toIntOrNull()
                        if (st == null || en == null) {
                            respond(context, container, "{\"error\":\"start/end yok (HHMM)\"}")
                        } else {
                            val ok = container.saveWindow(st / 100, st % 100, en / 100, en % 100)
                            respondDump(context, container, note = "window=$st-$en ok=$ok")
                        }
                    }
                }
                // **Görünüm** (ticket 17). `--es theme system|light|dark`,
                // `--es layout list|grid`, `--es thumb low|medium|high`, `--es datasaver on|off`.
                // Verilmeyen alan değişmez; dönen `dump` yazılanı gösterir.
                //
                // Neden köprüde: dört tercih de ebeveyn ekranında ve cihazdaki PIN bilinmiyor.
                // Yön bilinçli — bu op **içerik izni vermiyor**: tema/düzen/thumbnail/veri
                // tasarrufu yalnız görüntü ve parça seçimini **daraltıyor** (480p tavanı),
                // kapıya dokunmuyor (ADR-0001). `budget`/`subtitles` op'larıyla aynı sınıf.
                "appearance" -> {
                    val theme = intent.getStringExtra("theme")?.uppercase()
                    val layout = intent.getStringExtra("layout")?.uppercase()
                    val thumb = intent.getStringExtra("thumb")?.uppercase()
                    val saver = intent.getStringExtra("datasaver")?.lowercase()?.let {
                        when (it) {
                            "on", "true", "1" -> true
                            "off", "false", "0" -> false
                            else -> null
                        }
                    }
                    if (theme == null && layout == null && thumb == null && saver == null) {
                        respond(
                            context,
                            container,
                            "{\"error\":\"theme|layout|thumb|datasaver eksik\"}",
                        )
                    } else {
                        theme?.let { container.saveThemeMode(dev.eytb.AppTheme.fromName(it)) }
                        layout?.let { container.saveFeedLayout(dev.eytb.FeedLayout.fromName(it)) }
                        thumb?.let {
                            container.saveThumbnailQuality(dev.eytb.gate.ThumbnailQuality.fromName(it))
                        }
                        saver?.let { container.saveDataSaver(it) }
                        // `dump` Room'a dokunur (indeks/feed özeti); ana thread'de çağrılamaz
                        // ("Cannot access database on the main thread"). `respondDump`
                        // goAsync + Thread ile yazar (ölçüldü 2026-12-15: eski hâli her
                        // çağrıda bu istisnayı dönüyordu).
                        respondDump(
                            context,
                            container,
                            note = "appearance theme=$theme layout=$layout thumb=$thumb saver=$saver",
                        )
                    }
                }
                "flush" -> {
                    container.flushBudget("debug")
                    respondDump(context, container, note = "flushed")
                }
                // **Çevrimdışı bayrağı** (ticket 46) — `--es value on|off`.
                //
                // Neden köprüde: çevrimdışı davranışı test etmenin eski yolu **uçak
                // moduydu** ve o yol kendi kendini vuruyor — ajanın model bağlantısı da
                // ağdan geçtiği için radyo kapanınca ajan ölüyor, üstelik uçak modu açık
                // kalıp "ağ bozuk" diye yanlış teşhis doğuruyordu.
                //
                // Yön bilinçli: bu op **içerik izni vermiyor** ve allowlist'i, bütçeyi,
                // pencereyi değiştirmiyor; yalnız ağ katmanını **düşürüyor** (fail-closed
                // yönü — `budget`/`appearance` ile aynı sınıf, kapıya dokunmuyor:
                // ADR-0001).
                //
                // Kalıcı **değil** (bkz. `dev.eytb.Offline`): süreç ölünce bayrak ölür.
                // Açık unutulan kalıcı bir bayrak, uçak modunun düştüğü tuzağın aynısı
                // olurdu: "ağ bozuk" sanılır. Cevaba `offline` alanı yazılıyor ki bu
                // tuzak bir bakışta okunsun.
                // Tanıtım bayrağı (ticket 51, debug): `--es seen true|false`.
                // `false` yalnız tanıtımı yeniden görmek içindir; gerçek kullanıcı `op reset`
                // ile yapar. Değer yoksa hata döner — sessizce "true" varsaymak yanıltıcı olurdu.
                "intro" -> {
                    val raw = intent.getStringExtra("seen")?.lowercase()
                    val want = when (raw) {
                        "true", "1", "on" -> true
                        "false", "0", "off" -> false
                        else -> null
                    }
                    if (want == null) {
                        respond(context, container, "{\"error\":\"seen true|false değil\"}")
                    } else {
                        container.setIntroSeen(want)
                        respondDump(context, container, note = "intro.seen=$want")
                    }
                }
                "offline" -> {
                    val raw = intent.getStringExtra("value")
                    val want = offlineRequested(raw)
                    if (want == null) {
                        respond(context, container, "{\"error\":\"value on|off değil\"}")
                    } else {
                        Offline.enabled = want
                        respondDump(
                            context,
                            container,
                            note = "offline=" + if (want) "on" else "off",
                        )
                    }
                }
                // **Altyazı varsayılanı** (ticket 16). `--es value on|off`.
                //
                // Neden köprüde: tercih ebeveyn ekranında ve cihazdaki PIN bilinmiyor. Yön
                // bilinçli — bu op yalnız bir **görünüm/tercih** bayrağını çeviriyor; içerik
                // izni vermiyor, kapıya dokunmuyor (ADR-0001). `budget`/`cap` op'larıyla aynı
                // sınıf: test edilebilirlik için var, üründe yüzeyi yok.
                "subtitles" -> {
                    val value = intent.getStringExtra("value")?.lowercase()
                    val on = when (value) {
                        "on", "true", "1" -> true
                        "off", "false", "0" -> false
                        else -> null
                    }
                    if (on == null) {
                        respond(context, container, "{\"error\":\"value on|off olmalı\"}")
                    } else {
                        container.saveSubtitleDefaultOn(on)
                        respondDump(context, container, note = "subtitles.defaultOn=$on")
                    }
                }
                // **Feed ziyareti damgası** (ticket 13). `--es value <ISO-8601>` ya da `-`.
                //
                // Neden var: "son ziyaretten sonra yayınlananlar" bölümünü cihazda
                // kanıtlamanın başka yolu, bir gün bekleyip yeni video yayınlanmasını
                // beklemek olurdu. Damgayı **geriye** almak yalnız "çocuk dün bakmıştı"
                // durumunu yeniden üretir: içerik izni vermez, allowlist'e dokunmaz
                // (ADR-0001). `-` damgayı siler (ilk ziyaret).
                "visit" -> {
                    val raw = intent.getStringExtra("value")?.trim()
                    val stamp = if (raw.isNullOrBlank() || raw == "-") {
                        null
                    } else {
                        runCatching { java.time.Instant.parse(raw) }.getOrNull()
                    }
                    if (stamp == null && !raw.isNullOrBlank() && raw != "-") {
                        respond(context, container, "{\"error\":\"value ISO-8601 değil\"}")
                    } else {
                        container.setLastFeedVisit(stamp)
                        respondDump(context, container, note = "visit=$raw")
                    }
                }
                // **Ziyaret damgası anahtarları** (parite #13). Salt okuma: bu dosyada
                // damgası duran profil kimliklerini sayar. "Profil silinince damga da
                // gider" iddiasının cihaz kanıtı: silmeden önce iki kimlik, sonra tek.
                // İçerik izni vermez (ADR-0001), yalnız anahtar adı okur.
                "visit-keys" -> respond(
                    context,
                    container,
                    "{\"stamps\":[" +
                        container.feedVisitProfiles().joinToString(",") { "\"${esc(it)}\"" } +
                        "]}",
                )
                // **Kurulum bayrağı fikstürü** (parite #14) — `--es value off|on`.
                //
                // Neden gerekli: "kayıt okunabiliyorken bayrak düşükse PIN yine sorulur"
                // iddiası cihazda ancak bayrak **tek başına** düşürülerek kurulabilir;
                // `run-as` bu cihazda SELinux'a takılıyor. Ürün yolunda bu bayrağı tek
                // başına yazan kod yok: `ParentStore.savePin` kaydı ve bayrağı **tek**
                // commit'te yazar. Yanıt notu `pin=` durumun adıdır — PIN değeri değil.
                "setup-flag" -> {
                    val raw = intent.getStringExtra("value")?.trim()?.lowercase()
                    val on = when (raw) {
                        "on", "true", "1" -> true
                        "off", "false", "0" -> false
                        else -> null
                    }
                    if (on == null) {
                        respond(context, container, "{\"error\":\"value on|off olmalı\"}")
                    } else {
                        context.getSharedPreferences(ParentStore.PREFS_FILE, Context.MODE_PRIVATE)
                            .edit()
                            .putBoolean(ParentStore.KEY_SETUP_DONE, on)
                            .commit()
                        respondDump(
                            context,
                            container,
                            note = "setup_done=$on pin=${container.pinState()::class.simpleName}",
                        )
                    }
                }
                // **Akış sıralaması** (ticket 13 → 35). Ekranın gördüğü bölümlemeyi ve
                // sıralayıcı kurallarının ölçüsünü sayı olarak verir: son ziyaret damgası,
                // "yeni" sayısı, sıra + **kanal adları**, kural metrikleri. Kural ekranın
                // kullandığı **aynı** fonksiyonlardan (`container.feedLanes()` → `:gate/feedSections`)
                // geliyor; köprü yeni bir içerik yolu açmıyor (ADR-0001).
                //
                // **Ağ okuması yok** (ticket 35): kaynak yerel indeks. `dump`'un içinde
                // yine değil, çünkü `dump` tek turda tüm durumu yazıyor ve Room
                // sorgusu orada yanıtı yavaşlatırdı; ayrı `op` tek komutla okunuyor.
                // `goAsync()` + thread kalıyor: Room ana thread'de açılmaz.
                "feed" -> {
                    val pending = goAsync()
                    Thread {
                        try {
                            respond(context, container, feedJson(container))
                        } catch (t: Throwable) {
                            respond(
                                context,
                                container,
                                "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName ?: "bilinmeyen")}\"}",
                            )
                        } finally {
                            pending.finish()
                        }
                    }.start()
                }
                // **Listeler** (ticket 21). `list` alanı liste kimliği ya da (tekilse) adıdır.
                //
                // Neden köprüde: tüm liste kanıtı (aynı video iki kez eklenmez, kanal
                // çıkarılınca öğe kaybolur / geri gelince döner, "Tümünü oynat" planı)
                // ebeveyn ekranına PIN'le girmeyi gerektiriyor — PIN'i köprü **bilmez**.
                //
                // Yön bilinçli: bu op'lar **içerik izni vermiyor**. `playlist-add` satırı
                // yalnız kanal allowlist'te ise yazar (`PlaylistRules.add` → `NotAllowed`),
                // ve hiçbiri oynatma yolu açmıyor: oynatma kararı yine kapıda (ADR-0001).
                "playlist-create" -> {
                    val name = intent.getStringExtra("name")
                    if (name.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"name eksik\"}")
                    } else {
                        val created = container.createPlaylist(name)
                        // Kimlik ayrı değişkende: string şablonunun içinde kaçış dizisi
                        // kullanmak Kotlin'de ayrıştırmayı bozar (`${'$'}{...}` içindeki `\"`).
                        val id = created?.id?.value ?: "-"
                        respond(
                            context,
                            container,
                            dump(container, note = "playlist-create=$id"),
                        )
                    }
                }
                "playlist-rename" -> withPlaylist(context, container, intent) { playlist ->
                    val name = intent.getStringExtra("name").orEmpty()
                    val ok = container.renamePlaylist(playlist.id, name)
                    dump(container, note = "playlist-rename ${playlist.id.value} ok=$ok")
                }
                "playlist-delete" -> withPlaylist(context, container, intent) { playlist ->
                    val ok = container.deletePlaylist(playlist.id)
                    dump(container, note = "playlist-delete ${playlist.id.value} ok=$ok")
                }
                "playlist-move" -> withPlaylist(context, container, intent) { playlist ->
                    val delta = intent.getStringExtra("delta")?.toIntOrNull() ?: 0
                    val ok = container.movePlaylist(playlist.id, delta)
                    dump(container, note = "playlist-move ${playlist.id.value} delta=$delta ok=$ok")
                }
                "playlist-add" -> withPlaylist(context, container, intent) { playlist ->
                    val video = intent.getStringExtra("video")
                    val channel = intent.getStringExtra("channel")
                    if (video.isNullOrBlank() || channel.isNullOrBlank()) {
                        "{\"error\":\"video/channel eksik\"}"
                    } else {
                        val outcome = container.addToPlaylist(
                            playlistId = playlist.id,
                            videoId = dev.eytb.policy.VideoId(video),
                            channelId = ChannelId(channel),
                            title = intent.getStringExtra("title") ?: video,
                            durationSeconds = intent.getStringExtra("duration")?.toLongOrNull() ?: 0L,
                            thumbnailUrl = intent.getStringExtra("thumb"),
                        )
                        val result = when (outcome) {
                            is dev.eytb.lists.AddOutcome.Added -> "Added position=${outcome.item.position}"
                            is dev.eytb.lists.AddOutcome.AlreadyPresent -> "AlreadyPresent"
                            is dev.eytb.lists.AddOutcome.NotAllowed -> "NotAllowed ${outcome.channelId.value}"
                        }
                        dump(container, note = "playlist-add ${playlist.id.value} $video -> $result")
                    }
                }
                "playlist-remove" -> withPlaylist(context, container, intent) { playlist ->
                    val video = intent.getStringExtra("video")
                    if (video.isNullOrBlank()) {
                        "{\"error\":\"video eksik\"}"
                    } else {
                        container.removeFromPlaylist(playlist.id, dev.eytb.policy.VideoId(video))
                        dump(container, note = "playlist-remove ${playlist.id.value} $video")
                    }
                }
                "playlist-queue" -> withPlaylist(context, container, intent) { playlist ->
                    val from = intent.getStringExtra("video")?.let { dev.eytb.policy.VideoId(it) }
                    val plan = container.playlistQueue(playlist.id, from)
                    dump(
                        container,
                        note = "playlist-queue=${plan.ids.joinToString(",") { it.value }}" +
                            " start=${plan.startIndex} canStart=${plan.canStart}",
                    )
                }
                // **Yerel indeks taraması** (ticket 29). `--es force on` tazelik bütçesini
                // (12 saat) ve RSS kısayolunu yok sayar.
                //
                // Neden köprüde: tarama arka planda çalışıyor ve bitişini beklemek bir
                // gecikme/anket döngüsü gerektirirdi. Bu op **çağıran thread'de** koşuyor
                // ([AppContainer.sweepBlocking]) ve yanıtta son sayıları veriyor — yani
                // "0'dan N'e" kanıtı tek komutla alınıyor. Yön bilinçli: bu op **içerik
                // izni vermiyor**, yalnız indeksi dolduruyor; sayfalar yine kapıdan geçiyor
                // (ADR-0001) ve oynatma kararı değişmiyor.
                // **İndeksi sıfırla** (ticket 29 doğrulaması): yalnız türetilmiş veri.
                // Allowlist/PIN/bütçe/geçmiş/listeler etkilenmez — onlar başka dosyalarda.
                // Dönen `dump` **0 videoyu** gösterir: "önce" ölçümü buradan alınıyor.
                "index-reset" -> {
                    // Room ana thread'de açılmaz ("Cannot access database on the main
                    // thread" — cihazda ölçüldü). Broadcast main thread'de geliyor.
                    val pending = goAsync()
                    Thread {
                        try {
                            container.resetIndex()
                            respond(context, container, dump(container, note = "index-reset"))
                        } catch (t: Throwable) {
                            respond(
                                context,
                                container,
                                "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName) }\"}",
                            )
                        } finally {
                            pending.finish()
                        }
                    }.start()
                }
                "index" -> {
                    val force = intent.getStringExtra("force")?.lowercase() in setOf("on", "true", "1")
                    val pending = goAsync()
                    Thread {
                        try {
                            container.sweepBlocking(force)
                            respond(context, container, dump(container, note = "index force=$force"))
                        } catch (t: Throwable) {
                            respond(
                                context,
                                container,
                                "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName) }\"}",
                            )
                        } finally {
                            pending.finish()
                        }
                    }.start()
                }
                "playlists" -> respondDump(context, container, note = "playlists")
                // **Arama** — salt okunur kanıt op'u (paylaşım: arama durum makinesi).
                //   --es q <metin> [--ei limit <n>]
                // Sorguyu yerel indekste koşar ve durumu döker: `state`, gösterilen satır,
                // `truncated` ve alan altındaki cümle (`searchNote`). `--ei limit` küçük
                // verilirse kesme **cihazda** görünür olur (LIMIT+1 kanıtı).
                // Yetki açmıyor: aynı SQL + aynı allowlist süzgeci, hiçbir videoyu
                // oynatılabilir yapmıyor (ADR-0001) — köprünün "yalnız daraltır" kuralı bozulmuyor.
                "search" -> {
                    val q = intent.getStringExtra("q").orEmpty()
                    val limit = intent.getIntExtra("limit", 0)
                    // Room ana thread'de açılmaz ("Cannot access database on the main
                    // thread"): broadcast main thread'de geliyor, sorgu kendi thread'inde.
                    val pending = goAsync()
                    Thread {
                        try {
                            val page = if (limit > 0) container.searchWithLimit(q, limit) else container.search(q)
                            val state = page.state
                            val shown = (state as? SearchState.Results)?.videos.orEmpty()
                            val truncated = (state as? SearchState.Results)?.truncated == true
                            val shownLimit = limit.takeIf { it > 0 } ?: VideoSearch.DEFAULT_LIMIT
                            val json = buildString {
                                append("{\"search\":{\"q\":\"").append(esc(q)).append("\"")
                                append(",\"state\":\"").append(esc(state::class.simpleName ?: "?")).append("\"")
                                append(",\"shown\":").append(shown.size)
                                append(",\"limit\":").append(shownLimit)
                                append(",\"truncated\":").append(truncated)
                                append(",\"partial\":").append(page.index.partial)
                                append(",\"note\":\"").append(esc(searchNote(page.index, truncated, shownLimit))).append("\"")
                                append(",\"titles\":[")
                                append(shown.take(5).joinToString(",") { "\"${esc(it.title)}\"" })
                                append("]}}")
                            }
                            respond(context, container, json)
                        } catch (t: Throwable) {
                            respond(
                                context,
                                container,
                                "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName)}\"}",
                            )
                        } finally {
                            pending.finish()
                        }
                    }.start()
                }
                "history-clear" -> {
                    // Kanıt **aynı yanıtta**: temizlemeden önceki ve sonraki kullanım.
                    val before = container.usageToday().total.value
                    container.clearHistory()
                    val after = container.usageToday().total.value
                    respond(
                        context,
                        container,
                        dump(container, note = "history-clear usage=$before->$after"),
                    )
                }
                "history-delete" -> {
                    val raw = intent.getStringExtra("video")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"video eksik\"}")
                    } else {
                        val removed = container.deleteHistory(dev.eytb.policy.VideoId(raw))
                        respond(
                            context,
                            container,
                            dump(container, note = "history-delete=$raw silindi=${removed != null}"),
                        )
                    }
                }
                // **Profil** (ADR-0006). İki biçim:
                //   --es op profile --es value <id>   → o profile geç (şifresiz)
                //   --es op profile --es add <ad>     → yeni profil, aktif olur
                //
                // `add` neden var: iki profil arası ayrımı (allowlist/bütçe/pencere/dakika)
                // cihazda kanıtlamanın başka yolu, ebeveyn ekranına PIN ile girmek olurdu —
                // ve PIN'i köprü **bilmez**. Köprü burada bir yetki vermiyor: yeni profil
                // boş allowlist ve bütçesiz doğar, yani fail-closed başlar.
                "profile" -> {
                    val id = intent.getStringExtra("value")
                    val add = intent.getStringExtra("add")
                    if (!add.isNullOrBlank()) {
                        val created = container.addProfile(add.trim())
                        container.switchProfile(created.id)
                        respondDump(context, container, note = "profil eklendi: ${created.id.value}")
                    } else if (!id.isNullOrBlank()) {
                        val target = runCatching { dev.eytb.policy.ProfileId(id) }.getOrNull()
                        if (target == null) {
                            respond(context, container, "{\"error\":\"geçersiz profil kimliği\"}")
                        } else {
                            container.switchProfile(target)
                            respondDump(context, container, note = "profil=${target.value}")
                        }
                    } else {
                        respondDump(context, container, note = "profil: değişiklik yok")
                    }
                }
                // **Profil silme** (ticket 44). `--es op profile-delete --es value <id>`
                //
                // Kural `:policy`'de ve köprü **aynı** kuralı kendisi de okuyor: son profilde
                // silme fonksiyonu hiç **çağrılmıyor**, dönen JSON `"deleted":false` +
                // `"outcome":"reddedildi-son-profil"` + gerekçe taşıyor. Fail-closed: yanıt
                // "belki silindi" diye okunabilecek bir biçimde değil.
                //
                // Neden köprüde: cihazda "iki profilden biri silindi, tek profil kaldığında
                // düğme kapalı" iddiasının kanıtı tap'le alınmıyor (AGENTS.md).
                "profile-delete" -> respond(
                    context,
                    container,
                    profileDeleteCommand(
                        raw = intent.getStringExtra("value"),
                        profileIds = { container.profiles().map { it.id } },
                        delete = { container.deleteProfile(it) },
                    ),
                )
                // **Denetim kaydı** (ticket 18). İki biçim:
                //   --es op denial-probe --es video <id>  -> o videoyu **gerçek kapıdan** dener
                //   --es op denial-clear                  -> aktif profilin kaydını siler
                //
                // `denial-probe` neden var: "reddedilen deneme kaydediliyor" iddiasının cihazda
                // kanıtı, bir videoyu açıp reddedilmeyi beklemeyi gerektiriyordu — ve reddin
                // hangi sınıra takıldığı (allowlist / bütçe / saat) ele gelmiyordu. Bu op
                // **aynı kapıyı** ([dev.eytb.AppContainer.content]) çağırıyor, yani ayrı bir
                // içerik yolu açmıyor: dönen `VideoStreams` **yazılmıyor**, yalnız ret
                // gerekçesi dönüyor. `feed` op'uyla aynı sınıf (ADR-0001).
                //
                // Yön bilinçli: bu op **izin vermiyor**. Reddi tetikliyor; kapı reddetmezse
                // "kayıt yok" diyor ve hiçbir şey yazmıyor.
                "denial-probe" -> {
                    val raw = intent.getStringExtra("video")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"video eksik\"}")
                    } else {
                        // Ağ okuması: `HttpURLConnection` ana thread'de patlar, broadcast de
                        // `finish()` çağrılınca kapanır.
                        val pending = goAsync()
                        Thread {
                            try {
                                val result = runCatching {
                                    container.content.streams(dev.eytb.policy.VideoId(raw))
                                }
                                val denial = result.exceptionOrNull() as? dev.eytb.gate.ContentDenied
                                val note = when {
                                    denial != null ->
                                        "denial-probe=$raw reddedildi=${denial.reason.name}"
                                    // Akış **yazılmıyor**: imzalı adresler köprüden çıkmaz.
                                    result.isSuccess -> "denial-probe=$raw izinli (kayıt yok)"
                                    else -> "denial-probe=$raw karar verilemedi: " +
                                        (result.exceptionOrNull()?.javaClass?.simpleName ?: "?")
                                }
                                respond(context, container, dump(container, note = note))
                            } finally {
                                pending.finish()
                            }
                        }.start()
                    }
                }
                // **Oynatma künyesi** (ticket 34): "bu videoda kaç kalite, kaç altyazı var?"
                //
                // Neden köprüde: iki kullanıcı şikâyetinin ("kalite menüsünde tek satır",
                // "altyazı açınca çöküyor") sayısal kanıtı, oynatıcı ekranında düğmelere
                // dokunmadan alınabilsin. Dönen şey **kimlik ve dil etiketi**; imzalı
                // adresler (akış URL'i, `timedtext` URL'i) **yazılmaz** — köprüden adres
                // çıkmıyor, yalnız menünün göreceği veri çıkıyor.
                //
                // `--es op tracks --es video <id>`; `--es option video-137` verilirse o
                // temsilin seçildiği de doğrulanır (kapı yine karar verir: ADR-0001).
                // **WebPO token kanıtı** (0.9.1): `op po --es video <id>` — sayfa akışıyla
                // token üretir (ağ + WebView); yalnız **var/yok + uzunluk + süre** yazar,
                // token'ın kendisini asla dökmez. İkinci çağrı önbellekten gelir (hız farkı
                // kanıtı). `visitorData` videoyun yedek yanıtından alınır.
                "po" -> {
                    val raw = intent.getStringExtra("video")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"video eksik\"}")
                    } else {
                        val pending = goAsync()
                        Thread {
                            try {
                                val streams = container.content.streams(dev.eytb.policy.VideoId(raw), "video-243")
                                val visitor = streams.sabr?.visitorData
                                val t0 = android.os.SystemClock.elapsedRealtime()
                                val token = visitor?.let { container.poTokenProvider.token(it, raw) }
                                val ms = android.os.SystemClock.elapsedRealtime() - t0
                                val json =
                                    if (visitor == null) {
                                        "{\"video\":\"${esc(raw)}\",\"visitor\":false,\"token\":false}"
                                    } else {
                                        "{\"video\":\"${esc(raw)}\",\"visitor\":true," +
                                            "\"token\":${token != null},\"tokenLen\":${token?.length ?: 0}," +
                                            "\"ms\":$ms}"
                                    }
                                respond(context, container, json)
                            } catch (t: Throwable) {
                                respond(
                                    context,
                                    container,
                                    "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName ?: "bilinmeyen")}\"}",
                                )
                            } finally {
                                pending.finish()
                            }
                        }.start()
                    }
                }
                "tracks" -> {
                    val raw = intent.getStringExtra("video")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"video eksik\"}")
                    } else {
                        // Ağ okuması: `HttpURLConnection` ana thread'de patlar, broadcast de
                        // `finish()` çağrılınca kapanır.
                        val pending = goAsync()
                        val option = intent.getStringExtra("option")
                        Thread {
                            try {
                                val result = runCatching {
                                    container.content.streams(dev.eytb.policy.VideoId(raw), option)
                                }
                                val streams = result.getOrNull()
                                val json = if (streams == null) {
                                    val denial = result.exceptionOrNull() as? dev.eytb.gate.ContentDenied
                                    "{\"video\":\"${esc(raw)}\",\"refused\":${
                                        denial?.reason?.name?.let { "\"${esc(it)}\"" } ?: "null"
                                    },\"error\":\"${
                                        esc(result.exceptionOrNull()?.javaClass?.simpleName ?: "?")
                                    }\"}"
                                } else {
                                    buildString {
                                        append("{\"video\":\"${esc(raw)}\",")
                                        append("\"channel\":\"${esc(streams.channelId.value)}\",")
                                        append("\"options\":${streams.videoOptions.size},")
                                        append("\"selected\":\"${
                                            esc(streams.selectedVideoOption ?: "-")
                                        }\",")
                                        append("\"optionList\":[")
                                        append(
                                            streams.videoOptions.joinToString(",") { o ->
                                                "{\"id\":\"${esc(o.id)}\",\"height\":${o.height}," +
                                                    "\"codec\":\"${esc(o.codec)}\",\"bitrate\":${o.bitrate}}"
                                            },
                                        )
                                        append("],")
                                        // Oynayan temsilin kimliği: seçenek seçimi tuttu mu?
                                        // `videoMime`/`audioMime` + `isDvr`/`ranges` burada çünkü
                                        // **indirme** kararı bunlara bakıyor (ADR-0010: mux yok,
                                        // webm çifti de indirilebilir): cihazda "bu video DVR mi,
                                        // hangi konteynerle geliyor, indirilebilir mi" sorusunun
                                        // tek sayısal cevabı bu satır.
                                        append("\"playing\":{\"itag\":${streams.video.itag},")
                                        append("\"res\":\"${streams.video.width}x${streams.video.height}\",")
                                        append("\"codec\":\"${esc(streams.video.codecs)}\",")
                                        append("\"mime\":\"${esc(streams.video.mimeType)}\",")
                                        append("\"audioMime\":\"${esc(streams.audio.mimeType)}\",")
                                        append("\"ranges\":${streams.video.hasByteRanges},")
                                        append("\"isLive\":${streams.isLive},")
                                        append("\"isDvr\":${streams.isDvr},")
                                        append("\"downloadable\":${streams.downloadable}},")
                                        // SABR durumu (0.9.1): yalnız `sabr != null` iken anlamlı.
                                        // `token` değeri **yazılmaz** (sır değil ama gereksiz);
                                        // var/yok ve uzunluk yeterli.
                                        streams.sabr?.let { sabr ->
                                            append(
                                                "\"sabr\":{\"videoItag\":${sabr.videoItag}," +
                                                    "\"audioItag\":${sabr.audioItag}," +
                                                    "\"token\":${sabr.poToken != null}," +
                                                    "\"tokenLen\":${sabr.poToken?.length ?: 0}," +
                                                    "\"visitor\":${sabr.visitorData != null}}," ,
                                            )
                                        }
                                        append("\"subtitles\":${streams.subtitles.size},")
                                        append("\"subtitleList\":[")
                                        append(
                                            streams.subtitles.joinToString(",") { t ->
                                                "{\"lang\":\"${esc(t.languageTag)}\"," +
                                                    "\"label\":\"${esc(t.label)}\"," +
                                                    "\"mime\":\"${esc(t.mimeType)}\"," +
                                                    "\"auto\":${t.isAutoGenerated}}"
                                            },
                                        )
                                        append("]}")
                                    }
                                }
                                respond(context, container, json)
                            } catch (t: Throwable) {
                                respond(
                                    context,
                                    container,
                                    "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName ?: "bilinmeyen")}\"}",
                                )
                            } finally {
                                pending.finish()
                            }
                        }.start()
                    }
                }
                // **Canlı yayın** (ticket 37): oynatma yolunun cihazdaki kanıtı.
                //
                // Neden köprüde: kanıt için oynatıcı ekranını açmak, feed'de bir kanalı ve
                // canlı satırı **dokunarak** bulmak demek — ve cihazın sahibi onu kullanıyor
                // (AGENTS.md: "tap değil, debug köprüsü"). Bu op **ekran açmıyor**: kapıdan
                // geçen DTO'yu ve o DTO'nun canlı manifestini soruyor. Dönen alanlar:
                //   isLive  → `VideoStreams.isLive` (canlı mı)
                //   hls     → extractor'ın HLS manifesti var mı
                //   hlsCode / hlsFirst → o manifest gerçekten sunuluyor mu (HTTP + `#EXTM3U`)
                //   ranges  → bayt aralığı var mı (canlıda **yok**; indirme sunulmaz)
                "live" -> {
                    val raw = intent.getStringExtra("video")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"video eksik\"}")
                    } else {
                        val pending = goAsync()
                        Thread {
                            try {
                                val result = runCatching {
                                    container.content.streams(dev.eytb.policy.VideoId(raw))
                                }
                                val streams = result.getOrNull()
                                val json = if (streams == null) {
                                    val denial = result.exceptionOrNull() as? dev.eytb.gate.ContentDenied
                                    "{\"video\":\"${esc(raw)}\",\"refused\":${
                                        denial?.reason?.name?.let { "\"${esc(it)}\"" } ?: "null"
                                    },\"error\":\"${
                                        esc(result.exceptionOrNull()?.javaClass?.simpleName ?: "?")
                                    }\"}"
                                } else {
                                    // Manifest gerçekten sunuluyor mu? Aynı imzalı adres,
                                    // oynatıcının kullanacağı adres.
                                    val hlsProbe = streams.liveHlsUrl?.let { url ->
                                        runCatching {
                                            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                                            c.connectTimeout = 10_000
                                            c.readTimeout = 10_000
                                            val code = c.responseCode
                                            val first = c.inputStream.use { input ->
                                                ByteArray(16).also { input.read(it) }.toString(Charsets.UTF_8)
                                            }
                                            code to first.trim()
                                        }.getOrElse { 0 to (it.javaClass.simpleName ?: "?") }
                                    }
                                    buildString {
                                        append("{\"video\":\"${esc(raw)}\",")
                                        append("\"channel\":\"${esc(streams.channelId.value)}\",")
                                        append("\"isLive\":${streams.isLive},")
                                        append("\"hls\":${streams.liveHlsUrl != null},")
                                        append("\"hlsCode\":${hlsProbe?.first ?: -1},")
                                        append("\"hlsFirst\":\"${esc(hlsProbe?.second ?: "-")}\",")
                                        append("\"ranges\":${streams.video.hasByteRanges},")
                                        append("\"downloadable\":${streams.downloadable},")
                                        append("\"duration\":${streams.durationSeconds},")
                                        append("\"videoItag\":${streams.video.itag},")
                                        append("\"audioItag\":${streams.audio.itag},")
                                        append("\"options\":${streams.videoOptions.size}}")
                                    }
                                }
                                respond(context, container, json)
                            } catch (t: Throwable) {
                                respond(
                                    context,
                                    container,
                                    "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName ?: "bilinmeyen")}\"}",
                                )
                            } finally {
                                pending.finish()
                            }
                        }.start()
                    }
                }
                "denial-clear" -> {
                    val removed = container.clearDenials()
                    respondDump(context, container, note = "denial-clear=$removed")
                }
                // **İndirmeler** (ticket 27). Dört biçim:
                //   --es op download        --es video <id>  → o videoyu indirmeyi başlatır
                //   --es op download-cancel                 → süren indirmeyi iptal eder
                //   --es op download-delete --es video <id>  → tek indirmeyi siler
                //   --es op download-delete-all              → profilin bütün indirmelerini siler
                //
                // Neden köprüde: "indirilen satır listede" iddiasının cihazda kanıtı, feed'de
                // bir videoyu bulup uzun basmak + "İndir"e dokunmak demek — ve cihazın sahibi
                // onu kullanıyor. `dump` de indirmenin durumunu, boyutunu ve **kapının
                // oynatma kararını** veriyor.
                //
                // Yön bilinçli: bu op'lar **içerik izni vermiyor**. `download` hattın kendi
                // yolunu kullanıyor (`DownloadService` → `DownloadRuntime.planWith` →
                // `GatedContentSource`): allowlist dışı video için `ContentDenied` fırlar, tek
                // bayt inmez. `download-delete` yalnız **daraltır** (`history-delete` ile aynı
                // sınıf).
                "download" -> {
                    val raw = intent.getStringExtra("video")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"video eksik\"}")
                    } else {
                        // `--es option audio-140` → yalnız-ses (ticket 33). Verilmezse kaynak
                        // kendi seçimini yapar. Kimlik servis içinde **kapıdan** yeniden çözülür.
                        val option = intent.getStringExtra("option")?.takeIf { it.isNotBlank() }
                        container.startDownload(dev.eytb.policy.VideoId(raw), option)
                        respondDump(context, container, note = "download=$raw option=${option ?: "-"}")
                    }
                }
                // **İndirme seçenekleri** (ticket 33) — kapıdan gelen liste, **kimlikler**.
                // `--es op download-options --es video <id>`; adres **yoktur** (test edilmiş
                // sözleşme: `DownloadOption`'da URL alanı bulunmaz).
                //
                // **Ayrı thread** (`respondDump` ile aynı gerekçe): liste extraction demek,
                // yani ağ. Doğrudan `onReceive` içinde çağrılsaydı `NetworkOnMainThreadException`
                // fırlardı — ve `runCatching` onu yutsaydı boş liste "seçenek yok" gibi okunurdu.
                "download-options" -> {
                    val raw = intent.getStringExtra("video")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"video eksik\"}")
                    } else {
                        val pending = goAsync()
                        Thread {
                            try {
                                val options = container.downloadOptions(dev.eytb.policy.VideoId(raw))
                                val json = options.joinToString(",") { option ->
                                    "{\"id\":\"${esc(option.id)}\",\"kind\":\"${option.kind.name}\"," +
                                        "\"codec\":\"${esc(option.codec)}\",\"height\":${option.height ?: 0}," +
                                        "\"kbps\":${option.bitrateKbps ?: 0}," +
                                        "\"bytes\":${option.approxBytes ?: 0}}"
                                }
                                respond(
                                    context,
                                    container,
                                    "{\"video\":\"${esc(raw)}\",\"count\":${options.size},\"options\":[$json]}",
                                )
                            } catch (t: Throwable) {
                                // Ret **açıkça** görünür: boş liste ile bağlantı hatasını
                                // karıştırmak, "seçenek yok" iddiasını yalan yapardı.
                                respond(
                                    context,
                                    container,
                                    "{\"video\":\"${esc(raw)}\",\"error\":" +
                                        "\"${esc(t.javaClass.simpleName)}: ${esc(t.message.orEmpty())}\"}",
                                )
                            } finally {
                                pending.finish()
                            }
                        }.start()
                    }
                }
                "download-cancel" -> {
                    container.cancelDownload()
                    respondDump(context, container, note = "download-cancel")
                }
                "download-delete" -> {
                    val raw = intent.getStringExtra("video")
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"video eksik\"}")
                    } else {
                        val deleted = container.deleteDownload(dev.eytb.policy.VideoId(raw))
                        respondDump(context, container, note = "download-delete=$raw silindi=$deleted")
                    }
                }
                "download-delete-all" -> {
                    val deleted = container.deleteAllDownloads()
                    respondDump(context, container, note = "download-delete-all=$deleted")
                }
                // **Kanal listeleri** (ticket 36) — `--es channel <UC…>`.
                //
                // Neden köprüde: "allowlist dışı kanalın videosu listede görünmüyor"
                // iddiasının sayısal kanıtı iki sayıdan geliyor — kaynaktan gelen öğe sayısı
                // ve arayüze kalan öğe sayısı. Süzgeç **sessiz** (ADR-0007), yani ekranda
                // "3 video gizlendi" gibi bir satır yok; kanıt buradan okunuyor.
                //
                // Yön bilinçli: bu op **içerik izni vermiyor**. `channelPlaylists` allowlist
                // dışı kanalda kaynağa bile gitmiyor; `playlistItems` yalnız kapının süzdüğü
                // listeyi döndürüyor ve hiçbir adres/akış üretmiyor (ADR-0001).
                "channel-playlists" -> {
                    val raw = intent.getStringExtra("channel")?.trim()
                    val probe = intent.getStringExtra("playlist")?.trim()
                    if (raw.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"channel eksik\"}")
                    } else {
                        val pending = goAsync()
                        Thread {
                            try {
                                respond(context, container, channelPlaylistsJson(container, ChannelId(raw), probe))
                            } catch (t: Throwable) {
                                respond(
                                    context,
                                    container,
                                    "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName ?: "bilinmeyen")}\"}",
                                )
                            } finally {
                                pending.finish()
                            }
                        }.start()
                    }
                }
                // **Kanaldan kaydedilen liste** kitaplığı (ticket 36 ek kapsam).
                //
                // Neden köprüde: kayıt kullanıcı verisi (ADR-0007: kaydetmek izin vermez,
                // silmek izin geri almaz), ama cihazda *satırın gerçekten yazıldığı* ancak
                // buradan okunabiliyor — `run-as` bu cihazda SELinux yüzünden çalışmıyor.
                // Yön bilinçli: `saved-playlist-remove` **yalnız kaydı kaldırır**; içerik
                // izni vermiyor, oynatma kararı yine kapıda (ADR-0001).
                "saved-playlists" -> {
                    val rows = container.savedChannelPlaylists().joinToString(",") { saved ->
                        "{\"playlist\":\"${esc(saved.playlistId)}\",\"channel\":\"${esc(saved.channelId.value)}\"," +
                            "\"channelName\":\"${esc(saved.channelName)}\",\"name\":\"${esc(saved.name)}\"," +
                            "\"videoCount\":${saved.videoCount ?: -1},\"savedAt\":${saved.savedAtMs}}"
                    }
                    respond(
                        context,
                        container,
                        "{\"profile\":\"${esc(container.activeProfile().id.value)}\",\"count\":" +
                            "${container.savedChannelPlaylists().size},\"saved\":[$rows]}",
                    )
                }
                "saved-playlist-remove" -> {
                    val id = intent.getStringExtra("playlist")?.trim()
                    if (id.isNullOrBlank()) {
                        respond(context, container, "{\"error\":\"playlist eksik\"}")
                    } else {
                        val removed = container.removeSavedChannelPlaylist(id)
                        respond(context, container, "{\"playlist\":\"${esc(id)}\",\"removed\":$removed}")
                    }
                }
                else -> respond(
                    context,
                    container,
                    "{\"error\":\"bilinmeyen op\",\"ops\":[" +
                        "\"dump\",\"budget\",\"cap\",\"lock\",\"unallow\",\"allow\",\"pin\",\"pin-change\"," +
                        "\"window\",\"profile\",\"profile-delete\",\"reset\",\"flush\",\"feed\",\"visit\",\"history-clear\",\"history-delete\"," +
                        "\"playlists\",\"playlist-create\",\"playlist-rename\",\"playlist-delete\"," +
                        "\"playlist-move\",\"playlist-add\",\"playlist-remove\",\"playlist-queue\"," +
                        "\"channel-playlists\",\"saved-playlists\",\"saved-playlist-remove\"," +
                        "\"denial-probe\",\"denial-clear\",\"index\",\"index-reset\",\"tracks\"," +
                        "\"download\",\"download-cancel\",\"download-delete\",\"download-delete-all\"," +
                        "\"offline\"]}",
                )
            }
        } catch (e: Throwable) {
            respond(context, container, "{\"error\":\"${esc(e.message ?: e::class.simpleName ?: "bilinmeyen")}\"}")
        }
    }

    /**
     * `list` alanını liste kimliği (UUID) ya da adıyla çözer.
     *
     * Ad yalnız **tekilse** kabul edilir: iki aynı adlı liste varsa yanlış listeye yazmak,
     * kanıtı yanlış yapardı. Bulunamazsa açık hata döner.
     */
    private fun withPlaylist(
        context: Context,
        container: AppContainer,
        intent: Intent,
        block: (dev.eytb.lists.Playlist) -> String,
    ) {
        val raw = intent.getStringExtra("list")
        if (raw.isNullOrBlank()) {
            respond(context, container, "{\"error\":\"list eksik\"}")
            return
        }
        val playlists = container.playlists()
        val target = playlists.firstOrNull { it.id.value == raw }
            ?: playlists.filter { it.name == raw }.takeIf { it.size == 1 }?.firstOrNull()
        if (target == null) {
            respond(context, container, "{\"error\":\"liste bulunamadı\":\"${esc(raw)}\"}")
            return
        }
        // `block` bir `dump` üretiyor ve `dump` Room okuyor (indeks satırları): ana thread'de
        // çalışamaz ("Cannot access database on the main thread" — cihazda ölçüldü).
        val pending = goAsync()
        Thread {
            try {
                respond(context, container, block(target))
            } catch (t: Throwable) {
                respond(context, container, "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName) }\"}")
            } finally {
                pending.finish()
            }
        }.start()
    }

    /**
     * **Listeler** bölümü — ekranın gördüğü hâl.
     *
     * `visible` allowlist süzgecinden geçmiştir; `total` ham satır sayısı. Kanal
     * çıkarılınca `total` **aynı kalırken** `visible` düşer: "gizlenir, silinmez" kuralının
     * sayısal kanıtı (ticket 21).
     */
    /**
     * **Yerel indeks** bölümü — arama ekranının ve ebeveyn ekranının dayandığı sayılar.
     *
     * `partial` **türetilmiş**: `ready` olmayan tek kanal varsa `true`. Bozuk sayfa görmüş
     * (`degraded`) bir kanal da `ready` değildir, yani kısmi sayılır — tamlık iddiası
     * yalnız `nextPage == null` ve hatasız son sayfa ile kurulur (ticket 29).
     */
    private fun indexJson(container: AppContainer): String {
        val status = container.indexStatus()
        val sweeps = container.indexSweeps()
        val rows = sweeps.joinToString(",") { sweep ->
            "{\"channel\":\"${esc(sweep.channel.value)}\"," +
                "\"name\":\"${esc(sweep.name)}\"," +
                "\"state\":\"${sweep.state.stored}\"," +
                "\"indexed\":${sweep.indexedCount}," +
                "\"target\":${sweep.target}," +
                "\"bounded\":${sweep.bounded}," +
                "\"running\":${sweep.running}," +
                "\"degraded\":${sweep.degraded}," +
                "\"sweptPages\":${sweep.sweptPages}," +
                "\"lastSeen\":\"${esc(sweep.lastSeenVideoId ?: "-")}\"," +
                "\"newest\":\"${esc(sweep.newestVideoId ?: "-")}\"," +
                "\"lastSweepAt\":${sweep.lastSweepAt ?: 0}," +
                "\"error\":\"${esc(sweep.error ?: "-")}\"}"
        }
        return buildString {
            append("\"videoCount\":${status.videoCount},")
            append("\"tracked\":${status.trackedChannels},")
            append("\"preparing\":${status.preparingChannels},")
            append("\"incomplete\":${status.incompleteChannels},")
            append("\"partial\":${status.partial},")
            append("\"bound\":${dev.eytb.IndexSweeper.BOUND_PER_CHANNEL},")
            append("\"rows\":[$rows]")
        }
    }

    /**
     * **İndirmeler** (ticket 27): defterdeki her kayıt + kapının o dosya için kararı.
     *
     * "listed" = arayüzün gösterdiği (izni geri alınmış kanalların satırı gizlenir),
     * "playable" = `LocalPlaybackGate.decide` sonucu (`Playable` mi). İkisi **ayrı** tutuluyor:
     * kanal allowlist'ten çıktığında satır gizlenir ama kayıt **silinmez** — "kaybolur,
     * silinmez" iddiasının cihazdaki tek kanıtı `records` sayısının sabit kalması.
     *
     * Kapı **burada** soruluyor, ekranda değil: aynı `PolicyEngine`, aynı allowlist. Köprü
     * yeni bir içerik yolu açmıyor; yalnız kararı okuyor (ADR-0001).
     */
    private fun downloadsJson(container: AppContainer): String {
        val library = container.downloadLibrary()
        val gate = container.localGate()
        val records = library.all()
        val rows = records.joinToString(",") { record ->
            val decision = runCatching { gate.decide(record.videoId) }.getOrNull()
            val playable = decision is dev.eytb.download.LocalPlaybackDecision.Playable
            // "Gizlenme" nedeni yalnız kanal üyeliğidir: bütçe/saat bitmesi oynatmayı
            // reddeder ama satırı **gizlemez** (çocuk yarın yine görebilsin).
            val refused = decision as? dev.eytb.download.LocalPlaybackDecision.Refused
            val hidden = refused != null && refused.reason == dev.eytb.policy.DenyReason.CHANNEL_NOT_ALLOWED
            // Kaçış dizisi **şablonun içinde** kullanılmıyor: `${x ?: "-"}` Kotlin'de
            // ayrıştırmayı bozuyor (bu dosyada daha önce de aynı tuzağa düşüldü).
            val reason = refused?.reason?.name ?: "-"
            val error = record.error ?: "-"
            val files = library.files(record).count { it.isFile }
            // **Seçilen seçenek ve kaç iz indi** (ticket 33/ADR-0010): yalnız-ses indirmesi
            // `tracks=1` + `audio` rolüyle görünür — "tek izli demet" iddiasının cihaz kanıtı.
            val option = record.optionId ?: "-"
            val roles = record.tracks.joinToString("+") { it.role.name }
            "{\"video\":\"${esc(record.videoId.value)}\"," +
                "\"title\":\"${esc(record.title)}\"," +
                "\"channel\":\"${esc(record.channelId.value)}\"," +
                "\"state\":\"${record.state.name}\"," +
                "\"status\":\"${dev.eytb.DownloadStatus.of(record).name}\"," +
                "\"bytes\":${record.bytes}," +
                "\"quality\":\"${esc(record.quality)}\"," +
                "\"option\":\"${esc(option)}\"," +
                "\"tracks\":${record.tracks.size}," +
                "\"roles\":\"${esc(roles)}\"," +
                "\"listed\":${!hidden}," +
                "\"playable\":$playable," +
                "\"reason\":\"${esc(reason)}\"," +
                "\"files\":$files," +
                "\"error\":\"${esc(error)}\"}"
        }
        return buildString {
            append("\"profile\":\"${esc(container.activeProfile().id.value)}\",")
            append("\"records\":${records.size},")
            append("\"hidden\":${container.hiddenDownloadCount()},")
            append("\"usedBytes\":${library.usedBytes()},")
            append("\"rows\":[$rows]")
        }
    }

    private fun playlistJson(container: AppContainer): String {
        val playlists = container.playlists()
        val rows = playlists.joinToString(",") { playlist ->
            val items = container.playlistItems(playlist.id)
            "{\"id\":\"${esc(playlist.id.value)}\",\"name\":\"${esc(playlist.name)}\"," +
                "\"position\":${playlist.position}," +
                "\"visible\":[${items.visible.joinToString(",") { "\"${esc(it.videoId.value)}\"" }}]," +
                "\"visibleCount\":${items.visible.size}," +
                "\"hidden\":${items.hiddenCount}," +
                "\"total\":${items.total}}"
        }
        return "\"count\":${playlists.size},\"items\":[$rows]"
    }

    /**
     * **Akış sıralaması** — ekranın gördüğü boru hattının aynısı, sayı olarak (ticket 35).
     *
     * Değişen ne: eskiden bu bölüm kanal başına `latestUploads` **ağ** okuması yapıp
     * kronolojik listeyi yazıyordu. Akış artık yerel indeksten kuruluyor, yani bu çıktı
     * **çevrimdışıyken de** alınıyor — "ağ yok" iddiasının cihazdaki kanıtı bu.
     *
     * Kanıtlanan şeyler tek nesnede:
     * - `ranked[]`: sıra + **kanal adı** + taze/bitti işaretleri. Kural 3 (bir kanal
     *   üst üste en fazla 2) ve kural 5 (her izinli kanal ilk ekranda) bu diziden
     *   okunuyor.
     * - `metrics`: her kuralın ölçüsü (havuz, süzülen, taze, şerit, geri çekilen,
     *   en uzun seri, ilk ekran kanalları, öne alınan kanal).
     * - `resumeIds`: kural 2'nin ana sıradan çıkardığı videolar.
     * - `ages`: yaş etiketlerinin ticket 22 merdiveninden geldiğinin kanıtı.
     */
    private fun feedJson(container: AppContainer): String {
        val since = container.lastFeedVisit()
        val lanes = container.feedLanes()
        val ordered = lanes.ranked
        val sections = dev.eytb.gate.feedSections(ordered, since)
        val now = container.now()
        val history = container.watchSignals()
        val inProgress = history.filter { it.state == dev.eytb.index.feed.WatchState.IN_PROGRESS }
            .mapTo(HashSet()) { it.videoId }
        val finished = history.filter { it.state == dev.eytb.index.feed.WatchState.FINISHED }
            .mapTo(HashSet()) { it.videoId }
        val nameOf = { id: dev.eytb.policy.ChannelId -> lanes.channelNames[id] ?: container.channelName(id) }
        // Sınır: JSON "son yazılan kazanır" olmasın diye dizi **kesilmiyor**, ama
        // kanıt için ilk 30 satır yeterli (kural 3/5 ilk ekranda konuşuyor).
        val proofRows = ordered.take(FEED_PROOF_ROWS)
        return buildString {
            append("{\"app\":\"eytb\",\"debug\":true,\"feed\":{")
            append("\"profile\":\"${esc(container.activeProfile().id.value)}\",")
            append("\"lastVisit\":\"${since ?: "-"}\",")
            // `source: index` bilinçli: "hangi kaynaktan" sorusunun cevabı da kanıt.
            append("\"source\":\"index\",")
            append("\"channels\":${container.allowlist().size},")
            append("\"indexVideos\":${container.indexStatus().videoCount},")
            append("\"total\":${ordered.size},")
            append("\"new\":${sections.newCount},")
            append("\"older\":${sections.olderVideos.size},")
            append("\"newIds\":[${sections.newVideos.joinToString(",") { "\"${esc(it.videoId.value)}\"" }}],")
            append("\"order\":[${ordered.joinToString(",") { "\"${esc(it.videoId.value)}\"" }}],")
            append("\"resumeIds\":[${lanes.resume.joinToString(",") { "\"${esc(it.videoId.value)}\"" }}],")
            // **Kural kanıtı**: sıra + kanal **adı** + durum. Aynı kanaldan üst üste
            // kaç satır geldiği buradan sayılıyor.
            append("\"ranked\":[")
            append(
                proofRows.mapIndexed { index, video ->
                    val state =
                        when {
                            video.videoId in inProgress -> "devam"
                            video.videoId in finished -> "bitti"
                            else -> "yeni"
                        }
                    "{\"i\":$index,\"video\":\"${esc(video.videoId.value)}\"," +
                        "\"channel\":\"${esc(video.channelId.value)}\"," +
                        "\"name\":\"${esc(nameOf(video.channelId) ?: "-")}\"," +
                        "\"state\":\"$state\"," +
                        "\"fresh\":${video.isFresh(now)}}"
                }.joinToString(","),
            )
            append("],")
            val m = lanes.metrics
            append("\"metrics\":{")
            append("\"pool\":${m.pool},\"allowed\":${m.allowed},\"dropped\":${m.droppedByAllowList},")
            append("\"fresh\":${m.fresh},\"resume\":${m.resume},\"demotedFinished\":${m.demotedFinished},")
            // İki ölçü: görünen pencere (kural 3'ün tuttuğu yer) ve tüm liste (verinin
            // sınırı — havuzun çoğu tek kanaldaysa kuyruk ister istemez o kanaldan).
            append("\"headChannelRun\":${m.headChannelRun},\"maxChannelRun\":${m.maxChannelRun},")
            append(
                "\"firstScreenChannels\":[" +
                    m.firstScreenChannels.joinToString(",") { "\"${esc(nameOf(it) ?: it.value)}\"" } +
                    "],",
            )
            append("\"liftedChannel\":\"${esc(m.liftedChannel?.let { nameOf(it) ?: it.value } ?: "-")}\"},")
            append(
                "\"ages\":[" +
                    proofRows.joinToString(",") {
                        "\"${esc(dev.eytb.gate.uploadedAtText(it.uploadedAt, now) ?: "-")}\""
                    } +
                    "],",
            )
            // **Thumbnail URL biçimi** (ticket 17 risk R2): extractor'ın gerçekten verdiği
            // adres + üç kalite seviyesinin ürettiği adres. Kalite eşlemesi tutmuyorsa
            // (tanınmayan host/biçim) üç değer **aynı** kalır ve bu satır bunu gösterir —
            // yani "ayar sessizce hiçbir şey yapmıyor" iddiası ölçülebilir olur.
            val sample = ordered.firstOrNull()?.thumbnailUrl
            append("\"thumbnail\":{")
            append("\"raw\":\"${esc(sample ?: "-")}\",")
            append("\"low\":\"${esc(dev.eytb.gate.ThumbnailTiers.urlFor(sample, dev.eytb.gate.ThumbnailQuality.LOW) ?: "-")}\",")
            append("\"medium\":\"${esc(dev.eytb.gate.ThumbnailTiers.urlFor(sample, dev.eytb.gate.ThumbnailQuality.MEDIUM) ?: "-")}\",")
            append("\"high\":\"${esc(dev.eytb.gate.ThumbnailTiers.urlFor(sample, dev.eytb.gate.ThumbnailQuality.HIGH) ?: "-")}\"}")
            // İki kapanış: `feed`, kök nesne.
            append("}}")
        }
    }

    /**
     * Kanal listeleri + süzgeç makbuzları (ticket 36, ADR-0007).
     *
     * Her liste için `items` = **kapıdan geçmiş** öğe sayısı (arayüzün gördüğü sayı).
     * `filtered` bölümü son liste açılışlarının makbuzları: `total` kaynaktan gelen,
     * `kept` allowlist'te kalan. `kept < total` ise süzgeç o listede en az bir öğeyi düşürdü.
     */
    private fun channelPlaylistsJson(
        container: AppContainer,
        channel: ChannelId,
        probePlaylist: String? = null,
    ): String {
        val name = container.channelName(channel)
        val playlists = container.content.channelPlaylists(channel)
        // Tek liste **kimlikle** de sorgulanabiliyor: kanal allowlist'ten çıktıktan sonra
        // `channelPlaylists` boş döner ama liste hâlâ açılabilir — o zaman ne olacağını
        // gösteren tek kanıt bu (`gelen=N kalan=0`).
        val probeItems = probePlaylist
            ?.let { id -> runCatching { container.content.playlistItems(id) }.getOrDefault(emptyList()) }
            ?.size
        val rows = playlists.joinToString(",") { playlist ->
            val items = runCatching { container.content.playlistItems(playlist.id) }.getOrDefault(emptyList())
            "{\"id\":\"${esc(playlist.id)}\",\"name\":\"${esc(playlist.name)}\"," +
                "\"declared\":${playlist.videoCount ?: -1},\"items\":${items.size}}"
        }
        val receipts = container.playlistFilters.recent().joinToString(",") { receipt ->
            "{\"playlist\":\"${esc(receipt.playlistId)}\",\"total\":${receipt.total}," +
                "\"kept\":${receipt.kept},\"filtered\":${receipt.filtered}}"
        }
        return buildString {
            append("{")
            append("\"channel\":\"${esc(channel.value)}\",")
            append("\"name\":\"${esc(name ?: "-")}\",")
            // Allowlist'te değilse kaynak **hiç çağrılmıyor**: liste boş, ağ isteği yok.
            append("\"allowed\":${container.decisionFor(channel) is PolicyDecision.Allowed},")
            append("\"count\":${playlists.size},")
            append("\"playlists\":[$rows],")
            if (probePlaylist != null) {
                append("\"probe\":{\"playlist\":\"${esc(probePlaylist)}\",\"items\":${probeItems ?: 0}},")
            }
            append("\"filtered\":[$receipts]")
            append("}")
        }
    }

    /**
     * `dump` **ana thread'de çalışamaz**: indeks satırlarını da okuyor ve Room yazar kilidi
     * yüzünden ana thread'de erişimi reddediyor ("Cannot access database on the main thread"
     * — cihazda ölçüldü). Bu yüzden `dump` üreten her yol `goAsync()` + thread kullanıyor.
     */
    /** `needle` metinde kaç kez geçiyor — kanıt grep'inin süreç içi karşılığı. */
    private fun occurrences(
        text: String,
        needle: String,
    ): Int {
        if (needle.isEmpty()) return 0
        var count = 0
        var index = text.indexOf(needle)
        while (index >= 0) {
            count++
            index = text.indexOf(needle, index + 1)
        }
        return count
    }

    private fun respondDump(context: Context, container: AppContainer, note: String? = null) {
        val pending = goAsync()
        Thread {
            try {
                respond(context, container, dump(container, note))
            } catch (t: Throwable) {
                respond(context, container, "{\"error\":\"${esc(t.message ?: t.javaClass.simpleName) }\"}")
            } finally {
                pending.finish()
            }
        }.start()
    }

    /** JSON'u hem logcat'e hem dosyaya yazar; dosya `adb shell cat` ile tek komutta okunur. */
    /**
     * **Gönderen kapısı** (ticket 70). İki kat:
     *
     * 1. **Manifest — asıl sınır, tüm API seviyelerinde.** Receiver
     *    `android:permission="android.permission.DUMP"` istiyor; `adb shell` DUMP taşır,
     *    sıradan bir uygulama taşımaz → AMS broadcast'i alıcıya ulaştırmadan reddeder.
     *    `minSdk 26` olduğu için API 26–33 de böylece korunur (orada gönderen uid'i hiç yok).
     * 2. **Kod — derinleştirme.** uid atfedilebiliyorsa yalnız kabuk (2000), kendi uid'imiz ve
     *    kök (0) geçer; [SenderGuard] yabancıyı **ve** bilinmeyeni reddeder.
     *
     * Ölçülen (Android 16): `adb shell am broadcast` için platform `getSentFromUid()` =
     * `INVALID_UID` döndürüyor — kabuk atfedilmiyor ("receiver cannot access the identity").
     * Bu yüzden uid yoksa isteği reddetmek köprüyü ve dolayısıyla tüm cihaz doğrulama
     * zincirini kapatırdı: o dalda sınırı **DUMP izni** tutuyor. Yabancı bir uid
     * atfedildiğinde ise hiçbir şey yapılmaz.
     */
    private fun senderAllowed(intent: Intent): Boolean {
        val sentFromUid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            getSentFromUid()
        } else {
            SenderGuard.UNKNOWN_UID
        }

        if (sentFromUid == SenderGuard.UNKNOWN_UID) {
            if (!unknownSenderWarned) {
                unknownSenderWarned = true
                Log.w(
                    TAG,
                    "gönderen uid'i yok (API ${Build.VERSION.SDK_INT}); " +
                        "sınır manifest izni: android.permission.DUMP",
                )
            }
            return true
        }

        if (SenderGuard.allowedSender(sentFromUid, Process.myUid())) return true

        // Tek satır, denetim kaydına **yazılmaz**: bu bir kapı kararı değil, kapının reddi.
        Log.w(TAG, "uid=$sentFromUid op=${intent.getStringExtra("op")} reddedildi")
        return false
    }

    /**
     * `ProbeActivity`'yi **kendi uid'imizden** açar. Manifest'te `exported="false"` olduğu
     * için dışarıdan `am start` ile açılamaz — eski komutun yerine geçen yol:
     *
     * ```
     * adb shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG \
     *   --es op probe --es cmd download --es video <id> --ez play true
     * ```
     *
     * `cmd` / `video` / `play` ekstraları aynen taşınır. Arka plandan etkinlik başlatma
     * (API 29+) engellenebilir: o durumda sessizce yutulmaz, `probe.json`'a `engellendi`
     * yazılır (kanıt okunurken "açıldı" sanılmasın).
     */
    @OptIn(UnstableApi::class)
    private fun respondProbe(context: Context, container: AppContainer, intent: Intent) {
        val target = Intent(context, ProbeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        intent.getStringExtra("cmd")?.let { target.putExtra("cmd", it) }
        intent.getStringExtra("video")?.let { target.putExtra("video", it) }
        if (intent.hasExtra("play")) target.putExtra("play", intent.getBooleanExtra("play", false))

        val how = try {
            context.startActivity(target)
            "acildi"
        } catch (e: Exception) {
            Log.w(TAG, "probe açılamadı: ${e.javaClass.simpleName}")
            "engellendi"
        }
        respond(context, container, "{\"probe\":\"$how\"}", file = "probe.json")
    }

    private fun respond(context: Context, container: AppContainer, json: String, file: String = "state.json") {
        Log.i(TAG, json)
        val dir = context.getExternalFilesDir("debug")
        val wrote = runCatching {
            dir?.mkdirs()
            val target = File(dir, file)
            target.writeText(json)
            target.absolutePath
        }.getOrNull()
        Log.i(TAG, "yazıldı: ${wrote ?: "(dış depolama yok)"}")
    }

    /**
     * **Sıfırlama makbuzu** (ticket 45). Sayılar kanıt: kaç depo, kaç dosya, hangisi
     * silinemedi. Kullanıcı verisi (profil adı, PIN, geçmiş satırı) **yok**.
     */
    private fun resetJson(report: ResetReport): String {
        val failed = report.failed.joinToString(",") { "\"${esc(it.name)}\"" }
        return "{\"op\":\"reset\",\"deleted\":true,\"outcome\":\"silindi\"," +
            "\"stores\":${report.stores},\"files\":${report.files}," +
            "\"failed\":[$failed],\"at\":\"${report.at}\"}"
    }

    /**
     * `pin-change` sonucunun tek kelimelik adı. **PIN değeri yazılmaz** — sonuç, değer değil.
     */
    private fun pinChangeNote(result: PinChangeResult): String = when (result) {
        is PinChangeResult.Changed -> "changed"
        is PinChangeResult.Locked -> "locked"
        is PinChangeResult.Unavailable -> "unavailable"
        is PinChangeResult.Incomplete -> "incomplete"
        is PinChangeResult.WrongCurrent -> "wrong-current failures=${result.failedCount}"
        is PinChangeResult.Weak -> "weak ${result.rule.id}"
        is PinChangeResult.Mismatch -> "mismatch"
    }

    /**
     * **Cihaz fikstürü**: PIN kaydını doğrudan yazar. Yalnız debug köprüsünde, yalnız
     * `app/src/debug`'te — ürün kodunda kuralı atlayan bir fonksiyon **yok**.
     *
     * Deneme merdiveni de sıfırlanıyor: yeni bir kayıt, eski kaydın hatalarını miras almaz
     * (ticket 41'in kuralı, fikstürde de aynı).
     */
    private fun installPinFixture(context: Context, value: String) {
        val chars = value.toCharArray()
        val record = try {
            PinHasher.create(chars)
        } finally {
            chars.fill('\u0000')
        }
        context.getSharedPreferences(ParentStore.PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(ParentStore.KEY_PIN_RECORD, record.serialize())
            .putBoolean(ParentStore.KEY_SETUP_DONE, true)
            .remove(ParentStore.KEY_FAILED_COUNT)
            .remove(ParentStore.KEY_LOCKED_UNTIL)
            .commit()
    }

    private fun dump(container: AppContainer, note: String? = null): String {
        val usage = container.usageToday()
        val budget = usage.budget
        val remaining = budget?.let { Minutes((it.value - usage.total.value).coerceAtLeast(0)) }
        val window = container.store.window()
        val allow = container.allowlist()
        val profiles = container.profiles()
        val activeProfile = container.activeProfile()

        val perChannel = usage.perChannel.entries.joinToString(",") { (id, min) ->
            "\"${esc(container.channelName(id) ?: id.value)}\":${min.value}"
        }

        // Profil başına **kullanım**: "iki profil birbirinin süresini görmez" iddiasının
        // cihazdaki tek kanıtı. Silme onayının sayıları da buradan geliyor.
        val profileRows = profiles.joinToString(",") { profile ->
            val u = container.usageOf(profile.id)
            val b = u.budget
            val rem = b?.let { Minutes((it.value - u.total.value).coerceAtLeast(0)) }
            buildString {
                append("{")
                append("\"id\":\"${esc(profile.id.value)}\",")
                append("\"name\":\"${esc(profile.name)}\",")
                append("\"position\":${profile.position},")
                append("\"active\":${profile.id == activeProfile.id},")
                append("\"total\":${u.total.value},")
                append("\"budget\":${b?.value ?: "null"},")
                append("\"remaining\":${rem?.value ?: "null"},")
                append("\"channels\":${profile.allowList.size},")
                append("\"window\":")
                val w = profile.window
                if (w == null) append("null") else append("{\"start\":\"${w.start}\",\"end\":\"${w.end}\"}")
                append("}")
            }
        }

        return buildString {
            append("{")
            append("\"app\":\"eytb\",\"debug\":true,")
            // Çevrimdışı bayrağı (ticket 46): tek bakışta "bayrak açık mı" okunsun.
            // `offline:true` görüldüğünde "ağ bozuk" teşhisi kurulmasın — bu bilinçli
            // bir test bayrağı, süreç ölünce kendiliğinden `false`'a döner.
            append("\"offline\":${Offline.enabled},")
            // **Oynatma arızası sayacı** (ticket 77): son 7 günün tür başına sayısı. Üç türün
            // **hepsi** yazılıyor (`0` dahil), yani "sayaç kurulmadı" ile "hiç arıza yok"
            // ayrılabiliyor. Kimlik yok: yalnız enum adı ve tamsayı.
            run {
                val counts = container.failureSummary()
                append("\"failures\":{")
                append(
                    dev.eytb.playback.FailureKind.entries.joinToString(",") { kind ->
                        "\"${kind.name}\":${counts[kind] ?: 0}"
                    },
                )
                append("},")
            }
            // Tanıtım bayrağı (ticket 51): "tanıtım neden çıktı / neden çıkmadı" sorusunun
            // tek bakışta cevabı. `PinState.Ready` iken bayrak false olsa bile tanıtım
            // gösterilmez — o karar `introVisible()` ayrı alanıdır.
            append("\"intro\":{\"seen\":${container.introSeen()},")
            append("\"visible\":${container.introVisible()}},")
            append("\"profile\":{")
            append("\"active\":\"${esc(activeProfile.id.value)}\",")
            append("\"name\":\"${esc(activeProfile.name)}\",")
            append("\"count\":${profiles.size}")
            append("},")
            append("\"profiles\":[$profileRows],")
            append("\"usage\":{")
            append("\"total\":${usage.total.value},")
            append("\"remaining\":${remaining?.value ?: "null"},")
            append("\"budget\":${budget?.value ?: "null"},")
            append("\"cycleStart\":\"${usage.cycleStart ?: "-"}\",")
            append("\"perChannel\":{$perChannel}")
            append("},")
            append("\"session\":{")
            append("\"parentUnlocked\":${container.session.unlocked},")
            append("\"lockReason\":\"${container.lockReason ?: "-"}\",")
            append("\"failedPinAttempts\":${container.session.failedCount()},")
            // **PIN değiştirme kanıtı** (ticket 41): bekleme bitişi ve olay kaydı. Satır
            // `Instant|olay` biçiminde; PIN değeri hiçbir alanda yok.
            append("\"pinLockedUntil\":\"${container.session.lockedUntil() ?: "-"}\",")
            append("\"pinEvents\":[${container.pinEvents().joinToString(",") { "\"${esc(it)}\"" }}]")
            append("},")
            append("\"config\":{")
            append("\"allowlist\":[${allow.joinToString(",") { "\"${esc(it.value)}\"" }}],")
            // Kanal adları + son bilinen anlık görüntü: ekrandaki satır sayısını **ve**
            // künyeyi köprüden doğrulayabilmek için (ticket 19 kanıtı).
            append("\"channels\":[")
            append(
                allow.joinToString(",") { id ->
                    val name = container.channelName(id)
                    val last = container.channelSnapshots.lastVideoAt(id)
                    // **Tavan kanıtı** (ticket 24): tavan, bugün o kanaldan geçen süre,
                    // tavandan kalan ve kapının o kanal için **o anki** kararı. Sayısal
                    // doğrulama tap'le değil bu satırla yapılıyor.
                    val cap = activeProfile.caps[id]
                    val used = usage.perChannel[id]?.value ?: 0L
                    val capLeft = cap?.let { Minutes((it.value - used).coerceAtLeast(0)) }
                    val decision = container.decisionFor(id)
                    "{\"id\":\"${esc(id.value)}\",\"name\":\"${esc(name ?: "-")}\"," +
                        "\"lastVideoAt\":\"${last ?: "-"}\"," +
                        "\"cap\":${cap?.value ?: "null"}," +
                        "\"used\":$used," +
                        "\"capRemaining\":${capLeft?.value ?: "null"}," +
                        "\"decision\":\"${decisionName(decision)}\"," +
                        // Çocuğun **göreceği** cümle (ticket 24: ret hangi sınıra takıldığını
                        // söyler). Ekranda görülemediğinde iddia buradan doğrulanıyor.
                        "\"refusal\":\"${esc(denySentence(decision, window))}\"}"
                },
            )
            append("],")
            append("\"window\":")
            if (window == null) append("null")
            else append("{\"start\":\"${window.start}\",\"end\":\"${window.end}\"}")
            append("},")
            append("\"feedVisit\":\"${container.lastFeedVisit() ?: "-"}\",")
            // **Denetim kaydı** (ticket 18): veli ekranının "reddedilen denemeler" bölümünün
            // sayısal kanıtı. `count` depodaki satır sayısı, `rows` ekranın gördüğü son satırlar
            // (en yeni önce). Gerekçe **enum adı** olarak yazılıyor: ekrandaki kısa etiketin
            // (`denialLabel`) hangi gerekçeden türrediği böylece birebir karşılaştırılabilir.
            val denials = container.denials()
            append("\"audit\":{")
            append("\"kept\":${dev.eytb.SqliteDenialLog.KEPT_PER_PROFILE},")
            append("\"shown\":${dev.eytb.SqliteDenialLog.SHOWN},")
            append("\"count\":${container.denialCount()},")
            append(
                "\"rows\":[" +
                    denials.joinToString(",") { denial ->
                        "{\"at\":\"${denial.at}\"," +
                            "\"reason\":\"${denial.reason.name}\"," +
                            "\"label\":\"${esc(dev.eytb.denialLabel(denial.reason))}\"," +
                            "\"video\":\"${esc(denial.video.value)}\"," +
                            "\"channel\":\"${esc(denial.channel.value)}\"," +
                            "\"channelName\":\"${esc(denial.channelName ?: "-")}\"," +
                            "\"title\":\"${esc(denial.title ?: "-")}\"}"
                    } +
                    "]},",
            )
            // **Görünüm tercihleri** (ticket 17): dört anahtar + oynatmaya uygulanan tavan.
            // Ekrandaki seçim ile depodaki değerin aynı olduğunun sayısal kanıtı buradan
            // alınıyor; `cap` veri tasarrufu anahtarının **gerçekten** 480'e indiğini gösterir.
            append("\"appearance\":{")
            append("\"theme\":\"${container.themeMode().name}\",")
            append("\"layout\":\"${container.feedLayout().name}\",")
            append("\"thumb\":\"${container.thumbnailQuality().name}\",")
            append("\"dataSaver\":${container.dataSaver()},")
            append("\"cap\":${container.streamHeightCap()}")
            append("},")
            // **Altyazı tercihi** (ticket 16): global anahtar (D9). Ekranda görülen anahtarla
            // depodaki değerin aynı olduğunun sayısal kanıtı buradan alınıyor.
            append("\"subtitles\":{")
            append("\"defaultOn\":${container.subtitleDefaultOn()}")
            append("},")
            append("\"clock\":{")
            append("\"trusted\":\"${container.clock.tick().instant}\",")
            append("\"anchorBoot\":${container.clock.anchor().bootCount}")
            append("},")
            // **İzleme geçmişi + "Tekrar izle"** (ticket 12). Sayısal kanıt buradan:
            // `rows` kalıcı satır sayısı, `shelf` allowlist süzgecinden geçen şerit,
            // `positions` ise konumun süreç ölümünden sonra **aynı** kaldığının kanıtı
            // (dump → force-stop → aç → dump).
            val watchRows = container.watchRows()
            val shelf = container.continueWatching()
            // **Geçmiş sekmesi** (ticket 20): ekranın gördüğü satırlar. `visible` allowlist
            // süzgecinden geçmiş hâli, `resume` "Devam et" bölümü. Kanal çıkarılınca
            // `visible` düşerken `rows` **aynı kalmalı**: süzme gizliyor, silmiyor.
            val history = container.history()
            append("\"watch\":{")
            append("\"profile\":\"${esc(container.activeProfile().id.value)}\",")
            append("\"rows\":${watchRows.size},")
            append("\"visible\":${history.total},")
            append("\"resume\":${history.resume.size},")
            append("\"past\":${history.past.size},")
            append("\"shelf\":[${shelf.joinToString(",") { "\"${esc(it.video.value)}\"" }}],")
            append(
                "\"positions\":{" +
                    watchRows.joinToString(",") {
                        "\"${esc(it.video.value)}\":${it.positionMs}"
                    } +
                    "},",
            )
            append(
                "\"finished\":[" +
                    watchRows.filter { it.isFinished }
                        .joinToString(",") { "\"${esc(it.video.value)}\"" } +
                    "],",
            )
            // Geçmiş sekmesinin **gördüğü** sıra (en yeni önce): "Devam et" bölümü ve alt
            // liste. Ekrandaki satır sayısıyla birebir karşılaştırılabilir (ticket 20).
            append(
                "\"resumeIds\":[" +
                    history.resume.joinToString(",") { "\"${esc(it.video.value)}\"" } +
                    "],",
            )
            append(
                "\"pastIds\":[" +
                    history.past.joinToString(",") { "\"${esc(it.video.value)}\"" } +
                    "]",
            )
            append("}")
            // **Listeler** (ticket 21): ekranın gördüğü hâl. `visible` allowlist süzgecinden
            // geçmiş, `total` ham satır sayısı — "gizlenir, silinmez" farkı burada.
            append(",\"playlists\":{")
            append(playlistJson(container))
            append("}")
            // **Yerel indeks** (ticket 29): "0 -> N video" kanıtının sayıları. `rows`
            // ebeveyn ekranındaki satırların birebir aynısı (aktif profilin kanalları).
            append(",\"index\":{")
            append(indexJson(container))
            append("}")
            // **İndirmeler** (ticket 27): ekranın gördüğü satırlar ("listed") ve **kapının**
            // o diskteki dosya için verdiği karar ("playable"). İkisi ayrı yazılıyor çünkü
            // kanal allowlist'ten çıkarıldığında olan tam olarak bu: satır gizlenir
            // (listed=false), dosya silinmez, karar Refused'a döner (playable=false).
            // "Silmeden gizleme" iddiasının sayısal kanıtı `records` sayısının sabit kalması.
            append(",\"downloads\":{")
            append(downloadsJson(container))
            append("}")
            if (note != null) append(",\"note\":\"${esc(note)}\"")
            append("}")
        }
    }

    /** Kapının kararı — JSON'da tek ad: "neden oynatılmıyor"un sayısal kanıtı. */
    private fun decisionName(decision: PolicyDecision): String = when (decision) {
        is PolicyDecision.Allowed -> "Allowed"
        is PolicyDecision.Denied -> decision.reason.name
    }

    /** Kararın çocuğa söylenecek cümlesi; izin varsa `-`. Metin `:app`'te tek yerde. */
    private fun denySentence(decision: PolicyDecision, window: dev.eytb.policy.Window?): String =
        when (decision) {
            is PolicyDecision.Allowed -> "-"
            is PolicyDecision.Denied -> dev.eytb.refusalText(decision.reason, window)
        }

    // ───────────────────────────── `op ui` (ticket 61) ─────────────────────────────

    /**
     * `op ui` — **eylemli** düğümlerin kompakt listesi; ekran görüntüsünün metin karşılığı.
     *
     * ```
     * adb shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op ui
     * adb shell cat /sdcard/Android/data/dev.eytb/files/debug/ui.json
     * ```
     *
     * Neden ayrı dosya (`ui.json`, `state.json` değil): ikisi çok farklı boyutta ve çok
     * farklı sıklıkta okunuyor; biri diğerini ezerse ajan **eski** bir durumu taze sanır.
     * `tools/ui.sh` bu yüzden önce dosyayı siler, sonra yayını gönderir, sonra okur.
     *
     * **Kaynak: Compose semantik ağacı.** `uiautomator dump` değil — o başka bir sürecin
     * ağacıdır, 2 saniye sürer ve 28 KB'tır (ölçüldü, `docs/research/agent-ui-testing.md`
     * §1). Burada ağaç zaten bellekte: etkinliğin `decorView`'ı altındaki
     * `AndroidComposeView`'ın **public** `getSemanticsOwner()` metodu (yansıma yalnız bu
     * tek çağrı için) → `SemanticsOwner.rootSemanticsNode` ve oradan aşağı.
     *
     * **Sözleşme.** `label` = `contentDescription`, yoksa `text`; ikisi de yoksa düğüm
     * **yazılmaz** (etiketsiz kutu ajanın işine yaramaz). Etiket çocukta, eylem atada ise
     * `bounds` **atanın** kutusudur (`agent-ui-testing.md` §2: metin tıklanabilir değildir).
     * Varsayılan çıktı yalnız **kendi** eylemi olan düğümler; `--es match <alt metin>`
     * verildiğinde etiketli **her** düğüm taranır ("Henüz indirme yok" gibi düz metin de
     * bulunabilsin diye) ve yalnız eşleşenler yazılır.
     *
     * **Boyut bütçesi 1200 bayt.** Aşılırsa feed kartları (sekme olmayan, sondaki düğümler)
     * düşürülür; üst bar ve sekmeler kalır — ajanın "neredeyim" cevabı kabukta, kartlar
     * tekrar üretilebilir içerik.
     */
    private fun respondUi(context: Context, container: AppContainer, intent: Intent) {
        val match = intent.getStringExtra("match")?.trim()?.takeIf { it.isNotEmpty() }
        // Bayrak **metin** olarak okunuyor: `getBooleanExtra` bir String değerde tür uyarısını
        // yutup `false` döner, yani `--es text true` sessizce hiçbir şey yapmazdı.
        val withText = textFlagRequested(intent.getStringExtra("text"))
        val json = runCatching { uiJson(match, withText) }.getOrElse { t ->
            "{\"screen\":\"${esc(UiSink.screen())}\",\"nodes\":[],\"error\":\"${esc(t.javaClass.simpleName)}\"}"
        }
        // Ana thread: semantik ağaç yalnız orada tutarlı okunur ve `onReceive` zaten ana
        // thread'de. Dosya yazımı ~1 KB, `dump`'ın Room okuması gibi bloklayıcı değil.
        respond(context, container, json, file = "ui.json")
    }

    private fun uiJson(match: String?, withText: Boolean): String {
        val screen = UiSink.screen()
        val activity = UiSink.activity()
            ?: return "{\"screen\":\"$screen\",\"nodes\":[],\"error\":\"arayuz yok\"}"
        val decor = activity.window?.decorView
            ?: return "{\"screen\":\"$screen\",\"nodes\":[],\"error\":\"pencere yok\"}"
        val owner = semanticsOwner(decor)
            ?: return "{\"screen\":\"$screen\",\"nodes\":[],\"error\":\"semantik agac yok\"}"

        // `boundsInWindow` pencere koordinatıdır; `input tap` **ekran** koordinatı ister.
        val origin = IntArray(2).also { decor.getLocationOnScreen(it) }
        val all = ArrayList<Probe>(64)
        runCatching { collectNodes(owner.rootSemanticsNode, null, origin, all, 0) }

        val query = match?.let { TurkishFold.fold(it) }?.takeIf { it.isNotEmpty() }
        val nodes =
            (when {
                query == null -> all.filter { uiInclude(it.own, it.role, withText) }
                else -> all.filter { TurkishFold.fold(it.label).contains(query) }.take(UI_MATCH_LIMIT)
            }).distinctBy { uiKey(it.label, it.role, it.bounds.toString()) }
        return fit(screen, nodes, withText)
    }

    /** Etiketli + eylemli düğümleri ağaç sırasında toplar ([depth] yalnız taşkın ağaç freni). */
    private fun collectNodes(
        node: SemanticsNode?,
        inherited: Rect?,
        origin: IntArray,
        out: MutableList<Probe>,
        depth: Int,
    ) {
        if (node == null || depth > 60 || out.size >= 400) return
        val config = runCatching { node.config }.getOrNull() ?: return
        val box =
            runCatching {
                node.boundsInWindow.translate(origin[0].toFloat(), origin[1].toFloat())
            }.getOrNull() ?: return

        val clickable = config.contains(SemanticsActions.OnClick)
        val editable =
            config.contains(SemanticsProperties.EditableText) || config.contains(SemanticsActions.SetText)
        val role = if (config.contains(SemanticsProperties.Role)) config[SemanticsProperties.Role] else null
        // **Sıfır alanlı düğüm eylemli sayılmaz.** Geri dönüşüm havuzundaki/ekran dışı bir
        // öğe `[0,0,0,0]` kutusuyla görünüyor (cihazda ölçüldü): ajan onu tıklanabilir sanıp
        // sol üst köşeye dokunurdu — "koordinat ıskası"nın köprü içindeki hâli. Git ama yazma.
        val usable = box.width > 0.5f && box.height > 0.5f
        val own = usable && (clickable || editable || role != null)
        val action = if (own) box else inherited

        if (usable) {
            labelOf(config)?.let { out.add(Probe(it, roleName(role, clickable, editable), action ?: box, own)) }
        }

        runCatching { node.children }.getOrNull()?.forEach {
            collectNodes(it, action, origin, out, depth + 1)
        }
    }

    /**
     * `contentDescription` **önce**, `text` sonra — a11y düzeltmesi ikisini de kullanıyor ve
     * CD, düğmenin `text`'i boşken bile okunur bir ad verir. İkisi de boşsa `null`: anonim
     * kutu yazılmaz.
     */
    private fun labelOf(config: SemanticsConfiguration): String? {
        val description =
            if (config.contains(SemanticsProperties.ContentDescription)) {
                config[SemanticsProperties.ContentDescription].firstOrNull { it.isNotBlank() }
            } else {
                null
            }
        val text =
            if (config.contains(SemanticsProperties.Text)) {
                config[SemanticsProperties.Text].joinToString(" ") { it.text }.takeIf { it.isNotBlank() }
            } else {
                null
            }
        val label = (description ?: text)?.replace('\n', ' ')?.trim() ?: return null
        if (label.isEmpty()) return null
        return label
    }

    private fun roleName(role: androidx.compose.ui.semantics.Role?, clickable: Boolean, editable: Boolean): String =
        when {
            role == androidx.compose.ui.semantics.Role.Tab -> "tab"
            role == androidx.compose.ui.semantics.Role.Checkbox -> "checkbox"
            role == androidx.compose.ui.semantics.Role.Switch -> "switch"
            role == androidx.compose.ui.semantics.Role.RadioButton -> "radio"
            role == androidx.compose.ui.semantics.Role.DropdownList -> "dropdown"
            editable -> "field"
            clickable -> "button"
            else -> "text"
        }

    /**
     * **Eylem sınırını** bulan tek yer: düğümün kendisi eylemliyse o, değilse **en yakın
     * eylemli atası**. `AndroidComposeView`'a yansıma: sınıf `internal`, metodu public;
     * alternatifi uiautomator dump'ı (2 050 ms, 28 KB) ya da `testTag` yaymak olurdu.
     */
    private fun semanticsOwner(root: View): SemanticsOwner? {
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeLast()
            val owner =
                runCatching {
                    view.javaClass.methods
                        .firstOrNull { it.name == "getSemanticsOwner" && it.parameterCount == 0 }
                        ?.invoke(view) as? SemanticsOwner
                }.getOrNull()
            if (owner != null) return owner
            if (view is ViewGroup) for (i in 0 until view.childCount) stack.addLast(view.getChildAt(i))
        }
        return null
    }

    /**
     * Bütçeyi tutan kırpma: sondaki kartlar düşer, **sekmeler kalır**.
     *
     * `withText` (ticket 69) ise kırpma **yok**: metin modu "kopya görünüyor mu" sorusunu
     * cevaplamak için var, yarım liste o soruyu yanlış cevaplar. Sınır aşılırsa düğüm yerine
     * çağıranı **daraltmaya** yönlendiren bir hata yazılır ([uiTooBigJson]).
     */
    private fun fit(screen: String, nodes: List<Probe>, withText: Boolean = false): String {
        if (withText) {
            val json = encodeUi(screen, nodes)
            val bytes = json.toByteArray(Charsets.UTF_8).size
            return if (bytes > UI_TEXT_BUDGET) {
                uiTooBigJson(screen, bytes, nodes.size, UI_TEXT_BUDGET)
            } else {
                json
            }
        }
        val kept = ArrayList(nodes)
        var json = encodeUi(screen, kept)
        while (kept.size > 6 && json.toByteArray(Charsets.UTF_8).size > UI_JSON_BUDGET) {
            val drop = kept.indexOfLast { it.role != "tab" }
            if (drop < 0) break
            kept.removeAt(drop)
            json = encodeUi(screen, kept)
        }
        return json
    }

    private fun encodeUi(screen: String, nodes: List<Probe>): String =
        buildString {
            append("{\"screen\":\"").append(esc(screen)).append("\",\"nodes\":[")
            nodes.forEachIndexed { index, node ->
                if (index > 0) append(',')
                val b = node.bounds
                // Kırpma **yazarken**: arama `--es match` tam etiket üzerinde çalışmaya
                // devam etsin (uzun bir kartın sonundaki kelime de bulunabilsin).
                val cut = node.label.length > UI_LABEL_MAX
                val label =
                    if (cut) node.label.take(UI_LABEL_MAX - 1) + "…" else node.label
                append("{\"label\":\"").append(esc(label)).append('"')
                // Kırpma **gizli değil**: `cut:true` görülünce ajan "uygulama kesti" diye
                // yorum yapmaz; gerekirse `--es match` ile o düğümü tam arar.
                if (cut) append(",\"cut\":true")
                append(",\"role\":\"").append(node.role)
                append("\",\"bounds\":[")
                append(b.left.roundToInt()).append(',').append(b.top.roundToInt()).append(',')
                append(b.right.roundToInt()).append(',').append(b.bottom.roundToInt())
                append("]}")
            }
            append("]}")
        }

    /** Tek düğümün özeti; JSON'a yazılmadan önce toplanıyor (kırpma boyutu görebilsin diye). */
    private class Probe(val label: String, val role: String, val bounds: Rect, val own: Boolean)

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", " ")

    private companion object {
        const val ACTION = "dev.eytb.DEBUG"
        const val TAG = "EytbDebug"
    }
}

/**
 * `--es text true` bayrağı (ticket 69).
 *
 * Neden `getBooleanExtra` değil: `am broadcast --es text true` değeri **String** olarak
 * yollar, `Bundle.getBoolean` de tür uyuşmazlığını yutup varsayılana (`false`) düşer —
 * bayrak hiç çalışmazdı. Saf tutuldu ki "true yazınca metin de gelir" iddiası testte kanıtlansın.
 */
internal fun textFlagRequested(raw: String?): Boolean = when (raw?.trim()?.lowercase()) {
    "on", "true", "1" -> true
    else -> false
}

/**
 * Düğüm süzgeci: her zaman **kendi eylemi** olan düğümler; `--text` ile düz metin (`role=text`)
 * de dâhil — "Kaldığın yerden" gibi bir başlığın **kopyasını** doğrulamak için (ticket 69).
 */
internal fun uiInclude(own: Boolean, role: String, withText: Boolean): Boolean =
    own || (withText && role == "text")

/** Düğüm kimliği: aynı düğüm iki kez yazılmasın (aynı etiket + rol + kutu = aynı düğüm). */
internal fun uiKey(label: String, role: String, bounds: String): String =
    label + "\u0000" + role + "\u0000" + bounds

/**
 * `--text` bütçesi aşıldığında dönen gövde: **sessiz kırpma yok**, çağıran `--es match` ile
 * daraltmaya yönlendirilir (`tools/ui.sh` bu hatayı görüp eylemli düğümlere düşer).
 */
internal fun uiTooBigJson(screen: String, bytes: Int, nodes: Int, limit: Int): String {
    fun q(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
    return "{\"screen\":\"" + q(screen) + "\",\"nodes\":[],\"error\":\"cok buyuk: " +
        "$bytes bayt > $limit (nodes=$nodes) -- --es match ile daraltin\"}"
}

/**
 * `op offline` değerini çözer: `on|true|1` → `true`, `off|false|0` → `false`, gerisi
 * `null` (hata).
 *
 * Ayrı duruyor çünkü `BroadcastReceiver.onReceive` bir `Context` istiyor, bu fonksiyon
 * istemiyor — bayrağın sessizce yanlış değere dönmesi (ör. `"o"` yazıp `off` sanmak)
 * test edilebilsin diye saf tutuldu. Tanınmayan değerde bayrak **değişmez**: `null`
 * dönüyor ve çağıran hata yazıyor, yani yazım hatası ağ katmanını açık/kapalı bırakmıyor.
 */
internal fun offlineRequested(raw: String?): Boolean? = when (raw?.trim()?.lowercase()) {
    "on", "true", "1" -> true
    "off", "false", "0" -> false
    else -> null
}

/**
 * `op profile-delete` gövdesi — **saf komut**, Android tipi almıyor.
 *
 * Ayrı duruyor çünkü iddiası test edilebilir olmalı ("köprü de son profili silmez"):
 * `BroadcastReceiver.onReceive` bir `Context` istiyor, bu fonksiyon istemiyor. Parametreler
 * bilinçli olarak **dışarıdan**: `profileIds` depoyu okur, `delete` yazar. Test ikisini de
 * kendi kurabildiği için "reddedildiğinde silme **çağrılmadı**" iddiası doğrulanabiliyor.
 *
 * Sıra: eksik/geçersiz kimlik → **kararı uygula** → ancak izin varsa sil. Karar
 * ([ProfileDeletion.decide]) köprünün kendi kontrolüdür; `delete` da aynı kuralı uyguluyor
 * (iki kat, çünkü köprü ikinci bir giriş yolu ve kuralı atlamamalı).
 */
internal fun profileDeleteCommand(
    raw: String?,
    profileIds: () -> List<ProfileId>,
    delete: (ProfileId) -> ProfileDeletion,
): String {
    fun q(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")

    if (raw.isNullOrBlank()) {
        return "{\"op\":\"profile-delete\",\"deleted\":false,\"error\":\"profil kimliği eksik\"}"
    }
    val target = runCatching { ProfileId(raw.trim()) }.getOrNull()
        ?: return "{\"op\":\"profile-delete\",\"deleted\":false,\"error\":\"geçersiz profil kimliği\"}"

    val ids = profileIds()
    val decision = ProfileDeletion.decide(ids, target)
    val outcome =
        if (decision is ProfileDeletion.Allowed) {
            // Karar izin verdi: silme **şimdi** çağrılır ve onun sonucu yazılır.
            delete(target)
        } else {
            decision
        }

    val deleted = outcome is ProfileDeletion.Allowed
    val remaining = if (deleted) (ids.size - 1).coerceAtLeast(0) else ids.size
    val reason = when (outcome) {
        is ProfileDeletion.Allowed -> null
        is ProfileDeletion.RefusedLastProfile -> dev.eytb.ProfileDeleteTexts.LAST_PROFILE_REASON
        is ProfileDeletion.NotFound -> "profil yok"
    }

    return buildString {
        append("{\"op\":\"profile-delete\",")
        append("\"target\":\"${q(target.value)}\",")
        append("\"deleted\":$deleted,")
        append("\"outcome\":\"${outcome.outcome}\",")
        append("\"remaining\":$remaining")
        if (reason != null) append(",\"reason\":\"${q(reason)}\"")
        append("}")
    }
}
