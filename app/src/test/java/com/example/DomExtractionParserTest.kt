package com.example

import com.example.browser.DomExtractionParseResult
import com.example.browser.DomExtractionParser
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
  fun `rejects null and blank JavaScript results`() {
    assertTrue(DomExtractionParser.parseAndValidate(null) is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("") is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("null") is DomExtractionParseResult.Invalid)
  }

  @Test
  fun `rejects malformed JSON`() {
    assertTrue(DomExtractionParser.parseAndValidate("\"{bad-json") is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("not-json") is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate("12345") is DomExtractionParseResult.Invalid)
  }

  @Test
  fun `rejects missing or empty document title`() {
    val emptyTitle =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "   ").put("hasCodeElement", true).put("code", "ABCD1234")
      )
    val missingTitle =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("hasCodeElement", true).put("code", "ABCD1234")
      )

    assertTrue(DomExtractionParser.parseAndValidate(emptyTitle) is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate(missingTitle) is DomExtractionParseResult.Invalid)
  }

  @Test
  fun `rejects missing test-code element and empty code`() {
    val missingElement =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("hasCodeElement", false).put("code", "")
      )
    val emptyCode =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("hasCodeElement", true).put("code", "")
      )

    val missingResult = DomExtractionParser.parseAndValidate(missingElement)
    assertTrue(missingResult is DomExtractionParseResult.Invalid)
    assertTrue((missingResult as DomExtractionParseResult.Invalid).reason.contains("test-code"))

    assertTrue(DomExtractionParser.parseAndValidate(emptyCode) is DomExtractionParseResult.Invalid)
  }

  @Test
  fun `rejects invalid code length and invalid characters`() {
    val shortCode =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("code", "ABC1234")
      )
    val longCode =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("code", "ABC123456")
      )
    val lowercaseCode =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("code", "abcd1234")
      )
    val symbolCode =
      encodeAsEvaluateJavascriptResult(
        JSONObject().put("title", "RevaBrowser Test").put("code", "ABCD-123")
      )

    assertTrue(DomExtractionParser.parseAndValidate(shortCode) is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate(longCode) is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate(lowercaseCode) is DomExtractionParseResult.Invalid)
    assertTrue(DomExtractionParser.parseAndValidate(symbolCode) is DomExtractionParseResult.Invalid)
  }
}
