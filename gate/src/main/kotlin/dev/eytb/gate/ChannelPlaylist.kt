package dev.eytb.gate

import dev.eytb.policy.ChannelId

/**
 * Bir kanalın **kendi** oynatma listesi — içerik kaynağının künyesi, izin değil.
 *
 * ## Neden URL yok
 *
 * Bu tür bir [VideoOption] gibi bir *teklif*tir: listede görünmesi hiçbir videoyu
 * oynatılabilir yapmaz (ADR-0007). Liste açıldığında öğeler [ContentSource.playlistItems]
 * ile gelir ve her satır **oynatma anında** yeniden kapıdan geçer (ADR-0001). Adres
 * taşısaydı liste, kapının dışında dolaşan bir yetenek belgesi olurdu; kimlik taşıyor.
 *
 * ## Neden [videoCount] `null` olabilir
 *
 * Kaynak sayı vermeyebilir (YouTube bazı listelerde vermiyor). O zaman `null` kalır ve
 * arayüz o kısmı **hiç yazmaz** — "0 video" gibi uydurma bir sayı yazılmaz.
 */
data class ChannelPlaylist(
    /** Liste kimliği (`PL…`, `UU…`). `:app` bunu yalnız geri verir, yorumlamaz. */
    val id: String,
    val name: String,
    /** Kaynak sayı verdiyse liste uzunluğu; `null` = bilinmiyor. */
    val videoCount: Int?,
)

/**
 * Bir kanalın **Hakkında** sekmesinin künyesi — yalnız metaveri.
 *
 * Bu tür içerik **taşımaz**: video kimliği, video adresi, akış yok. Kanal allowlist'te
 * olduğu için (kapı aksi hâlde `null` döner) açıklama metni bir sızıntı yüzeyi değil;
 * bağlantılar da tıklanabilir değil (çocuk uygulamasından çıkış yolu yok, ADR-0001).
 */
data class ChannelDetails(
    val channelId: ChannelId,
    val name: String,
    /** Kanal açıklaması; kaynak vermezse `null` (boş dizeyle aynı şey değil: hiç yazılmaz). */
    val description: String?,
)

/**
 * Kapının liste süzgecinin **makbuzu**: kaç öğe geldi, kaçı kaldı.
 *
 * Var olma sebebi tamamen kanıt: ADR-0007'nin "allowlist dışı kanalın videosu listede
 * görünmez" iddiası ancak *süzgecin gerçekten çalıştığı* gösterilerek doğrulanır. Sayılar
 * karar değiştirmez — süzgeç zaten uygulanmıştır; buradaki kayıt yan etkidir.
 */
data class PlaylistFilterReceipt(
    val playlistId: String,
    /** Kaynaktan gelen öğe sayısı (süzgeç öncesi). */
    val total: Int,
    /** Allowlist'te kalan öğe sayısı — arayüze çıkan sayı. */
    val kept: Int,
) {
    /** En az bir öğe süzüldü mü? Cihaz kanıtı bu satıra bakıyor. */
    val filtered: Boolean get() = kept < total
}

/**
 * Süzgeç makbuzlarını toplayan taraf (`:app` günlüğü, denetim köprüsü).
 *
 * `:gate` Android'siz kalsın diye yalnız bir arayüz: yazan taraf uygulamada. Kaydın
 * kendisi **karar değil** — [GatedContentSource] yazıcı patlarsa da süzmeye devam eder
 * (`DenialRecorder` ile aynı disiplin).
 */
fun interface PlaylistFilterSink {
    fun record(receipt: PlaylistFilterReceipt)

    companion object {
        /** Kayıt tutmayan taraf: testler ve ömrü boyunca sessiz yollar. */
        val NONE: PlaylistFilterSink = PlaylistFilterSink { }
    }
}
