/*
 * Kaynak: Flow (GPL-3.0), ui/screens/player/dialogs/PlayerSettingsSheetHost.kt:99-113
 * (`onAudioTrackSelected` → `EnhancedPlayerManager.switchAudioTrack(index)`) ve
 * `ui/components/videoplayer/settings/PlayerSettingsPages.kt` (ses sayfası).
 * eytb'ye uyarlanmıştır: seçim **indeksle değil kimlikle** yürür, çünkü bizim oynatıcıda
 * kaynak (ve dolayısıyla `Tracks.Group` nesneleri) yeniden hazırlamada yenileniyor.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

/**
 * Ses parçası seçiminin **karar kuralı** — saf hesap, Android'siz test edilir.
 *
 * ## Neden indeks yetmiyor (cihazdaki ders: altyazı, ticket 34)
 *
 * Ayarlar sayfası bir **indeks** veriyor (`PlayerSettingsState.currentAudioTrack`).
 * `TrackSelectionOverride` ise bir `TrackGroup` **nesnesi** taşıyor ve o nesneler her
 * yeniden hazırlamada (kalite değişimi, kuyrukta sıradaki video) yeniden üretiliyor. Bayat
 * grupla yazılan override iki zarar veriyor: (1) seçim **sessizce** hiçbir şey yapmaz —
 * ekran "Türkçe seçili" der, ses başka dilde kalır; (2) tutarsız durum çökme üretir.
 *
 * Bu yüzden seçim **kimlik** olarak taşınıyor: grup kimliği + parça sayısı + parçaların dil
 * listesi. Menü satırı bu kimliği `Tracks` anlık görüntüsünden üretiyor, uygulama anında ise
 * kimlik **canlı** `player.currentTracks`'ten yeniden hesaplanıp karşılaştırılıyor. Eşleşme
 * yoksa [Decision.Clear]: bayat referans yazılmaz, önceki override temizlenir.
 *
 * ## Dil tercihi neden ayrıca yazılıyor
 *
 * Override yalnız **bu** hazırlama için geçerli. `setPreferredAudioLanguage` ise
 * `TrackSelectionParameters`'ta kalıcı: kalite değişiminden sonra seçim dil olarak yaşıyor
 * (LibreTube `AbstractPlayerService.kt:188-200` ile aynı desen, altyazıda da kullanılıyor).
 */
internal object PlayerAudioChoice {

    /**
     * Oynatıcının **o an** bildirdiği tek ses grubu — grup nesnesi değil, künyesi.
     *
     * `languages` parça sırasıyla aynı uzunlukta olmalı (`Tracks.Group.length`).
     */
    data class LiveAudioGroup(
        val groupId: String,
        val languages: List<String?>,
        val trackCount: Int = languages.size,
    ) {
        val identity: String get() = identityOf(groupId, languages, trackCount)
    }

    sealed interface Decision {
        /**
         * Seçim uygulanabilir: [groupId] **canlı** gruptur (bayat referans değil),
         * [trackIndex] o grubun içinde ve [language] yeniden hazırlamaya dayanıklı tercih.
         */
        data class Apply(
            val groupId: String,
            val trackIndex: Int,
            val language: String?,
        ) : Decision

        /** Parça oynatıcıda yok (grup bayat / video değişti): override **temizlenir**. */
        data object Clear : Decision
    }

    /**
     * Grup kimliği. Üç alan birlikte: `TrackGroup.id` tek başına boş ya da tekrar eden
     * olabilir (MPD üreticimiz tek `Representation` yazıyor), parça sayısı ve dil listesi
     * ayrımı gerçek kılıyor. İki taraf da (menü anlık görüntüsü, canlı `currentTracks`)
     * bu **aynı** fonksiyonu çağırıyor — iki ayrı kural iki ayrı kimlik demek olurdu.
     */
    fun identityOf(groupId: String, languages: List<String?>, trackCount: Int): String =
        listOf(groupId, trackCount.toString(), languages.joinToString("|") { it.orEmpty() })
            .joinToString("#")

    /**
     * @param live oynatıcının şu anki ses grupları
     * @param wantedIdentity menü satırının künyesi; `null` = parça kimliği yok
     * @param trackIndex o grup içindeki parça indeksi
     */
    fun decide(
        live: List<LiveAudioGroup>,
        wantedIdentity: String?,
        trackIndex: Int,
    ): Decision {
        if (wantedIdentity == null) return Decision.Clear
        val group = live.firstOrNull { it.identity == wantedIdentity } ?: return Decision.Clear
        if (trackIndex !in 0 until group.trackCount) return Decision.Clear
        return Decision.Apply(
            groupId = group.groupId,
            trackIndex = trackIndex,
            language = group.languages.getOrNull(trackIndex),
        )
    }
}
