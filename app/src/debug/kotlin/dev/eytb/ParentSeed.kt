package dev.eytb

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import dev.eytb.policy.VideoId

/**
 * **GEÇİCİ — YALNIZCA DEBUG.**
 *
 * Bu dosya `app/src/debug/` altında yaşadığı için release varyantında **hiç
 * derlenmez**; release'in kendi `ParentSeed`'i boş değerler döndürür. Yani aşağıdaki
 * kanal kimliği ve video kimliği hiçbir release APK'sında bulunmaz.
 *
 * Varlık sebebi: oynatma katmanının cihazda gerçekten çalıştığını **bugün**
 * kanıtlayabilmek. Gerçek PIN + kanal allowlist arayüzü bir sonraki ticket
 * (`ticket-04`/`ticket-09`); bu dosya onun yerine geçmez.
 */
internal object ParentSeed {

    /** jawed — YouTube'un ilk kanalı, 2005'ten beri tek video. */
    private const val JAWED_CHANNEL = "UC4QobU6STFB0P71PMvOGN5A"

    /** "Me at the zoo" — 19 s, müzik hakkı yok, silinmesi pratikte imkânsız. */
    private const val FEATURED_VIDEO = "jNQXAC9IVRw"

    fun channels(): List<ChannelId> = listOf(ChannelId(JAWED_CHANNEL))

    fun allowList(): AllowList = AllowList(setOf(ChannelId(JAWED_CHANNEL)))

    /** 120 dk/gün. */
    fun budget(): Minutes? = Minutes(120)

    /** Program penceresi: her gün 07:00–23:00. */
    fun window(): Window = Window(TimeOfDay(7, 0), TimeOfDay(23, 0))

    fun featuredVideo(): VideoId? = VideoId(FEATURED_VIDEO)
}
