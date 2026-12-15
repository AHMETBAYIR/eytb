package dev.eytb

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.eytb.auth.AttemptGate
import dev.eytb.auth.AttemptLimiter
import dev.eytb.auth.PinHasher
import dev.eytb.auth.PinSetupResult
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PIN girişi: **gerçek** `BasicTextField` (donanım klavyesi ve TalkBack çalışsın) artı
 * 48 dp tuş takımı (`docs/research/ticket-04-pin-parent-mode.md` §5).
 *
 * PIN hiçbir yerde ekrana yazılmaz, `rememberSaveable`'a konmaz, loglanmaz. Ekranlar
 * arası taşınan tek şey deneme sonucudur.
 *
 * Chrome üslup D: düz app bar (`titleLarge` bold), sıcak `background`, 12 dp yan boşluk,
 * 16 dp köşeli `elevation 0` kart. **Mantık ve metinler değişmedi.**
 */

// ------------------------------------------------------------------ ilk çalıştırma

/**
 * Yalnızca `setup_done` **false** iken erişilebilir; PIN'in oluşturulabildiği tek yer.
 */
@Composable
fun FirstRunScreen(container: AppContainer, onDone: () -> Unit) {
    var step by remember { mutableStateOf(Step.Set) }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // PBKDF2 (600 000 tur) ana iş parçacığında koşmaz: kaydederken düğmeler kilitlenir,
    // ekran "Kaydediliyor…" der.
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val current = if (step == Step.Set) first else second
    val setter: (String) -> Unit = { if (step == Step.Set) first = it else second = it }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding(),
    ) {
        EytbTopBar(title = "eytb")
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EytbMetrics.SideInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = when (step) {
                            Step.Set -> "Ebeveyn PIN'i belirle (6 hane)"
                            Step.Confirm -> "PIN'i tekrar gir"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = when (step) {
                            Step.Set ->
                                "Bu PIN ebeveyn modunu açar: kanal listesi, günlük süre ve izleme saati " +
                                    "yalnızca buradan değişir. PIN'i unutursan giriş ekranındaki " +
                                    "«PIN'i unuttum» tüm veriyi silip kurulumu geri alır."
                            Step.Confirm -> "İki giriş aynı olmalı."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    PinField(value = current, onValueChange = setter, enabled = !busy)
                    PinPad(
                        enabled = !busy,
                        onDigit = { d ->
                            if (!busy && current.length < PinHasher.PIN_LENGTH) setter(current + d)
                        },
                        onBackspace = { if (!busy) setter(current.dropLast(1)) },
                        onClear = { if (!busy) setter("") },
                    )

                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }

                    Button(
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        enabled = !busy && current.length == PinHasher.PIN_LENGTH,
                        onClick = {
                            if (busy) return@Button
                            error = null
                            when (step) {
                                Step.Set -> {
                                    step = Step.Confirm
                                    second = ""
                                }

                                Step.Confirm -> {
                                    when {
                                        first != second -> {
                                            error = "PIN'ler eşleşmedi. Baştan dene."
                                            step = Step.Set
                                            first = ""
                                            second = ""
                                        }

                                        // Kural `:auth`'ta (`PinRules`): kurulum, PIN
                                        // değiştirmeyle **aynı** kapıdan geçer. Zayıf PIN
                                        // kaydedilmez ve hangi kurala takıldığı yazar.
                                        else -> {
                                            busy = true
                                            val pinToSave = first
                                            scope.launch {
                                                // KDF ana iş parçacığında değil.
                                                val saved = withContext(Dispatchers.Default) {
                                                    container.completeSetup(pinToSave)
                                                }
                                                busy = false
                                                when (saved) {
                                                    is PinSetupResult.Saved -> onDone()

                                                    is PinSetupResult.Weak -> {
                                                        error = "Bu PIN zayıf: ${pinRuleText(saved.rule)}"
                                                        step = Step.Set
                                                        first = ""
                                                        second = ""
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    ) {
                        Text(
                            when {
                                busy -> "Kaydediliyor…"
                                step == Step.Set -> "Devam"
                                else -> "PIN'i kaydet"
                            },
                        )
                    }
                }
            }

            Text(
                text = "PIN uygulamayı korur, cihazı değil: Ayarlar'dan uygulama verisi " +
                    "temizlenirse PIN, kanal listesi ve süre birlikte silinir.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}

/** İlk çalıştırma akışının iki adımı. */
private enum class Step { Set, Confirm }

// ------------------------------------------------------------------------- kapı

/**
 * **Ebeveyn modu** kapısı: 6 hane, deneme merdiveni, kalıcı bekleme sayacı.
 *
 * Bekleme **kayıtlı bitiş anından** okunur (`AttemptState.lockedUntil`, güvenilir saat
 * zamanı); süreç öldürülüp açılsa da sayaç kısalmaz. Kilitliyken giriş kapalıdır ve KDF
 * hiç çalışmaz.
 */
@Composable
internal fun PinGateScreen(
    container: AppContainer,
    onUnlocked: () -> Unit,
    onCancel: () -> Unit,
    onSelectTab: (EytbTab) -> Unit = { onCancel() },
) {
    val session = container.session
    val scope = rememberCoroutineScope()

    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var failedCount by remember { mutableIntStateOf(session.failedCount()) }
    var lockedUntil by remember { mutableStateOf(session.lockedUntil()) }
    var message by remember { mutableStateOf<String?>(null) }
    var clockTick by remember { mutableStateOf(session.now()) }

    // Bekleme bitti mi? Sayacı saniyede bir tazele; kararın kendisi kayıtlı bitiş anına dayanıyor.
    LaunchedEffect(lockedUntil) {
        val until = lockedUntil ?: return@LaunchedEffect
        while (true) {
            clockTick = session.now()
            if (!clockTick.isBefore(until)) {
                lockedUntil = session.lockedUntil()
                break
            }
            delay(1_000)
        }
    }

    val remaining: Duration? = lockedUntil
        ?.takeIf { clockTick.isBefore(it) }
        ?.let { Duration.between(clockTick, it) }
    val locked = remaining != null

    if (resetting) {
        ResetFlowScreen(
            container = container,
            onCancel = { resetting = false },
            onSelectTab = onSelectTab,
        )
        return
    }

    LaunchedEffect(Unit) {
        when (val gate = session.gate()) {
            is AttemptGate.Locked -> lockedUntil = gate.until
            is AttemptGate.Open -> failedCount = gate.failedCount
        }
    }

    EytbScreenScaffold(
        title = "Ebeveyn modu",
        tab = EytbTab.Parent,
        onSelect = onSelectTab,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EytbMetrics.SideInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "6 haneli PIN'i gir.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    PinField(
                        value = pin,
                        enabled = !locked && !busy,
                        onValueChange = { entered -> if (!locked && !busy) pin = entered },
                    )

                    PinPad(
                        enabled = !locked && !busy,
                        onDigit = { d -> if (!locked && !busy && pin.length < PinHasher.PIN_LENGTH) pin += d },
                        onBackspace = { if (!locked && !busy) pin = pin.dropLast(1) },
                        onClear = { if (!locked && !busy) pin = "" },
                    )

                    // Merdiven metni: kaç ücretsiz deneme kaldı, ya da bekleme.
                    Text(
                        text = when {
                            remaining != null -> "Kilitli — ${remaining.mmss()} sonra tekrar dene."
                            failedCount < AttemptLimiter.FREE_ATTEMPTS ->
                                "${AttemptLimiter.FREE_ATTEMPTS - failedCount} deneme kaldı."
                            failedCount == AttemptLimiter.FREE_ATTEMPTS ->
                                "Sonraki hatalı denemede bekleme başlar."
                            else -> "Sonraki hatalı deneme 30 sn bekletir."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (locked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    message?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }

                    Text(
                        text = "Hatalı denemeler kaydedilir; uygulamayı kapatmak bekleme süresini kısaltmaz.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            modifier = Modifier.weight(1f).height(56.dp),
                            enabled = !locked && !busy && pin.length == PinHasher.PIN_LENGTH,
                            onClick = {
                                if (busy) return@Button
                                busy = true
                                scope.launch {
                                    try {
                                        // PBKDF2 `Dispatchers.Default`'ta: kapı donmaz.
                                        when (val result = session.attempt(pin)) {
                                            AttemptResult.Unlocked -> {
                                                pin = ""
                                                onUnlocked()
                                            }

                                            AttemptResult.Incomplete -> message = "PIN 6 hane olmalı."

                                            is AttemptResult.Cooling -> {
                                                pin = ""
                                                lockedUntil = session.now().plus(result.remaining)
                                                message = "Çok fazla hatalı deneme."
                                            }

                                            is AttemptResult.Wrong -> {
                                                pin = ""
                                                failedCount = result.failedCount
                                                if (result.cooldown > Duration.ZERO) {
                                                    lockedUntil = session.now().plus(result.cooldown)
                                                    message = "Hatalı PIN. ${result.cooldown.mmss()} bekle."
                                                } else {
                                                    message = "Hatalı PIN."
                                                }
                                            }

                                            AttemptResult.Unavailable -> message = "PIN kaydı okunamadı; uygulama kilitli."
                                        }
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) { Text(if (busy) "Denetleniyor…" else "Giriş") }

                        OutlinedButton(
                            modifier = Modifier.height(56.dp),
                            enabled = !busy,
                            onClick = onCancel,
                        ) { Text("Vazgeç") }
                    }

                    // **Unutulan PIN** (ticket 45): PIN değiştirme eski PIN'i ister; bu yol
                    // istemez ama bedeli bütün veridir. İkincil bağlantı bilinçli — giriş
                    // düğmesiyle aynı görsel ağırlıkta olsaydı yanlışlıkla basılırdı.
                    TextButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !locked && !busy,
                        onClick = { resetting = true },
                    ) { Text("PIN'i unuttum") }

                    Text(
                        text = "PIN değiştirmek eski PIN'i ister. Bu yol tüm veriyi silip " +
                            "uygulamayı ilk kuruluma döndürür.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = "Günlük süre: ${container.budget()?.value ?: "ayarlanmadı"} dk · " +
                    "pencere: ${container.window()?.let { "${it.start}-${it.end}" } ?: "ayarlanmadı"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}

// ------------------------------------------------------------------- fail-closed

/**
 * `setup_done` var ama PIN kaydı yok/bozuk. Buradan **hiçbir** yol yok: "kurulum
 * yapılmamış" varsayımına düşmek, kaydı bozana yeni PIN kurma hakkı vermek olurdu.
 *
 * Tek meşru çıkış **sıfırlama** (ticket 45): kayıt okunamıyorsa doğrulanacak bir PIN de
 * yoktur, yani eski PIN'i sormak anlamsız. Sıfırlama kurulumu geri alır — yeni PIN
 * *vermez*; bu yüzden kapı açılmıyor, veri siliniyor.
 */
@Composable
fun FailClosedScreen(container: AppContainer) {
    var resetting by remember { mutableStateOf(false) }

    if (resetting) {
        ResetFlowScreen(container = container, onCancel = { resetting = false })
        return
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding()
                .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EytbCard {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Uygulama kilitli", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "PIN kaydı okunamadı. Güvenlik gereği uygulama açılmıyor: kaydı bozan " +
                        "birinin yeni PIN belirlemesine izin verilmez.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Tek çıkış veriyi sıfırlamak: aşağıdaki düğme ya da Ayarlar → " +
                        "Uygulamalar → eytb → Depolama → Verileri temizle. İkisi de PIN'i, kanal " +
                        "listesini ve günlük süreyi birlikte siler.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                TextButton(onClick = { resetting = true }) { Text("Tüm veriyi sıfırla") }
            }
        }
    }
}

// ---------------------------------------------------------------- ortak parçalar

/** 6 hane, maskeli alan. Girdi yalnızca rakam; uzunluk PIN_LENGTH ile sınırlı. */
@Composable
internal fun PinField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean = true,
    label: String = "PIN (6 hane)",
) {
    OutlinedTextField(
        value = value,
        onValueChange = { text ->
            onValueChange(text.filter { it.isDigit() }.take(PinHasher.PIN_LENGTH))
        },
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 48 dp tuş takımı: `input tap` ile de sürülebilir, TalkBack da okur. */
@Composable
internal fun PinPad(
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    enabled: Boolean = true,
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("C", "0", "⌫"),
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (key in row) {
                    OutlinedButton(
                        enabled = enabled,
                        modifier = Modifier.weight(1f).height(56.dp),
                        onClick = {
                            when (key) {
                                "C" -> onClear()
                                "⌫" -> onBackspace()
                                else -> onDigit(key[0])
                            }
                        },
                    ) { Text(key, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}
