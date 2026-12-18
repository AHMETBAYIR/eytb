package dev.eytb

import android.content.Context
import android.content.SharedPreferences
import dev.eytb.auth.AttemptState
import dev.eytb.auth.AttemptStore
import dev.eytb.auth.ParentPinStore
import dev.eytb.auth.PinRecord
import dev.eytb.gate.ThumbnailQuality
import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DeviceTimeZones
import dev.eytb.policy.Minutes
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileDeletion
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * **Ebeveyn modu**'nun ebeveyn tarafından ayarlanan, süreç ölürse kaybolmaması gereken
 * hâli: PIN kaydı, **profiller** (allowlist + bütçe + pencere + kanal tavanları) ve kalıcı
 * deneme sayacı.
 *
 * ## Profil (ADR-0006)
 *
 * Uygulama birden fazla çocuk için kullanılır: her **profil** kendi **kanal allowlist**'ini,
 * kendi **günlük bütçe**'sini ve kendi **program penceresi**'ni taşır. Bu dosya o modelin
 * depo karşılığıdır — kullanım dakikaları burada değil, `SqliteBudgetJournal`'da
 * (`profile_id` ile) durur.
 *
 * Sıra `profiles_order` anahtarında **tek satır** olarak tutulur: ebeveyn "yukarı/aşağı"
 * dediğinde yalnız bu liste yeniden yazılır, profil verilerine dokunulmaz. `Profile.position`
 * bu listenin indeksidir.
 *
 * ## Göç: mevcut kurulum `default` profiline devredilir
 *
 * Profil desteğinden önce allowlist, bütçe ve pencere **tekil** anahtarlardaydı. İlk açılışta
 * ([migrateIfNeeded]) bunlar `default` profiline **kopyalanır**; eski anahtarlar **silinmez**.
 * Kopyalama bilinçli: yarıda kalan bir göçte eski değerler hâlâ yerinde olduğu için veri
 * kaybı olmaz — ve "sessiz veri kaybı yasak" (ADR-0006) bir kural ise göç kodu da ona uyar.
 * Bütçe dakikaları ayrı bir göçle (`SqliteBudgetJournal` v1 → v2) `default` profiline geçer.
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
class ParentStore(context: Context) : ParentPinStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    init {
        migrateIfNeeded()
        migrateClockSettingsIfNeeded()
        ensureProfileDefaults()
    }

    // ------------------------------------------------------------------- profiller

    /**
     * Profiller, **sıralı**. Hiçbiri yoksa bu bir hata değil: göç her zaman en az
     * `default` profilini kurar, çünkü kurallar bir profile bağlı olmadan yorumlanamaz.
     */
    fun profiles(): List<Profile> {
        val ids = profileOrder()
        return ids.mapIndexedNotNull { index, rawId ->
            val id = runCatching { ProfileId(rawId) }.getOrNull() ?: return@mapIndexedNotNull null
            readProfile(id, position = index)
        }
    }

    /** Profil kimlikleri, sıralı. Silme/yeniden sıralama yalnız bu listeyi değiştirir. */
    fun profileIds(): List<ProfileId> =
        profileOrder().mapNotNull { runCatching { ProfileId(it) }.getOrNull() }

    fun profile(id: ProfileId): Profile? =
        profileIds().indexOf(id).takeIf { it >= 0 }?.let { readProfile(id, position = it) }

    /** **Aktif** profil — motor, allowlist, bütçe, pencere hep bunun üzerinden okunur. */
    fun activeProfile(): Profile = profile(activeProfileId()) ?: profiles().firstOrNull() ?: defaultProfile()

    fun activeProfileId(): ProfileId {
        val stored = prefs.getString(KEY_ACTIVE, null)
        val ids = profileIds()
        val current = stored?.let { runCatching { ProfileId(it) }.getOrNull() }
        return current?.takeIf { it in ids } ?: ids.firstOrNull() ?: ProfileId.DEFAULT
    }

    fun setActiveProfile(id: ProfileId) {
        if (id !in profileIds()) return
        prefs.edit().putString(KEY_ACTIVE, id.value).commit()
    }

    /**
     * Yeni profil. Kimlik **üretilir** ve bir daha kullanılmaz: silinen bir profilin
     * dakikaları yeni bir çocuğa miras kalmamalı (ADR-0006).
     */
    fun addProfile(name: String): Profile {
        val id = ProfileId("p-" + java.util.UUID.randomUUID().toString().take(8))
        val order = profileOrder().toMutableList()
        order.add(id.value)
        prefs.edit()
            .putString(KEY_ORDER, order.joinToString(SEPARATOR))
            .putString(key(id, KEY_NAME), name.trim())
            .putStringSet(key(id, KEY_ALLOWLIST), emptySet())
            // Yeni profil de taze kurulumun varsayılanlarıyla doğar: bütçe/pencere olmadan
            // `PolicyEngine` hiçbir şeye izin vermez ve ebeveyn kanal eklediği hâlde
            // "Kurulum tamamlanmamış" kilidine takılırdı (saha raporu). Ebeveyn ekrandan
            // değiştirebilir; silmek mümkün değil, yani varsayılan "hiç yazılmamış" hâli kapatır.
            .putInt(key(id, KEY_BUDGET), DEFAULT_BUDGET_MINUTES)
            .putInt(key(id, KEY_WINDOW_START), DEFAULT_WINDOW_START_HHMM)
            .putInt(key(id, KEY_WINDOW_END), DEFAULT_WINDOW_END_HHMM)
            .commit()
        return readProfile(id, position = order.lastIndex) ?: defaultProfile()
    }

    fun renameProfile(id: ProfileId, name: String) {
        if (name.isBlank()) return
        prefs.edit().putString(key(id, KEY_NAME), name.trim()).commit()
    }

    /** Profili bir adım yukarı/aşağı taşır. Uçlarda hiçbir şey yapmaz. */
    fun moveProfile(id: ProfileId, delta: Int): Boolean {
        val order = profileOrder().toMutableList()
        val from = order.indexOf(id.value)
        if (from < 0) return false
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (to == from) return false
        order.removeAt(from)
        order.add(to, id.value)
        prefs.edit().putString(KEY_ORDER, order.joinToString(SEPARATOR)).commit()
        return true
    }

    /**
     * Silme **kararı**, yazmadan: ebeveyn ekranının düğmesi ve debug köprüsü aynı kuralı
     * okur (ticket 44). Ayrı bir "son profil mi" kontrolü yok — tek kaynak `:policy`.
     */
    fun profileDeletion(id: ProfileId): ProfileDeletion = ProfileDeletion.decide(profileIds(), id)

    /**
     * Profili **ve** bütün ayarlarını siler. Son profil silinmez: her çocuk bir profile
     * sahip olmak zorunda, "profil yok" durumu hiçbir kuralın ifade edemediği bir hâl.
     *
     * Karar (ticket 44) `:policy`'de veriliyor; bu metot onu **uygular**, kendi kuralını
     * kurmaz. Reddedilen silme `false` değil [ProfileDeletion.RefusedLastProfile] döner:
     * "sildim mi?" sorusunun cevabı sessiz bir boolean olmamalı, gerekçesi okunabilmeli.
     *
     * Kullanım dakikaları burada silinmez — `SqliteBudgetJournal` ve defter ayrı
     * temizlenir (`AppContainer.deleteProfile`): iki depo tek yerden sırayla boşaltılır.
     */
    fun removeProfile(id: ProfileId): ProfileDeletion {
        val decision = ProfileDeletion.decide(profileIds(), id)
        if (decision !is ProfileDeletion.Allowed) return decision

        val order = profileOrder().toMutableList()
        if (!order.remove(id.value)) return ProfileDeletion.NotFound(id)

        val editor = prefs.edit()
        for (suffix in PROFILE_KEYS) editor.remove(key(id, suffix))
        // Kanal adları ve kanal tavanları da o profile aitti: `prof_<id>_ch_<kanal>` ve
        // `prof_<id>_cap_<kanal>` anahtarları temizlenir. Tavan silinmezse, aynı kanal
        // başka bir profile eklendiğinde görünmez bir sınır miras kalırdı.
        for (prefix in PROFILE_KEY_PREFIXES.map { key(id, it) }) {
            for (name in prefs.all.keys.filter { it.startsWith(prefix) }) editor.remove(name)
        }

        editor.putString(KEY_ORDER, order.joinToString(SEPARATOR))
        if (prefs.getString(KEY_ACTIVE, null) == id.value) {
            editor.putString(KEY_ACTIVE, order.first())
        }
        editor.commit()
        return decision
    }

    // ------------------------------------------------------------------ PIN kaydı

    /**
     * PIN kaydının durumu. Ekran seçimi buna göre yapılır.
     *
     * Karar [decidePinState]'te: saf fonksiyon, çünkü `:app`'in JVM testinde bu sınıf
     * kurulamıyor (Context ister) ama kural test edilmek zorunda.
     */
    fun pinState(): PinState = decidePinState(
        setupDone = prefs.getBoolean(KEY_SETUP_DONE, false),
        serialized = prefs.getString(KEY_PIN_RECORD, null),
    )

    /**
     * Kayıttan **okunabilir** hâl: `null` = yok ya da bozuk — ikisi de fail-closed (ADR-0004).
     *
     * `:auth` kuralları bu ayrımı görmez ([pinState] ekran seçimi için ayırıyor): doğrulanacak
     * kayıt yoksa PIN değiştirme de kapı da açılmaz.
     */
    override fun pinRecord(): PinRecord? = (pinState() as? PinState.Ready)?.record

    /**
     * Yeni PIN kaydı + kurulum işareti **tek** commit'te: ikisi ayrı düşmemeli.
     *
     * Ticket 78: **cihaz düzeyi sabit saat dilimi**nin varsayılanı ilk PIN kurulumundaki
     * cihaz dilimidir ve burada kalıcılaşır. Kayıt zaten varsa (göç) o kalır; cihazın
     * sonradan değişen Android dilimi bu değeri ezmez.
     */
    override fun savePin(record: PinRecord) {
        val zone = DeviceTimeZones.resolveOnPinSetup(
            prefs.getString(KEY_DEVICE_ZONE, null),
            ZoneId.systemDefault(),
        )
        val editor = prefs.edit()
            .putString(KEY_PIN_RECORD, record.serialize())
            .putBoolean(KEY_SETUP_DONE, true)
            .putString(KEY_DEVICE_ZONE, zone.id)
        // Doğrulanmış bir gün yoksa taban gün kurulum anındaki sabit dilimde bugündür.
        if (!prefs.contains(KEY_CLOCK_VALIDATED_AT)) {
            editor.putLong(KEY_CLOCK_BASELINE_DAY, LocalDate.now(zone).toEpochDay())
        }
        editor.commit()
    }

    // ------------------------------------ saat dilimi ve doğrulama (ticket 78 · 79)

    /**
     * **Cihaz düzeyinde sabit saat dilimi** — bütün profiller aynı dilimi paylaşır.
     * Kayıt yoksa (henüz PIN kurulmadı) o anki cihaz dilimi döner; kalıcı kayıt
     * [savePin] ve göçte yazılır. Android dilimi sonradan değişse bile bu değer değişmez.
     */
    fun deviceZone(): ZoneId =
        DeviceTimeZones.parseOrNull(prefs.getString(KEY_DEVICE_ZONE, null)) ?: ZoneId.systemDefault()

    fun saveDeviceZone(zone: ZoneId) {
        prefs.edit().putString(KEY_DEVICE_ZONE, zone.id).commit()
    }

    /** Son sunucu/vanası doğrulamasının anı; `null` = hiç doğrulanmadı (ticket 79). */
    fun clockValidatedAt(): Instant? =
        if (prefs.contains(KEY_CLOCK_VALIDATED_AT)) {
            Instant.ofEpochMilli(prefs.getLong(KEY_CLOCK_VALIDATED_AT, 0L))
        } else {
            null
        }

    fun saveClockValidatedAt(at: Instant) {
        prefs.edit().putLong(KEY_CLOCK_VALIDATED_AT, at.toEpochMilli()).commit()
    }

    /**
     * Şimdiye dek görülen **en büyük** sunucu zamanı (monoton taban; ADR-0019). Bayat `Date`
     * yanıtları (bir gün geride CDN/önbellek) süreç yeniden başladıktan sonra da yok sayılsın
     * diye kalıcıdır. Yoksa `null`.
     */
    fun clockServerSeen(): Instant? =
        if (prefs.contains(KEY_CLOCK_SERVER_SEEN)) {
            Instant.ofEpochMilli(prefs.getLong(KEY_CLOCK_SERVER_SEEN, 0L))
        } else {
            null
        }

    fun saveClockServerSeen(at: Instant) {
        prefs.edit().putLong(KEY_CLOCK_SERVER_SEEN, at.toEpochMilli()).commit()
    }

    /** Hiç doğrulanmamışken kabul edilen taban gün (ilk açılış günü). */
    fun clockBaselineDay(): LocalDate? =
        if (prefs.contains(KEY_CLOCK_BASELINE_DAY)) {
            LocalDate.ofEpochDay(prefs.getLong(KEY_CLOCK_BASELINE_DAY, 0L))
        } else {
            null
        }

    fun saveClockBaselineDay(day: LocalDate) {
        prefs.edit().putLong(KEY_CLOCK_BASELINE_DAY, day.toEpochDay()).commit()
    }

    // ------------------------------------------------------- tanıtım (ticket 51)

    /**
     * **Tanıtım gösterildi mi** — `intro_seen`, **cihaz düzeyinde** (profil değil).
     *
     * Kapsam bilinçli `setup_done` ve PIN kaydıyla aynı, çünkü muhatap cihazın velisi:
     * 1. **İlk açılışta profil yok.** Profil başına bayrak ya var olmayan bir kimliğe
     *    yazılırdı ya da (bkz. [activeProfile]'un sentetik `default`u) ilk gerçek profilin
     *    gölgesinde kalırdı → tanıtım **ikinci kez** gelirdi.
     * 2. **İkinci çocuk = ikinci tanıtım.** Veli, ikinci profili eklerken aynı anlatımı
     *    yeniden okumak zorunda kalırdı.
     * 3. **Profil silme bayrağı etkilemez** (ticket 44): bayrak cihazda kaldığı için dönmez.
     *
     * Yeni depo açılmadı (9. değil): bu dosya [wipeForGood] ile **bütünüyle** silindiği için
     * `ResetStore.PARENT` bayrağı bedava temizliyor, `ResetPlan`/`ResetPlanTest` değişmiyor.
     */
    fun introSeen(): Boolean = prefs.getBoolean(KEY_INTRO_SEEN, false)

    /** `intro_seen = true`. `.commit()`: dosyadaki bütün yazımlar gibi (ADR-0004). */
    fun markIntroSeen() {
        prefs.edit().putBoolean(KEY_INTRO_SEEN, true).commit()
    }

    /**
     * Bayrağı **açıkça** yazar — yalnız debug köprüsü içindir (ticket 51).
     *
     * Üründe tek yön vardır ([markIntroSeen]); `false` yalnız bir cihazı yeniden ilk açılış
     * durumuna sokup tanıtımı **yeniden görmek** için gerekir.
     */
    fun setIntroSeen(value: Boolean) {
        prefs.edit().putBoolean(KEY_INTRO_SEEN, value).commit()
    }

    /**
     * **Sıfırlama** (ticket 45): bu dosyadaki **her** anahtar gider — PIN kaydı,
     * `setup_done`, `intro_seen`, profiller, allowlist, bütçe, pencere, tavanlar, tercihler
     * ve deneme sayacı.
     *
     * `commit()` bilinçli, `apply()` değil: sıfırlamadan sonra süreç bitiyor ve "yarıda
     * kalmış sıfırlama" diye bir hâl olmamalı. `setup_done` silindiği için bir sonraki
     * açılış [PinState.NeedsSetup] — yani eski PIN **reddedilir**, çünkü doğrulanacak kayıt
     * kalmamıştır. `intro_seen` de aynı dosyada: sıfırlama tanıtımı geri getirir (ticket 51),
     * ve bunun için `ResetPlan`'a bir satır **eklenmedi**.
     */
    fun wipeForGood(): Boolean = prefs.edit().clear().commit()

    // ---------------------------------------------------- PIN olay kaydı (ticket 41)

    /**
     * **PIN olay kaydı** — olay yazılır, **değer yazılmaz**.
     *
     * Neden içerik kapısının denetim kaydına (`eytb_audit.db`, ticket 18) yazılmıyor: o tablo
     * bir **ret** satırı — zaman, gerekçe, video ve kanal taşıyor (GLOSSARY "Denetim kaydı").
     * PIN değişiminin videosu yok; sahte bir video kimliği yazmak, olmayan bir olayı varmış
     * gibi göstermek ve "hangi video reddedildi" sorusuna yanlış cevap vermek olurdu. Bu
     * yüzden ayrı ve **sınırlı** bir halka: son [MAX_PIN_EVENTS] satır, ebeveyn dosyasında.
     *
     * Satır biçimi `Instant|olay`; PIN'in kendisi hiçbir alana giremez.
     */
    fun recordPinEvent(at: Instant, event: String) {
        val line = at.toString() + EVENT_FIELD + event.replace(EVENT_FIELD, " ")
        val kept = (pinEvents() + line).takeLast(MAX_PIN_EVENTS)
        prefs.edit().putString(KEY_PIN_EVENTS, kept.joinToString(SEPARATOR)).commit()
    }

    /** En yeni sonda — `dump` kanıtı ve testler buradan okur. */
    fun pinEvents(): List<String> =
        prefs.getString(KEY_PIN_EVENTS, null)
            ?.split(SEPARATOR)
            ?.filter { it.isNotBlank() }
            .orEmpty()

    // ------------------------------------------------------------ kanal allowlist
    //
    // Ebeveyn ekranı kanal yönetiminde **hedef profil** seçer (`addChannel(profile, …)` vb.);
    // aktif profil değiştirilmeden başka profilin kanalları düzenlenebilir. Profil parametresi
    // verilmeyen eski çağrılar aktif profil üzerinde çalışmaya devam eder.

    fun allowlistIds(): Set<ChannelId> = allowlistIds(activeProfileId())

    fun allowlistIds(profile: ProfileId): Set<ChannelId> =
        allowlistFrom(
            keys = prefs.all.keys,
            prefix = key(profile, CHANNEL_NAME_PREFIX),
            legacy = prefs.getStringSet(key(profile, KEY_ALLOWLIST), emptySet()).orEmpty(),
        )

    /** Kanalların görünen adları; allowlist kimlik kümesinden ayrı tutuluyor. */
    fun channelName(id: ChannelId): String? = channelName(activeProfileId(), id)

    fun channelName(profile: ProfileId, id: ChannelId): String? =
        prefs.getString(key(profile, CHANNEL_NAME_PREFIX + id.value), null)

    /**
     * Kanalı aktif profilin allowlist'ine ekler. Zaten varsa `false` döner — arayüz
     * "eklendi" ile "zaten listede" arasındaki farkı söyleyebilsin.
     *
     * **Tek satır yazılır** (parity #20): üyelik, kanal başına anahtarın **kendisidir**
     * (`prof_<id>_ch_<kanal> = ad`). Eskiden üyelik tek bir `StringSet`'ti ve her ekleme
     * kümenin tamamını yeniden yazıyordu: araya giren ikinci ekleme birincinin kanalını
     * sessizce siliyordu (son yazan kazanır). Kopya kaynağı NewPipe'ın ölçülmüş kuralı:
     * ekleme bir **satır** işlemidir, listenin yeniden yazımı değil
     * (`SubscriptionDAO.kt:92-99` — `@Insert(onConflict = IGNORE)` + `@Transaction`).
     * Aynı soru artık aynı biçimde saklanıyor: kanal adı, tavan ve üyelik de kanal başına
     * anahtar (`cap_<kanal>` zaten öyleydi).
     */
    fun addChannel(id: ChannelId, name: String): Boolean = addChannel(activeProfileId(), id, name)

    /** [id] kanalını **[profile]** allowlist'ine ekler (aktif profili değiştirmez). */
    fun addChannel(profile: ProfileId, id: ChannelId, name: String): Boolean {
        val wasMember = allowlistIds(profile).contains(id)
        // Ad sonradan öğrenilmiş olabilir: satır yine tek yazım.
        prefs.edit().putString(key(profile, CHANNEL_NAME_PREFIX + id.value), name).commit()
        return !wasMember
    }

    fun removeChannel(id: ChannelId) = removeChannel(activeProfileId(), id)

    /** [id] kanalını **[profile]** allowlist'inden (ad + tavanıyla) çıkarır. */
    fun removeChannel(profile: ProfileId, id: ChannelId) {
        val current = prefs.getStringSet(key(profile, KEY_ALLOWLIST), emptySet()).orEmpty()
        prefs.edit()
            .putStringSet(key(profile, KEY_ALLOWLIST), current - id.value)
            .remove(key(profile, CHANNEL_NAME_PREFIX + id.value))
            // İzin gitti, **tavan** da gitsin (ticket 24: yetim tavan kalmasın).
            .remove(key(profile, CAP_PREFIX + id.value))
            .commit()
    }

    // ------------------------------------------------------ kanal sınırları (ticket 24)
    //
    // Kanal başına **günlük tavan**, dakika. Boş harita = tavan yok — `0` ile
    // karıştırılmamalı: `0` "bu kanaldan hiç izletme", yokluk "tavan konmamış".
    //
    // Tavanlar allowlist'e **bağlı** doğuyor: yazma yalnız listede olan kanala, okuma
    // yalnız hâlâ listede olan kanalı döndürür. İki yön de aynı kuralı korur (yetim tavan
    // yok); `Profile.activeCaps` aynı filtreyi bir kez daha uyguluyor, çünkü fail-closed
    // tarafta ucuz olan **karardan** uzak tutmaktır.

    fun caps(): Map<ChannelId, Minutes> = caps(activeProfileId())

    fun caps(profile: ProfileId): Map<ChannelId, Minutes> {
        val allow = allowlistIds(profile)
        if (allow.isEmpty()) return emptyMap()

        val prefix = key(profile, CAP_PREFIX)
        return prefs.all.entries
            .mapNotNull { (name, value) ->
                if (!name.startsWith(prefix)) return@mapNotNull null
                val minutes = value as? Int ?: return@mapNotNull null
                val channel = runCatching { ChannelId(name.removePrefix(prefix)) }.getOrNull()
                    ?: return@mapNotNull null
                if (channel !in allow) return@mapNotNull null
                channel to Minutes(minutes.toLong().coerceAtLeast(0))
            }
            .toMap()
    }

    /** Aktif profilde bir kanalın tavanı; `null` = tavan yok. */
    fun cap(id: ChannelId): Minutes? = caps()[id]

    /** [profile] profilinde [id] kanalının tavanı; `null` = tavan yok. */
    fun cap(profile: ProfileId, id: ChannelId): Minutes? = caps(profile)[id]

    /**
     * Tavanı yazar; `null` tavanı **kaldırır** — kanal aynı gün yeniden açılır, çünkü
     * karar tavanı her seferinde depodan okuyor (`AppContainer.engine()`).
     *
     * `false` döner: kanal allowlist'te değilse, ya da değer [MAX_CAP_MINUTES]'i aşıyorsa.
     * Sessizce kırpmak "30 dk yazdım, 1440 oldu" gibi bir yalan üretirdi; yazmamak dürüst.
     */
    fun saveCap(id: ChannelId, minutes: Minutes?): Boolean = saveCap(activeProfileId(), id, minutes)

    /** [profile] profilinde [id] kanalının tavanını yazar; `null` kaldırır. */
    fun saveCap(profile: ProfileId, id: ChannelId, minutes: Minutes?): Boolean {
        if (id !in allowlistIds(profile)) return false
        if (minutes != null && minutes.value > MAX_CAP_MINUTES) return false

        val capKey = key(profile, CAP_PREFIX + id.value)
        val editor = prefs.edit()
        if (minutes == null) editor.remove(capKey) else editor.putInt(capKey, minutes.value.toInt())
        editor.commit()
        return true
    }

    // ------------------------------------------------------------------- bütçe

    /** `null` = yapılandırılmamış. `PolicyEngine` bu durumda **hiçbir şeye** izin vermez. */
    /** Sessiz kısımları atla — **cihaz tercihi** (altyazı tercihi gibi global, D9 mantığı). */
    fun skipSilence(): Boolean = prefs.getBoolean(KEY_SKIP_SILENCE, false)

    fun saveSkipSilence(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SKIP_SILENCE, enabled).commit()
    }

    /**
     * **"Önce hızlı aç" tercihi** (2026-12-17, ADR-0038): açıkken yeni oynatma önce **en hızlı
     * açılan** seçimle başlar (H.264/≤480p; yedek yolda token istemeyen HLS), tercih edilen
     * kaynak (AV1 → VP9 → H.264) arka planda çözülüp oynatma başlayınca aynı konumdan devralır.
     * Kapalıyken tercih edilen kaynak doğrudan beklenir. **Varsayılan açık** (2026-12-17 ürün
     * sahibi); açıkça kapatmış kullanıcı `false` olarak kalır. Anahtar adı geçmiş uyumluluk
     * için `prefer_auto_quality` kaldı (0.12.8'de ABR varsayılanıydı, 0.12.10'da hızlı başlangıç).
     */
    fun preferAutoQuality(): Boolean = prefs.getBoolean(KEY_PREFER_AUTO_QUALITY, true)

    fun savePreferAutoQuality(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PREFER_AUTO_QUALITY, enabled).commit()
    }

    fun budget(): Minutes? = budget(activeProfileId())

    fun budget(profile: ProfileId): Minutes? {
        val budgetKey = key(profile, KEY_BUDGET)
        if (!prefs.contains(budgetKey)) return null
        val value = prefs.getInt(budgetKey, -1)
        return if (value < 0) null else Minutes(value.toLong())
    }

    fun saveBudget(minutes: Minutes?) {
        val editor = prefs.edit()
        val budgetKey = key(activeProfileId(), KEY_BUDGET)
        if (minutes == null) editor.remove(budgetKey) else editor.putInt(budgetKey, minutes.value.toInt())
        editor.commit()
    }

    // ----------------------------------------------------------- program penceresi

    /**
     * Tek **program penceresi**, her gün aynı. Gün bazlı editör v1 kapsamı dışında;
     * `Schedule.everyDay` zaten günü güne eşliyor.
     */
    fun window(): Window? = window(activeProfileId())

    fun window(profile: ProfileId): Window? {
        val start = timeOfDay(key(profile, KEY_WINDOW_START)) ?: return null
        val end = timeOfDay(key(profile, KEY_WINDOW_END)) ?: return null
        return runCatching { Window(start, end) }.getOrNull()
    }

    fun saveWindow(window: Window) {
        val profile = activeProfileId()
        prefs.edit()
            .putInt(key(profile, KEY_WINDOW_START), window.start.hour * 100 + window.start.minute)
            .putInt(key(profile, KEY_WINDOW_END), window.end.hour * 100 + window.end.minute)
            // Tek pencere kaydı çoklu/hafta sonu kaydını **geçersiz kılar** (ikisi bir arada
            // kalırsa `schedule` hangisini okuduğu belirsiz olurdu; son yazılan kazanır).
            .remove(key(profile, KEY_WINDOWS_WEEKDAY))
            .remove(key(profile, KEY_WINDOWS_WEEKEND))
            .commit()
    }

    /**
     * **Hafta içi / hafta sonu** pencereleri (ADR-0029) — her gün kendi listesini taşır
     * (çoklu pencere). İlk hafta içi pencere eski tek-pencere anahtarlarına da yazılır:
     * ebeveyn ekranındaki zaman alanları ve eski okuma yolları aynı değeri görsün.
     */
    /** Ham çoklu/hafta sonu pencere metinleri (`windows_weekday`, `windows_weekend`) — UI alanları. */
    fun windowsText(profile: ProfileId = activeProfileId()): Pair<String, String> =
        prefs.getString(key(profile, KEY_WINDOWS_WEEKDAY), null).orEmpty() to
            prefs.getString(key(profile, KEY_WINDOWS_WEEKEND), null).orEmpty()

    /** Gün anahtarlı **ek süre** (ADR-0030): `bonus_<yyyy-MM-dd>` → dakika. */
    fun bonus(profile: ProfileId, day: String): Long =
        prefs.getLong(key(profile, KEY_BONUS_PREFIX + day), 0L)

    fun grantBonus(profile: ProfileId, day: String, minutes: Long): Long {
        val next = bonus(profile, day) + minutes.coerceAtLeast(0)
        prefs.edit().putLong(key(profile, KEY_BONUS_PREFIX + day), next).commit()
        return next
    }

    fun saveWindows(weekday: List<Window>, weekend: List<Window>) {
        val profile = activeProfileId()
        val first = weekday.firstOrNull() ?: weekend.firstOrNull()
        val editor = prefs.edit()
            .putString(key(profile, KEY_WINDOWS_WEEKDAY), WindowCodec.encode(weekday))
            .putString(key(profile, KEY_WINDOWS_WEEKEND), WindowCodec.encode(weekend.ifEmpty { weekday }))
        if (first != null) {
            editor
                .putInt(key(profile, KEY_WINDOW_START), first.start.hour * 100 + first.start.minute)
                .putInt(key(profile, KEY_WINDOW_END), first.end.hour * 100 + first.end.minute)
        }
        editor.commit()
    }

    // ------------------------------------------------------------- günlük güncelleme

    /** Son günlük güncelleme denetiminin yerel günü (`YYYY-MM-DD`); yoksa `null`. */
    fun updateCheckDay(): String? = prefs.getString(KEY_UPDATE_CHECK_DAY, null)

    fun saveUpdateCheckDay(day: String) {
        prefs.edit().putString(KEY_UPDATE_CHECK_DAY, day).commit()
    }

    /** Güncelleme popup'ının en son gösterildiği yerel gün (`YYYY-MM-DD`); yoksa `null`. */
    fun updatePromptDay(): String? = prefs.getString(KEY_UPDATE_PROMPT_DAY, null)

    fun saveUpdatePromptDay(day: String) {
        prefs.edit().putString(KEY_UPDATE_PROMPT_DAY, day).commit()
    }

    // ------------------------------------------------- anonim kullanım sayacı (ADR-0041)

    /** Ebeveyn anahtarı — **varsayılan açık** (ürün sahibi kararı, 2026-12-18). */
    fun usageCounterEnabled(): Boolean = prefs.getBoolean(KEY_USAGE_COUNTER, true)

    fun saveUsageCounterEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USAGE_COUNTER, enabled).commit()
    }

    /** Rastgele kurulum kimliği (128-bit hex); ilk çağrıda üretilip kalıcı yazılır. */
    fun usageInstallId(): String {
        prefs.getString(KEY_USAGE_INSTALL_ID, null)
            ?.takeIf(UsagePing::isValidInstallId)
            ?.let { return it }
        val fresh = UsagePing.newInstallId()
        prefs.edit().putString(KEY_USAGE_INSTALL_ID, fresh).commit()
        return fresh
    }

    /** Anonim sayacın en son gönderildiği (ya da denendiği) yerel gün; yoksa `null`. */
    fun usagePingDay(): String? = prefs.getString(KEY_USAGE_PING_DAY, null)

    fun saveUsagePingDay(day: String) {
        prefs.edit().putString(KEY_USAGE_PING_DAY, day).commit()
    }

    // -------------------------------------------------------------------- görünüm

    /**
     * **Karanlık mod** (ticket 17, D11): `SYSTEM` / `LIGHT` / `DARK`. Cihaz başına —
     * gerekçe [AppTheme] KDoc'unda. Varsayılan `SYSTEM`.
     */
    fun themeMode(): AppTheme = AppTheme.fromName(prefs.getString(KEY_THEME_MODE, null))

    fun saveThemeMode(mode: AppTheme) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).commit()
    }

    /**
     * **Feed düzeni**: liste veya ızgara. Varsayılan **liste** (ticket 17).
     * `revision` anahtarına bağlı yazma değil: `AppContainer.saveFeedLayout` sürümü artırır.
     */
    fun feedLayout(): FeedLayout = FeedLayout.fromName(prefs.getString(KEY_FEED_LAYOUT, null))

    fun saveFeedLayout(layout: FeedLayout) {
        prefs.edit().putString(KEY_FEED_LAYOUT, layout.name).commit()
    }

    /**
     * **Thumbnail kalitesi**: düşük / orta / yüksek. Varsayılan `HIGH` — bugünkü davranış
     * (extractor'ın verdiği en büyük görsel) korunur, yani mevcut kurulumda görsel değişmez.
     *
     * Tip `:gate`'ten geliyor ([dev.eytb.gate.ThumbnailQuality]): URL eşlemesi de orada
     * (`ThumbnailTiers`), Android'siz test edilebiliyor.
     */
    fun thumbnailQuality(): ThumbnailQuality =
        ThumbnailQuality.fromName(prefs.getString(KEY_THUMBNAIL_QUALITY, null))

    fun saveThumbnailQuality(quality: ThumbnailQuality) {
        prefs.edit().putString(KEY_THUMBNAIL_QUALITY, quality.name).commit()
    }

    /**
     * **Veri tasarrufu** (D12): açıkken oynatma tavanı 480p. Thumbnail kalitesini **ezmez** —
     * iki ayrı anahtar, gizli bağ yok. Varsayılan kapalı.
     */
    fun dataSaver(): Boolean = prefs.getBoolean(KEY_DATA_SAVER, false)

    fun saveDataSaver(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DATA_SAVER, enabled).commit()
    }

    /**
     * **Dinamik renk opt-in** (`FW Theme.kt:219-226`): varsayılan `false`, yani sıcak
     * Cream Paper paleti. Açıkken ve API ≥ 31'de sistem (duvar kâğıdı) renkleri kullanılır.
     *
     * Görünüm **cihaz** ayarıdır, profil ayarı değil: aynı tablette iki çocuk aynı temayı
     * görür — bu bir kısıt değil, kapsam kararı (ticket 17).
     */
    fun dynamicColor(): Boolean = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)

    fun saveDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).commit()
    }

    /**
     * **Altyazı varsayılan açık** — oynatıcı yeni bir videoyu açtığında altyazı açılsın mı?
     *
     * Neden **profil başına değil** (ticket 16, D9): altyazı tercihi dil tercihidir ve dil
     * çocuğa özgü değil, cihazın/evin ayarıdır. `dynamic_color` ile aynı kapta duruyor ama
     * gerekçesi "görünüm" değil "dil"; ikisi de cihaz ayarı olduğu için global anahtar.
     *
     * Varsayılan **kapalı**: altyazı, açıkça istenmedikçe videonun üstüne yazı koymaz.
     * Açıkken bile yalnız **cihaz diline uyan** parça seçilir (`EytbPlayerScreen`); rastgele
     * bir dil açmak, çocuğa anlamadığı bir metni göstermek olurdu.
     */
    fun subtitleDefaultOn(): Boolean = prefs.getBoolean(KEY_SUBTITLE_DEFAULT_ON, false)

    fun saveSubtitleDefaultOn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SUBTITLE_DEFAULT_ON, enabled).commit()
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

    // --------------------------------------------------------------------- iç işler

    private fun profileOrder(): List<String> =
        prefs.getString(KEY_ORDER, null)
            ?.split(SEPARATOR)
            ?.filter { it.isNotBlank() }
            ?.distinct()
            .orEmpty()

    private fun readProfile(id: ProfileId, position: Int): Profile {
        val allowList = AllowList(allowlistIds(id))
        return Profile(
            id = id,
            name = prefs.getString(key(id, KEY_NAME), null)?.takeIf { it.isNotBlank() } ?: "Profil",
            position = position,
            allowList = allowList,
            budget = budget(id),
            window = window(id),
            caps = caps(id),
            weekdayWindows = WindowCodec.decode(prefs.getString(key(id, KEY_WINDOWS_WEEKDAY), null)),
            weekendWindows = WindowCodec.decode(prefs.getString(key(id, KEY_WINDOWS_WEEKEND), null)),
        )
    }

    /** Göç hiçbir zaman bir profil bulamazsa (bozuk dosya): boş ama geçerli bir profil. */
    private fun defaultProfile(): Profile = Profile(
        id = ProfileId.DEFAULT,
        name = DEFAULT_NAME,
        position = 0,
        allowList = AllowList.EMPTY,
        budget = null,
        window = null,
    )

    /**
     * **Eski (dilimsiz/doğrulamasız) kayıtlardan geçiş** (ticket 78 · 79).
     *
     * PIN kaydı olan kurulumda cihaz dilimi bir kez kalıcılaşır (göç varsayılanı = o anki
     * cihaz dilimi). Taban gün de yazılır: çevrimdışı yeniden başlatmada "yeni gün"
     * açılmaması bu kayda dayanır. Hiçbiri yazma sırasında uydurma değer üretmez.
     */
    private fun migrateClockSettingsIfNeeded() {
        val editor = prefs.edit()
        var dirty = false
        if (prefs.contains(KEY_PIN_RECORD) && !prefs.contains(KEY_DEVICE_ZONE)) {
            editor.putString(KEY_DEVICE_ZONE, ZoneId.systemDefault().id)
            dirty = true
        }
        if (!prefs.contains(KEY_CLOCK_BASELINE_DAY)) {
            val zone = DeviceTimeZones.parseOrNull(prefs.getString(KEY_DEVICE_ZONE, null))
                ?: ZoneId.systemDefault()
            editor.putLong(KEY_CLOCK_BASELINE_DAY, LocalDate.now(zone).toEpochDay())
            dirty = true
        }
        if (dirty) editor.commit()
    }

    /**
     * **Tek seferlik göç**: tekil anahtarlar → `default` profili.
     *
     * Eski anahtarlar **silinmez** (bkz. sınıf KDoc'u). İşaret (`profiles_migrated`)
     * yazıldığı anda göç biter; okuma tarafı bir daha eski anahtarlara bakmaz.
     */
    /**
     * **Varsayılanları tamamla** — PIN kurulu bir kurulumda günlük bütçesi ya da program
     * penceresi eksik kalmış profil(ler) varsa kurulum varsayılanlarını yazar.
     *
     * Neden: `PolicyEngine` bütçe ya da pencere yokken hiçbir şeye izin vermez. 0.2.0'da
     * ebeveyn kanal eklemiş, PIN kurulu, ama tek profilinde bütçe/pencere tanımsız kalan bir
     * cihaz raporlandı ("Kurulum tamamlanmamış" kilidi). Yeni profiller artık varsayılanla
     * doğuyor ([addProfile]) ve varsayılanlar PIN'den önce yazılıyor ([PinHolder.completeSetup]);
     * bu onarım **eski/bozuk** durumu da açar. Ekrandan bütçe/pencere silme yolu yok, yani
     * `null` burada her zaman "hiç yazılmamış" demektir.
     */
    private fun ensureProfileDefaults() {
        if (!prefs.contains(KEY_PIN_RECORD)) return
        val editor = prefs.edit()
        var dirty = false
        for (id in profileIds()) {
            if (budget(id) == null) {
                editor.putInt(key(id, KEY_BUDGET), DEFAULT_BUDGET_MINUTES)
                dirty = true
            }
            if (window(id) == null) {
                editor.putInt(key(id, KEY_WINDOW_START), DEFAULT_WINDOW_START_HHMM)
                editor.putInt(key(id, KEY_WINDOW_END), DEFAULT_WINDOW_END_HHMM)
                dirty = true
            }
        }
        if (dirty) editor.commit()
    }

    private fun migrateIfNeeded() {
        if (prefs.getBoolean(KEY_MIGRATED, false)) return

        val editor = prefs.edit()
        if (!prefs.contains(KEY_ORDER) || profileOrder().isEmpty()) {
            val legacyAllowlist = prefs.getStringSet(PRE_PROFILE_ALLOWLIST, emptySet()).orEmpty()
            val default = ProfileId.DEFAULT

            editor.putString(KEY_ORDER, default.value)
            editor.putString(KEY_ACTIVE, default.value)
            editor.putString(key(default, KEY_NAME), DEFAULT_NAME)
            editor.putStringSet(key(default, KEY_ALLOWLIST), legacyAllowlist)

            // Kanal adları da taşınır: ada göre "hangi kanal" sorusu kaybolmasın.
            for (raw in legacyAllowlist) {
                val name = prefs.getString(PRE_PROFILE_NAME_PREFIX + raw, null) ?: continue
                editor.putString(key(default, CHANNEL_NAME_PREFIX + raw), name)
            }

            if (prefs.contains(PRE_PROFILE_BUDGET)) {
                editor.putInt(
                    key(default, KEY_BUDGET),
                    prefs.getInt(PRE_PROFILE_BUDGET, -1).coerceAtLeast(0),
                )
            }
            if (prefs.contains(PRE_PROFILE_WINDOW_START)) {
                editor.putInt(key(default, KEY_WINDOW_START), prefs.getInt(PRE_PROFILE_WINDOW_START, -1))
            }
            if (prefs.contains(PRE_PROFILE_WINDOW_END)) {
                editor.putInt(key(default, KEY_WINDOW_END), prefs.getInt(PRE_PROFILE_WINDOW_END, -1))
            }
        } else if (prefs.getString(KEY_ACTIVE, null).isNullOrBlank()) {
            // Yarım kalmış bir kurulum: aktif profil yoksa ilk sıradaki aktif olur.
            editor.putString(KEY_ACTIVE, profileOrder().first())
        }

        editor.putBoolean(KEY_MIGRATED, true)
        editor.commit()
    }

    /** Profil altındaki anahtar. Kanal kimliği sonda; `_` içerse bile çakışmaz. */
    private fun key(id: ProfileId, suffix: String): String = PROFILE_PREFIX + id.value + "_" + suffix

    companion object {
        /**
         * Ayrı dosya adı bilinçli: PIN kaydı ile `setup_done` işareti aynı dosyada ama
         * ayrı anahtarlarda. Ad, "bu dosya ebeveyn ayarlarıdır"ı söylüyor ki yanlış
         * dosyayı silen bir yama fail-open üretmesin.
         */
        const val PREFS_FILE = "eytb_parent"
        const val KEY_PIN_RECORD = "pin_record"

        /**
         * **Kurulum varsayılanları** (tek kaynak): ilk PIN kurulumu, yeni profil ve eksik
         * kalmış profilin onarımı aynı değerleri yazar. Ebeveyn ekrandan değiştirebilir —
         * gizli bir varsayılan değil, ekranda yazar. (07:00–22:00, 120 dk.)
         */
        const val DEFAULT_BUDGET_MINUTES = 120
        const val DEFAULT_WINDOW_START_HHMM = 700
        const val DEFAULT_WINDOW_END_HHMM = 2200
        val DEFAULT_BUDGET: Minutes = Minutes(DEFAULT_BUDGET_MINUTES.toLong())
        val DEFAULT_WINDOW: Window = Window(TimeOfDay(7, 0), TimeOfDay(22, 0))

        const val KEY_SKIP_SILENCE = "skip_silence"

        /** "Önce hızlı aç" tercihi — bkz. [preferAutoQuality] (anahtar adı geçmiş uyumluluk). */
        const val KEY_PREFER_AUTO_QUALITY = "prefer_auto_quality"
        const val KEY_SETUP_DONE = "setup_done"

        /**
         * **Cihaz düzeyi sabit saat dilimi** (ticket 78): `ZoneId` kimliği, örn.
         * `Europe/Istanbul`. Profil başına değil; `PROFILE_KEYS`'e girmez. İlk PIN
         * kurulumunda yazılır, yalnız PIN arkasından değişir.
         */
        const val KEY_DEVICE_ZONE = "device_zone"

        /** Son sunucu/vanası doğrulamasının anı (epoch ms); yoksa anahtar yok = doğrulanmadı. */
        const val KEY_CLOCK_VALIDATED_AT = "clock_validated_at"
        /** Monoton sunucu zamanı tabanı (ADR-0019) — bayat Date'leri yok saymak için. */
        const val KEY_CLOCK_SERVER_SEEN = "clock_server_seen"

        /** Hiç doğrulanmamışken taban gün (epoch day, sabit dilimde). */
        const val KEY_CLOCK_BASELINE_DAY = "clock_baseline_day"

        /**
         * Tanıtım gösterildi (ticket 51). **Cihaz düzeyinde** — `PROFILE_KEYS`'e girmez:
         * ilk açılışta profil yok, ikinci çocuk ikinci tanıtım demek olurdu.
         */
        const val KEY_INTRO_SEEN = "intro_seen"
        const val KEY_FAILED_COUNT = "failed_count"
        const val KEY_LOCKED_UNTIL = "locked_until"

        /** PIN olay satırları (son [MAX_PIN_EVENTS]): `Instant|olay`, satır ayırıcı `\n`. */
        const val KEY_PIN_EVENTS = "pin_events"
        const val MAX_PIN_EVENTS = 10
        private const val EVENT_FIELD = "|"

        /**
         * Değişimin kayda geçen **adı**. Sabit metin: değer değil olay yazılıyor, yani
         * kayıt PIN'i geri çözebilecek hiçbir bilgi taşımıyor.
         */
        const val EVENT_PIN_CHANGED = "PIN değiştirildi"

        /** Görünüm: sistem renkleri (varsayılan kapalı, sıcak palet). */
        const val KEY_DYNAMIC_COLOR = "dynamic_color"

        /**
         * Görünüm (ticket 17) — dört anahtar, hepsi **global** (cihaz başına, D11), bu yüzden
         * `PROFILE_KEYS`'e girmez. Yokken "bugünkü görünüm"ü üretirler: `SYSTEM` (cihazda
         * karanlık varsa koyu), `LIST`, `HIGH` thumbnail, veri tasarrufu kapalı.
         */
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_FEED_LAYOUT = "feed_layout"
        const val KEY_THUMBNAIL_QUALITY = "thumbnail_quality"
        const val KEY_DATA_SAVER = "data_saver"

        /**
         * Oynatıcı: altyazı varsayılan açık mı (ticket 16). **Global** — D9: dil tercihi
         * cihaz ayarıdır, profilin kısıtı değil. Bu yüzden `PROFILE_KEYS`'e girmez.
         */
        const val KEY_SUBTITLE_DEFAULT_ON = "subtitle_default_on"

        /**
         * Günlük güncelleme denetimi (2026-12-16): denetimin yapıldığı son yerel gün ve
         * popup'ın gösterildiği son yerel gün (`YYYY-MM-DD`). **Global** (cihaz başına) —
         * güncelleme profil ayarı değil.
         */
        const val KEY_UPDATE_CHECK_DAY = "update_check_day"
        const val KEY_UPDATE_PROMPT_DAY = "update_prompt_day"

        // Anonim kullanım sayacı (ADR-0041): anahtar, rastgele kurulum kimliği, son gün.
        // Cihaz düzeyinde; `PROFILE_KEYS`'e girmez. Reinstall kimliği yeniler.
        const val KEY_USAGE_COUNTER = "usage_counter_enabled"
        const val KEY_USAGE_INSTALL_ID = "usage_install_id"
        const val KEY_USAGE_PING_DAY = "usage_ping_day"

        // ---------------------------------------------------------------- profiller

        /** Sıralı profil kimlikleri, tek satır: `default\np-1a2b3c4d`. */
        const val KEY_ORDER = "profiles_order"
        const val KEY_ACTIVE = "active_profile"
        const val KEY_MIGRATED = "profiles_migrated"
        const val SEPARATOR = "\n"
        const val PROFILE_PREFIX = "prof_"

        const val KEY_NAME = "name"
        const val KEY_ALLOWLIST = "allowlist"
        const val KEY_BUDGET = "budget"
        const val KEY_WINDOW_START = "window_start"

        /** Çoklu pencere + hafta sonu (ADR-0029): `HH:MM-HH:MM,HH:MM-HH:MM`. */
        const val KEY_WINDOWS_WEEKDAY = "windows_weekday"
        const val KEY_WINDOWS_WEEKEND = "windows_weekend"

        /** Bugünlük ek süre anahtarı öneki: `bonus_day_2026-12-15`. */
        const val KEY_BONUS_PREFIX = "bonus_day_"
        const val KEY_WINDOW_END = "window_end"
        const val CHANNEL_NAME_PREFIX = "ch_"

        /** Kanal tavanı anahtarı: `prof_<profil>_cap_<kanal>` → dakika (Int). */
        const val CAP_PREFIX = "cap_"

        /**
         * Tavanın üst sınırı: bir günün dakikası. Üst sınır **var**, çünkü daha büyük bir
         * sayı "tavan yok" demek olurdu — o anlam alanı boş bırakmaktır. Tek kaynak:
         * ebeveyn ekranı (`ParentScreen`) aynı sınırı doğrulamada kullanıyor.
         */
        const val MAX_CAP_MINUTES = 1440L

        /** Silme sırasında temizlenen profil anahtarları (kanal altı anahtarlar ayrı, önek ile). */
        private val PROFILE_KEYS = listOf(
            KEY_NAME,
            KEY_ALLOWLIST,
            KEY_BUDGET,
            KEY_WINDOW_START,
            KEY_WINDOW_END,
        )

        /** Profil silinince öneği taranan **kanal altı** anahtarlar. */
        private val PROFILE_KEY_PREFIXES = listOf(CHANNEL_NAME_PREFIX, CAP_PREFIX)

        /**
         * Göçle gelen tek profilin adı. Kimlik sabit (`default`), ad **görünen** addır:
         * ebeveyn onu istediği zaman değiştirir, göç kodu kimliğe bağlı kalır.
         */
        const val DEFAULT_NAME = "Varsayılan"

        // Göç öncesi (**profilsiz**) sürümün tek anahtarları. Adları "eski" oldukları
        // için değil, **donmuş disk sözlüsü** oldukları için ayrı: bu stringler cihazda
        // yazılmış durumda ve bir daha değişmeyecek. Canlı anahtarlar artık `prof_<id>_…`
        // önekli olduğu için bunlarla çakışmıyor; ayrı sabit tutmanın koruması da bu
        // yüzden "derleyici yakalar" değil, "göç betiğinin okuduğu metin dondurulmuştur"
        // (NewPipe `Migrations.kt:43-46`: eski adlar yalnız göç dosyasında sabit).
        private const val PRE_PROFILE_ALLOWLIST = "allowlist"
        private const val PRE_PROFILE_NAME_PREFIX = "name_"
        private const val PRE_PROFILE_BUDGET = "budget_minutes"
        private const val PRE_PROFILE_WINDOW_START = "window_start"
        private const val PRE_PROFILE_WINDOW_END = "window_end"
    }
}

/**
 * Allowlist **üyeliğini** iki kaynaktan birleştirir: kanal başına anahtarlar (bugünkü yazma
 * biçimi) + göç öncesi tek `StringSet` (okuma uyumluluğu).
 *
 * Saf fonksiyon, çünkü `ParentStore` `Context` istiyor ve bu kural JVM testinde doğrulanmalı:
 * "satır satır yazılan üyelik, eski blob'la birlikte okununca hiçbir kanalı kaybetmez".
 * Önek `prof_<id>_ch_`; alt anahtarın kendisi kanal kimliğidir ([ParentStore] `key()` sözleşmesi:
 * kanal kimliği sonda olduğu için `_` içerse bile çakışmaz).
 */
internal fun allowlistFrom(
    keys: Set<String>,
    prefix: String,
    legacy: Set<String>,
): Set<ChannelId> =
    (keys.asSequence().filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) } + legacy.asSequence())
        .filter { it.isNotBlank() }
        .map { ChannelId(it) }
        .toSet()

/** PIN kaydının okunabilirlik durumu. [Broken] fail-closed: tek çıkış veriyi temizlemek. */
sealed interface PinState {

    /** Hiç kurulum yapılmadı: ilk çalıştırma ekranı. */
    data object NeedsSetup : PinState

    data class Ready(val record: PinRecord) : PinState

    /** İşaret var, kayıt yok/bozuk: uygulama **kilitli**. */
    data object Broken : PinState
}

/**
 * PIN durumunun **kararı** (parite #14) — fail-closed.
 *
 * ## `setup_done` karar vermiyor
 *
 * Eski kural önce bayrağa bakıyordu: `setup_done` false ise kayıt **okunabilir olsa bile**
 * "kurulum yapılmamış" deniyordu. Bayrağı bozulan (ya da bir kez silinen) bir cihazda
 * uygulama sessizce PIN'siz kalıyor, çocuk ilk kurulum ekranından kendi PIN'ini yazıp
 * ebeveyn moduna yürüyordu. Tek gerçek **kayıt**: okunabiliyorsa PIN vardır.
 *
 * | kayıt | sonuç |
 * |---|---|---|
 * | okunabiliyor | [PinState.Ready] — bayrak ne derse desin |
 * | var ama çözülemiyor | [PinState.Broken] — kilitli (ADR-0004) |
 * | hiç yok, bayrak da yok | [PinState.NeedsSetup] — gerçekten ilk çalıştırma |
 * | hiç yok, bayrak **var** | [PinState.Broken] — "kurdum" diyen kurulumun kaydı yok |
 */
fun decidePinState(setupDone: Boolean, serialized: String?): PinState {
    val record = serialized?.let { PinRecord.parse(it) }
    return when {
        record != null -> PinState.Ready(record)
        serialized != null -> PinState.Broken
        setupDone -> PinState.Broken
        else -> PinState.NeedsSetup
    }
}

/**
 * Program pencerelerinin depo kodlaması (ADR-0029): `HH:MM-HH:MM` parçaları virgülle.
 * Saf `:policy` tipleriyle çalışır (JVM testli); bozuk parça **atlanır**, tümü bozuksa
 * liste boş döner (fail-closed: pencere yok = izin yok, `Schedule.EMPTY`).
 */
internal object WindowCodec {
    private val PART = Regex("""^(\d{1,2}):(\d{2})-(\d{1,2}):(\d{2})$""")

    fun encode(windows: List<Window>): String =
        windows.joinToString(",") { w ->
            "%02d:%02d-%02d:%02d".format(
                w.start.hour, w.start.minute, w.end.hour, w.end.minute,
            )
        }

    fun decode(raw: String?): List<Window> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',').mapNotNull { part ->
            val m = PART.matchEntire(part.trim()) ?: return@mapNotNull null
            val (a, b, c, d) = m.destructured
            runCatching {
                Window(TimeOfDay(a.toInt(), b.toInt()), TimeOfDay(c.toInt(), d.toInt()))
            }.getOrNull()
        }
    }
}
