/*
 * eytb — GPL-3.0. Veli ekranının **Tanılama** kartı (ticket 76 · 80), kaynak:
 * docs/research/crash-reporting-privacy.md §8.3–§8.4, §8.7.
 *
 * **Tek çağrı yeri**: `ParentScreen.kt`, `Tanıtım` kartından hemen sonra. Çocuk modunda bu
 * kart **yoktur** — çünkü `ParentScreen` yalnız `Screen.Parent -> if (unlocked)` dalında
 * çağrılıyor (PIN). Çocuk ekranında çökme kaydı diye bir şey yok (§8.3); kartı "gizlemek"
 * için ayrı bir bayrak yok, olmadığı için görünmüyor.
 *
 * **Dışa aktarma**: `FileProvider` + `ACTION_SEND` — hedefi **veli** seçer. Uygulamanın
 * bildiği bir adres, bir uç nokta, bir yükleme yolu yok; bu yüzden "Hiçbir şey otomatik
 * gönderilmez" bir temenni değil, kodun **yapısı** (ağ bağımlılığı olmayan `:crash`).
 * Ticket 80'den sonra dışa aktarma **tek düz metin rapor** yazar (sürüm, cihaz, kanal
 * adı/kimliği, bütçe, sayaçlar); çökme kaydı olmasa da rapor üretilebilir.
 *
 * Metinler [DiagnosticsTexts] içinde **saf** duruyor: cihazsız test edilebilir
 * (`DiagnosticsCardTest`).
 */

package dev.eytb

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.eytb.crash.CrashDigest
import dev.eytb.playback.FailureKind
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Kartın **tüm** metinleri — tek yerde, saf fonksiyonlar, cihazsız test. */
internal object DiagnosticsTexts {
    const val SECTION_TITLE = "Tanılama"
    const val EXPORT = "Dışa aktar"
    const val DELETE = "Sil"

    /**
     * Yapısal vaat, **her hâlükârda** görünür (kayıt olsa da olmasa da). Bir gün biri
     * "otomatik gönderim" eklerse bu satır yalan söylemeye başlar — ve testi de kırılır.
     */
    const val NOTHING_SENT = "Hiçbir şey otomatik gönderilmez"
    const val EMPTY = "Kayıtlı çökme yok."
    const val SUBJECT = "eytb tanılama"
    const val CHOOSER = "Tanılama dosyasını paylaş"
    const val DELETE_TITLE = "Tanılama kayıtlarını sil"
    const val NOTHING_TO_EXPORT = "Dışa aktarılacak kayıt yok."

    private val DAY_MS = TimeUnit.DAYS.toMillis(1)

    /** "Kayıtlı çökme: 2 · toplam 3 kez · en son 2 gün önce" (§8.6/§8.7). */
    fun summary(
        digest: CrashDigest,
        nowMs: Long,
    ): String {
        if (digest.fileCount <= 0 || digest.totalSeen <= 0) return EMPTY
        val last = digest.lastSeenMs ?: return EMPTY
        return "Kayıtlı çökme: ${digest.fileCount} · toplam ${digest.totalSeen} kez · en son ${ago(nowMs, last)}"
    }

    /**
     * "bugün" / "dün" / "N gün önce". Gelecek damga (saat sıçraması) "bugün" sayılır:
     * veliye "-1 gün önce" yazmak, saat hatasını veliye yıkmak olurdu.
     */
    fun ago(
        nowMs: Long,
        stampMs: Long,
    ): String {
        val days = ((nowMs - stampMs) / DAY_MS).coerceAtLeast(0)
        return when (days) {
            0L -> "bugün"
            1L -> "dün"
            else -> "$days gün önce"
        }
    }

    /** Onay **sayıyla**: veli ne kaybettiğini silmeden önce okur (mevcut desen). */
    fun deleteBody(digest: CrashDigest): String {
        val seen = if (digest.totalSeen > 0) " (${digest.totalSeen} görülme)" else ""
        return "${digest.fileCount} kayıt$seen ve dışa aktarma kopyası silinir. " +
            "İzleme geçmişi, süre, listeler ve bütçe değişmez. Bu geri alınamaz."
    }

    /**
     * Ticket 77 özeti — **tek satır**, yalnız sayı > 0 ise. Birden çok tür varsa en çok
     * görülen yazılır (eşitlikte enum sırası): kart bir teşhis sayfası değil, bir cümle.
     */
    fun failureLine(counts: Map<FailureKind, Int>): String? {
        val top =
            counts.entries
                .filter { it.value > 0 }
                .maxWithOrNull(compareBy({ it.value }, { -it.key.ordinal }))
                ?: return null
        return "Bu hafta ${top.value} kez ${label(top.key)}"
    }

    /** Enum adı ekran metni değil; çeviri **tek** yerde. */
    fun label(kind: FailureKind): String =
        when (kind) {
            FailureKind.NO_NETWORK -> "ağ hatası"
            FailureKind.STREAM_UNRESOLVED -> "akış hatası"
            FailureKind.CODEC_UNSUPPORTED -> "kodek hatası"
        }
}

/**
 * Veli kartı. `container` zaten açılmış oturumun grafiği: PIN kapısı buradan **yukarıda**
 * (`EytbRoot`), kart kendi görünürlüğünü ayrıca hesaplamaz.
 */
@Composable
internal fun DiagnosticsCard(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tick by remember { mutableStateOf(0) }
    var digest by remember { mutableStateOf<CrashDigest?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Disk **ana thread'de değil**: üç küçük dosya olsa da kural aynı (denetim `persistence.md`).
    LaunchedEffect(tick) {
        digest = withContext(Dispatchers.IO) { container.diagnosticsSummary() }
    }

    val failure = remember(tick) { DiagnosticsTexts.failureLine(container.failureSummary()) }
    val current = digest
    val nowMs = remember(tick) { System.currentTimeMillis() }
    val hasRecords = (current?.fileCount ?: 0) > 0

    EytbCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EytbSectionTitle(DiagnosticsTexts.SECTION_TITLE)
            Text(
                text = current?.let { DiagnosticsTexts.summary(it, nowMs) } ?: DiagnosticsTexts.EMPTY,
                style = MaterialTheme.typography.bodyLarge,
            )

            // Ticket 77: yalnız sayı > 0 ise, tek satır.
            failure?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = DiagnosticsTexts.NOTHING_SENT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Ticket 80: rapor sürüm/cihaz/kanal/ayar/sayaç taşır; çökme kaydı olmasa da açık.
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val file = withContext(Dispatchers.IO) { container.exportDiagnostics() }
                            if (file == null) {
                                status = DiagnosticsTexts.NOTHING_TO_EXPORT
                            } else {
                                status = shareDiagnostics(context, file)
                            }
                            tick++
                        }
                    },
                ) { Text(DiagnosticsTexts.EXPORT) }

                OutlinedButton(
                    enabled = hasRecords,
                    onClick = { confirmDelete = true },
                ) { Text(DiagnosticsTexts.DELETE) }
            }

            status?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmDelete) {
        val counted = current ?: CrashDigest(0, 0, null, 0L)
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(DiagnosticsTexts.DELETE_TITLE) },
            text = { Text(DiagnosticsTexts.deleteBody(counted)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) { container.deleteDiagnostics() }
                            status = "$removed dosya silindi."
                            tick++
                        }
                    },
                ) { Text(DiagnosticsTexts.DELETE) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") }
            },
        )
    }
}

/**
 * Tek dosyayı `ACTION_SEND` ile paylaşır — **hedefi veli seçer**. Dönen metin kartın
 * durum satırı: gönderildi mi, hangi dosya, kaç bayt.
 *
 * `FileProvider` yalnız dışa aktarma dizinini paylaşıma açıyor (`res/xml/crash_paths.xml`):
 * `crash/` dizini **hiç** açılmıyor, yani ham kayıt yolu kazara sızmıyor.
 */
private fun shareDiagnostics(
    context: android.content.Context,
    file: java.io.File,
): String =
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY_SUFFIX", file)
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, DiagnosticsTexts.SUBJECT)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        val chooser = Intent.createChooser(send, DiagnosticsTexts.CHOOSER)
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        "Hazır: ${file.name} (${file.length()} B)"
    }.getOrElse { error ->
        "Paylaşım açılamadı: ${error.javaClass.simpleName}"
    }

/** Manifest'teki `android:authorities="${applicationId}.files.crash"` ile aynı sonek. */
internal const val AUTHORITY_SUFFIX = ".files.crash"
