package dev.eytb.policy

/**
 * Bir çocuğun kimliği (**profil**). Kullanım, geçmiş ve listeler bu kimlikle anahtarlanır.
 *
 * `:app` bir kimliği asla yeniden kullanmaz: silinen profilin dakikaları yeni bir profile
 * miras kalmamalı (ADR-0006).
 */
@JvmInline
value class ProfileId(val value: String) {

    init {
        require(value.isNotBlank()) { "ProfileId boş olamaz" }
    }

    override fun toString(): String = value

    companion object {
        /**
         * Taşımada mevcut kurulumun devredildiği profil (ADR-0006). Sabit: göç kodu bu
         * kimliğe yazar, o yüzden "kullanıcı adı değişti" gibi bir durumda sessizce
         * başka bir profile düşmemeli.
         */
        val DEFAULT = ProfileId("default")
    }
}

/**
 * **Profil** — bir çocuğun bütün sınırları tek yerde: **kanal allowlist**, **günlük bütçe**,
 * **program penceresi** ve **kanal sınırları**.
 *
 * ADR-0006: her çocuğun kendi listesi ve kendi süresi olur; tek ebeveyn PIN'i hepsini
 * yönetir. Profiller arasında geçiş **şifresizdir** — bu bir güvenlik iddiası değil, bir
 * düzen kararıdır (kaçış yolu: çocuk kardeşinin profilini seçebilir; ürün sahibi bunu kabul
 * etti).
 *
 * Neden ayrı alanlar değil de tek nesne: **motor profilden kurulur** (`PolicyEngine`),
 * böylece "hangi profilin kuralları geçerli" sorusunun tek cevabı olur. Allowlist'i,
 * bütçesi ve penceresi ayrı ayrı taşınırsa üçünün aynı profile ait olduğunu kimse garanti
 * etmez — ve karıştıkları anda sınır sessizce kayar.
 *
 * `position` yalnızca **görüntüleme sırasıdır**; ebeveyn istediği gibi sıralar.
 */
data class Profile(
    val id: ProfileId,
    val name: String,
    val position: Int,
    val allowList: AllowList,
    val budget: Minutes?,
    val window: Window?,
    /**
     * **Kanal sınırı** — kanal başına dakika tavanı (ticket 24). Boş harita = tavan yok.
     *
     * Toplam bütçeden **bağımsızdır**: ikisinden önce dolan durdurur. Bu alan ham hâli
     * taşır (depo neyi yazdıysa o); karar verirken [activeCaps] okunur.
     */
    val caps: Map<ChannelId, Minutes> = emptyMap(),
    /** Hafta içi (Pzt–Cum) pencereleri; boşsa [window] tek pencere olarak kullanılır. */
    val weekdayWindows: List<Window> = emptyList(),
    /** Hafta sonu (Cmt–Paz) pencereleri; boşsa hafta içi listesiyle aynıdır. */
    val weekendWindows: List<Window> = emptyList(),
) {

    init {
        require(name.isNotBlank()) { "Profil adı boş olamaz" }
    }

    /**
     * **Karara giren** tavanlar: yalnız **kanal allowlist**'te olan kanallar.
     *
     * Kanal listeden çıkarıldığında tavanı da düşer (ticket 24: "yetim tavan kalmasın").
     * Depo anahtarı da siler, ama kural burada da duruyor: bozuk ya da eski bir tercih
     * dosyasından gelen yetim bir tavan, kanal geri eklendiğinde sürpriz bir sınır olarak
     * geri gelmemeli. İki katman bilinçli — biri hatayı önler, diğeri hatayı **karardan**
     * uzak tutar (fail-closed).
     *
     * Tavanı **olmayan** kanal haritada yoktur: `0` tavan "hiç izletme" demektir, `null`
     * ise "tavan yok" — ikisi aynı şey değil.
     */
    val activeCaps: Map<ChannelId, Minutes>
        get() = if (caps.isEmpty()) caps else caps.filterKeys { allowList.contains(it) }

    /**
     * **Bugün için ek süre** (ADR-0030): bütçe yapılandırılmışsa bütçeye eklenir; bütçe yoksa
     * etkisizdir (fail-closed — ek süre "bütçesiz" profili açmaz). Sıfır ek süre yeni nesne
     * üretmez.
     */
    fun withBonus(minutes: Minutes): Profile =
        if (minutes.value <= 0 || budget == null) this else copy(budget = budget + minutes)

    /**
     * Profilin **program penceresi**'nden türeyen takvimi. Pencere yoksa
     * [Schedule.EMPTY]: yapılandırılmamış takvim izin verilen gün değildir (fail-closed).
     */
    val schedule: Schedule
        get() {
            val weekday = weekdayWindows.ifEmpty { listOfNotNull(window) }
            val weekend = weekendWindows.ifEmpty { weekday }
            if (weekday.isEmpty() && weekend.isEmpty()) return Schedule.EMPTY
            return Schedule.weekly(weekday, weekend)
        }
}
