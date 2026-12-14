package com.example.browser

import android.net.Uri

/**
 * Strict navigation and resource allowlists for isolated WebViews.
 * Rejects userinfo, explicit ports, query parameters, fragments, and unapproved paths.
 */
object UrlAllowlist {
  const val APP_ASSETS_HOST = "appassets.androidplatform.net"
  const val APPROVED_TEST_URL = "https://appassets.androidplatform.net/assets/test.html"
  const val APPROVED_FIXTURE_URL = "https://appassets.androidplatform.net/assets/automation_fixture.html"
  const val PUBLIC_DEMO_HOST = "example.com"
  const val PUBLIC_DEMO_URL = "https://example.com/"

  fun isAllowedNavigation(url: String?): Boolean {
    return isExactLocalAssetUrl(url, allowFixture = true)
  }

  fun isAllowedNavigation(uri: Uri?): Boolean = isAllowedNavigation(uri?.toString())

  fun isAllowedResource(url: String?): Boolean {
    return isExactLocalAssetUrl(url, allowFixture = true)
  }

  fun isAllowedResource(uri: Uri?): Boolean = isAllowedResource(uri?.toString())

  fun isAllowedTestPageOnly(url: String?): Boolean {
    return url == APPROVED_TEST_URL && isSafeExactHttpsUri(url, APP_ASSETS_HOST, "/assets/test.html")
  }

  fun isAllowedFixturePageOnly(url: String?): Boolean {
    return url == APPROVED_FIXTURE_URL &&
      isSafeExactHttpsUri(url, APP_ASSETS_HOST, "/assets/automation_fixture.html")
  }

  fun isAllowedPublicDemoNavigation(url: String?): Boolean {
    return url == PUBLIC_DEMO_URL && isSafeExactHttpsUri(url, PUBLIC_DEMO_HOST, "/")
  }

  fun isAllowedPublicDemoNavigation(uri: Uri?): Boolean =
    isAllowedPublicDemoNavigation(uri?.toString())

  private fun isExactLocalAssetUrl(url: String?, allowFixture: Boolean): Boolean {
    if (url.isNullOrBlank()) return false
    return when (url) {
      APPROVED_TEST_URL -> isSafeExactHttpsUri(url, APP_ASSETS_HOST, "/assets/test.html")
      APPROVED_FIXTURE_URL ->
        allowFixture && isSafeExactHttpsUri(url, APP_ASSETS_HOST, "/assets/automation_fixture.html")
      else -> false
    }
  }

  private fun isSafeExactHttpsUri(
    rawUrl: String,
    expectedHost: String,
    expectedPath: String,
  ): Boolean {
    if (rawUrl.contains('@') || rawUrl.contains('\\')) return false
    val uri = Uri.parse(rawUrl)
    if (!"https".equals(uri.scheme, ignoreCase = false)) return false
    if (uri.authority != expectedHost) return false
    if (uri.host != expectedHost) return false
    if (uri.port != -1) return false
    if (uri.userInfo != null) return false
    if (uri.path != expectedPath) return false
    if (uri.query != null || uri.encodedQuery != null) return false
    if (uri.fragment != null || uri.encodedFragment != null) return false
    return true
  }
}
