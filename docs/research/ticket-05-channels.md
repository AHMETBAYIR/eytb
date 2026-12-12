# Kanal çözme, arama, sayfalama, künye — extractor araştırması (ticket 05)

**Tarih:** 2026-12-12 · **Yöntem:** kod okuma + pin'lenmiş jar üzerinde `javap`; ağ isteği atılmadı, gradle çalıştırılmadı.
**Pin:** `com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` (JitPack), `gradle/libs.versions.toml:13`.
**Okunan clone:** `references/newpipeextractor` = master `f2db882` (2026-12-10, shallow, tek commit).

Yol kısaltmaları:

- `NE/` = `references/newpipeextractor/extractor/src/main/java/org/schabi/newpipe/extractor/`
- **pin jar** = `/data/data/com.termux/files/home/.tmp/eytb-spike/libs/NewPipeExtractor-v0.27.1.jar` (spike'ın kullandığı jar; gradle cache'teki `NewPipeExtractor-v0.27.1.jar` ile aynı sürüm)

## TL;DR

1. **Sürüm farkı küçük ve ölçüldü.** Pin jar ile master derlemesi arasında YouTube paketindeki **114 sınıfın 112'si byte-byte aynı**; yalnızca `YoutubeShortsLockupInfoItemExtractor` ve `YoutubeDashManifestCreatorsUtils` farklı (md5 karşılaştırması, aşağıda §0). Yani bu raporda clone'dan verilen `path:line` alıntıları **pin için de geçerli** — ama her iddia ayrıca pin jar'da `javap` ile doğrulandı.
2. **`ContentSource` değişmeli: `channelUploads(channel, page: Int)` çalıştırılamaz.** Pin'de sayfalama sayfa numarası değil, **opaque InnerTube continuation token'ı** (`Page` nesnesi, token `body` byte'larında). Sayfa N'e ancak 0..N-1 yürünerek ulaşılır; `page=3` demek 3 ekstra istek demek. Cursor tipi şart.
3. **"En yeni N video" ucuz: 1 istek.** `ChannelInfo.getInfo()` kanal sayfasını çeker ve **videos sekmesinin ilk sayfasını da getirir**; `getTabs()` içindeki `VideosTabExtractor.onFetchPage()` no-op'tur, ilk sayfa ek istek istemez (`NE/services/youtube/extractors/YoutubeChannelTabExtractor.java:574`).
4. **Derine inmek doğrusal ve paralelleştirilemez.** Aynı kanalda sayfalar zincirdir (token bir önceki yanıttan gelir). Tek paralellik ekseni **kanallar**. 2000 video ≈ 67 istek, sıralı.
5. **`isShort: Boolean` güvenilmez — ve tam da önemli olduğu yerde yanlış.** Kanal/ilgili akışları bugün `lockupViewModel`'den gelir; `YoutubeStreamInfoItemLockupExtractor` `isShortFormContent()`'i **hiç override etmez**, dolayısıyla arayüz varsayılanı `false` döner (`NE/stream/StreamInfoItemExtractor.java:147`). Bu sınıfın javadoc'u bile "Shorts appear in related items without a duration badge" diyor (`NE/services/youtube/extractors/YoutubeStreamInfoItemLockupExtractor.java:36-41`).
6. **Kanal araması içerik aramasıyla aynı yoldan gider**: aynı `POST /youtubei/v1/search`, aynı `WEB` client, sadece farklı `params`. Daha ucuz bir "adla kanal bul" yolu **yok**; ama URL/handle yolunda arama hiç gerekmiyor (`navigation/resolve_url`).
7. **Toplam video sayısı pin'de yok.** `ChannelExtractor`/`ChannelInfo` içinde `getStreamCount()` yok; yalnızca arama sonucu `ChannelInfoItem`'da var ve orada da sık sık `ITEM_COUNT_UNKNOWN`. Yani "%N indekslendi" **yapılamaz**; dürüst asgari "şu sayfa / şu kadar video çekildi, devam var mı" (§6).
8. **Fail-closed için kritik kural:** `channelId` her zaman `UC…` ile başlamalı ve doğrulanmalı. `/user/`+`/c/` çözümlenemediğinde `resolveChannelId` **çözümlenmemiş yol parçasını id sanıp döndürür** (`NE/services/youtube/YoutubeChannelHelper.java:123-125`) — bu bir kanal kimliği değil.

---

## 0. Sürüm farkı nasıl doğrulandı

| Ne | Nerede doğrulandı |
|---|---|
| Sınıf/method pin'de var mı | `javap -cp NewPipeExtractor-v0.27.1.jar …` (pin jar) |
| Davranış (satır numarası) | clone kaynağı; ilgili `.class`'ın pin jar'daki md5'i clone commit'inin jar'ıyla **aynı** |
| Arama/kanal/feed yolları | yukarıdaki ikisinin kesişimi |

Bytecode karşılaştırması (`pin` vs `f2db882f8b` jar, 440 sınıf):

- Tüm jar: **115/440 farklı**. Farkların büyük kısmı master'ın Kotlin'e taşıdığı çekirdek (`Info`, `InfoItem`, `Collector`, `InfoItemsCollector`, `ServiceList` → `InfoItem.kt` vb.), `timeago` paketi ve bandcamp/peertube.
- **YouTube paketi: 114 sınıfın 2'si farklı.** Değişenler: `YoutubeShortsLockupInfoItemExtractor` (commit başlığı: *"[YouTube] Fix parsing Shorts view count in channels"*) ve `YoutubeDashManifestCreatorsUtils`.
- Bu raporda dayandığım sınıfların **hepsi pin ile byte-identical**: `YoutubeChannelExtractor`, `YoutubeChannelHelper`, `YoutubeChannelTabExtractor` (+`VideosTabExtractor`), `YoutubeChannelTabPlaylistExtractor`, `YoutubeChannelLinkHandlerFactory`, `YoutubeChannelInfoItemExtractor`, `YoutubeSearchExtractor`, `YoutubeSearchQueryHandlerFactory`, `YoutubeFeedExtractor`, `YoutubeStreamInfoItemExtractor`, `YoutubeStreamInfoItemLockupExtractor`, `YoutubeParsingHelper`.

**İstisna (önemli):** `YoutubeShortsLockupInfoItemExtractor` farklı → pin'deki Shorts görüntülenme sayısı davranışı master'dan farklı olabilir. Bu raporda o sınıfa dair sayısal iddia yok; yalnızca "Shorts sekmesi öğeleri `isShortFormContent()=true` döner" diyoruz ki imza her iki jar'da da aynı (override mevcut).

`javap` ile pin'de ayrıca doğrulanan imzalar: `ChannelInfo.getAvatars(): List<Image>`, `StreamInfoItem.getThumbnails(): List<Image>`, `StreamInfoItem.isShortFormContent(): boolean`, `ListExtractor$InfoItemsPage.hasNextPage()/getNextPage()/getErrors()`, `ChannelTabInfo.getInfo(service, ListLinkHandler)`, `ChannelTabInfo.getMoreItems(service, ListLinkHandler, Page)`, `ChannelTabs.VIDEOS/SHORTS`, `YoutubeSearchQueryHandlerFactory.CHANNELS`, `Page.getUrl()/getIds()/getBody()`, `ChannelTabExtractor`, `ReadyChannelTabListLinkHandler`.

> **Kritik API farkı (kolay tuzağa düşülen):** bu sürümde thumbnail/avatar **`String` değil `List<Image>`**. Bizim `VideoSummary.thumbnailUrl: String?` ve `ChannelSummary.avatarUrl: String?` alanları extractor'ın tipiyle birebir değil; dönüşüm katmanı yazmak zorunlu (`NE/Image.java`, `ResolutionLevel`).

---

## 1. Ebeveynin yapıştırdığı şeyden kanal çözmek

İki aşama var ve ikisi ayrı yerlerde:

1. **URL → id** (string, ağ yok): `YoutubeChannelLinkHandlerFactory.getId(url)` (`NE/services/youtube/linkHandler/YoutubeChannelLinkHandlerFactory.java:89-126`).
2. **id/yol → `UC…` id** (ağ var): `YoutubeChannelHelper.resolveChannelId(idOrPath)` (`NE/services/youtube/YoutubeChannelHelper.java:58-128`).
3. **`UC…` → künye**: `ChannelInfo.getInfo(YouTube, "https://www.youtube.com/channel/UC…")` → `YoutubeChannelExtractor.onFetchPage` → `getChannelResponse(id, "EgZ2aWRlb3PyBgQKAjoA", …)` (videos sekmesi, `NE/services/youtube/extractors/YoutubeChannelExtractor.java:99-111`).

| Ebeveynin girdisi | Ne yapmalı | Ne üretir | Ne bozulabilir |
|---|---|---|---|
| `https://www.youtube.com/channel/UCxxxx` | `getId` → `"channel/UC…"`; `resolveChannelId` ilk segment `UC` ile başladığı için **ağa çıkmaz** (`NE/…/YoutubeChannelHelper.java:61-63`) | `UC…` | Yok denecek kadar temiz. Kanal silinmişse 404 → `ContentNotAvailableException` (§ hata tablosu) |
| `/c/Name` (legacy) | `getId` → `"c/Name"` (`:110-122`), `resolveChannelId` `navigation/resolve_url`'e gider | `UC…` | `/c/` artık yalnızca eski kanallarda var. Çözülmezse `resolveChannelId` **"Name"i id diye döndürür** (`:123-125`), sonraki `browse` saçma bir hata verir |
| `/@handle` | `getId` handle'ı yakalar, `"@handle"` döner (`:104-108`). `resolveChannelId` `resolve_url`'e gider, **zincir 3 kez** dönebilir (`:79-92`) | `UC…` | Handle başka kanala devredilmiş olabilir → sessizce **yanlış kanal**. Handle'ı saklama, `UC…` sakla |
| `/user/Name` | `getId` → `"user/Name"`; `resolve_url` | `UC…` | YouTube kullanıcı adlarını kaldırdı; çoğu `/user/` artık çözümlenmez → yukarıdaki "id sanılan yol parçası" hatası |
| Çıplak `UCxxxx` | `getId`'e **verilemez** (`:94-97` net bir YouTube URL'i ister). Doğrudan `resolveChannelId("UC…")` | `UC…` | Bizim tarafta normalize etmek gerekir: `UC` + 22 karakter ise ağa hiç çıkmadan kabul et |
| `@handle` (URL'siz) | `getId` **reddeder**. `"https://www.youtube.com/" + input` ile besle | `UC…` | Girdide boşluk/emoji varsa `Utils.stringToURL` `ParsingException` atar — fail-fast, iyi |
| Ad ("Bluey Türkçe") | Çözme yolu **değil**; §2 aramasına git | — | URL'e zorlanırsa `MalformedURLException` → `ParsingException` |

Ek notlar:

- `YoutubeChannelLinkHandlerFactory.onAcceptUrl` yalnızca `getId` başarılı mı diye bakar; "gerçek kanal" demek değildir.
- Kabul edilen host'lar: `youtube.com`, `www.youtube.com`, `m.youtube.com`, `music.youtube.com` + Invidious liste (`NE/services/youtube/YoutubeParsingHelper.java:194-198`). `youtu.be` **kanal URL'i olarak kabul edilmez** (`isYoutubeServiceURL` ayrı, `:216-220`) — paylaşım sayfasından gelen `youtu.be/<video>` bir kanal değildir, net hata verilmeli.
- `resolveChannelId` yalnızca `Localization.DEFAULT`/`ContentCountry.DEFAULT` ile konuşur (`:74-77`), yani dil/ülke sabit — bizim `NewPipe.init(downloader, Localization("tr",…))` ayarımız bu adımı etkilemez. Zararsız ama bilinmeli.
- **Değişen (rename) kanal:** `UC…` kimliği sabittir; ad değişse de `/channel/UC…` çalışır, avatar/ad yeni gelir. **Silinen kanal:** `HTTP 404` → `ContentNotAvailableException("This channel doesn't exist.")` (`NE/…/YoutubeChannelHelper.java:240-254`); "removed / terminated" uyarısı → `AccountTerminatedException` (alt sınıfı, `NE/services/youtube/YoutubeParsingHelper.java:1204+`). **Yaş kapılı kanal:** sayfa `channelAgeGateRenderer` döner; ad+avatar gelir, açıklama `null`, videos sekmesi **uploads playlist** yoluna düşer (`NE/…/YoutubeChannelExtractor.java:469-490` → `YoutubeChannelTabPlaylistExtractor`).

**Kural (öneri):** `ChannelSummary.channelId` üretilirken `require(id.startsWith("UC"))`. Aksi hâlde allowlist'e kanal olmayan bir string girer ve kapı anlamsızlaşır (ADR-0001'in fail-closed ruhuna aykırı).

---

## 2. Kanalları adla aramak

Çağrı:

```java
SearchInfo.getInfo(YouTube,
    YoutubeSearchQueryHandlerFactory.getInstance()
        .fromQuery(query, List.of(YoutubeSearchQueryHandlerFactory.CHANNELS), ""));
// SearchInfo.getInfo → YouTube.getSearchExtractor(handler) → YoutubeSearchExtractor
```

- İstek: `POST /youtubei/v1/search` (`NE/services/youtube/extractors/YoutubeSearchExtractor.java:90-106`), gövde `prepareDesktopJsonBuilder(...)` + `query` + `params`.
- `params` kanal filtresi: `getSearchParameter("channels") == "EgIQAvABAQ%3D%3D"` (`NE/services/youtube/linkHandler/YoutubeSearchQueryHandlerFactory.java:86-87`).
- Öğe tipi: `channelRenderer` → `YoutubeChannelInfoItemExtractor` (`NE/…/YoutubeSearchExtractor.java:236-238`).
- `YoutubeSearchExtractor` pin'de **byte-identical** → bu davranış pin'de aynı.

**Maliyet.** 1 POST. İlk InnerTube çağrısında +1 GET: `getClientVersion()` `https://www.youtube.com/sw.js_data`'yı bir kez çeker, sonra statik alanda tutar (`NE/services/youtube/YoutubeParsingHelper.java:566-594`, `extractClientVersionFromSwJs`). Yani süreç başına ısınma = 1 istek, sonrasında arama = 1 istek.

**Aynı kırılgan yolda mı?** **Evet.** İçerik aramasıyla tek fark `params`; endpoint, client (`WEB`), header'lar ve `clientVersion` aynı. `search` endpoint'i için ayrı bir "güvenli" alt yol yok. ADR-0003'ün kapsam sınırı bu yüzden doğru kurgulanmış: bu yol kırılırsa **çocuk modu etkilenmez**, çünkü çocuk modu bu endpoint'i hiç çağırmıyor (arama yerel indekste); ebeveyn de URL yapıştırarak devam edebilir.

**Daha ucuz alternatif var mı?**

- **Var, ama yalnızca URL/handle için:** `navigation/resolve_url` (`NE/…/YoutubeChannelHelper.java:74-77`) — 1 POST, arama değil. Bu yüzden "önce yapıştırmayı dene, olmazsa ara" sırası hem daha ucuz hem daha az kırılgan.
- **Yok:** pin'de "tam adla kanal bul" endpoint'i yok. `YoutubeSuggestionExtractor` yalnızca `List<String>` sorgu önerisi döner. `SubscriptionExtractor` import içindir, arama değil.
- `ChannelInfoItem`'ın verdiği ekstra alanlar: `getThumbnails()` (avatar!), `getSubscriberCount()`, `getStreamCount()`, `isVerified()`, `getDescription()` (`NE/services/youtube/extractors/YoutubeChannelInfoItemExtractor.java:60-146`). **Ama** `getStreamCount()` handle gösterildiğinde `ITEM_COUNT_UNKNOWN`, `getSubscriberCount()` o durumda `-1` döner (`:90-127`) — sayı alanlarına güvenmeyin.
- Kullanıcıya **önizleme** göstermek kritik: arama sonucu tek bir yanlış kanal seçmek allowlist'i kirletir; avatar+isim+abone sayısı ile teyit ettirin (spec hikâye 6).

---

## 3. `channelUploads` sayfalaması

### Nasıl çalışıyor

`YoutubeChannelTabExtractor` bir `ListExtractor<InfoItem>`'dır: `getInitialPage()` + `getPage(Page)` (`NE/…/YoutubeChannelTabExtractor.java:120`, `:176-200`).

- İlk sayfa: `getTabData()` videos sekmesi JSON'undan öğeleri toplar; son öğe `continuationItemRenderer` ise token'ı çıkarır.
- `getNextPageFrom(...)` token'ı **istek gövdesine** koyar ve bir `Page` döner:
  `new Page(YOUTUBEI_V1_URL + "browse?prettyPrint=false", null, channelIds, null, body)` (`:526-546`).
- Sonraki sayfa: `getPage(page)` → `getJsonPostResponse("browse", page.getBody(), …)` (`:188-189`).
- `page.getIds()` = `[channelName, channelUrl, verifiedStatus]` — kanal feed'inde video öğeleri kanalını taşımadığı için buradan enjekte edilir (`:157-172`).
- `hasNextPage() == false` ⇒ kanalın **sonuna** gelindi (bu, "bitti" sinyalinin tek güvenilir kaynağı).

**Sonuç:** sayfa numarası yok. `Page` (url + ids + body-byte) **cursor'ın kendisi**dir. `getPage` yeni bir extractor üzerinde çağrılabilir; `fetchPage()` gerektirmez (kodda `assertPageFetched` yok, lokalizasyon servisten gelir: `NE/Extractor.java:144-153`). Yani cursor'ı saklayıp süreç öldükten sonra devam etmek **1 istek** — ama kanal sayfasını yeniden çekmek gerekmez. Bu iyi haber.

`Page` `Serializable` (`NE/Page.java:11`) olsa da Java serializasyonu ile saklamayın: alanları kendiniz saklayın. LibreTube tam olarak bunu yapıyor — `NextPage(url, id, ids, cookies, body_base64)` JSON'u (`references/libretube/app/src/main/java/com/github/libretube/api/NewPipeMediaServiceRepository.kt:228-241`). Sektördeki kanıtlanmış desen bu.

### "En yeni N video" ucuz mu?

Evet, **ilk sayfa bedava**: `ChannelInfo.getInfo()` videos sekmesini de indirir ve `getTabs()` bunu `ReadyChannelTabListLinkHandler` içinde hazır tutar; `VideosTabExtractor.onFetchPage` no-op (`NE/…/YoutubeChannelTabExtractor.java:551-590`, `:574-576`). Kanunu yazacak olursak:

| İhtiyaç | İstek sayısı |
|---|---|
| Kanal künyesi (ad, avatar, id) **+** ilk videos sayfası | **1** (URL `/channel/UC…` ise); `/@handle` ise 2 (`resolve_url` + `browse`) |
| Kanal künyesi, ilk sayfa dahil değil | 1 (`ChannelTabInfo.getInfo` ile ayrı ayrı çekilirse 2 — yani künyeyi bedava alın) |
| Sonraki her sayfa | 1 |
| Süreç ısınması (clientVersion) | +1, süreç başına bir kez |

### Derine inmek: 100 / 500 / 2000

Sayfa başına öğe sayısı extractor tarafından **sabitlenmemiştir**; YouTube ne dönerse odur (grid/lockup düzeninde tipik olarak ~30; RSS'te 15). `P ≈ 30` varsayımıyla istek sayısı `ceil(N/P)`:

| Derinlik | Sayfa/istek | Duvar saati (tahmin) | Not |
|---|---|---|---|
| 100 video | **4** | ~1–2 s | İlk sayfa künyeyle bedava → pratikte 3 ek istek |
| 500 video | **17** | ~5–10 s | |
| 2000 video | **67** | ~20–40 s | Sıralı; paralelleştirilemez |

Duvar saati tahmini spike'ın ölçümünden türetildi (6 HTTP çağrısı / ~1.9 s ⇒ ≈0.3 s/istek, `docs/research/extractor-spike.md`), **browse için ölçülmedi** — `(unverified)`. Kesin olan sayı istek sayısı: kodda sayfa başına **tam bir** `getJsonPostResponse` var, başka gizli çağrı yok.

**Eski yüklemeleri "atlayarak" saymanın yolu yok.** Alternatifler ve neden yetmiyor:

| Yol | Ne yapar | Neden çözüm değil |
|---|---|---|
| `sort by oldest` | extractor'da yok | — |
| Uploads playlist `UULF<UC…>` / `UU<UC…>` | `YoutubeChannelTabPlaylistExtractor` (`NE/…/YoutubeChannelTabPlaylistExtractor.java:31-56`, `:118-140`; `UULF` = videolar, `UUSH` = shorts, `UULV` = canlı) — yaş kapılı kanallarda extractor'ın kendi fallback'i | Aynı InnerTube `browse` + aynı continuation mantığı ⇒ istek sayısı aynı. Faydası: **videos sekmesi boş/yaş kapılıysa** ikinci bir yol olması |
| RSS feed `feeds/videos.xml?channel_id=UC…` | `YoutubeFeedExtractor` / `FeedInfo.getInfo` (`NE/services/youtube/extractors/YoutubeFeedExtractor.java:29-64`) | **Sayfalama yok** (`getPage` → `emptyPage`), son **15** öğe; `getDuration() == -1` (`NE/services/youtube/extractors/YoutubeFeedInfoItemExtractor.java:35-38`). **Ama:** 1 istek, kesin `published` tarihi, `media:statistics`'ten görüntülenme → *yeni yükleme yoklaması* için ideal |
| Playlist'ler sekmesi | `ChannelTabs.PLAYLISTS` | Eski videoları kapsamaz, yalnızca ebeveynin kurduğu listeler |

**Öneri:** pahalı yol = "ilk ekleme" ve "derin backfill" (videos sekmesi, sıralı); ucuz yol = "güncel tut" (RSS, 1 istek, 15 öğe). İkisi aynı tabloya yazar, çakışmayı `videoId` çözer.

---

## 4. Bir `VideoSummary` ne taşıyabilir

İki farklı extractor var ve **alan güvenilirliği hangisinin kullanıldığına bağlı**:

- **A) `YoutubeStreamInfoItemLockupExtractor`** — bugünün düzeni (`lockupViewModel`); kanal videos sekmesinde `commitVideoLockup` ile, ilgili videolarda ve aramada da kullanılır (`NE/…/YoutubeChannelTabExtractor.java:392-440`; `NE/…/YoutubeStreamExtractor.java:785-795`).
- **B) `YoutubeStreamInfoItemExtractor`** — eski `videoRenderer`/`compactVideoRenderer`/`gridVideoRenderer` düzeni; `isShortFormContent()` gerçekten hesaplanır (`NE/services/youtube/extractors/YoutubeStreamInfoItemExtractor.java:434-468`).
- **C) `YoutubeShortsLockupInfoItemExtractor`** — Shorts sekmesi (`shortsLockupViewModel`), `isShortFormContent() == true`.
- **D) `YoutubeFeedInfoItemExtractor`** — RSS (yalnızca 15 öğe, süre yok).

| Alan | Kaynak | Güvenilirlik |
|---|---|---|
| `videoId` | `InfoItem.getUrl()` → watch URL'i | **Sağlam.** Tek değişmez kaynak; indeksin birincil anahtarı bu olmalı |
| `channelId` | feed: istenen kanal (enjekte edilir) · arama/ilgili: `getUploaderUrl()` → `/channel/UC…` (`NE/…/YoutubeStreamInfoItemLockupExtractor.java:239-275`) | Kanaldan gelen öğeler için sağlam. İlgili/aramada **`null` olabilir** (throw → collector hatası) → fail-closed: öğeyi at. Ortak yayınlarda (`avatarStackViewModel`) **ilk** kanal döner, gerçek sahibi değil olabilir (bkz. §7) |
| `durationSeconds` | lockup: thumbnail rozetindeki `text` (`:180-221`) · videoRenderer: `lengthText` · RSS: **`-1`** | **Sık sık `-1`**: canlı, prömiyer, Shorts (rozet yok). `-1` "bilinmiyor" demek; `Long` olarak saklıyorsanız `-1`'i "0" gibi işlemeyin. Bütçe hesabı yapan bir üründe bu **fail-closed** ele alınmalı |
| `thumbnailUrl` | `getThumbnails(): List<Image>` (artık `String` değil) — lockup: `contentImage.thumbnailViewModel.image.sources` (`:423-428`); RSS: `media:thumbnail`, `hqdefault→mqdefault` çevrilir, 180×320 (`NE/…/YoutubeFeedInfoItemExtractor.java:83-129`) | URL'ler `yt3.ggpht.com/…=s…` biçiminde; `Image.getHeight()/getWidth()` **`0` (unknown) olabilir** (`NE/Image.java`). Seçim: en büyük `height`, `UNKNOWN`'ları en sona at |
| `isShort` | **bkz. aşağıdaki uyarı** | **Güvenilmez — `Boolean` yetmez** |
| `uploadDate` | lockup: metadata satırının son parçası, `timeagoParser.parse(...)` (`:299-351`) | **Yaklaşık**: "3 gün önce" → gün hassasiyeti, `DateWrapper.isApproximation() == true` (`NE/localization/DateWrapper.java:82`). Prömiyer tarihi **dile bağlı** ayrıştırılır ("Premieres " / "Scheduled for ") → `tr` yerelleşmesinde kırılgan. Kesin tarih isteyen tek yol RSS (`published`, RFC3339) |
| `ContentAvailability` | enum: `AVAILABLE / MEMBERSHIP / PAID / UPCOMING / UNKNOWN` (`:431-452`) | İyi bir ön-filtre (üyelik/ödemeli içeriği indekse hiç almayın), ama **garanti değil**: "may not reflect the actual availability when requesting the stream" (`NE/stream/StreamInfoItemExtractor.java:155`, `:162`) |
| `viewCount` | metadata satırının ilk parçası (`:353-408`) | **`-1`** = bilinmiyor (üyelik, prömiyer, canlı). "No views" → `0`. Ayrıştırma hatası collector'a düşer, öğe yine gelir |
| `streamType` | `VIDEO_STREAM / LIVE_STREAM / …` (`:93-141`) | Kullanışlı; canlı yayınları ayıklamak için `durationSeconds`'tan daha güvenilir |

### `isShort` neden güvenilmez

1. `StreamInfoItemExtractor.isShortFormContent()` arayüz varsayılanı **`false`** (`NE/stream/StreamInfoItemExtractor.java:147-149`).
2. `YoutubeStreamInfoItemLockupExtractor` bu metodu **override etmez** — `javap -p` çıktısında yok (pin jar'da doğrulandı). Yani bugünün kanal feed'i ve ilgili videolar için `isShort` **her zaman `false`**.
3. Hatası yutulur: `StreamInfoItemsCollector.extract` `setShortFormContent`'i `try/catch(Exception){addError}` içinde çağırır (`NE/stream/StreamInfoItemsCollector.java:101-105`) → `false` hem "değil" hem "bilinmiyor" anlamına gelir, ayırt edilemez. Hata `InfoItemsPage.getErrors()`'a düşer ama **öğe bazlı** eşleme yoktur.
4. Doğru bilgi yalnızca şu iki yerde: Shorts sekmesi (`YoutubeShortsLockupInfoItemExtractor.java:132` → `true`) ve `videoRenderer` düzeni (`webPageType == WEB_PAGE_TYPE_SHORTS`, `reelWatchEndpoint`, "SHORTS" rozeti — üç sinyalin OR'u).

**Ne yapmalı:** `isShort: Boolean` → `isShort: Boolean?` (ya da `enum ShortForm { YES, NO_UNKNOWN }`). Kanal **videos** sekmesinden gelen öğeler için `false` demek doğrudur (o sekme Shorts içermez) — yani `false` yalnızca "kaynak sekmesi videos" bilgisiyle birlikte anlamlı. `related()` ve `search()` için `null` yazın. Shorts'u ayıklamak ürün için gerekliyse tek güvenilir yol **Shorts sekmesini ayrı çekmek** (kanal başına +1 istek, id'leri `YES` diye işaretlemek).

---

## 5. Avatar ve kanal künyesi

- Kaynak: `ChannelInfo.getAvatars(): List<Image>` (`NE/channel/ChannelInfo.java`) → `YoutubeChannelExtractor.getAvatars()` (`NE/services/youtube/extractors/YoutubeChannelExtractor.java:140-200`). Yaş kapılı kanalda `channelAgeGateRenderer.avatar`'tan gelir; diğerlerinde **kanal başlığı tipine göre** 4 farklı yerden (`C4_TABBED` → `header.avatar.thumbnails`, `INTERACTIVE_TABBED` → `boxArt.thumbnails`, `CAROUSEL` → `contents[topicChannelDetailsRenderer]`, `PAGE` → `pageHeaderViewModel.image.*`).
- Dönüşüm: `YoutubeParsingHelper.getImagesFromThumbnailsArray` (`NE/services/youtube/YoutubeParsingHelper.java:970-983`) — `url`, `width`, `height`, `ResolutionLevel` (`LOW < ~100, MEDIUM, HIGH`) ve `fixThumbnailUrl`.
- **Çözünürlük**: YouTube avatar thumbnail'ları tipik olarak 48/88/176/512 px yükseklikte gelir; metin içeren URL `=s176-c-k-c0x00ffffff-no-rj` benzeri bir sonekle biter. **Sonek değiştirilerek** daha büyük/küçük istenebilir; pin'de bunun için `ImageSuffix` yardımcı tipi var (`org.schabi.newpipe.extractor.utils.ImageSuffix`; `javap` pin jar'da doğrulandı). Görselleri indirecekseniz 176'yı seçip `=s88`'e düşürmek boşa bant genişliğidir.
- **Kalıcılık**: URL'nin kendisi (path hash'i) kanal avatarını değiştirdiğinde değişir; eski URL 404 ya da bayat görsel dönebilir. Bu yüzden `avatarUrl`'i **yetki değil önbellek** sayın: allowlist satırında saklayın (çevrimdışı liste için gerekli) **ama** `avatarFetchedAt` ile birlikte saklayın ve periyodik künye tazelemesinde güncelleyin. Yetkilendirme daima `channelId` üzerinden.
- **Bedava avatar**: arama sonucundan eklerken `ChannelInfoItem.getThumbnails()` zaten gelir → ekstra istek yok. URL yapıştırarak eklerken `ChannelInfo.getInfo` zaten 1 istek (§3) → yine ekstra yok.
- Hangi görseli seçmeli: NewPipe DB'ye `ImageStrategy.imageListToDbUrl(images)` ile (≈250 px hedefleyen MEDIUM) yazıyor (`references/newpipe/app/src/main/java/org/schabi/newpipe/util/image/ImageStrategy.kt:164-171`); LibreTube `avatars.maxByOrNull { it.height }?.url` ile en büyüğü alıyor (`references/libretube/…/NewPipeMediaServiceRepository.kt:183`). Bizim için **küçük liste satırı** yeterli: en büyük değil, ~88–176 px'i hedefleyen seçim; ölçeklenmiş tek URL saklamak yeterli.
- `ChannelSummary.avatarUrl: String?` → `List<Image>`'dan tek URL'e indirgeme katmanı gerekli; `null` meşru bir sonuç (PAGE tipi başlıkta boş dizi dönebilir).

---

## 6. "İndeksleniyor → hazır" UI'ının gerçek maliyeti

Extractor'ın raporlayabildikleri:

| Sinyal | Nerede | Ne söyler |
|---|---|---|
| `InfoItemsPage.getItems().size()` | her sayfada | bu sayfada kaç öğe geldi |
| `InfoItemsPage.hasNextPage()` | her sayfada | devam var mı — **tek güvenilir "bitti" sinyali** |
| `InfoItemsPage.getErrors()` | her sayfada | sayfa bazlı ayrıştırma hataları (öğe bazlı değil) |
| toplam video sayısı | **yok** | `ChannelExtractor`/`ChannelInfo` içinde `getStreamCount()` yok (grep + `javap` ile doğrulandı) |
| yüzde | **yok** | payda yok → yüzde uydurma olur |

`ChannelInfoItem.getStreamCount()` arama sonucunda var (`NE/channel/ChannelInfoItem.java:52`) ama handle gösterilen kanallarda `ITEM_COUNT_UNKNOWN` (`NE/services/youtube/extractors/YoutubeChannelInfoItemExtractor.java:113-127`) — payda olarak kullanılamaz.

**Dürüst asgari model:**

| Durum | Anlamı | Nereden bilinir |
|---|---|---|
| `ÇÖZÜMLENİYOR` | URL/handle → `UC…` | `resolve_url`/`browse` dönene kadar |
| `İLK_SAYFA` | künye + son ~30 video geldi; liste kullanılabilir | `ChannelInfo.getInfo` döndü, `getInitialPage()` dolu |
| `DOLDURULUYOR(n)` | n video indekste, devam var | `hasNextPage() == true` |
| `HAZIR(n, kısmi)` | hedef derinliğe ulaşıldı **veya** `hasNextPage() == false` | `hasNextPage() == false` ⇒ kanalın gerçek sonu |
| `BOZUK` | sayfa geldi ama `getErrors()` dolu / öğe 0 | fail-closed: "hazır" demeyin |

Ekran metni önerisi: **"son N video indekslendi • devam ediyor / tamam"**. Yüzde çubuğu yerine **belirsiz ilerleme** (indeterminate) + sayı. Kullanıcıya "kanalın tamamı" vaadi vermeyin; `HAZIR` bile "hedef derinliğe kadar" demektir.

Maliyet (istek): `İLK_SAYFA` = 1 (URL `/channel/UC…`) veya 2 (`/@handle`); her ek sayfa = 1; `HAZIR` görmek için 2000 videoluk bir kanalda ≈67 istek. **Durum güncellemesi tek başına ek istek gerektirmez** — ilerleme, indeksleme isteklerinin yan ürünüdür. Bu yüzden "indeksleniyor" göstergesi bedavadır; pahalı olan derinliktir.

---

## eytb için öneri

### A. `ContentSource` arayüzü: bir method değişmeli

`channelUploads(channel: ChannelId, page: Int): List<VideoSummary>` **pin'de implement edilemez** (§3): sayfa numarası, token'a çevrilemez; `page=5` çağrısı 5 istek harcar ve yine de token'ı bilmez. Öneri:

```kotlin
/** Kanal akışı için opak imleç. İçeriği extractor'a aittir; eytb yorumlamaz. */
data class UploadsCursor(
    val url: String,              // Page.getUrl()  — boş olamaz
    val channelInfo: List<String>,// Page.getIds()  — [ad, url, doğrulama]
    val token: ByteArray,         // Page.getBody() — continuation token'ı
)

data class UploadsPage(
    val items: List<VideoSummary>,
    val next: UploadsCursor?,     // null ⇒ kanalın sonu (hasNextPage()==false)
    val degraded: Boolean,        // getErrors() dolu
)

interface ContentSource {
    fun channelUploads(channel: ChannelId, cursor: UploadsCursor? = null): UploadsPage
    fun latestUploads(channel: ChannelId, max: Int = 30): List<VideoSummary>  // = ilk sayfa, 1 istek
    // streams / related / resolveChannel / searchChannels imzaları kalabilir;
    // ama VideoSummary.isShort: Boolean? olmalı
}
```

`page: Int` → `cursor` **tek zorunlu değişiklik**. `isShort: Boolean` → `Boolean?` ikinci (alan düzeyinde) değişiklik, çünkü `false` bugün "bilinmiyor" ile aynı değeri taşıyor (§4).

### B. `:data-extractor` içinde method → extractor çağrısı

| `ContentSource` | Extractor çağrısı (pin'de var) | İstek |
|---|---|---|
| `resolveChannel(input)` | normalize → `YoutubeChannelLinkHandlerFactory.getId("https://www.youtube.com/"+input)` → `ChannelInfo.getInfo(YouTube, url)` → `id/name/avatars` | 1–2 |
| `channelUploads(ch, null)` | `ChannelInfo.getInfo("…/channel/UC…")` → `getTabs()` içinde `contentFilters == ["videos"]` olan handler → `ChannelTabInfo.getInfo(service, handler)` (**ilk sayfa bedava**) | 1 |
| `channelUploads(ch, cursor)` | `ChannelTabInfo.getMoreItems(service, videoTabHandler(ch), Page(cursor.url, null, cursor.channelInfo, null, cursor.token))` | 1 |
| `latestUploads(ch, n)` | `channelUploads(ch, null)` + `take(n)` | 1 |
| `searchChannels(q)` | `SearchInfo.getInfo(YouTube, YoutubeSearchQueryHandlerFactory.getInstance().fromQuery(q, listOf(CHANNELS), ""))` → `items.filterIsInstance<ChannelInfoItem>()` | 1 |
| `streams(v)` | `StreamInfo.getInfo("https://www.youtube.com/watch?v=$v")` → `getAudioStreams()` **+** `getVideoOnlyStreams()` (muxed YOK — spike tuzağı #2), `channelId` **`getUploaderUrl()`'den** (`/channel/UC…`) | ~6 |
| `related(v)` | aynı `StreamInfo.getInfo` sonucu → `getRelatedItems()` (yaş kapılıysa boş liste döner, `ExtractorHelper` bunu yutar) | 0 ek |

`streams()` kuralı: `channelId` **oynatıcı yanıtından** (`getUploaderUrl()`) alınmalı, indeksteki satırdan **değil** — kapı (`PolicyEngine.decide(video, streams.channelId)`) böylece en yetkili kaynağa bakar. Bu, ortak yayın (`avatarStackViewModel`) yanlış atfını da zararsız hâle getirir: liste öğesi yanlış kanala yazılsa bile oynatma anında gerçek sahip denetlenir ⇒ fail-closed korunur.

### C. Hata eşlemesi

Extractor hiyerarşisi (pin jar'da doğrulandı): `ExtractionException` ← `ParsingException` ← `ContentNotAvailableException` ← {`AccountTerminatedException`, `AgeRestrictedContentException`}; ayrıca `ReCaptchaException`, `GeographicRestrictionException`, `PaidContentException`, `PrivateContentException`, `SignInConfirmNotBotException`, `UnsupportedTabException`, `FoundAdException`.

| Extractor | Anlam | Bizim sonuç |
|---|---|---|
| `ContentNotAvailableException("This channel doesn't exist.")` | kanal yok/silinmiş | `ChannelNotFound` → allowlist'ten **düşürme**, "kanal erişilemiyor" işaretle |
| `AccountTerminatedException` | kanal kapatıldı | `ChannelTerminated` → öğeler indeksten gizlenir, allowlist satırı silinmez (karar ebeveynin) |
| `AgeRestrictedContentException` / `channelAgeGateRenderer` | yaş kapısı | künye okunur, feed **uploads playlist**'e düşer (extractor zaten yapıyor) |
| `ReCaptchaException`, HTTP 429/5xx | oran sınırı/blok | `Transient` → geri çekil, üstel bekle; **"hazır" demeye geçme** |
| `IOException` | ağ | `Transient` |
| `ParsingException` | YouTube formatı değişti | `ExtractorBroke` → canary alarmı; fail-closed |
| `InfoItemsPage.getErrors()` dolu ama öğe var | kısmi ayrıştırma | sayfayı **kabul et**, satırı `degraded` işaretle |
| `getDuration() == -1`, `viewCount == -1`, `uploadDate == null` | bilinmiyor | `null` sakla, `0` **yazma** |

### D. Uygulama kuralları (koda geçirilecek)

1. **`startsWith("UC")` doğrula** — `resolveChannelId` çözümlenemeyen yolu id sanıp döndürür (`NE/…/YoutubeChannelHelper.java:123-125`). Doğrulanmamış id allowlist'e girmemeli.
2. **`ReadyChannelTabListLinkHandler`'ı saklamayın.** İçinde ~800 KB ham JSON var (NewPipe'ın kendi FIXME'si: `references/newpipe/app/src/main/java/org/schabi/newpipe/fragments/list/channel/ChannelTabFragment.java:141-172`). İlk sayfayı ondan alın, sonra `YoutubeChannelTabLinkHandlerFactory.getInstance().fromQuery("channel/UC…", listOf("videos"), "")` ile hafif handler'ı yeniden kurun; cursor'a `Page` alanlarını koyun.
3. **Cursor'ı DB'ye yazın** (`url`, `ids`, `token` base64) — sayfa `getPage` çağrısı `fetchPage` gerektirmez, süreç ölümünden sonra 1 istekle devam edilir.
4. **Sıralılık:** kanal içinde paralel sayfalama **imkânsız**; eşzamanlılığı kanallara yayın (3–4 kanal), tek kanal içinde seri.
5. **Yeni yükleme yoklaması için RSS** (`FeedInfo.getInfo`) kullanın: 1 istek, sayfalama yok, 15 öğe, kesin tarih. Süre `-1` gelir; süreyi ilk oynatmada `StreamInfo`'dan tamamlayın.
6. **Toplam sayı vaat etmeyin.** `hasNextPage()` tabanlı durum makinesi (§6).
7. **`isShort`:** `null` = bilinmiyor; `false` yalnızca videos sekmesinden gelen öğelerde; `true` yalnızca Shorts sekmesi/`videoRenderer`'dan.
8. **Yerelleşme:** `NewPipe.init(downloader, Localization("tr", "TR"), ContentCountry("TR"))` — zaman/`timeAgo` ayrıştırması dile bağlı; `tr` pattern'leri pin'de mevcut (`timeago/patterns/tr`). Tarih ayrıştırması yine de `isApproximation` ile işaretlenmeli.
9. **`NewPipe.init` süreç başına bir kez**, `clientVersion` statik önbellek; ilk çağrıya +1 istek payı bırakın.

### E. Yapılmaması gerekenler

- `search` endpoint'ine çocuk modu için dokunmak (ADR-0003'ü doğrudan ihlal; ve §2'de görüldüğü gibi aynı kırılgan yüzey).
- `page: Int`'i korumak için "her seferinde baştan yürü, N. sayfayı seç" yazmak: 2000 videoda 67 istek **her** sayfa isteğinde tekrar eder.
- Thumbnail/avatar alanlarını `String` sanmak — bu sürümde `List<Image>`.
- `getStreamCount()`'u payda yapmak.

---

## Açık sorular

1. **Videos sekmesinde sayfa başına öğe sayısı kaç?** Bu raporda `P ≈ 30` varsayıldı (`unverified`; ağ isteği atılmadı). Backfill bütçesini sabitlemeden önce tek bir gerçek kanalda ölçülmeli — istek sayısı tahmini doğrudan buna bağlı.
2. **Backfill derinliği ürün parametresi** (ADR-0003 "indeks derinliği bir ürün parametresi"): 500 mü 2000 mi? Disk bütçesi + ilk ekleme süresi + yerel aramanın işe yararlılığı arasında bir seçim; bu araştırma yalnızca *maliyeti* veriyor.
3. **Ortak yayın (collab) videoları.** `avatarStackViewModel` durumunda extractor tek (ilk) kanalı döndürür ve çoklu-kanal sinyali **API'de yok**. Kapı oynatma anında doğru karar veriyor (§e-B), ama liste/indekste yanlış atıf görünebilir. Ebeveyne "bu video X ile ortak" göstermek istersek extractor'da karşılığı yok — kabul mü, yoksa `streams()` ile doğrulama sonrası mı indekslenecek?
4. **Shorts politikası.** Shorts'u tamamen gizlemek istiyorsak kanal başına +1 istek (Shorts sekmesi) gerekiyor. Ürün kararı: hiç gösterme / videos sekmesine güven / ayrı sekme çek.
5. **`getUploadDate()` yaklaşıklığı yeterli mi?** Kanal feed'inde tarih "3 gün önce" ve prömiyer tarihleri dile bağlı. Feed sıralaması için yeterli görünüyor; "bu video ne zaman yüklendi" kesinliği gerekiyorsa RSS + `published` tek yol.
6. **Master'ın Kotlin geçişi ne zaman pin'e gelir?** `Info`/`InfoItem`/`Collector` Kotlin'e taşınmış (bilinen 115/440 fark). Bir sonraki sürüm bump'ında `javap` ile imza kontrolü yapılmalı — özellikle `StreamInfoItem`/`InfoItem` getter'ları `final` oluyor; Kotlin'de `open` beklentisi olan bir yerde kırılma yaratabilir (biz `:data-extractor`'da kalıtım yapmıyorsak risk düşük).
7. **`ReCaptchaException` pratikte ne sıklıkla?** Pin'de `search` yolu `getJsonPostResponse` → `getValidJsonResponseBody`; 429/consent durumunda ne döndüğü ölçülmedi. Oran sınırı davranışı (geri çekilme politikası) gerçek bir yük testiyle doğrulanmalı — özellikle 2000 videoluk backfill'de.
