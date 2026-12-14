# 55: TV — chrome (çekmece) + Flow D-pad katmanı + manifest

**Status:** ready-for-agent · **Blocked by:** ADR-0011 (kaydedildi)

## Ne

1. **Üçüncü chrome varyantı**: `usesNavigationRail()` yanında `usesTvDrawer()`; TV'de
   `androidx.tv.material3.NavigationDrawer` — 5 hedef + `Ebeveyn` kilit rozeti görünür.
   Telefon/tablet düzeni değişmez (tek `content()` çağrı yeri korunur).
2. **Flow D-pad katmanı kopyala (337 satır, GPL-3.0)**: `FlowDpadFocus.kt` (207),
   `DpadReadThrough.kt` (98), `SettingsDpadFocus.kt` (32) → `app/.../ui/flow/ui/components/shared/`;
   kaynak+lisans başlığı, `docs/ATTRIBUTION.md`'ye **üç satır**, Flow commit `1ee128f`.
3. **Manifest**: `LEANBACK_LAUNCHER` intent filter, `uses-feature leanback required="false"`,
   `uses-feature touchscreen required="false"`, `banner` (320×180).
4. Debug op `op tv on|off` → `LocalDpadNavigation` + `state.json`'da `tvMode`.

## Kabul

- [ ] `LocalDpadNavigation = false` iken **hiçbir görsel değişiklik yok** (telefon regresyonu)
- [ ] `op tv on` + `input keyevent DPAD_*`: odaklı kart 1.05 ölçek, `MENU` satır menüsü,
      oynatıcıdan dönüşte **aynı kart** odaklanır
- [ ] `aapt2 dump badging`: `leanback` kategorisi + banner görünür; **APK telefona kurulmaya devam eder**
- [ ] Odak hiç kaybolmuyor: 20 kart gezinildiğinde her adımda `state.json`'da `focusedKey` dolu
