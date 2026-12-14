# İndirme bir **iz demetidir**; mux yok

Bir indirme, tek bir MP4 değil, **1..N iz** (video, ses) ve bunları anlatan bir kayıttır.
Oynatma, izleri yerel dosyalardan birleştirir. Mux adımı kaldırılır.

## Neden

1. **Kodek/konteyner uyuşmazlığı gerçek**: YouTube DVR'i `webm` (VP9/Opus) veriyor; mux hattımız
   MP4 istiyor. Ölçüldü: 5 bitmiş yayında 5 `vp9`, **0 `avc1`**. Mux, bu içeriği hiç indiremiyordu.
2. **Mux bir hata kaynağıydı.** `MP4_VIDEO` kuralı yüzünden indirme düğmesi yalan söylüyordu
   ("indirilebilir" deyip reddetmek). Tek dosya zorlamak, her yeni kodek için yeni bir istisna ister.
3. **Yeniden kodlama yasak**: VP9→H.264 dönüştürmek kalite kaybı ve cihazda pahalı. Yerel Matroska
   muxer'ı eklemek APK'yı büyütür ve yeni bir bakım yükü getirir.
4. **Platform zaten yapıyor**: ExoPlayer `MergingMediaSource` ile iki yerel dosyayı tek akış gibi
   oynatır; cihazda `vp9` çözücüsü var (`c2.qti.vp9.decoder`).

## Karar

- İndirme kaydı: `tracks[]` (rol: VIDEO | AUDIO, konteyner, yol, boyut) + video kimliği + seçenek kimliği.
- **Mux adımı yok.** Tek izli indirme (progressive) tek dosyadır; çok izli indirme N dosyadır.
- Alan hesabı ve silme **izlerin toplamı** üzerinden yapılır; tek dosya varsayımı kalkar.
- Oynatma: N=1 → doğrudan; N>1 → `MergingMediaSource`.
- Ön kontrol (yer/boyut) tahmini **toplam** üzerinden yapılır; hâlâ ilk bayttan önce.

## Consequences

- Mevcut indirmeler (tek MP4) çalışmaya devam eder: `tracks` tek elemanlı okunur.
- "Dosyayı dışa aktar/paylaş" özelliği bu modelle **tek dosya** değildir; özellik yok, olursa
  birleştirme gerekir (kabul edilen sınır).
- İndirme seçenekleri (ticket 33) doğal olarak bu modele oturur: `VIDEO_AUDIO` (iki iz) ve
  `AUDIO` (tek iz).
- Bozuk dosya riski azalır: mux hiç denenmediği için "yarım mux" durumu olamaz.
