package com.example.browser

import com.example.protocol.ErrorCode
import com.example.protocol.FixtureField
import com.example.protocol.FixtureTarget
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

data class DomExtractionData(
  val pageTitle: String,
  val testCode: String,
)

sealed interface DomExtractionParseResult {
  data class Valid(val data: DomExtractionData) : DomExtractionParseResult
  data class Invalid(
    val reason: String,
    val code: ErrorCode = ErrorCode.INVALID_DOM_VALUE,
  ) : DomExtractionParseResult
}

sealed interface StructuredDomResult {
  data class Valid(val json: JSONObject) : StructuredDomResult
  data class Invalid(val code: ErrorCode, val reason: String) : StructuredDomResult
}

/**
 * Safely decodes the string returned by WebView.evaluateJavascript() and validates
 * bounded DOM values for RUN_TEST, fixture actions, and the connected public demo.
 */
object DomExtractionParser {
  const val EXPECTED_CODE_LENGTH = 8
  const val MAX_EXTRACTED_TEXT_LENGTH = 512

  val EXTRACTION_SCRIPT: String =
    """
    (function () {
        const element = document.getElementById('test-code');
        return JSON.stringify({
            title: document.title || '',
            hasCodeElement: element !== null,
            code: element && element.textContent ? element.textContent.trim() : ''
        });
    })();
    """.trimIndent()

  val OPEN_FIXTURE_SCRIPT: String =
    """
    (function () {
        const heading = document.getElementById('fixture-heading');
        const counter = document.getElementById('fixture-counter');
        return JSON.stringify({
            title: document.title || '',
            hasFixture: heading !== null && counter !== null,
            counter: counter && counter.textContent ? counter.textContent.trim() : ''
        });
    })();
    """.trimIndent()

  fun readFixtureScript(field: FixtureField): String {
    val elementId = when (field) {
      FixtureField.HEADING -> "fixture-heading"
      FixtureField.MESSAGE -> "fixture-message"
      FixtureField.COUNTER -> "fixture-counter"
      FixtureField.INPUT -> "fixture-input"
    }
    val useInputValue = field == FixtureField.INPUT
    return """
      (function () {
          const el = document.getElementById('$elementId');
          if (!el) {
              return JSON.stringify({ exists: false, value: '' });
          }
          const raw = ${if (useInputValue) "typeof el.value === 'string' ? el.value : ''" else "el.textContent || ''"};
          return JSON.stringify({ exists: true, value: raw.trim() });
      })();
    """.trimIndent()
  }

  fun clickFixtureScript(target: FixtureTarget): String {
    val buttonId = when (target) {
      FixtureTarget.INCREMENT -> "fixture-increment"
      FixtureTarget.RESET -> "fixture-reset"
    }
    return """
      (function () {
          const btn = document.getElementById('$buttonId');
          const counter = document.getElementById('fixture-counter');
          const message = document.getElementById('fixture-message');
          if (!btn || !counter || !message) {
              return JSON.stringify({ exists: false });
          }
          btn.click();
          return JSON.stringify({
              exists: true,
              counter: counter.textContent ? counter.textContent.trim() : '',
              message: message.textContent ? message.textContent.trim() : ''
          });
      })();
    """.trimIndent()
  }

  fun fillFixtureScript(text: String): String {
    val encodedText = JSONObject.quote(text)
    return """
      (function (valueToSet) {
          const input = document.getElementById('fixture-input');
          const echo = document.getElementById('fixture-echo');
          if (!input || !echo) {
              return JSON.stringify({ exists: false });
          }
          input.value = valueToSet;
          input.dispatchEvent(new Event('input', { bubbles: true }));
          input.dispatchEvent(new Event('change', { bubbles: true }));
          return JSON.stringify({
              exists: true,
              value: typeof input.value === 'string' ? input.value : '',
              echo: echo.textContent || ''
          });
      })($encodedText);
    """.trimIndent()
  }

  val PUBLIC_DEMO_SCRIPT: String =
    """
    (function () {
        const heading = document.querySelector('h1');
        const paragraph = document.querySelector('p');
        return JSON.stringify({
            title: document.title || '',
            hasHeading: heading !== null,
            heading: heading && heading.textContent ? heading.textContent.trim().slice(0, 513) : '',
            paragraph: paragraph && paragraph.textContent ? paragraph.textContent.trim().slice(0, 513) : ''
        });
    })();
    """.trimIndent()

  fun parseAndValidate(rawJsResult: String?): DomExtractionParseResult {
    val payloadObject = when (val decoded = decodeOuterObject(rawJsResult)) {
      is StructuredDomResult.Invalid -> {
        return DomExtractionParseResult.Invalid(decoded.reason, decoded.code)
      }
      is StructuredDomResult.Valid -> decoded.json
    }

    val rawTitle = payloadObject.opt("title")
    val title = (rawTitle as? String)?.trim().orEmpty()
    if (title.isEmpty()) {
      return DomExtractionParseResult.Invalid(
        "Document title is missing or empty.",
        ErrorCode.INVALID_DOM_VALUE,
      )
    }
    if (title.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return DomExtractionParseResult.Invalid(
        "Document title exceeds maximum allowed length.",
        ErrorCode.INVALID_DOM_VALUE,
      )
    }

    if (payloadObject.has("hasCodeElement") && !payloadObject.optBoolean("hasCodeElement", true)) {
      return DomExtractionParseResult.Invalid(
        "Element with ID \"test-code\" was not found.",
        ErrorCode.DOM_MISSING,
      )
    }

    val rawCode = payloadObject.opt("code")
    val code = (rawCode as? String)?.trim().orEmpty()
    if (code.isEmpty()) {
      return DomExtractionParseResult.Invalid(
        "Test code element is empty.",
        ErrorCode.INVALID_DOM_VALUE,
      )
    }

    if (code.length != EXPECTED_CODE_LENGTH) {
      return DomExtractionParseResult.Invalid(
        "Invalid test code length: expected $EXPECTED_CODE_LENGTH characters, got ${code.length}.",
        ErrorCode.INVALID_DOM_VALUE,
      )
    }

    if (!code.all { ch -> ch in 'A'..'Z' || ch in '0'..'9' }) {
      return DomExtractionParseResult.Invalid(
        "Invalid test code characters: expected uppercase A-Z and digits 0-9.",
        ErrorCode.INVALID_DOM_VALUE,
      )
    }

    return DomExtractionParseResult.Valid(
      DomExtractionData(
        pageTitle = title,
        testCode = code,
      )
    )
  }

  fun parseOpenFixture(rawJsResult: String?): StructuredDomResult {
    val obj = when (val decoded = decodeOuterObject(rawJsResult)) {
      is StructuredDomResult.Invalid -> return decoded
      is StructuredDomResult.Valid -> decoded.json
    }
    if (!obj.optBoolean("hasFixture", false)) {
      return StructuredDomResult.Invalid(ErrorCode.DOM_MISSING, "Automation fixture elements are missing.")
    }
    val title = (obj.opt("title") as? String)?.trim().orEmpty()
    if (title.isEmpty() || title.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Invalid fixture document title.")
    }
    return StructuredDomResult.Valid(
      JSONObject()
        .put("title", title)
        .put("target", "automation_fixture")
    )
  }

  fun parseReadFixture(field: FixtureField, rawJsResult: String?): StructuredDomResult {
    val obj = when (val decoded = decodeOuterObject(rawJsResult)) {
      is StructuredDomResult.Invalid -> return decoded
      is StructuredDomResult.Valid -> decoded.json
    }
    if (!obj.optBoolean("exists", false)) {
      return StructuredDomResult.Invalid(ErrorCode.DOM_MISSING, "Fixture field '${field.wireName}' was not found.")
    }
    val value = obj.opt("value") as? String
      ?: return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Invalid value for '${field.wireName}'.")
    if (value.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Extracted fixture field exceeds size bound.")
    }
    if (field == FixtureField.COUNTER && value.toIntOrNull() == null) {
      return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Fixture counter is not a valid integer.")
    }
    return StructuredDomResult.Valid(
      JSONObject()
        .put("field", field.wireName)
        .put("value", value)
    )
  }

  fun parseClickFixture(target: FixtureTarget, rawJsResult: String?): StructuredDomResult {
    val obj = when (val decoded = decodeOuterObject(rawJsResult)) {
      is StructuredDomResult.Invalid -> return decoded
      is StructuredDomResult.Valid -> decoded.json
    }
    if (!obj.optBoolean("exists", false)) {
      return StructuredDomResult.Invalid(ErrorCode.DOM_MISSING, "Fixture target '${target.wireName}' was not found.")
    }
    val counterStr = (obj.opt("counter") as? String)?.trim().orEmpty()
    val counterInt = counterStr.toIntOrNull()
      ?: return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Fixture counter is not a valid integer.")
    val message = (obj.opt("message") as? String)?.trim().orEmpty()
    if (message.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Fixture message exceeds size bound.")
    }
    return StructuredDomResult.Valid(
      JSONObject()
        .put("target", target.wireName)
        .put("counter", counterInt)
        .put("message", message)
    )
  }

  fun parseFillFixture(expectedText: String, rawJsResult: String?): StructuredDomResult {
    val obj = when (val decoded = decodeOuterObject(rawJsResult)) {
      is StructuredDomResult.Invalid -> return decoded
      is StructuredDomResult.Valid -> decoded.json
    }
    if (!obj.optBoolean("exists", false)) {
      return StructuredDomResult.Invalid(ErrorCode.DOM_MISSING, "Fixture input or echo element was not found.")
    }
    val actualValue = obj.opt("value") as? String
      ?: return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Fixture input value missing.")
    val echoValue = obj.opt("echo") as? String
      ?: return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Fixture echo value missing.")
    if (actualValue.length > MAX_EXTRACTED_TEXT_LENGTH || echoValue.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Fixture fill output exceeds size bound.")
    }
    if (actualValue != expectedText || echoValue != expectedText) {
      return StructuredDomResult.Invalid(
        ErrorCode.INVALID_DOM_VALUE,
        "DOM value did not match requested fill text.",
      )
    }
    return StructuredDomResult.Valid(
      JSONObject()
        .put("value", actualValue)
        .put("echo", echoValue)
    )
  }

  fun parsePublicDemo(rawJsResult: String?): StructuredDomResult {
    val obj = when (val decoded = decodeOuterObject(rawJsResult)) {
      is StructuredDomResult.Invalid -> return decoded
      is StructuredDomResult.Valid -> decoded.json
    }
    val title = (obj.opt("title") as? String)?.trim().orEmpty()
    val heading = (obj.opt("heading") as? String)?.trim().orEmpty()
    if (title.isEmpty() || title.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Public demo title is missing or oversized.")
    }
    if (heading.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Public demo heading exceeds size bound.")
    }
    val hasHeading = obj.optBoolean("hasHeading", false)
    if (hasHeading && heading.isNotEmpty()) {
      return StructuredDomResult.Valid(
        JSONObject().put("url", UrlAllowlist.PUBLIC_DEMO_URL).put("title", title).put("heading", heading)
      )
    }
    // The public page may omit h1 in its base HTML. Read a real paragraph
    // instead, without pretending it was a heading or enabling remote scripts.
    val paragraph = (obj.opt("paragraph") as? String)?.trim().orEmpty()
    if (heading.isNotEmpty() || paragraph.isEmpty()) {
      return StructuredDomResult.Invalid(ErrorCode.DOM_MISSING, "Public demo has no readable heading or paragraph.")
    }
    if (paragraph.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Public demo paragraph exceeds size bound.")
    }
    return StructuredDomResult.Valid(
      JSONObject()
        .put("url", UrlAllowlist.PUBLIC_DEMO_URL)
        .put("title", title)
        .put("heading", "")
        .put("paragraph", paragraph)
    )
  }

  private fun decodeOuterObject(rawJsResult: String?): StructuredDomResult {
    if (rawJsResult.isNullOrBlank() || rawJsResult.trim() == "null") {
      return StructuredDomResult.Invalid(ErrorCode.JS_FAILED, "JavaScript returned a null result.")
    }
    return try {
      when (val outerValue = JSONTokener(rawJsResult).nextValue()) {
        JSONObject.NULL -> StructuredDomResult.Invalid(ErrorCode.JS_FAILED, "JavaScript returned a null result.")
        is String -> {
          val innerValue = JSONTokener(outerValue).nextValue()
          val json = innerValue as? JSONObject
            ?: return StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Malformed JSON payload.")
          StructuredDomResult.Valid(json)
        }
        is JSONObject -> StructuredDomResult.Valid(outerValue)
        else -> StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Unexpected JavaScript result format.")
      }
    } catch (_: JSONException) {
      StructuredDomResult.Invalid(ErrorCode.INVALID_DOM_VALUE, "Malformed JSON returned by JavaScript.")
    }
  }
}
