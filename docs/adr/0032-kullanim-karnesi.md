# Kullanım karnesi — kanal bazlı son 7 gün

## Bağlam

Ebeveyne "çocuk ne izliyor / hangi kanala ne kadar süre gitti?" sorusunun cevabı yoktu.
Bütçe defteri (`SqliteBudgetJournal`) zaten `(profile, cycle_start_ms, channel, minutes)`
satırları tutuyor — gerçek yazılan süre.

## Karar

- `SqliteBudgetJournal.usageSince(profile, sinceMs)`: tek SELECT, `cycle_start_ms >= sinceMs`
  satırları (`UsageRow(cycleStartMs, channel, minutes)`) — karar girdisi değil, rapor okuması.
- `AppContainer.usageReport(days = 7)`: aktif profilin son 7 günü (politika yerel gününden
  başlayarak `days-1` gün geri; `clock.zone` ile epoch ms), defter satırları →
  `buildUsageReport`.
- `UsageReport.kt` (saf, JVM testli): aynı kanal birden çok döngüde toplanır; sıra dakika
  azalan, eşitlikte kanal adı; en fazla `maxRows = 6` satır; `fraction = dakika / en yüksek`
  (en uzun çubuk 1.0); sıfır/negatif yok sayılır; adı bilinmeyen kanalda ham `UC…` değil
  `kanal` yazılır. `usageTotalMinutes` yardımcı.
- `ParentScreen`: "Kullanım karnesi" kartı (Günlük süre kartının altında): her kanal için ad +
  `N dk` + yatay çubuk (surfaceVariant ray içinde primary dolgu, `fillMaxWidth(fraction)`);
  boşsa "Henüz izleme yok…" mesajı. Not: feed'de gezinme ve arka plan sesi toplamda vardır,
  kanal dağılımında yoktur (kanal kimliği bilinmez) — metin bunu söyler.

## Test

`UsageReportTest` 3: döngüler arası toplama + azalan sıra + `fraction` değerleri;
`maxRows` sınırı + 0/negatif yok sayma + `usageTotalMinutes`; bilinmeyen adda "kanal" +
boş liste. `:app:assembleDebug` yeşil.
