package com.example.browser

import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

data class DomExtractionData(
  val pageTitle: String,
  val testCode: String,
)

sealed interface DomExtractionParseResult {
  data class Valid(val data: DomExtractionData) : DomExtractionParseResult

  data class Invalid(val reason: String) : DomExtractionParseResult
}

/**
 * Safely decodes the string returned by WebView.evaluateJavascript() and validates
 * the extracted page title and eight-character alphanumeric test code.
 */
object DomExtractionParser {
  const val EXPECTED_CODE_LENGTH = 8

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

  fun parseAndValidate(rawJsResult: String?): DomExtractionParseResult {
    if (rawJsResult.isNullOrBlank() || rawJsResult.trim() == "null") {
      return DomExtractionParseResult.Invalid("JavaScript returned a null result.")
    }

    val payloadObject =
      try {
        when (val outerValue = JSONTokener(rawJsResult).nextValue()) {
          JSONObject.NULL -> {
            return DomExtractionParseResult.Invalid("JavaScript returned a null result.")
          }
          is String -> {
            val innerValue = JSONTokener(outerValue).nextValue()
            innerValue as? JSONObject
              ?: return DomExtractionParseResult.Invalid("Malformed JSON payload.")
          }
          is JSONObject -> outerValue
          else -> return DomExtractionParseResult.Invalid("Unexpected JavaScript result format.")
        }
      } catch (_: JSONException) {
        return DomExtractionParseResult.Invalid("Malformed JSON returned by JavaScript.")
      }

    val rawTitle = payloadObject.opt("title")
    val title = (rawTitle as? String)?.trim().orEmpty()
    if (title.isEmpty()) {
      return DomExtractionParseResult.Invalid("Document title is missing or empty.")
    }

    if (payloadObject.has("hasCodeElement") && !payloadObject.optBoolean("hasCodeElement", true)) {
      return DomExtractionParseResult.Invalid("Element with ID \"test-code\" was not found.")
    }

    val rawCode = payloadObject.opt("code")
    val code = (rawCode as? String)?.trim().orEmpty()
    if (code.isEmpty()) {
      return DomExtractionParseResult.Invalid("Test code element is empty.")
    }

    if (code.length != EXPECTED_CODE_LENGTH) {
      return DomExtractionParseResult.Invalid(
        "Invalid test code length: expected $EXPECTED_CODE_LENGTH characters, got ${code.length}."
      )
    }

    if (!code.all { ch -> ch in 'A'..'Z' || ch in '0'..'9' }) {
      return DomExtractionParseResult.Invalid(
        "Invalid test code characters: expected uppercase A-Z and digits 0-9."
      )
    }

    return DomExtractionParseResult.Valid(
      DomExtractionData(
        pageTitle = title,
        testCode = code,
      )
    )
  }
}
