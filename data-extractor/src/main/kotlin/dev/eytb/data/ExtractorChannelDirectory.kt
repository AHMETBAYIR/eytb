// Ticket 49 — kanal dizininin extractor tarafı.
//
// Çözmeleme mantığı **yeniden yazılmadı**: `NewPipeContentSource.resolveChannel` zaten
// `UC…` + normalize etme + `/c/`, `/user/` yarım çözüm süzgecini taşıyor. Burada yalnız
// o sonucun **daraltılması** var: `ChannelSummary` (avatar taşıyor) yerine
// `ChannelLookup` (kimlik + ad). İkinci bir çözücü yazmak iki kural demek olurdu.
package dev.eytb.data

import dev.eytb.gate.ChannelDirectory
import dev.eytb.gate.ChannelLookup

/**
 * [ChannelDirectory]'nin extractor implementasyonu — **metadata dışında bir şey döndürmez**.
 *
 * `resolveChannel`'ın `null` sözleşmesi korunur (çözülemeyen `/c/` veya `/user/` yolu,
 * `UC…` olmayan kimlik): `null` yukarıda [dev.eytb.gate.ChannelImport] tarafından
 * "çözülemedi" sayılır ve allowlist'e hiçbir şey yazılmaz.
 */
class ExtractorChannelDirectory(private val source: NewPipeContentSource) : ChannelDirectory {
    override fun lookupChannel(input: String): ChannelLookup? =
        // Editör kapanması (ticket 49): avatar seçilmiyor — tip zaten taşımıyor.
        source.resolveChannel(input)?.let { ChannelLookup(id = it.channelId, name = it.name) }
}
