/*
 * eytb — GPL-3.0. **Cihazsız UI testi** (2026-12-27): beş sekme sabittir (AGENTS değişmezi).
 * Alt çubukta tam olarak İzle · Kanallar · Geçmiş · Listeler · Ebeveyn görünür ve dokunma
 * doğru sekmeyi geri döndürür; telefon/emülatör gerekmez.
 */
package dev.eytb

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChromeUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `bes sekme gorunur ve secim dogru sekmeyi dondurur`() {
        var selected: EytbTab? = null
        compose.setContent {
            EytbTheme(theme = AppTheme.LIGHT, dynamicColor = false) {
                Box {
                    EytbBottomBar(selected = EytbTab.Watch, onSelect = { selected = it })
                }
            }
        }
        for (tab in EytbTab.entries) {
            compose.onNodeWithText(tab.label).assertIsDisplayed()
        }
        compose.onNodeWithText("Ebeveyn").performClick()
        compose.runOnIdle { assertEquals(EytbTab.Parent, selected) }
    }
}
