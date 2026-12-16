/*
 * eytb — GPL-3.0. Oynatıcı ayarlarındaki **"Dublaj"** sayfasının etiketleri (2026-12-16).
 *
 * Ses izleri Media3 `Tracks`'ten gelir: `Format.language` (DASH `lang`, BCP-47) ve
 * `Format.roleFlags` (DASH `Role`: `main` = özgün, `dub` = dublaj, `description` =
 * betimleme). Bu dosya onlardan kullanıcıya görünen Türkçe satırları üretir; adres/kimlik
 * taşımaz. Saf: Android'siz test edilir (`AudioTrackLabelsTest`).
 */

package dev.eytb.ui.flow.ui.components.videoplayer.settings

import androidx.media3.common.C
import androidx.media3.common.Format
import java.util.Locale

/** Uygulamanın dili Türkçe: dil adları cihaz dilinden bağımsız Türkçe yazılır. */
private val DISPLAY_LOCALE: Locale = Locale.forLanguageTag("tr")

/**
 * Bir ses izini ayarlar satırına çevirir.
 *
 * - `label` = Türkçe dil adı ("tr" → "Türkçe"); dil bilinmiyorsa `Format.label`, o da yoksa
 *   "Ses Parçası N".
 * - `kindLabel` = tür: "Dublaj" / "Orijinal" / "Betimleme" / "Alternatif"; `Role` yoksa `null`.
 * - `language` = BCP-47 kodu ("tr"); bilinmiyorsa boş.
 */
internal fun audioTrackOptionOf(format: Format, index: Int): AudioTrackOption =
    audioTrackOption(
        language = format.language,
        roleFlags = format.roleFlags,
        formatLabel = format.label,
        index = index,
    )

/**
 * [audioTrackOptionOf]'nin saf çekirdeği — Media3 `Format` kurmadan (JVM'de `android.text`
 * stub'larına takılmadan) test edilebilsin diye alanlar ayrı alınır (`AudioTrackLabelsTest`).
 */
internal fun audioTrackOption(
    language: String?,
    roleFlags: Int,
    formatLabel: String?,
    index: Int,
): AudioTrackOption {
    val tag = language?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", ignoreCase = true) }
    val kindLabel =
        when {
            (roleFlags and C.ROLE_FLAG_DUB) != 0 -> "Dublaj"
            (roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0 -> "Betimleme"
            (roleFlags and C.ROLE_FLAG_MAIN) != 0 -> "Orijinal"
            (roleFlags and C.ROLE_FLAG_ALTERNATE) != 0 -> "Alternatif"
            else -> null
        }
    val label =
        tag?.let(::languageDisplayName)
            ?: formatLabel?.takeIf { it.isNotBlank() }
            ?: "Ses Parçası ${index + 1}"
    return AudioTrackOption(label = label, language = tag.orEmpty(), kindLabel = kindLabel)
}

/** BCP-47 dil kodu → Türkçe dil adı ("tr" → "Türkçe", "en" → "İngilizce"); bilinmiyorsa `null`. */
internal fun languageDisplayName(tag: String): String? {
    val locale = Locale.forLanguageTag(tag)
    val name = locale.getDisplayLanguage(DISPLAY_LOCALE)
    // Bilinmeyen kodda Java kodu geri döndürür ("xx-YY" → "xx"): dil adı sayılmaz.
    if (name.isBlank() || name.equals(locale.language, ignoreCase = true)) return null
    if (name.equals(tag, ignoreCase = true)) return null
    // Betik alt etiketi ayrımı ("zh-Hans" → "Basitleştirilmiş") yalnız varsa eklenir.
    val script = locale.getDisplayScript(DISPLAY_LOCALE)
    return if (script.isNotBlank()) "$name ($script)" else name
}
