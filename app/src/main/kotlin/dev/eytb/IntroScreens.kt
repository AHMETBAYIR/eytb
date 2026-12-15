package dev.eytb

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * **İlk açılış tanıtımı** (ticket 52) — iki ekran, önünde olduğu `FirstRunScreen` (PIN)
 * **değişmiyor**.
 *
 * ```
 * PinState.NeedsSetup -> [1 Karşılama] -> [2 Nasıl çalışır] -> FirstRunScreen (PIN)
 *                                  Atla \__________________________/
 * ```
 *
 * Kurallar burada **değil**: durum makinesi `IntroFlow.kt` (ticket 51) ve tek gösterim kararı
 * `showsIntro(...)`. Bu dosya yalnız çizim + üç çıkışın tek noktadan geçmesi.
 *
 * ## Flow'dan uyarlanan (~41 satır, ADR-0005, `docs/ATTRIBUTION.md`)
 *
 * Kaynak: `references/flow` commit `1ee128f`, `ui/screens/onboarding/` klasörü, GPL-3.0.
 *
 * - `OnboardingScaffold.kt:76` — `Atla` üst barın **sağında**, metin düğmesi; 48 dp sarmalayıcı
 *   eklendi ([introTopBarSpec]).
 * - `OnboardingScaffold.kt:133-143` — alt bar: tek ağırlıklı birincil düğme (burada alt bar,
 *   içerik kaydırılıyor).
 * - `OnboardingScreen.kt:59-60` — geri tuşu ilk ekranda **sisteme** kalır (`BackHandler`).
 * - `OnboardingModels.kt:10-31` — adım enum'u + ilerleme/geri kuralları; `labelRes` silindi
 *   (eytb'de metin Kotlin içinde, `PinScreens.kt:88-98`).
 * - `WelcomeStep.kt:114-138` — kısa pencerede üst üste binmeme: içerik kaydırılıyor, birincil
 *   düğme altta sabit.
 *
 * **Reddedildi:** 6 adımlı sihirbaz (`ChannelsStep`/`ImportStep` — kanal ekleme ve içe aktarma
 * eytb'de zaten `ParentScreen`'de; iki kaynak olurdu), `InterestsStep`/`ArtistsStep`/`AlertsStep`
 * (öneri havuzu zaten allowlist, ADR-0008), `ReadyStep` ("izlemeye başla" değil, Ebeveyn'e
 * gidiyoruz) ve **`Skip = next()`** (`OnboardingScreen.kt:127`: tek adım ilerletiyor,
 * `WelcomeStep`'te gizli) — bizde `Atla` tek dokunuşta tanıtımın **tamamını** bitirir ve hiçbir
 * ekranda gizlenmez (`docs/research/onboarding-first-run.md` §1.1, §3.4).
 */

/** `Atla` — tek kelime, iki ekranda **aynı**. */
private const val SKIP_LABEL = "Atla"

/** Üst barın tanıtım kısmı: iki ekranda **birebir** aynı olması gereken şeyler. */
internal data class IntroTopBarSpec(
    val title: String,
    val skipLabel: String,
    val skipMinHeightDp: Int,
    val skipEnabled: Boolean,
)

/**
 * **`Atla` iki ekranda da aynı yerde, 48 dp, hiç devre dışı değil.**
 *
 * Tek sabitten dönüyor ve `when` exhaustive: ileride üçüncü bir ekran eklenirse derleyici
 * "Atla orada ne yapıyor" sorusunu sordurur — sessizce gizlenmiş bir kaçış yolu doğmaz.
 */
internal fun introTopBarSpec(screen: IntroScreen): IntroTopBarSpec =
    when (screen) {
        IntroScreen.Welcome -> TOP_BAR
        IntroScreen.HowItWorks -> TOP_BAR
    }

private val TOP_BAR =
    IntroTopBarSpec(
        title = "eytb",
        skipLabel = SKIP_LABEL,
        // `EytbMetrics.TouchTarget` 48 dp; sabit olarak yazıldı ki test okuyabilsin.
        skipMinHeightDp = 48,
        skipEnabled = true,
    )

/** Birincil düğmenin metni — gideceği yeri kendi adıyla söylüyor. */
internal fun introPrimaryLabel(screen: IntroScreen): String =
    when (screen) {
        IntroScreen.Welcome -> "Başla"
        IntroScreen.HowItWorks -> "PIN belirle"
    }

// ------------------------------------------------------------------ kaydedilen ekran

/**
 * Kaydedilmiş sıra -> ekran. Aralık dışı değer (bozuk `Bundle`, sürüm değişimi) **ilk ekrana**
 * düşer: tanıtımın ortasına ışınlanmaktansa baştan başlamak doğru, ve `Atla` her zaman orada.
 */
internal fun introScreenAt(index: Int): IntroScreen =
    IntroScreen.entries.getOrElse(index) { IntroScreen.Welcome }

/** Ekran -> `rememberSaveable`'a yazılan sıra. */
internal fun introIndexOf(screen: IntroScreen): Int = IntroScreen.entries.indexOf(screen)

/**
 * Döndürme sonrası akışı **kaydedilmiş ekrana** getirir.
 *
 * Neden gerekli: `rememberSaveable` hangi ekranda olduğumuzu saklıyor, `IntroFlow` ise `remember`
 * ile yeniden Welcome'da doğuyor. İkisi hizalanmazsa 2. ekrandaki `PIN belirle`
 * `flow.advance()` → `isOver = false` görür, `takeExit()` `false` döner ve **bayrak hiç
 * yazılmaz** — düğme sessizce ölür. Hizalama burada, tek satırda.
 */
internal fun introFlowRestoredAt(index: Int): IntroFlow =
    IntroFlow().also { flow -> repeat(index) { flow.advance() } }

/**
 * **Tek bayrak yazımı** — ilk çalıştırmanın kısaltması ([introExit] + `FirstRun`).
 * Üç çıkış (`Başla`→2. ekran, `PIN belirle`, `Atla`) da buradan geçer; izin
 * `IntroFlow.takeExit()`te (tanıtım başına bir kez). İkinci dokunuş, yeniden çizim ya da
 * çift tıklama `intro_seen`'i ikinci kez diske yazmaz.
 */
internal fun introSeenOnce(flow: IntroFlow, record: () -> Unit): Boolean =
    introExit(flow, IntroOrigin.FirstRun, record = record, leave = {})

/**
 * Tanıtım **nereden** açıldı (ticket 53). İki açılış, tek ekran çifti: fark yalnız burada,
 * `IntroScreens`'in ikinci bir kopyası yok.
 */
internal enum class IntroOrigin {
    /** İlk çalıştırma (ticket 52): `intro_seen = false`, çıkış PIN kurulumuna. */
    FirstRun,

    /** Ebeveyn ekranındaki `Tanıtımı yeniden gör` (ticket 53): bayrak `true` kalır. */
    Replay,
}

/**
 * Çıkışta `intro_seen` yazılır mı.
 *
 * Yeniden açılışta **hayır**: tanıtım zaten görülmüş, burada yazmak diske anlamsız bir
 * yazma olurdu — ve "bayrağı değiştirmez" sözü ancak yazmanın **hiç olmamasıyla** tutulur.
 */
internal fun IntroOrigin.recordsSeen(): Boolean = this == IntroOrigin.FirstRun

/**
 * Çıkışın gideceği durak; `null` = "rota değişmiyor".
 *
 * İlk çalıştırmada bayrağı yazmak `EytbRoot`'un `PinState` dalını değiştiriyor, yani PIN
 * kurulumu **aynı karede** kendiliğinden geliyor: burada bir durak yazsaydık iki kaynak
 * olurdu. Yeniden açılışta tek doğru yer onu açan ebeveyn ekranı.
 */
internal fun introExitTarget(origin: IntroOrigin): Screen? =
    when (origin) {
        IntroOrigin.FirstRun -> null
        IntroOrigin.Replay -> Screen.Parent
    }

/**
 * **Çıkışın tek noktası.** İzin [IntroFlow.takeExit]'ten (tanıtım başına bir kez); `record`
 * yalnız [IntroOrigin.recordsSeen] iken, `leave` izin verildiğinde çağrılır.
 *
 * Dönüş: çıkış uygulandı mı. `false` = çift dokunuş / yeniden çizim — ne disk yazımı ne
 * rota değişimi.
 */
internal fun introExit(
    flow: IntroFlow,
    origin: IntroOrigin,
    record: () -> Unit,
    leave: () -> Unit,
): Boolean {
    if (!flow.takeExit()) return false
    if (origin.recordsSeen()) record()
    leave()
    return true
}

/**
 * **Geri ile çıkış**: akan tanıtım **bırakılıyor**, sonra tek çıkış noktası ([introExit]).
 *
 * Neden ayrı: `takeExit()` bitmemiş tanıtıma izin vermiyor (yarıda kalan tanıtım "görüldü"
 * sayılmaz). Cihazda bu **ölü geri tuşu** olarak ısırdı — dinleyici kuruldu, karar `Leave`
 * dedi, izin `false` döndü, ekranda hiçbir şey olmadı. Bırakma ile çıkış tek yerde.
 */
internal fun introLeaveByBack(
    flow: IntroFlow,
    origin: IntroOrigin,
    record: () -> Unit,
    leave: () -> Unit,
): Boolean {
    flow.skip()
    return introExit(flow, origin, record = record, leave = leave)
}

/** Geri tuşunun adımı — tanıtımın **üçüncü** çıkışı da tek karardan geçsin diye. */
internal sealed interface IntroBack {
    /** Bir önceki ekran. */
    data class GoTo(val screen: IntroScreen) : IntroBack

    /** Tanıtım kapanır, [introExitTarget]'a gidilir. */
    data object Leave : IntroBack

    /** Tanıtım karışmaz: geri basışını sistem karşılar (uygulamadan çıkış). */
    data object ToSystem : IntroBack
}

/**
 * Geri basışının kararı.
 *
 * İlk çalıştırmada `Welcome`da geri **sisteme** kalır ([IntroFlow.back] `null`): kaydırmalı
 * bir tanıtımı kapatmanın yolu uygulamadan çıkmaktır. Yeniden açılışta aynı basış ebeveyne
 * döner: kullanıcı zaten PIN'li bir ekrandan geldi, geri onu oraya götürmeli.
 */
internal fun introBack(flow: IntroFlow, origin: IntroOrigin): IntroBack {
    val previous = flow.back()
    if (previous != null) return IntroBack.GoTo(previous)
    return if (origin.recordsSeen()) IntroBack.ToSystem else IntroBack.Leave
}

// ------------------------------------------------------------------------ ekranlar

/**
 * Tanıtımın kökü. Yalnız `PinState.NeedsSetup` dalında ve `showsIntro(...)` `true` iken
 * çizilir (`EytbRoot`), yani çocuk hiçbir zaman görmez. `PinState.Ready` olunca bayrak ne
 * derse desin buraya hiç gelinmez (o kural `showsIntro`'da, burada değil).
 */
@Composable
internal fun IntroScreens(origin: IntroOrigin, onExit: () -> Unit) {
    // **Döndürmede ekran korunur**: diske yalnız "gördü" yazılıyor, "hangi ekrandaydı"
    // yazılmıyor — 2 ekran için `SavedStateHandle` karmaşası gereksiz
    // (`docs/research/onboarding-first-run.md` §3.5).
    var index by rememberSaveable { mutableIntStateOf(0) }
    val flow = remember { introFlowRestoredAt(index) }
    val screen = introScreenAt(index)
    val bar = introTopBarSpec(screen)

    // İlk ekranda geri **sisteme** kalır ([IntroFlow.back] `null`): kaydırmalı bir tanıtımı
    // kapatmanın yolu uygulamadan çıkmaktır; ikinci ekranda `Welcome`a döner. Yeniden
    // açılışta ilk ekranda da dinleyici var: geri ebeveyne döner (ticket 53).
    BackHandler(enabled = origin == IntroOrigin.Replay || screen != IntroScreen.Welcome) {
        when (val step = introBack(flow, origin)) {
            is IntroBack.GoTo -> index = introIndexOf(step.screen)
            // `record` bu yolda **hiç** çağrılmaz: `Leave` yalnız yeniden açılışta çıkar.
            IntroBack.Leave -> introLeaveByBack(flow, origin, record = {}, leave = onExit)
            IntroBack.ToSystem -> Unit
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding(),
    ) {
        EytbTopBar(
            title = bar.title,
            actions = {
                // `Atla` üst barın **sağında**: `title` `weight(1f)` taşıdığı için `actions`
                // slotu iki ekranda da aynı kenara yaslanıyor. Gizlenmiyor, devre dışı
                // kalmıyor; tek dokunuş **iki ekranı birden** geçer ve PIN kurulumuna iner.
                TextButton(
                    onClick = {
                        flow.skip()
                        // `Atla` = tek dokunuşta bitti. Yeniden açılışta bayrak **yazılmaz**
                        // ([introExit]), yalnız ebeveyne dönülür.
                        introExit(flow, origin, record = onExit, leave = onExit)
                    },
                    enabled = bar.skipEnabled,
                    modifier = Modifier.heightIn(min = bar.skipMinHeightDp.dp),
                ) {
                    Text(bar.skipLabel, style = MaterialTheme.typography.titleSmall)
                }
            },
        )

        // İçerik kaydırılıyor: kısa pencerede / yatayda / büyük yazı boyutunda üst üste
        // binmiyor, birincil düğme de kaydırılan bloğun altında kalıp ekrandan çıkmıyor.
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EytbMetrics.SideInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (screen) {
                IntroScreen.Welcome -> WelcomeBody()
                IntroScreen.HowItWorks -> HowItWorksBody()
            }
        }

        Button(
            onClick = {
                flow.advance()
                // Son ekrandaysa tanıtım bitti => çıkış uygulanır (ilk çalıştırmada bayrak
                // bir kez yazılır ve `EytbRoot` aynı karede PIN kurulumuna geçer; yeniden
                // açılışta yalnız ebeveyne dönülür). Değilse ekran ilerler (bayrak
                // **yazılmaz**: yarıda kalan tanıtım "görüldü" sayılmaz).
                if (flow.isOver) {
                    introExit(flow, origin, record = onExit, leave = onExit)
                } else {
                    index = introIndexOf(flow.screen)
                }
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EytbMetrics.SideInset)
                    .padding(bottom = 12.dp)
                    .height(56.dp),
        ) {
            Text(introPrimaryLabel(screen))
        }
    }
}

/** Ekran 1 — tek cümle: ne olduğunu söylüyor, hiçbir şey ayarlamıyor. */
@Composable
private fun WelcomeBody() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Listede olmayan video açılmaz.",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        )
        Text(
            text = "Kanal listesini sen belirlersin; çocuk yalnız o kanalları görür.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Ekran 2 — üç ayar, **`ParentScreen`'deki adlarıyla** (`:388` Kanallar, `:746` Günlük süre,
 * `:791` İzleme saati): tanıtım gideceği yeri kendi adıyla söylüyor, yeni terim uydurmuyor.
 */
@Composable
private fun HowItWorksBody() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Üç ayar senin elinde.",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        )
        EytbCard {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                IntroRow("Kanallar", "İzin verdiğin kanallar. Liste boşsa hiç video yok.")
                IntroRow("Günlük süre", "Bir günde toplam kaç dakika izlenebilir.")
                IntroRow("İzleme saati", "Hangi saatler arasında açılabilir.")
            }
        }
        Text(
            text = "Üçü de Ebeveyn sekmesinde; PIN olmadan açılmaz.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Bir ayar satırı: ekrandaki ad + tek cümle. */
@Composable
private fun IntroRow(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        EytbSectionTitle(title)
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
