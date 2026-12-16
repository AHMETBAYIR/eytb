/*
 * Kaynak: eytb (yeni dosya). Flow'un kopyalanan bileşenleri `androidx.compose.material.icons.*`
 * bekliyor; bu projede ikon bağımlılığı **yok** (bkz. `PlayerTransportControls.kt` başlığı).
 * Bu yüzden gerekli on glif burada `ImageVector` olarak tanımlanıyor.
 *
 * Yol verisi Material Icons'tan (Apache-2.0) alınmıştır; Apache-2.0 → GPL-3.0-uyumlu.
 * Ayrıntı: docs/ATTRIBUTION.md
 * eytb GPL-3.0.
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun glyph(
    name: String,
    path: String,
): ImageVector =
    ImageVector.Builder(
        name = "FlowGlyph.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes(path),
        fill = SolidColor(Color.Black),
    ).build()

/**
 * Kopyalanan Flow bileşenlerinin `ImageVector` yuvası. Adlar Flow'un kullandığı adlarla aynıdır,
 * böylece kopya kodda tek değişen şey `Icons.Filled.X` → `FlowGlyphs.X` olur.
 */
object FlowGlyphs {
    val Check: ImageVector by lazy { glyph("Check", "M9,16.17 L4.83,12 l-1.42,1.41 L9,19 L21,7 l-1.41,-1.41 z") }

    val ChevronRight: ImageVector by lazy { glyph("ChevronRight", "M10,6 L8.59,7.41 L13.17,12 l-4.58,4.59 L10,18 l6,-6 z") }

    val Close: ImageVector by lazy {
        glyph(
            "Close",
            "M19,6.41 L17.59,5 L12,10.59 L6.41,5 L5,6.41 L10.59,12 L5,17.59 L6.41,19 " +
                "L12,13.41 L17.59,19 L19,17.59 L13.41,12 z",
        )
    }

    val ArrowBack: ImageVector by lazy {
        glyph("ArrowBack", "M20,11 H7.83 l5.59,-5.59 L12,4 l-8,8 l8,8 l1.41,-1.41 L7.83,13 H20 z")
    }

    val KeyboardArrowDown: ImageVector by lazy {
        glyph("KeyboardArrowDown", "M7.41,8.59 L12,13.17 l4.59,-4.58 L18,10 l-6,6 l-6,-6 z")
    }

    /**
     * Büyüteç — arama alanı (ticket 26). Yol verisi Material `Search` glifi.
     *
     * Flow'un kopyalanan arama alanı `Icons.Rounded.Search` bekliyordu; bu projede ikon
     * bağımlılığı olmadığı için glif burada tanımlı (dosya başlığındaki gerekçe).
     */
    val Search: ImageVector by lazy {
        glyph(
            "Search",
            "M15.5,14 h-0.79 l-0.28,-0.27 C15.41,12.59 16,11.11 16,9.5 C16,5.91 13.09,3 9.5,3 " +
                "C5.91,3 3,5.91 3,9.5 C3,13.09 5.91,16 9.5,16 c1.61,0 3.09,-0.59 4.23,-1.57 " +
                "l0.27,0.28 v0.79 l5,4.99 L20.49,19 l-4.99,-5 z M9.5,14 C7.01,14 5,11.99 5,9.5 " +
                "C5,7.01 7.01,5 9.5,5 C11.99,5 14,7.01 14,9.5 C14,11.99 11.99,14 9.5,14 z",
        )
    }

    val Settings: ImageVector by lazy {
        glyph(
            "Settings",
            "M19.14,12.94 c0.04,-0.3 0.06,-0.61 0.06,-0.94 c0,-0.32 -0.02,-0.64 -0.07,-0.94 " +
                "l2.03,-1.58 c0.18,-0.14 0.23,-0.41 0.12,-0.61 l-1.92,-3.32 c-0.12,-0.22 " +
                "-0.37,-0.29 -0.59,-0.22 l-2.39,0.96 c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94 " +
                "L14.4,2.81 c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41 h-3.84 c-0.24,0 -0.43,0.17 " +
                "-0.47,0.41 L9.25,5.35 C8.66,5.59 8.12,5.92 7.63,6.29 L5.24,5.33 c-0.22,-0.08 " +
                "-0.47,0 -0.59,0.22 L2.74,8.87 C2.62,9.08 2.66,9.34 2.86,9.48 l2.03,1.58 " +
                "C4.84,11.36 4.8,11.69 4.8,12 s0.02,0.64 0.07,0.94 l-2.03,1.58 c-0.18,0.14 " +
                "-0.23,0.41 -0.12,0.61 l1.92,3.32 c0.12,0.22 0.37,0.29 0.59,0.22 l2.39,-0.96 " +
                "c0.5,0.38 1.03,0.7 1.62,0.94 l0.36,2.54 c0.05,0.24 0.24,0.41 0.48,0.41 h3.84 " +
                "c0.24,0 0.44,-0.17 0.47,-0.41 l0.36,-2.54 c0.59,-0.24 1.13,-0.56 1.62,-0.94 " +
                "l2.39,0.96 c0.22,0.08 0.47,0 0.59,-0.22 l1.92,-3.32 c0.12,-0.22 0.07,-0.47 " +
                "-0.12,-0.61 L19.14,12.94 z M12,15.6 c-1.98,0 -3.6,-1.62 -3.6,-3.6 s1.62,-3.6 " +
                "3.6,-3.6 s3.6,1.62 3.6,3.6 S13.98,15.6 12,15.6 z",
        )
    }


    val Brightness: ImageVector by lazy {
        glyph(
            "Brightness",
            "M12,7 c-2.76,0 -5,2.24 -5,5 s2.24,5 5,5 s5,-2.24 5,-5 S14.76,7 12,7 z " +
                "M2,13 h2 v-2 H2 v2 z M20,13 h2 v-2 h-2 v2 z M11,2 v2 h2 V2 h-2 z M11,20 v2 h2 v-2 h-2 z " +
                "M5.99,4.58 L4.58,5.99 l1.41,1.41 l1.41,-1.41 L5.99,4.58 z " +
                "M18.01,19.42 l-1.41,-1.41 l-1.41,1.41 l1.41,1.41 L18.01,19.42 z " +
                "M5.99,19.42 l1.41,-1.41 l-1.41,-1.41 l-1.41,1.41 L5.99,19.42 z " +
                "M18.01,4.58 l-1.41,1.41 l1.41,1.41 l1.41,-1.41 L18.01,4.58 z",
        )
    }

    val VolumeUp: ImageVector by lazy {
        glyph(
            "VolumeUp",
            "M3,9 v6 h4 l5,5 V4 L7,9 H3 z M16.5,12 c0,-1.77 -1.02,-3.29 -2.5,-4.03 v8.05 " +
                "c1.48,-0.73 2.5,-2.25 2.5,-4.02 z M14,3.23 v2.06 c2.89,0.86 5,3.54 5,6.71 " +
                "s-2.11,5.85 -5,6.71 v2.06 c4.01,-0.91 7,-4.49 7,-8.77 s-2.99,-7.86 -7,-8.77 z",
        )
    }

    val VolumeMute: ImageVector by lazy {
        glyph(
            "VolumeMute",
            "M7,9 v6 h4 l5,5 V4 L11,9 H7 z",
        )
    }

    val ClosedCaption: ImageVector by lazy {
        glyph(
            "ClosedCaption",
            "M19,4 H5 C3.89,4 3,4.9 3,6 v12 c0,1.1 0.89,2 2,2 h14 c1.1,0 2,-0.9 2,-2 V6 " +
                "c0,-1.1 -0.9,-2 -2,-2 z M11,11 H9.5 v-0.5 h-2 v3 h2 V13 H11 v1 c0,0.55 -0.45,1 " +
                "-1,1 H7 c-0.55,0 -1,-0.45 -1,-1 v-4 c0,-0.55 0.45,-1 1,-1 h3 c0.55,0 1,0.45 1,1 " +
                "v1 z M18,11 h-1.5 v-0.5 h-2 v3 h2 V13 H18 v1 c0,0.55 -0.45,1 -1,1 h-3 " +
                "c-0.55,0 -1,-0.45 -1,-1 v-4 c0,-0.55 0.45,-1 1,-1 h3 c0.55,0 1,0.45 1,1 v1 z",
        )
    }

    val OpenInFull: ImageVector by lazy {
        glyph(
            "OpenInFull",
            "M21,11 V3 h-8 l3.29,3.29 L10,12.59 L11.41,14 l6.3,-6.29 L21,11 z " +
                "M3,13 v8 h8 l-3.29,-3.29 L14,11.41 L12.59,10 l-6.3,6.29 L3,13 z",
        )
    }

    val CloseFullscreen: ImageVector by lazy {
        glyph(
            "CloseFullscreen",
            "M3,19.59 L4.41,21 L11,14.41 V19 h2 v-8 h-8 v2 h4.59 L3,19.59 z " +
                "M21,4.41 L19.59,3 L13,9.59 V5 h-2 v8 h8 v-2 h-4.59 L21,4.41 z",
        )
    }

    // --- ticket 21 (Listeler): sıralama okları + "listeye ekle" ---

    val ArrowUp: ImageVector by lazy {
        glyph("ArrowUp", "M4,12 l1.41,1.41 L11,7.83 V20 h2 V7.83 l5.58,5.59 L20,12 l-8,-8 l-8,8 z")
    }

    val ArrowDown: ImageVector by lazy {
        glyph("ArrowDown", "M20,12 l-1.41,-1.41 L13,16.17 V4 h-2 v12.17 l-5.58,-5.59 L4,12 l8,8 l8,-8 z")
    }

    /**
     * "Listeye ekle" — `playlist_add` (Material Icons, Apache-2.0): üç satır + artı.
     * Sevimli bir ikon değil, üçüncü sekmenin glifiyle aynı aile (üç maddeli liste).
     */
    val PlaylistAdd: ImageVector by lazy {
        glyph(
            "PlaylistAdd",
            "M14,10 H2 v2 h12 v-2 z M14,6 H2 v2 h12 V6 z M18,14 v-4 h-2 v4 h-4 v2 h4 v4 h2 " +
                "v-4 h4 v-2 h-4 z M2,16 h8 v-2 H2 v2 z",
        )
    }

    /**
     * **Kitaplığa kaydet** — boş yer imi (`bookmark_border`, Material Icons, Apache-2.0).
     *
     * Kanal sayfasındaki liste satırının durumu bu ikondan okunuyor (ticket 36): boş =
     * kayıtlı değil, [BookmarkFilled] = kayıtlı. Dokunmak kaydı çevirir.
     */
    val Bookmark: ImageVector by lazy {
        glyph(
            "Bookmark",
            "M17,3 H7 c-1.1,0 -1.99,0.9 -1.99,2 L5,21 l7,-3 l7,3 V5 c0,-1.1 -0.9,-2 -2,-2 z " +
                "M17,18 l-5,-2.18 L7,18 V5 h10 v13 z",
        )
    }

    /** Kayıtlı liste — dolu yer imi (`bookmark`, Material Icons, Apache-2.0). */
    val BookmarkFilled: ImageVector by lazy {
        glyph(
            "BookmarkFilled",
            "M17,3 H7 c-1.1,0 -1.99,0.9 -1.99,2 L5,21 l7,-3 l7,3 V5 c0,-1.1 -0.9,-2 -2,-2 z",
        )
    }

    /**
     * Satır menüsü — `more_vert` (Material Icons, Apache-2.0). Flow'un `⋮` düğmesinin
     * eytb karşılığı: Material Icons bağımlılığı yok, glif burada.
     */

    /** Kalite — Material Icons "hd". */
    val Hd: ImageVector by lazy {
        glyph(
            "Hd",
            "M19,3 H5 C3.9,3 3,3.9 3,5 v14 c0,1.1 0.9,2 2,2 h14 c1.1,0 2,-0.9 2,-2 V5 c0,-1.1 -0.9,-2 -2,-2 z " +
                "M11,15 H9.5 v-2.5 h-2 V15 H6 V9 h1.5 v2.5 h2 V9 H11 v6 z M18,15 h-3.5 V9 H18 v6 z",
        )
    }

    /** Oynatma hızı — Material Icons "speed". */
    val Speed: ImageVector by lazy {
        glyph(
            "Speed",
            "M20.38,8.57 L19.15,10.42 C19.57,11.28 19.81,12.25 19.81,13.28 " +
                "c0,3.49 -2.85,6.34 -6.34,6.34 -3.49,0 -6.34,-2.85 -6.34,-6.34 " +
                "0,-3.49 2.85,-6.34 6.34,-6.34 1.04,0 2.05,0.26 2.94,0.72 " +
                "l1.19,-1.86 C13.68,3.55 11.94,3 10.1,3 4.6,3 0.13,7.47 0.13,12.97 " +
                "0,18.47 4.6,22.94 10.1,22.94 c5.5,0 9.97,-4.47 9.97,-9.97 " +
                "0,-1.63 -0.41,-3.16 -1.12,-4.5 z M12.5,7 L11,12.5 h1.5 L14,7 z",
        )
    }

    /** Videoyu döngüye al — Material Icons "repeat". */
    val Repeat: ImageVector by lazy {
        glyph(
            "Repeat",
            "M7,7 h10 v3 l4,-4 -4,-4 v3 H5 v6 h2 z " +
                "M17,17 H7 v-3 l-4,4 4,4 v-3 h12 v-6 h-2 z",
        )
    }

    val MoreVert: ImageVector by lazy {
        glyph(
            "MoreVert",
            "M12,8 c1.1,0 2,-0.9 2,-2 s-0.9,-2 -2,-2 s-2,0.9 -2,2 s0.9,2 2,2 z " +
                "M12,10 c-1.1,0 -2,0.9 -2,2 s0.9,2 2,2 s2,-0.9 2,-2 s-0.9,-2 -2,-2 z " +
                "M12,16 c-1.1,0 -2,0.9 -2,2 s0.9,2 2,2 s2,-0.9 2,-2 s-0.9,-2 -2,-2 z",
        )
    }

    // --- ticket 31 (uzun basma menüsü + indirme popup'ı) ---

    /*
     * Flow'un kopyalanan menüsü ve indirme popup'ı beş glif bekliyor:
     * `Icons.Outlined.Download`, `Icons.Filled.DownloadDone`, `Icons.Outlined.History`,
     * `Icons.Outlined.ContentCopy`, `Icons.Outlined.Person`. Yol verisi Material Icons
     * (Apache-2.0 → GPL-3.0-uyumlu); dosya başlığındaki lisans zinciri burada da geçerli.
     */

    val Download: ImageVector by lazy {
        glyph("Download", "M19,9 h-4 V3 H9 v6 H5 l7,7 7,-7 z M5,18 v2 h14 v-2 H5 z")
    }

    val DownloadDone: ImageVector by lazy {
        glyph(
            "DownloadDone",
            "M5,18 h14 v2 H5 v-2 z M9.59,13.42 L5.41,9.25 L4,10.66 l5.59,5.59 l11,-11 " +
                "L19.17,3.84 l-9.58,9.58 z",
        )
    }

    val ContentCopy: ImageVector by lazy {
        glyph(
            "ContentCopy",
            "M16,1 H4 C2.9,1 2,1.9 2,3 v14 h2 V3 h12 V1 z M19,5 H8 C6.9,5 6,5.9 6,7 v14 " +
                "c0,1.1 0.9,2 2,2 h11 c1.1,0 2,-0.9 2,-2 V7 c0,-1.1 -0.9,-2 -2,-2 z M19,21 H8 V7 h11 v14 z",
        )
    }

    val Person: ImageVector by lazy {
        glyph(
            "Person",
            "M12,12 c2.21,0 4,-1.79 4,-4 s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4 z " +
                "M12,14 c-2.67,0 -8,1.34 -8,4 v2 h16 v-2 c0,-2.66 -5.33,-4 -8,-4 z",
        )
    }

    /**
     * Menünün "geçmişten kaldır" satırı Flow'da bunu kullanıyordu; o satır **bizde yok**
     * (geçmiş silme yalnız ebeveynin işi), yani bugün çağıranı yok. Ticket 20'nin ebeveyn
     * geçmiş yüzeyi isterse diye duruyor.
     */
    val History: ImageVector by lazy {
        glyph(
            "History",
            "M13,3 c-4.97,0 -9,4.03 -9,9 H1 l3.89,3.89 0.07,0.14 L9,12 H6 c0,-3.87 " +
                "3.13,-7 7,-7 s7,3.13 7,7 -3.13,7 -7,7 c-1.93,0 -3.68,-0.79 -4.94,-2.06 " +
                "l-1.42,1.42 C8.27,19.99 10.51,21 13,21 c4.97,0 9,-4.03 9,-9 s-4.03,-9 -9,-9 z " +
                "M12,8 v5 l4.28,2.54 0.72,-1.21 -3.5,-2.08 V8 H12 z",
        )
    }

    /** "İstatistikler" satırı (2026-12-16) — Material `Info` glifi. */
    val Info: ImageVector by lazy {
        glyph(
            "Info",
            "M12,2 C6.48,2 2,6.48 2,12 s4.48,10 10,10 10,-4.48 10,-10 S17.52,2 12,2 z " +
                "M13,17 h-2 v-6 h2 v6 z M13,9 h-2 L11,7 h2 v2 z",
        )
    }
}
