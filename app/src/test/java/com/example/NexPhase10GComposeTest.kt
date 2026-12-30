package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.localization.IndonesianLocalization
import com.example.feature.tenant.localization.presentation.TenantLocalizationPanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase10GComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun localization_panel_renders_timezones_calendar_register_and_doc_disclaimer_for_owner() {
    composeTestRule.setContent {
      NexHRTheme {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
          TenantLocalizationPanel(
            config = IndonesianLocalization.defaultTenantLocalization("tenant-nex-demo"),
            canManageCompany = true,
            onSelectTimezone = {},
            onSelectLanguage = {},
            onSelectCutiBersama = {},
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("loc_settings_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("loc_tz_WIB").assertExists()
    composeTestRule.onNodeWithTag("loc_tz_WITA").assertExists()
    composeTestRule.onNodeWithTag("loc_tz_WIT").assertExists()
    composeTestRule.onNodeWithTag("loc_calendar_notice_card").assertExists()
    composeTestRule.onNodeWithTag("loc_docs_disclaimer_card").assertExists()
  }

  @Test
  fun localization_panel_hides_mutation_controls_for_read_only_actor() {
    composeTestRule.setContent {
      NexHRTheme {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
          TenantLocalizationPanel(
            config = IndonesianLocalization.defaultTenantLocalization("tenant-nex-demo"),
            canManageCompany = false,
            onSelectTimezone = {},
            onSelectLanguage = {},
            onSelectCutiBersama = {},
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("loc_tz_WIB").assertDoesNotExist()
    composeTestRule.onNodeWithTag("loc_lang_en").assertDoesNotExist()
    composeTestRule.onNodeWithTag("loc_cuti_bersama_btn").assertDoesNotExist()
  }
}
