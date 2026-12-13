# 38: Yatayda kompakt sekmeler — daha küçük, daha kompakt gezinme

**What to build:** Cihaz yatayken alt sekmeler **kompaktlaşsın**. Ürün sahibi notu: *"later smaller and
compacter ui on landscape on tabs"*. Bu ticket bilinçli olarak **sonraya** bırakıldı (kayıt amaçlı).

**Blocked by:** 34 (yatay ızgara), 19 (sekmeler)

**Status:** backlog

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

- [ ] ≥600 dp genişlikte **gezinme rayı**, altında değil yanında; dikeyde alt çubuk
- [ ] Beş hedef korunur: İzle · Kanallar · Geçmiş · Listeler · Ebeveyn
- [ ] Ray **dar** (72–80 dp), etiketler ray üzerinde küçük; dokunma hedefi **48 dp altına inmez**
- [ ] Aktif hedef göstergesi (pill) korunur; koyu temada `#303030` zemin, primary vurgu
- [ ] Ebeveyn kilidi rozeti (kilit ikonu) ray üzerinde de görünür
- [ ] Döndürmede geçiş **ani** olur, kaydırma konumu ve açık ekran korunur
- [ ] Yatayda içerik alanı gerçekten büyür (ölçüm: aynı ekranda görünen kart sayısı artar)

## Not

Bu ticket küçük ama **dokunma hedefi** kuralıyla çelişme riski taşıyor: "kompakt" demek "küçük
dokunma hedefi" demek değil. 48 dp tabanı korunmadan yapılırsa geri alınır.
