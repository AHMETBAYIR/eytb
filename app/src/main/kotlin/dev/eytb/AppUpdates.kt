/*
 * eytb — GPL-3.0. Ticket 81: "Güncellemeleri denetle" düğmesi (ebeveyn ekranı).
 *
 * Uygulamada güncelleme ağ kodu **yoktur** (ADR-0014; ticket 11 ile tutarlı): düğme
 * yalnız harici tarayıcıda GitHub Releases sayfasını açar. İndirme, kurulum istemi,
 * arka plan denetimi, zamanlanmış istek yoktur; adres tek sabittir.
 */

package dev.eytb

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri

/** "Güncellemeleri denetle" düğmesinin açtığı tek adres — https, sonda eğik çizgi yok. */
internal const val RELEASES_URL = "https://github.com/AHMETBAYIR/eytb/releases"

/** Düğmenin ekrandaki birebir etiketi (ticket 81 kabulü). */
internal const val UPDATE_CHECK_LABEL = "Güncellemeleri denetle"

internal const val UPDATE_SECTION_TITLE = "Güncellemeler"

internal const val UPDATE_DESCRIPTION =
    "Yeni sürümler GitHub Releases sayfasında yayınlanır. Düğme sayfayı tarayıcıda açar; " +
        "uygulama kendiliğinden güncelleme denetlemez ve bir şey indirmez."

internal const val UPDATE_OPEN_FAILED =
    "Tarayıcı açılamadı; adresi tarayıcıda açabilirsin: $RELEASES_URL"

/**
 * Niyet tarifi — Android tipleri olmadan test edilebilen saf hedef. Eylem
 * `Intent.ACTION_VIEW` ile aynıdır; adres tek sabitten gelir.
 */
internal data class LinkTarget(val action: String, val url: String)

internal fun releaseLinkTarget(): LinkTarget =
    LinkTarget(action = "android.intent.action.VIEW", url = RELEASES_URL)

/**
 * Releases sayfasını harici tarayıcıda açar. Çökme yok: tarayıcı yoksa `false` döner,
 * ekran da bunu tek satır geri bildirimle söyler. Ağ isteği uygulamadan çıkmaz.
 */
internal object AppUpdates {
    fun openReleases(context: Context): Boolean =
        runCatching {
            val target = releaseLinkTarget()
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target.url))
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
}
