// Ticket 49 — içe aktarmanın **ikinci yüzeyi**.
//
// Bir kanal listesini allowlist'e eklemek, o kanalın içeriğini izlemek değildir. Ama
// allowlist'e eklenmemiş bir kanalı çözmek [ContentSource]'tan istendiğinde kapı haklı
// olarak "kanal izinli değil" diyordu: `importChannels` kapılı kaynaktan çözüyordu, yani
// içe aktarma kendi kendini kilitliyordu (cihaz bulgusu: `channel/UCkisa` → "kanal izinli
// değil"). Çözüm kapıyı gevşetmek değil (ADR-0001): **künye** ile **içerik** ayrı yüzey.
package dev.eytb.gate

import dev.eytb.policy.ChannelId

/**
 * Bir kanalın **künyesi**: kimlik + ad. Başka hiçbir şey.
 *
 * Bu türün dar olması sözleşmenin kendisidir ([ChannelDirectoryTest] alan listesini
 * yansımayla doğrular): video, akış, süre, indirme bağlantısı yok. Yani bu yüzeyden
 * *içerik* çıkamaz — çıkamayacağı için de kapıyı atlamak mümkün değil. İçerik hâlâ tek
 * yoldan, [GatedContentSource]`'tan geçer; o sınıf bu dosya için **değişmedi**.
 */
data class ChannelLookup(
    val id: ChannelId,
    val name: String,
)

/**
 * **Kanal dizini** — allowlist yönetiminin ihtiyaç duyduğu tek soru:
 * "bu satır hangi kanal, adı ne?".
 *
 * Bilinçli olarak [ContentSource]'un **alt arayüzü değil**, ayrı bir arayüz: kalıtım
 * olsaydı `streams()` de bu nesnenin üstünde olurdu ve "yalnız künye" sözü tip düzeyinde
 * tutulamazdı. Ebeveyn modu dışında çağrılamaz ([ParentModeChannelDirectory]).
 */
fun interface ChannelDirectory {
    /** `URL | @handle | UC…` — çözülemezse `null` (uydurma kimlik yok). */
    fun lookupChannel(input: String): ChannelLookup?
}

/**
 * **Ebeveyn modu kilidi** — dizinin tek kapısı.
 *
 * Kilit açık değilse [lookupChannel] `null` döner ve **delege hiç çağrılmaz**: çocuk
 * yolundan gelen bir çağrı ağa bile çıkmaz. Fail-closed: kilit durumu okunamıyorsa
 * (sağlayıcı istisna fırlatırsa) cevap yine `null`.
 *
 * Bu, içerik kapısının yerine geçmez: kilit açıkken bile dönen şey yalnız bir
 * [ChannelLookup]'tır, video değil.
 */
class ParentModeChannelDirectory(
    private val delegate: ChannelDirectory,
    private val isUnlocked: () -> Boolean,
) : ChannelDirectory {
    override fun lookupChannel(input: String): ChannelLookup? {
        val unlocked = runCatching { isUnlocked() }.getOrDefault(false)
        if (!unlocked) return null
        return delegate.lookupChannel(input)
    }
}
