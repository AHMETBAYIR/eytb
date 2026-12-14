# 38: Yatayda kompakt sekmeler — daha küçük, daha kompakt gezinme

**What to build:** Cihaz yatayken alt sekmeler **kompaktlaşsın**. Ürün sahibi notu: *"later smaller and
compacter ui on landscape on tabs"*. Bu ticket bilinçli olarak **sonraya** bırakıldı (kayıt amaçlı).

**Blocked by:** 34 (yatay ızgara), 19 (sekmeler)

**Status:** done

**Tamamlandı (ticket 38, cihazda doğrulandı):** karar `app/…/EytbPaneScaffold.kt`'de ve
**yalnız ölçülen genişliğe** bakıyor (`BoxWithConstraints.maxWidth`), yönelime değil. Eşik
600 dp = `WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND` ve ticket 34'ün ızgara sınırıyla
**aynı** sabit (`WidthClassMediumLowerBound`); yeni sayı uydurulmadı. ≥600 dp'de solda ray
(80 dp, `EytbMetrics.NavigationRailWidth`) + alt çubuk yok, <600 dp'de bugünkü alt çubuk.
Beş hedef ve `Ebeveyn` kilit ikonu ray üzerinde de aynı (`EytbTabIcon` tek kaynak); dokunma
hedefi 80 × ≥56 dp, 48 dp tabanının altına inmiyor. Döndürme: `content()` tek çağrı yerinde
olduğu için `remember`/`rememberSaveable` grubu yeniden kurulmuyor — dikey→yatay→dikey
turunda kaydırma konumu birebir aynı kaldı. Kanıt: `reports/ticket-38/` (4 ekran görüntüsü +
`uiautomator dump` karşılaştırması), `docs/ATTRIBUTION.md` (Ticket 38 tablosu).

## Neden gerekli

Yatayda **dikey alan kıt**: alt çubuk ~80 dp yer kaplıyor ve ızgaranın iki satırını yiyor. Dikeyde
sorun değil; yatayda doğrudan içerik kaybı.

## Seçenekler

| | Ne | Bedeli |
|---|---|---|
**(a) Yanda gezinme rayı** (`NavigationRail`) ≥600 dp genişlikte | Alt çubuk tamamen kalkar, ikonlar solda dikey; dikey alan içeriğe kalır | Alışkanlık değişimi; tek elle erişim zorlaşır (ama yatayda zaten iki elle tutulur) |
**(b) Kompakt alt çubuk** | Yalnız ikon, etiket yok, yükseklik ~56 dp | Erişim aynı, kazanç küçük (~24 dp) |
**(c) Bırak olduğu gibi** | — | Yatayda 2 satır kayıp |

➡️ **Öneri: (a)** — yatayda ray, dikeyde alt çubuk. Platformun kendi deseni, ve Flow bunu
`PaneScaffoldDirective` ile zaten yapıyor.

## Kopyalanacak (ADR-0005)

`references/flow/.../ui/components/layout/FlowPaneScaffold.kt` (52 satır) — `WindowSizeClass` +
`PaneScaffoldDirective` ile "alt çubuk mu, ray mı" kararı; kitabın menteşe (foldable) durumu da
hesaba katılıyor.

## Kabul (yapıldığında)

- [x] ≥600 dp genişlikte **gezinme rayı**, altında değil yanında; dikeyde alt çubuk
- [x] Beş hedef korunur: İzle · Kanallar · Geçmiş · Listeler · Ebeveyn
- [x] Ray **dar** (72–80 dp), etiketler ray üzerinde küçük; dokunma hedefi **48 dp altına inmez**
- [x] Aktif hedef göstergesi (pill) korunur; pill `primaryContainer`, zemin `colorScheme.surface`
  (bu paletin koyu yüzeyi `#1D1D1D` — alt çubuğun **aynı** zemini; `#303030` sabitlenmedi, yoksa ray
  yanındaki çubuktan farklı bir koyu olurdu)
- [x] Ebeveyn kilidi rozeti (kilit ikonu) ray üzerinde de görünür
- [x] Döndürmede geçiş **ani** olur, kaydırma konumu ve açık ekran korunur
- [x] Yatayda içerik alanı gerçekten büyür (ölçüm: aynı ekranda görünen kart sayısı artar)

## Not

Bu ticket küçük ama **dokunma hedefi** kuralıyla çelişme riski taşıyor: "kompakt" demek "küçük
dokunma hedefi" demek değil. 48 dp tabanı korunmadan yapılırsa geri alınır.
