package dev.eytb

import android.graphics.BitmapFactory
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.gate.ChannelSummary
import dev.eytb.gate.ThumbnailQuality
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.ProfileDeletion
import dev.eytb.policy.ValveOutcome
import dev.eytb.policy.ZoneChange
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **Ebeveyn modu** — açıldıktan sonraki tek ekran: **kanal allowlist**, **günlük bütçe**,
 * **program penceresi** ve "Kilitle".
 *
 * Kanal eklemenin iki yolu var, ikisi de `ContentSource`'un ebeveyn modu metotları:
 * yapıştırılan handle/URL ([dev.eytb.gate.ContentSource.resolveChannel]) ve adla arama
 * ([dev.eytb.gate.ContentSource.searchChannels]). **İndeks durumu artık gösteriliyor**
 * (ticket 29): kanal başına "120/500 video indeksleniyor", sınır ve "Durdur" —
 * [IndexSweepSection].
 *
 * Tüm yazmalar [AppContainer] üzerinden gider; o da [AppContainer.revision]'ı artırır.
 *
 * Chrome üslup D: düz app bar (`titleLarge` bold), `surface` alt navigasyon, `background`
 * üstünde `elevation 0` / 16 dp köşeli kartlar. **Mantık ve metinler değişmedi**; yalnızca
 * bölümler kartlara taşındı ve "Görünüm" bölümü eklendi: dinamik renk (opt-in), karanlık
 * mod, feed düzeni, thumbnail kalitesi ve veri tasarrufu (ticket 17). Beşi de **cihaz
 * başına** ve anında uygulanır; çocuk modunda yüzeyi yok (PIN arkasında).
 */
@Composable
internal fun ParentScreen(
    container: AppContainer,
    onLock: () -> Unit,
    onSelectTab: (EytbTab) -> Unit,
    onReopenIntro: () -> Unit,
) {
    // Ayar sürümünü oku: her yazma bu bileşeni yeniden çizer.
    val revision = container.revision

    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ChannelSummary>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var budgetText by remember { mutableStateOf(container.budget()?.value?.toString().orEmpty()) }
    var budgetStatus by remember { mutableStateOf<String?>(null) }
    var bonusStatus by remember { mutableStateOf<String?>(null) }

    // Kanal satırı işlemlerinin (tavan kaydet / kaldır) tek geri bildirim satırı.
    var capStatus by remember { mutableStateOf<String?>(null) }

    var startText by remember { mutableStateOf(container.window()?.start?.toString() ?: "07:00") }
    var endText by remember { mutableStateOf(container.window()?.end?.toString() ?: "22:00") }
    var windowStatus by remember { mutableStateOf<String?>(null) }
    val storedWindows = remember { container.windowsText() }
    var weekdayWindowsText by remember { mutableStateOf(storedWindows.first) }
    var weekendWindowsText by remember { mutableStateOf(storedWindows.second) }

    var dynamicColor by remember { mutableStateOf(container.dynamicColor()) }

    // **Görünüm** (ticket 17, D11): dört tercih, hepsi cihaz başına ve **anında** uygulanır —
    // yazma `AppContainer.bump()` çağırıyor, `MainActivity` `revision`'ı okuduğu için tema
    // aynı karede yeniden kuruluyor (yeniden başlatma yok). Yüzey **yalnız burası** (PIN
    // arkasında): çocuk modunda bu ayarlar
    // değiştirilemez.
    var themeMode by remember { mutableStateOf(container.themeMode()) }
    var feedLayout by remember { mutableStateOf(container.feedLayout()) }
    var thumbnailQuality by remember { mutableStateOf(container.thumbnailQuality()) }
    var dataSaver by remember { mutableStateOf(container.dataSaver()) }

    // **Altyazı varsayılan açık** (ticket 16): oynatıcı yeni videoyu açarken uygulanır.
    // Global tercih (D9) — profil başına değil, çünkü bu bir dil/cihaz ayarı.
    var subtitleDefaultOn by remember { mutableStateOf(container.subtitleDefaultOn()) }

    // **Anonim kullanım sayacı** (ADR-0041): varsayılan açık; kapatılınca hiçbir şey gitmez.
    var usageCounterOn by remember { mutableStateOf(container.usageCounterEnabled()) }

    // **Saat dilimi ve doğrulama** (ticket 78 · 79): sabit dilim cihaz düzeyindedir,
    // değiştirmek PIN ister (bu ekran zaten PIN arkasında). Vana yalnız doğrulanmamışken
    // çizilir; kullanımı denetim kaydına düşer.
    var zoneText by remember { mutableStateOf(container.deviceZone().id) }
    var zoneStatus by remember { mutableStateOf<String?>(null) }
    var clockStatus by remember { mutableStateOf<String?>(null) }

    // **Geçmiş** (ticket 20): temizleme onayı. Onay **gerekiyor**: geri dönüşü olmayan
    // tek geçmiş işlemi bu (tek satır silmenin geri al şeridi var).
    var confirmClearHistory by remember { mutableStateOf(false) }
    var historyStatus by remember { mutableStateOf<String?>(null) }

    // **Denetim kaydı** (ticket 18): reddedilen denemeler + tek düğmeyle temizleme.
    //
    // İki durum bayrağı, iki **yazma**; okuma (aşağıdaki kartta) her kompozisyonda tazeleniyor.
    // Kapı bir deneme yazdığında `revision` **artmaz** (kapı ayar yazmıyor, karar veriyor) —
    // ama veli bu ekranı her açtığında yeni kompozisyon olduğu için taze okuma zaten oluyor.
    // Silme ise `clearDenials` → `bump()` ile aynı karede ekrana yansıyor.
    var confirmClearDenials by remember { mutableStateOf(false) }
    var denialStatus by remember { mutableStateOf<String?>(null) }

    // **Profiller** (ADR-0006): ayarlar **aktif** profile yazılır; ebeveyn profil
    // değiştirmek için üst bardaki göstergeden geçer. Buradaki işlemler liste yönetimidir.
    val profiles = remember(revision) { container.profiles() }
    val activeProfile = container.activeProfile()

    // **Kanal ekleme profili** (2026-12-17): ebeveyn, açık (çocuğun kullandığı) profili
    // değiştirmeden dilediği profilin kanallarını düzenler. Aşağıdaki "Kanal ekle",
    // "Liste içe aktar" ve "Kanallar" kartları **bu** hedefe okur/yazar; aktif profil
    // (feed, bütçe, kapı) aynen kalır. Hedef silinirse açık profile düşülür.
    var editingProfileId by remember { mutableStateOf(activeProfile.id) }
    val editingProfile = profiles.firstOrNull { it.id == editingProfileId } ?: activeProfile
    LaunchedEffect(profiles, editingProfileId) {
        if (profiles.none { it.id == editingProfileId }) editingProfileId = activeProfile.id
    }
    val channels = remember(revision, editingProfile.id) { container.allowlist(editingProfile.id) }
    // Hedef değişince eski profil hakkındaki geri bildirim/arama sonuçları kalmasın.
    LaunchedEffect(editingProfile.id) {
        status = null
        results = emptyList()
        capStatus = null
    }

    var newProfileName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<dev.eytb.policy.Profile?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<dev.eytb.policy.Profile?>(null) }
    // Silme reddi **görünür kalsın**: diyalog açıkken (ör. köprüden silinmiş) son profil
    // kalırsa onay sessizce yutulmaz; aynı cümle yazılır (`ProfileDeleteTexts`).
    var deleteStatus by remember { mutableStateOf<String?>(null) }

    fun add(summary: ChannelSummary) {
        val target = editingProfile
        val added = container.addChannel(summary, target.id)
        status =
            if (added) "\"${summary.name}\" eklendi — ${target.name} profili."
            else "\"${summary.name}\" zaten ${target.name} listesinde."
        results = emptyList()
        input = ""
    }

    EytbScreenScaffold(
        title = "Ebeveyn modu",
        tab = EytbTab.Parent,
        onSelect = onSelectTab,
        // Metin alanları ve kartlar: geniş ekranda ölçüsüz kalmasın (ticket 58).
        readingMeasure = true,
        actions = { Button(onClick = onLock) { Text("Kilitle") } },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    // **Klavye payı** (ticket 50): içe aktarma alanı açılınca "İçe aktar"
                    // düğmesi klavyenin altında kalıyordu. IME yüksekliği kaydırılan alana
                    // yalnız **alt boşluk** olarak giriyor; içerik kısalmıyor, kaymaya devam ediyor.
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EytbMetrics.SideInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "${activeProfile.name} · ${channels.size} kanal · " +
                    "günlük süre ${container.budget()?.value ?: "—"} dk · " +
                    "pencere ${container.window()?.let { "${it.start}–${it.end}" } ?: "—"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            // ------------------------------------------------------------ güncellemeler (81)
            // **En üstte** (ürün sahibi isteği, 2026-12-17): ebeveyn ekranına girince ilk kart.
            // Düğme yalnız burada: ebeveyn ekranı PIN arkasında, çocuk modunda yüzey yok.
            // Elle denetim + indirme + doğrulama + sistem kurulum ekranı (ADR-0034).
            UpdateCheckCard(container)

            // ------------------------------------------------------ kurulum sihirbazı
            // İlk kurulumu yönlendiren **canlı kontrol listesi** (#27): adımların durumu
            // gerçek ayarlardan türetilir (uydurma ilerleme yok). Hepsi tamamsa kart tek
            // satıra iner; kalan adım olmadığı için yönlendirme de kalmaz.
            val windowsText = container.windowsText()
            val windowConfigured =
                container.window() != null ||
                    windowsText.first.isNotBlank() ||
                    windowsText.second.isNotBlank()
            val wizardSteps =
                remember(revision, channels.size) {
                    setupSteps(channels.size, container.budget()?.value, windowConfigured)
                }
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    EytbSectionTitle("Kurulum sihirbazı")
                    Text(
                        text =
                            if (setupComplete(wizardSteps)) {
                                "${setupProgressLabel(wizardSteps)} — kurulum tamam."
                            } else {
                                setupProgressLabel(wizardSteps) +
                                    " — aşağıdaki kartlardan adımları tamamla."
                            },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (!setupComplete(wizardSteps)) {
                        for (step in wizardSteps) {
                            Text(
                                text = (if (step.done) "✓ " else "○ ") + step.title + " — " + step.hint,
                                style = MaterialTheme.typography.bodySmall,
                                color =
                                    if (step.done) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                            )
                        }
                    }
                }
            }

            // ------------------------------------------------------------- profiller
            //
            // Ekle / adlandır / sırala / sil. Silme **sayılı onay** ile: kaç saat kullanım,
            // kaç geçmiş kaydı, kaç liste gideceği yazılmadan silinmiyor (ADR-0006).
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Profiller")
                    Text(
                        text = "Her profilin kendi kanalları, süresi ve izleme saati var. " +
                            "Ayarlar açık olan profile yazılır; profil değiştirmek için üst " +
                            "bardaki ada dokun.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    for (profile in profiles) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.name +
                                        if (profile.id == activeProfile.id) "  (açık)" else "",
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${container.usageOf(profile.id).total.value} dk bugün · " +
                                        "${profile.allowList.size} kanal",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                enabled = profile.position > 0,
                                onClick = { container.moveProfile(profile.id, -1) },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) { Text("↑") }
                            TextButton(
                                enabled = profile.position < profiles.lastIndex,
                                onClick = { container.moveProfile(profile.id, +1) },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) { Text("↓") }
                            TextButton(
                                onClick = {
                                    renameTarget = profile
                                    renameText = profile.name
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) { Text("Ad") }
                            TextButton(
                                // Son profil silinemez: kural `:policy`'de, burada yalnız
                                // **gösteriliyor**. Düğme karar izin vermiyorsa kapalı.
                                enabled = container.profileDeletion(profile.id) is ProfileDeletion.Allowed,
                                onClick = { deleteTarget = profile },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) { Text("Sil") }
                        }
                    }

                    // Son profilde **tek satır gerekçe**: kapalı düğme tek başına "bozuk"
                    // görünür, gerekçesiz kısıt ise öğretici değil.
                    (deleteStatus ?: if (profiles.size == 1) ProfileDeleteTexts.LAST_PROFILE_REASON else null)
                        ?.let { reason ->
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = newProfileName,
                            onValueChange = { newProfileName = it.take(24) },
                            singleLine = true,
                            label = { Text("yeni profil adı") },
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = newProfileName.isNotBlank(),
                            onClick = {
                                container.addProfile(newProfileName.trim())
                                newProfileName = ""
                            },
                        ) { Text("Ekle") }
                    }
                }
            }

            // Onay diyalogları: sayaçlar **saf** okuma; silme tek çağrıda
            // (`AppContainer.deleteProfile` üç depoyu birlikte temizler).
            renameTarget?.let { profile ->
                AlertDialog(
                    onDismissRequest = { renameTarget = null },
                    title = { Text("Profil adı") },
                    text = {
                        OutlinedTextField(
                            value = renameText,
                            onValueChange = { renameText = it.take(24) },
                            singleLine = true,
                            label = { Text("ad") },
                        )
                    },
                    confirmButton = {
                        TextButton(
                            enabled = renameText.isNotBlank(),
                            onClick = {
                                container.renameProfile(profile.id, renameText.trim())
                                renameTarget = null
                            },
                        ) { Text("Kaydet") }
                    },
                    dismissButton = {
                        TextButton(onClick = { renameTarget = null }) { Text("Vazgeç") }
                    },
                )
            }

            deleteTarget?.let { profile ->
                DeleteProfileDialog(
                    profile = profile,
                    spentLabel = formatSpent(container.usageOf(profile.id).total.value),
                    historyCount = container.historyCount(profile.id),
                    playlistCount = container.playlistCount(profile.id),
                    downloadCount = container.downloadCount(profile.id),
                    onConfirm = {
                        // Karar **yazma çağrısının sonucundan** okunuyor: reddedilen silme
                        // "silindi" gibi görünmez (fail-closed).
                        val outcome = container.deleteProfile(profile.id)
                        deleteStatus =
                            if (outcome is ProfileDeletion.Allowed) null else ProfileDeleteTexts.LAST_PROFILE_REASON
                        deleteTarget = null
                    },
                    onDismiss = { deleteTarget = null },
                )
            }

            if (confirmClearHistory) {
                val before = container.usageToday().total.value
                AlertDialog(
                    onDismissRequest = { confirmClearHistory = false },
                    title = { Text("Geçmişi temizle") },
                    text = {
                        Text(
                            "${activeProfile.name} profilinin izleme geçmişi silinir ve videolar " +
                                "baştan başlar. Bugünkü süre ($before dk) ve bütçe değişmez.",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                // Yalnız geçmiş: `clearHistory` deftere hiç dokunmuyor.
                                container.clearHistory()
                                confirmClearHistory = false
                                historyStatus =
                                    "Geçmiş temizlendi. Bugünkü süre değişmedi: " +
                                        "${container.usageToday().total.value} dk."
                            },
                        ) { Text("Temizle") }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmClearHistory = false }) { Text("Vazgeç") }
                    },
                )
            }

            // **Denetim kaydını temizle** onayı (ticket 18). Sayaç **silmeden önce** okunuyor:
            // onay ekranı ne kaybedileceğini söylemeli, `clearDenials` sonrası sayı zaten 0.
            if (confirmClearDenials) {
                val pending = container.denialCount()
                AlertDialog(
                    onDismissRequest = { confirmClearDenials = false },
                    title = { Text("Denetim kaydını temizle") },
                    text = {
                        Text(
                            "${activeProfile.name} profilinin $pending reddedilen deneme kaydı " +
                                "silinir. İzleme geçmişi, süre ve bütçe değişmez.",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                // Yalnız denetim dosyası (`eytb_audit.db`): geçmiş, bütçe ve
                                // listeler başka dosyalarda, bu çağrı onlara dokunamıyor.
                                val removed = container.clearDenials()
                                confirmClearDenials = false
                                denialStatus = "$removed deneme silindi."
                            },
                        ) { Text("Temizle") }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmClearDenials = false }) { Text("Vazgeç") }
                    },
                )
            }

            // -------------------------------------------------- kanal ekleme profili (2026-12-17)
            // Profil başına kanal yönetimi: **açık profil değişmeden** hedef profil seçilir.
            // Aşağıdaki "Kanal ekle", "Liste içe aktar" ve "Kanallar" kartları seçilen
            // profile yazar/okur; aktif profil (çocuğun kullandığı) aynen kalır.
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Kanal ekleme profili")
                    Text(
                        text = "Hangi profilin kanallarını düzenlemek istiyorsun? Açık profil " +
                            "değişmez; ekleme, çıkarma ve tavanlar seçtiğin profile yazılır.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (profile in profiles) {
                            FilterChip(
                                selected = profile.id == editingProfile.id,
                                onClick = { editingProfileId = profile.id },
                                label = {
                                    Text(
                                        if (profile.id == activeProfile.id) {
                                            "${profile.name} (açık)"
                                        } else {
                                            profile.name
                                        },
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        text = "Şu an düzenlenen: ${editingProfile.name} · ${channels.size} kanal",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            // ---------------------------------------------------------- kanal ekle
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Kanal ekle")
                    Text(
                        text = "Handle (@jawed), kanal URL'si ya da kanal adı yazabilirsin. " +
                            "Eklenen kanal \"${editingProfile.name}\" profiline yazılır.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        label = { Text("@handle, URL ya da ad") },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = !busy && input.isNotBlank(),
                            onClick = {
                                busy = true
                                status = null
                                results = emptyList()
                                val query = input.trim()
                                scope.launch {
                                    val found = withContext(Dispatchers.IO) {
                                        runCatching { container.content.resolveChannel(query) }.getOrNull()
                                    }
                                    busy = false
                                    if (found == null) {
                                        status = "Kanal çözülemedi: \"$query\". URL biçimini denetle."
                                    } else {
                                        add(found)
                                    }
                                }
                            },
                        ) { Text(if (busy) "Aranıyor…" else "Bul ve ekle") }

                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = !busy && input.isNotBlank(),
                            onClick = {
                                busy = true
                                status = null
                                results = emptyList()
                                val query = input.trim()
                                scope.launch {
                                    val found = withContext(Dispatchers.IO) {
                                        runCatching { container.content.searchChannels(query) }
                                            .getOrElse { emptyList() }
                                    }
                                    busy = false
                                    results = found.take(5)
                                    if (found.isEmpty()) status = "Adla sonuç bulunamadı."
                                }
                            },
                        ) { Text("Adla ara") }
                    }

                    status?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }

                    // Adla arama sonuçları: ad + avatar; ekleme yine allowlist yazımıdır.
                    for (summary in results) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ChannelAvatar(url = summary.avatarUrl, name = summary.name)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = summary.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = summary.channelId.value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(onClick = { add(summary) }) { Text("Ekle") }
                        }
                    }
                }
            }

            // ------------------------------------------------------- liste içe aktar
            //
            // Yirmi kanalı tek tek eklemek onboarding'in en büyük sürtünmesiydi (ticket 15).
            // Bölüm **yalnız burada** çiziliyor: ebeveyn ekranı PIN'siz açılmıyor, dolayısıyla
            // içe aktarma çocuk modunda hiç görünmez (yeni yüzey yok, aynı ekran).
            ImportSection(
                container = container,
                profileId = editingProfile.id,
                profileName = editingProfile.name,
            )

            // ----------------------------------------------------- mevcut kanallar
            //
            // Her satırda **tavan** alanı (ticket 24). Alan **boş** = tavan yok, `0` = o
            // kanal hiç açılmaz. Tavan toplam günlük süreden bağımsızdır: ikisinden önce
            // dolan durdurur, o yüzden ayrı bir alan — tek alana sığdırmak "30 dk tavan mı,
            // 30 dk toplam mı" sorusunu ebeveyne bırakırdı.
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    EytbSectionTitle("Kanallar — ${editingProfile.name}")

                    Text(
                        text = "${editingProfile.name} profilinin kanalları. " +
                            "Tavan: bu kanaldan günde en fazla kaç dakika izlenir. " +
                            "Boş bırakırsan tavan yok; 0 yazarsan o kanal bugün hiç açılmaz. " +
                            "Tavanı kaldırınca kanal aynı gün yeniden açılır.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (channels.isEmpty()) {
                        Text(
                            text = "Henüz kanal eklenmedi. Çocuk modunda hiçbir video görünmez.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    for (id in channels) {
                        val channelName = container.channelLabel(editingProfile.id, id)
                        // `key(id)`: satır kimliği **kanala** bağlı. Sıra değişince ya da bir
                        // kanal çıkınca alandaki yazı komşu satıra kaymaz.
                        key(id) {
                            ChannelCapRow(
                                name = channelName,
                                cap = container.channelCap(id, editingProfile.id),
                                onSave = { minutes ->
                                    // Geri bildirim **yazmanın sonucundan** geliyor: "kaydettim"
                                    // deyip yazmamak, bu ekranın en kolay yalanı olurdu.
                                    val written =
                                        container.saveChannelCap(id, minutes, editingProfile.id)
                                    capStatus = when {
                                        !written -> "\"$channelName\" tavanı yazılamadı."
                                        minutes == null -> "\"$channelName\" tavanı kaldırıldı."
                                        else -> "\"$channelName\" tavanı ${minutes.value} dk."
                                    }
                                },
                                onRemove = {
                                    container.removeChannel(id, editingProfile.id)
                                    capStatus =
                                        "\"$channelName\" ${editingProfile.name} listesinden kaldırıldı."
                                },
                            )
                        }
                    }

                    capStatus?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // ------------------------------------------------------- yerel indeks (29)
            //
            // Tam indeks taramasının ilerlemesi: "120/500 video indeksleniyor", sınır ve
            // "Durdur". Kanal listesinin **hemen altında**, çünkü aynı kanallar hakkında.
            IndexSweepSection(container)

            // ---------------------------------------------------------------- bugun
            //
            // "Bugün": toplam + kanal başına dağılım. Sayılar saniyede bir tazelenir, çünkü
            // süre uygulama açıkken **akıyor**: veli ekranı açıkken bile. Ek bir "yenile"
            // düğmesi koymak, sayıyı bir kez doğru, bir kez eski göstermek olurdu.
            TodaySection(container)

            // ------------------------------------------------------- denetim kaydı (18)
            //
            // **Reddedilen denemeler**: çocuğun denenip kapıda reddedilen videoları —
            // zaman, gerekçe, video/kanal. Velinin "bugün ne oldu" sorusunun ikinci yarısı
            // (birincisi yukarıdaki süre dağılımı): "40 dk izlemiş" + "3 kez izinli
            // olmayan bir video denemiş" birlikte bir konuşma zemini olur.
            //
            // Kayıt **cihazda** ve **PIN arkasında**: bu ekranın tek yolu `ParentSession`,
            // çocuk modunda ne çağrılıyor ne gösteriliyor. Hiçbir yere gönderilmiyor.
            val denials = container.denials()
            val deniedTotal = container.denialCount()
            val nowStamp = container.now()
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Reddedilen denemeler")
                    Text(
                        text = buildString {
                            append(if (deniedTotal == 0) "Kayıt yok" else "$deniedTotal deneme")
                            append(" · son ${SqliteDenialLog.KEPT_PER_PROFILE} tanesi tutuluyor")
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "İzin verilmeyen bir video açılmaya çalışıldığında kaydedilir. " +
                            "Bu kayıt yalnız bu cihazda durur; hiçbir sunucuya gönderilmez ve " +
                            "çocuk modunda görünmez.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (denials.isEmpty()) {
                        Text(
                            text = "Bugüne kadar reddedilen bir deneme yok.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    for (denial in denials) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = formatAttemptTime(denial.at, nowStamp, container.clock.zone),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                // Başlık **geçmişten** çözülür; yoksa yalnız kimlik yazılıyor —
                                // uydurma başlık, veliye yanlış bir cümle kurmak olurdu.
                                Text(
                                    text = denial.title ?: denial.video.value,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text =
                                        channelDisplayName(denial.channelName, denial.channel.value),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = denialLabel(denial.reason),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // **Tek düğmeyle temizleme** (ticket 18). Onay **gerekiyor**: geri
                    // dönüşü yok ve kaydın kendisi velinin konuşma zemini.
                    OutlinedButton(
                        enabled = deniedTotal > 0,
                        onClick = { confirmClearDenials = true },
                    ) { Text("Denetim kaydını temizle") }
                    denialStatus?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // ---------------------------------------------------------------- bütçe
            //
            // **Geçmiş** bütçe kartından **ayrı** bir kart (ticket 20). Ayrılık kozmetik
            // değil: "Geçmişi temizle" bütçeyi sıfırlamaz — ikisini aynı kartta göstermek
            // tam da bu karışıklığı üretirdi (iki düğme, tek kutu = tek sayı sanılır).
            // Temizleme yalnız `watch_history` tablosuna dokunur; bütçe ayrı dosyada
            // (`eytb_budget.db`).
            val historyRows = container.history()
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Geçmiş")
                    Text(
                        text = buildString {
                            append("${activeProfile.name}: ${historyRows.total} kayıt")
                            append(" · cihazda, sunucuya gitmez")
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "İzleme geçmişi bu cihazda tutulur; hiçbir sunucuya gönderilmez. " +
                            "Temizlemek bugünkü süreyi ve bütçeyi değiştirmez, videolar yalnız " +
                            "baştan başlar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        enabled = historyRows.total > 0,
                        onClick = { confirmClearHistory = true },
                    ) { Text("Geçmişi temizle") }
                    historyStatus?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // ---------------------------------------------------------------- bütçe
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Günlük süre")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = budgetText,
                            onValueChange = { text -> budgetText = text.filter { it.isDigit() }.take(4) },
                            singleLine = true,
                            label = { Text("dakika") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = budgetText.toIntOrNull()?.let { it in 1..1440 } == true,
                            onClick = {
                                val minutes = budgetText.toIntOrNull() ?: return@Button
                                container.saveBudget(Minutes(minutes.toLong()))
                                budgetStatus = "Günlük süre $minutes dk olarak kaydedildi."
                            },
                        ) { Text("Kaydet") }
                    }
                    // Ticket 42: bütçenin **nasıl** sayıldığı alanın hemen altında.
                    // Metin `ParentTexts` içinde tek yerde (iki ekran aynı olguyu iki
                    // farklı cümleyle anlatmasın) ve ikincil renkte: bilgi, uyarı değil.
                    Text(
                        text = ParentTexts.BUDGET_COUNTING,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    budgetStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    // **Bugün için ek süre** (ADR-0030): yalnız bugünkü döngüye eklenir, yarın
                    // kendiliğinden düşer; bütçesi olmayan profilde düğmeler etkisizdir.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (container.grantBonus(15)) bonusStatus = "Bugün için +15 dk eklendi."
                            },
                        ) { Text("Bugün +15 dk") }
                        OutlinedButton(
                            onClick = {
                                if (container.grantBonus(30)) bonusStatus = "Bugün için +30 dk eklendi."
                            },
                        ) { Text("Bugün +30 dk") }
                    }
                    bonusStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        text = "Süre, izleme penceresi açıldığında sıfırlanır. Video izlemek, feed'de " +
                            "gezinmek ve arka planda ses dinlemek aynı süreyi tüketir; indirilen içerik de öyle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ----------------------------------------------------------- kullanım karnesi
            // **Son 7 günün kanal bazlı süresi** (#26) — bütçe defterinden (gerçek yazılan
            // dakikalar). Çubuk en yüksek kanala göre normalize; feed'de gezinme/arka plan
            // sesi toplamda var ama kanal dağılımında yok (kimlik bilinmez) — not yazılır.
            val usageRows = remember(revision) { container.usageReport(7) }
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Kullanım karnesi")
                    Text(
                        text = "Son 7 günün kanal bazlı izleme süresi (bütçe defterinden). " +
                            "Feed'de gezinme ve arka plan sesi toplama dahildir; kanalı " +
                            "bilinmeyen süre bu dağılımda görünmez.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (usageRows.isEmpty()) {
                        Text(
                            text = "Henüz izleme yok — izleme başlayınca kanal bazlı süre burada birikir.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        for (row in usageRows) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = row.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${row.minutes} dk",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(row.fraction.coerceIn(0f, 1f))
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                    }
                }
            }

            // ------------------------------------------------------------ program penceresi
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("İzleme saati")
                    Text(
                        text = "Her gün aynı pencere. Bu aralığın dışında hiçbir video oynamaz.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it },
                            singleLine = true,
                            label = { Text("başlangıç") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endText,
                            onValueChange = { endText = it },
                            singleLine = true,
                            label = { Text("bitiş") },
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val start = parseTimeOfDay(startText)
                                val end = parseTimeOfDay(endText)
                                windowStatus = when {
                                    start == null || end == null -> "Saat SS:DD biçiminde olmalı (örn. 07:00)."
                                    container.saveWindow(start.first, start.second, end.first, end.second) ->
                                        "İzleme saati ${startText}–${endText} olarak kaydedildi."
                                    else -> "Başlangıç bitişten önce olmalı."
                                }
                            },
                        ) { Text("Kaydet") }
                    }
                    windowStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    // **Hafta sonu ve çoklu pencere** (ADR-0029): virgülle ayrılmış aralıklar;
                    // boş bırakılan grup hafta içiyle aynıdır. Tek pencereyi "Kaydet" yazmak
                    // bu alanları geçersiz kılar (son yazan kazanır, `saveWindow` siler).
                    Text(
                        text = "Hafta sonu / çoklu pencere: saatleri virgülle ayır " +
                            "(örn. 07:00-09:00,16:00-21:00). Boş bırakılan grup hafta içiyle aynıdır.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = weekdayWindowsText,
                        onValueChange = { weekdayWindowsText = it },
                        singleLine = true,
                        label = { Text("hafta içi (Pzt–Cum)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = weekendWindowsText,
                        onValueChange = { weekendWindowsText = it },
                        singleLine = true,
                        label = { Text("hafta sonu (Cmt–Paz)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = {
                            val weekday = WindowCodec.decode(weekdayWindowsText)
                            val weekend = WindowCodec.decode(weekendWindowsText.ifBlank { weekdayWindowsText })
                            windowStatus = when {
                                weekdayWindowsText.isBlank() && weekendWindowsText.isBlank() ->
                                    "En az bir pencere yaz (örn. 07:00-21:00)."
                                weekday.isEmpty() && weekend.isEmpty() ->
                                    "Saat SS:DD-SS:DD biçiminde olmalı (örn. 07:00-21:00)."
                                container.saveWindows(weekday, weekend) ->
                                    "Çoklu / hafta sonu pencere kaydedildi."
                                else -> "Pencere kaydedilemedi."
                            }
                        },
                    ) { Text("Çoklu / hafta sonu kaydet") }
                }
            }

            // ------------------------------------- saat dilimi ve doğrulama (78 · 79)
            //
            // **Sabit cihaz dilimi**: program penceresi bu dilimde hesaplanır; bütün
            // profiller aynı dilimi paylaşır. Değiştirmek PIN ister — bu ekran PIN
            // arkasındadır, çocuk modunda yazma yolu yoktur. **Doğrulama**: yeni gün
            // yalnız sunucu `Date` başlığı ya da aşağıdaki vana ile açılır; vana yalnız
            // zaman doğrulanmamışken görünür.
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Saat dilimi ve doğrulama")
                    val fixedZone = container.deviceZone()
                    val validated = container.isTimeValidated()
                    val validatedDay = container.validatedDay()
                    Text(
                        text = "Sabit saat dilimi: ${fixedZone.id}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Program penceresi bu sabit dilimde hesaplanır; cihazın Android " +
                            "saat dilimi değişse de pencere kaymaz. Bütün profiller aynı " +
                            "dilimi paylaşır. Değiştirmek PIN ister.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = zoneText,
                            onValueChange = { zoneText = it },
                            singleLine = true,
                            label = { Text("saat dilimi (örn. Europe/Istanbul)") },
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                when (val result = container.changeTimeZone(zoneText)) {
                                    is ZoneChange.Changed -> {
                                        zoneText = result.to.id
                                        zoneStatus = "Saat dilimi ${result.to.id} olarak kaydedildi."
                                    }
                                    ZoneChange.Unchanged -> zoneStatus = "Zaten bu dilimde."
                                    ZoneChange.NotParent -> zoneStatus = "PIN gerekli."
                                    ZoneChange.Invalid -> zoneStatus = "Geçersiz saat dilimi kimliği."
                                }
                            },
                        ) { Text("Kaydet") }
                    }
                    OutlinedButton(
                        onClick = {
                            when (val result = container.useDeviceTimeZone()) {
                                is ZoneChange.Changed -> {
                                    zoneText = result.to.id
                                    zoneStatus = "Cihazın dilimi kullanılıyor: ${result.to.id}"
                                }
                                ZoneChange.Unchanged -> zoneStatus = "Zaten cihazın dilimindesin."
                                ZoneChange.NotParent -> zoneStatus = "PIN gerekli."
                                ZoneChange.Invalid -> zoneStatus = "Cihazın dilimi okunamadı."
                            }
                        },
                    ) { Text("Cihaz dilimini kullan") }
                    zoneStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }

                    Text(
                        text = if (validated) {
                            "Saat doğrulandı (son doğrulanmış gün: $validatedDay)."
                        } else {
                            "Saat henüz doğrulanmadı (son doğrulanmış gün: $validatedDay). " +
                                "Yeni gün açılmaz; çevrimiçi olunca birkaç saniyede düzelir."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (container.clockValveVisible()) {
                        OutlinedButton(
                            onClick = {
                                clockStatus = when (val outcome = container.markTimeValidated()) {
                                    is ValveOutcome.Accepted ->
                                        "Saat doğrulanmış sayıldı; denetim kaydına yazıldı."
                                    ValveOutcome.NotParent -> "PIN gerekli."
                                    ValveOutcome.AlreadyValidated -> "Saat zaten doğrulanmış."
                                }
                            },
                        ) { Text("Saati doğrulanmış say") }
                    }
                    clockStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // -------------------------------------------------------------- görünüm
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Görünüm")

                    // **Karanlık mod** (ticket 17, D11). Varsayılan `Sistem`: cihazı izler.
                    AppearanceChoice(
                        title = "Tema",
                        body = "Sistem cihazın gece modunu izler; Açık/Koyu onu ezer.",
                        options = listOf(
                            AppTheme.SYSTEM to "Sistem",
                            AppTheme.LIGHT to "Açık",
                            AppTheme.DARK to "Koyu",
                        ),
                        selected = themeMode,
                        onSelect = { mode ->
                            themeMode = mode
                            container.saveThemeMode(mode)
                        },
                    )

                    // **Feed düzeni** (ticket 17 → 34): varsayılan otomatik — dikeyde liste,
                    // yatayda ızgara. Etiket "Otomatik" çünkü sütun sayısı artık **ölçülen
                    // genişlikten** geliyor (`feedGridLayoutFor`); "Izgara" her genişlikte iki
                    // sütunu sabitler. **Normal istemci yoğunluğu** (spec).
                    AppearanceChoice(
                        title = "Feed düzeni",
                        body = "Otomatik: dikeyde tek sütun, yatayda sığdığı kadar (en fazla üç). " +
                            "Izgara: her genişlikte iki sütun.",
                        options = listOf(
                            FeedLayout.LIST to "Otomatik",
                            FeedLayout.GRID to "Izgara",
                        ),
                        selected = feedLayout,
                        onSelect = { layout ->
                            feedLayout = layout
                            container.saveFeedLayout(layout)
                        },
                    )

                    // **Thumbnail kalitesi**: yüksek = bugünkü davranış (en büyük görsel).
                    AppearanceChoice(
                        title = "Thumbnail kalitesi",
                        body = "Düşük ve orta daha az veri harcar; görsel küçük gelir.",
                        options = listOf(
                            ThumbnailQuality.LOW to "Düşük",
                            ThumbnailQuality.MEDIUM to "Orta",
                            ThumbnailQuality.HIGH to "Yüksek",
                        ),
                        selected = thumbnailQuality,
                        onSelect = { quality ->
                            thumbnailQuality = quality
                            container.saveThumbnailQuality(quality)
                        },
                    )

                    // **Veri tasarrufu** (D12): tavan 480p. Thumbnail'i **ezmez** — iki ayrı
                    // anahtar, gizli bağ yok (ticket 17).
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Veri tasarrufu",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Oynatma en fazla 480p olur. Thumbnail kalitesini değiştirmez.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = dataSaver,
                            onCheckedChange = { enabled ->
                                dataSaver = enabled
                                container.saveDataSaver(enabled)
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sistem renklerini kullan",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                // "Kendi paleti" — hangi paletin çizildiğine Tema satırı karar
                                // veriyor; burada sabit bir renk adı yazmak karanlık modda yalan olurdu.
                                text = "Kapalıyken temanın kendi paleti. Açıkken duvar kâğıdının renkleri.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = dynamicColor,
                            onCheckedChange = { enabled ->
                                dynamicColor = enabled
                                container.saveDynamicColor(enabled)
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Altyazılar varsayılan açık",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                // "Cihaz dilinde" cümlesi şart: seçim cihaz diline uyan parçayla
                                // yapılıyor. Uymayan parça varsa altyazı açılmaz, rastgele dil
                                // seçilmez — yanlış dilde altyazı, altyazısızlıktan kötü.
                                text = "Yeni videolar cihaz dilinde altyazıyla başlar. " +
                                    "Altyazı yoksa ya da dil uymuyorsa açılmaz.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = subtitleDefaultOn,
                            onCheckedChange = { enabled ->
                                subtitleDefaultOn = enabled
                                container.saveSubtitleDefaultOn(enabled)
                            },
                        )
                    }
                }
            }

            // ------------------------------------------------ anonim kullanım sayacı
            // Ürün sahibi kararı (2026-12-18, ADR-0041): **varsayılan açık**, PIN arkasında
            // kapatılabilir. Yalnız rastgele kurulum kimliği + sürüm + Android API seviyesi
            // günde en fazla bir kez gider; içerik/kanal/geçmiş/profil/PIN/cihaz kimliği yok.
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Gizlilik")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Anonim kullanım sayacı",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Açıkken cihazda rastgele üretilen bir kimlik, uygulama sürümü ve " +
                                    "Android API seviyesi günde en fazla bir kez sunucuya gider. Video, " +
                                    "kanal, geçmiş, profil, PIN, cihaz kimliği veya reklam kimliği " +
                                    "gönderilmez; sunucu IP saklamaz. Kapatınca hiçbir şey gönderilmez.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = usageCounterOn,
                            onCheckedChange = { enabled ->
                                usageCounterOn = enabled
                                container.saveUsageCounterEnabled(enabled)
                            },
                        )
                    }
                }
            }

            // ------------------------------------------------------------ tanıtım
            // **Tanıtımı yeniden gör** (ticket 53). Tek eylem, tek sonuç: iki ekran yeniden
            // çizilir. `intro_seen` **yazılmaz** (zaten `true`), PIN sorulmaz (oturum açık),
            // hiçbir ayar değişmez — bu yüzden başka düğme yok: "sıfırla" burada değil.
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Tanıtım")
                    Text(
                        text = "İki ekranlık tanıtımı yeniden gösterir. Hiçbir ayarı değiştirmez; " +
                            "çıkışta buraya dönersin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onReopenIntro) {
                        Text("Tanıtımı yeniden gör")
                    }
                }
            }

            // ------------------------------------------------------------ tanılama (76)
            // **Tek çağrı yeri.** Çocuk modunda bu kart yoktur — çünkü bu ekran (`ParentScreen`)
            // yalnız `Screen.Parent -> if (unlocked)` dalında çağrılıyor. Ayrı bir "gizle"
            // bayrağı bilinçli olarak yok: bayrak unutulabilir, olmayan kod unutulmaz.
            DiagnosticsCard(container = container)

            // ------------------------------------------------------------ güvenlik
            // **PIN değiştir** (ticket 41). Başarılı değişimde oturum `changePin` içinde
            // kapanıyor; `onLock` bunun **rotası**: ebeveyn ekranından çocuk moduna.
            PinChangeSection(container = container, onChanged = onLock)

            Text(
                text = "PIN uygulamayı korur, cihazı değil. Uygulama verisi temizlenirse PIN, " +
                    "kanal listesi ve süre birlikte silinir; bu bir hata değil, kapsam sınırı.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * **Güncellemeleri denetle** (ticket 81 · ADR-0034): ebeveyn ekranındaki **elle** güncelleyici
 * yüzeyi. (Otomatik yüzey: günlük denetim popup'ı — `UpdatePrompt.kt`.)
 *
 * Yalnız PIN arkasındaki ebeveyn ekranında çağrılır. Bu kartın ağı yalnız düğmeye basınca ve
 * IO dispatcher'da çalışır; indirme ancak "İndir ve kur" ile başlar. İndirme/kurulum
 * adımları popup'la aynı sahipten gelir (`UpdateInstaller`): "Bilinmeyen kaynaklardan
 * kurulum" izni yoksa ayarlara yönlendirir; indirilen dosya SHA-256 + imza doğrulamasından
 * geçmeden kurulum ekranı açılmaz (ADR-0034).
 */
@Composable
private fun UpdateCheckCard(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember { currentVersionName(context) }
    var state by remember { mutableStateOf<UpdateUi>(UpdateUi.Idle) }
    // İndirme/kurulum akışı: başlamadıysa denetim sonucu, başladıysa akış görünür.
    val installer = remember { UpdateInstaller(context, container.fetcher) }

    val runCheck: () -> Unit = {
        if (state !is UpdateUi.Checking) {
            state = UpdateUi.Checking
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    checkForUpdate(container.fetcher, currentVersion)
                }
                state = UpdateUi.Checked(result)
            }
        }
    }

    EytbCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EytbSectionTitle(UPDATE_SECTION_TITLE)
            Text(
                text = UPDATE_DESCRIPTION,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Mevcut sürüm: $currentVersion",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (installer.state != null) {
                InstallStateContent(installer = installer, scope = scope)
            } else {
                when (val ui = state) {
                    UpdateUi.Idle -> {
                        OutlinedButton(onClick = runCheck) { Text(UPDATE_CHECK_LABEL) }
                    }
                    UpdateUi.Checking -> {
                        Text(
                            text = UPDATE_CHECKING,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is UpdateUi.Checked -> when (val check = ui.result) {
                        is UpdateCheck.UpToDate -> {
                            Text(
                                text = "Güncel — son sürüm: ${check.current} (mevcut: $currentVersion)",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            OutlinedButton(onClick = runCheck) { Text(UPDATE_CHECK_LABEL) }
                        }
                        is UpdateCheck.Available -> {
                            val info = check.info
                            Text(
                                text = "Yeni sürüm: ${info.version} (mevcut: $currentVersion)",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            info.notesShort?.let { notes ->
                                Text(
                                    text = notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(onClick = { installer.startDownload(scope, info) }) {
                                Text(UPDATE_DOWNLOAD_LABEL)
                            }
                        }
                        is UpdateCheck.Error -> {
                            Text(
                                text = check.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            OutlinedButton(onClick = runCheck) { Text(UPDATE_CHECK_LABEL) }
                        }
                    }
                }
            }
        }
    }
}

/** Güncelleme kartının **denetim** durumu — ağ çağrısı yok, ince veri. İndirme/kurulum
 *  durumları `InstallUi`'dadır (`UpdateInstall.kt`; popup'la paylaşılır). */
private sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data class Checked(val result: UpdateCheck) : UpdateUi
}

/**
 * **Kanal satırı + tavan alanı** (ticket 24).
 *
 * Alan davranışı bilinçli: **boş** = tavan yok (`null` yazılır, tavan **kaldırılır**),
 * `0` = o kanal bugün hiç açılmaz. İkisi aynı şey değil — bu yüzden boşken placeholder'da
 * "tavan yok" yazıyor, "0" ise gerçek bir sınır.
 *
 * Alan kaydedilmiş değerden türüyor (`remember(cap)`): tavan başka bir yerden değişirse
 * (profil değişimi, debug köprüsü) ekran eski sayıyı göstermeye devam etmez. Kaydet
 * düğmesi yalnız **değişiklik varsa** açık: kaydedilmiş değeri yeniden yazmak,
 * "kaydettim" geri bildirimini haksız yere tekrarlamak olurdu.
 */
@Composable
private fun ChannelCapRow(
    name: String,
    cap: Minutes?,
    onSave: (Minutes?) -> Unit,
    onRemove: () -> Unit,
) {
    var text by remember(cap) { mutableStateOf(cap?.value?.toString().orEmpty()) }

    val typed = text.toIntOrNull()
    // Üst sınır depoda da doğrulanıyor; buradaki kontrol ebeveyne düğmeyi **kapalı**
    // gösteriyor, yoksa "kaydettim" deyip yazmayan bir ekran olurdu.
    val valid = text.isBlank() ||
        (typed != null && typed <= ParentStore.MAX_CAP_MINUTES && typed >= 0)
    val unchanged = text.trim() == cap?.value?.toString().orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onRemove) { Text("Kaldır") }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { girilen -> text = girilen.filter { it.isDigit() }.take(4) },
                singleLine = true,
                label = { Text("tavan (dk)") },
                placeholder = { Text("tavan yok") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = valid && !unchanged,
                onClick = {
                    // Boş alan tavanı kaldırır; dolu alan (0 dahil) tavanı yazar.
                    onSave(if (text.isBlank()) null else typed?.let { Minutes(it.toLong()) })
                },
            ) { Text("Kaydet") }
        }
    }
}

/** `07:00` → (7, 0). Geçersizse `null`. */
private fun parseTimeOfDay(text: String): Pair<Int, Int>? {
    val parts = text.trim().split(":", ".").filter { it.isNotBlank() }
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour to minute
}

/**
 * **Görünüm** satırı: başlık + açıklama + iki/üç seçenekli segment düğmesi.
 *
 * Neden segment düğmesi: seçenek sayısı üçü geçmiyor, hepsi aynı anda görünüyor ve seçili
 * olan **tek bakışta** okunuyor. Flow'un ayarlar sayfası bunun yerine "satır · sağda değer ›"
 * + alt sayfa kullanıyor (`docs/design/flow-player-reference.md`); orada seçenek sayısı büyük
 * (26 palet, kalite listesi) — burada alt sayfa açmak için sebep yok.
 */
@Composable
private fun <T> AppearanceChoice(
    title: String,
    body: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                ) {
                    Text(label)
                }
            }
        }
    }
}

/**
 * **"Bugün" kartı** — kendi 2 sn'lik saatiyle **yalnız burası** yeniden çizilir.
 *
 * `usage.value` daha önce `ParentScreen` gövdesinde okunuyordu: her 2 saniyede bütün
 * ebeveyn ekranı (kanal listesi, ayarlar, diyaloglar) yeniden kompoze oluyordu. Durum bu
 * küçük composable'ın içine alındı; dış ekran bu tikten etkilenmiyor.
 */
@Composable
private fun TodaySection(container: AppContainer) {
    val usage = remember { mutableStateOf(container.usageToday()) }
    LaunchedEffect(Unit) {
        while (true) {
            usage.value = container.usageToday()
            delay(2_000L)
        }
    }

    val today = usage.value
    EytbCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EytbSectionTitle("Bugün")
            Text(
                text = buildString {
                    append("${today.total.value} dk geçti")
                    today.budget?.let { append(" · bütçe ${it.value} dk") }
                    today.remaining?.let { append(" · ${it.value} dk kaldı") }
                },
                style = MaterialTheme.typography.bodyLarge,
            )

            // En ağır kanal önce: velinin ilk sorusu "bugün ne kadar, hangi kanaldan".
            val breakdown = today.perChannel.entries.sortedByDescending { it.value.value }
            if (breakdown.isEmpty()) {
                Text(
                    text = "Bugün henüz bir kanaldan izleme yok; süre toplamda görünüyor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for ((channel, minutes) in breakdown) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = channelDisplayName(container.channelName(channel), channel.value),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${minutes.value} dk",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // Kanal bilinmeyen süre (feed'de gezinme) toplamda var, dağılımda yok — farkı
            // gizlemek "kanal toplamları tutmuyor" görüntüsü verirdi.
            val channelLess = today.total.value - breakdown.sumOf { it.value.value }
            if (channelLess > 0L) {
                Text(
                    text = "kanal bilinmeyen: $channelLess dk (feed'de gezinme)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Kanal avatarı. Görsel yükleyici bağımlılığı (Coil) **eklenmedi**: tek ihtiyaç 40 dp'lik
 * bir bitmapti. Ağ hatası ya da boş URL'de baş harf gösterilir; ekran ağ yüzünden düşmez.
 */
@Composable
internal fun ChannelAvatar(url: String?, name: String, size: Int = 40) {
    var bitmap by remember(url) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }

    LaunchedEffect(url) {
        if (url.isNullOrBlank()) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    instanceFollowRedirects = true
                }
                connection.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    val modifier = Modifier.size(size.dp).clip(CircleShape)
    val current = bitmap

    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = channelInitials(name),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
