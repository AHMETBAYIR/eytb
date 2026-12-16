package dev.eytb.playback

/**
 * Oynatma HTTP varsayılanları — tek kaynak, JVM'de test edilir.
 *
 * `Accept-Encoding: identity`: ölçüm (2026-12-16, `docs/research/hls-throttling.md`) HLS
 * parçalarında googlevideo'nun gzip ile ek bir sıkıştırma yapmadığını ve hızın aynı
 * kaldığını gösterdi; yine de başlığı açıkça göndermek deterministik: HTTP yığını/vekil
 * `gzip`i kendiliğinden ekleyip parçayı sıkıştırılmış göstermesin (Media3 `DefaultHttpDataSource`
 * gövdeyi sıkıştırılmış haliyle okur, HLS/MP4 ayrıştırıcısı bozulur). Daha önce başlık
 * yazılmıyordu; `DefaultHttpDataSource` varsayılanı zaten `identity` olabilir, bu satır onu
 * kayda geçirir.
 */
internal object PlaybackHttpDefaults {

    const val ACCEPT_ENCODING_IDENTITY: String = "identity"

    /** `DefaultHttpDataSource.Factory.setDefaultRequestProperties`'e verilen harita. */
    val DEFAULT_REQUEST_PROPERTIES: Map<String, String> =
        mapOf("Accept-Encoding" to ACCEPT_ENCODING_IDENTITY)
}
