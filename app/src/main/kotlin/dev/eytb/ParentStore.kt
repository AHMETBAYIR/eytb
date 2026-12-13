package dev.eytb

import android.content.Context
import android.content.SharedPreferences
import dev.eytb.auth.AttemptState
import dev.eytb.auth.AttemptStore
import dev.eytb.auth.PinRecord
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.Schedule
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import java.time.Instant

/**
 * **Ebeveyn modu**'nun ebeveyn tarafından ayarlanan, süreç ölürse kaybolmaması gereken
 * hâli: PIN kaydı, **kanal allowlist**, **günlük bütçe**, **program penceresi** ve
 * kalıcı deneme sayacı.
 *
 * ## Neden düz `SharedPreferences` (ADR-0004)
 *
 * PIN kaydı bir **hash**'tir, sır değil. `EncryptedSharedPreferences` deprecated ve
 * hash'i şifrelemek tehdit modelini değiştirmiyor. Asıl koruma Linux UID sandbox'ı +
 * `allowBackup="false"`; ikincisi burada zorunlu, yoksa yedekten geri yükleme PIN'i ve
 * allowlist'i geri getirirdi.
 *
 * ## Fail-closed
 *
 * `setup_done` işareti ile PIN kaydı **iki ayrı gerçek**. İşaret var ama kayıt yok ya da
 * çözümlenemiyorsa [PinState.Broken] döner ve uygulama kilitli kalır; "kurulum yapılmamış"
 * varsayımına **düşülmez** — o düşüş, kaydı bozan herkese yeni PIN belirleme hakkı verirdi.
 * Tek çıkış yolu uygulama verisini temizlemek; bu ekranda yazıyor.
 *
 * ## Neden deneme sayacı `commit()`
 *
 * `apply()` yazmayı diske asenkron bırakır. Süreç, yanlış denemeden hemen sonra
 * öldürülürse sayaç artışı kaybolur ve süreç öldürmek **ücretsiz deneme** kazandırır.
 * `AttemptLimiter` bu yüzden sayacı doğrulamadan **önce** yazar; burada da `commit()`
 * ile senkron yazılıyor (ADR-0004 son madde).
 */
class ParentStore(context: Context) : AttemptStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ PIN kaydı

    /** PIN kaydının durumu. Ekran seçimi buna göre yapılır. */
    fun pinState(): PinState {
        val setupDone = prefs.getBoolean(KEY_SETUP_DONE, false)
        val serialized = prefs.getString(KEY_PIN_RECORD, null)

        if (!setupDone) {
            // Kurulum hiç yapılmadı. Kayıt varsa (yarım kalmış kurulum) yine de
            // kurulum sayılmaz: işaret olmadan PIN doğrulanamaz.
            return PinState.NeedsSetup
        }

        val record = serialized?.let { PinRecord.parse(it) }
        return if (record == null) PinState.Broken else PinState.Ready(record)
    }

    /** Yeni PIN kaydı + kurulum işareti **tek** commit'te: ikisi ayrı düşmemeli. */
    fun savePin(record: PinRecord) {
        prefs.edit()
            .putString(KEY_PIN_RECORD, record.serialize())
            .putBoolean(KEY_SETUP_DONE, true)
            .commit()
    }

    // ------------------------------------------------------------ kanal allowlist

    fun allowlistIds(): Set<ChannelId> =
        prefs.getStringSet(KEY_ALLOWLIST, emptySet()).orEmpty()
            .filter { it.isNotBlank() }
            .map { ChannelId(it) }
            .toSet()

    /** Kanalların görünen adları; allowlist kimlik kümesinden ayrı tutuluyor. */
    fun channelNames(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (id in prefs.getStringSet(KEY_ALLOWLIST, emptySet()).orEmpty()) {
            prefs.getString(NAME_PREFIX + id, null)?.let { out[id] = it }
        }
        return out
    }

    fun channelName(id: ChannelId): String? = prefs.getString(NAME_PREFIX + id.value, null)

    /**
     * Kanalı allowlist'e ekler. Zaten varsa `false` döner — arayüz "eklendi" ile
     * "zaten listede" arasındaki farkı söyleyebilsin.
     */
    fun addChannel(id: ChannelId, name: String): Boolean {
        val current = prefs.getStringSet(KEY_ALLOWLIST, emptySet()).orEmpty()
        if (current.contains(id.value)) {
            // Ad sonradan öğrenildiyse güncelle.
            if (prefs.getString(NAME_PREFIX + id.value, null) != name) {
                prefs.edit().putString(NAME_PREFIX + id.value, name).commit()
            }
            return false
        }

        prefs.edit()
            .putStringSet(KEY_ALLOWLIST, current + id.value)
            .putString(NAME_PREFIX + id.value, name)
            .commit()
        return true
    }

    fun removeChannel(id: ChannelId) {
        val current = prefs.getStringSet(KEY_ALLOWLIST, emptySet()).orEmpty()
        prefs.edit()
            .putStringSet(KEY_ALLOWLIST, current - id.value)
            .remove(NAME_PREFIX + id.value)
            .commit()
    }

    // ------------------------------------------------------------------- bütçe

    /** `null` = yapılandırılmamış. `PolicyEngine` bu durumda **hiçbir şeye** izin vermez. */
    fun budget(): Minutes? {
        if (!prefs.contains(KEY_BUDGET_MINUTES)) return null
        val value = prefs.getInt(KEY_BUDGET_MINUTES, -1)
        return if (value < 0) null else Minutes(value.toLong())
    }

    fun saveBudget(minutes: Minutes?) {
        val editor = prefs.edit()
        if (minutes == null) editor.remove(KEY_BUDGET_MINUTES) else editor.putInt(KEY_BUDGET_MINUTES, minutes.value.toInt())
        editor.commit()
    }

    // ----------------------------------------------------------- program penceresi

    /**
     * Tek **program penceresi**, her gün aynı. Gün bazlı editör v1 kapsamı dışında;
     * `Schedule.everyDay` zaten günü güne eşliyor.
     */
    fun window(): Window? {
        val start = timeOfDay(KEY_WINDOW_START) ?: return null
        val end = timeOfDay(KEY_WINDOW_END) ?: return null
        return runCatching { Window(start, end) }.getOrNull()
    }

    fun saveWindow(window: Window) {
        prefs.edit()
            .putInt(KEY_WINDOW_START, window.start.hour * 100 + window.start.minute)
            .putInt(KEY_WINDOW_END, window.end.hour * 100 + window.end.minute)
            .commit()
    }

    /** Yapılandırılmış pencere yoksa [Schedule.EMPTY] — kapı yine fail-closed. */
    fun schedule(): Schedule = window()?.let {
        Schedule.everyDay(it.start.hour, it.start.minute, it.end.hour, it.end.minute)
    } ?: Schedule.EMPTY

    // -------------------------------------------------------------------- görünüm

    /**
     * **Dinamik renk opt-in** (`FW Theme.kt:219-226`): varsayılan `false`, yani sıcak
     * Cream Paper paleti. Açıkken ve API ≥ 31'de sistem (duvar kâğıdı) renkleri kullanılır.
     */
    fun dynamicColor(): Boolean = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)

    fun saveDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).commit()
    }

    private fun timeOfDay(key: String): TimeOfDay? {
        if (!prefs.contains(key)) return null
        val packed = prefs.getInt(key, -1)
        if (packed < 0) return null
        return runCatching { TimeOfDay(hour = packed / 100, minute = packed % 100) }.getOrNull()
    }

    // --------------------------------------------------------------- deneme sayacı

    override fun load(): AttemptState {
        val failed = prefs.getInt(KEY_FAILED_COUNT, 0)
        val lockedUntil = if (prefs.contains(KEY_LOCKED_UNTIL)) {
            runCatching { Instant.ofEpochMilli(prefs.getLong(KEY_LOCKED_UNTIL, 0L)) }.getOrNull()
        } else {
            null
        }
        return AttemptState(failedCount = failed, lockedUntil = lockedUntil)
    }

    /** `commit()` — bkz. sınıf KDoc'u. */
    override fun save(state: AttemptState) {
        val until = state.lockedUntil
        val editor = prefs.edit()
            .putInt(KEY_FAILED_COUNT, state.failedCount)
        if (until == null) {
            editor.remove(KEY_LOCKED_UNTIL)
        } else {
            editor.putLong(KEY_LOCKED_UNTIL, until.toEpochMilli())
        }
        editor.commit()
    }

    private companion object {
        /**
         * Ayrı dosya adı bilinçli: PIN kaydı ile `setup_done` işareti aynı dosyada ama
         * ayrı anahtarlarda. Ad, "bu dosya ebeveyn ayarlarıdır"ı söylüyor ki yanlış
         * dosyayı silen bir yama fail-open üretmesin.
         */
        const val PREFS_FILE = "eytb_parent"
        const val KEY_PIN_RECORD = "pin_record"
        const val KEY_SETUP_DONE = "setup_done"
        const val KEY_ALLOWLIST = "allowlist"
        const val NAME_PREFIX = "name_"
        const val KEY_BUDGET_MINUTES = "budget_minutes"
        const val KEY_WINDOW_START = "window_start"
        const val KEY_WINDOW_END = "window_end"
        const val KEY_FAILED_COUNT = "failed_count"
        const val KEY_LOCKED_UNTIL = "locked_until"

        /** Görünüm: sistem renkleri (varsayılan kapalı, sıcak palet). */
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
    }
}

/** PIN kaydının okunabilirlik durumu. [Broken] fail-closed: tek çıkış veriyi temizlemek. */
sealed interface PinState {

    /** Hiç kurulum yapılmadı: ilk çalıştırma ekranı. */
    data object NeedsSetup : PinState

    data class Ready(val record: PinRecord) : PinState

    /** İşaret var, kayıt yok/bozuk: uygulama **kilitli**. */
    data object Broken : PinState
}
