# 09: İndirme

**What to build:** Çocuk bir videoyu tek dokunuşla indirir, ilerlemesini görür, ve ağ olmadan izler. Tablet dolarsa silebilir.

**Blocked by:** 07 (oynatma var)

**Status:** ready-for-agent

- [ ] Tek dokunuşla indirme başlar; ilerleme görünür
- [ ] İndirme arka planda sürer ve bildirimde görünür (foreground service, `dataSync`)
- [ ] İndirilen video ağ olmadan oynatılır
- [ ] İndirilen video silinebilir
- [ ] Ses ve video ayrı DASH akışlarından geliyorsa birleştirme yapılır ve sonuç oynatılabilir olur
- [ ] Depolama, uygulamaya özel harici dizinde tutulur; depolama izni istenmez
- [ ] İndirme yalnızca allowlist'teki kanalların videoları için başlatılabilir
