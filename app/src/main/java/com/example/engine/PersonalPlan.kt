package com.example.engine

import com.example.protocol.CommandAction
import com.example.protocol.CommandArgs
import com.example.protocol.CommandRequest
import com.example.protocol.CommandResponse
import com.example.protocol.CommandSource
import com.example.protocol.CommandStatus
import com.example.protocol.CommandValidationResult
import com.example.protocol.CommandValidator
import com.example.protocol.FixtureField
import com.example.protocol.FixtureTarget
import java.util.UUID
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Local-only envelope: legacy single command remains unchanged. */
object PersonalPlan {
  const val MAX_STEPS = 8
  const val MAX_NAVIGATIONS = 5
  const val MAX_PLAN_BYTES = 32 * 1024
  const val DEADLINE_MS = 120_000L

  sealed interface Validation {
    data class Valid(val requests: List<CommandRequest>, val isPlan: Boolean) : Validation
    data class Invalid(val message: String) : Validation
  }

  fun validate(raw: String?): Validation {
    if (raw.isNullOrBlank() || raw.length > MAX_PLAN_BYTES ||
      raw.toByteArray(Charsets.UTF_8).size > MAX_PLAN_BYTES) {
      return Validation.Invalid("Enter one command or a plan up to 32 KiB.")
    }
    val root = try {
      val tokener = JSONTokener(raw)
      val obj = tokener.nextValue() as? JSONObject ?: return Validation.Invalid("Expected a JSON object.")
      if (tokener.nextClean() != '\u0000') return Validation.Invalid("Unexpected trailing content.")
      obj
    } catch (_: Exception) { return Validation.Invalid("Malformed JSON payload.") }
    val isPlan = root.has("planVersion")
    val commands = if (isPlan) {
      if (root.keys().asSequence().toSet() != setOf("planVersion", "commands") ||
        root.opt("planVersion") !is Int || root.optInt("planVersion") != 1) {
        return Validation.Invalid("Expected planVersion 1 and commands only.")
      }
      val array = root.optJSONArray("commands") ?: return Validation.Invalid("Commands must be an array.")
      if (array.length() !in 1..MAX_STEPS) return Validation.Invalid("A plan needs 1–8 commands.")
      (0 until array.length()).map { array.optJSONObject(it) ?: return Validation.Invalid("Each command must be an object.") }
    } else listOf(root)
    val requests = mutableListOf<CommandRequest>()
    var navigations = 0
    var fixtureOpen = false
    for ((index, command) in commands.withIndex()) {
      val validated = CommandValidator.validateJson(
        if (isPlan) command.toString() else raw,
        CommandSource.CHAT_IMPORT, "User-reviewed local text command (not a live AI connection)"
      )
      val request = when (validated) {
        is CommandValidationResult.Valid -> validated.request
        is CommandValidationResult.Invalid -> return Validation.Invalid("Step ${index + 1}: ${validated.code.wireName}: ${validated.message}")
      }
      if (requests.any { it.requestId == request.requestId }) return Validation.Invalid("Every step needs a unique requestId.")
      when (request.action) {
        CommandAction.OPEN_FIXTURE -> { fixtureOpen = true; navigations++ }
        CommandAction.RUN_TEST -> { fixtureOpen = false; navigations++ }
        CommandAction.OPEN_PUBLIC_DEMO -> navigations++
        else -> if (isPlan && !fixtureOpen) return Validation.Invalid("Open the fixture earlier in the plan before fixture actions.")
      }
      if (navigations > MAX_NAVIGATIONS) return Validation.Invalid("A plan allows at most five page loads.")
      requests += request
    }
    return Validation.Valid(requests.toList(), isPlan)
  }

  fun build(steps: List<Pair<CommandAction, CommandArgs>>): String {
    val array = JSONArray()
    steps.forEach { (action, args) ->
      array.put(JSONObject(CommandValidator.buildRequestJson(UUID.randomUUID().toString(), action, args)))
    }
    return JSONObject().put("planVersion", 1).put("commands", array).toString(2)
  }

  data class Outcome(val status: String, val responses: List<CommandResponse>, val total: Int) {
    fun json(): JSONObject = JSONObject()
      .put("planVersion", 1).put("status", status).put("completedSteps", responses.size)
      .put("totalSteps", total)
      .put("steps", JSONArray().apply { responses.forEach { put(it.toJsonObject()) } })
      .put("note", if (status == "SUCCEEDED") "All steps returned success." else "Stopped. Unreported steps are not confirmed; inspect the page before retrying.")
  }

  /** Execute sequentially using the existing approval-gated coordinator. No retries. */
  suspend fun run(
    requests: List<CommandRequest>,
    shouldStop: () -> Boolean,
    execute: suspend (CommandRequest) -> CommandResponse,
    onStep: (Int, CommandRequest) -> Unit = { _, _ -> },
    onResponse: (CommandResponse) -> Unit = {},
    deadlineMs: Long = DEADLINE_MS,
  ): Outcome {
    require(requests.size in 1..MAX_STEPS)
    val responses = mutableListOf<CommandResponse>()
    val status = withTimeoutOrNull(deadlineMs) {
      for ((i, request) in requests.withIndex()) {
        if (shouldStop()) return@withTimeoutOrNull "CANCELLED"
        onStep(i, request)
        val response = execute(request)
        responses += response
        onResponse(response)
        if (response.status != CommandStatus.SUCCEEDED) return@withTimeoutOrNull response.status.wireName
        if (shouldStop()) return@withTimeoutOrNull "CANCELLED"
      }
      "SUCCEEDED"
    } ?: "EXPIRED"
    return Outcome(status, responses.toList(), requests.size)
  }
}

enum class PersonalTemplate(val label: String, val description: String, val readOnly: Boolean) {
  DIAGNOSTIC("Run diagnostic", "Generate and read the actual test code.", false),
  FIXTURE_READ("Read fixture heading", "Open the bundled page and read its heading.", true),
  FIXTURE_CHECK("Check fixture automation", "Open, reset, increment and read the counter.", false),
  PUBLIC_READ("Read public demo", "Read actual title and heading or paragraph from example.com.", true);

  fun plan(): String {
    val empty = CommandArgs.Empty
    val steps: List<Pair<CommandAction, CommandArgs>> = when (this) {
      DIAGNOSTIC -> listOf(CommandAction.RUN_TEST to empty)
      FIXTURE_READ -> listOf(CommandAction.OPEN_FIXTURE to empty, CommandAction.READ_FIXTURE to CommandArgs.ReadFixture(FixtureField.HEADING))
      FIXTURE_CHECK -> listOf(CommandAction.OPEN_FIXTURE to empty,
        CommandAction.CLICK_FIXTURE to CommandArgs.ClickFixture(FixtureTarget.RESET),
        CommandAction.CLICK_FIXTURE to CommandArgs.ClickFixture(FixtureTarget.INCREMENT),
        CommandAction.READ_FIXTURE to CommandArgs.ReadFixture(FixtureField.COUNTER))
      PUBLIC_READ -> listOf(CommandAction.OPEN_PUBLIC_DEMO to empty)
    }
    return PersonalPlan.build(steps)
  }

  fun observedValue(response: CommandResponse): String? {
    if (!readOnly || response.status != CommandStatus.SUCCEEDED) return null
    val result = response.result ?: return null
    return when (this) {
      FIXTURE_READ -> result.optString("value")
      PUBLIC_READ -> result.optString("heading").ifBlank { result.optString("paragraph") }
      else -> null
    }?.takeIf { it.isNotBlank() && it.length <= 512 }
  }
}
