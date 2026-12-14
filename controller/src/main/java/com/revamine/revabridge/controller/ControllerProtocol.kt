package com.revamine.revabridge.controller

import android.content.ComponentName
import android.content.Intent
import java.util.UUID
import org.json.JSONObject

object ControllerProtocol {
  const val TARGET_PACKAGE = "com.revamine.revabrowser.poc"
  const val TARGET_ACTIVITY = "com.example.debug.DebugCommandActivity"
  const val ACTION_EXECUTE_DEBUG_COMMAND =
    "com.revamine.revabrowser.poc.action.EXECUTE_DEBUG_COMMAND"
  const val EXTRA_REQUEST_JSON = "request_json"
  const val EXTRA_RESPONSE_JSON = "response_json"

  fun buildRequestJson(
    action: String,
    args: JSONObject = JSONObject(),
    requestId: String = UUID.randomUUID().toString(),
  ): Pair<String, String> {
    val json = JSONObject()
      .put("protocolVersion", 1)
      .put("requestId", requestId)
      .put("action", action)
      .put("args", args)
      .toString(2)
    return requestId to json
  }

  fun buildCommandIntent(requestJson: String): Intent {
    return Intent(ACTION_EXECUTE_DEBUG_COMMAND)
      .setComponent(ComponentName(TARGET_PACKAGE, TARGET_ACTIVITY))
      .putExtra(EXTRA_REQUEST_JSON, requestJson)
  }

  fun extractResponseSummary(
    expectedRequestId: String,
    rawResponseJson: String?,
  ): ParsedControllerResponse {
    if (rawResponseJson.isNullOrBlank()) {
      return ParsedControllerResponse(
        status = "NO_RESPONSE",
        requestIdMatches = false,
        summary = "No response JSON returned from RevaBridge.",
        prettyJson = "",
      )
    }
    return try {
      val obj = JSONObject(rawResponseJson)
      val respId = obj.optString("requestId", "")
      val status = obj.optString("status", "UNKNOWN")
      val action = obj.optString("action", "")
      val errObj = obj.optJSONObject("error")
      val resObj = obj.optJSONObject("result")
      val summary = when {
        status == "SUCCEEDED" && resObj != null -> "$action succeeded: $resObj"
        errObj != null -> "$action $status: ${errObj.optString("code")} — ${errObj.optString("message")}"
        else -> "$action $status"
      }
      ParsedControllerResponse(
        status = status,
        requestIdMatches = respId.equals(expectedRequestId, ignoreCase = true),
        summary = summary,
        prettyJson = obj.toString(2),
      )
    } catch (_: Exception) {
      ParsedControllerResponse(
        status = "INVALID_JSON",
        requestIdMatches = false,
        summary = "Malformed JSON response received.",
        prettyJson = rawResponseJson,
      )
    }
  }
}

data class ParsedControllerResponse(
  val status: String,
  val requestIdMatches: Boolean,
  val summary: String,
  val prettyJson: String,
)
