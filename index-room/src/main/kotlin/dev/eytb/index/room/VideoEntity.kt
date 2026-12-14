package dev.eytb.index.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * İndeksin **tek içerik tablosu**. Arama ve `videoId → channelId` haritası buradan gelir.
 *
 * Şema: `docs/research/ticket-06-local-index.md` §8. Ölçülen maliyet (50 000 satır,
 * `:memory:`): tablo 7 172 KiB + FTS 1 068 KiB ≈ **10 MB**.
 *
 * Notlar:
 * - `id` = FTS `docid`'i **ve** kabul sırası: kanal akışı yeniden eskiye geldiği için
 *   bir kanalın satırları arasında monoton. `AUTOINCREMENT` bilinçli: kanal çıkarılıp
 *   satırlar silindiğinde rowid yeniden kullanılırsa eşit tarihli satırlarda sıralama
 *   anahtarı oynar; `AUTOINCREMENT` bunu imkânsız kılar.
 * - `uploaded_at` **NULL olabilir**: kaynak tarih vermezse (canlı yayın, ayrıştırılamayan
 *   metin) `NULL` yazılır — uydurma tarih yok. Sıralama SQLite'ta `uploaded_at DESC`
 *   (NULL'lar sonda) + `id DESC` ile yapılıyor; tarihli satırlar kendi arasında gerçek
 *   tarihe göre sıralanır, tarihsizler sonda kalır. Sütun `v1`'den beri nullable olarak
 *   şemada (`ticket 06` ileriye dönük eklemişti), ticket 22 onu **doldurmaya** başladı:
 *   şema değişmediği için migration gerekmedi, eski satırlar `NULL` ile geçerli kaldı.
 * - `is_short` **üç değerli** (`NULL` = bilinmiyor): kanal akışı `lockupViewModel`
 *   yolundan geldiği için `false` "shorts değil" demek değil (ticket 05 §5).
 * - `owner_verified` = 1 **yalnızca** oynatıcı yanıtından (`streams().channelId`) yazılır;
 *   kanal listesinden gelen satır 0 kalır. Bu bayrak **ret** yetkisidir, izin değil
 *   (bkz. [Ownership]).
 */
@Entity(
    tableName = "video",
    foreignKeys = [
        ForeignKey(
            entity = ChannelEntity::class,
            parentColumns = ["channel_id"],
            childColumns = ["channel_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        // "bu videoId biliniyor mu / hangi kanalın" — tek gerçek kimlik + upsert anahtarı.
        Index(value = ["video_id"], unique = true),
        // Global feed, yeniden eskiye. Room `DESC` yazamıyor; SQLite bir B-tree'yi
        // geriye doğru tarayabildiği için artan indeks `ORDER BY … DESC` için de geçerli.
        Index(value = ["uploaded_at", "id"], name = "idx_video_feed"),
        // Kanal sayfası + `ON DELETE CASCADE` için gereken `channel_id` öneki.
        Index(value = ["channel_id", "uploaded_at", "id"], name = "idx_video_channel_feed"),
    ],
)
data class VideoEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "video_id")
    val videoId: String,
    @ColumnInfo(name = "channel_id")
    val channelId: String,
    /** Gösterim başlığı — **orijinal** yazımıyla (`Kılıç`). */
    val title: String,
    /** Arama başlığı: [dev.eytb.index.TurkishFold.fold] çıktısı (`kilic`). */
    @ColumnInfo(name = "title_folded")
    val titleFolded: String,
    /**
     * Kanalın **katlanmış adı** (`Lezzet Okulu` → `lezzet okulu`) — ikinci arama sütunu.
     *
     * Neden burada: `video_fts` **harici içerik** tablosu (`content = video`), yani FTS'in
     * sütunları `video` tablosunun sütunları olmak zorunda. Çocuk "kurzgesagt" yazınca
     * videoyu bulmalı — ad yalnız `channel` tablosunda dursaydı bulamazdı (`search.md` #5).
     * Kopya bilinçli: ad `channel`'da hâlâ asıl kaynak, burası arama için türetilmiş gölge.
     * Ad sonradan değişirse satırlar bir sonraki yenilemede düzelir (indeks bir önbellek).
     */
    @ColumnInfo(name = "channel_name_folded")
    val channelNameFolded: String,
    /** `NULL` = canlı yayın/bilinmiyor (`StreamInfoItem.getDuration()` `-1` dönebilir). */
    @ColumnInfo(name = "duration_s")
    val durationSeconds: Long?,
    @ColumnInfo(name = "thumbnail_url")
    val thumbnailUrl: String?,
    /**
     * Yayın tarihi, **epoch saniye** (`VideoSummary.uploadedAt`'ten). `NULL` = kaynak tarih
     * vermedi (bkz. sınıf notu). Saniye çözünürlüğü bilinçli: aynı günün videoları arasında
     * sıralama bozulmasın.
     */
    @ColumnInfo(name = "uploaded_at")
    val uploadedAt: Long?,
    /**
     * "3 yıl önce" metni — **yazılmıyor.** Tarih artık yapısal olarak [uploadedAt]'te;
     * metni de saklamak aynı bilginin ikinci, ayrıştırılmamış kopyası olurdu. Sütun, şema
     * migration'ı yapmamak için duruyor (indeks türetilebilir bir önbellek, ama gereksiz
     * şema değişikliği cihazda eski satırları siler).
     */
    @ColumnInfo(name = "uploaded_text")
    val uploadedText: String?,
    /**
     * Tarih kesin mi? **Yazılmıyor, `false` kalıyor.** `:gate` yaklaşıklığı
     * (`DateWrapper.isApproximation()`) taşımıyor: göreli biçim her durumda aynı, ve
     * "kesin" diye işaretlenmiş yaklaşık bir tarih, işaretlenmemiş olandan daha yanlış olurdu.
     */
    @ColumnInfo(name = "uploaded_precise")
    val uploadedPrecise: Boolean,
    /** `NULL` = bilinmiyor. `false` **"shorts değil" demek değildir.** */
    @ColumnInfo(name = "is_short")
    val isShort: Boolean?,
    /** 1 = sahip oynatma yanıtıyla teyit edildi. Yalnız **ret** için yetkili. */
    @ColumnInfo(name = "owner_verified")
    val ownerVerified: Boolean,
    @ColumnInfo(name = "first_seen_at")
    val firstSeenAt: Long,
    @ColumnInfo(name = "last_seen_at")
    val lastSeenAt: Long,
)

/**
 * Türetilmiş tam metin indeksi: **harici içerik** (`contentEntity`), yani metnin ikinci
 * kopyası yok (50 000 satırda 1 068 KiB'a karşı 5 532 KiB — rapor §1.3).
 *
 * Room senkron trigger'larını kendisi kurar; **yazma daima [VideoEntity] üzerinden**
 * yapılmalıdır, bu tabloya doğrudan `INSERT` yapılmaz.
 *
 * `unicode61` `ş/ğ/ü/ö/ç` ve `İ`'yi kendisi katlar; **`ı ↔ i` eşlemesini yapmaz**.
 * Bu yüzden indekslenen sütun katlanmış gölge sütundur ([VideoEntity.titleFolded]) ve
 * sorgu da aynı fonksiyondan geçer. Ayrıntı: `TurkishFold.kt`.
 *
 * İndeks **tamamen türetilebilir** olduğu için şema değişince migration gerekmez:
 * `DROP TABLE video_fts` + yeniden kur + `INSERT INTO video_fts(video_fts) VALUES('rebuild')`
 * (50 000 satırda 0,04 s — ölçüldü).
 *
 * **Neden FTS4, gömülü SQLite + FTS5 değil (F-Droid artık kısıt değil, yine de FTS4):**
 * FTS5'in bize kazandırdığı şey yok — ihtiyaç önek eşleşmesi + terimlerin VE'si, ikisi de
 * FTS4'te var ve cihazda ölçüldü. Buna karşılık gömülü SQLite (`sqlite-bundled`) iki ABI'de
 * **≈ +2,4 MiB** APK demek (arm64 1 310 776 B + armv7 1 253 332 B, ölçüldü) ve yayınlanmış
 * hiçbir Room'da `@Fts5` **yok** → FTS tablosunu ve senkron trigger'larını elle yazmak,
 * `contentEntity` kolaylığını kaybetmek gerekir. Tetikleyici fark: **sonsuz arama veya
 * alaka sıralaması (bm25/trigram)** gerekirse hesap değişir; o zaman tek modül, tek
 * annotation ve tek `MATCH` birleştirmesi değişir (örtük `AND` her iki sözdiziminde geçerli).
 */
@Fts4(
    contentEntity = VideoEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    // Varsayılan `remove_diacritics=1`; açıkça yazmak ucuz belge. `=2` API 30+ (SQLite
    // 3.27.0) ister ve Türkçede düzelttiği bir şey yok (rapor §2.4).
    tokenizerArgs = ["remove_diacritics=1"],
)
@Entity(tableName = "video_fts")
data class VideoFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowId: Long,
    @ColumnInfo(name = "title_folded")
    val titleFolded: String,
    /**
     * İkinci arama sütunu: kanal adı. Sorgu `WHERE video_fts MATCH :q` yazdığı için
     * (sütun belirtilmeden) **iki sütun birden** aranır: başlık ya da kanal adı eşleşmesi
     * yeter (`search.md` #5). Kopya: `references/newpipe/.../SubscriptionDAO.kt:27-33`
     * — yerel listeyi ad üzerinden süzen tek upstream örneği.
     */
    @ColumnInfo(name = "channel_name_folded")
    val channelNameFolded: String,
)
