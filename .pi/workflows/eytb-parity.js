export const meta = {
  name: 'eytb-parity',
  description: 'Her özellik için bizim kodu Flow/NewPipe/LibreTube ile satır satır karşılaştır, farkları kanıtla ve düzeltme listesi çıkar',
  whenToUse: 'eytb bir özellikte tuhaf davrandığında ya da upstream ile hizalanmak istendiğinde: paralel salt-okunur denetim + önceliklendirilmiş düzeltme planı.',
  phases: [
    { title: 'Denetim', detail: '8 alan, 8 paralel denetçi (salt-okunur)' },
    { title: 'Sentez', detail: 'bulguları tek öncelikli listeye indirger' },
  ],
}

const REPO = '/data/data/com.termux/files/home/Projects/eytb'

const RULES = `
Depo: ${REPO} — Kotlin/Compose Android, GPL-3.0.

SEN SALT-OKUNUR BİR DENETÇİSİN. Kod yazmıyorsun, derlemiyorsun, cihaza dokunmuyorsun.

YASAK:
- Hiçbir kaynak dosyayı değiştirme (tek istisna: sana verilen rapor dosyası).
- adb / am / screencap YOK.
- git commit YOK.

Kaynaklar:
- Bizim kod: ${REPO}/app, policy, gate, auth, data-index, index-room, data-extractor, playback, download
- Flow:    ${REPO}/references/flow
- NewPipe: ${REPO}/references/newpipe
- LibreTube: ${REPO}/references/libretube
- Kararlar: AGENTS.md, docs/adr/*.md (0001 kapı, 0003 arama, 0005 kopyalama, 0006 profiller)

YÖNTEM — kanıt zorunlu:
Her bulgu için **iki tarafı da** dosya:satır ile göster: bizimki ve upstream. "Şöyle olsa daha iyi" demek yasak;
"Flow X.kt:120 şunu yapıyor, biz Y.kt:88 farklı yapıyoruz, sonucu Z" demek zorunlu.

ARANACAK ŞEYLER (sırayla):
1. **Hata**: bizim kodda upstream'de olmayan bir kırılganlık (null, indeks, yaşam döngüsü, yarış)
2. **Eksik davranış**: upstream'in yaptığı ama bizim atladığımız adım
3. **Farklı ama meşru**: ADR'ler yüzünden bilinçli sapma — bunu **bulgu sayma**, "meşru sapma" diye işaretle
4. **Kopyalanabilir kod**: upstream'de bizimkinden iyi yazılmış bir blok (dosya + satır aralığı)

RAPOR: ${REPO}/docs/parity/<alan>.md (bu dosyayı oluştur).
Biçim: her bulgu için
  ### baslik  · AGIRLIK (kritik/orta/kucuk)
  - biz: 'yol:satır' — ne yapıyor
  - upstream: 'yol:satır' — ne yapıyor
  - fark: tek cümle
  - öneri: tek cümle (kopyalanacaksa kaynak aralığı)
`

const areas = [
  {
    id: 'player-core',
    title: 'Oynatıcı çekirdeği',
    ours: 'app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt, playback/src/main/kotlin/dev/eytb/playback/**',
    upstream: 'flow/.../ui/screens/player/**, flow/.../player/EnhancedPlayerManager.kt, libretube/.../services/OnlinePlayerService.kt, newpipe/.../player/**',
    focus: 'hazırlama · konum · hız · parça seçimi (altyazı/ses/kalite) · yeniden hazırlama · yaşam döngüsü. Altyazı açmak ÇÖKÜYOR (kullanıcı bildirdi) — upstream bunu nasıl kırılmaz yapıyor?',
  },
  {
    id: 'player-ui',
    title: 'Oynatıcı arayüzü (kopyalanmış)',
    ours: 'app/src/main/kotlin/dev/eytb/ui/flow/ui/components/videoplayer/**',
    upstream: 'flow/.../ui/components/videoplayer/**',
    focus: 'Kopyalarken neyi bozduk? Eksik çağrı, yanlış varsayılan, çalışmayan jest. Satır satır diff: bizim kopya ile Flow orijinali arasındaki davranış farkları.',
  },
  {
    id: 'feed-cards',
    title: 'Feed ve kartlar',
    ours: 'app/.../EytbRoot.kt (ChildFeed), app/.../ui/flow/.../card/**, eventContinueWatchingShelf',
    upstream: 'flow/.../ui/screens/home/**, flow/.../ui/components/shared/card/**, libretube/.../ui/**',
    focus: 'Kaydırma performansı, parça anahtarları, boş/hata durumları, ilerleme çubuğu, ölçü hataları.',
  },
  {
    id: 'search',
    title: 'Arama',
    ours: 'app/.../SearchScreen.kt, index-room/**/VideoSearch.kt, data-index/**',
    upstream: 'newpipe/.../local/search/**, libretube/.../ui/screens/SearchScreen.kt',
    focus: 'Sorgu kuralları, vurgulama, boş/hata durumu, klavye davranışı, sonuç sıralaması, FTS4 kullanımı.',
  },
  {
    id: 'downloads',
    title: 'İndirme',
    ours: 'download/src/main/kotlin/dev/eytb/download/**, app/.../DownloadsScreen.kt, app/.../DownloadRows.kt',
    upstream: 'newpipe/.../downloader/**, libretube/.../download/**, libretube/.../ui/dialogs/Download*.kt',
    focus: 'İndirme durumu kalıcılığı, yeniden deneme, iptal, muxlama, depolama hataları, eşzamanlılık.',
  },
  {
    id: 'library',
    title: 'Geçmiş · listeler · kanallar',
    ours: 'app/.../HistoryTab.kt, app/.../PlaylistsTab.kt (varsa), app/.../ChannelsTab.kt, app/.../SqliteWatchJournal.kt',
    upstream: 'newpipe/.../local/**, libretube/.../ui/screens/library/**, flow/.../ui/components/home/ContinueWatchingShelf.kt',
    focus: 'Konum kaydı sıklığı, silme davranışı, sıralama, sanal liste anahtarları.',
  },
  {
    id: 'persistence',
    title: 'Kalıcılık ve şemalar',
    ours: 'index-room/src/main/kotlin/dev/eytb/index/room/**, app/.../SqliteBudgetJournal.kt, app/.../ParentStore.kt',
    upstream: 'newpipe/.../database/**, libretube/.../database/**',
    focus: 'Migration güvenliği, indeksler, işlem sınırları, yarış koşulları, WAL kullanımı, veri kaybı riski.',
  },
  {
    id: 'lifecycle',
    title: 'Yaşam döngüsü ve servis',
    ours: 'app/.../EytbApplication.kt, app/.../MainActivity.kt, playback/.../PlaybackService.kt',
    upstream: 'libretube/.../services/**, newpipe/.../player/PlayerService.java, flow/.../playback/**',
    focus: 'Döndürme, arka plan, süreç ölümü, servis başlatma/durdurma, foreground bildirim, kulaklık olayları, ses odağı.',
  },
]

phase('Denetim')
const audits = await parallel(areas.map(a => () => agent(`${RULES}

## Alan: ${a.title}

Bizim dosyalar: ${a.ours}
Upstream karşılıkları: ${a.upstream}

**Odak:** ${a.focus}

Rapor dosyan: ${REPO}/docs/parity/${a.id}.md`,
  { label: `audit:${a.id}`, phase: 'Denetim', schema: {
    type: 'object',
    required: ['area', 'reportPath', 'findings', 'legitDeviations', 'coverage'],
    properties: {
      area: { type: 'string' },
      reportPath: { type: 'string' },
      findings: {
        type: 'array',
        items: {
          type: 'object',
          required: ['title', 'severity', 'ours', 'upstream', 'diff', 'fix'],
          properties: {
            title: { type: 'string' },
            severity: { type: 'string', enum: ['kritik', 'orta', 'kucuk'] },
            ours: { type: 'string', description: 'yol:satır + ne yapıyor' },
            upstream: { type: 'string', description: 'yol:satır + ne yapıyor' },
            diff: { type: 'string' },
            fix: { type: 'string', description: 'kopyalanacaksa kaynak satır aralığı' },
          },
        },
      },
      legitDeviations: { type: 'array', items: { type: 'string' }, description: 'ADR yüzünden bilinçli farklar (bulgu değil)' },
      coverage: { type: 'string', description: 'neye bakmadın / neyi doğrulayamadın' },
    },
  } })))

const ok = audits.filter(Boolean)
log(`${ok.length}/${areas.length} alan denetlendi`)

phase('Sentez')
const summary = await agent(`${RULES}

## Görev: sentez

${ok.length} denetçi raporu hazır (${ok.map(a => a.area).join(' · ')}). Raporlar: docs/parity/*.md.

Bulgular (JSON):
${JSON.stringify(ok.map(a => ({ area: a.area, findings: a.findings })), null, 1).slice(0, 60000)}

Yap: **tek öncelikli düzeltme planı** çıkar. Kurallar:
- Aynı hatayı birden çok alan bildirdiyse **tekrarları birleştir** (kök neden aynıysa tek madde).
- Sıralama: *kullanıcıyı fiilen etkileyen* → *veri kaybı riski* → *bakım/okunabilirlik*.
- Her madde için: tek satır ne yapılacak + hangi dosyalar + kopyalanacaksa kaynak + tahmini büyüklük (S/M/L).
- **İlk 5 madde** en fazla; gerisini "sonra" listesine koy.
- Meşru sapmaları (ADR kaynaklı) plana koyma.

Yaz: ${REPO}/docs/parity/PLAN.md ve özeti dön.`,
  { label: 'synthesis', phase: 'Sentez' })

return { denetlenen: ok.length, planPath: `${REPO}/docs/parity/PLAN.md`, ozet: summary }