# 49: İçe aktarma **ölü doğdu** — çözümleme kapıdan geçiyor, kapı yeni kanalı reddediyor

**What to build:** Kanal içe aktarma gerçekten çalışsın.

**Status:** ready-for-agent · **KRİTİK** (özellik hiç çalışmıyor)

## Cihazda ölçülen (2026-12-14, cihaz turu)

Anahtar kelime listesine `channel/UCkisa` yazıp **İçe aktar**'a basıldı:

```
ekranda: "kanal izinli değil"        (DenyReason.CHANNEL_NOT_ALLOWED, DenyTexts.kt:50)
```

## Kök neden

```kotlin
// AppContainer.kt:1627
fun importChannels(text: String) = ChannelImport.run(text, existing = store.allowlistIds()) { line ->
    content.resolveChannel(line)      // ← content = GatedContentSource
}
```

`resolveChannel` **içerik kapısı**ndan geçiyor ve kapı, allowlist'te **olmayan** kanalı doğru şekilde
reddediyor. Ama içe aktarmanın işi tam da *henüz allowlist'te olmayan* kanalı çözmek. Yani:

- Yeni kanal → **her zaman** reddedilir → hiçbir zaman eklenemez
- Zaten listede olan kanal → "zaten vardı" diye atlanır

Sonuç: özellik **hiçbir girdiyle çalışmıyor**. Birim testleri bunu göremedi çünkü
`ChannelImport.run` **sahte çözücüyle** test edildi; gerçek kapıyla kimse koşturmadı.

## Karar: allowlist yönetimi kendi kapısına sahip olmalı — ama **içerik** kapısı değil

Kapı (ADR-0001) *içerik* için fail-closed olmalı; **kanal kimliği çözümleme** içerik değil, künye
sorgusudur. Bu yüzden ayrı, dar ve açıkça adlandırılmış bir yüzey:

```kotlin
// :gate
data class ChannelLookup(val id: ChannelId, val name: String)
interface ChannelDirectory {                       // ContentSource'dan AYRI arayüz
    fun lookupChannel(input: String): ChannelLookup?     // URL / @handle / ad / UC kimliği
}
```

Kurallar:
- `ChannelDirectory` **yalnız künye** döndürür: kimlik + ad. Video, akış, süre, indirme yok.
- Yalnız **ebeveyn modu**nda çağrılır (`ParentSession.unlocked`); çocuk yolundan erişilemez.
- `GatedContentSource` **değişmez**: içerik hâlâ kanal allowlist'ine göre süzülür. Yeni arayüz
  kapıyı *atlamaz*, çünkü kapının koruduğu şey içerik.
- `UC…` doğrulaması yine iki katmanlı (`UC` + 22 karakter).

## Kabul

- [ ] Cihazda: allowlist'te olmayan gerçek bir kanal URL'si içe aktarılınca **ekleniyor**
- [ ] Aynı liste ikinci kez → "0 eklendi, N zaten vardı"
- [ ] Uydurma satır → "K çözülemedi" ve satır **listede görünüyor**
- [ ] Test: `capidan gecmeyen cozumleme icerik dondurmez` (ChannelDirectory'nin döndürdüğü tip
      video/akış alanı **taşımıyor** — tip düzeyinde)
- [ ] Test: `ice aktarma cocuk modunda cagrilamaz`
- [ ] Test: `gercek kapi ile ice aktarma calisir` — sahte çözücü YOK, `GatedContentSource` + gerçek
      `ChannelDirectory`; bu testin varlığı 49'un tekrarını engeller
