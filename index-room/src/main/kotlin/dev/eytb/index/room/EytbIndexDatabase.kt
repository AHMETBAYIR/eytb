package dev.eytb.index.room

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Yerel arama indeksi veritabanı.
 *
 * **Neden `version = 1` ve neden migration yazmıyoruz:** indeks *türetilebilir* bir
 * önbellektir — kaynak YouTube, kopyası silinebilir. Şema değişirse doğru hamle
 * `DROP` + yeniden kur + `rebuild`'dir (50 000 satırda 0,04 s, ölçüldü), LibreTube'un
 * 25 sürümlük migration yükünü tekrarlamak değil (rapor §1.4, §8).
 *
 * Sürüm 2 (ticket 29): `channel` tablosu **konumsal duvar**, yeni video kimliği, okunmuş
 * sayfa sayısı ve `degraded` bayrağını kazandı. `fallbackToDestructiveMigration` aynen
 * geçerli: indeks bir önbellek, kanal allowlist `:policy`/SharedPreferences tarafında
 * yaşıyor, yani kaybolan tek şey yeniden üretilebilir satırlar.
 *
 * Sürüm 3: `video.channel_name_folded` + `video_fts`'in ikinci sütunu (kanal adıyla arama).
 * Harici içerik (`content = video`) olduğu için sütun **her iki tabloda** durmak zorunda.
 * `channel` tablosundaki adlar silinmiyor: `rebuild` sonrası yeniden indeksleme adı
 * `track()`/`save()` yolundan tekrar yazar.
 *
 * Sürüm 4: şema değişmez; v3'te boş kalmış `channel_name_folded` satırlarını ve eski tek
 * sütunlu FTS trigger'larını onaran 3→4 göçü ([IndexMigrations.MIGRATION_3_4]) için sürüm
 * artırıldı.
 *
 * Tek istisna `channel` tablosundaki indeksleme durumu: o da yeniden inşa edilebilir
 * (kanal allowlist `:policy`/SharedPreferences tarafında yaşıyor), dolayısıyla yine
 * türetilmiş sayılır.
 *
 * Cihaz testleri bu sınıfı `Room.inMemoryDatabaseBuilder` ile açar: FTS4'ün gerçek
 * Android SQLite'ında kurulduğunu kanıtlayan tek yol (bkz. `androidTest`).
 */
@Database(
    entities = [ChannelEntity::class, VideoEntity::class, VideoFtsEntity::class],
    version = 4,
    exportSchema = true,
)
abstract class EytbIndexDatabase : RoomDatabase() {

    abstract fun indexDao(): IndexDao

    companion object {
        const val NAME = "eytb-index.db"

        /**
         * Dosyaya dayalı indeks. Tek örnek tutulmalı: SQLite yazar kilidi süreç içinde
         * paylaşılır, iki ayrı `RoomDatabase` nesnesi gereksiz kilit çekişmesi üretir.
         */
        fun open(context: Context): EytbIndexDatabase =
            Room.databaseBuilder(context, EytbIndexDatabase::class.java, NAME)
                // Gerçek göçler (satır koruyan): 1→2 tarama duvarı, 2→3 kanal adıyla arama,
                // 3→4 geri doldurma + trigger onarımı. Yıkıcı yol yalnız **bilinmeyen** bir
                // sürüm için son çare olarak kalıyor; bilinen sürümler buradan geçer ve
                // satırlar korunur (`goc satirlari korur`).
                .addMigrations(*IndexMigrations.ALL.toTypedArray())
                // İndeks bir önbellek: bozuk/açılamayan dosya veri kaybı değil, arama
                // geçici olarak "hazırlanıyor" der ve yeniden doldurulur.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
