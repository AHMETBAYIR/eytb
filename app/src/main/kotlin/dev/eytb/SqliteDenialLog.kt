package dev.eytb

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.eytb.gate.DeniedAttempt
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.time.Instant
import java.util.concurrent.Executors

/**
 * **Denetim kaydı deposu** — yalnız cihazda, sınırlı boyutta, profil başına (ticket 18).
 *
 * ## Neden ayrı dosya (`eytb_audit.db`)
 *
 * `SqliteWatchJournal`/`SqlitePlaylistStore` ile aynı gerekçe: "geçmişi temizle" bütçeyi
 * sıfırlamıyor, "denetim kaydını temizle" de geçmişi silmiyor. Üç ayrı dosya, üç ayrı
 * `DELETE`, hiçbirinin diğerine yan etkisi yok. Ayrıca `eytb-index.db` silinebilir
 * (`fallbackToDestructiveMigration`); kullanıcı verisi oraya konmaz.
 *
 * ## Sınır: profil başına son [KEPT_PER_PROFILE] deneme
 *
 * Sınırsız bir tablo, "kayıt tutuyoruz" diyen bir uygulamanın sessizce dolan diski olurdu.
 * Sınır **profil başına**: bir çocuğun yoğun günü diğerinin kaydını dışarı itmez (ADR-0006).
 * Kırpma kuralı [DenialCache]'te ve JVM'de test edilir; burada yalnız disk tarafı var
 * (her yazmadan **sonra** tek `DELETE`, yani tablo hiçbir an sınırsız kalmıyor).
 *
 * ## Yazma: tek iş parçacığı, bellek **anında** güncel
 *
 * Kapı kaydı kendi çağrı iş parçacığından bildirir (oynatma servisi, indirme, arayüz).
 * SQLite'a oradan yazmak ana iş parçacığını bloklayabilir; bu yüzden yazma tek bir arka
 * iş parçacığına sıralanıyor. **Bellek listesi ise anında** güncelleniyor: cihaz kanıtı
 * (`dump`) ve veli ekranı, diske yazma sırası gelmeden doğru sayıyı görsün — kayıt yazma
 * gecikmesi yüzünden "0 deneme" göstermek, kanıtı yanlış yapardı.
 *
 * Yazma hatası **yutulur ve loglanır**: denetim kaydı bir kayıt, bir güvenlik sınırı değil.
 * Ama kapıya asla fırlatılmaz ([dev.eytb.gate.DenialRecorder] sözleşmesi: kayıt hatası
 * kararı değiştirmez). Okuma hatası da yutulur ve boş listeyle açılır + loglanır: açılışta
 * bir bozuk satır yüzünden uygulamanın hiç açılmaması, yaşanan sorundan büyük olurdu.
 *
 * ## Gizlilik
 *
 * Hiçbir ağ çağrısı yok, hiçbir dış bileşen yok: satırlar `INSERT`/`DELETE`/`SELECT` ile
 * bu dosyada kalır. "Kayıt yalnızca cihazda; hiçbir yere gönderilmez" iddiası bu dosyanın
 * **hiçbir ağ tipini import etmemesiyle** de görülebilir.
 */
class SqliteDenialLog(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val appContext: Context = context.applicationContext

    /**
     * **Sıfırlama** (ticket 45): yazıcı iş parçacığı **önce** durur.
     *
     * Sırası tersine çevrilseydi: sıraya alınmış bir yazma, kapanmış yardımcıyı yeniden
     * açıp silinmiş dosyayı boş şemayla geri yaratırdı. `cache` (bellek halkası) süreç
     * bitince gidiyor; süreç yaşarsa sıfırlama zaten tamamlanmış sayılmaz.
     */
    fun wipeForGood(): Boolean {
        runCatching { writer.shutdownNow() }
        runCatching { close() }
        return appContext.deleteDatabase(DB_NAME)
    }

    private val cache = DenialCache(KEPT_PER_PROFILE)

    /** Tek yazıcı: sıra korunur (kırpma "son N" mantığı sıraya dayanıyor). */
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "eytb-denial-log").apply { isDaemon = true }
    }

    init {
        // Açılışta bir kez: veli ekranı ve `dump` diske hiç gitmesin.
        runCatching { load() }.onFailure {
            android.util.Log.e("EytbApp", "denetim kaydı okunamadı (boş açılıyor)", it)
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE (" +
                "seq INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "profile_id TEXT NOT NULL, " +
                "at_ms INTEGER NOT NULL, " +
                "video_id TEXT NOT NULL, " +
                "channel_id TEXT NOT NULL, " +
                "reason TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX $INDEX_RECENT ON $TABLE (profile_id, seq DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1'den başka sürüm yok. Gelecekteki göç burada açıkça yazılır (rename + kopyala):
        // drop, velinin denetim kaydını silmek olurdu.
    }

    /**
     * Bir denemeyi yazar. Kapıdan çağrılır; **fırlatmaz** (yazma hatası loglanır).
     *
     * `at` çağıranın **güvenilir saat**'inden gelir; bu sınıf saat okumaz.
     */
    fun record(profile: ProfileId, at: Instant, attempt: DeniedAttempt) {
        val row = DenialRow(
            at = at,
            video = attempt.video,
            channel = attempt.channel,
            reason = attempt.reason,
        )
        cache.add(profile, row)
        writer.execute {
            runCatching {
                write(profile, row)
                trimDisk(profile)
            }.onFailure { android.util.Log.e("EytbApp", "denetim kaydı yazılamadı", it) }
        }
    }

    /** Profilin denemeleri, **en yeni önce**, en fazla [limit]. */
    fun rows(profile: ProfileId, limit: Int = KEPT_PER_PROFILE): List<DenialRow> =
        cache.rows(profile, limit)

    fun count(profile: ProfileId): Int = cache.count(profile)

    /**
     * **Denetim kaydını temizle** — yalnız bu profilin satırları.
     *
     * Silinen satır sayısını döndürür (arayüz "3 kayıt silindi" diyebilsin). Bellek anında
     * boşalıyor; disk silme sıraya giriyor. Geçmiş (`eytb_watch.db`), bütçe
     * (`eytb_budget.db`) ve listeler (`eytb_playlists.db`) **başka dosyalarda**: bu çağrı
     * hiçbirine dokunamaz.
     */
    fun clear(profile: ProfileId): Int {
        val removed = cache.remove(profile)
        writer.execute {
            runCatching { writableDatabase.delete(TABLE, "profile_id = ?", arrayOf(profile.value)) }
                .onFailure { android.util.Log.e("EytbApp", "denetim kaydı silinemedi", it) }
        }
        return removed
    }

    /** Profil silinince satırları da gider (ADR-0006 silme onayı). */
    fun deleteProfile(profile: ProfileId) {
        clear(profile)
    }

    // ------------------------------------------------------------------ iç

    private fun load() {
        val read = ArrayList<DenialCache.Entry>()
        readableDatabase.query(
            TABLE,
            COLUMNS,
            null,
            null,
            null,
            null,
            "seq DESC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                read += DenialCache.Entry(
                    ProfileId(cursor.getString(0)),
                    DenialRow(
                        at = Instant.ofEpochMilli(cursor.getLong(1)),
                        video = VideoId(cursor.getString(2)),
                        channel = ChannelId(cursor.getString(3)),
                        reason = reasonOf(cursor.getString(4)),
                    ),
                )
            }
        }
        cache.replaceAll(read)
    }

    private fun write(profile: ProfileId, row: DenialRow) {
        val values = ContentValues().apply {
            put("profile_id", profile.value)
            put("at_ms", row.at.toEpochMilli())
            put("video_id", row.video.value)
            put("channel_id", row.channel.value)
            put("reason", row.reason.name)
        }
        writableDatabase.insert(TABLE, null, values)
    }

    private fun trimDisk(profile: ProfileId) {
        writableDatabase.execSQL(
            "DELETE FROM $TABLE WHERE profile_id = ? AND seq NOT IN " +
                "(SELECT seq FROM $TABLE WHERE profile_id = ? ORDER BY seq DESC LIMIT ?)",
            arrayOf<Any>(profile.value, profile.value, KEPT_PER_PROFILE),
        )
    }

    /** Bilinmeyen gerekçe adı → `UNDECIDABLE` (fail-closed: uydurma bir izin gerekçesi yok). */
    private fun reasonOf(raw: String): DenyReason =
        DenyReason.entries.firstOrNull { it.name == raw } ?: DenyReason.UNDECIDABLE

    companion object {
        /**
         * Profil başına tutulan deneme sayısı. 100 seçildi: velinin "son birkaç gün ne
         * reddedildi" sorusuna yeter, diskte satır başına ~60 baytla sınırlı kalır.
         */
        const val KEPT_PER_PROFILE = 100

        /**
         * Veli ekranında **gösterilen** satır sayısı. Depodan fazlasını tutmak, ekranda
         * kaydırılan uzun bir liste demek olurdu; velinin işi "bugün neyi denedi" sorusu.
         */
        const val SHOWN = 20

        private const val DB_NAME = "eytb_audit.db"
        private const val DB_VERSION = 1
        private const val TABLE = "denied_attempt"
        private const val INDEX_RECENT = "denied_recent"

        private val COLUMNS = arrayOf("profile_id", "at_ms", "video_id", "channel_id", "reason")
    }
}
