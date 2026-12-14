package com.example

import com.example.protocol.CommandSource
import com.example.protocol.CommandValidationResult
import com.example.protocol.CommandValidator
import com.example.protocol.ErrorCode
import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CommandProtocolParityTest {

  private fun resolveGoldenFile(name: String): File {
    val candidates = listOf(
      File("protocol/golden/$name"),
      File("../protocol/golden/$name"),
      File("../../protocol/golden/$name"),
    )
    return candidates.firstOrNull { it.exists() }
      ?: error("Could not locate protocol/golden/$name from cwd=${File(".").absolutePath}")
  }

  @Test
  fun `all golden valid requests validate in Kotlin identically to Node relay`() {
    val arr = JSONArray(resolveGoldenFile("valid-requests.json").readText())
    assertTrue(arr.length() >= 6)
    for (i in 0 until arr.length()) {
      val entry = arr.getJSONObject(i)
      val name = entry.getString("name")
      val payload = entry.getJSONObject("payload").toString()
      val outcome = CommandValidator.validateJson(payload, CommandSource.RELAY, "relay.test")
      assertTrue("Expected $name to validate", outcome is CommandValidationResult.Valid)
    }
  }

  @Test
  fun `all golden invalid requests fail with exact expected ErrorCode`() {
    val arr = JSONArray(resolveGoldenFile("invalid-requests.json").readText())
    assertTrue(arr.length() >= 9)
    for (i in 0 until arr.length()) {
      val entry = arr.getJSONObject(i)
      val name = entry.getString("name")
      val expectedCode = entry.getString("expectedErrorCode")
      val payload = entry.getJSONObject("payload").toString()
      val outcome = CommandValidator.validateJson(payload, CommandSource.RELAY, "relay.test")
      assertTrue("Expected $name to fail", outcome is CommandValidationResult.Invalid)
      assertEquals(
        "Wrong error code for $name",
        expectedCode,
        (outcome as CommandValidationResult.Invalid).code.wireName,
      )
    }
  }

  @Test
  fun `rejects payload over 16 KiB and counts Unicode code points for FILL_FIXTURE`() {
    val huge = """{"protocolVersion":1,"requestId":"ec5cf30e-4e74-487f-88ae-a86216f1b124","action":"RUN_TEST","args":{"pad":"${"x".repeat(17_000)}"}}"""
    val hugeOutcome = CommandValidator.validateJson(huge, CommandSource.LOCAL_CONTROLLER, "ctrl")
    assertTrue(hugeOutcome is CommandValidationResult.Invalid)
    assertEquals(ErrorCode.INVALID_REQUEST, (hugeOutcome as CommandValidationResult.Invalid).code)

    // 120 surrogate-pair emoji code points should PASS (240 UTF-16 chars, 120 Unicode code points)
    val exact120Emoji = "\uD83D\uDE80".repeat(120)
    val okEmojiJson = CommandValidator.buildRequestJson(
      "44444444-5555-4666-8777-888888888888",
      com.example.protocol.CommandAction.FILL_FIXTURE,
      com.example.protocol.CommandArgs.FillFixture(exact120Emoji),
    )
    assertTrue(
      CommandValidator.validateJson(okEmojiJson, CommandSource.RELAY, "relay") is CommandValidationResult.Valid
    )

    // 121 emoji code points must FAIL
    val overEmojiJson = CommandValidator.buildRequestJson(
      "44444444-5555-4666-8777-888888888888",
      com.example.protocol.CommandAction.FILL_FIXTURE,
      com.example.protocol.CommandArgs.FillFixture(exact120Emoji + "\uD83D\uDE80"),
    )
    val overOutcome = CommandValidator.validateJson(overEmojiJson, CommandSource.RELAY, "relay")
    assertTrue(overOutcome is CommandValidationResult.Invalid)
    assertEquals(ErrorCode.INVALID_REQUEST, (overOutcome as CommandValidationResult.Invalid).code)
  }
}
