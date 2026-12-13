# 19: Kanallar sekmesi — allowlist kanalları ve kanal videoları

**What to build:** Üst düzeyde **Kanallar** sekmesi (zorunlu). Allowlist'teki her kanal bir satır: avatar/baş harf, ad, "son video 2 gün önce", izlenen video sayısı. Kanala dokununca o kanalın video listesi açılır (Flow'un `ui/screens/channel` ekranından uyarlanır). Çocuk "ne izleyeceğim" sorusunu feed'i kaydırmadan, kanal kanal gezerek de cevaplayabilir — video listesi her zaman allowlist'in içindedir.

**Blocked by:** 23 (profil — veri modeli), 07 (feed + oynatıcı), 03 (kapı), 22 (video tarihi — "son video 2 gün önce" için)

**Ön çalışma:** `docs/briefs/19.md` — uygulamadan önce oku (dosya haritası, kopyalanacak
kaynak satırlarıyla, riskler, açık sorular).

**Status:** ready-for-agent

- [ ] Alt navigasyon **beş** sekme: `İzle` · `Kanallar` · `Geçmiş` · `Listeler` · `Ebeveyn`
      (bu ticket yalnız ikisini doldurur; Geçmiş = ticket 20, Listeler = ticket 21)
- [ ] Kanallar sekmesi allowlist'i **tek kaynaktan** okur; kanal çıkarılınca liste anında güncellenir
- [ ] Kanal satırı: ad, son video zamanı, o kanaldan izlenen video sayısı. **Abone sayısı/görüntüleme yok** (tasarım §D)
- [ ] Kanala dokununca o kanalın video listesi: başlık, süre, izleme ilerlemesi; tarih gösterilir
- [ ] Videoya dokununca oynatma **aynı kapıdan** geçer (`GatedContentSource`) — yeni içerik yolu yok
- [ ] Kanal listesi çevrimdışıyken de açılır (son bilinen anlık görüntü + uyarı), video listesi hata verirse ekran çökmez
- [ ] Flow'dan kopyalanan dosyalar: `ui/screens/channel/**`, `ui/components/shared/channel/**`; kaynak+lisans başlığı ve `docs/ATTRIBUTION.md` kaydı

#### Neden beş, altı değil

Arama (ticket 05) bir sekme **değil**, feed'in üstünde bir alan: allowlist 5–10 kanal olduğunda
arama çoğu zaman gereksiz, ve sekme sayısı arttıkça hedef büyüklüğü küçülür. Beş sekme
YouTube'un kendi düzeniyle aynı büyüklükte (Ana Sayfa/Shorts/Abonelikler/Sen/Kitaplık).

#### Hedef kitle notu

Uygulama **6–15 yaş** aralığına hitap eder (AGENTS.md). Beş sekme, 15 yaşındaki bir gencin
"normal bir istemci" beklemesinin karşılığıdır; çocuk için fazla sekme değildir çünkü
her sekmenin içi tek bir soruya cevap verir.

## Uygulama notları (taze oturum için)

### Nereden başlanır
- `app/src/main/kotlin/dev/eytb/EytbChrome.kt` — `internal enum class EytbTab { Watch, Parent }`
  beşe çıkarılır; `NavigationBar` öğeleri ve ikonlar.
- `app/src/main/kotlin/dev/eytb/EytbRoot.kt` — sekme yönlendirmesi.
- Flow kaynağı: `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/channel/` ve
  `…/ui/components/shared/channel/`. Kopyalarken ADR-0005 kuralları: kaynak+lisans başlığı,
  kullanılmayan özellik silinir (abone sayısı, paylaş, bildirim zili, oynatma listesi çipleri),
  veri modeli bizim DTO'ya eşlenir, `docs/ATTRIBUTION.md` güncellenir.

### Veri yolu (kapıyı atlamadan)
- Kanal listesi: `AppContainer.allowlist()` + `store.channelName(id)`
- Kanal videoları: `container.content.channelFeed(ChannelId)` → zaten `GatedContentSource`'dan geçer.
  **Yeni bir `ContentSource` metodu eklerken imzayı `:gate`'e ekle, `:app`'te extractor tipi görünmesin.**
- Oynatma: mevcut `openPlayer(video)` yolu; yeni oynatma yolu açmak yasak (ADR-0001).

### Cihazda doğrulama (tap yok)
```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
adb -s localhost:5555 install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s localhost:5555 shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op dump
adb -s localhost:5555 shell cat /storage/emulated/0/Android/data/dev.eytb/files/debug/state.json
```
`-n` (açık bileşen) **zorunlu** — örtük broadcast bu cihazda teslim edilmiyor.
Kanala dokunup geri dönmek için en fazla **2** `am start`; iş bitince `am force-stop dev.eytb`.
Ekran görüntüsü: `adb -s localhost:5555 exec-out screencap -p > "$TMPDIR/kanallar.png"`.

### Bitmiş sayılma kanıtı
1. `screencap` ile Kanallar sekmesi ve bir kanalın video listesi (2 görüntü)
2. `dump` çıktısında allowlist ile sekmedeki kanal sayısı **aynı**
3. Kanal allowlist'ten çıkarıldıktan sonra `dump` + ekranda satırın kaybolması

## Kopyalama kuralı (ADR-0005 — varsayılan yol)

Bu işi yaparken **önce mevcut istemcilerde karşılığını ara**: `references/flow` (asıl kaynak),
`references/newpipe`, `references/libretube`. Bir istemcide bu işin mantıklı bir karşılığı varsa
**kopyala ve uyarla** — sıfırdan yazmak değil:

- kaynak + lisans başlığı dosyanın başına (`Kaynak: Flow (GPL-3.0), <yol>`),
- kullanmayacağımız özellikleri **sil** (ölü kod bırakma),
- veri modelini bizim DTO'ya eşle (iki model yan yana yaşamaz),
- `docs/ATTRIBUTION.md`'ye satır ekle,
- filtre: izin verilmeyen videoya **yeni bir yol** açıyor mu? Açıyorsa kopyalama, gerekçesini yaz.

**Karşılığı yoksa** sıfırdan yaz — ama raporunda **"şu istemcilere baktım, karşılığı yok / uymuyor,
şu yüzden"** diye tek cümle yaz. Bu cümle yoksa iş eksik sayılır.
