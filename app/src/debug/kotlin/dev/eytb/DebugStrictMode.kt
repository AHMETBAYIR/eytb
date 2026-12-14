package dev.eytb

import android.os.StrictMode
import android.util.Log

/**
 * **DEBUG ONLY — bu dosya `app/src/debug` altında; release'te hiç derlenmez.**
 *
 * Parite #15'in ölçüsü: "açılışta disk işi ana thread'den çıktı" iddiası bir yorum değil,
 * `StrictMode` ihlali. `detectDiskReads` + `detectDiskWrites` ana thread'de diske dokunan
 * her çağrıyı `StrictMode` etiketiyle logcat'e yazar; ihlal yoksa satır da yok.
 *
 * Release'in aynı adlı nesnesi (`app/src/release/kotlin/dev/eytb/DebugStrictMode.kt`)
 * gövdesi boş: çalışma zamanı denetimi ürünle birlikte **sevk edilmiyor** (her disk
 * çağrısında yığın izi toplamak ucuz değil).
 */
internal object DebugStrictMode {

    /**
     * Politika **süreç ömrü boyunca** açık — yalnız açılış için açıp kapatmak, ilk kare
     * sonrasındaki 10 saniyelik yazımı (parite #15'in ikinci yarısı) ölçüsüz bırakırdı.
     */
    fun enable() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .penaltyLog()
                .build(),
        )
        // İşaret satırı: "ihlal yok" ile "politika kapalı" ayırt edilebilsin diye.
        Log.i(TAG, "StrictMode açık: detectDiskReads + detectDiskWrites (yalnız debug)")
    }

    const val TAG = "EytbStrict"
}
