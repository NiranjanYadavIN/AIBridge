package com.example

import com.example.engine.PersonalPlan
import com.example.engine.PersonalTemplate
import com.example.engine.PersonalWorkflowStore
import com.example.protocol.CommandAction
import com.example.protocol.CommandArgs
import com.example.protocol.CommandResponse
import com.example.protocol.CommandStatus
import com.example.protocol.CommandError
import com.example.protocol.ErrorCode
import com.example.protocol.FixtureField
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonalPlanTest {
  @Test fun `templates generate valid distinct bounded commands`() {
    for (template in PersonalTemplate.entries) {
      val p = PersonalPlan.validate(template.plan()) as PersonalPlan.Validation.Valid
      assertTrue(p.isPlan)
      assertEquals(p.requests.size, p.requests.map { it.requestId }.toSet().size)
    }
    val invalid = PersonalPlan.build(listOf(CommandAction.READ_FIXTURE to CommandArgs.ReadFixture(FixtureField.INPUT)))
    assertTrue(PersonalPlan.validate(invalid) is PersonalPlan.Validation.Invalid)
    val tooMany = PersonalPlan.build(List(9) { CommandAction.RUN_TEST to CommandArgs.Empty })
    assertTrue(PersonalPlan.validate(tooMany) is PersonalPlan.Validation.Invalid)
    val tooManyLoads = PersonalPlan.build(List(6) { CommandAction.RUN_TEST to CommandArgs.Empty })
    assertTrue(PersonalPlan.validate(tooManyLoads) is PersonalPlan.Validation.Invalid)
    val raw = JSONObject(PersonalTemplate.FIXTURE_CHECK.plan())
    val arr = raw.getJSONArray("commands")
    arr.getJSONObject(1).put("requestId", arr.getJSONObject(0).getString("requestId"))
    assertTrue(PersonalPlan.validate(raw.toString()) is PersonalPlan.Validation.Invalid)
    assertTrue(PersonalPlan.validate(PersonalTemplate.DIAGNOSTIC.plan() + " trailing") is PersonalPlan.Validation.Invalid)
  }

  @Test fun `plan stops after denial and never executes remaining commands`() = runTest {
    val p = PersonalPlan.validate(PersonalTemplate.FIXTURE_CHECK.plan()) as PersonalPlan.Validation.Valid
    val calls = mutableListOf<String>()
    val outcome = PersonalPlan.run(p.requests, { false }, { request ->
      calls += request.requestId
      val status = if (calls.size == 2) CommandStatus.DENIED else CommandStatus.SUCCEEDED
      CommandResponse(requestId = request.requestId, action = request.action, status = status,
        startedAt = "2026-12-14T00:00:00Z", finishedAt = "2026-12-14T00:00:01Z", durationMs = 1000,
        result = if (status == CommandStatus.SUCCEEDED) JSONObject().put("title", "Fixture") else null,
        error = if (status == CommandStatus.DENIED) CommandError(ErrorCode.USER_DENIED, "Denied") else null)
    })
    assertEquals("DENIED", outcome.status)
    assertEquals(2, calls.size)
    assertEquals(2, outcome.json().getInt("completedSteps"))
  }

  @Test fun `plan stops between steps when user stops or backgrounds`() = runTest {
    val p = PersonalPlan.validate(PersonalTemplate.FIXTURE_CHECK.plan()) as PersonalPlan.Validation.Valid
    var stopped = false
    val outcome = PersonalPlan.run(p.requests, { stopped }, { request ->
      stopped = true
      CommandResponse(requestId = request.requestId, action = request.action, status = CommandStatus.SUCCEEDED,
        startedAt = "2026-12-14T00:00:00Z", finishedAt = "2026-12-14T00:00:01Z", durationMs = 1000, result = JSONObject())
    })
    assertEquals("CANCELLED", outcome.status)
    assertEquals(1, outcome.responses.size)
  }

  @Test fun `saved read-only observation persists and compares actual results`() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val store = PersonalWorkflowStore(context)
    val template = PersonalTemplate.FIXTURE_READ
    store.remove(template)
    store.save(PersonalTemplate.FIXTURE_CHECK)
    assertFalse(store.saved.value.any { it.template == PersonalTemplate.FIXTURE_CHECK })
    store.save(template)
    fun response(value: String) = CommandResponse(requestId = "8a2f7c91-4d63-4b85-a129-6e3c70f842d1",
      action = CommandAction.READ_FIXTURE, status = CommandStatus.SUCCEEDED,
      startedAt = "2026-12-14T00:00:00Z", finishedAt = "2026-12-14T00:00:01Z", durationMs = 1000,
      result = JSONObject().put("value", value))
    store.record(template, response("Heading"))
    assertEquals("First observation", store.saved.value.first { it.template == template }.comparison)
    val reopened = PersonalWorkflowStore(context)
    reopened.record(template, response("Heading"))
    assertEquals("Unchanged", reopened.saved.value.first { it.template == template }.comparison)
    reopened.record(template, response("Changed heading"))
    assertEquals("Changed", reopened.saved.value.first { it.template == template }.comparison)
    reopened.remove(template)
    assertFalse(reopened.saved.value.any { it.template == template })
  }
}
