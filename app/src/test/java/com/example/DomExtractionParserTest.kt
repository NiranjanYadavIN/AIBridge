package com.example

import com.example.browser.DomExtractionParseResult
import com.example.browser.DomExtractionParser
import com.example.browser.StructuredDomResult
import com.example.protocol.ErrorCode
import com.example.protocol.FixtureField
import com.example.protocol.FixtureTarget
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DomExtractionParserTest {

  private fun encodeAsEvaluateJavascriptResult(payload: JSONObject): String {
    return JSONObject.quote(payload.toString())
  }

  @Test
  fun `parses valid evaluateJavascript JSON string result`() {
    val raw =
      encodeAsEvaluateJavascriptResult(
        JSONObject()
          .put("title", "RevaBrowser Test")
          .put("hasCodeElement", true)
          .put("code", "A7K9M2Q4")
      )

    val result = DomExtractionParser.parseAndValidate(raw)
    assertTrue(result is DomExtractionParseResult.Valid)
    val valid = result as DomExtractionParseResult.Valid
    assertEquals("RevaBrowser Test", valid.data.pageTitle)
    assertEquals("A7K9M2Q4", valid.data.testCode)
  }

  @Test
  fun `decodes escaped quotes in title safely`() {
    val raw =
      encodeAsEvaluateJavascriptResult(
        JSONObject()
          .put("title", "Reva \"Quoted\" Test")
          .put("code", "0123ABCD")
      )

    val result = DomExtractionParser.parseAndValidate(raw)
    assertTrue(result is DomExtractionParseResult.Valid)
    assertEquals("Reva \"Quoted\" Test", (result as DomExtractionParseResult.Valid).data.pageTitle)
  }

  @Test
  fun `rejects null blank malformed JSON and oversize title`() {
    assertTrue(DomExtractionParser.parseAndValidate(null) is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("") is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("null") is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("\"{bad-json") is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("not-json") is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("12345") is DomExtractionParseResult.Invalid)

    val oversize =
      encodeAsEvaluateJavascriptResult(
        JSONObject()
          .put("title", "X".repeat(DomExtractionParser.MAX_EXTRACTED_TEXT_LENGTH + 1))
          .put("hasCodeElement", true)
          .put("code", "ABCD1234")
      )
    assertTrue(DomExtractionParser.parseAndValidate(oversize) is DomExtractionParseResult.Invalid)
  }

  @Test
  fun `rejects missing title missing code element and invalid code format`() {
    val missingTitle =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("hasCodeElement", true).put("code", "ABCD1234")
      )
    val missingElement =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("hasCodeElement", false).put("code", "")
      )
    val shortCode =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("code", "ABC1234")
      )
    val lowercaseCode =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("code", "abcd1234")
      )
    assertTrue(DomExtractionParser.parseAndValidate(missingTitle) is DomExtractionParseResult.Invalid)
    val missingRes = DomExtractionParser.parseAndValidate(missingElement)
    assertTrue(missingRes is DomExtractionParseResult.Invalid)
    assertEquals(ErrorCode.DOM_MISSING, (missingRes as DomExtractionParseResult.Invalid).code)
    assertTrue(DomExtractionParser.parseAndValidate(shortCode) is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate(lowercaseCode) is DomExtractionParseResult.Invalid)
  }

  @Test
  fun `validates fixture read click and fill preserving malicious literal characters`() {
    val openRes = DomExtractionParser.parseOpenFixture(
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBridge Automation Fixture").put("hasFixture", true).put("counter", "0")
      )
    )
    assertTrue(openRes is StructuredDomResult.Valid)

    val readCounter = DomExtractionParser.parseReadFixture(
      FixtureField.COUNTER,
      encodeAsEvaluateJavascriptResult(JSONObject().put("exists", true).put("value", "3")),
    )
    assertTrue(readCounter is StructuredDomResult.Valid)
    assertEquals("3", (readCounter as StructuredDomResult.Valid).json.getString("value"))

    val badCounter = DomExtractionParser.parseReadFixture(
      FixtureField.COUNTER,
      encodeAsEvaluateJavascriptResult(JSONObject().put("exists", true).put("value", "not-an-int")),
    )
    assertTrue(badCounter is StructuredDomResult.Invalid)

    val clickRes = DomExtractionParser.parseClickFixture(
      FixtureTarget.INCREMENT,
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("exists", true).put("counter", "1").put("message", "Counter incremented to 1.")
      ),
    )
    assertTrue(clickRes is StructuredDomResult.Valid)
    assertEquals(1, (clickRes as StructuredDomResult.Valid).json.getInt("counter"))

    val maliciousText = "He said \"hello\" <script>alert(1)</script> ' ; --"
    val fillScript = DomExtractionParser.fillFixtureScript(maliciousText)
    assertTrue(fillScript.contains(JSONObject.quote(maliciousText)))

    val fillRes = DomExtractionParser.parseFillFixture(
      maliciousText,
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("exists", true).put("value", maliciousText).put("echo", maliciousText)
      ),
    )
    assertTrue(fillRes is StructuredDomResult.Valid)
    assertEquals(maliciousText, (fillRes as StructuredDomResult.Valid).json.getString("echo"))
  }

  @Test
  fun `validates public demo extraction and rejects missing heading`() {
    val okDemo = DomExtractionParser.parsePublicDemo(
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "Example Domain").put("hasHeading", true).put("heading", "Example Domain")
      )
    )
    assertTrue(okDemo is StructuredDomResult.Valid)
    assertEquals("https://example.com/", (okDemo as StructuredDomResult.Valid).json.getString("url"))

    val noHeading = DomExtractionParser.parsePublicDemo(
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "Example Domain").put("hasHeading", false).put("heading", "")
      )
    )
    assertTrue(noHeading is StructuredDomResult.Invalid)
  }

  @Test
  fun `public demo reads actual paragraph when h1 is absent without inventing a heading`() {
    val paragraph = "This domain is for use in documentation examples."
    fun parse(text: String) = DomExtractionParser.parsePublicDemo(
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "Example Domain").put("hasHeading", false)
          .put("heading", "").put("paragraph", text)
      )
    )
    val result = parse(paragraph)
    assertTrue(result is StructuredDomResult.Valid)
    val json = (result as StructuredDomResult.Valid).json
    assertEquals("", json.getString("heading"))
    assertEquals(paragraph, json.getString("paragraph"))
    assertEquals("https://example.com/", json.getString("url"))
    assertTrue(parse("   ") is StructuredDomResult.Invalid)
    assertTrue(parse("X".repeat(513)) is StructuredDomResult.Invalid)
  }
}
