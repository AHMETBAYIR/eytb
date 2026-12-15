# Arka planda oynatma düğmesi — yalnız ses

Bu ADR, `AGENTS.md`'deki **"Arka planda ses yok"** değişmezini değiştirir. Değişmez bu
değişikliği öngörüyordu ("İleride 'arka planda oynat' düğmesi `backgroundPlaybackAllowed`
bayrağını açar (ticket 32)") ama bugünkü davranış hâlâ bu yasaktır. `AGENTS.md`, özellik yayına
girdiğinde (0.3.0) güncellenecek; bu ADR ile birlikte değil.

## Bağlam

Bugün oynatma iki yoldan durur: (1) oynatıcı ekranından çıkış → `ACTION_STOP`; (2) uygulamanın
tümü arka plana düşmesi → `ProcessLifecycleOwner.onStop` → `ACTION_STOP`; ikisinde de bildirim
kalkar. Ticket 32 bu kararı isteğe bağlı yapmayı, kalıcı `backgroundPlaybackAllowed` bayrağı
varsayımıyla fotoğraflamıştı. Ürün sahibi kararı o fotoğraftan farklıdır: arka planda oynatma
**yalnız ses**tir ve **oynatma başına** açılır.

## Karar

- Oynatıcıda bir **düğme** vardır.
- **Basılmadığında** bugünkü davranış aynen sürer: oynatıcıdan çıkmak oynatmayı durdurur,
  bildirim kalkar.
- **Basıldığında** görüntü bırakılır, **yalnız ses** çalar; oynatıcıdan çıkınca veya ekran
  kapanınca ses çalmaya devam eder. Bildirimde **duraklat** ve **durdur** bulunur.
- Düğmeye **tekrar basıldığında** aynı videonun görüntüsü geri gelir.
- Süre **günlük bütçeye sayılır**; bütçe veya program penceresi bittiğinde oynatma durur ve
  bildirim kalkar.
- Video bitince oynatma durur; **otomatik oynatma yoktur**.
- Düğme **oynatma başına**dır, kalıcı değildir: her video için yeniden basılır.

## Açık uygulama detayları (ticket 84)

- Yalnız sesin teknik biçimi (video izini hiç almamak mı, görüntüyü kapatmak mı?) ve düğmenin
  etiketi/simgesi.
- Bildirimin tam içeriği ve simgeleri.
- Ekran kapalıyken/kilidi açıkken düğmeye tekrar basma ve görüntünün geri gelmesi akışı.
- Bütçe göstergesinde arka plandaki sesin nasıl görüneceği.

## Consequences

- `AGENTS.md`'nin "Arka planda ses yok" maddesi özellik sevk edildiğinde yeniden yazılır;
  Media3 tuzakları (komuttan sonra denetleyiciyi bırakma, özel komutu `onConnect`'te ilan etme)
  geçerli kalır.
- Eski ticket 32'nin **kalıcı** `backgroundPlaybackAllowed` varsayımı geçersizdir; uygulama
  ticket 84'tür.
- Arka planda çalan ses günlük bütçeye yazılır; bütçe/pencere bitince bildirim dahil her şey
  durur.
- 0.3.0'da, ilk paylaşılan sürümden (0.2.0) sonra çıkar. Cihazda kanıt zorunludur: ekran
  kapalı oynatma ve bütçe bitince durma. Kanıt yoksa "tamam" denmez.
