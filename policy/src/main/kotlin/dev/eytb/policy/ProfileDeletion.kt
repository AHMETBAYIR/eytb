package dev.eytb.policy

/**
 * **Profil silme kararı** (ticket 44) — kural saf katmanda, tek yerde.
 *
 * Kalan **tek** profil silinemez: her çocuk bir profile sahip olmak zorunda ve "profil yok"
 * durumu hiçbir kuralın ifade edemediği bir hâl (`PolicyEngine` bir profile bağlı kurulur).
 * Son profili silmek, üstelik, kayıtlı kurulumu "her şey sıfırlandı" gibi gösterirdi.
 *
 * Neden burada, arayüzde değil: silmenin **birden fazla giriş yolu** var — ebeveyn ekranı ve
 * debug köprüsü (`op profile-delete`), ileride içe aktarma. Kural düğmenin `enabled`'ında
 * yaşasaydı ikinci yol onu **atlar**; bu depoda kapıyı atlayan yol bir bug'dır (ADR-0001'in
 * aynı mantığı). Karar burada durunca her çağıran aynı cevabı alıyor ve ret **istisna değil**,
 * dönüş değeri: istisna, çağıranın `try`'ı unuttuğu yerde sessizce yutulur.
 *
 * Gerekçe metni **burada değil**: `:policy` metinsiz kalır (ret cümleleri `:app`'te tek
 * yerde — `ProfileDeleteText.kt`).
 */
sealed interface ProfileDeletion {

    /** Kararın konusu olan profil. */
    val id: ProfileId

    /** Silinebilir: en az bir profil **kalıyor**. */
    data class Allowed(override val id: ProfileId) : ProfileDeletion

    /** Kalan **tek** profil: reddedildi, hiçbir şey yazılmadı. */
    data class RefusedLastProfile(override val id: ProfileId) : ProfileDeletion

    /** Böyle bir profil yok: silinecek bir şey yok (fail-closed, sessiz başarı değil). */
    data class NotFound(override val id: ProfileId) : ProfileDeletion

    /** Köprünün JSON'u ve testler için kararlı anahtar; Türkçe metin değil. */
    val outcome: String
        get() = when (this) {
            is Allowed -> "silindi"
            is RefusedLastProfile -> "reddedildi-son-profil"
            is NotFound -> "yok"
        }

    companion object {
        /**
         * Kural: **var olan** profiller ve hedef → karar.
         *
         * Sıra bilinçli: önce "hedef var mı", sonra "son profil mi". Olmayan bir profil için
         * "son profil" demek yanlış gerekçe olurdu; ve liste boşsa da silme yok (fail-closed).
         * Liste yinelenen kimlik taşıyorsa **kümeye** indirgenir: `p, p` iki profil değildir.
         */
        fun decide(existing: Collection<ProfileId>, target: ProfileId): ProfileDeletion {
            val ids = existing.toSet()
            if (target !in ids) return NotFound(target)
            return if (ids.size <= 1) RefusedLastProfile(target) else Allowed(target)
        }
    }
}
