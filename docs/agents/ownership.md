# Ajan yazma kümesi beyanı (şablon)

Her ajan brief'ine bu blok **aynen** kopyalanır ve doldurulur. Amaç: sahipliği her dispatch'te
yeniden karar etmeyi bitirmek. Gerekçe ve ölçüm: `docs/research/agent-concurrency.md`.

```markdown
## Yazma kümesi (beyan)

Yazacağım dosyalar (bunun dışına yazarsam iş geçersiz):
- <yol>
- <yol>

Salt-okunur (okurum, yazmam):
- <yol>

Kilit alacağım hub dosyalar (`tools/locks.sh acquire <yol> --owner <ad>`):
- <yol>            # yok ise: yok

İzolasyon: aynı ağaç | worktree        # hub dosyaya yazıyorsam worktree
Bittiğinde ağaç: YEŞİL                 # son işim ./gradlew ... ; kırmızı bitirirsem iş gelmez
```

## Kurallar

1. **Beyan dışına yazmak ihlaldir**, "küçük bir düzeltme" de dahil. Gerekçe: `49c5c88` — yarım
   dosya yanlış commit'e süpürüldü; sonradan `git add -A` yasağı geldi (`AGENTS.md:100`).
2. **Hub dosya = worktree.** Bugün hub: `app/src/main/kotlin/dev/eytb/AppContainer.kt` (1873 satır,
   19 bölüm, commit'lerin %21,6'sında). Ticket 64 bölene kadar worktree; bölündükten sonra ilgili
   holder dosyası normal dosya sayılır.
3. **Kilit doluysa bekleme, worktree'ye geç.** `tools/locks.sh acquire` çıkış **2** dönerse bu
   "başkası yazıyor" demektir; bekleme yok — kilit, worktree kararının girdisidir.
4. **Kilit bırakılır** (`release --owner <ad>`), ajan bittiğinde. Bayat kilit (TTL 3 saat) devralınır
   ve uyarı verir; "kilit kaldı" diye iş durmaz.
5. **Orkestratör ajan çalışırken `git add -A` kullanmaz** ve commit öncesi `git status --short`
   çıktısını yukarıdaki yazma kümesiyle karşılaştırır. Beyan dışı dosya varsa commit atılmaz.

## Neden "beyan" ve neden "kilit" tek başına yetmiyor

- Kilit **zorlayıcı değil**: `acquire` çağırmayan ajanı kimse durdurmaz.
- Kilit **dosya granülerliğinde**: iki ajan aynı dosyanın farklı bölümünü düzenlese de biri bekler.
  Bu bilinçli (yavaş ama doğru) — dosyayı bölmek asıl çözüm (ticket 64).
- İkisi de **arayüz kaymasını** görmez: A `PlaybackRuntime` imzasını değiştirir, B eski imzayla
  çağırır → metinsel birleşme temiz, ağaç kırmızı. Tek savunma entegre ağaçta koşulan kapı
  (ticket 66).
