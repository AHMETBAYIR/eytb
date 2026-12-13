export const meta = {
  name: 'eytb-kalanlar',
  description: 'eytb kalan ticket\'lar sırayla: 23 → 24 → 12 → 20 → 21 → 19 → 13 → 14 → 16 → 17 → 18 → 11',
  whenToUse: 'eytb 22+19 bittikten sonra kalan ticket\'ları tek hat üzerinde, kapılı ve cihazda kanıtlı şekilde uygulamak için.',
  phases: [
    { title: '23 Profiller', detail: 'çocuk başına allowlist/süre/pencere/geçmiş + taşıma' },
    { title: '24 Kanal sınırı', detail: 'toplamdan bağımsız kanal tavanı' },
    { title: '12 Kütüphane', detail: 'geçmiş + kaldığı yerden devam + tekrar izle' },
    { title: '20 Geçmiş', detail: 'geçmiş sekmesi ekranı' },
    { title: '21 Listeler', detail: 'yerel oynatma listeleri' },
    { title: '13 Tazelik', detail: 'yeni videolar gruplaması' },
    { title: '14 Duruş', detail: 'kilit ekranı + kalan süre cilası' },
    { title: '16 Oynatıcı', detail: 'altyazı + kalite' },
    { title: '17 Görünüm', detail: 'karanlık mod + ızgara + veri tasarrufu' },
    { title: '18 Denetim', detail: 'reddetme kaydı + veli özeti' },
    { title: '11 İmza', detail: 'imzalı APK + sürüm' },
  ],
}

const REPO = '/data/data/com.termux/files/home/Projects/eytb'
const ENV = 'export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk'
const ADB = 'adb -s localhost:5555'

const COMMON = `
Depo: ${REPO} (Kotlin/Compose Android, GPL-3.0, markdown tracker).

Başlamadan ÖNCE oku:
1. AGENTS.md — değişmezler, komutlar, cihaz kuralları, kopyalama politikası
2. .scratch/eytb-v1/spec.md §Kitle (6–15 yaş), §Navigasyon (beş sekme), §Kod kopyalama
3. docs/design/v1-screens.md §"Seçilen üslup: D — Flow" — görsel token'lar
4. docs/adr/0001-fail-closed-channel-allowlist.md ve docs/adr/0005-copy-instead-of-rewrite.md
5. docs/handoff/19-kanallar.md §Tuzaklar — bu projede gerçekten ısıran şeyler

Ortam: ${ENV} · /tmp yazılamaz, $TMPDIR kullan.
Build: ./gradlew :app:assembleDebug · Testler: ./gradlew :policy:test :gate:test :auth:test
:data-index:test :data-extractor:test :index-room:testDebugUnitTest :download:testDebugUnitTest :playback:test

KESİN KURALLAR:
- git commit YOK. Değişiklikleri bırak.
- İçerik kapısını atlayan yeni oynatma/içerik yolu açma (ADR-0001). :app extractor tiplerini GÖRMEZ.
- :policy, :gate, :auth, :data-index Android tipi içermez.
- Kod kopyalama varsayılandır (ADR-0005): Flow kaynağı references/flow. Kaynak+lisans başlığı,
  kullanılmayan özellik silinir, veri modeli bizim DTO'ya eşlenir, docs/ATTRIBUTION.md güncellenir.
  Filtre: bir özellik izin verilmeyen videoya yeni yol açıyor mu? Açıyorsa kopyalanmaz.
- Cihaz nezaketi: ${ADB}, am start EN FAZLA 2, ekran görüntüsü EN FAZLA 4, bitince
  ${ADB} shell am force-stop dev.eytb. Sayısal kanıt tap'le değil:
    ${ADB} shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op dump
    ${ADB} shell cat /storage/emulated/0/Android/data/dev.eytb/files/debug/state.json
  ('-n' ZORUNLU.) Debug köprüsünün desteklediği op'lar: dump, budget, lock, unlock, flush.
  Yeni op gerekiyorsa app/src/debug/.../DebugBridge.kt'ye ekle (release'te yok).
- Bilinen tuzaklar: PlayerView Compose'da factory bir kez (remember), update yalnız player,
  onDispose oynatmayı durdurmaz. AppContainer.revision ve ParentSession.unlocked private set.
  BuildConfig üretilmiyor. XML yorumunda çift tire yasak.
`

// Her aşama: ticket dosyası, ne yapılacağı, kapı komutu
const stages = [
  {
    id: '23', title: '23 Profiller', file: '23-profiller.md',
    gate: './gradlew :policy:test :gate:test :app:assembleDebug',
    brief: `ADR-0006'yı oku — model orada. Özet:
- Profile: id, ad, sıra, allowlist, bütçe, pencere, kanal sınırları. Kullanım profile_id ile anahtarlanır.
- TAŞIMA KRİTİK: mevcut kurulum (allowlist, bütçe 120, pencere, ÖLÇÜLMÜŞ 46 dk kullanım) 'default'
  profiline devredilir. Sessiz veri kaybı YASAK. Cihazda dump ile önce/sonra sayısını göster.
- Açılışta seçim ekranı yalnız profiles.size > 1 ise; tek profilde doğrudan giriş.
- Profil değiştirme açılış + uygulama içi üst bar, ŞİFRE YOK. Geçişte allowlist/bütçe/pencere anında etkin.
- Ebeveyn: ekle/adlandır/sırala/sil. Silme onayı SAYILI ("34 sa 12 dk, 118 geçmiş, 3 liste").
- Geçmiş ve listeler de profile_id alır (12 ve 21 hazır bulsun).
- Basit görünüm YOK. Tek arayüz.
Debug köprüsüne 'profile' op'u eklemen gerekebilir (dump'a aktif profil + profil listesi).`,
  },
  {
    id: '24', title: '24 Kanal sınırı', file: '24-kanal-siniri.md',
    gate: './gradlew :policy:test :app:assembleDebug',
    brief: `Profil modeline caps: Map<ChannelId, Minutes>. PolicyEngine yeni DenyReason CHANNEL_BUDGET üretir
ve toplam bütçeden ÖNCE kontrol eder; reddin metni hangi sınıra takıldığını söyler.
Ebeveyn ekranında kanal satırında tavan alanı (boş = tavan yok). Tavan kaldırılınca aynı gün açılır.
tavan=0 o kanalı tamamen kapatır. Kanal çıkarılınca tavanı da düşer.`,
  },
  {
    id: '12', title: '12 Kütüphane', file: '12-kutuphane-gecmis-devam-tekrar-izle.md',
    gate: './gradlew :app:assembleDebug :index-room:testDebugUnitTest',
    brief: `İzleme geçmişi + kalıcı konum + feed'de "Tekrar izle" satırı.
- Konum süreç ölümünde kaybolmaz; 10 sn'de bir tek transaction'da yazılır.
- Geçmiş YALNIZ allowlist içindeki videolardan oluşur; kanal çıkarılınca satırları anında kaybolur.
- Bir video bitirilince "tekrar izle"den düşer, geçmişte kalır.
- OTOMATİK OYNATMA YOK (autoplay yerine bu satır var).
- Kalıcılık testi: dump → am force-stop → aç → dump; position aynı olmalı.`,
  },
  {
    id: '20', title: '20 Geçmiş', file: '20-gecmis-sekmesi.md',
    gate: './gradlew :app:assembleDebug',
    brief: `Geçmiş sekmesinin tam ekranı (19'da boş durum iskeleti kurulmuştu).
- "Devam et" bölümü üstte, bitirilmişler altta soluk.
- Satır: küçük thumbnail solda, başlık 2 satır, kanal, "3 gün önce izlendi", ilerleme.
- Tek öğe sil + hepsini temizle (onay diyaloglu). "Geçmişi temizle" bütçeyi SIFIRLAMAZ.
- Boş durum korunur.`,
  },
  {
    id: '21', title: '21 Listeler', file: '21-oynatma-listeleri.md',
    gate: './gradlew :app:assembleDebug',
    brief: `Yerel oynatma listeleri (19'da boş durum iskeleti kurulmuştu).
- Liste oluştur/adlandır/sil, sırala, öğe sil. Aynı video iki kez eklenmez.
- Kuyruk kapıyı ATLAMAZ: her öğe oynatma anında GatedContentSource'dan geçer; sıradaki öğe
  allowlist dışıysa sessizce değil "atlandı" notuyla atlanır.
- Flow'un ui/screens/playlists + ui/components/shared/playlist dosyaları temel alınır; sosyal/
  paylaşım/hesap senkronu çıkarılır.`,
  },
  {
    id: '13', title: '13 Tazelik', file: '13-feed-tazelik-seridi.md',
    gate: './gradlew :app:assembleDebug',
    brief: `Tazelik şeridinin EKSİK kısmı (şerit ve "Yenile" zaten var — ticket'taki "Kısmen yapıldı" notunu oku, yapılmışı tekrar yapma).
- "Yeni videolar" gruplaması: son ziyaretten sonra yayınlananlar ayrı bölüm/işaret.
- Yaş etiketi kuralı ticket 22'deki göreli biçimlendirmeyi kullanır (kendi biçimlendirmeni yazma).`,
  },
  {
    id: '14', title: '14 Duruş', file: '14-kalan-sure-ve-durus-ekrani.md',
    gate: './gradlew :app:assembleDebug',
    brief: `Eksik kısım: duruş/kilit ekranının görsel doğrulaması (rozet ve bütçe durdurması zaten çalışıyor — "Kısmen yapıldı" notunu oku).
- Bütçe dolunca oynatma durur, kilit ekranı çıkar; geri tuşu kilidi açmaz.
- Tek cümle + tek düğme; DenyReason → Türkçe metin eşlemesi (:app DenyTexts.kt, çocuk dili).
- KANIT: bütçeyi debug köprüsüyle düşür (op=budget value=0), kilidin çıktığını ekran görüntüsüyle göster.
- Reddetme asla ağ hatası gibi görünmez.`,
  },
  {
    id: '16', title: '16 Oynatıcı', file: '16-oynatici-hiz-altyazi-ekran.md',
    gate: './gradlew :app:assembleDebug',
    brief: `Hız ZATEN var (görünür 1× hapı, setPlaybackSpeed, oturum boyunca korunuyor) — "Kısmen yapıldı" notunu oku.
Eksik: altyazı aç/kapa + kanal seçimi, "varsayılan açık" tercihi; gerekirse kalite seçimi.
- Altyazı varsa oynatıcıda erişilebilir; yoksa düğme görünmez (devre dışı düğme gösterme).
- Tercih ebeveyn → Görünüm/Oynatıcı ayarlarında.`,
  },
  {
    id: '17', title: '17 Görünüm', file: '17-gorunum-ayarlari.md',
    gate: './gradlew :app:assembleDebug',
    brief: `Dinamik renk opt-in ZATEN var — "Kısmen yapıldı" notunu oku.
Eksik: karanlık mod (sistem/açık/koyu), liste/ızgara (varsayılan liste, normal yoğunluk),
thumbnail kalitesi, veri tasarrufu anahtarı.
- Karanlık mod Flow'un koyu paletini kullanır (references/flow palette dosyaları).
- Her ayar kalıcı ve anında uygulanır; yeniden başlatma istemez.`,
  },
  {
    id: '18', title: '18 Denetim', file: '18-denetim-kaydi-ve-veli-ozeti.md',
    gate: './gradlew :app:assembleDebug',
    brief: `"Bugün" özeti ZATEN var (toplam + kanal başına) — "Kısmen yapıldı" notunu oku.
Eksik: reddedilen denemelerin denetim kaydı (zaman, gerekçe, video/kanal) + ekranı.
- Kayıt cihazda, sınırlı boyutta (son N), çocuğa gösterilmez.
- Kayıt, kapı kararının yan etkisi olarak yazılır — kararı DEĞİŞTİRMEZ (kapı hâlâ tek otorite).`,
  },
  {
    id: '11', title: '11 İmza', file: '11-dagitim-ve-guncelleme-ritmi.md',
    gate: './gradlew :app:assembleRelease',
    brief: `İmzalı APK. Runbook ve F-Droid metadata ZATEN var — "Kısmen yapıldı" notunu oku.
- Keystore repoya GİRMEZ: $HOME altında üretilir, parola ortam değişkeninden okunur
  (signing.gradle.kts env var yoksa release imzalamayı atlar ve bunu loglar).
- Üret: ./gradlew :app:assembleRelease → apksigner verify ile imzayı KANITLA (çıktıyı rapora koy).
- docs/release/signing.md: parmak izi (SHA-256), dosya yolu, parolanın nerede tutulduğu —
  parolanın kendisi YAZILMAZ. İnsanın yapacakları adım adım listelenir.
- Lisans GPL-3.0 (ADR-0005); "or later" ifadesi hiçbir yerde kalmamalı.`,
  },
]

const results = []
for (let i = 0; i < stages.length; i++) {
  const s = stages[i]
  phase(s.title)
  const out = await agent(`${COMMON}

## Görev: ticket ${s.id}

Talimat dosyası: .scratch/eytb-v1/issues/${s.file} — onu birebir uygula.
${s.id === '11' ? '' : 'Ticket içindeki "Kısmen yapıldı" notunu MUTLAKA oku; yapılmış işi tekrar yapma, eksik olanı tamamla.'}

${s.brief}

Bitince kapı: ${s.gate}
Cihazda çalışan bir şey değiştiyse KUR ve kendi gözünle gör (en fazla 2 açılış, 4 ekran görüntüsü),
sayısal kanıtı dump ile al, bitince am force-stop.

Rapor: değişen dosyalar, testler, cihaz kanıtı (ekran görüntüsü yolu + dump), kopyalanan varsa
ATTRIBUTION satırı, ve ticket'ta kapatılmayan tek şey.`,
    { label: `ticket-${s.id}`, phase: s.title, gate: `cd ${REPO} && ${ENV} && ${s.gate}`,
      schema: {
        type: 'object',
        required: ['ticket', 'done', 'changes', 'evidence', 'unclosed'],
        properties: {
          ticket: { type: 'string' },
          done: { type: 'boolean', description: 'Ticket\'ın tüm AC\'si karşılandı mı' },
          changes: { type: 'array', items: { type: 'string' }, description: 'Değişen/eklenen dosya yolları' },
          evidence: { type: 'array', items: { type: 'string' }, description: 'Ekran görüntüsü yolları, dump çıktısı, apksigner sonucu' },
          unclosed: { type: 'string', description: 'Kapatılamayan tek şey; yoksa "yok"' },
          riskiest: { type: 'string', description: 'En riskli dikiş' },
        },
      } })
  results.push({ ticket: s.id, ok: out !== null, out })
  log(`ticket ${s.id}: ${out === null ? 'KAPIDA TAKILDI' : (out.done ? 'bitti' : 'kısmi')}`)
  if (out === null) {
    log(`ticket ${s.id} kapıyı geçemedi — zincir burada duruyor, sonrakiler başlatılmadı`)
    break
  }
}
return { tamamlanan: results.filter(r => r.ok).length, toplam: stages.length, results }
