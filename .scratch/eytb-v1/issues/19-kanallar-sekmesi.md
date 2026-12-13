# 19: Kanallar sekmesi — allowlist kanalları ve kanal videoları

**What to build:** Üst düzeyde **Kanallar** sekmesi (zorunlu). Allowlist'teki her kanal bir satır: avatar/baş harf, ad, "son video 2 gün önce", izlenen video sayısı. Kanala dokununca o kanalın video listesi açılır (Flow'un `ui/screens/channel` ekranından uyarlanır). Çocuk "ne izleyeceğim" sorusunu feed'i kaydırmadan, kanal kanal gezerek de cevaplayabilir — video listesi her zaman allowlist'in içindedir.

**Blocked by:** 07 (feed + oynatıcı), 03 (kapı)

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
