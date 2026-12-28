package dev.eytb

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId

/**
 * **Profil** yüzeyleri (ADR-0006): seçim, üst bar göstergesi ve silme onayı.
 *
 * Ürün kararı: profil **şifresiz** seçilir. Bu bir güvenlik iddiası değil, bir düzen
 * kararıdır — çocuk kardeşinin profilini seçebilir; ürün sahibi bunu kabul etti. PIN
 * yalnızca **ebeveyn modu**'nun kapısıdır.
 *
 * Chrome: `docs/design/v1-screens.md` §"Chrome" — düz yüzey, `titleLarge` bold, 16 dp
 * köşeli kartlar, `elevation 0`. Profil listesi büyük dokunma hedefi kullanır (56 dp satır):
 * hedef kitle 4 yaşına kadar iniyor ve tek ıskalanan şey burada "yanlış çocuğun profili"
 * olurdu — bu bir "çocuk görünümü" değil, dokunma hedefi kararı.
 */

/**
 * Üst bardaki profil göstergesi. Tek profil varsa **hiç gösterilmez**: gösterim, seçim
 * ekranının kendisiyle aynı kurala uyar (`profiles.size > 1`).
 */
internal data class ProfileChrome(
    val name: String,
    val position: Int,
    val count: Int,
    val onOpen: () -> Unit,
)

/**
 * Üst barın profil göstergesini her ekrana taşıyan tek kanal.
 *
 * Neden `CompositionLocal`: sekmelerin ve Flow'dan kopyalanan kanal ekranının her birine
 * iki parametre eklemek, aynı göstergeyi yedi yerde tekrar etmek olurdu. Üst bar zaten tek
 * yerde çiziliyor ([EytbScreenScaffold]); gösterge de oraya, tek yerden veriliyor.
 */
internal val LocalProfileChrome = compositionLocalOf<ProfileChrome?> { null }

/** Üst bardaki hap: `Ayşe ▾`. Dokununca seçim sayfası açılır. */
@Composable
internal fun ProfileChip(chrome: ProfileChrome, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.height(32.dp).clip(RoundedCornerShape(50)),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        onClick = chrome.onOpen,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = chrome.name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "▾",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
            )
        }
    }
}

/**
 * Açılış seçim ekranı — **yalnız** `profiles.size > 1` iken gösterilir (ADR-0006).
 *
 * Tek profilli kurulumda bu ekran hiç çizilmez: çocuk uygulamayı açar ve doğrudan feed'e
 * düşer. İki çocuk varsa açılışta "kim izliyor" sorusu, yanlış profilin süresini tüketmeyi
 * engelleyen tek ucuz adımdır.
 */
@Composable
internal fun ProfilePickerScreen(
    profiles: List<Profile>,
    active: ProfileId,
    onPick: (ProfileId) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Kim izliyor?",
                style =
                    MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Her profilin kendi kanalları ve kendi günlük süresi var.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(profiles, key = { it.id.value }) { profile ->
                    ProfileRow(
                        profile = profile,
                        isActive = profile.id == active,
                        onClick = { onPick(profile.id) },
                    )
                }
            }
        }
    }
}

/** Profil satırı: baş harf dairesi + ad. `selected` yalnız işaret — renk tek başına anlatmaz. */
@Composable
internal fun ProfileRow(
    profile: Profile,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val container =
        if (isActive) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface
    val border =
        if (isActive) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    Surface(
        modifier = Modifier.fillMaxWidth().height(68.dp),
        shape = RoundedCornerShape(20.dp),
        color = container,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = CircleShape,
                color =
                    if (isActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = profile.name.trim().take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color =
                            if (isActive) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Text(
                text = profile.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isActive) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Text(
                        text = "seçili",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

/**
 * **Silme onayı** — ne kaybedileceğini **sayıyla** söyler (ADR-0006).
 *
 * "Silinsin mi?" tek başına yetersiz bir sorudur: ebeveyn 34 saatlik kullanımın ve 118
 * geçmiş kaydının gideceğini ancak bu satırda görür. Sessiz veri kaybı yok.
 *
 * Diyalog **yalnız silinebilir** profiller için açılır: son profilde düğme kapalı ve
 * gerekçe yazıyor (`ParentScreen`), karar da `:policy`'de ([dev.eytb.policy.ProfileDeletion]).
 */
@Composable
internal fun DeleteProfileDialog(
    profile: Profile,
    spentLabel: String,
    historyCount: Int,
    playlistCount: Int,
    /** İndirme sayısı (ticket 27): silme videoları da diskten söker. */
    downloadCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("\"${profile.name}\" silinsin mi?") },
        text = {
            Text(
                ProfileDeleteTexts.confirmation(
                    spentLabel = spentLabel,
                    historyCount = historyCount,
                    playlistCount = playlistCount,
                    downloadCount = downloadCount,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Sil") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Vazgeç") }
        },
    )
}

/**
 * Dakikayı ebeveynin okuduğu biçime çevirir: `34 sa 12 dk`, `12 dk`, `2 sa`.
 *
 * Saat/dakika ayrımı bilinçli: veli "2040 dk" gibi bir sayıyı kafasında bölmek zorunda
 * kalmamalı — silme kararı bu sayıya bakılarak veriliyor.
 */
internal fun formatSpent(minutes: Long): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours <= 0L -> "$rest dk"
        rest == 0L -> "$hours sa"
        else -> "$hours sa $rest dk"
    }
}
