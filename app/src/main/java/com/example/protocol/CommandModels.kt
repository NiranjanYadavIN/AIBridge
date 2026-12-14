package com.example.protocol

import org.json.JSONObject

enum class CommandAction(val wireName: String) {
  RUN_TEST("RUN_TEST"),
  OPEN_FIXTURE("OPEN_FIXTURE"),
  READ_FIXTURE("READ_FIXTURE"),
  CLICK_FIXTURE("CLICK_FIXTURE"),
  FILL_FIXTURE("FILL_FIXTURE"),
  OPEN_PUBLIC_DEMO("OPEN_PUBLIC_DEMO");

  companion object {
    fun fromWire(value: String?): CommandAction? = entries.firstOrNull { it.wireName == value }
  }
}

enum class CommandSource(val label: String) {
  MANUAL("Manual"),
  CHAT_IMPORT("Chat command (pasted)"),
  LOCAL_CONTROLLER("Controller"),
  RELAY("Relay"),
}

enum class FixtureField(val wireName: String) {
  HEADING("heading"),
  MESSAGE("message"),
  COUNTER("counter"),
  INPUT("input");

  companion object {
    fun fromWire(value: String?): FixtureField? = entries.firstOrNull { it.wireName == value }
  }
}

enum class FixtureTarget(val wireName: String) {
  INCREMENT("increment"),
  RESET("reset");

  companion object {
    fun fromWire(value: String?): FixtureTarget? = entries.firstOrNull { it.wireName == value }
  }
}

enum class CommandStatus(val wireName: String) {
  SUCCEEDED("SUCCEEDED"),
  FAILED("FAILED"),
  CANCELLED("CANCELLED"),
  EXPIRED("EXPIRED"),
  DENIED("DENIED");

  companion object {
    fun fromWire(value: String?): CommandStatus? = entries.firstOrNull { it.wireName == value }
  }
}

enum class ErrorCode(val wireName: String) {
  INVALID_REQUEST("INVALID_REQUEST"),
  UNSUPPORTED_ACTION("UNSUPPORTED_ACTION"),
  FORBIDDEN_TARGET("FORBIDDEN_TARGET"),
  UNAUTHORIZED("UNAUTHORIZED"),
  BUSY("BUSY"),
  NOT_READY("NOT_READY"),
  NOT_FOREGROUND("NOT_FOREGROUND"),
  USER_DENIED("USER_DENIED"),
  TIMEOUT("TIMEOUT"),
  CANCELLED("CANCELLED"),
  PAGE_LOAD_FAILED("PAGE_LOAD_FAILED"),
  BLOCKED_NAVIGATION("BLOCKED_NAVIGATION"),
  DOM_MISSING("DOM_MISSING"),
  INVALID_DOM_VALUE("INVALID_DOM_VALUE"),
  JS_FAILED("JS_FAILED"),
  RENDERER_GONE("RENDERER_GONE"),
  NETWORK_UNAVAILABLE("NETWORK_UNAVAILABLE"),
  DEVICE_OFFLINE("DEVICE_OFFLINE"),
  SESSION_REVOKED("SESSION_REVOKED"),
  EXPIRED("EXPIRED"),
  CONFLICT("CONFLICT"),
  INTERNAL_ERROR("INTERNAL_ERROR"),
}

sealed interface CommandArgs {
  data object Empty : CommandArgs
  data class ReadFixture(val field: FixtureField) : CommandArgs
  data class ClickFixture(val target: FixtureTarget) : CommandArgs
  data class FillFixture(val text: String) : CommandArgs
}

data class CommandRequest(
  val protocolVersion: Int,
  val requestId: String,
  val action: CommandAction,
  val args: CommandArgs,
  val source: CommandSource,
  val sourceOrigin: String,
  val payloadHash: String,
  val leaseId: String? = null,
) {
  fun targetSummary(): String = when (args) {
    is CommandArgs.Empty -> when (action) {
      CommandAction.RUN_TEST -> "test.html"
      CommandAction.OPEN_FIXTURE -> "automation_fixture.html"
      CommandAction.OPEN_PUBLIC_DEMO -> "https://example.com/"
      else -> action.wireName
    }
    is CommandArgs.ReadFixture -> "field:${args.field.wireName}"
    is CommandArgs.ClickFixture -> "target:${args.target.wireName}"
    is CommandArgs.FillFixture -> "input (${args.text.codePointCount(0, args.text.length)} chars)"
  }

  fun fillPreviewOrNull(): String? = (args as? CommandArgs.FillFixture)?.text
}

data class CommandError(
  val code: ErrorCode,
  val message: String,
)

data class CommandResponse(
  val protocolVersion: Int = PROTOCOL_VERSION,
  val requestId: String,
  val action: CommandAction,
  val status: CommandStatus,
  val startedAt: String,
  val finishedAt: String,
  val durationMs: Long,
  val result: JSONObject? = null,
  val error: CommandError? = null,
) {
  fun toJsonObject(): JSONObject {
    val obj = JSONObject()
      .put("protocolVersion", protocolVersion)
      .put("requestId", requestId)
      .put("action", action.wireName)
      .put("status", status.wireName)
      .put("startedAt", startedAt)
      .put("finishedAt", finishedAt)
      .put("durationMs", durationMs.coerceAtLeast(0L))
    if (result != null) {
      obj.put("result", result)
    } else {
      obj.put("result", JSONObject.NULL)
    }
    if (error != null) {
      obj.put(
        "error",
        JSONObject()
          .put("code", error.code.wireName)
          .put("message", error.message.take(512)),
      )
    } else {
      obj.put("error", JSONObject.NULL)
    }
    return obj
  }

  fun toJsonString(): String = toJsonObject().toString()

  companion object {
    const val PROTOCOL_VERSION = 1
  }
}
