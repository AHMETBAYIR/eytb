package dev.eytb.index.room

import android.content.Context
import android.database.Cursor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.eytb.gate.VideoSummary
import dev.eytb.index.IndexState
import dev.eytb.index.backfill.BackfillState
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **Cihaz doğrulaması**: Room'un ürettiği FTS4 şeması, trigger'ları ve DAO sorguları
 * gerçek Android SQLite'ında çalışıyor mu?
 *
 * Neden ayrı bir test: `unicode61`'in `ı ↔ i` davranışı ve `fts5` modülünün yokluğu
 * platform SQLite'ına bağlı. JVM birim testleri bunu kanıtlayamaz (`docs/research/
 * ticket-06-local-index.md` §2, §8 "Test edilebilirlik").
 *
 * `./gradlew :index-room:connectedDebugAndroidTest`
 */
@RunWith(AndroidJUnit4::class)
class LocalFtsIndexDeviceTest {

    private val channel = ChannelId("UC" + "e".repeat(22))
    private var now = 1_700_000_000L

    private lateinit var db: EytbIndexDatabase
    private lateinit var index: RoomVideoSearchIndex

    @Before
    fun setUp() {
        now = 1_700_000_000L
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EytbIndexDatabase::class.java).build()
        index = RoomVideoSearchIndex(db, clock = { now })
        index.track(channel, name = "Test Kanalı")
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun fts4_kuruluyor_ve_geriye_donuk_arama_calisiyor() {
        index.upsert(
            channel,
            listOf(
                summary("v1", "Kılıç Ustası"),
                summary("v2", "Şişli'de Bir Gün"),
                summary("v3", "İĞDIR'da Kış"),
                summary("v4", "IŞIK Hızı"),
                summary("v5", "Çocuklar İçin Kodlama"),
            ),
            verified = false,
        )

        // Çocuk ASCII klavyeyle yazıyor: hepsi bulunmalı.
        assertEquals(listOf("Kılıç Ustası"), titles("kilic"))
        assertEquals(listOf("Şişli'de Bir Gün"), titles("sisli"))
        assertEquals(listOf("İĞDIR'da Kış"), titles("igdir"))
        assertEquals(listOf("IŞIK Hızı"), titles("isik"))
        assertEquals(listOf("Çocuklar İçin Kodlama"), titles("cocuk"))

        // Türkçe klavye de aynı sonucu verir (simetrik katlama).
        assertEquals(listOf("Kılıç Ustası"), titles("kılıç"))
        assertEquals(listOf("IŞIK Hızı"), titles("ışık"))

        // Önek araması: ekler eşleşmeyi bozmaz.
        assertEquals(listOf("Çocuklar İçin Kodlama"), titles("cocuklar"))

        // Çok kelimeli sorgu: kelimeler **örtük AND** ile bağlanır (`kilic* ustasi*`).
        // `AND` yazılsaydı bu cihazda 0 satır dönerdi (bkz. asagidaki test).
        assertEquals(listOf("Kılıç Ustası"), titles("kilic ust"))
        assertEquals(listOf("Şişli'de Bir Gün"), titles("sisli gun"))
    }

    @Test
    fun and_operatoru_bu_platformda_calismiyor() {
        // Neden `searchMatchQuery` boşlukla birleştiriyor: Android'in FTS4 standart
        // sözdiziminde `AND` bir **terim**, operatör değil. Bu ölçüm JVM'de alınamaz.
        index.upsert(channel, listOf(summary("v1", "Kılıç Ustası")), verified = false)

        assertEquals(0, count("SELECT count(*) FROM video_fts WHERE video_fts MATCH 'kilic* AND ustasi*'"))
        assertEquals(1, count("SELECT count(*) FROM video_fts WHERE video_fts MATCH 'kilic* ustasi*'"))
        assertEquals(1, count("SELECT count(*) FROM video_fts WHERE video_fts MATCH 'kilic' OR video_fts MATCH 'ustasi'"))
    }

    @Test
    fun katlanmis_sutun_olmasa_kilic_bulunamazdi() {
        // Premise'i cihazda kanıtla: unicode61 'ı'yı katlamıyor.
        val raw = db.openHelper.writableDatabase
        raw.execSQL("CREATE VIRTUAL TABLE raw_title_fts USING fts4(title, tokenize=unicode61)")
        raw.execSQL("INSERT INTO raw_title_fts(title) VALUES ('Kılıç Ustası')")

        assertEquals(0, count("SELECT count(*) FROM raw_title_fts WHERE raw_title_fts MATCH 'kilic'"))
        assertEquals(1, count("SELECT count(*) FROM raw_title_fts WHERE raw_title_fts MATCH 'kılıç'"))

        // Katlanmış gölge sütun bu boşluğu kapatıyor.
        index.upsert(channel, listOf(summary("v1", "Kılıç Ustası")), verified = false)
        assertEquals(1, count("SELECT count(*) FROM video_fts WHERE video_fts MATCH 'kilic'"))
    }

    @Test
    fun fts_operatoru_girdiden_sizamaz() {
        index.upsert(
            channel,
            listOf(summary("v1", "Kılıç Ustası"), summary("v2", "NEAR OR and")),
            verified = false,
        )

        // Ham girdi doğrudan MATCH'e gitseydi bu sözdizimi hatası verirdi:
        assertTrue(runCatching { titles("NEAR(kilic\" OR *") }.isSuccess)

        // Katlanmış ifade yalnızca terim üretir; sonuç ya vardır ya yoktur, hata yoktur.
        assertEquals(emptyList<String>(), titles("NEAR(kilic\" OR *"))
        assertEquals(listOf("NEAR OR and"), titles("near"))
        assertEquals(listOf("NEAR OR and"), titles("or"))
    }

    @Test
    fun kanal_cikarilinca_videolari_silinir_ve_tombstone_kalir() {
        index.upsert(channel, listOf(summary("v1", "Kılıç Ustası"), summary("v2", "IŞIK Hızı")), verified = false)
        assertEquals(2, index.status().videoCount)
        assertEquals(2, count("SELECT count(*) FROM video_fts")) // trigger'lar indeksi doldurdu

        index.removeChannel(channel)

        assertEquals(0, index.status().videoCount)
        assertEquals(0, count("SELECT count(*) FROM video_fts"))
        assertEquals(emptyList<String>(), titles("kilic"))
        assertEquals(IndexState.MISSING, index.state(channel))
        // Tombstone duruyor: denetim kaydı ve yeniden ekleme için.
        assertEquals(1, count("SELECT count(*) FROM channel WHERE removed_at IS NOT NULL AND index_state = 'removed'"))
    }

    @Test
    fun teyitli_sahip_kaydi_yalniz_oynatma_yanitindan_yazilir() {
        // Kanal listesinden gelen satır teyitsiz: kapı hızlı-ret yolunu kullanamaz.
        index.upsert(channel, listOf(summary("v1", "Kılıç Ustası")), verified = false)
        assertNull(index.verifiedChannelOf(VideoId("v1")))
        assertEquals(Ownership.Unknown, index.ownershipOf(VideoId("v1")))

        // Oynatma yanıtından gelen yazma teyitli olur.
        index.upsert(channel, listOf(summary("v1", "Kılıç Ustası")), verified = true)
        assertEquals(channel, index.verifiedChannelOf(VideoId("v1")))

        val verified = index.ownershipOf(VideoId("v1")) as Ownership.Verified
        assertEquals(channel, verified.channelId)
        // Deny-only yetki: bu satır izin üretmez.
        assertTrue(!verified.authorisesPlayback)
    }

    @Test
    fun izlenmeyen_kanal_icin_yazma_yok() {
        val stranger = ChannelId("UC" + "f".repeat(22))
        index.upsert(stranger, listOf(summary("v1", "Kılıç Ustası")), verified = true)

        assertEquals(0, index.status().videoCount)
        assertEquals(emptyList<String>(), titles("kilic"))
        assertNull(index.verifiedChannelOf(VideoId("v1")))
    }

    @Test
    fun ayni_sayfa_iki_kez_yazilirsa_satir_sayisi_degismez() {
        val page = listOf(summary("v1", "Kılıç Ustası"), summary("v2", "Şişli'de Bir Gün"))

        index.upsert(channel, page, verified = false)
        index.upsert(channel, page, verified = false)
        index.upsert(channel, page, verified = true) // kapının geri yazması da tekrar üretmez

        assertEquals(2, index.status().videoCount)
        assertEquals(2, count("SELECT count(*) FROM video_fts"))
        // Başlık/gösterim alanları bozulmadı.
        assertEquals(listOf("Kılıç Ustası"), titles("kilic"))
    }

    @Test
    fun indeks_bos_ile_sonuc_yok_ayrilir() {
        assertEquals(SearchReadiness.PREPARING, index.status().readiness)

        index.upsert(channel, listOf(summary("v1", "Kılıç Ustası")), verified = false)
        assertEquals(SearchReadiness.READY, index.status().readiness)

        // Arama açık ama isabet yok: "N videoda sonuç yok" denebilir.
        assertEquals(0, index.status().videoCount - index.search("kilic").size)
    }

    @Test
    fun ilerleme_cihazda_kalici_okunuyor() {
        val progress = index.load(channel)!!
        assertEquals(BackfillState.PENDING, progress.state)

        index.upsert(channel, listOf(summary("v1", "Kılıç Ustası"), summary("v2", "IŞIK Hızı")), verified = false)
        index.save(progress.copy(state = BackfillState.READY, indexedCount = 500, lastRefreshAt = now))

        val reloaded = index.load(channel)!!
        assertEquals(BackfillState.READY, reloaded.state)
        assertEquals(IndexState.READY, index.state(channel))

        // `indexed_count` depodaki **gerçek** satır sayısından okunur: sayaç kayarsa
        // kendini onarır ("hazır" kuralı yanlış sayıya dayanmasın).
        assertEquals(2, reloaded.indexedCount)
        // Ham sütunda plan değeri duruyor (UI "indeksleniyor · 412 video" için).
        assertEquals(500, count("SELECT indexed_count FROM channel WHERE channel_id = '${channel.value}'"))
    }

    // --- yardımcılar --------------------------------------------------------

    private fun summary(videoId: String, title: String) = VideoSummary(
        videoId = VideoId(videoId),
        channelId = channel,
        title = title,
        durationSeconds = 300,
        thumbnailUrl = null,
        isShort = null,
    )

    private fun titles(query: String): List<String> = index.search(query).map { it.title }

    private fun count(sql: String): Int = db.openHelper.writableDatabase.query(sql).use { cursor: Cursor ->
        cursor.moveToFirst()
        cursor.getInt(0)
    }
}
