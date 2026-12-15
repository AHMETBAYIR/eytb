/*
 * Kaynak: Flow (GPL-3.0), data/local/ContinueWatchingRule.kt ve
 *         ui/screens/home/HomeHistoryFilterResult.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli (`WatchRow`), allowlist filtresi, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.playback

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId

/**
 * İzleme geçmişinin **tek** satırı: bir profilin bir videoda kaldığı yer.
 *
 * Alanlar bilinçli olarak az (ticket 12 §3):
 *
 * - **URL yok.** İmzalı adreslerin ömrü 6 saat; depoya adres yazmak "eski URL'i oynat" diye
 *   bir yol temsil etmek olurdu. Oynatma her zaman kapıdan yeniden çözülür (ADR-0001).
 * - **thumbnail yok.** `videoId`'den türetilir (`https://i.ytimg.com/vi/<id>/hqdefault.jpg`):
 *   türetilebileni ikinci kez saklamak bayat bir kopya üretir.
 * - **`finished` bayrağı yok.** Bitirme = `positionMs == durationMs`; aranınca konumla
 *   çelişebilen ikinci bir gerçek olurdu.
 * - **`isShort` yok.** `VideoSummary.isShort` üç değerli (`null` = bilinmiyor) ve
 *   `VideoStreams`'ta hiç yok; shorts güvenilir biçimde ayıklanamadığı için tahmin yazılmaz.
 *   Bu yüzden Flow'un `!isShort` şartı kopyalanmadı.
 *
 * `updatedAtMs` **güvenilir saat**tir (`AppContainer.now()` → `TrustedClock`), duvar saati
 * değil: sıralama "en son yarıda bıraktığım" sorusuna cevap veriyor, cihaz saatiyle
 * oynanması bu sırayı bozmamalı.
 */
data class WatchRow(
    val profile: ProfileId,
    val video: VideoId,
    val channel: ChannelId,
    val title: String,
    val durationMs: Long,
    val positionMs: Long,
    val updatedAtMs: Long,
) {
    /** Konum süreyi aşamaz: bozuk bir satır "bitmedi" diye şeride düşmesin. */
    fun clamped(): WatchRow =
        if (durationMs > 0L && positionMs > durationMs) copy(positionMs = durationMs) else this

    /** Şeritte çizilen ilerleme; süre bilinmiyorsa `null`. */
    val fraction: Float?
        get() {
            if (durationMs <= 0L) return null
            return (positionMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat())
        }

    /** Bitmiş mi? Bitmiş satır **geçmişte kalır**, "tekrar izle"den düşer. */
    val isFinished: Boolean get() = durationMs > 0L && positionMs >= durationMs
}

/**
 * "Yarıda kalmış" tanımı — Flow'un ölçülmüş tek satırı (`%3 ≤ x ≤ %90`).
 *
 * Kopyalanan kısım saf aritmetik: hiçbir içerik yoluna dokunmuyor, yalnızca yerel bir
 * tabloyu süzüyor. `isShort` parametresi **bilinçli olarak çıkarıldı** ([WatchRow] KDoc'u).
 */
object ContinueWatchingRule {

    fun isStarted(
        positionMs: Long,
        durationMs: Long,
    ): Boolean = percentage(positionMs, durationMs) >= MIN_PERCENT

    fun isUnfinished(
        positionMs: Long,
        durationMs: Long,
    ): Boolean = percentage(positionMs, durationMs) <= MAX_PERCENT

    fun canContinue(
        positionMs: Long,
        durationMs: Long,
    ): Boolean = isStarted(positionMs, durationMs) && isUnfinished(positionMs, durationMs)

    private fun percentage(
        positionMs: Long,
        durationMs: Long,
    ): Float = if (durationMs > 0) positionMs.toFloat() / durationMs.toFloat() * 100f else 0f

    private const val MIN_PERCENT = 3f
    private const val MAX_PERCENT = 90f
}

/** Şeritte en fazla kaç video — ticket 12: "en son yarıda kalan 5–10 video". */
const val CONTINUE_WATCHING_LIMIT: Int = 10

/**
 * **"Tekrar izle" şeridinin seçimi — tek yol.**
 *
 * Flow'un `filterHomeHistory` kuyruğundan (`isStarted` + `isUnfinished` + en yeni önce +
 * `take(limit)`) uyarlanmıştır; eklenen tek şey **allowlist filtresi**.
 *
 * Filtre burada, çünkü ADR-0001'in sınırı burası: satır `channelId` taşıyor, yani geçmiş
 * tablosu artık içerik **künyesi** taşıyor. Okuma anında `channel_id ∈ allowlist` şartı
 * konmazsa allowlist'ten çıkarılan bir kanalın başlığı + thumbnail'i görünmeye devam eder.
 * Allowlist **her çağrıda taze** verilir (`AllowList` bir snapshot); uzun ömürlü tek motor
 * aynı tuzağa düşerdi (`:gate/GatedContentSource`).
 *
 * Satırlar **silinmez**, yalnız gizlenir: kanal yeniden eklenirse geçmiş anında geri gelir
 * (`:download/LocalPlaybackGate` aynı kararı veriyor: iptal dosyayı silmez, durum türetilir).
 *
 * İkinci bir `rows.take(10)` yazan yol bir **bug**dır: bu fonksiyonun dışında süzme yok.
 */
fun continueWatching(
    rows: List<WatchRow>,
    allowList: AllowList,
    limit: Int = CONTINUE_WATCHING_LIMIT,
): List<WatchRow> =
    rows.asSequence()
        .map { it.clamped() }
        .filter { allowList.contains(it.channel) }
        .filter { ContinueWatchingRule.canContinue(it.positionMs, it.durationMs) }
        .sortedWith(HISTORY_ORDER)
        .take(limit.coerceAtLeast(0))
        .toList()

/**
 * Geçmiş sırası: **en yeni önce, eşitlikte `videoId` artan**.
 *
 * İkinci anahtar zorunlu, çünkü `updatedAtMs` tek başına **kararsız**: aynı turda yazılan
 * iki satır çoğu zaman aynı milisaniyeye düşüyor (bütçe/kayıt turu toplu yazıyor) ve tek
 * anahtarlı `sortedBy` eşitlikte giriş sırasını korur — yani tablo sayfası değişince şerit ve
 * geçmiş, yeniden çizimde **yer değiştirebilir**. Bu, [WatchCursor]'ın keyset sözleşmesiyle
 * (`updated_at_ms DESC, video_id ASC`) aynı toplam düzen: liste ile SQL sayfası aynı şeyi
 * söylüyor, "sayfa 2'nin ilk satırı sayfa 1'in sonundan sonra" varsayımı da böylece doğru.
 */
internal val HISTORY_ORDER: Comparator<WatchRow> =
    compareByDescending<WatchRow> { it.updatedAtMs }.thenBy { it.video.value }

/**
 * **Geçmiş sekmesi**nin iki bölümü (ticket 20) — tek karar noktası.
 *
 * `resume` = yarıda kalanlar ("Devam et"), `past` = geri kalan her şey: bitmişler **ve**
 * %3'ün altında kalanlar (birkaç saniye bakılmış video "bitirdim" değildir, Flow da onu
 * "devam et" saymıyor). İki bölüm **ayrık**: aynı satır iki yerde görünmez.
 *
 * `past` bölümü "bitmiş" demek değildir, "devam et altına düşmüş" demektir; satırın
 * soluk çizilmesi kararını da bu ayrım veriyor (`WatchRow.isFinished`).
 */
data class HistorySections(
    val resume: List<WatchRow>,
    val past: List<WatchRow>,
) {
    val total: Int get() = resume.size + past.size

    val isEmpty: Boolean get() = resume.isEmpty() && past.isEmpty()
}

/**
 * Geçmiş listesini **üyelikle** süzer ve iki bölüme ayırır.
 *
 * `continueWatching`'den iki farkı bilinçli:
 *
 * 1. **tavan yok** — sekme geçmişin tamamıdır; şerit ise 5–10 satırlık bir vitrin.
 * 2. "Devam et" bölümü de `past` da aynı süzgeçten geçer: `allowList.contains(channel)`.
 *
 * `PolicyEngine.decideChannel` **bilinçli olarak kullanılmıyor**: o fonksiyon allowlist'ten
 * sonra pencereye ve bütçeye de bakar, yani "bugün süren doldu" anında liste boşalırdı.
 * Bu, çocuğun kendi verisi hakkında **yanlış bir cümle** olurdu ("Henüz bir şey
 * izlemedin"). Kilit zaten bütün çocuk ekranlarını kapatıyor; burada sorulan soru
 * "hangi satırlar izinli kanallardan" — "şu an izlenebilir mi" değil.
 *
 * Sıra: `updatedAtMs` azalan, eşitlikte `videoId` artan ([HISTORY_ORDER]) — tek anahtarlı
 * sıralama eşit zaman damgalarında kararsızdı. Öneri motoru yok (ticket 20 son notu):
 * hiçbir satır "sıradaki video" diye öne çıkarılmıyor, liste yalnız geriye bakıyor.
 */
fun historySections(
    rows: List<WatchRow>,
    allowList: AllowList,
): HistorySections {
    val visible =
        rows.asSequence()
            .map { it.clamped() }
            .filter { allowList.contains(it.channel) }
            .sortedWith(HISTORY_ORDER)
            .toList()
    // Bölümler ayrık: `past` "devam et olmayan"dır, `isFinished` değil.
    val (resume, past) = visible.partition {
        ContinueWatchingRule.canContinue(it.positionMs, it.durationMs)
    }
    return HistorySections(resume = resume, past = past)
}

/**
 * **Keyset imleci** — geçmiş okumasının tek anahtarı: `(updated_at_ms, video_id)`.
 *
 * Neden `OFFSET` değil: tarihçe büyüdükçe `OFFSET n` n satır okur, ve araya giren bir yazma
 * sayfayı **kaydırır** (satır atlanır ya da iki kez gelir). Keyset son görülen satırın
 * anahtarını taşır, yani sıralama sabit kalır ve her sayfa yalnız kendi `LIMIT`'i kadar
 * satır okur.
 *
 * Kopyalanan sorgu: Flow (GPL-3.0) `WatchHistoryDao.kt:44-65` — *"One keyset page, newest
 * first … a single cursor over a long history outgrows its CursorWindow and fails on the
 * refill (#1054)"*. Aynı arıza bizde de vardı: tek `Cursor` bütün tabloyu açılışta ana
 * iş parçacığında okuyordu.
 */
data class WatchCursor(
    val updatedAtMs: Long,
    val videoId: String,
) {
    companion object {
        /**
         * Sayfa boyu. 200: `CursorWindow` (2 MB) sınırının çok altında kalır ve 46 000
         * satırlık bir geçmişte bile açılış tek turda biter — ölçü (`flow`
         * `WatchHistoryEntity.kt:10-15`) bizim ölçeğimizin üst sınırı.
         */
        const val PAGE_SIZE: Int = 200
    }
}

/**
 * Geçmiş deposu — `:app`'te SQLite, testte sahte. `:playback` Android tipi görmez.
 *
 * `write` **tek satır** yazar (konum + künye birlikte): konum ile başlık/süre asla ayrı
 * düşemez. Uygulama tarafında bu tek `INSERT` demektir; "tek transaction" bütçeyle
 * birleştirme anlamına gelmiyor (bütçe kendi 60 sn'lik yazmasında kalıyor).
 */
interface WatchJournal {

    /**
     * **Tek profilin tek keyset sayfası**, en yeni önce (`updated_at_ms DESC, video_id ASC`).
     *
     * Yalnız [profile]'ın satırları döner: kardeş profilin satırları sorguya hiç girmez
     * (ADR-0006; indeks de `(profile_id, updated_at_ms DESC)`). `after == null` = ilk sayfa.
     * Sözleşme: dönen satırların `(updatedAtMs, video)` çifti `after`'dan **kesin olarak**
     * sonra gelir (`updated_at_ms < a` ya da `updated_at_ms == a && video_id > v`), yani
     * çağıran imleci son satırdan türetip sayfalar; satır ne atlanır ne tekrarlanır.
     * `OFFSET` yok — gerekçe [WatchCursor].
     *
     * Sayfa boyundan az satır dönerse liste bitmiştir.
     */
    fun page(
        profile: ProfileId,
        after: WatchCursor? = null,
        limit: Int = WatchCursor.PAGE_SIZE,
    ): List<WatchRow>

    fun write(row: WatchRow)

    /** Profil silme onayının sayısı (ADR-0006). */
    fun count(profile: ProfileId): Int

    fun deleteProfile(profile: ProfileId)

    /**
     * **Tek satır** silme — Geçmiş sekmesi (ticket 20).
     *
     * Bu, izlenecek bir videoyu engellemez: satır yalnız "kaldığım yer" bilgisini taşır.
     * Aynı video yine açılabilir, çünkü karar `PolicyEngine`'de (ADR-0001).
     */
    fun delete(profile: ProfileId, video: VideoId)

    /**
     * **Aktif profilin** bütün satırlarını siler ("Geçmişi temizle").
     *
     * Bütçe defterine dokunmaz — ayrı dosya, ayrı depo (`SqliteWatchJournal` KDoc'u).
     * "Kaydı silerek süreyi geri almak" ADR-0001'in yasakladığı sınıftır.
     */
    fun clear(profile: ProfileId)
}
