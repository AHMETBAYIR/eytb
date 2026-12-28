/*
 * eytb — GPL-3.0. **Cihazsız UI testi** (2026-12-27): Robolectric + Compose UI test.
 *
 * Telefon/emülatör yok: composable JVM'de çizilir, semantic ağaç üzerinden sorgulanır.
 * Kilitlenen şeyler: profil seçici iki profili listeliyor, aktif profil "seçili" ile
 * işaretli, dokununca doğru kimlik geri dönüyor (yanlış çocuğun bütçesi yanmasın).
 */
package dev.eytb

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertCountEquals
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId
import dev.eytb.policy.AllowList
import dev.eytb.policy.Minutes
import dev.eytb.policy.Window
import dev.eytb.policy.TimeOfDay
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProfilePickerUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun profile(id: String, name: String, position: Int) =
        Profile(
            id = ProfileId(id),
            name = name,
            position = position,
            allowList = AllowList(emptySet()),
            budget = Minutes(60),
            window = Window(TimeOfDay(7, 0), TimeOfDay(22, 0)),
        )

    @Test
    fun `iki profil listelenir aktif olan isaretlenir ve secim geri doner`() {
        val profiles = listOf(profile("default", "Varsayılan", 0), profile("p-1", "mehmet", 1))
        var picked: ProfileId? = null

        compose.setContent {
            EytbTheme(theme = AppTheme.LIGHT, dynamicColor = false) {
                ProfilePickerScreen(
                    profiles = profiles,
                    active = ProfileId("default"),
                    onPick = { picked = it },
                )
            }
        }

        compose.onNodeWithText("Kim izliyor?").assertIsDisplayed()
        compose.onNodeWithText("Varsayılan").assertIsDisplayed()
        compose.onNodeWithText("mehmet").assertIsDisplayed()
        compose.onNodeWithText("seçili").assertIsDisplayed()
        compose.onAllNodesWithText("seçili").assertCountEquals(1)

        compose.onNodeWithText("mehmet").performClick()
        compose.runOnIdle { assert(picked == ProfileId("p-1")) { "yanlış profil seçildi: $picked" } }
    }
}
