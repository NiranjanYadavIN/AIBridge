package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.browser.UrlAllowlist
import com.example.ui.RevaBrowserScreen
import com.example.ui.theme.RevaBrowserTheme
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RevaBrowserScreenTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `displays top bar, badge, run button, status indicator, and updates on test success`() {
    val vm = RevaBrowserViewModel()
    var jsCallback: ((String?) -> Unit)? = null

    composeTestRule.setContent {
      RevaBrowserTheme {
        RevaBrowserScreen(viewModel = vm)
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("top_bar_title").assertIsDisplayed().assertTextContains("RevaBrowser")
    composeTestRule.onNodeWithTag("poc_label").assertIsDisplayed().assertTextContains("Proof of Concept")
    composeTestRule.onNodeWithTag("webview_container").assertIsDisplayed()
    composeTestRule.onNodeWithTag("native_result_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("execution_status_indicator").assertIsDisplayed()

    // Rebind bridge deterministically for Compose test under Robolectric
    composeTestRule.runOnUiThread {
      vm.bindWebViewBridge(
        loadUrl = {},
        evaluateJavascript = { _, cb -> jsCallback = cb },
      )
      vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("execution_status_indicator").assertTextContains("Ready")
    composeTestRule.onNodeWithTag("run_test_button").assertIsEnabled().performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("execution_status_indicator").assertTextContains("Running")
    composeTestRule.onNodeWithTag("run_test_button").assertIsNotEnabled()

    composeTestRule.runOnUiThread {
      vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
      jsCallback?.invoke(
        JSONObject.quote(
          JSONObject()
            .put("title", "RevaBrowser Test")
            .put("hasCodeElement", true)
            .put("code", "K9M4P2T8")
            .toString()
        )
      )
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("execution_status_indicator").assertTextContains("Success")
    composeTestRule.onNodeWithTag("result_success_heading").performScrollTo().assertIsDisplayed().assertTextContains("Test successful")
    composeTestRule.onNodeWithTag("result_page_title_value").performScrollTo().assertIsDisplayed().assertTextContains("RevaBrowser Test")
    composeTestRule.onNodeWithTag("result_test_code_value").performScrollTo().assertIsDisplayed().assertTextContains("K9M4P2T8")
    composeTestRule.onNodeWithTag("run_test_button").assertIsEnabled()
  }
}
