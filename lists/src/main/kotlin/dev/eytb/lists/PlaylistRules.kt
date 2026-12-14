/*
 * Kaynak: Flow (GPL-3.0), data/local/dao/PlaylistDao.kt (130-200, 227-280)
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı — SQL yerine saf kural.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.lists

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId

/*
 * Özellik çıkarımı: Flow bu kuralları **SQL içinde** yaşıyor (`MAX(position)+1`,
 * "tüm pozisyonları tek transaction'da yeniden yaz", `INSERT OR IGNORE`). Biz aynı kuralları
 * saf fonksiyon olarak yazdık ve SQL uyarlaması bunları çağırıyor. Sebep ADR-0001'in
 * test tarafı: "aynı video iki kez eklenmez" bir SQL cümlesinin davranışı değil, ürünün
 * kuralıdır — emülatörsüz kanıtlanabilmeli. Çıkarılanlar: çoklu ekleme (`addAll`, tek
 * yazma), `moveTo(position)` (araya sürükleme), müzik listesi ayrımı, indirme/`isDownloaded`
 * alanları.
 *
 * **Korunanlar**: ekleme = sona (`MAX+1`), uçlarda no-op taşıma, silme sonrası boşluk
 * kapatma, yeniden sıralamanın **permütasyon** olması (uzunluk ve kimlik kümesi korunur).
 */

/**
 * Ekleme denemesinin sonucu — üç ayrı şey, üç ayrı arayüz cevabı.
 *
 * `AlreadyPresent` "zaten listede" yazar ve **hiç satır yazmaz** (ölü satır yok, pozisyon
 * bozulmaz). `NotAllowed` yazmaz ve gerekçesini taşır: kanal **kanal allowlist**'te değil.
 */
sealed interface AddOutcome {

    /** Satır yazıldı; [item] sona eklenmiş hâli (pozisyon atanmış). */
    data class Added(val item: PlaylistItem) : AddOutcome

    /** Aynı video bu listede zaten var — satır sayısı ve pozisyonlar değişmedi. */
    data class AlreadyPresent(val videoId: VideoId) : AddOutcome

    /** Kanal allowlist'te değil; listeye yazılmadı. */
    data class NotAllowed(val channelId: ChannelId) : AddOutcome
}

/** Saf liste kuralları. Hiçbiri G/Ç yapmaz; hepsi aynı girdi için aynı çıktıyı verir. */
object PlaylistRules {

    /** Sona ekleme: `MAX(position) + 1`; boş listede `0`. */
    fun appendPosition(existing: List<PlaylistItem>): Int =
        (existing.maxOfOrNull { it.position } ?: -1) + 1

    /**
     * Ekleme kararı — **tek** kapı.
     *
     * Sıra bilinçli: önce **izin** (allowlist üyeliği), sonra **teklik**. İzinsiz bir video
     * hiç yazılmaz; "zaten var" cevabını vermek, izinsiz bir satırın listede durduğunu
     * kabul etmek olurdu.
     *
     * Buradaki kontrol `PolicyEngine.decideChannel` **değil**: o bütçeyi ve program
     * penceresini de sorar, yani bugünkü süre dolduğunda listeye ekleme yapılamaz olurdu.
     * Kural yalnızca **üyelik**: "bu kanal izinli mi". Oynatma kararı yine oynatma anında,
     * kapıda verilir (ADR-0001).
     */
    fun add(
        existing: List<PlaylistItem>,
        candidate: PlaylistItem,
        allowList: AllowList,
    ): AddOutcome = when {
        !allowList.contains(candidate.channelId) -> AddOutcome.NotAllowed(candidate.channelId)
        existing.any { it.videoId == candidate.videoId } -> AddOutcome.AlreadyPresent(candidate.videoId)
        else -> AddOutcome.Added(candidate.copy(position = appendPosition(existing)))
    }

    /**
     * Bir adım yukarı (`-1`) / aşağı (`+1`).
     *
     * Uçta **hiçbir şey olmaz**: liste aynen döner (aynı pozisyonlar). Dönen liste her
     * durumda `0..n-1` olarak yeniden numaralanır — "silme sonrası boşluk kapatma" ile aynı
     * kural, çünkü iki ayrı numaralandırma iki ayrı sıra demek olurdu.
     */
    fun move(items: List<PlaylistItem>, videoId: VideoId, delta: Int): List<PlaylistItem> {
        val ordered = ordered(items)
        val from = ordered.indexOfFirst { it.videoId == videoId }
        if (from < 0) return ordered
        val to = from + delta
        if (to !in ordered.indices) return ordered
        val moved = ordered.toMutableList()
        moved.add(to, moved.removeAt(from))
        return renumber(moved)
    }

    fun moveUp(items: List<PlaylistItem>, videoId: VideoId): List<PlaylistItem> = move(items, videoId, -1)

    fun moveDown(items: List<PlaylistItem>, videoId: VideoId): List<PlaylistItem> = move(items, videoId, +1)

    /**
     * Silme sonrası boşluk kapatma: sıra korunur, pozisyonlar `0..n-1` olur.
     *
     * Boşluk bırakmak zararsız görünür ama iki yerde ısırır: "sıradaki" hesabı
     * (`position + 1`) var olmayan bir komşuya bakar, ve yeniden sıralama tek transaction'da
     * tüm pozisyonları yazdığı için boşluk zaten kapanır — iki farklı davranış olmasın.
     */
    fun closeGap(items: List<PlaylistItem>): List<PlaylistItem> = renumber(ordered(items))

    /**
     * **Geri alma**: çıkarılan satırı **eski yerine** koyar.
     *
     * Kaynak: Flow (GPL-3.0) `PlaylistDao.kt:183-189` `restorePlaylistVideos` — *"Puts entries
     * back where they were, with their original position and date added"*. Sondaki `MAX+1`
     * ile eklemek geri alma **değildir**: çocuk videoyu 3. sıradan çıkardıysa 3. sıraya dönmeli.
     *
     * [index] satırın **çıkarılmadan önceki** pozisyonu; liste o arada kısaldığı için
     * `coerceIn` ile mevcut aralığa kırpılıyor (uçtan çıkarma = sona geri koyma). Zaten
     * listede duran bir kimlik ikinci satır üretmez: kimlik önce süzülüyor.
     */
    fun insertAt(items: List<PlaylistItem>, item: PlaylistItem, index: Int): List<PlaylistItem> {
        val without = ordered(items).filterNot { it.videoId == item.videoId }
        val placed = without.toMutableList()
        placed.add(index.coerceIn(0, placed.size), item)
        return renumber(placed)
    }

    /** Pozisyona göre sıralı kopya. `position` eşitse video kimliği kararlı bir sıra verir. */
    fun ordered(items: List<PlaylistItem>): List<PlaylistItem> =
        items.sortedWith(compareBy({ it.position }, { it.videoId.value }))

    private fun renumber(ordered: List<PlaylistItem>): List<PlaylistItem> =
        ordered.mapIndexed { index, item -> if (item.position == index) item else item.copy(position = index) }

    /**
     * Listelerin **kendi** sırası (yukarı/aşağı) — öğelerin sırasından bağımsız.
     *
     * `:app` bu kuralı çağırıyor; burada duruyor ki liste sırasının kuralları da (uçta
     * no-op, permütasyon) JVM testinde olsun. Öğe kuralıyla aynı ritim: sırala, taşı,
     * `0..n-1` yeniden numarala.
     */
    fun move(playlists: List<Playlist>, id: PlaylistId, delta: Int): List<Playlist> {
        val ordered = playlists.sortedBy { it.position }
        val from = ordered.indexOfFirst { it.id == id }
        if (from < 0) return ordered
        val to = from + delta
        if (to !in ordered.indices) return ordered
        val moved = ordered.toMutableList()
        moved.add(to, moved.removeAt(from))
        return renumberPlaylists(moved)
    }

    /** Liste sırasını `0..n-1` yapar; taşıma ve silme sonrası tek çağrı noktası. */
    fun renumberPlaylists(playlists: List<Playlist>): List<Playlist> =
        playlists.mapIndexed { index, playlist ->
            if (playlist.position == index) playlist else playlist.copy(position = index)
        }
}
