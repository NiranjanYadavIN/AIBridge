package com.example.protocol

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

sealed interface CommandValidationResult {
  data class Valid(val request: CommandRequest) : CommandValidationResult
  data class Invalid(
    val code: ErrorCode,
    val message: String,
    val requestId: String? = null,
    val action: CommandAction? = null,
  ) : CommandValidationResult
}

object CommandValidator {
  const val PROTOCOL_VERSION = 1
  const val MAX_JSON_BYTES = 16 * 1024
  const val MAX_FILL_CODE_POINTS = 120
  private val UUID_REGEX =
    Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
  private val ALLOWED_TOP_LEVEL_KEYS = setOf("protocolVersion", "requestId", "action", "args")

  fun validateJson(
    rawJson: String?,
    source: CommandSource,
    sourceOrigin: String,
    leaseId: String? = null,
  ): CommandValidationResult {
    if (rawJson.isNullOrBlank()) {
      return CommandValidationResult.Invalid(ErrorCode.INVALID_REQUEST, "Empty command payload.")
    }
    val byteSize = rawJson.toByteArray(StandardCharsets.UTF_8).size
    if (byteSize > MAX_JSON_BYTES) {
      return CommandValidationResult.Invalid(
        ErrorCode.INVALID_REQUEST,
        "Command payload exceeds 16 KiB limit.",
      )
    }

    val obj = try {
      val tokener = JSONTokener(rawJson)
      val parsed = tokener.nextValue()
      if (tokener.nextClean() != '\u0000') {
        return CommandValidationResult.Invalid(ErrorCode.INVALID_REQUEST, "Unexpected trailing content.")
      }
      parsed as? JSONObject
        ?: return CommandValidationResult.Invalid(ErrorCode.INVALID_REQUEST, "Command must be a JSON object.")
    } catch (_: JSONException) {
      return CommandValidationResult.Invalid(ErrorCode.INVALID_REQUEST, "Malformed JSON payload.")
    }

    val keys = obj.keys().asSequence().toSet()
    if (!ALLOWED_TOP_LEVEL_KEYS.containsAll(keys) || !keys.containsAll(ALLOWED_TOP_LEVEL_KEYS)) {
      return CommandValidationResult.Invalid(
        ErrorCode.INVALID_REQUEST,
        "Invalid or unexpected top-level fields.",
        requestId = obj.opt("requestId") as? String,
      )
    }

    val versionVal = obj.opt("protocolVersion")
    if (versionVal !is Int || versionVal != PROTOCOL_VERSION) {
      return CommandValidationResult.Invalid(
        ErrorCode.INVALID_REQUEST,
        "Unsupported protocolVersion; expected 1.",
        requestId = obj.opt("requestId") as? String,
      )
    }

    val rawRequestId = obj.opt("requestId") as? String
    if (rawRequestId == null || !UUID_REGEX.matches(rawRequestId)) {
      return CommandValidationResult.Invalid(
        ErrorCode.INVALID_REQUEST,
        "requestId must be a valid UUID string.",
      )
    }

    val rawAction = obj.opt("action") as? String
    if (rawAction == null) {
      return CommandValidationResult.Invalid(
        ErrorCode.INVALID_REQUEST,
        "action must be a string.",
        requestId = rawRequestId,
      )
    }
    val action = CommandAction.fromWire(rawAction)
      ?: return CommandValidationResult.Invalid(
        ErrorCode.UNSUPPORTED_ACTION,
        "Unsupported action: $rawAction",
        requestId = rawRequestId,
      )

    val argsObj = obj.opt("args") as? JSONObject
      ?: return CommandValidationResult.Invalid(
        ErrorCode.INVALID_REQUEST,
        "args must be a JSON object.",
        requestId = rawRequestId,
        action = action,
      )

    val args = when (action) {
      CommandAction.RUN_TEST,
      CommandAction.OPEN_FIXTURE,
      CommandAction.OPEN_PUBLIC_DEMO -> {
        if (argsObj.length() != 0) {
          return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "${action.wireName} does not accept arguments.",
            requestId = rawRequestId,
            action = action,
          )
        }
        CommandArgs.Empty
      }
      CommandAction.READ_FIXTURE -> {
        val argKeys = argsObj.keys().asSequence().toSet()
        if (argKeys != setOf("field")) {
          return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "READ_FIXTURE requires exactly {field}.",
            requestId = rawRequestId,
            action = action,
          )
        }
        val rawField = argsObj.opt("field") as? String
          ?: return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "field must be a string.",
            requestId = rawRequestId,
            action = action,
          )
        val field = FixtureField.fromWire(rawField)
          ?: return CommandValidationResult.Invalid(
            ErrorCode.FORBIDDEN_TARGET,
            "Forbidden fixture field: $rawField",
            requestId = rawRequestId,
            action = action,
          )
        CommandArgs.ReadFixture(field)
      }
      CommandAction.CLICK_FIXTURE -> {
        val argKeys = argsObj.keys().asSequence().toSet()
        if (argKeys != setOf("target")) {
          return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "CLICK_FIXTURE requires exactly {target}.",
            requestId = rawRequestId,
            action = action,
          )
        }
        val rawTarget = argsObj.opt("target") as? String
          ?: return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "target must be a string.",
            requestId = rawRequestId,
            action = action,
          )
        val target = FixtureTarget.fromWire(rawTarget)
          ?: return CommandValidationResult.Invalid(
            ErrorCode.FORBIDDEN_TARGET,
            "Forbidden fixture target: $rawTarget",
            requestId = rawRequestId,
            action = action,
          )
        CommandArgs.ClickFixture(target)
      }
      CommandAction.FILL_FIXTURE -> {
        val argKeys = argsObj.keys().asSequence().toSet()
        if (argKeys != setOf("text")) {
          return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "FILL_FIXTURE requires exactly {text}.",
            requestId = rawRequestId,
            action = action,
          )
        }
        val rawText = argsObj.opt("text") as? String
          ?: return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "text must be a string.",
            requestId = rawRequestId,
            action = action,
          )
        val codePoints = rawText.codePointCount(0, rawText.length)
        if (codePoints > MAX_FILL_CODE_POINTS) {
          return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "FILL_FIXTURE text exceeds $MAX_FILL_CODE_POINTS characters.",
            requestId = rawRequestId,
            action = action,
          )
        }
        if (containsControlCharacter(rawText)) {
          return CommandValidationResult.Invalid(
            ErrorCode.INVALID_REQUEST,
            "FILL_FIXTURE text cannot contain control characters.",
            requestId = rawRequestId,
            action = action,
          )
        }
        CommandArgs.FillFixture(rawText)
      }
    }

    val payloadHash = computeCanonicalHash(action, args)
    return CommandValidationResult.Valid(
      CommandRequest(
        protocolVersion = PROTOCOL_VERSION,
        requestId = rawRequestId.lowercase(),
        action = action,
        args = args,
        source = source,
        sourceOrigin = sourceOrigin,
        payloadHash = payloadHash,
        leaseId = leaseId,
      )
    )
  }

  fun computeCanonicalHash(action: CommandAction, args: CommandArgs): String {
    val canonical = when (args) {
      is CommandArgs.Empty -> "${action.wireName}:{}"
      is CommandArgs.ReadFixture -> "${action.wireName}:field=${args.field.wireName}"
      is CommandArgs.ClickFixture -> "${action.wireName}:target=${args.target.wireName}"
      is CommandArgs.FillFixture -> "${action.wireName}:text=${JSONObject.quote(args.text)}"
    }
    val digest = MessageDigest.getInstance("SHA-256")
      .digest(canonical.toByteArray(StandardCharsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  fun buildRequestJson(
    requestId: String,
    action: CommandAction,
    args: CommandArgs = CommandArgs.Empty,
  ): String {
    val argsJson = JSONObject()
    when (args) {
      is CommandArgs.Empty -> Unit
      is CommandArgs.ReadFixture -> argsJson.put("field", args.field.wireName)
      is CommandArgs.ClickFixture -> argsJson.put("target", args.target.wireName)
      is CommandArgs.FillFixture -> argsJson.put("text", args.text)
    }
    return JSONObject()
      .put("protocolVersion", PROTOCOL_VERSION)
      .put("requestId", requestId)
      .put("action", action.wireName)
      .put("args", argsJson)
      .toString()
  }

  private fun containsControlCharacter(value: String): Boolean {
    var i = 0
    while (i < value.length) {
      val cp = value.codePointAt(i)
      if (Character.isISOControl(cp)) {
        return true
      }
      i += Character.charCount(cp)
    }
    return false
  }
}
