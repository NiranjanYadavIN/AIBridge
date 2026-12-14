package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.example.browser.UrlAllowlist
import com.example.engine.RevaBridgeRuntime
import com.example.protocol.CommandAction
import com.example.protocol.CommandArgs
import com.example.protocol.CommandSource
import com.example.protocol.CommandValidationResult
import com.example.protocol.CommandValidator
import com.example.ui.RevaBrowserScreen
import com.example.ui.theme.RevaBrowserTheme
import com.example.ui.theme.ThemePreference
import java.util.UUID
import kotlinx.coroutines.launch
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
  fun `displays AIBridge home screen, runs diagnostic test, and navigates tabs cleanly`() {
    val vm = RevaBrowserViewModel()
    var jsCallback: ((String?) -> Unit)? = null

    composeTestRule.setContent {
      RevaBrowserTheme(themePreference = ThemePreference.LIGHT) {
        RevaBrowserScreen(viewModel = vm)
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("top_bar_title").assertIsDisplayed().assertTextContains("AIBridge")
    val expectedBadge = if (BuildConfig.CONNECTED_MODE) "Network capable" else "Offline"
    composeTestRule.onNodeWithTag("poc_label").assertIsDisplayed().assertTextContains(expectedBadge)
    composeTestRule.onNodeWithTag("webview_container").assertIsDisplayed()
    composeTestRule.onNodeWithTag("native_result_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("execution_status_indicator").assertIsDisplayed()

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

    composeTestRule.onNodeWithTag("execution_status_indicator").assertTextContains("Success", substring = true)
    composeTestRule.onNodeWithTag("result_success_heading").performScrollTo().assertIsDisplayed().assertTextContains("Success", substring = true)
    composeTestRule.onNodeWithTag("result_page_title_value").performScrollTo().assertIsDisplayed().assertTextContains("RevaBrowser Test")
    composeTestRule.onNodeWithTag("result_test_code_value").performScrollTo().assertIsDisplayed().assertTextContains("K9M4P2T8")
    composeTestRule.onNodeWithTag("run_test_button").assertIsEnabled()

    // Navigate to Automation, Connection, Activity, Settings
    composeTestRule.onNodeWithTag("nav_tab_automation").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("open_fixture_button").performScrollTo().assertIsDisplayed()

    composeTestRule.onNodeWithTag("nav_tab_connection").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("session_toggle_switch").performScrollTo().assertIsDisplayed()

    composeTestRule.onNodeWithTag("nav_tab_activity").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("export_history_button").assertIsDisplayed()

    composeTestRule.onNodeWithTag("nav_tab_settings").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("3.1.0 (code 4)").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `approval bottom sheet displays external request and supports 200 percent font scale`() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
    val runtime = RevaBridgeRuntime.get(context)
    val vm = RevaBrowserViewModel(runtime = runtime)
    runtime.sessionManager.enableSession()
    runtime.coordinator.setForeground(true)

    composeTestRule.setContent {
      CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 2f)) {
        RevaBrowserTheme(themePreference = ThemePreference.DARK) {
          RevaBrowserScreen(viewModel = vm)
        }
      }
    }
    composeTestRule.waitForIdle()

    // Trigger external command to show ApprovalSheet
    val raw = CommandValidator.buildRequestJson(
      UUID.randomUUID().toString(),
      CommandAction.RUN_TEST,
      CommandArgs.Empty,
    )
    val req = (CommandValidator.validateJson(raw, CommandSource.LOCAL_CONTROLLER, "com.test") as CommandValidationResult.Valid).request
    val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
      runtime.coordinator.executeCommand(req, requiresForeground = true)
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("approval_sheet").assertIsDisplayed()
    composeTestRule.onNodeWithTag("approval_allow_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("approval_deny_button").assertIsDisplayed().performClick()
    composeTestRule.waitForIdle()
    job.cancel()
    runtime.stopSessionAndCleanup()
  }
}
