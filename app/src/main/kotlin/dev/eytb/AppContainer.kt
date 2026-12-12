package dev.eytb

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import dev.eytb.data.NewPipeContentSource
import dev.eytb.gate.ContentSource
import dev.eytb.gate.GatedContentSource
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import java.time.Duration
import java.time.Instant

/**
 * Uygulama ömürlü tek nesne grafiği — elle DI, çerçeve yok.
 *
 * Kritik olan tek şey: **tek** `ContentSource` (dolayısıyla tek `PolicyEngine`)
 * örneği. Feed de oynatma da aynı kapıdan geçer; iki ayrı örnek iki ayrı defter
 * demek olurdu ve bütçe (ticket 08) tam bu yüzden bozulur.
 */
class AppContainer(private val context: Context) {

    /** `:app` extractor'a değil, yalnızca `HttpFetcher` arayüzüne bağlı. */
    private val fetcher = HttpsFetcher()

    private val allowList: AllowList = ParentSeed.allowList()

    val policyEngine: PolicyEngine = PolicyEngine(
        allowList = allowList,
        schedule = ParentSeed.schedule(),
        budget = ParentSeed.budget(),
        ledger = BudgetLedger(),
        clock = TrustedClock.fresh(
            zone = java.time.ZoneId.systemDefault(),
            wallNow = { Instant.now() },
            // `System.nanoTime()` DEĞİL: derin uykuda ilerlemez (ADR policy/TrustedClock).
            elapsedNow = { Duration.ofMillis(SystemClock.elapsedRealtime()) },
            bootNow = {
                runCatching {
                    Settings.Global.getInt(
                        context.contentResolver,
                        Settings.Global.BOOT_COUNT,
                    )
                }.getOrDefault(-1)
            },
        ),
    )

    /**
     * **Kapılı** içerik kaynağı. Ham `NewPipeContentSource` uygulamaya verilmez:
     * tek yol kuralı (ADR-0001).
     */
    val content: ContentSource = GatedContentSource(NewPipeContentSource(fetcher), policyEngine)

    init {
        // Servis, `ContentSource`'u buradan okur. Aynı örnek olması şart.
        PlaybackRuntime.install(content)
    }

    /** Feed'in göstereceği kanallar. Ebeveyn modu geldiğinde burası kalıcı ayardan gelir. */
    val channels: List<ChannelId> = ParentSeed.channels()

    /** Geliştirme sırasında feed'de en az bir video görünsün diye (yalnızca debug). */
    val featuredVideo: VideoId? = ParentSeed.featuredVideo()
}
