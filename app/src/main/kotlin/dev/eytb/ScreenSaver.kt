/*
 * eytb kendi kodu (ekran rotası + `Saver`). Kopyalanacak upstream bloğu yok: karar bizim
 * mimarimizin sonucu — denetim `lifecycle.md` #5.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.runtime.saveable.Saver
import dev.eytb.lists.PlaylistId
import dev.eytb.ui.flow.ui.screens.channel.ChannelScreenTab

/**
 * **Durak, yapılandırma değişiminde kaybolmaz** (denetim `lifecycle.md` #5).
 *
 * Canlıda görülen hata: `configChanges`'te listelenmeyen bir değişim (yazı boyutu, yoğunluk,
 * dil, düzen yönü) etkinliği yeniden kurunca rota `remember`'dan siliniyordu; rota `İzle`
 * sekmesine dönüyor, `Screen.Player` kompozisyondan çıkarken de oynatma **duruyordu**
 * (`EytbPlayerScreen` `onDispose` → `stopAndRelease`). İki savunma birden: manifestte
 * `configChanges` genişletildi (yeniden kurulum çoğu değişimde hiç olmaz) ve rota artık
 * `rememberSaveable` ile saklanıyor (yeniden kurulum yine olursa — süreç ölümü dahil — durak
 * aynı yere döner).
 *
 * ## Biçim
 *
 * Tek bir **dize**: alanlar `\n` ile ayrılır, alanların içindeki `\` ve `\n` kaçırılır
 * ([esc]). İç içe durak (`Player.back`) kendi kaçırılmış rotası olarak taşınır. `Bundle`'a
 * yalnızca `String` gidiyor: yeni alan eklendiğinde `Parcelable`/`Serializable` uyumu
 * düşünmek gerekmiyor, ve çözülemeyen bir rota [screenFromRoute]'tan `null` döner (çökme
 * değil, `İzle` sekmesi).
 */
private const val FIELD = "\n"

private const val BACKSLASH = '\\'

internal val ScreenSaver: Saver<Screen, String> =
    Saver(save = { screenRoute(it) }, restore = { screenFromRoute(it) })

internal fun screenRoute(screen: Screen): String {
    val fields = ArrayList<String>()
    fun put(current: Screen) {
        when (current) {
            is Screen.Tab -> {
                fields += "tab"
                fields += current.tab.name
            }

            is Screen.ChannelVideos -> {
                fields += "channelVideos"
                fields += esc(current.channelId)
                fields += esc(current.channelName)
                fields += current.tab.name
            }

            is Screen.ChannelPlaylist -> {
                fields += "channelPlaylist"
                fields += esc(current.channelId)
                fields += esc(current.channelName)
                fields += esc(current.playlistId)
                fields += esc(current.playlistName)
                fields += current.expectedCount?.toString().orEmpty()
            }

            is Screen.Player -> {
                fields += "player"
                fields += esc(current.videoId)
                fields += esc(current.title)
                fields += esc(screenRoute(current.back))
                val queue = current.queue
                // Kuyruk **yalnız kimlik** taşır; adres yok (ADR-0001). Saklanan da bu.
                fields += queue?.ids?.size?.toString().orEmpty()
                if (queue != null) {
                    fields += queue.startIndex.toString()
                    queue.ids.forEach { fields += esc(it) }
                }
            }

            is Screen.PlaylistDetail -> {
                fields += "playlistDetail"
                fields += esc(current.playlistId.value)
                fields += esc(current.title)
            }

            Screen.Profiles -> fields += "profiles"
            Screen.Search -> fields += "search"
            Screen.Downloads -> fields += "downloads"
            Screen.Gate -> fields += "gate"
            Screen.Parent -> fields += "parent"
            // Yeniden açılan tanıtım da bir duraklı: döndürmede PIN kurulumuna değil,
            // açıldığı yere dönmeli (ticket 53).
            Screen.Intro -> fields += "intro"
        }
    }
    put(screen)
    return fields.joinToString(FIELD)
}

/** Çözülemeyen rota `null`: çağıran `İzle` sekmesine düşer, uygulama çökmez. */
internal fun screenFromRoute(route: String): Screen? {
    if (route.isEmpty()) return null
    val cursor = Cursor(route.split(FIELD))
    return runCatching {
        val screen = read(cursor)
        // Artan alan varsa rota tanınmıyor: yarısı çözülmüş bir durak, hiç durak olmamasından
        // daha kötü (kullanıcıyı var olmayan bir sayfaya bırakır).
        screen.takeIf { cursor.atEnd() }
    }.getOrNull()
}

private class Cursor(private val fields: List<String>) {
    private var index = 0

    fun next(): String = fields[index++]

    fun nextInt(): Int = next().toInt()

    fun atEnd(): Boolean = index == fields.size
}

private fun read(cursor: Cursor): Screen =
    when (val type = cursor.next()) {
        "tab" -> Screen.Tab(EytbTab.valueOf(cursor.next()))

        "channelVideos" ->
            Screen.ChannelVideos(
                channelId = unesc(cursor.next()),
                channelName = unesc(cursor.next()),
                tab = ChannelScreenTab.valueOf(cursor.next()),
            )

        "channelPlaylist" ->
            Screen.ChannelPlaylist(
                channelId = unesc(cursor.next()),
                channelName = unesc(cursor.next()),
                playlistId = unesc(cursor.next()),
                playlistName = unesc(cursor.next()),
                expectedCount = cursor.next().takeIf { it.isNotEmpty() }?.toInt(),
            )

        "player" -> {
            val videoId = unesc(cursor.next())
            val title = unesc(cursor.next())
            val back = read(Cursor(unesc(cursor.next()).split(FIELD)))
            val ids = cursor.next()
            val queue =
                if (ids.isEmpty()) {
                    null
                } else {
                    val startIndex = cursor.nextInt()
                    val list = (0 until ids.toInt()).map { unesc(cursor.next()) }
                    PlaylistQueue(list, startIndex)
                }
            Screen.Player(videoId = videoId, title = title, back = back, queue = queue)
        }

        "playlistDetail" ->
            Screen.PlaylistDetail(
                playlistId = PlaylistId(unesc(cursor.next())),
                title = unesc(cursor.next()),
            )

        "profiles" -> Screen.Profiles
        "search" -> Screen.Search
        "downloads" -> Screen.Downloads
        "gate" -> Screen.Gate
        "parent" -> Screen.Parent
        "intro" -> Screen.Intro
        else -> error("bilinmeyen durak: $type")
    }

/** Alan sınırı (`\n`) ve kaçış karakteri (`\`) dışındaki her şey olduğu gibi kalır. */
private fun esc(value: String): String =
    buildString(value.length) {
        value.forEach { c ->
            when (c) {
                BACKSLASH -> append(BACKSLASH).append(BACKSLASH)
                '\n' -> append(BACKSLASH).append('n')
                else -> append(c)
            }
        }
    }

private fun unesc(value: String): String =
    buildString(value.length) {
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == BACKSLASH && i + 1 < value.length) {
                append(if (value[i + 1] == 'n') '\n' else value[i + 1])
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }
