# 17: Görünüm — karanlık mod, liste/ızgara, veri tasarrufu

**What to build:** Ucuz ve risksiz görünüm tercihleri: karanlık mod (sistemle uyumlu), feed yoğunluğu (liste/ızgara), thumbnail kalitesi ve veri tasarrufu.

**Blocked by:** 07 (feed)

**Status:** ready-for-agent

**Kısmen yapıldı:** Kısmen: dinamik renk opt-in anahtarı var (ebeveyn → Görünüm, varsayılan kapalı). Eksik: karanlık mod (sistem/açık/koyu), liste/ızgara, thumbnail kalitesi, veri tasarrufu.

- [ ] Karanlık mod: sistem / açık / koyu üç seçenek
- [ ] Feed liste veya ızgara; varsayılan **liste**, normal istemci yoğunluğu
- [ ] Thumbnail kalitesi (düşük/orta/yüksek) ve veri tasarrufu anahtarı
- [ ] Veri tasarrufu açıkken oynatma için düşük çözünürlük sınırı uygulanır
- [ ] Tercihler kalıcı ve `ParentStore`'da; çocuk modunda **değiştirilemez** (veli ayarı)
