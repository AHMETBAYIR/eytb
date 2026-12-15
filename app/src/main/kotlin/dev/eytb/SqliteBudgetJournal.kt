package dev.eytb

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.eytb.playback.AnchorRecord
import dev.eytb.playback.BudgetJournal
import dev.eytb.playback.BudgetPersister
import dev.eytb.playback.BudgetSnapshot
import dev.eytb.policy.ProfileId

/**
 * [BudgetJournal]'ın SQLite uyarlaması — **tek** işlem, iki tablo.
 *
 * ## Neden SQLite, `ParentStore`'un `SharedPreferences`'ı değil
 *
 * `SharedPreferences` anahtar-değer tutar; burada gereken şey **satır** (profil × kanal
 * başına dakika) ve daha önemlisi **atomiklik**. `commit()` bir dosyayı bütün olarak yazar
 * ama defter ve saat çıpası iki ayrı yazma olurdu; aralarındaki ölüm ya dakika affeder ya
 * saat uydurur (T08 §2). `beginTransaction`/`setTransactionSuccessful` tam olarak bunu
 * kapatır.
 *
 * ## Neden Room değil
 *
 * Room `:app`'in bağımlılığı değil (yalnızca `:index-room`'da) ve eklemek annotation
 * processor + sürüm kataloğu değişikliği demekti. Burada Room'un getirdiği tek şey olan
 * "tek transaction" platformun `SQLiteDatabase`'iyle zaten var; sorgular da tek tablo
 * taraması. `media3-cast` yasağının gerekçesi (lisans) burada geçerli değil: tercih
 * sadeleştirme.
 *
 * ## Şema (v2)
 *
 * `usage(profile, cycle_start_ms, channel, minutes, carry_ms)` — bir satır = bir döngüde
 * bir profilin bir kanalının dakikası ve dakika kırpıntısı. `channel = ''` **kanal
 * bilinmeyen** satırdır (feed'de gezinme): `ChannelId` boş olamadığı için gerçek bir
 * kanalla çakışmaz. `profile` ADR-0006'nın taşıyıcısı.
 *
 * `clock(id=1, …)` — güvenilir saatin çıpası. Tek satır, **global**: saat cihazın saati,
 * profilin değil. (`cycle_start_ms` sütunu v1'den kalma; artık karar girdisi değil, her
 * profilin döngüsü kendi satırlarından okunur.)
 *
 * Yalnızca **içinde bulunulan** döngünün satırları tutulur — profil başına: bütçe döngüyle
 * sıfırlandığı için eski döngünün dakikaları bir karar girdisi değildir ve büyümeleri
 * gerekmez.
 *
 * ## Göç: v1 → v2 (`profile` sütunu + `default` profili)
 *
 * v1 tek çocuk varsayıyordu. ADR-0006: **sessiz veri kaybı yasak** — mevcut kurulumun
 * ölçülmüş dakikaları `default` profiline devredilir. SQLite bir tablonun birincil
 * anahtarını değiştirmeye izin vermediği için tablo yeniden kurulur: `ALTER TABLE …
 * RENAME`, yeni şema, `INSERT … SELECT 'default'`, `DROP`. Hepsi `onUpgrade` içinde, yani
 * tek yazma işleminde — yarıda kalan bir göç `usage` tablosunu boş bırakıp dakikaları
 * silmiş gibi gösteremez.
 */
class SqliteBudgetJournal(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), BudgetJournal {

    private val appContext: Context = context.applicationContext

    /**
     * **Sıfırlama** (ticket 45): bağlantı kapanır **ve** dosya silinir.
     *
     * Sıra önemli: `close()` olmadan `deleteDatabase` açık bir tutamaç bırakır ve bir
     * sonraki yazma silinmiş dosyaya değil, **yeniden yaratılmış** dosyaya giderdi — yani
     * "sıfırlandı" diyen bir kurulumda kullanılan dakikalar geri gelirdi.
     */
    fun wipeForGood(): Boolean {
        runCatching { close() }
        return appContext.deleteDatabase(DB_NAME)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createUsageTable(db)
        db.execSQL(
            "CREATE TABLE $TABLE_CLOCK (" +
                "id INTEGER PRIMARY KEY, " +
                "trusted_ms INTEGER NOT NULL, " +
                "elapsed_ms INTEGER NOT NULL, " +
                "boot_count INTEGER NOT NULL, " +
                "wall_offset_ms INTEGER NOT NULL, " +
                "cycle_start_ms INTEGER NOT NULL)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v1 → v2: profil sütunu. Satırlar `default` profiline devredilir.
            db.execSQL("ALTER TABLE $TABLE_USAGE RENAME TO ${TABLE_USAGE}_v1")
            createUsageTable(db)
            db.execSQL(
                "INSERT INTO $TABLE_USAGE (profile, cycle_start_ms, channel, minutes, carry_ms) " +
                    "SELECT ?, cycle_start_ms, channel, minutes, carry_ms FROM ${TABLE_USAGE}_v1",
                arrayOf(ProfileId.DEFAULT.value),
            )
            db.execSQL("DROP TABLE ${TABLE_USAGE}_v1")
        }
        // Daha yeni bir sürüm yok. Gelecekte bir göç gerekirse burada açıkça yazılır;
        // "drop" yapmak bütçeyi sıfırlamak olurdu — yani bir güvenlik sınırını affetmek.
    }

    private fun createUsageTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE_USAGE (" +
                "profile TEXT NOT NULL, " +
                "cycle_start_ms INTEGER NOT NULL, " +
                "channel TEXT NOT NULL, " +
                "minutes INTEGER NOT NULL, " +
                "carry_ms INTEGER NOT NULL, " +
                "PRIMARY KEY (profile, cycle_start_ms, channel))",
        )
    }

    /**
     * Profil başına döngü satırları + çıpa; hiç yazılmadıysa boş liste.
     *
     * **Tek transaction.** İki sorgu (çıpa + döngü satırları) ayrı ayrı koşsaydı, arada
     * düşen bir `commit()` (bütçe yazımı) okunan çifti tutarsız bırakırdı: çıpa eski
     * oturumdan, dakikalar yeni oturumdan gelir — ve bu sayı **karar girdisi**
     * (`BudgetLedger` harcamayı bundan hesaplıyor). `beginTransactionNonExclusive`
     * (DEFERRED) seçildi: okuma yazma kilidi almaz, WAL'da okuma anını sabitler.
     */
    /**
     * Kullanım karnesi (#26): [profile]'ın [sinceMs] sonrası döngü satırları (döngü
     * başlangıcı, kanal, dakika). **Okuma** — karar girdisi değil; `read()` gibi tek
     * transaction gerekmez, tek SELECT. Bozuk satır yok sayılmaz, olduğu gibi döner.
     */
    fun usageSince(profile: String, sinceMs: Long): List<UsageRow> {
        val out = ArrayList<UsageRow>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT cycle_start_ms, channel, minutes FROM $TABLE_USAGE " +
                "WHERE profile = ? AND cycle_start_ms >= ? ORDER BY cycle_start_ms DESC",
            arrayOf(profile, sinceMs.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                out += UsageRow(cursor.getLong(0), cursor.getString(1), cursor.getLong(2))
            }
        }
        return out
    }

    override fun read(): List<BudgetSnapshot> {
        val db = readableDatabase
        db.beginTransactionNonExclusive()
        return try {
            val snapshots = readInTransaction(db)
            db.setTransactionSuccessful()
            snapshots
        } finally {
            db.endTransaction()
        }
    }

    private fun readInTransaction(db: android.database.sqlite.SQLiteDatabase): List<BudgetSnapshot> {
        val anchor = db.rawQuery(
            "SELECT trusted_ms, elapsed_ms, boot_count, wall_offset_ms " +
                "FROM $TABLE_CLOCK WHERE id = 1",
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return emptyList()
            AnchorRecord(
                trustedMs = cursor.getLong(0),
                elapsedMs = cursor.getLong(1),
                bootCount = cursor.getInt(2),
                wallOffsetMs = cursor.getLong(3),
            )
        }

        // Profil → (döngü, toplam, kanallar, kırpıntı). Sıra korunur: aynı okuma aynı listeyi
        // versin, testler ve günlükler karşılaştırılabilir kalsın.
        val cycles = LinkedHashMap<String, Long>()
        val totals = LinkedHashMap<String, Long>()
        val channels = LinkedHashMap<String, LinkedHashMap<String, Long>>()
        val carry = LinkedHashMap<String, LinkedHashMap<String, Long>>()

        db.rawQuery(
            "SELECT profile, cycle_start_ms, channel, minutes, carry_ms FROM $TABLE_USAGE " +
                "ORDER BY profile, cycle_start_ms",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val profile = cursor.getString(0) ?: continue
                val cycleStart = cursor.getLong(1)
                val channel = cursor.getString(2) ?: ""
                val minutes = cursor.getLong(3)
                val carryMs = cursor.getLong(4)

                cycles.putIfAbsent(profile, cycleStart)
                totals[profile] = (totals[profile] ?: 0L) + minutes
                if (channel.isNotEmpty() && minutes > 0L) {
                    channels.getOrPut(profile) { LinkedHashMap() }[channel] = minutes
                }
                if (carryMs > 0L) {
                    carry.getOrPut(profile) { LinkedHashMap() }[channel] = carryMs
                }
            }
        }

        return cycles.map { (rawProfile, cycleStart) ->
            val id = runCatching { ProfileId(rawProfile) }.getOrNull()
                // Bozuk/boş profil kimliği karar girdisi olamaz: `default` en güvenli okuma
                // değil, **gerçek** sahibi `default` olan göç satırları için.
                ?: ProfileId.DEFAULT
            BudgetSnapshot(
                profile = id,
                cycleStartMs = cycleStart,
                totalMinutes = totals[rawProfile] ?: 0L,
                channelMinutes = channels[rawProfile].orEmpty(),
                carryMillis = carry[rawProfile].orEmpty(),
                anchor = anchor,
            )
        }
    }

    /**
     * Satırlar + kırpıntı + çıpa **tek** işlemde.
     *
     * Sıra önemli değil, atomiklik önemli: `setTransactionSuccessful` çağrılmazsa hiçbir
     * satır görünmez — yani "yarısı yazıldı" durumu yok.
     *
     * Budama **yalnız bu profilde**: diğer çocuğun döngü satırları silinmez (her profilinki
     * ayrı bir yazmayla gelir; birinin flush'ı diğerini silmemeli).
     */
    override fun write(snapshot: BudgetSnapshot) {
        val db = writableDatabase
        val profile = snapshot.profile.value

        db.beginTransaction()
        try {
            db.delete(
                TABLE_USAGE,
                "profile = ? AND cycle_start_ms <> ?",
                arrayOf(profile, snapshot.cycleStartMs.toString()),
            )

            var channelSum = 0L
            for ((channel, minutes) in snapshot.channelMinutes) {
                channelSum += minutes
                insertUsage(
                    db = db,
                    profile = profile,
                    cycleStartMs = snapshot.cycleStartMs,
                    channel = channel,
                    minutes = minutes,
                    carryMs = snapshot.carryMillis[channel] ?: 0L,
                )
            }

            // Kanal bilinmeyen süre: toplamdan kanal dakikaları çıkınca kalan. Bozuk bir
            // kayıtta negatif olabilir; negatif satır yazmak "eksi dakika" demek olurdu.
            // Satır **her zaman** yazılır: sıfır dakikalı bir döngüde bile kırpıntı ve
            // döngü çıpası bu satırda taşınır.
            insertUsage(
                db = db,
                profile = profile,
                cycleStartMs = snapshot.cycleStartMs,
                channel = BudgetPersister.NO_CHANNEL,
                minutes = (snapshot.totalMinutes - channelSum).coerceAtLeast(0L),
                carryMs = snapshot.carryMillis[BudgetPersister.NO_CHANNEL] ?: 0L,
            )

            val clock = ContentValues().apply {
                put("id", 1)
                put("trusted_ms", snapshot.anchor.trustedMs)
                put("elapsed_ms", snapshot.anchor.elapsedMs)
                put("boot_count", snapshot.anchor.bootCount)
                put("wall_offset_ms", snapshot.anchor.wallOffsetMs)
                put("cycle_start_ms", snapshot.cycleStartMs)
            }
            db.insertWithOnConflict(TABLE_CLOCK, null, clock, SQLiteDatabase.CONFLICT_REPLACE)

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Profil silindi: satırları da gider — dakikalar yeni bir profile miras kalmaz. */
    override fun delete(profile: ProfileId) {
        writableDatabase.delete(TABLE_USAGE, "profile = ?", arrayOf(profile.value))
    }

    private fun insertUsage(
        db: SQLiteDatabase,
        profile: String,
        cycleStartMs: Long,
        channel: String,
        minutes: Long,
        carryMs: Long,
    ) {
        val values = ContentValues().apply {
            put("profile", profile)
            put("cycle_start_ms", cycleStartMs)
            put("channel", channel)
            put("minutes", minutes)
            put("carry_ms", carryMs)
        }
        db.insertWithOnConflict(TABLE_USAGE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private companion object {
        /**
         * Ayrı dosya, ayrı ad: ebeveyn ayarları (`eytb_parent`) ile bütçe muhasebesi ayrı
         * şeylerdir. `allowBackup="false"` sayesinde bu dosya yedekten geri de gelmez —
         * yedekten dönen bir bütçe, "bugünkü kullanım" iddiasını bozardı.
         */
        const val DB_NAME = "eytb_budget.db"
        const val DB_VERSION = 2
        const val TABLE_USAGE = "usage"
        const val TABLE_CLOCK = "clock"
    }
}
