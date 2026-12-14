package com.example.browser

import android.net.Uri

/**
 * Strict navigation and resource allowlist for the isolated local WebView.
 * Permits only the exact bundled local test HTML asset URL.
 */
object UrlAllowlist {
  const val APPROVED_TEST_URL = "file:///android_asset/test.html"

  fun isAllowedNavigation(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return url == APPROVED_TEST_URL
  }

  fun isAllowedNavigation(uri: Uri?): Boolean = isAllowedNavigation(uri?.toString())

  fun isAllowedResource(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return url == APPROVED_TEST_URL
  }

  fun isAllowedResource(uri: Uri?): Boolean = isAllowedResource(uri?.toString())
}
