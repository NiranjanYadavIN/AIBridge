package com.revamine.revabridge.controller

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ControllerTests {

  @get:Rule
  val composeTestRule = createAndroidComposeRule<ControllerActivity>()

  @Test
  fun `controller protocol builds targeted explicit intent and verifies matching requestId`() {
    val (reqId, rawJson) = ControllerProtocol.buildRequestJson("RUN_TEST")
    val parsedReq = JSONObject(rawJson)
    assertEquals(1, parsedReq.getInt("protocolVersion"))
    assertEquals(reqId, parsedReq.getString("requestId"))
    assertEquals("RUN_TEST", parsedReq.getString("action"))

    val intent = ControllerProtocol.buildCommandIntent(rawJson)
    assertEquals(ControllerProtocol.ACTION_EXECUTE_DEBUG_COMMAND, intent.action)
    assertEquals(ControllerProtocol.TARGET_PACKAGE, intent.component?.packageName)
    assertEquals(ControllerProtocol.TARGET_ACTIVITY, intent.component?.className)
    assertEquals(rawJson, intent.getStringExtra(ControllerProtocol.EXTRA_REQUEST_JSON))

    val validRespJson = JSONObject()
      .put("protocolVersion", 1)
      .put("requestId", reqId)
      .put("action", "RUN_TEST")
      .put("status", "SUCCEEDED")
      .put("result", JSONObject().put("title", "RevaBrowser Test").put("code", "CTRL1234"))
      .put("error", JSONObject.NULL)
      .toString()

    val parsedOk = ControllerProtocol.extractResponseSummary(reqId, validRespJson)
    assertEquals("SUCCEEDED", parsedOk.status)
    assertTrue(parsedOk.requestIdMatches)
    assertTrue(parsedOk.summary.contains("CTRL1234"))

    val parsedMismatch = ControllerProtocol.extractResponseSummary("different-id", validRespJson)
    assertFalse(parsedMismatch.requestIdMatches)

    val parsedMalformed = ControllerProtocol.extractResponseSummary(reqId, "{not-json")
    assertEquals("INVALID_JSON", parsedMalformed.status)
  }

  @Test
  fun `controller screen dispatches explicit intent and renders matching ActivityResult response`() {
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("controller_title").assertIsDisplayed()
    composeTestRule.onNodeWithTag("ctrl_run_test_button").assertIsDisplayed().performClick()
    composeTestRule.waitForIdle()

    val shadowActivity = Shadows.shadowOf(composeTestRule.activity)
    val startedForResult = shadowActivity.nextStartedActivityForResult
    assertNotNull(startedForResult)
    val startedIntent = startedForResult.intent
    assertEquals(ControllerProtocol.ACTION_EXECUTE_DEBUG_COMMAND, startedIntent.action)
    assertEquals(ControllerProtocol.TARGET_PACKAGE, startedIntent.component?.packageName)
    assertEquals(ControllerProtocol.TARGET_ACTIVITY, startedIntent.component?.className)

    val sentReqJson = startedIntent.getStringExtra(ControllerProtocol.EXTRA_REQUEST_JSON)!!
    val sentReqId = JSONObject(sentReqJson).getString("requestId")

    composeTestRule.onNodeWithTag("ctrl_request_json").performScrollTo().assertIsDisplayed()

    val fakeResultData = Intent().putExtra(
      ControllerProtocol.EXTRA_RESPONSE_JSON,
      JSONObject()
        .put("protocolVersion", 1)
        .put("requestId", sentReqId)
        .put("action", "RUN_TEST")
        .put("status", "SUCCEEDED")
        .put("result", JSONObject().put("title", "RevaBrowser Test").put("code", "IPC98765"))
        .put("error", JSONObject.NULL)
        .toString(),
    )
    shadowActivity.receiveResult(
      startedIntent,
      Activity.RESULT_OK,
      fakeResultData,
    )
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("ctrl_status").performScrollTo().assertTextContains("SUCCEEDED", substring = true)
    composeTestRule.onNodeWithTag("ctrl_summary").performScrollTo().assertTextContains("IPC98765", substring = true)
    composeTestRule.onNodeWithTag("ctrl_response_json").performScrollTo().assertIsDisplayed()
  }
}
