package dev.eytb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.eytb.auth.PinChangeResult
import dev.eytb.auth.PinHasher
import dev.eytb.auth.PinRule
import java.time.Duration
import kotlinx.coroutines.launch

/**
 * **PIN değiştir** bölümü (ticket 41): mevcut PIN → yeni → yeni (tekrar), tek kartta.
 *
 * Üç alan **tek ekranda** duruyor (spec): sihirbaz adımı yok, çünkü kural zaten üç değerin
 * hepsini birden istiyor ve adım adım ekran "hangi adımdaydım" sorusunu doğurur. Hangi
 * adımda ne olduğunu **cümle** söylüyor ([pinChangeMessage]): "Mevcut PIN yanlış",
 * "Yeni PIN'ler uyuşmuyor", "Bu PIN zayıf: …".
 *
 * Kurallar burada **değil**, `:auth`'ta ([dev.eytb.auth.PinChange]): mevcut PIN doğrulaması,
 * deneme merdiveni, kilitliyken ret, zayıf PIN. Bu dosyanın işi yalnız metin ve düğme —
 * yani kural iki yerde yaşamıyor.
 *
 * Yoğunluk normal istemci: diğer ayar kartlarıyla aynı alan ve 48 dp düğmeler. Kısıt
 * politikada, görünümde değil (AGENTS.md §Değişmezler: hedef kitle 6–15).
 */
@Composable
internal fun PinChangeSection(container: AppContainer, onChanged: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    // PBKDF2 (doğrulama + yeni PIN hash'i) ana iş parçacığında koşmaz: değiştirme
    // sürerken düğmeler kilitlenir, düğme "Denetleniyor…" der.
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Kilit kararı **kayıtlı bitiş anından** okunuyor (`AttemptState.lockedUntil`, güvenilir
    // saat): kilitliyken düğme hiç açılmıyor. Merdivenin kendisi `:auth`'ta; burada yalnız
    // "şu an kilitli mi" sorusu var.
    val lockedNow = container.session.lockedUntil()
        ?.let { it.isAfter(container.session.now()) } == true

    EytbCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EytbSectionTitle("Güvenlik")
            Text(
                text = "PIN'i değiştirmek mevcut PIN'i bilmeyi gerektirir. Değişimden sonra " +
                    "ebeveyn modu kapanır: yeni PIN'i az önce girmiş olmak uygulamayı açık bırakmaz.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when {
                lockedNow -> Text(
                    text = "Kilitli — deneme merdiveni doldu. Bekleme bitmeden PIN değiştirilemez: " +
                        "kilitli kapıyı açan bir yol, kilidi anlamsız kılardı.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )

                !open -> OutlinedButton(
                    onClick = {
                        open = true
                        message = null
                    },
                ) { Text("PIN değiştir") }

                else -> {
                    PinField(
                        value = current,
                        label = "Mevcut PIN",
                        onValueChange = { current = it },
                        enabled = !busy,
                    )
                    PinField(
                        value = newPin,
                        label = "Yeni PIN",
                        onValueChange = { newPin = it },
                        enabled = !busy,
                    )
                    PinField(
                        value = confirm,
                        label = "Yeni PIN (tekrar)",
                        onValueChange = { confirm = it },
                        enabled = !busy,
                    )

                    message?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = !busy &&
                                current.length == PinHasher.PIN_LENGTH &&
                                newPin.length == PinHasher.PIN_LENGTH &&
                                confirm.length == PinHasher.PIN_LENGTH,
                            onClick = {
                                if (busy) return@Button
                                val currentPin = current
                                val nextPin = newPin
                                val confirmPin = confirm
                                busy = true
                                scope.launch {
                                    try {
                                        // PBKDF2 `Dispatchers.Default`'ta: ekran donmaz.
                                        val result = container.changePinSuspend(currentPin, nextPin, confirmPin)
                                        if (result is PinChangeResult.Changed) {
                                            current = ""
                                            newPin = ""
                                            confirm = ""
                                            message = null
                                            open = false
                                            // Oturum `changePin` içinde kapandı; burası **rota**:
                                            // ebeveyn ekranından çocuk moduna dönülüyor.
                                            onChanged()
                                        } else {
                                            message = pinChangeMessage(result)
                                            // Yanlış mevcut PIN'de alan temizlenir: sıradaki deneme
                                            // sıfırdan yazılsın (kapı ekranıyla aynı davranış).
                                            if (result is PinChangeResult.WrongCurrent) current = ""
                                        }
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) { Text(if (busy) "Denetleniyor…" else "PIN'i değiştir") }

                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                open = false
                                current = ""
                                newPin = ""
                                confirm = ""
                                message = null
                            },
                        ) { Text("Vazgeç") }
                    }
                }
            }
        }
    }
}

/**
 * Sonuç → **tek cümle**. Saf fonksiyon: `:app`'in JVM testlerinde doğrulanabilir ve
 * "hangi adımda ne olduğu yazıyor" iddiası buradan okunuyor.
 *
 * `null` yalnız başarıda: başarıda cümle değil **rota** değişiyor.
 */
internal fun pinChangeMessage(result: PinChangeResult): String? = when (result) {
    is PinChangeResult.Changed -> null
    is PinChangeResult.Locked -> "Kilitli — ${result.remaining.mmss()} sonra tekrar dene."
    is PinChangeResult.Unavailable -> "PIN kaydı okunamadı; uygulama kilitli."
    is PinChangeResult.Incomplete -> "Mevcut PIN 6 hane olmalı."
    is PinChangeResult.WrongCurrent ->
        if (result.cooldown > Duration.ZERO) {
            "Mevcut PIN yanlış. ${result.cooldown.mmss()} bekle."
        } else {
            "Mevcut PIN yanlış."
        }

    is PinChangeResult.Weak -> "Bu PIN zayıf: ${pinRuleText(result.rule)}"
    is PinChangeResult.Mismatch -> "Yeni PIN'ler uyuşmuyor."
}

/**
 * Kuralın cümlesi. Metin **burada** (`:app`), kural `:auth`'ta: gerekçe enum'ı taşınır,
 * cümleyi arayüz kurar (`DenyReason` → `denySentence` ile aynı sözleşme).
 */
internal fun pinRuleText(rule: PinRule): String = when (rule) {
    PinRule.NOT_SIX_DIGITS -> "6 hane olmalı."
    PinRule.REPEATED -> "aynı rakam tekrar ediyor (111111 gibi)."
    PinRule.SEQUENCE -> "sıralı rakamlar (123456 gibi)."
}
