package dev.eytb

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.eytb.playback.AnchorRecord
import dev.eytb.playback.BudgetJournal
import dev.eytb.playback.BudgetPersister
import dev.eytb.playback.BudgetSnapshot

/**
 * [BudgetJournal]'ın SQLite uyarlaması — **tek** işlem, iki tablo.
 *
 * ## Neden SQLite, `ParentStore`'un `SharedPreferences`'ı değil
 *
 * `SharedPreferences` anahtar-değer tutar; burada gereken şey **satır** (kanal başına
 * dakika) ve daha önemlisi **atomiklik**. `commit()` bir dosyayı bütün olarak yazar ama
 * defter ve saat çıpası iki ayrı yazma olurdu; aralarındaki ölüm ya dakika affeder ya saat
 * uydurur (T08 §2). `beginTransaction`/`setTransactionSuccessful` tam olarak bunu kapatır.
 *
 * ## Neden Room değil
 *
 * Room `:app`'in bağımlılığı değil (yalnızca `:index-room`'da) ve eklemek annotation
 * processor + sürüm kataloğu değişikliği demekti. Burada Room'un getirdiği tek şey olan
 * "tek transaction" platformun `SQLiteDatabase`'iyle zaten var; sorgular da tek tablo
 * taraması. `media3-cast` yasağının gerekçesi (lisans) burada geçerli değil: tercih
 * sadeleştirme.
 *
 * ## Şema
 *
 * `usage(cycle_start_ms, channel, minutes, carry_ms)` — bir satır = bir döngüde bir kanalın
 * dakikası ve dakika kırpıntısı. `channel = ''` **kanal bilinmeyen** satırdır (feed'de
 * gezinme): `ChannelId` boş olamadığı için gerçek bir kanalla çakışmaz.
 *
 * `clock(id=1, …)` — güvenilir saatin çıpası ve o çıpanın ait olduğu döngü. Tek satır.
 *
 * Yalnızca **içinde bulunulan** döngünün satırları tutulur: bütçe döngüyle sıfırlandığı
 * için eski döngünün dakikaları bir karar girdisi değildir ve büyümeleri gerekmez.
 */
class SqliteBudgetJournal(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), BudgetJournal {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE_USAGE (" +
                "cycle_start_ms INTEGER NOT NULL, " +
                "channel TEXT NOT NULL, " +
                "minutes INTEGER NOT NULL, " +
                "carry_ms INTEGER NOT NULL, " +
                "PRIMARY KEY (cycle_start_ms, channel))",
        )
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
        // v1 tek sürüm. Gelecekte bir göç gerekirse burada açıkça yazılır; "drop" yapmak
        // bütçeyi sıfırlamak olurdu — yani bir güvenlik sınırını sessizce affetmek.
    }

    /** Döngü satırları + çıpa; hiç yazılmadıysa `null`. Tek okuma. */
    override fun read(): BudgetSnapshot? {
        val db = readableDatabase

        var cycleStartMs = 0L
        val anchor: AnchorRecord

        db.rawQuery(
            "SELECT trusted_ms, elapsed_ms, boot_count, wall_offset_ms, cycle_start_ms " +
                "FROM $TABLE_CLOCK WHERE id = 1",
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null

            anchor = AnchorRecord(
                trustedMs = cursor.getLong(0),
                elapsedMs = cursor.getLong(1),
                bootCount = cursor.getInt(2),
                wallOffsetMs = cursor.getLong(3),
            )
            cycleStartMs = cursor.getLong(4)
        }

        var total = 0L
        val channels = LinkedHashMap<String, Long>()
        val carry = LinkedHashMap<String, Long>()

        db.rawQuery(
            "SELECT channel, minutes, carry_ms FROM $TABLE_USAGE WHERE cycle_start_ms = ?",
            arrayOf(cycleStartMs.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val channel = cursor.getString(0)
                val minutes = cursor.getLong(1)
                total += minutes
                if (channel.isNotEmpty() && minutes > 0L) channels[channel] = minutes
                val carryMs = cursor.getLong(2)
                if (carryMs > 0L) carry[channel] = carryMs
            }
        }

        return BudgetSnapshot(
            cycleStartMs = cycleStartMs,
            totalMinutes = total,
            channelMinutes = channels,
            carryMillis = carry,
            anchor = anchor,
        )
    }

    /**
     * Defter + kırpıntı + çıpa **tek** işlemde.
     *
     * Sıra önemli değil, atomiklik önemli: `setTransactionSuccessful` çağrılmazsa hiçbir
     * satır görünmez — yani "yarısı yazıldı" durumu yok.
     */
    override fun write(snapshot: BudgetSnapshot) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Eski döngüler budanır: bütçe döngüyle sıfırlanır, geçmiş satır karar girdisi değil.
            db.delete(
                TABLE_USAGE,
                "cycle_start_ms <> ?",
                arrayOf(snapshot.cycleStartMs.toString()),
            )

            var channelSum = 0L
            for ((channel, minutes) in snapshot.channelMinutes) {
                channelSum += minutes
                insertUsage(
                    db = db,
                    cycleStartMs = snapshot.cycleStartMs,
                    channel = channel,
                    minutes = minutes,
                    carryMs = snapshot.carryMillis[channel] ?: 0L,
                )
            }

            // Kanal bilinmeyen süre: toplamdan kanal dakikaları çıkınca kalan. Bozuk bir
            // kayıtta negatif olabilir; negatif satır yazmak "eksi dakika" demek olurdu.
            insertUsage(
                db = db,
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

    private fun insertUsage(
        db: SQLiteDatabase,
        cycleStartMs: Long,
        channel: String,
        minutes: Long,
        carryMs: Long,
    ) {
        val values = ContentValues().apply {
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
        const val DB_VERSION = 1
        const val TABLE_USAGE = "usage"
        const val TABLE_CLOCK = "clock"
    }
}
