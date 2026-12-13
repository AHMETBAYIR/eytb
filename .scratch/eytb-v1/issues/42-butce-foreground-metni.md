# 42: Bütçe "uygulama açıkken sayılır" — veliye söyle

**What to build:** Veli ekranındaki **günlük bütçe** alanının altına tek satır açıklama.

**Status:** ready-for-agent

## Neden

Ölçüldü (`SessionAccountant.SessionState.counting`): bütçe **`foreground || audioPlaying`**
sayıyor. Yani duraklatmak bütçeyi durdurmuyor; feed'de gezinmek de sayılıyor (kanal hanesine
yazılmıyor ama günlük bütçeden düşüyor).

Bu **doğru karar** (aksi halde videoyu duraklatıp uygulamada kalmak bedava olurdu) ama
**sürpriz olmamalı**: veli "40 dakika harcandı" rakamını gördüğünde nedenini anlamalı.

## Metin (tek satır, bütçe alanının altında)

> **Uygulama açıkken geçen süre sayılır** — duraklatmak süreyi durdurmaz.

## Kabul

- [ ] Metin bütçe alanının hemen altında, ikincil renkte, iki satırı geçmiyor
- [ ] Ebeveyn oturumu açıkken görünür (çocuk modunda değil)
- [ ] Metin sabit: `ParentTexts` ya da benzeri tek yerde (iki ekranda iki farklı cümle olmaz)
- [ ] Ekran görüntüsü: bütçe alanı + açıklama
