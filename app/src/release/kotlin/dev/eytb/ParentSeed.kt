package dev.eytb

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import dev.eytb.policy.VideoId

/**
 * Release'te **tohum yok**. Hiçbir kanal allowlist'te değil, günlük bütçe
 * yapılandırılmamış, program penceresi yok.
 *
 * Bu "eksik" değil, doğru varsayılan: `PolicyEngine` fail-closed davranır ve
 * `decideChannel` ilk kontrolde `CHANNEL_NOT_ALLOWED` döner. Yani bu APK'da hiçbir
 * video oynamaz — ta ki ebeveyn allowlist'i (bir sonraki ticket) yapılandırana kadar.
 *
 * `debug` varyantındaki aynı isimli nesneyle **imza aynı** olmak zorunda; `:app`'in
 * main kaynak kümesi hangi varyantla derleniyorsa onu görür.
 */
internal object ParentSeed {

    fun channels(): List<ChannelId> = emptyList()

    fun allowList(): AllowList = AllowList.EMPTY

    fun budget(): Minutes? = null

    fun window(): Window? = null

    fun featuredVideo(): VideoId? = null
}
