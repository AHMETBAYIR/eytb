package dev.eytb

/**
 * Release'te **StrictMode yok**: bu aynı adlı nesne `debug` varyantındaki
 * `DebugStrictMode` ile **imza aynı** olmak zorunda (aynı desen: `Offline`, `ParentSeed`),
 * ama gövdesi boş.
 *
 * Gerekçe: `detectDiskWrites`/`detectDiskReads` her disk çağrısında yığın izi toplar;
 * bu bir teşhis aracıdır, ürünün çalışma zamanı maliyeti olmamalı. Parite #15'in ölçümü
 * debug APK'sında yapılıyor, release'e hiçbir denetim kodu girmiyor.
 */
internal object DebugStrictMode {
    fun enable() = Unit
}
