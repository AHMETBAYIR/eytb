# 23: Profiller — çocuk başına allowlist, süre, pencere, geçmiş

**What to build:** Uygulama birden fazla çocuk için kullanılır (ADR-0006). Her profilin kendi
allowlist'i, günlük süresi, program penceresi, kanal sınırları, geçmişi ve listeleri olur. Tek
ebeveyn PIN'i hepsini yönetir. Tek profil varsa seçim ekranı hiç gösterilmez.

**Blocked by:** 03 (kapı), 05 (allowlist), 08 (bütçe)

**Blocks:** 24, 12, 18, 19, 20, 21

**Status:** ready-for-agent

- [ ] `Profile` modeli: id, ad, sıra, allowlist, bütçe, pencere, kanal sınırları
- [ ] Kullanım `profile_id` ile anahtarlanır; iki profil birbirinin süresini **görmez**
- [ ] **Taşıma:** mevcut kurulum (allowlist, bütçe, pencere, geçmiş kullanım) `default` profiline devredilir — **veri kaybı yok** (ölçülmüş 46 dk korunur)
- [ ] Açılışta seçim ekranı yalnız `profiles.size > 1` ise; tek profilde doğrudan giriş
- [ ] Profil değiştirme: açılış + uygulama içi üst bar; **şifre yok**
- [ ] Profiller arası geçişte o profilin allowlist'i, bütçesi, penceresi **anında** etkin olur (motor yeniden kurulur)
- [ ] Ebeveyn ekranı: profil ekle / yeniden adlandır / sırala / sil
- [ ] Silme onay diyaloğu **sayıyla**: "34 sa 12 dk kullanım, 118 geçmiş kaydı, 3 liste silinecek"
- [ ] `:policy` testleri: iki profil ayrı bütçe, ayrı allowlist, ayrı pencere; biri diğerini etkilemez
- [ ] Geçmiş/listeler de `profile_id` alır (12 ve 21 bu alanı hazır bulur)
- [ ] **Basit görünüm YOK** — tek arayüz, normal yoğunluk
