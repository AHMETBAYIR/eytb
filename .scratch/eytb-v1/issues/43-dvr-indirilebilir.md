# 43: DVR kaydı indirilebilsin

**What to build:** Yayını bitmiş canlı yayının **DVR** kaydı indirilebilsin.

**Status:** ready-for-agent

## Bugün

- Canlı yayın: indirilemez (doğru — akış bitmez)
- **DVR (yayın bitti)**: `POST_LIVE_STREAM` → DVR DASH üreticisi çalışıyor, **ama indirilemiyor**:
  indirici aralıklı (`Range`) indirme yapıyor, DVR manifesti aynı hattan geçmiyor. Ticket 37'nin
  raporu bunu açıkça "not working" olarak yazdı.

## Neden gerekli

Çocuğun "yarın çevrimdışı izleyeceğim" dediği şey genelde **kaçırdığı canlı yayın**: ders, maç,
etkinlik. İndirilemezse o ihtiyaç hiç karşılanmıyor.

## Kurallar

- DVR = normal video (ADR sonrası net): seek var, indirme **var**, `CANLI` rozeti **yok**.
- İndirme yolu bugünkü hattı kullanır; DVR manifesti zaten **tek `Representation`** üretiyor,
  paralel indirme ve mux aynı şekilde çalışmalı.
- Canlı (bitmemiş) yayında indirme **hâlâ yok**.

## Kabul

- [ ] Bitmiş bir yayının VOD kimliğiyle indirme **çalışıyor** (dosya oynuyor, ses var)
- [ ] Bitmemiş canlıda indirme düğmesi **yok**
- [ ] Test: DVR manifestiyle `DownloadSpec` üretimi + "canlıda indirme yok" testi
- [ ] Cihaz kanıtı: bir DVR indirmesi tamamlanmış, satır `DONE`, dosya boyu > 0
